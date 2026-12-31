package com.openmemo.glasses.service

import android.speech.SpeechRecognizer
import com.openmemo.glasses.HardwareKeyBus
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.ai.GlassesDisplayOwner
import com.openmemo.glasses.ai.TeleprompterVoiceFollower
import com.openmemo.glasses.bluetooth.GlassesEvent
import com.openmemo.glasses.data.TeleprompterScript
import com.openmemo.glasses.protocol.HebrewGlyphEngine
import com.openmemo.glasses.protocol.MemoProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** How the script moves: by hand (page turns), with the speaker's voice, or at a steady words-per-minute. */
enum class PrompterMode { MANUAL, VOICE, AUTO }

data class PrompterState(
    val live: Boolean = false,
    val scriptId: String? = null,
    /** The line at the top of the glasses' focus box. */
    val line: Int = 0,
    val mode: PrompterMode = PrompterMode.MANUAL,
    /** Paused from the glasses (a tap); voice follow and auto-scroll wait. */
    val paused: Boolean = false
)

/**
 * The teleprompter on the glasses, for the Prompter screen and for Quick Launch's Teleprompter picked on the glasses.
 * The glasses show 8 rows of up to 36 characters, redrawn in place; their focus box covers rows 3..5, so the line
 * being read sits at row 3 with earlier lines above and the next below.
 */
