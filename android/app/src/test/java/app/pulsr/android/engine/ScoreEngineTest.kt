package app.pulsr.android.engine

import app.pulsr.android.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Anchors are the values openwhoop publishes for its WHOOP-fitted formulas (docs/algorithms.md). */
class ScoreEngineTest {
    private val utc = ZoneOffset.UTC
    private val profile = UserProfile(age = 30, sex = Sex.MALE)

    private fun night(day: LocalDate, bedHour: Int = 22, hours: Double = 8.0): SleepSession {
        val start = day.minusDays(1).atTime(bedHour, 0).toInstant(utc)
        return SleepSession(listOf(SleepSegment(SleepStage.CORE, start, start.plusSeconds((hours * 3600).toLong()))))
    }

    private fun days(n: Int, hrv: (Int) -> Double = { 50.0 }): List<RawDay> {
        val first = LocalDate.of(2026, 1, 1)
        return (0 until n).map { i ->
            val d = first.plusDays(i.toLong())
            RawDay(date = d, sleep = night(d), hrv = hrv(i), restingHR = 55.0, respiratoryRate = 14.0)
        }
    }

    private fun minutes(start: Instant, count: Int, bpm: Double) = (0 until count).map { HeartRatePoint(start.plusSeconds(it * 60L), bpm) }

    // Recovery

    @Test fun recoveryIsNullWithoutHrvOrBaseline() {
        val b = ScoreEngine.Ewma(kotlin.math.ln(50.0), 55.0, 14.0, null, 5)
        assertNull(ScoreEngine.recovery(RawDay(LocalDate.now(), hrv = null), b, 90.0))
        assertNull(ScoreEngine.recovery(RawDay(LocalDate.now(), hrv = 50.0), null, 90.0))
    }

    @Test fun recoveryAtBaselineWithFullSleepIs73() {
        val b = ScoreEngine.Ewma(kotlin.math.ln(50.0), 55.0, 14.0, null, 5)
        val (r, _) = ScoreEngine.recovery(RawDay(LocalDate.now(), hrv = 50.0, restingHR = 55.0, respiratoryRate = 14.0), b, 100.0)!!
        assertEquals(73.0, r, 0.0) // 100·σ(−1.5 + 2.494)
    }

    @Test fun higherHrvAndLowerRhrRaiseRecovery() {
        val b = ScoreEngine.Ewma(kotlin.math.ln(50.0), 55.0, 14.0, null, 5)
        fun r(hrv: Double, rhr: Double) = ScoreEngine.recovery(RawDay(LocalDate.now(), hrv = hrv, restingHR = rhr), b, 85.0)!!.first
        assertTrue(r(65.0, 55.0) > r(50.0, 55.0))
        assertTrue(r(50.0, 50.0) > r(50.0, 60.0))
        assertTrue(r(10.0, 80.0) >= 1.0 && r(500.0, 40.0) <= 99.0)
    }

    @Test fun ewmaBaselineHasSevenNightHalfLife() {
        var b = ScoreEngine.updateBaseline(null, RawDay(LocalDate.now(), hrv = 40.0, restingHR = 60.0))
        repeat(7) { b = ScoreEngine.updateBaseline(b, RawDay(LocalDate.now(), hrv = 40.0, restingHR = 70.0)) }
        assertEquals(65.0, b!!.rhr, 1e-9) // half way from 60 to 70 after 7 nights
        assertEquals(8, b!!.nights)
    }

    @Test fun calibrationEndsAfterThreeNights() {
        val scored = ScoreEngine.score(days(6), profile, utc)
        assertNull(scored[0].recovery) // no baseline yet
        assertTrue(scored[2].isCalibrating)
        assertFalse(scored[3].isCalibrating)
    }

    @Test fun healthFlagsNeedVitalsOffBaseline() {
        assertEquals(emptyList<String>(), ScoreEngine.vitalsOutOfRange(VitalsDelta(-10.0, 2.0, 0.3, 0.1, 50.0, 55.0, 14.0)))
        assertEquals(3, ScoreEngine.vitalsOutOfRange(VitalsDelta(-30.0, 6.0, 1.2, 0.1, 50.0, 55.0, 14.0)).size)
    }

    // Strain

