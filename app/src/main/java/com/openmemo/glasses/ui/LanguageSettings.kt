package com.openmemo.glasses.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import com.openmemo.glasses.bluetooth.ConnectionState
import com.openmemo.glasses.data.AppLanguage
import com.openmemo.glasses.data.AppSettings
import com.openmemo.glasses.protocol.FirmwareLanguages
import kotlinx.coroutines.launch

/** "Español (Spanish)", or just "English". */
private val AppLanguage.pickerLabel get() = if (nativeLabel == label) label else "$nativeLabel ($label)"

private fun speechLabel(tag: String) = AppLanguage.entries.firstOrNull { it.speechTag == tag }?.pickerLabel ?: "Mixed"
private fun recordingLabel(code: String) = AppLanguage.entries.firstOrNull { it.sttCode == code }?.pickerLabel ?: "Detect"

/** One language setting: its mark, its name, and its line in the help. */
private data class Part(val icon: String, val name: String, val help: String) {
    val title get() = "$icon $name"
}

private val GLASSES = Part("👓", "Glasses", "The glasses' own menus. Needs the glasses connected. The MemoMind app also sets this when it connects.")
private val APP = Part("📱", "App", "Letters sent to the lens, and quick replies and the example script until you edit them. The app's screens will follow it once translated.")
private val LISTENS = Part("👂", "Listens", "What the voice assistant hears. Mixed hears English, Hebrew or Spanish.")
private val RECORDINGS = Part("📝", "Recordings", "What recordings are transcribed in. Detect works it out per recording.")
private val ANSWERS = Part("🗣", "Answers", "What the AI answers in: the 👂 language, or the 📱 one when listening is Mixed.")
private val PARTS = listOf(GLASSES, APP, LISTENS, RECORDINGS, ANSWERS)

/** Settings → System Language: one picker per language setting, each offering only the languages it supports. */
@Composable
fun LanguageSettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val glasses by app.transport.status.collectAsState()
    val connected = glasses.state == ConnectionState.CONNECTED
    val scope = rememberCoroutineScope()
    var help by remember { mutableStateOf(false) }

    GroupCard {
        ChoiceRow(
            GLASSES.title, FirmwareLanguages.LIST.indices.toList(), glasses.firmwareLanguage ?: -1,
            label = { FirmwareLanguages.LIST.getOrNull(it)?.label ?: "Unknown" },
            subtitle = if (connected) null else "Connect the glasses to change",
            enabled = connected
        ) { i -> scope.launch { app.transport.setMenuLanguage(i) } }
        RowDivider()
        ChoiceRow(APP.title, AppLanguage.entries, s.appLanguage, label = { it.pickerLabel }) { app.settingsStore.setAppLanguage(it) }
        RowDivider()
        ChoiceRow(LISTENS.title, AppSettings.speechTags + AppSettings.MIXED_SPEECH, s.aiLanguage, label = ::speechLabel) { v ->
            app.settingsStore.update { it.copy(aiLanguage = v) }
        }
        RowDivider()
        ChoiceRow(
            RECORDINGS.title, AppLanguage.entries.map { it.sttCode } + AppSettings.DETECT_LANGUAGE, s.transcriptionLanguage,
            label = ::recordingLabel
        ) { v -> app.settingsStore.update { it.copy(transcriptionLanguage = v) } }
        RowDivider()
        SettingRow(ANSWERS.title, if (s.aiLanguage == AppSettings.MIXED_SPEECH) "Follows 📱 while 👂 is Mixed" else "Follows 👂") {
            Text(speechLabel(s.aiAnswerLanguage), color = TextMuted, fontSize = 13.sp)
        }
        RowDivider()
        SettingRow(if (help) "Hide help" else "Help", onClick = { help = !help }) {
            Icon(Icons.AutoMirrored.Outlined.HelpOutline, null, tint = TextMuted)
        }
    }
    if (help) {
        GroupCard {
            Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PARTS.forEach { Text("${it.icon} ${it.help}", fontSize = 12.sp, lineHeight = 16.sp) }
                Text("Each list offers only the languages that part supports.", color = TextMuted, fontSize = 12.sp, lineHeight = 16.sp)
            }
        }
    }

    if (s.appLanguage.rtl) {
        SectionLabel(s.appLanguage.label)
        GroupCard {
            SwitchRow("Visual RTL shaping", s.visualRtlOrder, "Leave off unless the lens shows Hebrew backwards") { v ->
                app.settingsStore.update { it.copy(visualRtlOrder = v) }
            }
        }
    }

    SectionLabel("Lens")
    GroupCard {
        SwitchRow("Send the language's letters on connect", s.autoUploadLanguageGlyphs) { v ->
            app.settingsStore.update { it.copy(autoUploadLanguageGlyphs = v) }
        }
    }
}
