package app.pulsr.android.engine

import app.pulsr.android.model.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

/** Plain-language explanations generated from the scores. Port of Shared/Insights.swift. */
object Insights {
    fun hrvBaselineValue(d: DayScores): Double? = d.hrvBaseline?.let { exp(it.mean) }

    fun hrvChange(d: DayScores): Double? {
        val hrv = d.raw.hrv ?: return null
        val base = hrvBaselineValue(d) ?: return null
        return (hrv - base) / base
    }

    fun headline(d: DayScores): Pair<String, String> {
        val recovery = d.recovery
            ?: return "Waiting for tonight" to "Wear your Helio Strap to sleep and let Zepp sync. Recovery appears once there is overnight heart rate variability."
        val target = ScoreEngine.strainTarget(recovery)
        val targetText = "${target.start.toInt()}–${target.endInclusive.toInt()}"
        val hrvText = hrvChange(d)?.let { change ->
            val pct = abs(change * 100).roundToInt()
            if (change >= 0) "Your HRV is $pct% above your baseline. " else "Your HRV is $pct% below your baseline. "
        } ?: ""
        val calibrating = if (d.isCalibrating) " Pulsr is still learning your baseline, so expect scores to settle over the first week." else ""
        return when (RecoveryZone.of(recovery)) {
            RecoveryZone.GREEN -> "Primed to perform" to "${hrvText}Your body can take on significant exertion — aim for a Strain of $targetText.$calibrating"
            RecoveryZone.YELLOW -> "Maintaining" to "${hrvText}You are functioning normally. A moderate Strain of $targetText keeps you progressing without digging a hole.$calibrating"
            RecoveryZone.RED -> "Prioritize recovery" to "${hrvText}Your body is asking for rest. Keep Strain around $targetText, hydrate, and get to bed early.$calibrating"
        }
    }

    fun sleepSummary(d: DayScores): String {
        val perf = d.sleepPerformance
        val sleep = d.raw.sleep
        if (perf == null || sleep == null) return "No sleep recorded for this night. Wear your strap to bed and open Zepp in the morning so it syncs."
        val weakest = listOf("Hours vs needed" to d.hoursVsNeeded, "Sleep consistency" to d.sleepConsistency, "Sleep efficiency" to d.sleepEfficiency)
            .mapNotNull { (n, v) -> v?.let { n to it } }
            .minByOrNull { it.second }
        val quality = if (perf >= 85) "optimal" else if (perf >= 70) "sufficient" else "poor"
        var text = "You slept ${sleep.asleep.hoursMinutes()} of the ${d.sleepNeed.hoursMinutes()} you needed — performance is $quality."
        if (weakest != null && weakest.second < 0.85) text += " ${weakest.first} has the most room to improve."
        return text
    }

    fun strainSummary(d: DayScores): String = when {
        d.strain < 10 -> "Strain under 10 is light — good for active recovery days."
        d.strain < 14 -> "Strain between 10 and 14 is moderate, building fitness while leaving room to recover."
        d.strain < 18 -> "Strain between 14 and 17.9 is strenuous — your cardiovascular system has been working hard."
        else -> "Strain of 18+ is all out. Make tonight's sleep a priority."
    }

    fun stressSummary(d: DayScores): String {
        val awake = d.stress.filter { p -> d.raw.sleep?.contains(p.time) != true }
        if (awake.isEmpty()) return "No daytime heart rate yet. Stress is estimated from heart rate relative to your resting baseline."
        val low = awake.count { it.level < 1 }
        val high = awake.count { it.level >= 2 }
        var text = if (low * 2 >= awake.size) "Most of your day was spent in the low stress zone." else "A good part of your day was in elevated stress."
        var bestStart: Instant? = null; var bestLen = 0
        var runStart: Instant? = null; var runLen = 0
        for (p in awake) {
            if (p.level >= 2) {
                if (runStart == null) runStart = p.time
                runLen++
                if (runLen > bestLen) { bestLen = runLen; bestStart = runStart }
            } else { runStart = null; runLen = 0 }
        }
        if (bestStart != null && high > 0) text += " Your longest high-stress period started at ${bestStart.shortTime()} and lasted ${bestLen * 15} minutes."
        return text
    }
}

/** Health Monitor: overnight vitals compared to your own normal range. */
object HealthMonitor {
    data class Metric(val name: String, val value: String, val range: String, val inRange: Boolean)

    fun metrics(d: DayScores): List<Metric> {
        val out = mutableListOf<Metric>()
        fun add(name: String, value: Double?, base: Baseline?, fmt: (Double) -> String) {
            value ?: return
            if (base != null) {
                val lo = base.mean - 2 * base.sd
                val hi = base.mean + 2 * base.sd
                out += Metric(name, fmt(value), "${fmt(lo)}–${fmt(hi)}", value in lo..hi)
            } else out += Metric(name, fmt(value), "learning", true)
        }
        val hrv = d.raw.hrv
        val b = d.hrvBaseline
        if (hrv != null && b != null) {
            val lo = exp(b.mean - 2 * b.sd)
            val hi = exp(b.mean + 2 * b.sd)
            out += Metric("Heart Rate Variability", "${hrv.toInt()} ms", "${lo.toInt()}–${hi.toInt()}", hrv in lo..hi)
        }
        add("Resting Heart Rate", d.raw.restingHR, d.rhrBaseline) { "${it.roundToInt()}" }
        add("Respiratory Rate", d.raw.respiratoryRate, d.respBaseline) { it.oneDecimal() }
        d.raw.spo2?.let { out += Metric("Blood Oxygen", "${(it * 100).toInt()}%", "95–100%", it >= 0.94) }
        return out
    }
}

// MARK: Formatting helpers

fun Double.hoursMinutes(): String {
    val total = (this / 60).roundToInt()
    return "%d:%02d".format(total / 60, total % 60)
}

fun Double.oneDecimal(): String = "%.1f".format(this)

private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
fun Instant.shortTime(zone: ZoneId = ZoneId.systemDefault()): String = timeFmt.format(atZone(zone))
