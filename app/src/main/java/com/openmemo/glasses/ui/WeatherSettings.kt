package com.openmemo.glasses.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.data.AppSettings
import com.openmemo.glasses.weather.WeatherPlace
import kotlinx.coroutines.launch

/** The weather beside the clock on the glasses' Home screen: where it's for, and in which unit. */
@Composable
internal fun WeatherSettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val weather by app.weatherSync.state.collectAsState()
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(false) }
    fun sync() = scope.launch { app.weatherSync.syncToGlasses() }
    // The phone's location is used only once the permission is granted.
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) {
            app.settingsStore.update { it.copy(weatherSource = AppSettings.WEATHER_PHONE) }
            sync()
        }
    }
    SectionLabel("Weather")
    GroupCard {
        val sources = listOf(AppSettings.WEATHER_OFF, AppSettings.WEATHER_PLACE, AppSettings.WEATHER_PHONE)
        ChoiceRow("Weather for", sources, s.weatherSource, label = {
            when (it) {
                AppSettings.WEATHER_PLACE -> "A place you pick"
                AppSettings.WEATHER_PHONE -> "Where the phone is"
                else -> "Off"
            }
        }) { v ->
            when {
                v == AppSettings.WEATHER_PHONE && !app.weatherSync.hasLocationPermission() ->
                    askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                v == AppSettings.WEATHER_PLACE && s.weatherPlaceName.isEmpty() -> searching = true
                else -> {
                    app.settingsStore.update { it.copy(weatherSource = v) }
                    sync()
                }
            }
        }
        if (s.weatherSource == AppSettings.WEATHER_PLACE) {
            RowDivider()
            SettingRow("Place", s.weatherPlaceName.ifEmpty { "Pick a place" }, onClick = { searching = true })
        }
        RowDivider()
        ChoiceRow("Temperature unit", listOf(false, true), s.weatherFahrenheit, label = { if (it) "°F" else "°C" }) { v ->
            app.settingsStore.update { it.copy(weatherFahrenheit = v) }
            sync()
        }
        if (s.weatherSource != AppSettings.WEATHER_OFF) {
            RowDivider()
            SettingRow("Send to glasses now", weather.statusMessage, onClick = { sync() })
        }
    }
    Text(
        "Weather comes from Open-Meteo (open-meteo.com), which gets only the place's coordinates, or the name you " +
            "search for. A place you pick needs no location permission.",
        color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
    )
    if (searching) {
        PlaceSearchDialog(app, onDismiss = { searching = false }) { place ->
            searching = false
            app.settingsStore.update {
                it.copy(
                    weatherSource = AppSettings.WEATHER_PLACE, weatherPlaceName = place.name,
                    weatherPlaceLat = place.latitude, weatherPlaceLon = place.longitude
                )
            }
            sync()
        }
    }
}

/** Searches Open-Meteo's places by name. */
@Composable
private fun PlaceSearchDialog(app: OpenMemoApp, onDismiss: () -> Unit, onPick: (WeatherPlace) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<WeatherPlace>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    fun search() = scope.launch {
        message = "Searching…"
        runCatching { app.weatherSync.openMeteo.searchPlaces(query, java.util.Locale.getDefault().language) }
            .onSuccess { results = it; message = if (it.isEmpty()) "No places found" else null }
            .onFailure { message = "Couldn't search: ${it.message}" }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Weather place") },
        text = {
            Column {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("City or town") }, modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = { search() }, enabled = query.isNotBlank()) { Text("Search") }
                message?.let { Text(it, color = TextMuted, fontSize = 12.sp) }
                results.forEach { place ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(place) }.padding(vertical = 8.dp)) {
                        Column {
                            Text(place.name, color = TextPrimary)
                            if (place.detail.isNotEmpty()) Text(place.detail, color = TextMuted, fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
