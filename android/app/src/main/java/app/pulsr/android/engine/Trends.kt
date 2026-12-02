package app.pulsr.android.engine

import app.pulsr.android.model.DayScores
import app.pulsr.android.model.SleepStage
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Proactive trend alerts: compares the last 14 days of each metric with the 30 days before them
 * and surfaces changes that are both large in absolute terms and unusual for you.
 */
object Trends {
    const val RECENT = 14
    const val PRIOR = 30
    const val MIN_RECENT = 7
    const val MIN_PRIOR = 10
    /** Recent mean must sit at least this many of your usual day-to-day SDs from the prior mean. */
    const val MIN_EFFECT = 0.6

    enum class Unit { MINUTES, HOURS, PERCENT, BPM, RPM, POINTS, COUNT, CLOCK }

    data class Spec(
        val key: String,
        val title: String,
        /** true = up is good, false = up is bad, null = neutral. */
        val higherIsBetter: Boolean?,
        /** Smallest change worth mentioning: absolute, or a fraction of the prior mean when [relative]. */
        val minDelta: Double,
        val relative: Boolean,
        val unit: Unit,
        val value: (DayScores) -> Double?,
        val ifWorse: String,
        val ifBetter: String,
        /** Builds up over the day (steps, strain, stress), so an unfinished today would read low. */
        val accumulates: Boolean = false,
    )

    data class Alert(
        val spec: Spec,
        val recent: Double,
        val prior: Double,
        val effect: Double,
        /** true = improving, false = worsening, null = neutral change. */
        val good: Boolean?,
        val headline: String,
        val advice: String,
        /** Up to RECENT+PRIOR values, oldest first; the last RECENT are the recent window. */
        val series: List<Double?>,
    )

    private fun stageMin(d: DayScores, st: SleepStage) = d.raw.sleep?.takeIf { it.hasStages }?.duration(st)?.div(60)

    /** Hours from midnight, so 23:30 → −0.5 and 00:45 → 0.75. */
    fun bedtimeHour(d: DayScores, zone: ZoneId = ZoneId.systemDefault()): Double? = d.raw.sleep?.start?.atZone(zone)?.let {
        val h = it.hour + it.minute / 60.0
        if (h >= 12) h - 24 else h
    }

    fun daytimeStress(d: DayScores): Double? =
        d.stress.filter { p -> d.raw.sleep?.contains(p.time) != true }.map { it.level }.takeIf { it.size >= 8 }?.average()

    val specs = listOf(
        Spec("deep", "Deep sleep", true, 8.0, false, Unit.MINUTES, { stageMin(it, SleepStage.DEEP) },
            "Deep sleep happens early in the night. A regular bedtime, a cool room and no alcohol in the 3 hours before bed help most.",
            "Whatever you changed is helping your most physically restorative sleep."),
        Spec("rem", "REM sleep", true, 10.0, false, Unit.MINUTES, { stageMin(it, SleepStage.REM) },
            "REM builds in the last hours of the night, so a short night costs it first. Protect your wake-up time and get to bed earlier.",
            "More REM usually means longer, less interrupted nights."),
        Spec("sleepHours", "Sleep", true, 0.33, false, Unit.HOURS, { d -> d.raw.sleep?.asleep?.div(3600) },
            "You're sleeping less than usual. Use the Sleep Planner bedtime for a few nights to pay the debt back.",
            "You're sleeping more than usual. Recovery usually follows within a few days."),
        Spec("hrv", "HRV", true, 0.08, true, Unit.PERCENT, { it.raw.hrv },
            "A falling HRV usually means accumulated strain, poor sleep, alcohol or illness. Consider a few lighter days.",
            "Rising HRV is the clearest sign your fitness and recovery are improving."),
        Spec("rhr", "Resting HR", false, 2.0, false, Unit.BPM, { it.raw.restingHR },
            "A rising resting heart rate often means fatigue, illness coming on, late meals or alcohol. Ease off and watch it.",
            "A falling resting heart rate usually reflects better fitness."),
        Spec("resp", "Respiratory rate", false, 0.6, false, Unit.RPM, { it.raw.respiratoryRate },
            "Your breathing rate during sleep is up. This can be an early sign of illness, so watch for other symptoms.",
            "Your breathing rate during sleep is back down."),
        Spec("consistency", "Sleep consistency", true, 0.07, false, Unit.PERCENT, { it.sleepConsistency },
            "Your sleep and wake times are drifting. Going to bed within the same 30-minute window improves sleep quality.",
            "Your sleep schedule is more regular. Keep it up."),
        Spec("bedtime", "Bedtime", false, 0.5, false, Unit.CLOCK, { bedtimeHour(it) },
            "You're going to bed later than usual. Later bedtimes tend to cut deep sleep and push up resting heart rate.",
            "You're going to bed earlier than usual."),
        Spec("steps", "Steps", true, 0.15, true, Unit.COUNT, { d -> d.raw.steps.takeIf { it > 0 } },
            "You're moving less than usual. A daily walk is the easiest way to win it back.",
            "You're moving more than usual.", accumulates = true),
        Spec("strain", "Strain", null, 1.5, false, Unit.POINTS, { it.strain.takeIf { s -> s > 0 } },
            "Your training load has dropped. Fine for a planned rest block; otherwise there's room to push.",
            "Your training load is up. Watch Recovery so it doesn't slide.", accumulates = true),
        Spec("stress", "Daytime stress", false, 0.25, false, Unit.POINTS, ::daytimeStress,
            "Your days are running more stressed than usual. Short walks and breathing breaks bring it down.",
            "Your days are calmer than usual.", accumulates = true),
    )

