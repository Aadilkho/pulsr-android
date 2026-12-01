package app.pulsr.android.engine

import app.pulsr.android.model.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * All scoring, as plain functions over [RawDay] values. A line-by-line port of
 * Shared/ScoreEngine.swift; the formulas are documented in docs/ALGORITHMS.md.
 */
object ScoreEngine {
    const val BASELINE_WINDOW = 30
    const val CALIBRATION_NIGHTS = 7

    // MARK: Pipeline

    /** [days] must be sorted oldest → newest. Each day is scored against the days before it. */
    fun score(days: List<RawDay>, profile: UserProfile, zone: ZoneId = ZoneId.systemDefault()): List<DayScores> {
        val result = mutableListOf<DayScores>()
        for ((i, raw) in days.withIndex()) {
            val history = days.subList(max(0, i - BASELINE_WINDOW), i)

            val hrvBase = baseline(history.mapNotNull { it.hrv }.map { ln(it) }, Baseline(ln(45.0), 0.30, 0))
            val rhrBase = baseline(history.mapNotNull { it.restingHR }, Baseline(60.0, 5.0, 0))
            val respBase = baseline(history.mapNotNull { it.respiratoryRate }, Baseline(15.0, 1.0, 0))
            val tempBase = baseline(history.mapNotNull { it.skinTemperature }, null)
            val calibrating = history.count { it.hrv != null } < CALIBRATION_NIGHTS

            val restingForLoad = raw.restingHR ?: rhrBase?.mean ?: 60.0
            val strainResult = strain(raw.heartRate, restingForLoad, profile, raw.workouts)

            val previous = result.lastOrNull()
            val need = sleepNeed(profile, previous?.strain, result.takeLast(3))
            var hoursVsNeeded: Double? = null
            var efficiency: Double? = null
            var consistency: Double? = null
            var performance: Double? = null
            raw.sleep?.let { sleep ->
                val priorSleeps = history.takeLast(4).mapNotNull { it.sleep }
                hoursVsNeeded = min(1.0, sleep.asleep / need)
                efficiency = if (sleep.inBed > 0) sleep.asleep / sleep.inBed else null
                consistency = consistency(sleep, priorSleeps, zone)
                performance = 100 * (0.6 * (hoursVsNeeded ?: 0.0) + 0.2 * (consistency ?: 0.7) + 0.2 * (efficiency ?: 0.85))
            }

            result += DayScores(
                raw = raw,
                recovery = recovery(raw, hrvBase, rhrBase, respBase, performance),
                hrvBaseline = hrvBase,
                rhrBaseline = rhrBase,
                respBaseline = respBase,
                tempBaseline = tempBase,
                isCalibrating = calibrating,
                sleepPerformance = performance,
                sleepNeed = need,
                hoursVsNeeded = hoursVsNeeded,
                sleepConsistency = consistency,
                sleepEfficiency = efficiency,
                strain = strainResult.strain,
                zoneMinutes = strainResult.zoneMinutes,
                strengthMinutes = raw.workouts.filter { it.isStrength }.sumOf { it.duration } / 60,
                workoutStrain = strainResult.perWorkout,
                stress = stress(raw.heartRate, restingForLoad, profile.maxHeartRate, raw.sleep, raw.workouts),
            )
        }
        return result
    }

    // MARK: Baselines

    /** Mean / SD of recent values, shrunk toward a population prior while there are few samples. */
    fun baseline(values: List<Double>, prior: Baseline?): Baseline? {
        val n = values.size.toDouble()
        if (n == 0.0 && prior == null) return null
        val k = 4.0 // prior weight, in "nights"
        val sampleMean = if (n > 0) values.sum() / n else 0.0
        val sampleVar = if (n > 1) values.sumOf { (it - sampleMean).pow(2) } / (n - 1) else 0.0
        if (prior == null) {
            if (n < 3) return null
            return Baseline(sampleMean, max(sqrt(sampleVar), 0.1), values.size)
        }
        val mean = (n * sampleMean + k * prior.mean) / (n + k)
        val variance = ((n - 1).coerceAtLeast(0.0) * sampleVar + k * prior.sd * prior.sd) / (max(n - 1, 0.0) + k)
        return Baseline(mean, max(sqrt(variance), prior.sd * 0.35), values.size)
    }

    // MARK: Recovery (0–100)

    fun recovery(raw: RawDay, hrvBase: Baseline?, rhrBase: Baseline?, respBase: Baseline?, sleepPerformance: Double?): Double? {
        val hrv = raw.hrv ?: return null
        hrvBase ?: return null
        var composite = 0.55 * hrvBase.z(ln(hrv)).clamped(-3.0, 3.0)
        var weight = 0.55
        if (raw.restingHR != null && rhrBase != null) {
            composite += 0.25 * -rhrBase.z(raw.restingHR).clamped(-3.0, 3.0); weight += 0.25
        }
        if (raw.respiratoryRate != null && respBase != null) {
            composite += 0.05 * -abs(respBase.z(raw.respiratoryRate)).clamped(0.0, 3.0); weight += 0.05
        }
        if (sleepPerformance != null) {
            composite += 0.15 * ((sleepPerformance / 100 - 0.85) / 0.12).clamped(-3.0, 2.0); weight += 0.15
        }
        composite /= weight
        return (100 / (1 + exp(-(1.25 * composite + 0.35)))).clamped(1.0, 99.0)
    }

