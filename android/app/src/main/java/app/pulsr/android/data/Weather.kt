package app.pulsr.android.data

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class Sky(val title: String) {
    CLEAR("Clear"), PARTLY("Partly cloudy"), CLOUDY("Cloudy"), FOG("Fog"), RAIN("Rain"), SNOW("Snow"), STORM("Thunderstorm");

    companion object {
        /** WMO weather interpretation codes, as returned by Open-Meteo. */
        fun of(code: Int): Sky = when (code) {
            0 -> CLEAR
            1, 2 -> PARTLY
            3 -> CLOUDY
            45, 48 -> FOG
            in 51..67, in 80..82 -> RAIN
            in 71..77, 85, 86 -> SNOW
            in 95..99 -> STORM
            else -> CLOUDY
        }
    }
}

data class Weather(val sky: Sky, val isDay: Boolean, val temperatureC: Double, val place: String, val fetchedAt: Long)

/**
 * Open-Meteo (free, no account, no key). Only used when the weather background is switched on;
 * the request carries the place name or its coordinates and nothing else.
 */
object WeatherClient {
    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Pulsr-Android")
        try {
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }

    /** Looks up a city name. Returns null when nothing matches. */
    fun geocode(name: String): WeatherPlace? {
        val q = URLEncoder.encode(name.trim(), "UTF-8")
        val r = get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=1&language=en&format=json").optJSONArray("results") ?: return null
        if (r.length() == 0) return null
        val o = r.getJSONObject(0)
        val label = listOfNotNull(o.optString("name").takeIf { it.isNotEmpty() }, o.optString("country").takeIf { it.isNotEmpty() }).joinToString(", ")
        return WeatherPlace(label, o.getDouble("latitude"), o.getDouble("longitude"))
    }

    fun current(p: WeatherPlace): Weather {
        val o = get("https://api.open-meteo.com/v1/forecast?latitude=${"%.2f".format(java.util.Locale.US, p.lat)}&longitude=${"%.2f".format(java.util.Locale.US, p.lon)}&current=weather_code,is_day,temperature_2m")
            .getJSONObject("current")
        return Weather(Sky.of(o.getInt("weather_code")), o.getInt("is_day") == 1, o.getDouble("temperature_2m"), p.name.substringBefore(","), System.currentTimeMillis())
    }
}