    /**
     * Alerts as of [days].last(), strongest first. Pass [lastDayInProgress] when the last day is
     * today, so metrics that build up over the day skip it instead of reading low.
     */
    fun detect(days: List<DayScores>, limit: Int = 3, lastDayInProgress: Boolean = false): List<Alert> {
        if (days.size < RECENT + MIN_PRIOR) return emptyList()
        val window = days.takeLast(RECENT + PRIOR)
        return specs.mapNotNull { sp -> check(sp, window, lastDayInProgress) }.sortedByDescending { abs(it.effect) }.take(limit)
    }

    private fun check(sp: Spec, window: List<DayScores>, lastDayInProgress: Boolean): Alert? {
        val series = window.map(sp.value).let { if (sp.accumulates && lastDayInProgress) it.dropLast(1) + null else it }
        val recent = series.takeLast(RECENT).filterNotNull()
        val prior = series.dropLast(RECENT).filterNotNull()
        if (recent.size < MIN_RECENT || prior.size < MIN_PRIOR) return null
        val r = recent.average(); val p = prior.average()
        val sd = sqrt(prior.sumOf { (it - p) * (it - p) } / (prior.size - 1)).coerceAtLeast(1e-6)
        val delta = r - p
        val effect = delta / sd
        val minDelta = if (sp.relative) sp.minDelta * abs(p) else sp.minDelta
        if (abs(delta) < minDelta || abs(effect) < MIN_EFFECT) return null
        val up = delta > 0
        val good = sp.higherIsBetter?.let { it == up }
        val advice = when (good) { true -> sp.ifBetter; false -> sp.ifWorse; null -> if (up) sp.ifBetter else sp.ifWorse }
        return Alert(sp, r, p, effect, good, headline(sp, delta, p), advice, series)
    }

    fun headline(sp: Spec, delta: Double, prior: Double): String {
        val up = delta > 0
        val dir = if (sp.unit == Unit.CLOCK) (if (up) "later" else "earlier") else if (up) "up" else "down"
        val amount = when (sp.unit) {
            Unit.MINUTES -> "${abs(delta).roundToInt()} min"
            Unit.HOURS, Unit.CLOCK -> "${(abs(delta) * 60).roundToInt()} min"
            Unit.PERCENT -> if (sp.relative) "${(abs(delta) / abs(prior) * 100).roundToInt()}%" else "${(abs(delta) * 100).roundToInt()} pts"
            Unit.BPM -> "${abs(delta).roundToInt()} bpm"
            Unit.RPM -> "%.1f rpm".format(abs(delta))
            Unit.POINTS -> "%.1f".format(abs(delta))
            Unit.COUNT -> "${(abs(delta) / abs(prior) * 100).roundToInt()}%"
        }
        return "${sp.title} $dir $amount over 2 weeks"
    }
}