class TeleprompterSession(private val app: OpenMemoApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PrompterState())
    val state: StateFlow<PrompterState> = _state.asStateFlow()

    private var script: TeleprompterScript? = null
    private var glassesLines: List<String> = emptyList()
    private var lineWordEnds: List<Int> = emptyList()
    private var jobs: List<Job> = emptyList()
    private var modeJob: Job? = null

    val lastLine: Int get() = (glassesLines.size - 1).coerceAtLeast(0)

    /** Opens the teleprompter on the glasses with [script], from [startLine]. */
    fun start(script: TeleprompterScript, startLine: Int = 0, mode: PrompterMode = PrompterMode.VOICE) {
        stopJobs()
        this.script = script
        layOut(script)
        val line = startLine.coerceIn(0, lastLine)
        _state.value = PrompterState(live = true, scriptId = script.id, line = line, mode = mode)
        GlassesDisplayOwner.busyWith = "teleprompter"
        val settings = app.settingsStore.settings.value
        HardwareKeyBus.captureVolumeKeys = settings.teleVolumeKeyTurn
        jobs = listOf(
            scope.launch {
                app.transport.ensureGlyphsForText(script.content)
                app.transport.closeTextDisplay()
                app.transport.sendAckTracked(
                    MemoProtocol.teleprompterStart(
                        fontSize = 1, lineSpace = 1, mode = 1,
                        brightness = settings.brightness, position = settings.verticalPosition,
                        distance = settings.focalDistance, showTimer = false
                    ),
                    waitAck = true, timeoutMs = 1500L
                )
                delay(600L)
                moveTo(line, syncVoice = false)
                delay(300L)
                app.transport.sendAckTracked(MemoProtocol.teleprompterResume(), waitAck = false)
                setMode(mode)
            },
            scope.launch { HardwareKeyBus.pageTurnEvents.collect { moveBy(it * PAGE_STEP) } },
            // Chars per line (and the right-to-left setting) re-wrap the script while it's showing.
            scope.launch {
                app.settingsStore.settings.map { it.teleCharsPerLine to it.visualRtlOrder }.distinctUntilChanged().drop(1).collect {
                    layOut(script)
                    moveTo(_state.value.line, syncVoice = false)
                }
            },
            scope.launch {
                app.transport.events.collect { ev ->
                    when (ev) {
                        is GlassesEvent.TeleprompterPageTurn -> moveBy(ev.delta * PAGE_STEP)
                        is GlassesEvent.TeleprompterPaused -> onGlassesPause(ev.paused)
                        // A long-press on the glasses closes the teleprompter.
                        is GlassesEvent.TempleGesture -> if (ev.code == GESTURE_CLOSE_VIEW) stop(notifyGlasses = false)
                        else -> Unit
                    }
                }
            }
        )
    }

    /** Starts the last script shown, or the first saved one, as when Teleprompter is picked on the glasses. */
    fun startFromGlasses() {
        val scripts = app.settingsStore.scripts.value
        val pick = scripts.firstOrNull { it.id == script?.id } ?: scripts.firstOrNull() ?: return
        // Voice follow needs the phone's speech recognizer; without one, the glasses turn the pages.
        val mode = if (SpeechRecognizer.isRecognitionAvailable(app)) PrompterMode.VOICE else PrompterMode.MANUAL
        start(pick, 0, mode)
    }

    fun stop(notifyGlasses: Boolean = true) {
        if (!_state.value.live) return
        stopJobs()
        app.teleprompterVoice.stop()
        HardwareKeyBus.captureVolumeKeys = false
        if (GlassesDisplayOwner.busyWith == "teleprompter") GlassesDisplayOwner.busyWith = null
        _state.value = _state.value.copy(live = false, paused = false)
        if (notifyGlasses) app.transport.sendNoWait(MemoProtocol.teleprompterStop())
    }

    /** Shows the script with [line] at the top of the focus box. */
    fun moveTo(line: Int, syncVoice: Boolean = true) {
        val s = _state.value
        if (!s.live) return
        val target = line.coerceIn(0, lastLine)
        _state.value = s.copy(line = target)
        if (syncVoice && s.mode == PrompterMode.VOICE) app.teleprompterVoice.syncCursor(wordsBefore(target))
        val window = (target - FOCUS_ROW until target - FOCUS_ROW + GLASSES_ROWS).map { glassesLines.getOrElse(it) { "" } }
        scope.launch { app.transport.sendAckTracked(MemoProtocol.teleprompterSendPage(1, window), waitAck = false) }
    }

    fun moveBy(delta: Int) = moveTo(_state.value.line + delta)

    fun setMode(mode: PrompterMode) {
        modeJob?.cancel()
        app.teleprompterVoice.stop()
        _state.value = _state.value.copy(mode = mode)
        val s = _state.value
        val script = script ?: return
        if (!s.live || s.paused) return
        modeJob = when (mode) {
            PrompterMode.MANUAL -> null
            PrompterMode.VOICE -> {
                // A Hebrew script is followed in Hebrew; anything else in the language the app speaks.
                val lang = if (HebrewGlyphEngine.containsHebrew(script.content)) "he-IL"
                else app.settingsStore.settings.value.appLanguage.speechTag
                app.teleprompterVoice.start(scriptText = script.content, startWordIndex = wordsBefore(s.line), languageCode = lang) { matched ->
                    val spoken = lineWordEnds.indexOfFirst { it > matched }.let { if (it < 0) lastLine else it }
                    if (spoken > _state.value.line) moveTo(spoken, syncVoice = false)
                }
                null
            }
            PrompterMode.AUTO -> scope.launch {
                // One line at a time, paced by the words on that line and the WPM setting.
                while (true) {
                    val words = TeleprompterVoiceFollower.tokenize(logicalLine(_state.value.line)).size.coerceAtLeast(2)
                    delay((words * 60_000L) / app.settingsStore.settings.value.teleWpm.coerceIn(40, 300))
                    if (_state.value.line < lastLine) moveTo(_state.value.line + 1) else break
                }
                _state.value = _state.value.copy(mode = PrompterMode.MANUAL)
            }
        }
    }

    /** A tap on the glasses pauses (0x04/0x0A) or resumes (0x04/0x0B); the official app echoes it back. */
    private fun onGlassesPause(paused: Boolean) {
        if (!_state.value.live) return
        app.transport.sendNoWait(if (paused) MemoProtocol.teleprompterPause() else MemoProtocol.teleprompterResume())
        _state.value = _state.value.copy(paused = paused)
        if (paused) {
            modeJob?.cancel()
            app.teleprompterVoice.stop()
        } else {
            setMode(_state.value.mode)
        }
    }

    private var logicalLines: List<String> = emptyList()

    private fun layOut(script: TeleprompterScript) {
        val settings = app.settingsStore.settings.value
        val chars = settings.teleCharsPerLine.coerceIn(16, GLASSES_CHARS)
        logicalLines = HebrewGlyphEngine.wrapAndShapeLines(script.content, chars, enableVisualRtl = false)
        glassesLines = HebrewGlyphEngine.wrapAndShapeLines(script.content, chars, settings.visualRtlOrder)
        var running = 0
        lineWordEnds = logicalLines.map { running += TeleprompterVoiceFollower.tokenize(it).size; running }
    }

    private fun logicalLine(i: Int) = logicalLines.getOrElse(i) { "" }

    private fun wordsBefore(line: Int) = if (line == 0) 0 else lineWordEnds.getOrElse(line - 1) { 0 }

    private fun stopJobs() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        modeJob?.cancel()
        modeJob = null
    }

    companion object {
        const val GLASSES_ROWS = 8
        const val GLASSES_CHARS = 36
        /** First row of the firmware focus box (rows 3..5). */
        const val FOCUS_ROW = 3
        /** Volume keys, page turns on the glasses and Prev / Next move one focus box (3 lines). */
        const val PAGE_STEP = 3
        /** 0x01/0x1D code for a long-press that closed the glasses' teleprompter view. */
        private const val GESTURE_CLOSE_VIEW = 5
    }
}