    @Test fun zonesAreHeartRateReserve() {
        assertEquals(0, ScoreEngine.zoneOf(0.49))
        assertEquals(1, ScoreEngine.zoneOf(0.5))
        assertEquals(3, ScoreEngine.zoneOf(0.75))
        assertEquals(5, ScoreEngine.zoneOf(0.95))
        assertEquals(0.0, ScoreEngine.loadWeight(0.2), 1e-9)
        assertEquals(0.315, ScoreEngine.loadWeight(0.4), 1e-9)
    }

    @Test fun oneHourInZone3IsAboutTwelve() {
        assertEquals(11.8, ScoreEngine.strainFromLoad(60 * 1.693), 0.1) // WHOOP anchor: 1 h running ≈ 12
    }

    @Test fun strainIsSoftCappedAt21() {
        assertEquals(0.0, ScoreEngine.strainFromLoad(0.0), 1e-9)
        val marathon = ScoreEngine.strainFromLoad(210 * 4.92)
        val two = ScoreEngine.strainFromLoad(420 * 4.92)
        assertTrue(marathon in 19.5..21.0 && two > marathon && two <= 21.0)
        assertEquals(10.0, ScoreEngine.strainFromLoad(ScoreEngine.loadFromStrain(10.0)), 1e-9)
    }

    @Test fun sittingProducesNoStrainButWalkingDoes() {
        val start = Instant.parse("2026-01-01T09:00:00Z")
        val sitting = ScoreEngine.strain(minutes(start, 120, 60.0), 55.0, 190.0, emptyList())
        assertEquals(0.0, sitting.strain, 1e-9)
        assertEquals(120.0, sitting.zoneMinutes.sum(), 1e-9)
        val walking = ScoreEngine.strain(minutes(start, 120, 105.0), 55.0, 190.0, emptyList())
        assertTrue("walking ${walking.strain}", walking.strain in 2.0..9.0)
    }

    @Test fun workoutStrainIsAttributed() {
        val start = Instant.parse("2026-01-01T07:00:00Z")
        val w = WorkoutSummary("w1", "Run", start, start.plusSeconds(3600), false)
        val r = ScoreEngine.strain(minutes(start, 60, 165.0), 55.0, 190.0, listOf(w))
        assertTrue("strain ${r.strain}", r.strain > 12)
        assertEquals(r.strain, r.perWorkout["w1"]!!, 1e-9)
    }

    @Test fun maxHeartRateUsesThirdHighestPeak() {
        val start = Instant.parse("2026-01-01T07:00:00Z")
        val ds = listOf(230.0, 199.0, 197.0, 150.0).mapIndexed { i, peak ->
            RawDay(LocalDate.of(2026, 1, 1 + i), heartRate = listOf(HeartRatePoint(start, peak)))
        }
        assertEquals(197.0, ScoreEngine.robustMaxHeartRate(ds, profile), 1e-9) // the 230 spike is ignored
        assertEquals(profile.maxHeartRate, ScoreEngine.robustMaxHeartRate(ds.drop(1).map { it.copy(heartRate = emptyList()) }, profile), 1e-9)
    }

    @Test fun cycleRunsFromSleepOnsetToNextOnset() {
        val ds = days(3)
        val scored = ScoreEngine.score(ds, profile, utc, now = Instant.parse("2026-01-04T00:00:00Z"))
        assertEquals(ds[1].sleep!!.start, scored[1].cycleStart)
        assertEquals(ds[2].sleep!!.start, scored[1].cycleEnd)
    }

    @Test fun fillGapsInterpolatesUpToTenMinutes() {
        val t = Instant.parse("2026-01-01T00:00:00Z")
        val filled = ScoreEngine.fillGaps(listOf(HeartRatePoint(t, 60.0), HeartRatePoint(t.plusSeconds(300), 80.0)))
        assertEquals(6, filled.size)
        assertEquals(64.0, filled[1].bpm, 1e-9)
        val notFilled = ScoreEngine.fillGaps(listOf(HeartRatePoint(t, 60.0), HeartRatePoint(t.plusSeconds(1200), 80.0)))
        assertEquals(2, notFilled.size)
    }

    @Test fun strainTargetFollowsRecovery() {
        assertEquals(5.0..8.0, ScoreEngine.strainTarget(0.0))
        assertEquals(19.0, ScoreEngine.strainTarget(100.0).endInclusive, 1e-9)
    }

    // Sleep

