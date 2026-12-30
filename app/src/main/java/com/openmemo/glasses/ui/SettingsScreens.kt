package com.openmemo.glasses.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.ViewQuilt
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.data.AiBrain
import com.openmemo.glasses.data.AnswerVoice
import com.openmemo.glasses.ai.SpokenAnswers
import com.openmemo.glasses.data.KeySlot
import com.openmemo.glasses.data.AppLanguage
import com.openmemo.glasses.data.AppSettings
import com.openmemo.glasses.data.SpeechProvider
import com.openmemo.glasses.bluetooth.ConnectionState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.AlertDialog
import com.openmemo.glasses.transcription.ModelState
import com.openmemo.glasses.data.TranscriptionEngine
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalUriHandler
import com.openmemo.glasses.data.CommandMatcher
import com.openmemo.glasses.ai.CommandModelState
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import com.openmemo.glasses.data.AppTab
import com.openmemo.glasses.data.BarLayout
import com.openmemo.glasses.data.withBar
import androidx.compose.runtime.key
import com.openmemo.glasses.data.LongPressAction
import com.openmemo.glasses.protocol.DataPackage
import com.openmemo.glasses.protocol.MemoProtocol
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class SettingsPage(val title: String) {
    HOME("Settings"),
    ABOUT_ME("About me"),
    STORAGE("Storage"),
    RING_REMOTE("Ring remote"),
    GLASSES("Glasses"),
    LANGUAGE("System Language"),
    AI_SERVICE("Agent Settings"),
    RECORDINGS("Recordings"),
    WHISPER_MODELS("Transcription models"),
    NOTIFICATIONS("Notifications"),
    APP_LAYOUT("App layout"),
    ADVANCED("Advanced")
}

