package app.pulsr.android.engine

import app.pulsr.android.model.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class TrainingLoadTest {
    private val first = LocalDate.of(2026, 1, 1)
    private val hr = listOf(HeartRatePoint(Instant.EPOCH, 60.0))

    private fun days(loads: List<Double?>) = loads.mapIndexed { i, l ->
        DayScores(RawDay(first.plusDays(i.toLong()), heartRate = if (l == null) emptyList() else hr), strainLoad = l ?: 0.0)
    }

    @Test fun steadyLoadIsMaintaining() {
        val s = TrainingLoad.series(days(List(60) { 50.0 }))
        assertEquals(50.0, s.last().fatigue, 1e-6)
        assertEquals(50.0, s.last().fitness, 1e-6)
        assertEquals(TrainingLoad.Status.MAINTAINING, TrainingLoad.status(s))
    }

    @Test fun fatigueReactsFasterThanFitness() {
        val s = TrainingLoad.series(days(List(50) { 50.0 } + List(7) { 120.0 }))
        val p = s.last()
        assertTrue(p.fatigue > p.fitness)
        // After a week at 120 the 7-day average has covered ~63 % of the gap; the 42-day one ~15 %.
        assertEquals(50 + 70 * 0.632, p.fatigue, 1.0)
        assertEquals(50 + 70 * 0.154, p.fitness, 1.0)
        assertTrue(p.form < 0)
        assertEquals(TrainingLoad.Status.OVERREACHING, TrainingLoad.status(s))
    }

    @Test fun aWeekOffIsRecoveringThenDetraining() {
        val rest1 = TrainingLoad.series(days(List(50) { 60.0 } + List(4) { 20.0 }))
        assertEquals(TrainingLoad.Status.RECOVERING, TrainingLoad.status(rest1))
        assertTrue(rest1.last().form > 0)
        val rest3 = TrainingLoad.series(days(List(50) { 60.0 } + List(21) { 5.0 }))
        assertEquals(TrainingLoad.Status.DETRAINING, TrainingLoad.status(rest3))
    }

    @Test fun shortHistoryIsCalibrating() {
        assertEquals(TrainingLoad.Status.CALIBRATING, TrainingLoad.status(TrainingLoad.series(days(List(20) { 50.0 }))))
        // Enough days, but mostly unworn.
        assertEquals(TrainingLoad.Status.CALIBRATING, TrainingLoad.status(TrainingLoad.series(days(List(40) { i -> if (i % 2 == 0) 50.0 else null }))))
    }

    @Test fun unwornDaysDecayAsRestAndShowNoLoad() {
        val s = TrainingLoad.series(days(List(40) { 50.0 } + listOf(null)))
        assertNull(s.last().load)
        assertTrue(s.last().fatigue < 50.0)
    }
}
