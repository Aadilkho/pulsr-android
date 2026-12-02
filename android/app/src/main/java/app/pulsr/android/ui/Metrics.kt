package app.pulsr.android.ui

import androidx.compose.ui.graphics.Color
import app.pulsr.android.data.UiState
import app.pulsr.android.model.DayScores
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Every metric that can appear as a Key Statistics tile or in Trends. [absoluteDelta] metrics
 * compare in their own unit (bpm, rpm, °C); the rest in percent.
 */
enum class Metric(
    val key: String,
    val title: String,
    val unit: String?,
    val higherIsBetter: Boolean?,
    val absoluteDelta: Boolean,
    val value: (DayScores) -> Double?,
    val format: (Double) -> String,
) {
    RECOVERY("recovery", "Recovery", "%", true, false, { it.recovery }, { "${it.roundToInt()}" }),
    SLEEP_PERF("sleepPerf", "Sleep Performance", "%", true, false, { it.sleepPerformance }, { "${it.roundToInt()}" }),
    STRAIN("strain", "Day Strain", null, null, true, { it.strain }, { "%.1f".format(it) }),
    HRV("hrv", "HRV", "ms", true, false, { it.raw.hrv }, { "${it.roundToInt()}" }),
    RHR("rhr", "Resting HR", "bpm", false, true, { it.raw.restingHR }, { "${it.roundToInt()}" }),
    RESP("resp", "Respiratory Rate", "rpm", null, true, { it.raw.respiratoryRate }, { "%.1f".format(it) }),
    SPO2("spo2", "Blood Oxygen", "%", true, true, { it.raw.spo2?.times(100) }, { "${it.roundToInt()}" }),
    SKIN_TEMP("temp", "Skin Temp", "°C", null, true, { it.raw.skinTemperature }, { "%+.1f".format(it) }),
    SLEEP_HOURS("sleepHours", "Hours of Sleep", null, true, false, { it.raw.sleep?.asleep?.div(3600) }, { "%d:%02d".format(it.toInt(), ((it % 1) * 60).roundToInt().coerceAtMost(59)) }),
    SLEEP_NEED("sleepNeed", "Sleep Needed", null, null, false, { it.sleepNeed / 3600 }, { "%d:%02d".format(it.toInt(), ((it % 1) * 60).roundToInt().coerceAtMost(59)) }),
    STEPS("steps", "Steps", null, true, false, { it.raw.steps.takeIf { s -> s > 0 } }, { "%,d".format(it.roundToInt()) }),
    CALORIES("calories", "Active Calories", "kcal", null, false, { it.raw.activeEnergy.takeIf { c -> c > 0 } }, { "%,d".format(it.roundToInt()) }),
    VO2("vo2", "VO₂ Max", null, true, true, { it.raw.vo2Max }, { "%.1f".format(it) }),
    STRESS("stress", "Avg Stress", null, false, true, { d ->
        d.stress.filter { p -> d.raw.sleep?.contains(p.time) != true }.map { it.level }.takeIf { it.isNotEmpty() }?.average()
    }, { "%.1f".format(it) }),
    DEEP("deep", "Deep Sleep", "min", true, false, { d -> d.raw.sleep?.takeIf { it.hasStages }?.duration(app.pulsr.android.model.SleepStage.DEEP)?.div(60) }, { "${it.roundToInt()}" }),
    REM("rem", "REM Sleep", "min", true, false, { d -> d.raw.sleep?.takeIf { it.hasStages }?.duration(app.pulsr.android.model.SleepStage.REM)?.div(60) }, { "${it.roundToInt()}" }),
    CONSISTENCY("consistency", "Sleep Consistency", "%", true, false, { it.sleepConsistency?.times(100) }, { "${it.roundToInt()}" }),
    BEDTIME("bedtime", "Bedtime", null, false, true, { app.pulsr.android.engine.Trends.bedtimeHour(it) }, { h ->
        val m = (((h + 24) % 24) * 60).roundToInt() % (24 * 60); "%02d:%02d".format(m / 60, m % 60)
    }),
    ;

    fun color(v: Double?): Color = when (this) {
        RECOVERY -> P.recovery(v)
        SLEEP_PERF, SLEEP_HOURS, SLEEP_NEED, DEEP, REM, CONSISTENCY, BEDTIME -> P.sleep
        STRAIN, CALORIES, STEPS -> P.strain
        STRESS -> v?.let { P.stress(it) } ?: P.stressLow
        RHR -> Color(0xFFFF7A85)
        HRV -> P.neutralBlue
        else -> if (P.isLight) Color(0xFF6B7390) else Color(0xFFB8C4CC)
    }

    /** Value for the selected day, the average of the 30 days before it, and the change label. */
    data class Comparison(val value: Double?, val average: Double?, val change: Double?, val changeText: String)

    fun compare(s: UiState): Comparison {
        val days = s.window(31)
        val today = days.lastOrNull()?.let(value)
        val avg = days.dropLast(1).mapNotNull(value).takeIf { it.size >= 3 }?.average()
        if (today == null || avg == null) return Comparison(today, avg, null, "")
        return if (absoluteDelta) {
            val d = today - avg
            Comparison(today, avg, d, if (abs(d) < 10) "%.1f".format(abs(d)) else "${abs(d).roundToInt()}")
        } else {
            val pct = if (avg == 0.0) 0.0 else (today - avg) / avg * 100
            Comparison(today, avg, pct, "${abs(pct).roundToInt()}%")
        }
    }

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: RECOVERY
        /** Tiles on Home, in order. Ones without data are hidden. */
        val dashboard = listOf(HRV, RHR, RESP, SPO2, SLEEP_HOURS, STEPS, CALORIES, STRESS, VO2, SKIN_TEMP)
    }
}
