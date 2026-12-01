package app.pulsr.android.engine

import app.pulsr.android.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.ln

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

    @Test fun baselineWithNoSamplesReturnsPrior() {
        val b = ScoreEngine.baseline(emptyList(), Baseline(60.0, 5.0, 0))!!
        assertEquals(60.0, b.mean, 1e-9)
        assertEquals(5.0, b.sd, 1e-9)
    }

    @Test fun baselineWithoutPriorNeedsThreeSamples() {
        assertNull(ScoreEngine.baseline(listOf(1.0, 2.0), null))
        assertNotNull(ScoreEngine.baseline(listOf(1.0, 2.0, 3.0), null))
    }

    @Test fun baselineShrinksTowardPrior() {
        // 4 samples of 70 with prior 60 (weight 4) → mean halfway.
        val b = ScoreEngine.baseline(List(4) { 70.0 }, Baseline(60.0, 5.0, 0))!!
        assertEquals(65.0, b.mean, 1e-9)
    }

    @Test fun recoveryIsNullWithoutHrv() {
        val raw = RawDay(LocalDate.now())
        assertNull(ScoreEngine.recovery(raw, Baseline(ln(45.0), 0.3, 0), null, null, null))
    }

    @Test fun higherHrvMeansHigherRecovery() {
        val base = Baseline(ln(50.0), 0.2, 30)
        val low = ScoreEngine.recovery(RawDay(LocalDate.now(), hrv = 35.0), base, null, null, null)!!
        val high = ScoreEngine.recovery(RawDay(LocalDate.now(), hrv = 70.0), base, null, null, null)!!
        assertTrue(high > low)
        assertTrue(low in 1.0..99.0 && high in 1.0..99.0)
    }

    @Test fun recoveryAtBaselineIsYellowToGreen() {
        // z = 0 → sigmoid(0.35) ≈ 58.7 %
        val r = ScoreEngine.recovery(RawDay(LocalDate.now(), hrv = 50.0), Baseline(ln(50.0), 0.2, 30), null, null, null)!!
        assertEquals(58.66, r, 0.05)
    }

    @Test fun strainScaleIsBounded() {
        assertEquals(0.0, ScoreEngine.strainScale(0.0), 1e-9)
        assertTrue(ScoreEngine.strainScale(10_000.0) <= 21.0)
        assertEquals(21 * (1 - Math.exp(-1.0)), ScoreEngine.strainScale(125.0), 1e-9)
    }

    @Test fun restingHeartRateProducesNoStrain() {
        val t0 = Instant.parse("2026-01-01T10:00:00Z")
        val hr = (0 until 120).map { HeartRatePoint(t0.plusSeconds(it * 60L), 60.0) }
        val r = ScoreEngine.strain(hr, 60.0, profile, emptyList())
        assertEquals(0.0, r.strain, 1e-9)
        assertEquals(120.0, r.zoneMinutes.sum(), 1e-9)
    }

    @Test fun hardWorkoutAttributesStrainToWorkout() {
        val t0 = Instant.parse("2026-01-01T10:00:00Z")
        val hr = (0 until 60).map { HeartRatePoint(t0.plusSeconds(it * 60L), 165.0) }
        val w = WorkoutSummary("w1", "Running", t0, t0.plusSeconds(3600), false)
        val r = ScoreEngine.strain(hr, 55.0, profile, listOf(w))
        assertTrue("strain ${r.strain}", r.strain > 10)
        assertEquals(r.strain, r.perWorkout["w1"]!!, 1e-9)
    }

    @Test fun fillGapsInterpolatesUpToTenMinutes() {
        val t0 = Instant.parse("2026-01-01T10:00:00Z")
        val filled = ScoreEngine.fillGaps(listOf(HeartRatePoint(t0, 60.0), HeartRatePoint(t0.plusSeconds(300), 80.0)))
        assertEquals(6, filled.size)
        assertEquals(64.0, filled[1].bpm, 1e-9) // 1 of 5 minutes from 60 → 80
        val notFilled = ScoreEngine.fillGaps(listOf(HeartRatePoint(t0, 60.0), HeartRatePoint(t0.plusSeconds(1800), 80.0)))
        assertEquals(2, notFilled.size)
    }

    @Test fun identicalSleepTimesAreFullyConsistent() {
        val d = LocalDate.of(2026, 1, 10)
        val c = ScoreEngine.consistency(night(d), listOf(night(d.minusDays(1)), night(d.minusDays(2))), utc)!!
        assertEquals(1.0, c, 1e-9)
    }

    @Test fun twoHourShiftIsZeroConsistency() {
        val d = LocalDate.of(2026, 1, 10)
        val c = ScoreEngine.consistency(night(d, bedHour = 0), listOf(night(d.minusDays(1), bedHour = 22)), utc)!!
        assertEquals(0.0, c, 1e-9)
    }

    @Test fun calibrationEndsAfterSevenNights() {
        val scored = ScoreEngine.score(days(10), profile, utc)
        assertTrue(scored[6].isCalibrating)
        assertFalse(scored[7].isCalibrating)
    }

    @Test fun pipelineScoresEveryDayWithSleep() {
        val scored = ScoreEngine.score(days(40) { 45.0 + (it % 5) }, profile, utc)
        assertEquals(40, scored.size)
        assertTrue(scored.all { it.recovery != null && it.sleepPerformance != null })
        assertNotNull(ScoreEngine.bodyAge(scored, profile))
    }

    @Test fun sleepNeedGrowsWithStrainAndDebt() {
        val base = ScoreEngine.sleepNeed(profile, null, emptyList())
        assertEquals(7.75 * 3600, base, 1e-6)
        assertTrue(ScoreEngine.sleepNeed(profile, 18.0, emptyList()) > base)
    }
}
