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
import kotlin.math.tanh

/**
 * All scoring, as plain functions over [RawDay] values.
 *
 * Functional forms and constants follow the published WHOOP methodology as reverse-engineered and
 * fitted against real WHOOP exports by the openwhoop project (github.com/scandolo/openwhoop,
 * docs/algorithms.md). This is an independent Kotlin implementation of those formulas; see
 * docs/SCORING-ANDROID.md for sources and where Health Connect data forces a deviation.
 */
object ScoreEngine {
    /** Fitted constants (openwhoop calibration, 7 people's WHOOP exports). */
    object Cal {
        const val BASELINE_HALF_LIFE = 7.0
        const val TEMP_HALF_LIFE = 21.0
        const val R_INTERCEPT = -1.5
        const val R_LN_HRV = 3.188
        const val R_RHR = -0.031
        const val R_RESP = -0.077
        const val R_SLEEP = 2.494

        val ZONE_WEIGHTS = doubleArrayOf(0.315, 1.0, 1.0, 1.693, 4.92, 10.827)
        const val STRAIN_A = 4.279
        const val STRAIN_B = 6.959

        const val NEED_DEBT = 0.946
        const val NEED_NAPS = -0.844
        const val NEED_STRAIN_A = 3.439
        const val NEED_STRAIN_B = 0.159
        const val DEBT_WEIGHT = 0.296
        const val DEBT_DECAY = 0.375

        const val PERF_SUFFICIENCY = 0.456
        const val PERF_EFFICIENCY = 0.584
        const val PERF_CONSISTENCY = 0.271
        const val CONS_INTERCEPT = 6.334
        const val CONS_AGREEMENT = 0.811
    }

    /** WHOOP shows a coloured recovery after 3 recoveries. */
    const val CALIBRATION_NIGHTS = 3
    /** Window for the "vs your 30-day average" comparisons and Health Monitor ranges. */
    const val DISPLAY_WINDOW = 30

    // MARK: Pipeline

