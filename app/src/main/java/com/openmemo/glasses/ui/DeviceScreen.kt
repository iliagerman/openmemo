package com.openmemo.glasses.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.ai.AiLinkState
import com.openmemo.glasses.bluetooth.ConnectionState
import com.openmemo.glasses.data.AppTab
import com.openmemo.glasses.service.RecordingKind
import kotlinx.coroutines.delay

/**
 * Device: the glasses and everything they show, as in the official app's Device tab. Quick Launch (the
 * shortcuts panel), the Status area (clock), the Component area (Home cards) and Display.
 */
@Composable
fun DeviceScreen(app: OpenMemoApp, onOpenTab: (AppTab) -> Unit) {
    val link by app.transport.status.collectAsState()
    val settings by app.settingsStore.settings.collectAsState()
    val connected = link.state == ConnectionState.CONNECTED
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Device", overline = greeting())
        Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.entrance(0)) { GlassesCard(app) }
            ActiveRecordingCard(app, Modifier.entrance(1), onClick = { onOpenTab(AppTab.RECORD) })
            Column(Modifier.entrance(2)) {
                // Quick Launch starts over with each connection (its slots are read from the glasses). The others
                // stay put: rebuilding them would cancel a change still on its way.
                key(link.state, link.deviceAddress) { QuickMenuSettings(app, link) }
                PomodoroSettings(app)
                StatusAreaSettings(app)
                WeatherSettings(app)
                DashboardSettings(app, connected, settings.dashboardDraft)
                DeviceDisplaySettings(app)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun GlassesCard(app: OpenMemoApp) {
    val status by app.transport.status.collectAsState()
    val settings by app.settingsStore.settings.collectAsState()
    val glasses = remember(status.state) { app.transport.listBondedDevices() }
    GroupCard {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val connected = status.state == ConnectionState.CONNECTED
            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                if (connected) PulseRing(Accent, Modifier.size(80.dp), periodMs = 2400)
                Box(Modifier.size(60.dp).clip(RoundedCornerShape(20.dp)).background(CardRaised), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Visibility, null, tint = if (connected) Accent else TextMuted, modifier = Modifier.size(30.dp))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(status.deviceName.ifBlank { settings.lastDeviceName }, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ConnectionChip(status.state)
                    status.batteryPercent?.let { StatusChip("$it%", TextMuted) }
                }
                status.batteryPercent?.let { BatteryBar(it) }
            }
            when (status.state) {
                ConnectionState.CONNECTED -> OutlinedButton(onClick = { app.transport.disconnect() }) { Text("Disconnect") }
                ConnectionState.CONNECTING, ConnectionState.PROBING -> Unit
                else -> glasses.firstOrNull()?.let { dev ->
                    Button(onClick = { app.transport.connect(dev.address) }) { Text("Connect") }
                }
            }
        }
        if (status.state == ConnectionState.ERROR && status.lastError.isNotBlank()) {
            Text(status.lastError, color = DangerRed, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
        if (glasses.isEmpty() && status.state != ConnectionState.CONNECTED) {
            Text("No paired MemoMind glasses. Pair them in Android Bluetooth settings.", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
    }
}

@Composable
fun ConnectionChip(state: ConnectionState) = when (state) {
    ConnectionState.CONNECTED -> StatusChip("Connected", OkGreen, showDot = true)
    ConnectionState.CONNECTING, ConnectionState.PROBING -> StatusChip("Connecting…", WarnAmber, showDot = true)
    ConnectionState.ERROR -> StatusChip("Error", DangerRed, showDot = true)
    ConnectionState.DISCONNECTED -> StatusChip("Disconnected", TextMuted, showDot = true)
}

@Composable
fun AiLinkChip(state: AiLinkState) = when (state) {
    AiLinkState.ONLINE -> StatusChip(state.label, OkGreen, showDot = true)
    AiLinkState.CONNECTING, AiLinkState.OFFLINE -> StatusChip(state.label, WarnAmber, showDot = true)
    AiLinkState.UNAUTHORIZED -> StatusChip(state.label, DangerRed, showDot = true)
    AiLinkState.OFF -> StatusChip(state.label, TextMuted)
}

@Composable
private fun ActiveRecordingCard(app: OpenMemoApp, modifier: Modifier, onClick: () -> Unit) {
    val active by app.recordings.active.collectAsState()
    val rec = active ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(rec.id) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CardLine),
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                PulseRing(DangerRed, Modifier.size(28.dp))
                Box(Modifier.size(11.dp).clip(CircleShape).background(DangerRed))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                val what = if (rec.kind == RecordingKind.MEETING) "Recording meeting" else "All-day recording"
                Text(what, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                Text("${rec.title} · ${formatElapsed(now - rec.startedAtMs)} · ${rec.micLabel}", color = TextMuted, fontSize = 12.sp)
            }
            if (rec.kind == RecordingKind.MEETING) {
                Button(
                    onClick = { app.recordings.stopMeeting() },
                    colors = ButtonDefaults.buttonColors(containerColor = DangerRed)
                ) { Text("Stop") }
            }
        }
    }
}

/** Battery level as a thin amber bar that fills when it first appears. */
@Composable
private fun BatteryBar(percent: Int) {
    val fill = remember { Animatable(0f) }
    LaunchedEffect(percent) { fill.animateTo(percent / 100f, tween(1100, easing = FastOutSlowInEasing)) }
    Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(5.dp).clip(CircleShape).background(CardRaised)) {
        Box(Modifier.fillMaxWidth(fill.value).height(5.dp).clip(CircleShape).background(Accent))
    }
}

private fun greeting(): String = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

fun formatElapsed(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
