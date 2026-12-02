package app.pulsr.android.data

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import app.pulsr.android.model.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.time.Instant
import java.time.LocalDate
import java.time.Period
import java.time.ZoneId
import kotlin.reflect.KClass

/**
 * Reads everything Zepp (or any other app) writes to Health Connect. Nothing is ever written back.
 * Port of Shared/HealthKitSource.swift.
 */
class HealthConnectSource(context: Context, private val zone: ZoneId = ZoneId.systemDefault()) {
    private val client = HealthConnectClient.getOrCreate(context)

    companion object {
        val recordTypes: List<KClass<out Record>> = listOf(
            HeartRateRecord::class, HeartRateVariabilityRmssdRecord::class, RestingHeartRateRecord::class,
            RespiratoryRateRecord::class, OxygenSaturationRecord::class, SleepSessionRecord::class,
            StepsRecord::class, ActiveCaloriesBurnedRecord::class, ExerciseSessionRecord::class, Vo2MaxRecord::class,
        )

        val permissions: Set<String> =
            recordTypes.map { HealthPermission.getReadPermission(it) }.toSet() +
                HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY

        fun status(context: Context): Int = HealthConnectClient.getSdkStatus(context)

        /** Record types where you can pick which app's data Pulsr uses. Steps and calories follow Health Connect's own app priority. */
        val choosable = setOf("HeartRate", "HeartRateVariabilityRmssd", "RestingHeartRate", "RespiratoryRate", "OxygenSaturation", "SleepSession", "ExerciseSession")

        /** Stable names (class names are renamed by R8 in release builds, so they can't be used). */
        fun key(type: KClass<out Record>): String = when (type) {
            HeartRateRecord::class -> "HeartRate"
            HeartRateVariabilityRmssdRecord::class -> "HeartRateVariabilityRmssd"
            RestingHeartRateRecord::class -> "RestingHeartRate"
            RespiratoryRateRecord::class -> "RespiratoryRate"
            OxygenSaturationRecord::class -> "OxygenSaturation"
            SleepSessionRecord::class -> "SleepSession"
            StepsRecord::class -> "Steps"
            ActiveCaloriesBurnedRecord::class -> "ActiveCaloriesBurned"
            ExerciseSessionRecord::class -> "ExerciseSession"
            Vo2MaxRecord::class -> "Vo2Max"
            else -> "Other"
        }
    }

    /** One app's contribution to one record type. */
    data class SourceStat(val type: String, val origin: String, val count: Int, val latest: Instant?)

    /**
     * Keeps only the preferred app's records for [type] when one is chosen and it has data in
     * this range; otherwise everything (Auto).
     */
    private fun <T : Record> List<T>.pick(type: String, prefs: Map<String, String>): List<T> {
        val want = prefs[type]?.takeIf { it.isNotEmpty() } ?: return this
        return filter { it.metadata.dataOrigin.packageName == want }.ifEmpty { this }
    }

    suspend fun grantedPermissions(): Set<String> = client.permissionController.getGrantedPermissions()