    /** [days] must be sorted oldest → newest and contiguous. Each day is scored against the days before it. */
    fun score(days: List<RawDay>, profile: UserProfile, zone: ZoneId = ZoneId.systemDefault(), now: Instant = Instant.now()): List<DayScores> {
        val result = mutableListOf<DayScores>()
        val maxHR = robustMaxHeartRate(days, profile)
        var ewma: Ewma? = null
        val calmHr = days.map { calmMinutes(it, profile, maxHR) }

        for ((i, raw) in days.withIndex()) {
            val history = days.subList(max(0, i - DISPLAY_WINDOW), i)

            // 30-day display baselines (HRV in ln space)
            val hrvBase = baseline(history.mapNotNull { it.hrv }.map { ln(it) })
            val rhrBase = baseline(history.mapNotNull { it.restingHR })
            val respBase = baseline(history.mapNotNull { it.respiratoryRate })
            val tempBase = baseline(history.mapNotNull { it.skinTemperature })

            // Physiological cycle: this night's sleep onset → the next night's sleep onset.
            val dayStart = raw.date.atStartOfDay(zone).toInstant()
            val cycleStart = raw.sleep?.start ?: dayStart
            val next = days.getOrNull(i + 1)
            val cycleEnd = next?.sleep?.start ?: next?.date?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.coerceAtMost(now)
                ?: raw.date.plusDays(1).atStartOfDay(zone).toInstant().coerceAtMost(now)
            val neighbours = listOfNotNull(days.getOrNull(i - 1), raw, next)
            val cycleHr = neighbours.flatMap { it.heartRate }.filter { !it.time.isBefore(cycleStart) && it.time.isBefore(cycleEnd) }.sortedBy { it.time }
            val cycleWorkouts = neighbours.flatMap { it.workouts }.distinctBy { it.id }.filter { it.end.isAfter(cycleStart) && it.start.isBefore(cycleEnd) }

            val rhrForStrain = median(days.subList(max(0, i - 13), i + 1).mapNotNull { it.restingHR }) ?: rhrBase?.mean ?: 60.0
            val strainResult = strain(cycleHr, rhrForStrain, maxHR, cycleWorkouts)

            // Sleep need for the night that ended this morning, from the previous cycle's strain and earlier debt.
            val previous = result.lastOrNull()
            val debtMinutes = sleepDebt(result.takeLast(5).reversed())
            val needParts = sleepNeed(profile.sleepGoalHours * 60, debtMinutes, previous?.strain ?: 0.0, 0.0)
            val needSeconds = needParts.total * 60

            var hoursVsNeeded: Double? = null
            var efficiency: Double? = null
            var consistency: Double? = null
            var performance: Double? = null
            raw.sleep?.let { sleep ->
                val recentSleeps = (days.subList(max(0, i - 6), i).mapNotNull { it.sleep } + sleep).takeLast(4)
                hoursVsNeeded = min(1.0, sleep.asleep / needSeconds)
                efficiency = if (sleep.inBed > 0) (sleep.asleep / sleep.inBed).clamped(0.0, 1.0) else null
                consistency = sleepConsistency(recentSleeps, zone)?.div(100)
                performance = sleepPerformance(sleep.asleep / 60, needParts.total, (efficiency ?: 0.9) * 100, consistency?.times(100))
            }

            // Recovery: last night's vitals vs the exponentially weighted baseline *before* tonight.
            val rec = recovery(raw, ewma, performance)
            val vitals = ewma?.let { b ->
                raw.hrv?.let { hrv ->
                    VitalsDelta(
                        hrvPct = 100 * (exp(ln(hrv) - b.lnHrv) - 1),
                        rhr = raw.restingHR?.minus(b.rhr) ?: 0.0,
                        resp = raw.respiratoryRate?.let { r -> b.resp?.let { r - it } },
                        skinTemp = raw.skinTemperature?.let { t -> b.skinTemp?.let { t - it } },
                        baselineHrv = exp(b.lnHrv), baselineRhr = b.rhr, baselineResp = b.resp,
                    )
                }
            }
            val baselineNights = ewma?.nights ?: 0
            ewma = updateBaseline(ewma, raw)

            val stressBaseline = calmBaseline(calmHr.subList(max(0, i - 14), i).flatten().ifEmpty { calmHr[i] })

            result += DayScores(
                raw = raw,
                recovery = rec?.first,
                recoveryParts = rec?.second,
                vitals = vitals,
                healthFlags = vitals?.let(::vitalsOutOfRange).orEmpty(),
                hrvBaseline = hrvBase,
                rhrBaseline = rhrBase,
                respBaseline = respBase,
                tempBaseline = tempBase,
                isCalibrating = rec == null || baselineNights < CALIBRATION_NIGHTS,
                sleepPerformance = performance,
                sleepNeed = needSeconds,
                sleepNeedParts = needParts,
                sleepDebtMinutes = debtMinutes,
                hoursVsNeeded = hoursVsNeeded,
                sleepConsistency = consistency,
                sleepEfficiency = efficiency,
                strain = strainResult.strain,
                strainLoad = strainResult.load,
                zoneMinutes = strainResult.zoneMinutes,
                strengthMinutes = cycleWorkouts.filter { it.isStrength }.sumOf { it.duration } / 60,
                workoutStrain = strainResult.perWorkout,
                stress = stress(raw.heartRate, rhrForStrain, maxHR, raw.sleep, raw.workouts, stressBaseline),
                cycleStart = cycleStart,
                cycleEnd = cycleEnd,
                maxHeartRate = maxHR,
                strainRestingHR = rhrForStrain,
                cycleHeartRate = cycleHr,
            )
        }
        return result
    }

    // MARK: Baselines

