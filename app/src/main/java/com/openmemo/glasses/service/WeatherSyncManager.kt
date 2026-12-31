package com.openmemo.glasses.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.openmemo.glasses.bluetooth.ConnectionState
import com.openmemo.glasses.bluetooth.GlassesTransport
import com.openmemo.glasses.data.AppSettings
import com.openmemo.glasses.data.SettingsStore
import com.openmemo.glasses.protocol.MemoProtocol
import com.openmemo.glasses.protocol.WeatherPayload
import com.openmemo.glasses.weather.OpenMeteo
import com.openmemo.glasses.weather.WeatherCodes
import com.openmemo.glasses.weather.WeatherNow
import com.openmemo.glasses.weather.WeatherPlace
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.coroutines.resume

data class WeatherSyncState(val statusMessage: String = "Weather is off")

/**
 * Puts the weather beside the clock on the glasses' Home screen, from Open-Meteo, for a place the user picked by
 * name or for where the phone is. The official app sends it on connect and when it changes; OpenMemo sends it on
 * connect, every half hour while connected, and when a weather setting changes.
 */
class WeatherSyncManager(
    private val context: Context,
    private val settingsStore: SettingsStore,
    private val transport: GlassesTransport,
    val openMeteo: OpenMeteo = OpenMeteo()
) {
    private val _state = MutableStateFlow(WeatherSyncState())
    val state: StateFlow<WeatherSyncState> = _state.asStateFlow()

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Fetches the weather and sends it to the glasses; false if there was none to send. */
    suspend fun syncToGlasses(): Boolean {
        val cfg = settingsStore.settings.value
        val place = when (cfg.weatherSource) {
            AppSettings.WEATHER_PLACE -> cfg.weatherPlaceName.takeIf { it.isNotEmpty() }
                ?.let { WeatherPlace(it, cfg.weatherPlaceLat, cfg.weatherPlaceLon) }
                ?: return false.also { status("Pick a place for the weather") }
            AppSettings.WEATHER_PHONE -> phonePlace() ?: return false
            else -> return false.also { status("Weather is off") }
        }
        val now = runCatching { openMeteo.current(place.latitude, place.longitude) }
            .getOrElse { return false.also { _ -> status("Couldn't get the weather: ${it.message}") } }
        val payload = weatherPayload(place.name, now, cfg.weatherFahrenheit)
        if (transport.status.value.state != ConnectionState.CONNECTED) {
            status("${payload.temperature}° ${payload.text} in ${place.name}; connect the glasses to show it")
            return false
        }
        transport.ensureGlyphsForText(payload.place + payload.text)
        val ack = transport.sendAckTracked(MemoProtocol.pushWeather(payload), waitAck = true, timeoutMs = 3000L)
        status(
            if (ack != null) "${payload.temperature}° ${payload.text} in ${place.name}, sent"
            else "${payload.temperature}° ${payload.text} in ${place.name}; the glasses didn't confirm it"
        )
        return ack != null
    }

    /** Where the phone is, named "Here": the glasses show the name, and a lookup of it would need another request. */
    private suspend fun phonePlace(): WeatherPlace? {
        if (!hasLocationPermission()) return null.also { status("Allow OpenMemo to use the phone's location") }
        val loc = currentLocation() ?: return null.also { status("The phone's location isn't known yet") }
        return WeatherPlace("Here", loc.latitude, loc.longitude)
    }

    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = lm.getProviders(true)
        val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
            .firstOrNull { it in providers } ?: return null
        val fresh = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            withTimeoutOrNull(20_000) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val cancel = CancellationSignal()
                    cont.invokeOnCancellation { cancel.cancel() }
                    lm.getCurrentLocation(provider, cancel, context.mainExecutor) { cont.resume(it) }
                }
            }
        } else null
        return fresh ?: providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    }

    private fun status(message: String) {
        _state.value = WeatherSyncState(message)
    }

    companion object {
        const val REFRESH_MS = 30 * 60 * 1000L
    }
}

/** What the glasses show: whole degrees in the unit the user picked, with the QWeather icon for the conditions. */
internal fun weatherPayload(place: String, now: WeatherNow, fahrenheit: Boolean): WeatherPayload {
    val look = WeatherCodes.look(now.wmoCode)
    return WeatherPayload(
        place = place,
        text = look.text,
        temperature = WeatherCodes.degrees(now.temperature, fahrenheit),
        icon = look.qweatherIcon,
        low = WeatherCodes.degrees(now.low, fahrenheit),
        high = WeatherCodes.degrees(now.high, fahrenheit)
    )
}
