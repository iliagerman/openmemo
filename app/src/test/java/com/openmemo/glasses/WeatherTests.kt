package com.openmemo.glasses

import com.openmemo.glasses.protocol.MemoProtocol
import com.openmemo.glasses.protocol.WeatherPayload
import com.openmemo.glasses.service.weatherPayload
import com.openmemo.glasses.weather.OpenMeteo
import com.openmemo.glasses.weather.WeatherCodes
import com.openmemo.glasses.weather.WeatherNow
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class WeatherTests {

    @Test
    fun weatherPacket_matchesCapture() {
        // 0x02/0x03 {"c","w","t","i","l","h"}, as the official app sent it on a unit change (HCI capture, 1.0.4.127).
        val pkg = MemoProtocol.pushWeather(WeatherPayload("Oslo", "Patchy rain nearby", 46, 305, 46, 54))
        assertEquals(listOf(0x02, 0x03), listOf(pkg.serviceId, pkg.commandId))
        val json = JSONObject(pkg.bodyFields.single().asUtf8())
        assertEquals(setOf("c", "w", "t", "i", "l", "h"), json.keys().asSequence().toSet())
        assertEquals(305, json.getInt("i"))
        assertEquals(54, json.getInt("h"))
    }

    @Test
    fun wmoCodes_mapToQWeatherIcons() {
        assertEquals(100, WeatherCodes.look(0).qweatherIcon)
        assertEquals(104, WeatherCodes.look(3).qweatherIcon)
        assertEquals(305, WeatherCodes.look(61).qweatherIcon)
        assertEquals(400, WeatherCodes.look(71).qweatherIcon)
        assertEquals(302, WeatherCodes.look(95).qweatherIcon)
        assertEquals(999, WeatherCodes.look(42).qweatherIcon)
    }

    @Test
    fun payload_convertsToFahrenheit() {
        // The official app turned 8/8/12 °C into 46/46/54 °F.
        val now = WeatherNow(temperature = 8.0, low = 8.0, high = 12.0, wmoCode = 61)
        assertEquals(WeatherPayload("Here", "Light rain", 46, 305, 46, 54), weatherPayload("Here", now, fahrenheit = true))
        assertEquals(WeatherPayload("Here", "Light rain", 8, 305, 8, 12), weatherPayload("Here", now, fahrenheit = false))
    }

    @Test
    fun openMeteo_parsesForecastAndPlaces() {
        val now = OpenMeteo.parseCurrent(
            """{"current":{"temperature_2m":7.6,"weather_code":3},"daily":{"temperature_2m_min":[4.1],"temperature_2m_max":[9.9]}}"""
        )
        assertEquals(WeatherNow(7.6, 4.1, 9.9, 3), now)
        val places = OpenMeteo.parsePlaces(
            """{"results":[{"name":"Oslo","latitude":59.91,"longitude":10.75,"admin1":"Oslo","country":"Norway"}]}"""
        )
        assertEquals("Oslo", places.single().name)
        assertEquals("Oslo, Norway", places.single().detail)
        assertEquals(emptyList<Any>(), OpenMeteo.parsePlaces("{}"))
    }
}