    /** Plain mean / SD of recent values; null with fewer than 3 samples. Used for display only. */
    fun baseline(values: List<Double>): Baseline? {
        if (values.size < 3) return null
        val mean = values.average()
        val sd = sqrt(values.sumOf { (it - mean).pow(2) } / (values.size - 1))
        return Baseline(mean, max(sd, 0.01), values.size)
    }

    /** Exponentially weighted personal baseline (7-night half-life; skin temperature 21). */
    data class Ewma(val lnHrv: Double, val rhr: Double, val resp: Double?, val skinTemp: Double?, val nights: Int)

    fun updateBaseline(b: Ewma?, raw: RawDay): Ewma? {
        val hrv = raw.hrv ?: return b
        val lnHrv = ln(hrv)
        if (b == null) {
            val rhr = raw.restingHR ?: return null
            return Ewma(lnHrv, rhr, raw.respiratoryRate, raw.skinTemperature, 1)
        }
        val a = 1 - 0.5.pow(1 / Cal.BASELINE_HALF_LIFE)
        val at = 1 - 0.5.pow(1 / Cal.TEMP_HALF_LIFE)
        fun step(old: Double?, new: Double?, k: Double) = when {
            new == null -> old
            old == null -> new
            else -> old + k * (new - old)
        }
        return Ewma(
            lnHrv = b.lnHrv + a * (lnHrv - b.lnHrv),
            rhr = step(b.rhr, raw.restingHR, a)!!,
            resp = step(b.resp, raw.respiratoryRate, a),
            skinTemp = step(b.skinTemp, raw.skinTemperature, at),
            nights = b.nights + 1,
        )
    }

    // MARK: Recovery (1–99)

    /** recovery = 100·σ(b0 + b1·Δln HRV + b2·ΔRHR + b3·Δresp + b4·sleep performance). */
    fun recovery(raw: RawDay, b: Ewma?, sleepPerformance: Double?): Pair<Double, RecoveryParts>? {
        val hrv = raw.hrv ?: return null
        b ?: return null
        val parts = RecoveryParts(
            intercept = Cal.R_INTERCEPT,
            hrv = Cal.R_LN_HRV * (ln(hrv) - b.lnHrv),
            rhr = Cal.R_RHR * (raw.restingHR?.minus(b.rhr) ?: 0.0),
            resp = Cal.R_RESP * (raw.respiratoryRate?.let { r -> b.resp?.let { r - it } } ?: 0.0),
            // Without a recorded night, assume sleep performance at the population median.
            sleep = Cal.R_SLEEP * min(1.0, (sleepPerformance ?: 80.0) / 100),
        )
        val z = parts.intercept + parts.hrv + parts.rhr + parts.resp + parts.sleep
        return (100 / (1 + exp(-z))).roundToInt().toDouble().clamped(1.0, 99.0) to parts
    }

    /** Several vitals off baseline at once is how illness usually shows up. Not diagnostic. */
    fun vitalsOutOfRange(d: VitalsDelta): List<String> = buildList {
        if (d.rhr >= 5) add("Resting heart rate")
        if (d.hrvPct <= -25) add("Heart rate variability")
        if ((d.resp ?: 0.0) >= 1.0) add("Respiratory rate")
        if (abs(d.skinTemp ?: 0.0) >= 0.6) add("Skin temperature")
    }

    // MARK: Strain (0–21)

    data class StrainResult(val strain: Double, val load: Double, val zoneMinutes: List<Double>, val perWorkout: Map<String, Double>)

    fun hrrFraction(bpm: Double, restingHR: Double, maxHR: Double) = (bpm - restingHR) / max(1.0, maxHR - restingHR)

    /** Zone 0–5 by % of heart-rate reserve: Z1 50–60 … Z5 90–100. */
    fun zoneOf(x: Double): Int = if (x < 0.5) 0 else min(5, floor((x - 0.4) * 10 + 1e-9).toInt()) // epsilon: (0.5 − 0.4)·10 is 0.999…

