package com.demon.nothingassistant.action

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Live weather: Open-Meteo first, wttr.in when that fails, and the last reading (with its time) when there is no network. */
object Weather {
    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 6000
            c.readTimeout = 7000
            c.setRequestProperty("User-Agent", "NothingAssistant/1.0")
            if (c.responseCode !in 200..299) throw RuntimeException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }

    private fun named(q: String): Whereabouts.Spot? {
        val j = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + URLEncoder.encode(q, "UTF-8")))
        val r = j.optJSONArray("results")?.optJSONObject(0) ?: return null
        return Whereabouts.Spot(r.optString("name", q), r.getDouble("latitude"), r.getDouble("longitude"), true)
    }

    private fun describe(code: Int) = when (code) {
        0 -> "clear"; 1 -> "mostly clear"; 2 -> "partly cloudy"; 3 -> "overcast"
        45, 48 -> "foggy"; 51, 53, 55 -> "drizzling"; 56, 57 -> "freezing drizzle"
        61 -> "light rain"; 63 -> "raining"; 65 -> "heavy rain"; 66, 67 -> "freezing rain"
        71, 73, 75, 77 -> "snowing"; 80, 81 -> "rain showers"; 82 -> "heavy showers"
        85, 86 -> "snow showers"; 95 -> "thunderstorms"; 96, 99 -> "thunderstorms with hail"
        else -> "mixed"
    }

    private fun openMeteo(p: Whereabouts.Spot, tomorrow: Boolean): String {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}" +
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m" +
            "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code&timezone=auto&forecast_days=2"
        val j = JSONObject(get(url))
        val d = j.getJSONObject("daily")
        val i = if (tomorrow) 1 else 0
        val high = d.getJSONArray("temperature_2m_max").getDouble(i).roundToInt()
        val low = d.getJSONArray("temperature_2m_min").getDouble(i).roundToInt()
        val rain = d.getJSONArray("precipitation_probability_max").optInt(i, 0)
        val chance = if (rain >= 20) ", with a $rain% chance of rain" else ""
        if (tomorrow) return "Tomorrow in ${p.name}: ${describe(d.getJSONArray("weather_code").getInt(1))}, high $high°, low $low°$chance."
        val cur = j.getJSONObject("current")
        return "Right now in ${p.name} it's ${cur.getDouble("temperature_2m").roundToInt()}°, ${describe(cur.getInt("weather_code"))}. " +
            "Feels like ${cur.getDouble("apparent_temperature").roundToInt()}°, humidity ${cur.getInt("relative_humidity_2m")}%, " +
            "wind ${cur.getDouble("wind_speed_10m").roundToInt()} kilometres an hour. Today's high is $high° and low $low°$chance."
    }

    private fun wttr(p: Whereabouts.Spot, tomorrow: Boolean): String {
        val j = JSONObject(get("https://wttr.in/${p.lat},${p.lon}?format=j1"))
        val day = j.getJSONArray("weather").getJSONObject(if (tomorrow) 1 else 0)
        val high = day.getString("maxtempC")
        val low = day.getString("mintempC")
        if (tomorrow) return "Tomorrow in ${p.name}: high $high°, low $low°."
        val cur = j.getJSONArray("current_condition").getJSONObject(0)
        val sky = cur.getJSONArray("weatherDesc").getJSONObject(0).getString("value").trim().lowercase()
        return "Right now in ${p.name} it's ${cur.getString("temp_C")}°, $sky. Feels like ${cur.getString("FeelsLikeC")}°, " +
            "humidity ${cur.getString("humidity")}%. Today's high is $high° and low $low°."
    }

    suspend fun now(ctx: Context, place: String?, tomorrow: Boolean): ActionResult = withContext(Dispatchers.IO) {
        val here = place.isNullOrBlank()
        val prefs = ctx.getSharedPreferences("weather", Context.MODE_PRIVATE)
        // The last reading for the same question, said with its time, beats saying nothing at all.
        val key = (place?.lowercase() ?: "here") + if (tomorrow) "+1" else ""
        fun earlier(why: String): ActionResult {
            val text = prefs.getString(key, null)
            val at = prefs.getLong("$key@", 0L)
            if (text == null || System.currentTimeMillis() - at > 6 * 3600_000L) return ActionResult.Failure(why)
            val time = SimpleDateFormat("h:mm a", Locale.US).format(Date(at))
            return ActionResult.Success("$why At $time I got this: $text")
        }
        val offline = "I can't get live weather without the internet."
        val spot = try {
            if (here) Whereabouts.here(ctx) else named(place!!)
        } catch (e: Exception) {
            return@withContext earlier(offline)
        }
        if (spot == null) {
            return@withContext if (here) earlier("I couldn't work out where you are. Turn on Location, or say the city.")
            else ActionResult.Failure("I couldn't find a place called $place.")
        }
        val text = runCatching { openMeteo(spot, tomorrow) }.getOrNull()
            ?: runCatching { wttr(spot, tomorrow) }.getOrNull()
            ?: return@withContext earlier(offline)
        prefs.edit().putString(key, text).putLong("$key@", System.currentTimeMillis()).apply()
        ActionResult.Success(
            if (spot.exact) text
            else "I don't have your location, so this goes by your internet connection and may be the wrong town. $text"
        )
    }
}
