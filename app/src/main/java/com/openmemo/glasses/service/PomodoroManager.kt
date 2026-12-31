package com.openmemo.glasses.service

import android.os.SystemClock
import com.openmemo.glasses.bluetooth.GlassesEvent
import com.openmemo.glasses.bluetooth.GlassesTransport
import com.openmemo.glasses.data.SettingsStore
import com.openmemo.glasses.protocol.MemoProtocol
import com.openmemo.glasses.protocol.PomodoroStatus
import com.openmemo.glasses.protocol.TlvType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The glasses' last Pomodoro report, and when it came, to count its time down between reports. */
data class PomodoroState(val status: PomodoroStatus? = null, val receivedAtMs: Long = 0L) {
    /** Seconds left in the current phase, counted down from the last report. */
    fun remainingSeconds(nowMs: Long = SystemClock.elapsedRealtime()): Int {
        val s = status ?: return 0
        if (!s.running) return 0
        return (s.remainingSeconds - ((nowMs - receivedAtMs) / 1000).toInt()).coerceAtLeast(0)
    }
}

/**
 * Starts and ends the glasses' Pomodoro as the official app does. Picked on the glasses or started here, it reads the
 * status and, if the timer isn't running, starts it with the user's lengths; the glasses then run it and report each
 * change. Ending it reads the status too and stops the session it names.
 */
class PomodoroManager(private val settingsStore: SettingsStore, private val transport: GlassesTransport) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(PomodoroState())
    val state: StateFlow<PomodoroState> = _state.asStateFlow()

    init {
        scope.launch {
            transport.events.collect { if (it is GlassesEvent.PomodoroUpdate) update(it.status) }
        }
    }

    suspend fun start() {
        if (readStatus()?.running == true) return
        val s = settingsStore.settings.value
        transport.sendAckTracked(
            MemoProtocol.pomodoroStart(newSessionId(), s.pomodoroFocusMin * 60, s.pomodoroRestMin * 60, s.pomodoroCycles, s.pomodoroFocusMode),
            waitAck = false
        )
    }

    suspend fun stop() {
        val current = readStatus() ?: _state.value.status
        if (current?.running != true) return
        transport.sendAckTracked(MemoProtocol.pomodoroStop(current), waitAck = false)
    }

    private suspend fun readStatus(): PomodoroStatus? {
        val current = transport.sendAckTracked(MemoProtocol.pomodoroStatusQuery(), waitAck = true, timeoutMs = 2000L)
            ?.bodyFields?.firstOrNull { it.type == TlvType.JSON.code }
            ?.let { runCatching { PomodoroStatus.fromJson(JSONObject(it.asUtf8().trimEnd('\u0000'))) }.getOrNull() }
        current?.let { update(it) }
        return current
    }

    private fun update(status: PomodoroStatus) {
        _state.value = PomodoroState(status, SystemClock.elapsedRealtime())
    }

    /** The official app picks a large positive number for each session. */
    private fun newSessionId(): Int = (System.currentTimeMillis() / 1000 % Int.MAX_VALUE).toInt()
}
