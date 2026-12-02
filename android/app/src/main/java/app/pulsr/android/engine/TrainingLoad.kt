package app.pulsr.android.engine

import app.pulsr.android.model.DayScores
import java.time.LocalDate
import kotlin.math.exp

/**
 * Fatigue, fitness and training status from daily cardio load (the zone-weighted minutes behind
 * Strain). This is the impulse-response model (Banister): every day's load raises two
 * exponentially decaying averages.
 *
 * - Fatigue: 7-day time constant. It reacts within days and fades fast.
 * - Fitness: 42-day time constant. It builds slowly and is what training actually leaves behind.
 * - Form = fitness − fatigue. Positive means fresh; well below zero means you're carrying load.
 *
 * Both averages are in load units, so a fatigue of 60 means "lately you've averaged about 60
 * zone-weighted minutes a day" (roughly strain 10).
 */
object TrainingLoad {
    const val FATIGUE_DAYS = 7.0
    const val FITNESS_DAYS = 42.0
    /** Fitness needs this much history before the status means anything. */
    const val MIN_DAYS = 28
    private const val SEED_DAYS = 14

    data class Point(
        val date: LocalDate,
        /** Null when the strap recorded no heart rate that day; the averages decay as on a rest day. */
        val load: Double?,
        val fatigue: Double,
        val fitness: Double,
    ) {
        val form get() = fitness - fatigue
        /** Acute:chronic ratio. */
        val ratio get() = if (fitness > 1e-6) fatigue / fitness else 0.0
    }

    enum class Status(val title: String, val advice: String) {
        CALIBRATING("Calibrating", "Fitness builds over six weeks of data. Keep wearing the strap and the status appears after four weeks."),
        DETRAINING("Detraining", "Your load has been well below your usual for a while and fitness is slipping. Add a couple of moderate sessions a week to hold it."),
        RECOVERING("Recovering", "Fatigue is below fitness, so you're freshening up. Good before an event or after a hard block; don't stay here for weeks."),
        MAINTAINING("Maintaining", "Load matches what you're used to. Fitness holds steady; add a harder day to start building."),
        PRODUCTIVE("Productive", "Load is a little above your usual. This is the zone where fitness grows. Keep Recovery in the green or yellow."),
        HIGH("High load", "You're training well above your usual. Fine for a short block, but plan easier days soon."),
        OVERREACHING("Overreaching", "Fatigue is far above fitness. Injury and illness risk climbs here, so take an easy day or two."),
    }

    private fun k(tau: Double) = 1 - exp(-1 / tau)

    private fun loadOf(d: DayScores): Double? = d.strainLoad.takeIf { d.raw.heartRate.isNotEmpty() }

    /** One point per day, oldest first. The averages start from the mean of the first two weeks so they don't ramp up from zero. */
    fun series(days: List<DayScores>): List<Point> {
        if (days.isEmpty()) return emptyList()
        val seed = days.take(SEED_DAYS).mapNotNull(::loadOf).takeIf { it.isNotEmpty() }?.average() ?: 0.0
        var fatigue = seed; var fitness = seed
        val kf = k(FATIGUE_DAYS); val kc = k(FITNESS_DAYS)
        return days.map { d ->
            val load = loadOf(d)
            val x = load ?: 0.0
            fatigue += kf * (x - fatigue)
            fitness += kc * (x - fitness)
            Point(d.date, load, fatigue, fitness)
        }
    }

    /** Status of the last point in [series]. Detraining needs fitness to have fallen over the past week too. */
    fun status(series: List<Point>): Status {
        if (series.size < MIN_DAYS || series.count { it.load != null } < MIN_DAYS * 3 / 4) return Status.CALIBRATING
        val p = series.last()
        val r = p.ratio
        val weekAgo = series.getOrNull(series.size - 8)?.fitness ?: p.fitness
        return when {
            r > 1.5 -> Status.OVERREACHING
            r > 1.3 -> Status.HIGH
            r >= 1.05 -> Status.PRODUCTIVE
            r >= 0.85 -> Status.MAINTAINING
            r < 0.7 && p.fitness < weekAgo * 0.97 -> Status.DETRAINING
            else -> Status.RECOVERING
        }
    }
}
