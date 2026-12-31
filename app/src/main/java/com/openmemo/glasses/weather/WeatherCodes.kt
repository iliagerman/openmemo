package com.openmemo.glasses.weather

import kotlin.math.roundToInt

/** What the glasses show for one WMO weather code (as Open-Meteo reports it). */
data class WeatherLook(val qweatherIcon: Int, val text: String)

/**
 * The glasses draw weather by QWeather icon code: the official app ships QWeather's icon font and sent 305 (light
 * rain) for "Patchy rain nearby" (**HCI capture** on 1.0.4.127). Only day icons, as the official app sent a day
 * icon at night.
 */
object WeatherCodes {
    fun look(wmo: Int): WeatherLook = when (wmo) {
        0 -> WeatherLook(100, "Clear")
        1 -> WeatherLook(102, "Mainly clear")
        2 -> WeatherLook(103, "Partly cloudy")
        3 -> WeatherLook(104, "Overcast")
        45, 48 -> WeatherLook(501, "Fog")
        51 -> WeatherLook(309, "Light drizzle")
        53, 55 -> WeatherLook(309, "Drizzle")
        56, 57 -> WeatherLook(313, "Freezing drizzle")
        61 -> WeatherLook(305, "Light rain")
        63 -> WeatherLook(306, "Rain")
        65 -> WeatherLook(307, "Heavy rain")
        66, 67 -> WeatherLook(313, "Freezing rain")
        71 -> WeatherLook(400, "Light snow")
        73 -> WeatherLook(401, "Snow")
        75 -> WeatherLook(402, "Heavy snow")
        77 -> WeatherLook(400, "Snow grains")
        80 -> WeatherLook(300, "Showers")
        81, 82 -> WeatherLook(301, "Heavy showers")
        85, 86 -> WeatherLook(407, "Snow showers")
        95 -> WeatherLook(302, "Thunderstorm")
        96, 99 -> WeatherLook(304, "Thunderstorm with hail")
        else -> WeatherLook(999, "Unknown")
    }

    fun toFahrenheit(celsius: Double): Double = celsius * 9 / 5 + 32

    /** A temperature as the glasses take it: whole degrees in the unit the user picked. */
    fun degrees(celsius: Double, fahrenheit: Boolean): Int =
        (if (fahrenheit) toFahrenheit(celsius) else celsius).roundToInt()
}
