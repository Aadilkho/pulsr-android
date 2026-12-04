package app.pulsr.android.model

import java.time.Instant
import java.time.LocalDate
import kotlin.math.max

// Port of Shared/Models.swift. Durations are seconds (Double) to keep the formulas identical.

enum class SleepStage(val title: String, val depth: Int) {
    AWAKE("Awake", 0), REM("REM", 1), CORE("Light", 2), DEEP("Deep", 3), ASLEEP("Asleep", 2)
}

data class SleepSegment(val stage: SleepStage, val start: Instant, val end: Instant) {
    val duration: Double get() = (end.toEpochMilli() - start.toEpochMilli()) / 1000.0
}

data class SleepSession(val segments: List<SleepSegment>) {
    val start: Instant get() = segments.minOf { it.start }
    val end: Instant get() = segments.maxOf { it.end }
    val inBed: Double get() = (end.toEpochMilli() - start.toEpochMilli()) / 1000.0
    val asleep: Double get() = segments.filter { it.stage != SleepStage.AWAKE }.sumOf { it.duration }
    val hasStages: Boolean get() = segments.any { it.stage == SleepStage.REM || it.stage == SleepStage.CORE || it.stage == SleepStage.DEEP }

    fun duration(stage: SleepStage): Double = segments.filter { it.stage == stage }.sumOf { it.duration }

    /** Deep + REM share of total sleep. */
    val restorativeShare: Double?
        get() = if (!hasStages || asleep <= 0) null else (duration(SleepStage.DEEP) + duration(SleepStage.REM)) / asleep

    fun contains(t: Instant) = !t.isBefore(start) && !t.isAfter(end)
}

data class HeartRatePoint(val time: Instant, val bpm: Double)

data class WorkoutSummary(
    val id: String,
    val name: String,
    val start: Instant,
    val end: Instant,
    val isStrength: Boolean,
    val energyKcal: Double? = null,
    /** Package of the app that wrote it to Health Connect. */
    val source: String = "",
) {
    val duration: Double get() = (end.toEpochMilli() - start.toEpochMilli()) / 1000.0
    fun contains(t: Instant) = !t.isBefore(start) && !t.isAfter(end)
}

data class RawDay(
    val date: LocalDate,
    val sleep: SleepSession? = null,          // the night that ended on this day's morning
    val hrv: Double? = null,                  // ms, RMSSD from Health Connect (Apple uses SDNN)
    val restingHR: Double? = null,            // bpm
    val respiratoryRate: Double? = null,      // breaths / min, during sleep
    val skinTemperature: Double? = null,      // °C delta; Zepp does not export this yet
    val spo2: Double? = null,                 // 0..1
    val heartRate: List<HeartRatePoint> = emptyList(), // ~1 per minute
    val steps: Double = 0.0,
    val activeEnergy: Double = 0.0,           // kcal
    val workouts: List<WorkoutSummary> = emptyList(),
    val vo2Max: Double? = null,
)

// MARK: Computed scores

enum class RecoveryZone {
    RED, YELLOW, GREEN;

    companion object {
        fun of(recovery: Double) = if (recovery >= 67) GREEN else if (recovery >= 34) YELLOW else RED
    }
}

data class StressPoint(val time: Instant, val level: Double) // 0..3

enum class StressLevel(val title: String) {
    LOW("Low"), MEDIUM("Medium"), HIGH("High");

    companion object {
        fun of(v: Double) = if (v < 1) LOW else if (v < 2) MEDIUM else HIGH
    }
}

data class Baseline(val mean: Double, val sd: Double, val samples: Int) {
    fun z(value: Double) = (value - mean) / max(sd, 0.0001)
}

data class DayScores(
    val raw: RawDay,
    val recovery: Double? = null,
    val hrvBaseline: Baseline? = null,
    val rhrBaseline: Baseline? = null,
    val respBaseline: Baseline? = null,
    val tempBaseline: Baseline? = null,
    val isCalibrating: Boolean = true,
    val sleepPerformance: Double? = null,
    val sleepNeed: Double = 8 * 3600.0,
    val hoursVsNeeded: Double? = null,
    val sleepConsistency: Double? = null,
    val sleepEfficiency: Double? = null,
    val strain: Double = 0.0,
    val zoneMinutes: List<Double> = List(6) { 0.0 },   // index 0 = below zone 1
    val strengthMinutes: Double = 0.0,
    val workoutStrain: Map<String, Double> = emptyMap(),
    val stress: List<StressPoint> = emptyList(),
    // Added for the openwhoop-calibrated engine
    val recoveryParts: RecoveryParts? = null,      // logit-scale contributions, for the "why" view
    val vitals: VitalsDelta? = null,               // last night vs the 7-night-half-life baseline
    val healthFlags: List<String> = emptyList(),   // vitals off baseline together
    val sleepNeedParts: SleepNeedParts? = null,
    val sleepDebtMinutes: Double = 0.0,
    val cycleStart: Instant? = null,               // sleep onset → next sleep onset
    val cycleEnd: Instant? = null,
    val maxHeartRate: Double = 190.0,
    val strainRestingHR: Double = 60.0,
    val strainLoad: Double = 0.0,
    val cycleHeartRate: List<HeartRatePoint> = emptyList(),
) {
    val date: LocalDate get() = raw.date
    val latestStress: Double? get() = stress.lastOrNull()?.level
}

data class RecoveryParts(val intercept: Double, val hrv: Double, val rhr: Double, val resp: Double, val sleep: Double)

data class VitalsDelta(val hrvPct: Double, val rhr: Double, val resp: Double?, val skinTemp: Double?, val baselineHrv: Double, val baselineRhr: Double, val baselineResp: Double?)

/** Minutes. total = baseline + debt + strain + naps. */
data class SleepNeedParts(val baseline: Double, val debt: Double, val strain: Double, val naps: Double) {
    val total: Double get() = max(240.0, baseline + debt + strain + naps)
}

data class BodyAgeFactor(val name: String, val value: String, val years: Double)

data class BodyAgeResult(val chronological: Double, val bodyAge: Double, val factors: List<BodyAgeFactor>) {
    val difference: Double get() = bodyAge - chronological
}

enum class Sex(val title: String) { MALE("Male"), FEMALE("Female"), OTHER("Other") }

data class UserProfile(
    val name: String = "",
    val age: Int = 30,
    val sex: Sex = Sex.MALE,
    val sleepGoalHours: Double = 7.85, // WHOOP's default sleep-need baseline is 7 h 51 m
    val maxHeartRateOverride: Int? = null,
) {
    /** Gellish et al. 2007 (what WHOOP publishes) unless overridden. */
    val maxHeartRate: Double get() = maxHeartRateOverride?.toDouble() ?: (192 - 0.007 * age * age)

    val initials: String
        get() {
            val s = name.trim().split(" ").filter { it.isNotEmpty() }.take(2).map { it.first() }.joinToString("")
            return if (s.isEmpty()) "ME" else s.uppercase()
        }
}

fun Double.clamped(lo: Double, hi: Double) = coerceIn(lo, hi)