/** The daily coach note, kept as a function of the day so past notes can be re-read in the archive. */
object Coach {
    data class Note(val title: String, val body: String)

    fun note(d: DayScores, bedtime: String? = null): Note {
        val rec = d.recovery
        val target = ScoreEngine.strainTarget(rec)
        val title = when (rec?.let { app.pulsr.android.model.RecoveryZone.of(it) }) {
            app.pulsr.android.model.RecoveryZone.GREEN -> "You're primed today"
            app.pulsr.android.model.RecoveryZone.YELLOW -> "A steady day"
            app.pulsr.android.model.RecoveryZone.RED -> "Take it easy today"
            null -> "Waiting for tonight"
        }
        val sleepText = d.raw.sleep?.let { "a ${it.asleep.hoursMinutes()} night" }
        val hrvText = Insights.hrvChange(d)?.let { c -> if (c >= 0) "HRV ${(c * 100).roundToInt()}% above normal" else "HRV ${(-c * 100).roundToInt()}% below normal" }
        val body = if (rec == null) Insights.headline(d).second else buildString {
            append("Recovery is ${rec.roundToInt()}%")
            listOfNotNull(sleepText, hrvText).takeIf { it.isNotEmpty() }?.let { append(" after ${it.joinToString(" and ")}") }
            append(". ")
            append(
                when (app.pulsr.android.model.RecoveryZone.of(rec)) {
                    app.pulsr.android.model.RecoveryZone.GREEN -> "A hard session fits. Aim for strain ${target.start.oneDecimal()}–${target.endInclusive.oneDecimal()}."
                    app.pulsr.android.model.RecoveryZone.YELLOW -> "Train moderately, around ${target.start.oneDecimal()}–${target.endInclusive.oneDecimal()} strain."
                    app.pulsr.android.model.RecoveryZone.RED -> "A walk or easy mobility fits. Keep strain under ${target.endInclusive.oneDecimal()}."
                }
            )
            bedtime?.let { append(" Bed by $it gets you a full night.") }
        }
        return Note(title, body)
    }

    enum class Followed { UNDER, IN, OVER }

    /** Did the day's strain land in the recommended range? */
    fun followed(d: DayScores): Followed? {
        if (d.recovery == null) return null
        val t = ScoreEngine.strainTarget(d.recovery)
        return when {
            d.strain < t.start -> Followed.UNDER
            d.strain > t.endInclusive -> Followed.OVER
            else -> Followed.IN
        }
    }

    data class Group(val average: Double, val count: Int)

    /**
     * Next-morning recovery after days under, in and over the strain target. Groups with fewer
     * than 3 days are left out; null unless at least two groups remain to compare.
     */
    fun summary(days: List<DayScores>): Map<Followed, Group>? {
        val by = mutableMapOf<Followed, MutableList<Double>>()
        for (i in 0 until days.size - 1) {
            val next = days[i + 1].recovery ?: continue
            val f = followed(days[i]) ?: continue
            by.getOrPut(f) { mutableListOf() } += next
        }
        val groups = by.filterValues { it.size >= 3 }.mapValues { (_, v) -> Group(v.average(), v.size) }
        return groups.takeIf { it.size >= 2 }
    }

    data class EffortImpact(val hard: Double, val hardCount: Int, val easy: Double, val easyCount: Int)

    /** Next-morning recovery after days with a workout you rated 7+ vs days rated 6 or less. Needs 2 of each. */
    fun effortImpact(days: List<DayScores>, rpe: Map<String, Int>): EffortImpact? {
        val hard = mutableListOf<Double>(); val easy = mutableListOf<Double>()
        for (i in 0 until days.size - 1) {
            val next = days[i + 1].recovery ?: continue
            val max = days[i].raw.workouts.mapNotNull { rpe[it.id] }.maxOrNull() ?: continue
            if (max >= 7) hard += next else easy += next
        }
        if (hard.size < 2 || easy.size < 2) return null
        return EffortImpact(hard.average(), hard.size, easy.average(), easy.size)
    }
}