    /** Load (weighted minutes) of one minute at HRR fraction [x]; below Z1 it ramps from 0 at 20 % to 0.315 at 40 %. */
    fun loadWeight(x: Double): Double =
        if (x >= 0.5) Cal.ZONE_WEIGHTS[zoneOf(x)] else Cal.ZONE_WEIGHTS[0] * ((x - 0.2) / 0.2).clamped(0.0, 1.0)

    fun strainFromLoad(load: Double): Double {
        val s = Cal.STRAIN_A * ln(1 + max(0.0, load) / Cal.STRAIN_B)
        val capped = if (s < 17) s else 17 + 4 * tanh((s - 17) / 4)
        return capped.clamped(0.0, 21.0)
    }

    fun loadFromStrain(strain: Double) = Cal.STRAIN_B * (exp(strain / Cal.STRAIN_A) - 1)

    /** Day strain applies [strainFromLoad] to the whole cycle's load, so workouts combine on the load scale. */
    fun strain(heartRate: List<HeartRatePoint>, restingHR: Double, maxHR: Double, workouts: List<WorkoutSummary>): StrainResult {
        val minutes = fillGaps(heartRate)
        var load = 0.0
        val zones = DoubleArray(6)
        val perWorkout = mutableMapOf<String, Double>()
        for (p in minutes) {
            val x = hrrFraction(p.bpm, restingHR, maxHR)
            zones[zoneOf(x)] += 1.0
            val w = loadWeight(x)
            load += w
            workouts.firstOrNull { it.contains(p.time) }?.let { perWorkout[it.id] = (perWorkout[it.id] ?: 0.0) + w }
        }
        return StrainResult(strainFromLoad(load), load, zones.toList(), perWorkout.mapValues { strainFromLoad(it.value) })
    }

