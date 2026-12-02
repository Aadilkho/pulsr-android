package app.pulsr.android.engine

import app.pulsr.android.data.dedupeWorkouts
import app.pulsr.android.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class TrendsTest {
    private val first = LocalDate.of(2026, 1, 1)

    /** 44 days of flat-ish data with day-to-day noise; [hrv] lets a test shift the recent window. */
    private fun days(hrv: (Int) -> Double, rhr: (Int) -> Double = { 55.0 + (it % 3 - 1) }) = (0 until 44).map { i ->
        DayScores(RawDay(first.plusDays(i.toLong()), hrv = hrv(i), restingHR = rhr(i)))
    }

    private fun noisy(i: Int, base: Double) = base + listOf(-3.0, 1.0, 2.0, -1.0, 0.0, 3.0, -2.0)[i % 7]

    @Test fun stableDataRaisesNoAlerts() {
        assertTrue(Trends.detect(days({ noisy(it, 60.0) })).isEmpty())
    }

    @Test fun hrvDropInLastTwoWeeksIsFlaggedAsWorse() {
        val alerts = Trends.detect(days({ i -> noisy(i, if (i >= 30) 48.0 else 60.0) }))
        val a = alerts.single { it.spec.key == "hrv" }
        assertEquals(false, a.good)
        assertTrue(a.headline, a.headline.startsWith("HRV down 2") && a.headline.endsWith("% over 2 weeks"))
        assertEquals(44, a.series.size)
    }

    @Test fun risingRestingHeartRateIsWorseFallingIsBetter() {
        val up = Trends.detect(days({ noisy(it, 60.0) }, { i -> if (i >= 30) 60.0 + (i % 3 - 1) else 55.0 + (i % 3 - 1) })).single { it.spec.key == "rhr" }
        assertEquals(false, up.good)
        assertEquals("Resting HR up 5 bpm over 2 weeks", up.headline)
        val down = Trends.detect(days({ noisy(it, 60.0) }, { i -> if (i >= 30) 51.0 + (i % 3 - 1) else 55.0 + (i % 3 - 1) })).single { it.spec.key == "rhr" }
        assertEquals(true, down.good)
    }

    @Test fun smallChangesBelowTheFloorAreIgnored() {
        // 1 bpm is under the 2 bpm floor, however consistent it is.
        val alerts = Trends.detect(days({ noisy(it, 60.0) }, { i -> if (i >= 30) 56.0 else 55.0 }))
        assertTrue(alerts.none { it.spec.key == "rhr" })
    }

    @Test fun tooLittleHistoryRaisesNothing() {
        assertTrue(Trends.detect(days({ i -> if (i >= 30) 30.0 else 60.0 }).takeLast(20)).isEmpty())
    }

    @Test fun bedtimeWrapsAroundMidnight() {
        fun day(bedHour: Int, bedMin: Int): DayScores {
            val start = first.minusDays(1).atTime(bedHour, bedMin).toInstant(java.time.ZoneOffset.UTC)
            return DayScores(RawDay(first, sleep = SleepSession(listOf(SleepSegment(SleepStage.CORE, start, start.plusSeconds(8 * 3600))))))
        }
        assertEquals(-0.5, Trends.bedtimeHour(day(23, 30), java.time.ZoneOffset.UTC)!!, 1e-9)
        assertEquals(0.75, Trends.bedtimeHour(day(0, 45), java.time.ZoneOffset.UTC)!!, 1e-9)
    }

    @Test fun unfinishedTodayDoesNotDragStepsDown() {
        val list = (0 until 44).map { i -> DayScores(RawDay(first.plusDays(i.toLong()), steps = if (i == 43) 400.0 else noisy(i, 60.0) * 150)) }
        assertTrue(Trends.detect(list, lastDayInProgress = true).none { it.spec.key == "steps" })
    }

    // Coach

    private fun scored(recovery: Double, strain: Double, date: LocalDate) = DayScores(RawDay(date), recovery = recovery, strain = strain)

    @Test fun followedComparesStrainWithTarget() {
        // Recovery 50 → target 12.0 ± 1.5
        assertEquals(Coach.Followed.IN, Coach.followed(scored(50.0, 12.0, first)))
        assertEquals(Coach.Followed.OVER, Coach.followed(scored(50.0, 15.0, first)))
        assertEquals(Coach.Followed.UNDER, Coach.followed(scored(50.0, 5.0, first)))
        assertNull(Coach.followed(DayScores(RawDay(first))))
    }

    @Test fun summaryComparesNextMorningRecovery() {
        // Alternate: on-target day → next 70; over-target day → next 40.
        val list = (0 until 14).map { i ->
            val onTarget = i % 2 == 0
            scored(if (i == 0) 50.0 else if (onTarget) 40.0 else 70.0, 0.0, first.plusDays(i.toLong()))
        }.mapIndexed { i, d ->
            val t = ScoreEngine.strainTarget(d.recovery)
            d.copy(strain = if (i % 2 == 0) (t.start + t.endInclusive) / 2 else t.endInclusive + 3)
        }
        val s = Coach.summary(list)!!
        assertEquals(70.0, s[Coach.Followed.IN]!!.average, 1e-9)
        assertEquals(40.0, s[Coach.Followed.OVER]!!.average, 1e-9)
        assertNull(s[Coach.Followed.UNDER])
    }

    @Test fun effortImpactSplitsByRpe() {
        fun w(id: String, date: LocalDate) = WorkoutSummary(id, "Run", date.atStartOfDay().toInstant(java.time.ZoneOffset.UTC), date.atStartOfDay().plusHours(1).toInstant(java.time.ZoneOffset.UTC), false)
        val list = (0 until 8).map { i ->
            val date = first.plusDays(i.toLong())
            DayScores(RawDay(date, workouts = if (i < 7) listOf(w("w$i", date)) else emptyList()), recovery = if (i % 2 == 1) 45.0 else 75.0)
        }
        // Even days are hard (next day recovery 45), odd days easy (next day 75).
        val rpe = (0 until 7).associate { "w$it" to if (it % 2 == 0) 8 else 4 }
        val e = Coach.effortImpact(list, rpe)!!
        assertEquals(45.0, e.hard, 1e-9)
        assertEquals(75.0, e.easy, 1e-9)
    }

    // Workout de-duplication

    @Test fun duplicateWorkoutFromSecondAppIsDropped() {
        val t = Instant.parse("2026-01-05T07:00:00Z")
        fun w(id: String, src: String, startMin: Long, mins: Long) = WorkoutSummary(id, "Run", t.plusSeconds(startMin * 60), t.plusSeconds((startMin + mins) * 60), false, source = src)
        val out = dedupeWorkouts(listOf(
            w("z1", "zepp", 0, 40), w("s1", "samsung", 1, 39), // same run
            w("z2", "zepp", 600, 30),                           // another day-part, only Zepp
            w("s2", "samsung", 900, 20),                        // only Samsung: kept
        ))
        assertEquals(listOf("z1", "z2", "s2"), out.map { it.id })
    }

    @Test fun backToBackWorkoutsFromTheSameAppAreKept() {
        val t = Instant.parse("2026-01-05T07:00:00Z")
        val a = WorkoutSummary("a", "Strength", t, t.plusSeconds(1800), true, source = "zepp")
        val b = WorkoutSummary("b", "Run", t.plusSeconds(1500), t.plusSeconds(3600), false, source = "zepp")
        assertEquals(2, dedupeWorkouts(listOf(a, b)).size)
    }
}