    /** Returns every day from [first] to [today] inclusive, oldest first. */
    suspend fun loadDays(first: LocalDate, today: LocalDate = LocalDate.now(zone), prefs: Map<String, String> = emptyMap()): List<RawDay> = coroutineScope {
        val count = (today.toEpochDay() - first.toEpochDay() + 1).toInt()
        val start = first.atStartOfDay(zone).toInstant()
        val end = today.plusDays(1).atStartOfDay(zone).toInstant()
        val rangeStart = start.minusSeconds(18 * 3600) // previous evening, for the first night

        val sleepJob = async { read(SleepSessionRecord::class, rangeStart, end).pick("SleepSession", prefs) }
        val hrvJob = async { read(HeartRateVariabilityRmssdRecord::class, rangeStart, end).pick("HeartRateVariabilityRmssd", prefs).map { Value(it.time, it.heartRateVariabilityMillis) } }
        val rhrJob = async { read(RestingHeartRateRecord::class, start, end).pick("RestingHeartRate", prefs).map { Value(it.time, it.beatsPerMinute.toDouble()) } }
        val respJob = async { read(RespiratoryRateRecord::class, rangeStart, end).pick("RespiratoryRate", prefs).map { Value(it.time, it.rate) } }
        val spo2Job = async { read(OxygenSaturationRecord::class, rangeStart, end).pick("OxygenSaturation", prefs).map { Value(it.time, it.percentage.value / 100.0) } }
        val vo2Job = async { read(Vo2MaxRecord::class, start.minusSeconds(180L * 86400), end).map { Value(it.time, it.vo2MillilitersPerMinuteKilogram) } }
        val stepsJob = async { dailySteps(first, today) }
        val energyJob = async { dailyActiveEnergy(first, today) }
        val workoutJob = async { read(ExerciseSessionRecord::class, start, end).pick("ExerciseSession", prefs).map(::toWorkout).let(::dedupeWorkouts) }
        val hrJob = async { minuteHeartRate(start, end, prefs) }

        val nights = groupSleep(sleepJob.await())
        val hrv = hrvJob.await(); val rhr = rhrJob.await(); val resp = respJob.await()
        val spo2 = spo2Job.await(); val vo2 = vo2Job.await()
        val steps = stepsJob.await(); val energy = energyJob.await()
        val workouts = workoutJob.await(); val hr = hrJob.await()

        (0 until count).map { offset ->
            val day = first.plusDays(offset.toLong())
            val dayStart = day.atStartOfDay(zone).toInstant()
            val next = day.plusDays(1).atStartOfDay(zone).toInstant()
            val sleep = nights[day]

            // Nightly metrics: samples recorded during the sleep window. Without one (or when Zepp
            // stamps a nightly value outside it) fall back to the previous evening → today's noon.
            val fallbackStart = dayStart.minusSeconds(6 * 3600)
            val fallbackEnd = dayStart.plusSeconds(12 * 3600)
            fun nightly(values: List<Value>): Double? {
                val inSleep = sleep?.let { s -> values.filter { s.contains(it.time) } }.orEmpty()
                val chosen = inSleep.ifEmpty { values.filter { it.time >= fallbackStart && it.time < fallbackEnd } }
                return if (chosen.isEmpty()) null else chosen.map { it.value }.average()
            }

            RawDay(
                date = day,
                sleep = sleep,
                hrv = nightly(hrv),
                restingHR = rhr.lastOrNull { it.time >= dayStart && it.time < next }?.value,
                respiratoryRate = nightly(resp),
                spo2 = nightly(spo2),
                vo2Max = vo2.lastOrNull { it.time < next }?.value,
                steps = steps[day] ?: 0.0,
                activeEnergy = energy[day] ?: 0.0,
                workouts = workouts.filter { it.start >= dayStart && it.start < next },
                heartRate = hr.subList(lowerBound(hr, dayStart), lowerBound(hr, next)),
            )
        }
    }

    /** Record counts and latest timestamps per type and per app over the last [days] days, for the Data Sources screen. */
    suspend fun diagnostics(days: Int = 30): List<SourceStat> {
        val end = Instant.now()
        val start = end.minusSeconds(days * 86400L)
        return recordTypes.flatMap { type ->
            val records = runCatching { read(type, start, end) }.getOrDefault(emptyList())
            if (records.isEmpty()) listOf(SourceStat(key(type), "", 0, null))
            else records.groupBy { it.metadata.dataOrigin.packageName }.map { (origin, rs) ->
                SourceStat(key(type), origin, rs.size, rs.maxOf { recordTime(it) })
            }.sortedByDescending { it.count }
        }
    }


    // MARK: Queries

    private data class Value(val time: Instant, val value: Double)

