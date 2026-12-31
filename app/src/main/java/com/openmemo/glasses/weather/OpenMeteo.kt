package com.openmemo.glasses.weather

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** A place to show the weather for, as the user picked it or the phone located it. */
data class WeatherPlace(val name: String, val latitude: Double, val longitude: Double, val detail: String = "")

/** Today's weather in °C, with its WMO code. */
data class WeatherNow(val temperature: Double, val low: Double, val high: Double, val wmoCode: Int)

/**
 * Open-Meteo: free weather and place search with no account or key. Requests send only the coordinates, or the
 * name typed into the place search.
 */
class OpenMeteo(private val http: OkHttpClient = defaultClient()) {

    suspend fun current(latitude: Double, longitude: Double): WeatherNow = withContext(Dispatchers.IO) {
        val url = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
            .addQueryParameter("latitude", "%.4f".format(java.util.Locale.ROOT, latitude))
            .addQueryParameter("longitude", "%.4f".format(java.util.Locale.ROOT, longitude))
            .addQueryParameter("current", "temperature_2m,weather_code")
            .addQueryParameter("daily", "temperature_2m_min,temperature_2m_max")
            .addQueryParameter("forecast_days", "1")
            .addQueryParameter("timezone", "auto")
            .build()
        parseCurrent(get(url.toString()))
    }

    suspend fun searchPlaces(query: String, language: String): List<WeatherPlace> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val url = "https://geocoding-api.open-meteo.com/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("name", query.trim())
            .addQueryParameter("count", "8")
            .addQueryParameter("language", language)
            .build()
        parsePlaces(get(url.toString()))
    }

    private fun get(url: String): String =
        http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Open-Meteo answered ${resp.code}")
            body
        }

    companion object {
        private fun defaultClient() = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

        internal fun parseCurrent(body: String): WeatherNow {
            val json = JSONObject(body)
            val now = json.getJSONObject("current")
            val daily = json.getJSONObject("daily")
            return WeatherNow(
                temperature = now.getDouble("temperature_2m"),
                low = daily.getJSONArray("temperature_2m_min").getDouble(0),
                high = daily.getJSONArray("temperature_2m_max").getDouble(0),
                wmoCode = now.getInt("weather_code")
            )
        }

        internal fun parsePlaces(body: String): List<WeatherPlace> {
            val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
            return (0 until results.length()).map { i ->
                val r = results.getJSONObject(i)
                val detail = listOf(r.optString("admin1"), r.optString("country")).filter { it.isNotBlank() }.joinToString(", ")
                WeatherPlace(r.getString("name"), r.getDouble("latitude"), r.getDouble("longitude"), detail)
            }
        }
    }
}