    // MARK: Strain (0–21)

    data class StrainResult(val strain: Double, val zoneMinutes: List<Double>, val perWorkout: Map<String, Double>)

    /** Banister TRIMP accumulated per minute, mapped onto a 0–21 logarithmic scale. */
    fun strain(heartRate: List<HeartRatePoint>, restingHR: Double, profile: UserProfile, workouts: List<WorkoutSummary>): StrainResult {
        val minutes = fillGaps(heartRate)
        val maxHR = profile.maxHeartRate
        val (a, b) = if (profile.sex == Sex.FEMALE) 0.86 to 1.67 else 0.64 to 1.92
        var trimp = 0.0
        val zones = DoubleArray(6)
        val perWorkout = mutableMapOf<String, Double>()

        for (p in minutes) {
            zones[zoneIndex(p.bpm, maxHR)] += 1.0
            val hrr = ((p.bpm - restingHR) / (maxHR - restingHR)).clamped(0.0, 1.0)
            if (hrr < 0.25) continue // sitting and light movement count as rest
            val load = hrr * a * exp(b * hrr)
            trimp += load
            workouts.firstOrNull { it.contains(p.time) }?.let { perWorkout[it.id] = (perWorkout[it.id] ?: 0.0) + load }
        }
        return StrainResult(strainScale(trimp), zones.toList(), perWorkout.mapValues { strainScale(it.value) })
    }

    fun strainScale(trimp: Double) = 21 * (1 - exp(-trimp / 125))

    /** 0 = below zone 1, 1…5 = zones by % of max heart rate (50/60/70/80/90). */
    fun zoneIndex(bpm: Double, maxHR: Double): Int {
        val pct = bpm / maxHR
        return when {
            pct < 0.5 -> 0
            pct < 0.6 -> 1
            pct < 0.7 -> 2
            pct < 0.8 -> 3
            pct < 0.9 -> 4
            else -> 5
        }
    }

    /** Interpolate gaps of up to 10 minutes so sparse sampling still counts as worn time. */
    fun fillGaps(points: List<HeartRatePoint>): List<HeartRatePoint> {
        if (points.size < 2) return points
        val out = ArrayList<HeartRatePoint>(points.size * 2)
        for (i in 0 until points.size - 1) {
            val p = points[i]
            val next = points[i + 1]
            out += p
            val gap = ((next.time.toEpochMilli() - p.time.toEpochMilli()) / 60_000).toInt()
            if (gap <= 1 || gap > 10) continue
            for (m in 1 until gap) {
                val t = m.toDouble() / gap
                out += HeartRatePoint(p.time.plusSeconds(m * 60L), p.bpm + (next.bpm - p.bpm) * t)
            }
        }
        out += points.last()
        return out
    }

    /** Strain range that best matches today's recovery. */
    fun strainTarget(recovery: Double?): ClosedFloatingPointRange<Double> {
        recovery ?: return 10.0..14.0
        return when (RecoveryZone.of(recovery)) {
            RecoveryZone.GREEN -> 14.0..18.0
            RecoveryZone.YELLOW -> 10.0..14.0
            RecoveryZone.RED -> 4.0..10.0
        }
    }

    // MARK: Sleep

    fun sleepNeed(profile: UserProfile, previousStrain: Double?, recent: List<DayScores>): Double {
        var hours = profile.sleepGoalHours
        if (previousStrain != null && previousStrain > 10) hours += (previousStrain - 10) * 0.06
        // Debt is measured against the base goal so it cannot compound night over night.
        val debt = recent.mapNotNull { d -> d.raw.sleep?.asleep?.let { max(0.0, profile.sleepGoalHours * 3600 - it) / 3600 } }.sum()
        hours += min(debt * 0.25, 1.5)
        return hours * 3600
    }

    /** 1 = went to bed and woke up at exactly the same times as the previous nights. */
    fun consistency(sleep: SleepSession, previous: List<SleepSession>, zone: ZoneId = ZoneId.systemDefault()): Double? {
        if (previous.isEmpty()) return null
        fun bedMinute(t: Instant): Double {
            val lt = t.atZone(zone)
            var m = (lt.hour * 60 + lt.minute).toDouble()
            if (m < 12 * 60) m += 24 * 60 // after-midnight bedtimes stay on the same axis
            return m
        }
        fun wakeMinute(t: Instant): Double = t.atZone(zone).let { (it.hour * 60 + it.minute).toDouble() }
        val bedDev = previous.sumOf { abs(bedMinute(it.start) - bedMinute(sleep.start)) } / previous.size
        val wakeDev = previous.sumOf { abs(wakeMinute(it.end) - wakeMinute(sleep.end)) } / previous.size
        return (1 - (bedDev + wakeDev) / 2 / 120).clamped(0.0, 1.0)
    }