@Composable
fun SettingsPageScreen(app: OpenMemoApp, page: SettingsPage, onOpen: (SettingsPage) -> Unit, onBack: () -> Unit) {
    if (page == SettingsPage.NOTIFICATIONS) {
        // The notifications screen has its own scrolling layout.
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(page.title, onBack)
            NotificationsScreen(app)
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader(page.title, onBack)
        Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (page) {
                SettingsPage.HOME -> SettingsHome(onOpen)
                SettingsPage.ABOUT_ME -> AboutMeSettings(app)
                SettingsPage.STORAGE -> StorageSettings(app)
                SettingsPage.RING_REMOTE -> RingRemoteSettings()
                SettingsPage.GLASSES -> GlassesSettings(app)
                SettingsPage.LANGUAGE -> LanguageSettings(app)
                SettingsPage.AI_SERVICE -> AiServiceSettings(app)
                SettingsPage.RECORDINGS -> RecordingSettings(app, onOpen)
                SettingsPage.WHISPER_MODELS -> WhisperModelsScreen(app)
                SettingsPage.APP_LAYOUT -> AppLayoutSettings(app)
                SettingsPage.ADVANCED -> AdvancedSettings(app)
                SettingsPage.NOTIFICATIONS -> Unit
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun SettingsHome(onOpen: (SettingsPage) -> Unit) {
    GroupCard {
        NavRow("Glasses", "Shortcuts panel, temple button, display", Icons.Default.Visibility) { onOpen(SettingsPage.GLASSES) }
        RowDivider()
        NavRow("System Language", "Glasses, app, listening and recordings", Icons.Default.Language) { onOpen(SettingsPage.LANGUAGE) }
        RowDivider()
        NavRow("About me", "Who you are, work, family, people, places", Icons.Default.Person) { onOpen(SettingsPage.ABOUT_ME) }
        RowDivider()
        NavRow("Storage", "Google Drive backup", Icons.Default.Cloud) { onOpen(SettingsPage.STORAGE) }
        RowDivider()
        NavRow("Ring remote", "Map a Bluetooth ring's buttons", Icons.Default.Build) { onOpen(SettingsPage.RING_REMOTE) }
        RowDivider()
        NavRow("Agent Settings", "Who answers, keys, voice", Icons.Default.AutoAwesome) { onOpen(SettingsPage.AI_SERVICE) }
        RowDivider()
        NavRow("Recordings", "Microphone, uploads", Icons.Default.FiberManualRecord) { onOpen(SettingsPage.RECORDINGS) }
        RowDivider()
        NavRow("Notifications", "Which apps reach the glasses", Icons.Default.Notifications) { onOpen(SettingsPage.NOTIFICATIONS) }
        RowDivider()
        NavRow("App layout", "Tabs, order, start page", Icons.Default.ViewQuilt) { onOpen(SettingsPage.APP_LAYOUT) }
        RowDivider()
        NavRow("Advanced", "Packet log, protocol lab", Icons.Default.Build) { onOpen(SettingsPage.ADVANCED) }
    }
}

/** Sends a setting to the glasses and reports whether the glasses acknowledged it. */
private class GlassesApply(private val app: OpenMemoApp, private val scope: CoroutineScope) {
    var result by mutableStateOf<String?>(null)

    fun send(pkg: DataPackage) {
        scope.launch {
            result = "Sending…"
            val ack = app.transport.sendAckTracked(pkg, waitAck = true, timeoutMs = 3000L)
            result = settingReply(ack)
        }
    }
}

@Composable
private fun rememberGlassesApply(app: OpenMemoApp): GlassesApply {
    val scope = rememberCoroutineScope()
    return remember { GlassesApply(app, scope) }
}

@Composable
private fun ApplyResult(apply: GlassesApply) {
    val text = apply.result ?: return
    val color = when {
        text.startsWith("Acknowledged") -> OkGreen
        text == "Sending…" -> TextMuted
        else -> WarnAmber
    }
    Text(text, color = color, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
}

private data class KnownDevice(val mac: String, val name: String, val connected: Boolean)

/** Second device for audio (e.g. a laptop) next to the phone, and the devices the glasses remember. */
@Composable
private fun SecondDeviceSettings(app: OpenMemoApp) {
    val link by app.transport.status.collectAsState()
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf<Boolean?>(null) }
    var devices by remember { mutableStateOf<List<KnownDevice>>(emptyList()) }
    var forget by remember { mutableStateOf<KnownDevice?>(null) }
    suspend fun reload() {
        allowed = app.transport.sendAckTracked(MemoProtocol.querySecondDeviceAllowed())?.bodyFields?.firstOrNull()?.asUint8()?.let { it == 1 }
        val json = app.transport.sendAckTracked(MemoProtocol.queryPairedDevices())?.bodyFields?.firstOrNull()?.asUtf8()
        devices = json?.let { org.json.JSONArray(it) }?.let { arr ->
            (0 until arr.length()).map { i -> arr.getJSONObject(i).let { KnownDevice(it.getString("mac"), it.optString("n"), it.optInt("sta") == 1) } }
        }.orEmpty()
    }
    LaunchedEffect(link.state) { if (link.state == ConnectionState.CONNECTED) reload() }
    if (link.state != ConnectionState.CONNECTED) return
    SectionLabel("Second device")
    GroupCard {
        SwitchRow(
            "Allow a second device for audio", allowed == true, enabled = allowed != null,
            subtitle = "Pair a laptop or tablet too: it uses the glasses' speakers and mic while this phone keeps the display"
        ) { on -> scope.launch { app.transport.sendAckTracked(MemoProtocol.setSecondDeviceAllowed(on)); reload() } }
        if (allowed == true) {
            RowDivider()
            // Verified: the glasses become discoverable right after second-device mode is switched on,
            // so re-sending off -> on opens pairing mode (a button press on the glasses does not).
            SettingRow("Pair a new device", "Makes the glasses visible for about a minute") {
                TextButton(onClick = {
                    scope.launch {
                        app.transport.sendAckTracked(MemoProtocol.setSecondDeviceAllowed(false))
                        delay(2_000L)
                        app.transport.sendAckTracked(MemoProtocol.setSecondDeviceAllowed(true))
                        reload()
                    }
                }) { Text("Start pairing", color = Accent) }
            }
        }
        devices.forEach { d ->
            RowDivider()
            SettingRow(d.name.ifBlank { d.mac }, (if (d.connected) "Connected · " else "Not connected · ") + d.mac, onClick = { forget = d }) {
                Text("Forget", color = DangerRed, fontSize = 13.sp)
            }
        }
    }
    Text(
        "To add the second device: open its Bluetooth settings, tap Start pairing here, then connect to MemoMind One when it appears. This phone stays connected.",
        color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp)
    )
    forget?.let { d ->
        AlertDialog(
            onDismissRequest = { forget = null },
            title = { Text("Forget ${d.name.ifBlank { d.mac }}?") },
            text = { Text("The glasses forget this device; it has to be paired again to connect.") },
            confirmButton = { TextButton(onClick = {
                forget = null
                scope.launch { app.transport.sendAckTracked(MemoProtocol.forgetPairedDevice(d.mac)); reload() }
            }) { Text("Forget", color = DangerRed) } },
            dismissButton = { TextButton(onClick = { forget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PairingSettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    var confirm by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current
    SectionLabel("Pairing")
    GroupCard {
        SettingRow(
            if (s.lastDeviceAddress.isEmpty()) "No glasses paired" else s.lastDeviceName,
            if (s.lastDeviceAddress.isEmpty()) "Pair in Android Bluetooth settings, then Connect on Home" else s.lastDeviceAddress
        ) {}
        if (s.lastDeviceAddress.isNotEmpty()) {
            RowDivider()
            SettingRow("Unpair glasses", "Use the glasses with another phone, or pair them again", onClick = { confirm = true }) {}
        }
        RowDivider()
        SettingRow("Bluetooth settings", "Pair new glasses", onClick = {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
        }) {}
        if (result.isNotEmpty()) Text(result, color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
    }
    SecondDeviceSettings(app)
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Unpair glasses?") },
        text = { Text("OpenMemo disconnects and this phone forgets the glasses. Then pair them with the other phone " +
            "from its Bluetooth settings (put the glasses in pairing mode if they don't show up).") },
        confirmButton = { TextButton(onClick = {
            confirm = false
            result = if (app.transport.forgetGlasses()) "Unpaired. The glasses can now pair with another phone."
            else "Disconnected, but Android didn't remove the pairing. Remove MemoMind One in Bluetooth settings."
        }) { Text("Unpair", color = DangerRed) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
    )
}

@Composable
private fun GlassesSettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val link by app.transport.status.collectAsState()
    val displayApply = rememberGlassesApply(app)

    PairingSettings(app)
    key(link.state, link.deviceAddress) {
        QuickMenuSettings(app, link)
        DashboardSettings(app, link.state == ConnectionState.CONNECTED, s.dashboardDraft)
    }

    SectionLabel("Temple button")
    GroupCard {
        ChoiceRow("Long press", LongPressAction.entries, s.longPressAction, label = { it.label }) { v ->
            app.settingsStore.update { it.copy(longPressAction = v) }
        }
        Text(
            "The glasses firmware has no per-gesture setting (single/double click); long press is handled by OpenMemo.",
            color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 10.dp)
        )
    }

    SectionLabel("Display")
    GroupCard {
        SwitchRow("Wake on head-up", s.headUpWake) { v ->
            app.settingsStore.update { it.copy(headUpWake = v) }
            displayApply.send(MemoProtocol.setHeadUpWake(v))
        }
        RowDivider()
        SwitchRow("Wear detection", s.wearDetection) { v ->
            app.settingsStore.update { it.copy(wearDetection = v) }
            displayApply.send(MemoProtocol.setWearDetection(v))
        }
        RowDivider()
        ChoiceRow("Clock style", listOf(1, 2, 3), s.dashboardTimeStyle, label = { listOf("Minimal", "Standard", "Detailed")[it - 1] }) { v ->
            app.settingsStore.update { it.copy(dashboardTimeStyle = v) }
            displayApply.send(MemoProtocol.setDashboardTimeStyle(v))
        }
        RowDivider()
        DisplaySliders(app)
        ApplyResult(displayApply)
    }

    SectionLabel("Other")
    GroupCard {
        SwitchRow("Glasses wake word", s.kwsWakeup) { v ->
            app.settingsStore.update { it.copy(kwsWakeup = v) }
            displayApply.send(MemoProtocol.setKwsWakeupEnabled(v))
        }
        RowDivider()
        SwitchRow("Sync phone calendar on connect", s.calendarSyncEnabled) { v ->
            app.settingsStore.update { it.copy(calendarSyncEnabled = v) }
        }
    }
}

@Composable
private fun DisplaySliders(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val control = remember { DeviceDisplayControl(app, scope) }
    Text("Changes apply on the glasses as you move the slider.", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    SwitchRow("Auto brightness", s.autoBrightness) { v ->
        app.settingsStore.update { it.copy(autoBrightness = v) }
        control.send(MemoProtocol.setAutoBrightness(v))
    }
    if (!s.autoBrightness) {
        SliderRow("Brightness", s.deviceBrightness, 1..10) { v ->
            app.settingsStore.update { it.copy(deviceBrightness = v) }
            control.send(MemoProtocol.setDeviceBrightness(v))
        }
    }
    SliderRow("Image height", s.screenHeight, 0..8) { v ->
        app.settingsStore.update { it.copy(screenHeight = v) }
        control.send(MemoProtocol.setScreenHeight(v))
    }
    SliderRow("Image distance (${"%.1f".format(1 + 0.5 * s.screenDistance)} m)", s.screenDistance, 0..8) { v ->
        app.settingsStore.update { it.copy(screenDistance = v) }
        control.send(MemoProtocol.setScreenDistance(v))
    }
    ChoiceRow("Screen stays on", listOf(5, 10, 15, 20), s.screenOnTimeSec, label = { "$it s" }) { v ->
        app.settingsStore.update { it.copy(screenOnTimeSec = v) }
        control.send(MemoProtocol.setScreenOnTime(v))
    }
}

@Composable
private fun AiServiceSettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val link by app.aiClient.status.collectAsState()
    var url by remember { mutableStateOf(s.aiServiceUrl) }
    var key by remember { mutableStateOf("") }
    var savedTick by remember { mutableStateOf(0) }
    val hasKey = remember(link, savedTick) { app.secretStore.aiApiKey.isNotEmpty() }

    GroupCard {
        ChoiceRow("Who answers", AiBrain.entries, s.aiBrain, label = { it.label }) { v ->
            app.settingsStore.update { it.copy(aiBrain = v) }
            app.directAi.forget()
        }
        Text(
            when (s.aiBrain) {
                AiBrain.SERVICE -> "Your own server speaking OpenMemo's WebSocket protocol (/openmemo/v1)."
                AiBrain.OPENAI -> "Any server with an OpenAI-compatible /v1/chat/completions: llama.cpp, vLLM, Ollama, OpenAI…"
                AiBrain.CLAUDE, AiBrain.GEMINI -> "${s.aiBrain.label} answers straight from the phone with your own API key."
            },
            color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 10.dp)
        )
    }
    if (s.aiBrain != AiBrain.SERVICE) InAppAgentSettings(app, s.aiBrain)

    if (s.aiBrain == AiBrain.SERVICE) SectionLabel("My AI service")
    else {
        SectionLabel("Extended features")
        Text(
            "Uploads and proactive messages, through your own AI service (WebSocket). Optional.",
            color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp, bottom = 4.dp)
        )
    }
    GroupCard {
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = url, onValueChange = { url = it.trim() }, singleLine = true,
            label = { Text("Server address (wss://…/openmemo/v1)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = key, onValueChange = { key = it }, singleLine = true,
            label = { Text(if (hasKey) "API key (saved, type to replace)" else "API key") },
            visualTransformation = SavedSecretMask(hasKey),
            modifier = Modifier.fillMaxWidth()
        )
        SameKeyAs(app, KeySlot.AI_SERVICE, savedTick) {
            savedTick++
            app.aiClient.restart()
        }
        val urlValid = url.isEmpty() || url.startsWith("wss://") || url.startsWith("ws://")
        if (!urlValid) Text("Address must start with wss://", color = DangerRed, fontSize = 12.sp)
        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            AiLinkChip(link.state)
            Spacer(Modifier.weight(1f))
            Button(enabled = urlValid, onClick = {
                app.settingsStore.update { it.copy(aiServiceUrl = url) }
                if (key.isNotBlank()) app.secretStore.aiApiKey = key
                key = ""
                app.aiClient.restart()
            }) { Text("Save & connect") }
        }
        if (link.detail.isNotBlank()) Text(link.detail, color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
    }

    SectionLabel("Replies")
    GroupCard {
        ChoiceRow(
            "Speech language", AppSettings.speechTags + AppSettings.MIXED_SPEECH, s.aiLanguage,
            label = { tag -> AppLanguage.entries.firstOrNull { it.speechTag == tag }?.label ?: "Mixed" }
        ) { v -> app.settingsStore.update { it.copy(aiLanguage = v) } }
        RowDivider()
        SwitchRow("Play voice replies in glasses", s.aiPlayVoice) { v -> app.settingsStore.update { it.copy(aiPlayVoice = v) } }
        RowDivider()
        SwitchRow("Show text replies on glasses", s.aiShowText) { v -> app.settingsStore.update { it.copy(aiShowText = v) } }
        RowDivider()
        SwitchRow("\"Working on it\" chime", s.aiWorkingChime) { v -> app.settingsStore.update { it.copy(aiWorkingChime = v) } }
        RowDivider()
        SwitchRow("Allow proactive messages", s.aiAllowProactive) { v -> app.settingsStore.update { it.copy(aiAllowProactive = v) } }
    }
    if (s.aiBrain != AiBrain.SERVICE) AnswerVoiceSettings(app)
    SectionLabel("Speech to text")
    SpeechProviderSettings(app)
    SectionLabel("Voice commands")
    CommandMatcherSettings(app)
}

/**
 * Address, model and key of an in-app agent ([brain] is not SERVICE). Keys are kept in SecretStore (Android
 * Keystore), one per provider. Save & test asks the agent a short question and shows what came back.
 */
@Composable
private fun InAppAgentSettings(app: OpenMemoApp, brain: AiBrain) {
    val s by app.settingsStore.settings.collectAsState()
    val scope = rememberCoroutineScope()
    var savedTick by remember { mutableStateOf(0) }
    var url by remember(brain) { mutableStateOf(s.openAiUrl) }
    var model by remember(brain) {
        mutableStateOf(when (brain) { AiBrain.CLAUDE -> s.claudeModel; AiBrain.GEMINI -> s.geminiModel; else -> s.openAiModel })
    }
    var key by remember(brain) { mutableStateOf("") }
    var result by remember(brain) { mutableStateOf("") }
    var testing by remember(brain) { mutableStateOf(false) }
    val hasKey = remember(brain, savedTick) { app.secretStore.llmApiKey(brain).isNotEmpty() }
    val isOpenAi = brain == AiBrain.OPENAI
    val urlValid = !isOpenAi || url.startsWith("https://") || url.startsWith("http://")

    SectionLabel(brain.label)
    GroupCard {
        Spacer(Modifier.height(8.dp))
        if (isOpenAi) {
            OutlinedTextField(
                value = url, onValueChange = { url = it.trim() }, singleLine = true,
                label = { Text("Server address (https://…/v1)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth()
            )
            if (url.isNotEmpty() && !urlValid) Text("Address must start with https://", color = DangerRed, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            value = model, onValueChange = { model = it.trim() }, singleLine = true,
            label = { Text("Model") },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = key, onValueChange = { key = it }, singleLine = true,
            label = { Text(if (hasKey) "API key (saved, type to replace)" else if (isOpenAi) "API key (if the server needs one)" else "API key") },
            visualTransformation = SavedSecretMask(hasKey),
            modifier = Modifier.fillMaxWidth()
        )
        SameKeyAs(app, KeySlot.of(brain), savedTick) { savedTick++ }
        if (isOpenAi) {
            ChoiceRow(
                "Thinking", listOf("", "none", "low", "medium", "high"), s.openAiReasoningEffort,
                label = { if (it.isEmpty()) "Server default" else it },
                subtitle = "\"none\" answers fastest"
            ) { v -> app.settingsStore.update { it.copy(openAiReasoningEffort = v) } }
        }
        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (hasKey) "Key saved on this phone" else "No key yet", color = TextMuted, fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Button(enabled = model.isNotBlank() && urlValid && !testing, onClick = {
                app.settingsStore.update {
                    when (brain) {
                        AiBrain.CLAUDE -> it.copy(claudeModel = model)
                        AiBrain.GEMINI -> it.copy(geminiModel = model)
                        else -> it.copy(openAiUrl = url, openAiModel = model)
                    }
                }
                if (key.isNotBlank()) app.secretStore.setLlmApiKey(brain, key)
                key = ""
                savedTick++
                testing = true
                result = "Asking ${brain.label}…"
                scope.launch {
                    result = runCatching { app.directAi.ask("Say hello in five words or fewer.") }
                        .fold({ "✓ $it" }, { "✗ ${it.message}" })
                    app.directAi.forget() // the test isn't part of the conversation
                    testing = false
                }
            }) { Text("Save & test") }
        }
        if (result.isNotEmpty()) Text(result, color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
    }
}

/**
 * Who reads an in-app agent's answers aloud: off, the phone's text-to-speech or an OpenAI-compatible speech
 * server. The AI service makes its own audio, so this is only shown for in-app agents.
 */
@Composable
private fun AnswerVoiceSettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val scope = rememberCoroutineScope()
    var savedTick by remember { mutableStateOf(0) }
    var url by remember { mutableStateOf(s.voiceServerUrl) }
    var model by remember { mutableStateOf(s.voiceServerModel) }
    var voiceName by remember { mutableStateOf(s.voiceServerVoice) }
    var key by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    val hasKey = remember(savedTick) { app.secretStore.voiceApiKey.isNotEmpty() }
    val isServer = s.answerVoice == AnswerVoice.SERVER
    val urlValid = !isServer || url.startsWith("https://") || url.startsWith("http://")
    // The voices the server lists, if it has /v1/audio/voices; asked again when the address or key changes.
    var voices by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(isServer, url, savedTick) {
        voices = emptyList()
        if (!isServer || url.isBlank() || !urlValid) return@LaunchedEffect
        delay(600) // while the address is being typed
        voices = SpokenAnswers.listVoices(url, app.secretStore.voiceApiKey)
    }

    SectionLabel("Voice")
    GroupCard {
        ChoiceRow("Read answers aloud", AnswerVoice.entries, s.answerVoice, label = { it.label }) { v ->
            app.settingsStore.update { it.copy(answerVoice = v) }
            result = ""
        }
        Text(
            when (s.answerVoice) {
                AnswerVoice.OFF -> "Answers only show as text."
                AnswerVoice.PHONE -> "Android's text-to-speech (Google's, SherpaTTS…). Free and offline."
                AnswerVoice.SERVER -> "Any server with an OpenAI-compatible /v1/audio/speech: OpenAI, Kokoro… Pick a voice that speaks your answer language."
            } + if (s.answerVoice != AnswerVoice.OFF && !s.aiPlayVoice) " \"Play voice replies in glasses\" is off." else "",
            color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 10.dp)
        )
        if (isServer) {
            OutlinedTextField(
                value = url, onValueChange = { url = it.trim() }, singleLine = true,
                label = { Text("Server address (https://…)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth()
            )
            if (url.isNotEmpty() && !urlValid) Text("Address must start with https://", color = DangerRed, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = model, onValueChange = { model = it.trim() }, singleLine = true,
                label = { Text("Model") }, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            VoiceField(voiceName, voices) { voiceName = it }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = key, onValueChange = { key = it }, singleLine = true,
                label = { Text(if (hasKey) "API key (saved, type to replace)" else "API key (if the server needs one)") },
                visualTransformation = SavedSecretMask(hasKey),
                modifier = Modifier.fillMaxWidth()
            )
            SameKeyAs(app, KeySlot.VOICE_SERVER, savedTick) { savedTick++ }
        }
        if (s.answerVoice != AnswerVoice.OFF) {
            Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                Button(enabled = urlValid && !testing && (!isServer || url.isNotBlank()), onClick = {
                    if (isServer) {
                        app.settingsStore.update {
                            it.copy(
                                voiceServerUrl = url,
                                voiceServerModel = model.ifEmpty { SpokenAnswers.DEFAULT_MODEL },
                                voiceServerVoice = voiceName.ifEmpty { SpokenAnswers.DEFAULT_VOICE }
                            )
                        }
                        if (key.isNotBlank()) app.secretStore.voiceApiKey = key
                        key = ""
                        savedTick++
                    }
                    testing = true
                    result = "Speaking…"
                    scope.launch {
                        val error = app.replyPlayer.testVoice(SpokenAnswers.sample(app.settingsStore.settings.value.aiAnswerLanguage))
                        result = if (error == null) "✓ Spoken" else "✗ $error"
                        testing = false
                    }
                }) { Text(if (isServer) "Save & test" else "Test") }
            }
            if (result.isNotEmpty()) Text(result, color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
    }
}

/**
 * The speech server's voice: typed, or picked from [voices] when the server lists them. A typed name that
 * isn't in the list is kept, so the list never stops anyone from using a voice the server didn't report.
 */
@Composable
private fun VoiceField(value: String, voices: List<String>, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        OutlinedTextField(
            value = value, onValueChange = { onChange(it.trim()) }, singleLine = true,
            label = { Text("Voice") },
            supportingText = if (voices.isEmpty()) null else {
                { Text("${voices.size} voices on the server. Pick one or type your own.") }
            },
            trailingIcon = if (voices.isEmpty()) null else {
                {
                    IconButton(onClick = { open = true }) {
                        Icon(Icons.Filled.ArrowDropDown, contentDescription = "Choose a voice")
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            voices.forEach { v ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(v, color = if (v == value) Accent else TextPrimary) },
                    onClick = {
                        onChange(v)
                        open = false
                    }
                )
            }
        }
    }
}

/**
 * "Same key as: AI server · Speech server": saves another setting's key as [target]'s with one tap, for people
 * who use one key for several settings. Only names the settings; the keys never show. [refresh] re-reads them.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SameKeyAs(app: OpenMemoApp, target: KeySlot, refresh: Any?, onCopied: () -> Unit) {
    val sources = remember(target, refresh) { app.secretStore.reusableKeys(target) }
    if (sources.isEmpty()) return
    androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text("Same key as", color = TextMuted, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterVertically))
        sources.forEach { source ->
            TextButton(onClick = {
                app.secretStore.copyKey(source, target)
                onCopied()
            }) { Text(source.label, fontSize = 13.sp) }
        }
    }
}

/** OpenMemo doesn't ship EmbeddingGemma: Google requires each user to accept the Gemma terms and download it. */
@Composable
private fun GemmaModelInstructions() {
    val uri = LocalUriHandler.current
    Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Get the model (one time, about 180 MB)", color = TextPrimary, fontSize = 13.sp)
        listOf(
            "1. Open the model page below and sign in to Hugging Face (free account).",
            "2. Accept Google's Gemma license on that page. Using the model means agreeing to the Gemma Terms of Use " +
                "and its Prohibited Use Policy.",
            "3. Under \"Files\", download embeddinggemma-300M_seq256_mixed-precision.tflite and sentencepiece.model.",
            "4. Come back here, tap Import model files and pick both files."
        ).forEach { Text(it, color = TextMuted, fontSize = 12.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { uri.openUri(GEMMA_MODEL_URL) }) { Text("Model page") }
            TextButton(onClick = { uri.openUri(GEMMA_TERMS_URL) }) { Text("Gemma terms") }
        }
    }
}

private const val GEMMA_MODEL_URL = "https://huggingface.co/litert-community/embeddinggemma-300m"
private const val GEMMA_TERMS_URL = "https://ai.google.dev/gemma/terms"

@Composable
private fun CommandMatcherSettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val classifier = app.commandClassifier
    val model by classifier.status.collectAsState()
    val installed = model.state != CommandModelState.NOT_INSTALLED
    var status by remember { mutableStateOf("") }
    var testText by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val imported = runCatching { classifier.import(uris) }
            status = imported.fold({ "Imported: ${it.joinToString()}" }, { "Import failed: ${it.message}" })
        }
    }
    GroupCard {
        ChoiceRow("Understand commands with", CommandMatcher.entries, s.commandMatcher, label = { it.label }) { v ->
            app.settingsStore.update { it.copy(commandMatcher = v) }
            if (v == CommandMatcher.GEMMA && classifier.isInstalled()) classifier.warmUpInBackground()
        }
        if (s.commandMatcher == CommandMatcher.GEMMA) {
            val (line, color) = when (model.state) {
                CommandModelState.NOT_INSTALLED -> "Off: the model isn't installed. Only the exact phrases work." to WarnAmber
                CommandModelState.LOADING -> "Loading the model…" to TextMuted
                CommandModelState.READY -> "On: the model decides between a command and the AI." to OkGreen
                CommandModelState.FAILED -> "Off: the model failed (${model.error}). Only the exact phrases work." to DangerRed
            }
            Text(line, color = color, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
            if (!installed) GemmaModelInstructions()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Import model files") }
            }
            if (installed) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = testText, onValueChange = { testText = it }, singleLine = true,
                    label = { Text("Try a sentence") }, modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.padding(vertical = 8.dp)) {
                    Spacer(Modifier.weight(1f))
                    Button(enabled = testText.isNotBlank(), onClick = {
                        scope.launch(Dispatchers.IO) {
                            status = runCatching { app.commandClassifier.classify(testText) }
                                .fold({ "→ ${it ?: "no command (goes to the AI)"}" }, { "Model error: ${it.message}" })
                        }
                    }) { Text("Test") }
                }
            }
            if (status.isNotEmpty()) Text(status, color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
    }
    SectionLabel("Actions")
    GroupCard {
        com.openmemo.glasses.ai.VoiceCommand.entries.forEachIndexed { i, command ->
            if (i > 0) RowDivider()
            SwitchRow(
                command.label, command !in s.disabledVoiceCommands,
                subtitle = command.phrases.take(3).joinToString(" · ") { "\"$it\"" }
            ) { on ->
                app.settingsStore.update {
                    it.copy(disabledVoiceCommands = if (on) it.disabledVoiceCommands - command else it.disabledVoiceCommands + command)
                }
            }
        }
    }
    Text(
        "Turned-off actions are sent to the AI as a question. " +
        "Exact phrases: \"next\", \"pause\", \"record meeting\"… EmbeddingGemma also understands other wording " +
            "(\"I don't like this song\") and runs fully on the phone.",
        color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp)
    )
}

@Composable
private fun SpeechProviderSettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    var url by remember { mutableStateOf(s.speechCustomUrl) }
    var model by remember { mutableStateOf(s.speechCustomModel) }
    var key by remember(s.speechProvider) { mutableStateOf("") }
    var savedTick by remember { mutableStateOf(0) }
    val hasKey = remember(s.speechProvider, savedTick) { app.secretStore.speechApiKey(s.speechProvider).isNotEmpty() }
    GroupCard {
        ChoiceRow("Provider", SpeechProvider.entries, s.speechProvider, label = { it.label }) { v ->
            app.settingsStore.update { it.copy(speechProvider = v) }
        }
        if (s.speechProvider != SpeechProvider.PHONE && s.speechProvider != SpeechProvider.ON_DEVICE) {
            if (s.speechProvider == SpeechProvider.CUSTOM) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = url, onValueChange = { url = it.trim() }, singleLine = true,
                    label = { Text("Server address (https://host:port)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = model, onValueChange = { model = it.trim() }, singleLine = true,
                    label = { Text("Model") },
                    supportingText = { Text("The name your server knows the model by. Empty = whisper-1.") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = key, onValueChange = { key = it }, singleLine = true,
                label = { Text(if (hasKey) "API key (saved, type to replace)" else if (s.speechProvider == SpeechProvider.CUSTOM) "API key (optional)" else "API key") },
                visualTransformation = SavedSecretMask(hasKey),
                modifier = Modifier.fillMaxWidth()
            )
            KeySlot.of(s.speechProvider)?.let { slot -> SameKeyAs(app, slot, savedTick) { savedTick++ } }
            val urlValid = s.speechProvider != SpeechProvider.CUSTOM || url.startsWith("https://") || url.startsWith("http://")
            Row(Modifier.padding(vertical = 10.dp)) {
                Spacer(Modifier.weight(1f))
                Button(enabled = urlValid, onClick = {
                    val chosen = model.ifEmpty { com.openmemo.glasses.ai.CloudSpeechToText.DEFAULT_CUSTOM_MODEL }
                    model = chosen
                    app.settingsStore.update { it.copy(speechCustomUrl = url, speechCustomModel = chosen) }
                    if (key.isNotBlank()) app.secretStore.setSpeechApiKey(s.speechProvider, key)
                    key = ""
                    savedTick++
                }) { Text("Save") }
            }
        }
    }
    Text(
        if (s.speechProvider == SpeechProvider.PHONE)
            "Android's free recognizer. It listens through the phone's mic, so keep the phone near you."
        else if (s.speechProvider == SpeechProvider.ON_DEVICE)
            "Android's offline recognizer (Android 12+). Free and private; tries the glasses mic first."
        else
            "Records the glasses mic and sends the clip to ${s.speechProvider.label}. Keys are stored encrypted. " +
                "If the app wasn't opened since the last update, Android blocks background recording and the phone recognizer is used.",
        color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp)
    )
}

@Composable
private fun RecordingSettings(app: OpenMemoApp, onOpen: (SettingsPage) -> Unit) {
    val s by app.settingsStore.settings.collectAsState()
    val pending by app.uploads.pending.collectAsState()
    TranscriptionSettings(app, onOpen)
    SectionLabel("Recording")
    GroupCard {
        ChoiceRow("Meeting microphone", listOf(true, false), s.meetingUseGlassesMic, label = { if (it) "Glasses mic" else "Phone mic" }) { v ->
            app.settingsStore.update { it.copy(meetingUseGlassesMic = v) }
        }
        RowDivider()
        ChoiceRow("Memo Memory microphone", listOf(false, true), s.allDayUseGlassesMic, label = { if (it) "Glasses (built-in)" else "Phone mic" }) { v ->
            app.settingsStore.update { it.copy(allDayUseGlassesMic = v) }
        }
        RowDivider()
        ChoiceRow("Part length", listOf(5, 10, 15, 30), s.recorderChunkMinutes, label = { "$it min" },
            subtitle = "Recordings upload part by part") { v ->
            app.settingsStore.update { it.copy(recorderChunkMinutes = v) }
        }
        RowDivider()
        SwitchRow(
            "Upload to my AI service", s.uploadRecordings,
            subtitle = if (s.uploadRecordings) "Parts upload through your AI service (summaries come back from it)"
            else "Off: audio stays on the phone"
        ) { v -> app.settingsStore.update { it.copy(uploadRecordings = v) } }
        RowDivider()
        SwitchRow("Upload on Wi-Fi only", s.uploadWifiOnly) { v ->
            app.settingsStore.update { it.copy(uploadWifiOnly = v) }
            app.uploads.kick()
        }
        RowDivider()
        SettingRow("Waiting for upload", "Uploaded through your AI service to your storage") {
            Text("${pending.size} parts", color = TextMuted)
        }
    }
}

@Composable
private fun TranscriptionSettings(app: OpenMemoApp, onOpen: (SettingsPage) -> Unit) {
    val s by app.settingsStore.settings.collectAsState()
    val models by app.transcriptions.models.models.collectAsState()
    val states by app.transcriptions.models.states.collectAsState()
    val ready = models.filter { states[it.id] == ModelState.Ready }
    SectionLabel("Transcription")
    GroupCard {
        ChoiceRow("Transcribe recordings", TranscriptionEngine.entries, s.transcriptionEngine, label = { it.label }) { v ->
            app.settingsStore.update { it.copy(transcriptionEngine = v) }
        }
        RowDivider()
        ChoiceRow(
            "Language", AppLanguage.entries.map { it.sttCode } + AppSettings.DETECT_LANGUAGE, s.transcriptionLanguage,
            label = { code -> AppLanguage.entries.firstOrNull { it.sttCode == code }?.label ?: "Detect" }
        ) { v -> app.settingsStore.update { it.copy(transcriptionLanguage = v) } }
        if (s.transcriptionEngine == TranscriptionEngine.PHONE) {
            RowDivider()
            val current = models.firstOrNull { it.id == s.transcriptionModelId }
            ChoiceRow(
                "Model", ready.ifEmpty { listOfNotNull(current) }, current ?: models.first(), label = { it.name },
                subtitle = if (current == null || states[current.id] != ModelState.Ready) "Not downloaded yet - open Models" else current.note
            ) { v -> app.settingsStore.update { it.copy(transcriptionModelId = v.id) } }
            RowDivider()
            NavRow("Models", "Download Whisper models, or add your own", Icons.Default.Build) { onOpen(SettingsPage.WHISPER_MODELS) }
            RowDivider()
            ChoiceRow("Send long recordings to the cloud", listOf(0, 15, 30, 60, 120), s.cloudForLongerThanMin,
                label = { if (it == 0) "Never" else "Over $it min" },
                subtitle = "Uses the cloud provider below; faster for long meetings") { v ->
                app.settingsStore.update { it.copy(cloudForLongerThanMin = v) }
            }
        }
        if (s.transcriptionEngine == TranscriptionEngine.CLOUD || s.cloudForLongerThanMin > 0) {
            RowDivider()
            ChoiceRow("Cloud provider", listOf(SpeechProvider.OPENAI, SpeechProvider.ELEVENLABS, SpeechProvider.CUSTOM), s.transcriptionCloud,
                label = { it.label }, subtitle = if (s.transcriptionCloud == SpeechProvider.CUSTOM) "Server address and model: Settings → Agent Settings → Speech to text" else null) { v ->
                app.settingsStore.update { it.copy(transcriptionCloud = v) }
            }
            if (s.transcriptionCloud != SpeechProvider.CUSTOM) CloudKeyField(app, s.transcriptionCloud)
        }
        if (s.transcriptionEngine != TranscriptionEngine.OFF) {
            RowDivider()
            SwitchRow("Transcribe when a meeting ends", s.autoTranscribe) { v -> app.settingsStore.update { it.copy(autoTranscribe = v) } }
        }
    }
}

/**
 * API key for a cloud speech provider (shared with Settings → Agent Settings → Speech to text), with a live
 * check that the provider accepts it. Saving a working key retries the parts that waited for it.
 */
@Composable
private fun CloudKeyField(app: OpenMemoApp, provider: SpeechProvider) {
    var key by remember(provider) { mutableStateOf("") }
    var savedTick by remember { mutableStateOf(0) }
    val hasKey = remember(provider, savedTick) { app.secretStore.speechApiKey(provider).isNotEmpty() }
    // null = not checked yet, "" = works, else the reason it doesn't
    var check by remember(provider, savedTick) { mutableStateOf<String?>(null) }
    LaunchedEffect(provider, savedTick) {
        if (!hasKey) return@LaunchedEffect
        check = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            com.openmemo.glasses.ai.CloudSpeechToText.checkKey(provider, app.secretStore.speechApiKey(provider))
        }.orEmpty()
        if (check == "") {
            app.transcriptions.resumePending()
            app.dayNotes.backfill()
        }
    }
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = key, onValueChange = { key = it }, singleLine = true,
            label = { Text(if (hasKey) "${provider.label} API key (saved, type to replace)" else "${provider.label} API key") },
            visualTransformation = SavedSecretMask(hasKey),
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Button(enabled = key.isNotBlank(), onClick = {
            app.secretStore.setSpeechApiKey(provider, key.trim())
            key = ""
            savedTick++
        }) { Text("Save") }
    }
    KeySlot.of(provider)?.let { slot -> SameKeyAs(app, slot, savedTick) { savedTick++ } }
    val (text, color) = when {
        !hasKey -> "No key saved yet" to TextMuted
        check == null -> "Checking the key…" to TextMuted
        check == "" -> "Key works ✓" to OkGreen
        else -> check!! to DangerRed
    }
    Text(text, color = color, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
}

@Composable
private fun WhisperModelsScreen(app: OpenMemoApp) {
    val manager = app.transcriptions.models
    val s by app.settingsStore.settings.collectAsState()
    val models by manager.models.collectAsState()
    val states by manager.states.collectAsState()
    Text(
        "Whisper models run fully on the phone. Bigger models are more accurate (especially for Hebrew) but slower. " +
            "Downloads come from Hugging Face; use Wi-Fi.",
        color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
    )
    GroupCard {
        models.forEachIndexed { i, model ->
            if (i > 0) RowDivider()
            val state = states[model.id] ?: ModelState.Missing
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(model.name + if (s.transcriptionModelId == model.id) "  ✓ in use" else "", color = TextPrimary, fontSize = 15.sp)
                Text((if (model.sizeMb > 0) "${model.sizeMb} MB · " else "") + model.note, color = TextMuted, fontSize = 12.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    when (state) {
                        is ModelState.Downloading -> {
                            Text("Downloading ${state.percent}%", color = TextMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { manager.cancel(model) }) { Text("Cancel") }
                        }
                        ModelState.Ready -> {
                            Spacer(Modifier.weight(1f))
                            if (s.transcriptionModelId != model.id) TextButton(onClick = {
                                app.settingsStore.update { it.copy(transcriptionModelId = model.id) }
                            }) { Text("Use") }
                            TextButton(onClick = { manager.delete(model) }) { Text("Delete", color = DangerRed) }
                        }
                        else -> {
                            Text((state as? ModelState.Failed)?.message.orEmpty(), color = DangerRed, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { manager.download(model); app.settingsStore.update { it.copy(transcriptionModelId = model.id) } }) { Text("Download") }
                        }
                    }
                    if (model.custom) TextButton(onClick = { manager.removeCustom(model) }) { Text("Remove") }
                }
            }
        }
    }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    SectionLabel("Add a model")
    GroupCard {
        OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(url, { url = it.trim() }, singleLine = true, label = { Text("Download address of a ggml .bin model") }, modifier = Modifier.fillMaxWidth())
        Text("Any whisper.cpp (ggml) model works, e.g. from huggingface.co/ggerganov/whisper.cpp or a fine-tuned model in ggml format.",
            color = TextMuted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 6.dp))
        Row {
            Spacer(Modifier.weight(1f))
            Button(enabled = url.startsWith("https://"), onClick = { manager.addCustom(name, url); name = ""; url = "" }) { Text("Add") }
        }
    }
}

@Composable
private fun AppLayoutSettings(app: OpenMemoApp) {
    val s by app.settingsStore.settings.collectAsState()
    val startChoices = listOf(AppTab.HOME) + s.barApps.mapNotNull { id -> BarLayout.MOVABLE_TABS.firstOrNull { it.name == id } } + AppTab.MORE
    GroupCard {
        ChoiceRow("Start page", startChoices, s.startTab, label = { it.label }, subtitle = "Opens when you launch the app") { v ->
            app.settingsStore.update { it.copy(startTab = v) }
        }
    }
    SectionLabel("Bottom bar (up to ${BarLayout.MAX_APPS} between Home and More)")
    GroupCard {
        val apps = movableApps()
        val ordered = s.barApps.mapNotNull { id -> apps.firstOrNull { it.id == id } } + apps.filter { it.id !in s.barApps }
        ordered.forEachIndexed { i, a ->
            if (i > 0) RowDivider()
            BarLayoutRow(app, a, s.barApps)
        }
    }
    Text(
        "Apps not in the bar are on More. On More, hold an app and drag it to or from the bar.",
        color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
    )
}

@Composable
private fun BarLayoutRow(app: OpenMemoApp, item: BarApp, bar: List<String>) {
    val index = bar.indexOf(item.id)
    fun save(newBar: List<String>) = app.settingsStore.update { it.withBar(newBar) }
    SettingRow(item.label, item.plugin?.subtitle, icon = item.icon) {
        if (index > 0) IconButton(onClick = { save(BarLayout.move(bar, item.id, -1)) }) {
            Icon(Icons.Default.ArrowUpward, "Move up", tint = TextMuted)
        }
        if (index in 0 until bar.lastIndex) IconButton(onClick = { save(BarLayout.move(bar, item.id, 1)) }) {
            Icon(Icons.Default.ArrowDownward, "Move down", tint = TextMuted)
        }
        Switch(
            checked = index >= 0,
            enabled = index >= 0 || bar.size < BarLayout.MAX_APPS,
            onCheckedChange = { on -> save(if (on) BarLayout.add(bar, item.id) else BarLayout.remove(bar, item.id)) }
        )
    }
}

@Composable
private fun AdvancedSettings(app: OpenMemoApp) {
    val logs by app.transport.packetLogs.collectAsState()
    SectionLabel("Glasses")
    GroupCard {
        SettingRow("Native recorder on glasses", "Recordings stay in the official MemoMind app; OpenMemo can't download them") {
            OutlinedButton(onClick = { app.transport.sendNoWait(MemoProtocol.toggleHardwareLongRecording()) }) { Text("Toggle") }
        }
        RowDivider()
        SettingRow("Restart glasses") {
            OutlinedButton(onClick = { app.transport.sendNoWait(MemoProtocol.restartDevice()) }) { Text("Restart") }
        }
    }
    SectionLabel("Packet log (last 40)")
    GroupCard {
        logs.takeLast(40).forEach { e ->
            Text("${e.timestamp} ${e.direction} ${e.summary}", color = TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.height(8.dp))
    }
    SectionLabel("Protocol lab")
    ProtocolLabSubTab(app)
}