    /**
     * Gellish max HR, raised to the third-highest daily peak of 1-minute heart rate so a single
     * artifact spike cannot deflate every strain score.
     */
    fun robustMaxHeartRate(days: List<RawDay>, profile: UserProfile): Double {
        profile.maxHeartRateOverride?.let { return it.toDouble() }
        val peaks = days.mapNotNull { d -> d.heartRate.maxOfOrNull { it.bpm } }.sortedDescending()
        val third = peaks.getOrNull(2) ?: 0.0
        return max(profile.maxHeartRate, third)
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

    /** Strain Coach: a ±1.5 range centred on 6.5 + 0.11 × recovery. */
    fun strainTarget(recovery: Double?): ClosedFloatingPointRange<Double> {
        val mid = 6.5 + 0.11 * (recovery ?: 50.0)
        return (mid - 1.5)..(mid + 1.5)
    }

    // MARK: Sleep

    /** Unmet need of up to 5 previous nights ([previous] newest first), decayed. Minutes. */
    fun sleepDebt(previous: List<DayScores>): Double {
        var debt = 0.0
        previous.take(5).forEachIndexed { k, d ->
            val asleep = d.raw.sleep?.asleep ?: return@forEachIndexed // a night not worn is not debt
            debt += Cal.DEBT_WEIGHT * Cal.DEBT_DECAY.pow(k) * (d.sleepNeed / 60 - asleep / 60)
        }
        return max(0.0, debt)
    }

    /** need = baseline + 0.946·debt + 3.44·(e^(0.159·strain) − 1) − 0.84·naps, in minutes. */
    fun sleepNeed(baselineMinutes: Double, debtMinutes: Double, previousStrain: Double, napMinutes: Double) = SleepNeedParts(
        baseline = baselineMinutes,
        debt = Cal.NEED_DEBT * debtMinutes,
        strain = Cal.NEED_STRAIN_A * (exp(Cal.NEED_STRAIN_B * max(0.0, previousStrain)) - 1),
        naps = Cal.NEED_NAPS * napMinutes,
    )

    /**
     * WHOOP's definition: how often your sleep/wake state is the same at a given clock time across
     * four consecutive days, on 5-minute slots, mapped onto WHOOP's 0–100 scale.
     */
    fun sleepConsistency(nights: List<SleepSession>, zone: ZoneId = ZoneId.systemDefault()): Double? {
        if (nights.size < 4) return null
        val last4 = nights.takeLast(4).map { s ->
            fun local(t: Instant) = t.epochSecond + zone.rules.getOffset(t).totalSeconds
            local(s.start) to local(s.end)
        }
        var same = 0
        for (m in 0 until 1440 step 5) {
            val states = last4.map { (on, off) ->
                val day = Math.floorDiv(off, 86400L) * 86400
                if (listOf(day - 86400, day).any { b -> b + m * 60 in on until off }) 1 else 0
            }
            if (states.all { it == states[0] }) same++
        }
        return (Cal.CONS_INTERCEPT + Cal.CONS_AGREEMENT * (100.0 * same / 288)).clamped(0.0, 100.0)
    }

    /** Tonight's need: today's cycle strain plus debt including last night. Minutes breakdown. */
    fun tonightNeed(days: List<DayScores>, profile: UserProfile): SleepNeedParts {
        val today = days.lastOrNull()
        return sleepNeed(profile.sleepGoalHours * 60, sleepDebt(days.takeLast(5).reversed()), today?.strain ?: 0.0, 0.0)
    }

    /** WHOOP's 2025 sleep performance; the classic hours-vs-needed ratio until consistency exists. */
    fun sleepPerformance(asleepMinutes: Double, needMinutes: Double, efficiencyPct: Double, consistencyPct: Double?): Double {
        val sufficiency = min(100.0, 100 * asleepMinutes / needMinutes)
        if (consistencyPct == null) return sufficiency.roundToInt().toDouble()
        return (100 - Cal.PERF_SUFFICIENCY * (100 - sufficiency) - Cal.PERF_EFFICIENCY * (100 - efficiencyPct) -
            Cal.PERF_CONSISTENCY * (100 - consistencyPct)).clamped(0.0, 100.0).roundToInt().toDouble()
    }

    /** Suggested bedtime tonight so that sleep need is met before the usual wake-up time. */
    fun recommendedBedtime(days: List<DayScores>, need: Double, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Instant? {
        val recent = days.takeLast(7)
        val wakes = recent.mapNotNull { it.raw.sleep?.end }
        if (wakes.isEmpty()) return null
        val avgMinute = wakes.map { it.atZone(zone).let { z -> (z.hour * 60 + z.minute).toDouble() } }.average()
        val efficiency = recent.mapNotNull { it.sleepEfficiency }.ifEmpty { listOf(0.92) }.average().clamped(0.75, 0.98)
        val wake = today.plusDays(1).atStartOfDay(zone).toInstant().plusSeconds((avgMinute * 60).toLong())
        return wake.minusSeconds((need / efficiency).toLong())
    }

    // MARK: Stress (0–3)

    /** Awake, non-workout, not-moving minutes (below 40 % HRR) — the pool for the calm baseline. */
    fun calmMinutes(raw: RawDay, profile: UserProfile, maxHR: Double): List<Double> {
        val rhr = raw.restingHR ?: 60.0
        return raw.heartRate.filter { p ->
            raw.sleep?.contains(p.time) != true && raw.workouts.none { it.contains(p.time) } && hrrFraction(p.bpm, rhr, maxHR) < 0.4
        }.map { it.bpm }
    }

    data class CalmBaseline(val median: Double, val spread: Double)

    /** Median and IQR-derived spread of calm heart rate over the last 14 days. */
    fun calmBaseline(values: List<Double>): CalmBaseline? {
        if (values.size < 60) return null
        val s = values.sorted()
        fun q(p: Double) = s[((s.size - 1) * p).roundToInt()]
        return CalmBaseline(q(0.5), max(3.0, (q(0.75) - q(0.25)) / 1.349))
    }

    /**
     * Per minute: 1 + 0.8·0.55·z_HR against the calm baseline (typical calm reads 1.0). Health
     * Connect has no per-minute HRV, so the 0.45·z_HRV term is taken as 0. Sleep reads 0.4;
     * workout and moving minutes are not scored. 5-minute smoothing, 15-minute buckets.
     */
    fun stress(heartRate: List<HeartRatePoint>, restingHR: Double, maxHR: Double, sleep: SleepSession?, workouts: List<WorkoutSummary>, base: CalmBaseline?): List<StressPoint> {
        if (heartRate.isEmpty()) return emptyList()
        val median = base?.median ?: (restingHR + 15)
        val spread = base?.spread ?: 8.0
        val scored = heartRate.mapNotNull { p ->
            when {
                sleep != null && sleep.contains(p.time) -> p.time to 0.4
                workouts.any { it.contains(p.time) } -> null
                hrrFraction(p.bpm, restingHR, maxHR) >= 0.4 -> null // moving: exertion is strain, not stress
                else -> p.time to (1 + 0.8 * 0.55 * (p.bpm - median) / spread).clamped(0.0, 3.0)
            }
        }
        val smoothed = scored.mapIndexed { i, (t, _) ->
            val window = scored.subList(max(0, i - 2), min(scored.size, i + 3)).filter { abs(it.first.epochSecond - t.epochSecond) <= 150 }
            t to window.map { it.second }.average()
        }
        val buckets = sortedMapOf<Long, MutableList<Double>>()
        for ((t, v) in smoothed) buckets.getOrPut(floor(t.epochSecond / 900.0).toLong() * 900) { mutableListOf() } += v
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
        val zone23 = recent.sumOf { it.zoneMinutes[1] + it.zoneMinutes[2] } / recent.size * 7
        factors += BodyAgeFactor("Zone 1–2 per week", "${zone23.toInt()} min", (-(zone23 - 150) / 60 * 0.4).clamped(-2.0, 2.0))

        val delta = factors.sumOf { it.years }.clamped(-12.0, 12.0)
        return BodyAgeResult(age, age + delta, factors.sortedBy { it.years })
    }

    /** Body age recomputed weekly (each from the 30 days before it), oldest first. */
    fun bodyAgeHistory(days: List<DayScores>, profile: UserProfile): List<Pair<LocalDate, Double>> {
        val out = mutableListOf<Pair<LocalDate, Double>>()
        var i = days.size - 1
        while (i >= 13) {
            bodyAge(days.subList(0, i + 1), profile)?.let { out += days[i].date to it.bodyAge }
            i -= 7
        }
        return out.reversed()
    }

    /**
     * Pace of aging: body-age years gained per calendar year. History is computed at a fixed
     * chronological age, so its slope is the drift on top of normal aging: pace = 1 + slope,
     * with the slope shrunk toward 0 by span/(span + 1 year) so a few weeks of noise cannot be
     * extrapolated, and kept to a plausible 0.5–1.5×. Null under 26 weeks (WHOOP also uses 6 months).
     */
    fun paceOfAging(history: List<Pair<LocalDate, Double>>): Double? {
        if (history.size < 26) return null
        val xs = history.map { (it.first.toEpochDay() - history.first().first.toEpochDay()) / 365.25 }
        val ys = history.map { it.second }
        val mx = xs.average(); val my = ys.average()
        val sxx = xs.sumOf { (it - mx).pow(2) }
        if (sxx <= 0) return null
        val slope = xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) } / sxx
        val span = xs.last()
        val w = span / (span + 1.0)
        return (1 + w * slope).clamped(0.5, 1.5)
    }

    // MARK: Helpers

    fun median(values: List<Double>): Double? {
        if (values.isEmpty()) return null
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }
}