    @Test fun sleepNeedStrainTermMatchesWhoop() {
        fun extra(s: Double) = ScoreEngine.sleepNeed(471.0, 0.0, s, 0.0).strain
        assertEquals(5.0, extra(6.0), 1.0)
        assertEquals(24.0, extra(13.0), 1.0)
        assertEquals(48.0, extra(17.0), 1.0)
        assertEquals(471.0, ScoreEngine.sleepNeed(471.0, 0.0, 0.0, 0.0).total, 1e-9)
    }

    @Test fun sleepDebtDecaysAndIgnoresUnwornNights() {
        val d = LocalDate.of(2026, 1, 1)
        fun day(asleepH: Double?) = DayScores(RawDay(d, sleep = asleepH?.let { night(d, hours = it) }), sleepNeed = 8 * 3600.0)
        assertEquals(0.296 * 120, ScoreEngine.sleepDebt(listOf(day(6.0))), 1e-6)
        assertEquals(0.296 * 0.375 * 120, ScoreEngine.sleepDebt(listOf(day(null), day(6.0))), 1e-6)
        assertEquals(0.0, ScoreEngine.sleepDebt(listOf(day(9.0))), 1e-9)
    }

    @Test fun identicalNightsGiveTopConsistency() {
        val d = LocalDate.of(2026, 1, 10)
        val nights = (0 until 4).map { night(d.plusDays(it.toLong())) }
        assertEquals(6.334 + 81.1, ScoreEngine.sleepConsistency(nights, utc)!!, 0.01)
        assertNull(ScoreEngine.sleepConsistency(nights.take(3), utc))
    }

    @Test fun shiftedNightsLowerConsistency() {
        val d = LocalDate.of(2026, 1, 10)
        val nights = listOf(22, 1, 20, 23).mapIndexed { i, h -> night(d.plusDays(i.toLong()), bedHour = h, hours = 7.0) }
        assertTrue(ScoreEngine.sleepConsistency(nights, utc)!! < 80)
    }

    @Test fun sleepPerformancePenalisesEfficiencyAndConsistency() {
        assertEquals(75.0, ScoreEngine.sleepPerformance(360.0, 480.0, 90.0, null), 0.0) // classic ratio
        assertEquals(100.0, ScoreEngine.sleepPerformance(480.0, 480.0, 100.0, 100.0), 0.0)
        assertEquals(75.0, ScoreEngine.sleepPerformance(480.0, 480.0, 80.0, 50.0), 0.5)
    }

    // Pipeline

    @Test fun pipelineScoresEveryDayWithSleep() {
        val scored = ScoreEngine.score(days(40) { 45.0 + it % 7 }, profile, utc)
        assertEquals(40, scored.size)
        assertTrue(scored.drop(1).all { it.recovery != null && it.sleepPerformance != null })
        assertNotNull(ScoreEngine.bodyAge(scored, profile))
    }

    @Test fun stressIsCalmAtBaselineAndHighWhenElevated() {
        val start = Instant.parse("2026-01-01T10:00:00Z")
        val base = ScoreEngine.CalmBaseline(70.0, 6.0)
        val calm = ScoreEngine.stress(minutes(start, 60, 70.0), 55.0, 190.0, null, emptyList(), base)
        assertEquals(1.0, calm.first().level, 1e-9)
        val tense = ScoreEngine.stress(minutes(start, 60, 88.0), 55.0, 190.0, null, emptyList(), base)
        assertTrue(tense.first().level >= 2.0)
        val moving = ScoreEngine.stress(minutes(start, 60, 140.0), 55.0, 190.0, null, emptyList(), base)
        assertTrue(moving.isEmpty())
    }

    @Test fun paceOfAgingIsDampedForShortHistories() {
        val start = LocalDate.of(2026, 1, 1)
        // body age falls 0.9 y over 10 weeks: must not extrapolate to an absurd pace
        assertNull(ScoreEngine.paceOfAging((0..10).map { start.plusWeeks(it.toLong()) to 26.2 - 0.09 * it })) // < 6 months
        val hist = (0..30).map { start.plusWeeks(it.toLong()) to 26.2 - 0.03 * it }
        val pace = ScoreEngine.paceOfAging(hist)!!
        assertTrue("pace $pace", pace in 0.5..1.0)
        val flat = (0..52).map { start.plusWeeks(it.toLong()) to 30.0 }
        assertEquals(1.0, ScoreEngine.paceOfAging(flat)!!, 1e-9)
    }
}
