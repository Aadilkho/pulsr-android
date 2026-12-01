package app.pulsr.android.data

import app.pulsr.android.model.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.LocalDate

class DayCacheTest {
    @Test fun roundTripPreservesEveryField() {
        val t = Instant.parse("2026-11-30T22:00:00Z")
        val day = RawDay(
            date = LocalDate.of(2026, 12, 1),
            sleep = SleepSession(listOf(SleepSegment(SleepStage.DEEP, t, t.plusSeconds(3600)), SleepSegment(SleepStage.REM, t.plusSeconds(3600), t.plusSeconds(5400)))),
            hrv = 61.5, restingHR = 52.0, respiratoryRate = null, spo2 = 0.97, vo2Max = 48.2,
            heartRate = listOf(HeartRatePoint(t, 55.0), HeartRatePoint(t.plusSeconds(60), 57.5)),
            steps = 8421.0, activeEnergy = 512.3,
            workouts = listOf(WorkoutSummary("abc", "Running", t, t.plusSeconds(1800), false)),
        )
        val file = File.createTempFile("days", ".bin").apply { deleteOnExit() }
        val cache = DayCache(file)
        cache.write(listOf(day))
        val back = cache.read()
        assertEquals(day, back[day.date])
    }

    @Test fun missingOrCorruptFileReadsEmpty() {
        val file = File.createTempFile("days", ".bin").apply { writeText("garbage"); deleteOnExit() }
        assertTrue(DayCache(file).read().isEmpty())
        assertTrue(DayCache(File("/nonexistent/x.bin")).read().isEmpty())
    }
}