    private suspend fun <T : Record> read(type: KClass<T>, start: Instant, end: Instant): List<T> {
        val out = mutableListOf<T>()
        var token: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(type, TimeRangeFilter.between(start, end), pageSize = 5000, pageToken = token)
            )
            out += response.records
            token = response.pageToken
        } while (token != null)
        return out.sortedBy { recordTime(it) }
    }

    private fun recordTime(r: Record): Instant = when (r) {
        is HeartRateRecord -> r.startTime
        is HeartRateVariabilityRmssdRecord -> r.time
        is RestingHeartRateRecord -> r.time
        is RespiratoryRateRecord -> r.time
        is OxygenSaturationRecord -> r.time
        is Vo2MaxRecord -> r.time
        is SleepSessionRecord -> r.startTime
        is StepsRecord -> r.startTime
        is ActiveCaloriesBurnedRecord -> r.startTime
        is ExerciseSessionRecord -> r.startTime
        else -> Instant.EPOCH
    }

    private suspend fun dailySteps(first: LocalDate, last: LocalDate): Map<LocalDate, Double> =
        client.aggregateGroupByPeriod(
            AggregateGroupByPeriodRequest(
                metrics = setOf(StepsRecord.COUNT_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(first.atStartOfDay(), last.plusDays(1).atStartOfDay()),
                timeRangeSlicer = Period.ofDays(1),
            )
        ).associate { it.startTime.toLocalDate() to (it.result[StepsRecord.COUNT_TOTAL]?.toDouble() ?: 0.0) }

    private suspend fun dailyActiveEnergy(first: LocalDate, last: LocalDate): Map<LocalDate, Double> =
        client.aggregateGroupByPeriod(
            AggregateGroupByPeriodRequest(
                metrics = setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL),
                timeRangeFilter = TimeRangeFilter.between(first.atStartOfDay(), last.plusDays(1).atStartOfDay()),
                timeRangeSlicer = Period.ofDays(1),
            )
        ).associate { it.startTime.toLocalDate() to (it.result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories ?: 0.0) }

    /** Averages every heart-rate sample into one point per minute, sorted by time. */
    private suspend fun minuteHeartRate(start: Instant, end: Instant, prefs: Map<String, String>): List<HeartRatePoint> {
        val sums = HashMap<Long, DoubleArray>()
        for (record in read(HeartRateRecord::class, start, end).pick("HeartRate", prefs)) {
            for (s in record.samples) {
                if (s.time < start || s.time >= end) continue
                val minute = s.time.epochSecond / 60
                val acc = sums.getOrPut(minute) { DoubleArray(2) }
                acc[0] += s.beatsPerMinute.toDouble(); acc[1] += 1.0
            }
        }
        return sums.entries.sortedBy { it.key }.map { (m, acc) -> HeartRatePoint(Instant.ofEpochSecond(m * 60), acc[0] / acc[1]) }
    }

    private fun lowerBound(points: List<HeartRatePoint>, t: Instant): Int {
        var lo = 0; var hi = points.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (points[mid].time < t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun toWorkout(r: ExerciseSessionRecord): WorkoutSummary {
        val (name, strength) = describe(r.exerciseType)
        return WorkoutSummary(
            id = r.metadata.id,
            name = r.title?.takeIf { it.isNotBlank() } ?: name,
            start = r.startTime,
            end = r.endTime,
            isStrength = strength,
            source = r.metadata.dataOrigin.packageName,
        )
    }

    // MARK: Sleep grouping

    /**
     * Groups sleep sessions into nights keyed by the day you woke up. Sessions less than 90 minutes
     * apart are merged (a mid-night wake-up), the longest cluster wins over naps, and when several
     * apps recorded the same night the one with staged data wins.
     */
    private fun groupSleep(records: List<SleepSessionRecord>): Map<LocalDate, SleepSession> {
        val byNight = records.groupBy { it.endTime.atZone(zone).toLocalDate() }
        return byNight.mapNotNull { (night, sessions) ->
            val candidates = sessions.groupBy { it.metadata.dataOrigin.packageName }.values.flatMap { perSource ->
                clusters(perSource.sortedBy { it.startTime }).map { cluster -> SleepSession(cluster.flatMap(::segments).sortedBy { it.start }) }
            }.filter { it.segments.isNotEmpty() }
            val best = candidates.maxWithOrNull(compareBy<SleepSession>({ if (it.hasStages) 1 else 0 }, { it.asleep }))
            if (best != null && best.asleep > 2 * 3600) night to best else null // ignore naps
        }.toMap()
    }

    private fun clusters(sorted: List<SleepSessionRecord>): List<List<SleepSessionRecord>> {
        val out = mutableListOf<MutableList<SleepSessionRecord>>()
        for (s in sorted) {
            val last = out.lastOrNull()
            if (last != null && s.startTime.epochSecond - last.maxOf { it.endTime.epochSecond } < 90 * 60) last += s
            else out += mutableListOf(s)
        }
        return out
    }

    private fun segments(r: SleepSessionRecord): List<SleepSegment> {
        if (r.stages.isEmpty()) return listOf(SleepSegment(SleepStage.ASLEEP, r.startTime, r.endTime))
        return r.stages.mapNotNull { st ->
            val stage = when (st.stage) {
                SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED -> SleepStage.AWAKE
                SleepSessionRecord.STAGE_TYPE_REM -> SleepStage.REM
                SleepSessionRecord.STAGE_TYPE_LIGHT -> SleepStage.CORE
                SleepSessionRecord.STAGE_TYPE_DEEP -> SleepStage.DEEP
                SleepSessionRecord.STAGE_TYPE_SLEEPING, SleepSessionRecord.STAGE_TYPE_UNKNOWN -> SleepStage.ASLEEP
                else -> null // out of bed
            }
            stage?.let { SleepSegment(it, st.startTime, st.endTime) }
        }
    }

    private fun describe(type: Int): Pair<String, Boolean> = when (type) {
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> "Running" to false
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "Walking" to false
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "Cycling" to false
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL, ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "Swimming" to false
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "Hiking" to false
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> "Yoga" to false
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING, ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> "Rowing" to false
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> "Elliptical" to false
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> "HIIT" to false
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING, ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> "Strength" to true
        ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS -> "Calisthenics" to true
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES -> "Pilates" to false
        ExerciseSessionRecord.EXERCISE_TYPE_SOCCER -> "Football" to false
        ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL -> "Basketball" to false
        ExerciseSessionRecord.EXERCISE_TYPE_TENNIS -> "Tennis" to false
        ExerciseSessionRecord.EXERCISE_TYPE_BOXING -> "Boxing" to false
        ExerciseSessionRecord.EXERCISE_TYPE_MARTIAL_ARTS -> "Martial Arts" to false
        ExerciseSessionRecord.EXERCISE_TYPE_DANCING -> "Dance" to false
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING, ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE -> "Stairs" to false
        ExerciseSessionRecord.EXERCISE_TYPE_STRETCHING -> "Mobility" to false
        ExerciseSessionRecord.EXERCISE_TYPE_PADDLING -> "Paddling" to false
        ExerciseSessionRecord.EXERCISE_TYPE_SURFING -> "Surfing" to false
        else -> "Workout" to false
    }
}

/**
 * When two apps logged the same session (Zepp and Samsung Health both forwarding a run), keep
 * one: the copy from the app that logs the most workouts overall.
 */
internal fun dedupeWorkouts(all: List<WorkoutSummary>): List<WorkoutSummary> {
    val rank = all.groupingBy { it.source }.eachCount()
    val kept = mutableListOf<WorkoutSummary>()
    for (w in all.sortedWith(compareByDescending<WorkoutSummary> { rank[it.source] ?: 0 }.thenByDescending { it.duration })) {
        val dup = kept.any { k ->
            k.source != w.source && run {
                val overlap = minOf(k.end, w.end).toEpochMilli() - maxOf(k.start, w.start).toEpochMilli()
                overlap > 0.5 * minOf(k.duration, w.duration) * 1000
            }
        }
        if (!dup) kept += w
    }
    return kept.sortedBy { it.start }
}
