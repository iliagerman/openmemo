package com.openmemo.glasses.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.data.TeleprompterScript
import com.openmemo.glasses.protocol.HebrewGlyphEngine
import com.openmemo.glasses.service.PrompterMode
import com.openmemo.glasses.service.TeleprompterSession
import java.util.UUID

@Composable
fun TeleprompterScreen(app: OpenMemoApp) {
    val settings by app.settingsStore.settings.collectAsState()
    val scripts by app.settingsStore.scripts.collectAsState()
    val vfState by app.teleprompterVoice.state.collectAsState()

    // The session lives outside this screen: Quick Launch on the glasses can start it too.
    val prompter by app.teleprompter.state.collectAsState()
    var selectedId by remember { mutableStateOf(prompter.scriptId ?: scripts.firstOrNull()?.id ?: "") }
    val isLive = prompter.live
    val activeScript = scripts.firstOrNull { it.id == (if (isLive) prompter.scriptId else selectedId) } ?: scripts.firstOrNull()
    val isVoiceFollow = isLive && prompter.mode == PrompterMode.VOICE
    val isAutoScrolling = isLive && prompter.mode == PrompterMode.AUTO
    var previewLine by remember { mutableIntStateOf(0) }
    var editingScript by remember { mutableStateOf<TeleprompterScript?>(null) }

    val charsPerLine = settings.teleCharsPerLine.coerceIn(16, TeleprompterSession.GLASSES_CHARS)
    val logicalLines = remember(activeScript, charsPerLine) {
        if (activeScript == null) emptyList()
        else HebrewGlyphEngine.wrapAndShapeLines(activeScript.content, charsPerLine, enableVisualRtl = false)
    }
    val lastLine = (logicalLines.size - 1).coerceAtLeast(0)
    val clampedPage = (if (isLive) prompter.line else previewLine).coerceIn(0, lastLine)

    fun windowOf(lines: List<String>, line: Int): List<String> =
        (line - FOCUS_ROW until line - FOCUS_ROW + GLASSES_ROWS).map { lines.getOrElse(it) { "" } }

    fun pushCurrentPage(line: Int) {
        if (isLive) app.teleprompter.moveTo(line) else previewLine = line.coerceIn(0, lastLine)
    }

    /** Starts on the glasses in [mode], or switches mode while live; [mode] again goes back to turning pages by hand. */
    fun toggleMode(mode: PrompterMode) {
        val script = activeScript ?: return
        when {
            !isLive -> app.teleprompter.start(script, clampedPage, mode)
            prompter.mode == mode -> app.teleprompter.setMode(PrompterMode.MANUAL)
            else -> app.teleprompter.setMode(mode)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ScreenHeader("Prompter")
        // 1. Live Lens Preview
        SectionCard("Glasses preview (line ${clampedPage + 1}/${lastLine + 1})") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black)
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    windowOf(logicalLines, clampedPage).forEachIndexed { row, line ->
                        val inBox = row in FOCUS_ROW until FOCUS_ROW + 3
                        Text(
                            text = line,
                            color = if (inBox) Accent else Accent.copy(alpha = 0.45f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 15.sp,
                            lineHeight = 20.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (isVoiceFollow || vfState.lastHeard.isNotBlank()) {
                Text(
                    text = "Voice Follow: ${vfState.statusText} (${vfState.matchedWordIndex}/${vfState.totalWords} words)" +
                        if (vfState.lastHeard.isNotBlank()) "\nHeard: \"${vfState.lastHeard.take(60)}\"" else "",
                    color = if (vfState.isListening) Accent else TextMuted,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(6.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        // Following the speaker is the default; Voice Follow / Auto WPM switch modes.
                        if (!isLive) activeScript?.let { app.teleprompter.start(it, 0, PrompterMode.VOICE) }
                        else app.teleprompter.stop()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isLive) DangerRed else Accent
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isLive) "Stop Prompter" else "Start on Glasses")
                }

                Button(
                    onClick = { toggleMode(PrompterMode.VOICE) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isVoiceFollow) WarnAmber else SurfaceDark
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isVoiceFollow) "Pause following" else "Follow my voice")
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { pushCurrentPage(clampedPage - PAGE_STEP) },
                    enabled = clampedPage > 0,
                    modifier = Modifier.weight(1f)
                ) { Text("Prev Page") }
                OutlinedButton(
                    onClick = { toggleMode(PrompterMode.AUTO) },
                    modifier = Modifier.weight(1f)
                ) { Text(if (isAutoScrolling) "Pause WPM" else "Auto WPM") }
                OutlinedButton(
                    onClick = { pushCurrentPage(clampedPage + PAGE_STEP) },
                    enabled = clampedPage < lastLine,
                    modifier = Modifier.weight(1f)
                ) { Text("Next Page") }
            }
        }

        // 2. Scripts Library
        SectionCard("Scripts Library") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${scripts.size} scripts saved locally", color = TextMuted, fontSize = 12.sp)
                Button(onClick = {
                    editingScript = TeleprompterScript(UUID.randomUUID().toString(), "", "")
                }) { Text("+ New Script") }
            }
            Spacer(Modifier.height(8.dp))
            scripts.forEach { script ->
                val isSelected = script.id == activeScript?.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedId = script.id
                            previewLine = 0
                            if (isLive) app.teleprompter.start(script, 0, prompter.mode)
                        },
                        label = { Text(script.title.ifBlank { "Untitled" }, maxLines = 1) },
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { editingScript = script }) { Text("Edit") }
                    if (scripts.size > 1) {
                        TextButton(onClick = {
                            app.settingsStore.saveScripts(scripts.filterNot { it.id == script.id })
                        }) { Text("Del", color = DangerRed) }
                    }
                }
            }
        }

        // 3. Teleprompter Tuning
        SectionCard("Teleprompter Controls & Layout") {
            SliderRow("Auto-Scroll Speed (WPM)", settings.teleWpm, 50..260) { v ->
                app.settingsStore.update { it.copy(teleWpm = v) }
            }
            SliderRow("Font Size (px)", settings.teleFontSize, 18..42) { v ->
                app.settingsStore.update { it.copy(teleFontSize = v) }
            }
            SliderRow("Chars per Line", settings.teleCharsPerLine, 16..46) { v ->
                app.settingsStore.update { it.copy(teleCharsPerLine = v) }
            }
            SliderRow("Lines per Page", settings.teleLinesPerPage, 2..6) { v ->
                app.settingsStore.update { it.copy(teleLinesPerPage = v) }
            }
            SettingToggle("Turn pages with phone Volume Up / Down keys", settings.teleVolumeKeyTurn) { v ->
                app.settingsStore.update { it.copy(teleVolumeKeyTurn = v) }
            }
        }
    }

    editingScript?.let { draft ->
        var title by remember(draft.id) { mutableStateOf(draft.title) }
        var body by remember(draft.id) { mutableStateOf(draft.content) }
        AlertDialog(
            onDismissRequest = { editingScript = null },
            title = { Text("Edit Teleprompter Script") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text("Script text") },
                        minLines = 6,
                        maxLines = 12,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val updated = TeleprompterScript(draft.id, title.ifBlank { "Untitled" }, body)
                    val exists = scripts.any { it.id == draft.id }
                    val next = if (exists) scripts.map { if (it.id == draft.id) updated else it } else scripts + updated
                    app.settingsStore.saveScripts(next)
                    selectedId = updated.id
                    editingScript = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingScript = null }) { Text("Cancel") }
            }
        )
    }
}

private const val GLASSES_ROWS = TeleprompterSession.GLASSES_ROWS
private const val FOCUS_ROW = TeleprompterSession.FOCUS_ROW
private const val PAGE_STEP = TeleprompterSession.PAGE_STEP