    /** Suggested bedtime tonight so that sleep need is met before the usual wake-up time. */
    fun recommendedBedtime(days: List<DayScores>, need: Double, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Instant? {
        val wakes = days.takeLast(7).mapNotNull { it.raw.sleep?.end }
        if (wakes.isEmpty()) return null
        val avgMinute = wakes.map { it.atZone(zone).let { z -> (z.hour * 60 + z.minute).toDouble() } }.average()
        val wake = today.plusDays(1).atStartOfDay(zone).toInstant().plusSeconds((avgMinute * 60).toLong())
        return wake.minusSeconds((need / 0.92).toLong()) // allow for ~8 % time awake in bed
    }

    // MARK: Stress (0–3)

    fun stress(heartRate: List<HeartRatePoint>, restingHR: Double, maxHR: Double, sleep: SleepSession?, workouts: List<WorkoutSummary>): List<StressPoint> {
        if (heartRate.isEmpty()) return emptyList()
        val span = 0.35 * (maxHR - restingHR)
        val buckets = sortedMapOf<Long, MutableList<Double>>()
        for (p in heartRate) {
            val level = when {
                sleep != null && sleep.contains(p.time) -> (0.6 * (p.bpm - restingHR) / span).clamped(0.0, 1.0)
                workouts.any { it.contains(p.time) } -> continue // exertion is strain, not stress
                else -> 3 * ((p.bpm - restingHR - 5) / span).clamped(0.0, 1.0)
            }
            val bucket = floor(p.time.epochSecond / 900.0).toLong() * 900
            buckets.getOrPut(bucket) { mutableListOf() } += level
        }
        return buckets.map { (k, v) -> StressPoint(Instant.ofEpochSecond(k), v.average()) }
    }

    // MARK: Body age

    fun bodyAge(days: List<DayScores>, profile: UserProfile): BodyAgeResult? {
        val recent = days.takeLast(30)
        if (recent.size < 7) return null
        val age = profile.age.toDouble()
        val factors = mutableListOf<BodyAgeFactor>()

        recent.mapNotNull { it.raw.vo2Max }.lastOrNull()?.let { vo2 ->
            val norm = (if (profile.sex == Sex.FEMALE) 43.0 else 50.0) - 0.32 * max(age - 20, 0.0)
            factors += BodyAgeFactor("VO₂ Max", "%.1f".format(vo2), (-(vo2 - norm) * 0.45).clamped(-6.0, 6.0))
        }
        val rhrs = recent.mapNotNull { it.raw.restingHR }
        if (rhrs.isNotEmpty()) {
            val rhr = rhrs.average()
            factors += BodyAgeFactor("Resting Heart Rate", "${rhr.roundToInt()} bpm", ((rhr - 62) * 0.15).clamped(-3.0, 4.0))
        }
        val hrvs = recent.mapNotNull { it.raw.hrv }
        if (hrvs.isNotEmpty()) {
            val hrv = hrvs.average()
            val norm = max(55 - 0.6 * (age - 20), 20.0)
            factors += BodyAgeFactor("Heart Rate Variability", "${hrv.roundToInt()} ms", (-(hrv - norm) * 0.06).clamped(-3.0, 3.0))
        }
        val sleeps = recent.mapNotNull { it.raw.sleep?.asleep }.map { it / 3600 }
        if (sleeps.isNotEmpty()) {
            val avg = sleeps.average()
            factors += BodyAgeFactor("Sleep Duration", "%.1f h".format(avg), if (avg < 7) (7 - avg) * 1.2 else -0.5)
        }
        val cons = recent.mapNotNull { it.sleepConsistency }
        if (cons.isNotEmpty()) {
            val c = cons.average()
            factors += BodyAgeFactor("Sleep Consistency", "${(c * 100).toInt()} %", (0.8 - c) * 4)
        }
        val avgSteps = recent.map { it.raw.steps }.average()
        factors += BodyAgeFactor("Daily Steps", "%,.0f".format(avgSteps), (-(avgSteps - 7000) / 1000 * 0.25).clamped(-1.5, 2.0))
        val zone2 = recent.sumOf { it.zoneMinutes[2] + it.zoneMinutes[3] } / recent.size * 7
        factors += BodyAgeFactor("Zone 2–3 per week", "${zone2.toInt()} min", (-(zone2 - 150) / 60 * 0.4).clamped(-2.0, 2.0))

        val delta = factors.sumOf { it.years }.clamped(-12.0, 12.0)
        return BodyAgeResult(age, age + delta, factors.sortedBy { it.years })
    }
}
