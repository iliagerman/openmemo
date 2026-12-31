package com.openmemo.glasses.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.bluetooth.ConnectionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The lengths the glasses' Pomodoro starts with, the timer while it runs, and Start and Stop as in the official app. */
@Composable
internal fun PomodoroSettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val pomodoro by app.pomodoro.state.collectAsState()
    val link by app.transport.status.collectAsState()
    val connected = link.state == ConnectionState.CONNECTED
    val scope = rememberCoroutineScope()
    SectionLabel("Pomodoro")
    GroupCard {
        val status = pomodoro.status
        if (status?.running == true) {
            // Counted down here between the glasses' reports.
            var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
            LaunchedEffect(status) {
                while (true) { now = android.os.SystemClock.elapsedRealtime(); delay(1000) }
            }
            val left = pomodoro.remainingSeconds(now)
            val phase = if (status.phase == 2) "Rest" else "Focus"
            SettingRow("$phase ${status.cycle}/${status.cycles}", "%d:%02d left on the glasses".format(left / 60, left % 60)) {
                TextButton(enabled = connected, onClick = { scope.launch { app.pomodoro.stop() } }) { Text("Stop") }
            }
            RowDivider()
        } else if (connected) {
            SettingRow("Not running", "Starts with the lengths below") {
                TextButton(onClick = { scope.launch { app.pomodoro.start() } }) { Text("Start") }
            }
            RowDivider()
        }
        ChoiceRow("Focus", listOf(15, 20, 25, 30, 45, 50, 60), s.pomodoroFocusMin, label = { "$it min" }) { v ->
            app.settingsStore.update { it.copy(pomodoroFocusMin = v) }
        }
        RowDivider()
        ChoiceRow("Rest", listOf(3, 5, 10, 15, 20), s.pomodoroRestMin, label = { "$it min" }) { v ->
            app.settingsStore.update { it.copy(pomodoroRestMin = v) }
        }
        RowDivider()
        ChoiceRow("Cycles", listOf(1, 2, 3, 4, 6, 8), s.pomodoroCycles, label = { "$it" }) { v ->
            app.settingsStore.update { it.copy(pomodoroCycles = v) }
        }
        RowDivider()
        SwitchRow("Focus mode", s.pomodoroFocusMode, subtitle = "On, the timer takes the glasses' screen. Off, it runs in the background and can't be skipped or ended from the glasses. Takes effect at the next start.") { on ->
            app.settingsStore.update { it.copy(pomodoroFocusMode = on) }
        }
    }
    Text(
        "Start it here or pick Pomodoro in Quick Launch on the glasses. In Focus mode the glasses run the timer: " +
            "tap to pause, double-tap to skip a phase, hold 2 seconds to end.",
        color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
    )
}
