package app.pulsr.android.data

import android.content.Context
import app.pulsr.android.model.DayScores
import app.pulsr.android.model.Sex
import app.pulsr.android.model.UserProfile
import org.json.JSONObject
import java.time.LocalDate

/** Profile and settings, kept in private SharedPreferences on the phone. */
class ProfileStore(context: Context) {
    private val prefs = context.getSharedPreferences("pulsr", Context.MODE_PRIVATE)

    fun load(): UserProfile = UserProfile(
        name = prefs.getString("name", "") ?: "",
        age = prefs.getInt("age", 30),
        sex = runCatching { Sex.valueOf(prefs.getString("sex", "MALE")!!) }.getOrDefault(Sex.MALE),
        sleepGoalHours = prefs.getFloat("sleepGoal", 7.75f).toDouble(),
        maxHeartRateOverride = prefs.getInt("maxHr", 0).takeIf { it > 0 },
    )

    fun save(p: UserProfile) {
        prefs.edit()
            .putString("name", p.name)
            .putInt("age", p.age)
            .putString("sex", p.sex.name)
            .putFloat("sleepGoal", p.sleepGoalHours.toFloat())
            .putInt("maxHr", p.maxHeartRateOverride ?: 0)
            .apply()
    }

    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) = prefs.edit().putBoolean("onboarded", v).apply()

    var ringStack: Boolean
        get() = prefs.getBoolean("ringStack", false)
        set(v) = prefs.edit().putBoolean("ringStack", v).apply()

    var themeMode: Int
        get() = prefs.getInt("themeMode", 0)
        set(v) = prefs.edit().putInt("themeMode", v).apply()

    var historyDays: Int
        get() = prefs.getInt("historyDays", 90)
        set(v) = prefs.edit().putInt("historyDays", v).apply()

    /** Record type → preferred app package; missing or "" means Auto. */
    var sourcePrefs: Map<String, String>
        get() = JSONObject(prefs.getString("sourcePrefs", "{}") ?: "{}").let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
        set(v) = prefs.edit().putString("sourcePrefs", JSONObject(v.filterValues { it.isNotEmpty() }).toString()).apply()

    var weatherMode: WeatherMode
        get() = runCatching { WeatherMode.valueOf(prefs.getString("weatherMode", null) ?: "") }.getOrNull()
            ?: if (prefs.contains("weatherPlace")) WeatherMode.CITY else WeatherMode.LOCATION
        set(v) = prefs.edit().putString("weatherMode", v.name).apply()

    /** True once Pulsr has shown the location permission dialog, so it asks only once by itself. */
    var askedLocation: Boolean
        get() = prefs.getBoolean("askedLocation", false)
        set(v) = prefs.edit().putBoolean("askedLocation", v).apply()

    /** Opt-in weather background. Only the place name (to look it up) and its coordinates go to Open-Meteo. */
    var weather: WeatherPlace?
        get() = prefs.getString("weatherPlace", null)?.let { runCatching { JSONObject(it) }.getOrNull() }?.let {
            WeatherPlace(it.getString("name"), it.getDouble("lat"), it.getDouble("lon"))
        }
        set(v) = prefs.edit().apply {
            if (v == null) remove("weatherPlace")
            else putString("weatherPlace", JSONObject().put("name", v.name).put("lat", v.lat).put("lon", v.lon).toString())
        }.apply()
}

data class WeatherPlace(val name: String, val lat: Double, val lon: Double) {
    companion object {
        /** Used when location is refused or unavailable. */
        val CAPE_TOWN = WeatherPlace("Cape Town, South Africa", -33.92, 18.42)
    }
}

/** Where the weather background gets its place from. */
enum class WeatherMode(val title: String) { OFF("Off"), LOCATION("My location"), CITY("City") }

/** How a workout felt: effort 1–10 (RPE) and a free-text note. */
data class Reflection(val rpe: Int?, val note: String)

/** Workout reflections keyed by Health Connect record id, stored as JSON in private prefs. */
class ReflectionStore(context: Context) {
    private val prefs = context.getSharedPreferences("pulsr.reflections", Context.MODE_PRIVATE)

    fun all(): Map<String, Reflection> {
        val json = JSONObject(prefs.getString("entries", "{}") ?: "{}")
        return json.keys().asSequence().associateWith { id ->
            val o = json.getJSONObject(id)
            Reflection(o.optInt("rpe", 0).takeIf { it in 1..10 }, o.optString("note", ""))
        }
    }

    fun set(id: String, r: Reflection?) {
        val json = JSONObject(prefs.getString("entries", "{}") ?: "{}")
        if (r == null || (r.rpe == null && r.note.isBlank())) json.remove(id)
        else json.put(id, JSONObject().put("rpe", r.rpe ?: 0).put("note", r.note.trim()))
        prefs.edit().putString("entries", json.toString()).apply()
    }
}

data class Behavior(val id: String, val title: String)

val BEHAVIORS = listOf(
    Behavior("alcohol", "Alcohol"),
    Behavior("caffeine_late", "Caffeine after 2 PM"),
    Behavior("late_meal", "Late meal"),
    Behavior("hydrated", "Well hydrated"),
    Behavior("phone_in_bed", "Phone in bed"),
    Behavior("read_in_bed", "Read in bed"),
    Behavior("meditation", "Meditation"),
    Behavior("stretching", "Stretching / mobility"),
    Behavior("morning_light", "Morning sunlight"),
    Behavior("sauna", "Sauna"),
    Behavior("cold", "Cold exposure"),
    Behavior("work_late", "Worked late"),
    Behavior("magnesium", "Magnesium"),
)

/** Yes/no answers per day ("yyyy-MM-dd" → behavior → answer), stored as JSON in private prefs. */
class JournalStore(context: Context) {
    private val prefs = context.getSharedPreferences("pulsr.journal", Context.MODE_PRIVATE)

    fun all(): Map<String, Map<String, Boolean>> {
        val json = JSONObject(prefs.getString("entries", "{}") ?: "{}")
        return json.keys().asSequence().associateWith { day ->
            val o = json.getJSONObject(day)
            o.keys().asSequence().associateWith { o.getBoolean(it) }
        }
    }

    fun set(behavior: String, date: LocalDate, value: Boolean?) {
        val json = JSONObject(prefs.getString("entries", "{}") ?: "{}")
        val day = json.optJSONObject(date.toString()) ?: JSONObject()
        if (value == null) day.remove(behavior) else day.put(behavior, value)
        json.put(date.toString(), day)
        prefs.edit().putString("entries", json.toString()).apply()
    }

    data class Impact(val behavior: Behavior, val percent: Double, val samples: Int)

    companion object {
        /** Compares next-day recovery after "yes" vs "no" days. Needs at least 3 of each. */
        fun impacts(entries: Map<String, Map<String, Boolean>>, days: List<DayScores>): List<Impact> {
            val recoveryByDay = days.mapNotNull { d -> d.recovery?.let { d.date to it } }.toMap()
            return BEHAVIORS.mapNotNull { b ->
                val yes = mutableListOf<Double>(); val no = mutableListOf<Double>()
                for (d in days) {
                    val answer = entries[d.date.toString()]?.get(b.id) ?: continue
                    val recovery = recoveryByDay[d.date.plusDays(1)] ?: continue
                    if (answer) yes += recovery else no += recovery
                }
                if (yes.size < 3 || no.size < 3) null
                else Impact(b, (yes.average() - no.average()) / maxOf(no.average(), 1.0) * 100, yes.size + no.size)
            }.sortedByDescending { it.percent }
        }
    }
}
