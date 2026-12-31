package com.openmemo.glasses.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.openmemo.glasses.protocol.DashboardLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Glasses shortcut ids (`Ond` enum in the official app, docs/GLASSES_COMMANDS.md). Used for the 3 panel
 * slots (0x01/0x37) and in the "shortcut picked" event from the glasses (0x01/0x34).
 * Only the ones OpenMemo offers are listed. [phoneActs] is false for those the glasses carry out alone, which a
 * ring press can't stand in for.
 */
enum class GlassesShortcut(val id: Int, val label: String, val phoneActs: Boolean = true) {
    // The glasses show 0 as Captions; OpenMemo answers it by asking the AI.
    ASK_AI(0, "Captions (OpenMemo asks the AI)"),
    RECORD_MEETING(1, "Recorder"),
    // Opens OpenMemo's teleprompter, as the official app opens its own.
    TELEPROMPTER(2, "Teleprompter"),
    PLAY_PAUSE(4, "Play/Pause"),
    PREVIOUS(5, "Previous track"),
    NEXT(6, "Next track"),
    VOLUME_UP(7, "Volume up"),
    VOLUME_DOWN(8, "Volume down"),
    MUTE(9, "Mute toggle"),
    // The glasses only report it; the phone switches between Harman and Quiet mode (HCI capture on 1.0.4.127).
    SOUND_TOGGLE(10, "Sound toggle"),
    BRIGHTNESS_UP(12, "Brightness up"),
    BRIGHTNESS_DOWN(13, "Brightness down"),
    // The glasses do these themselves and send the phone nothing (HCI capture on 1.0.4.127).
    SHUT_DOWN(14, "Shut down", phoneActs = false),
    RESTART(15, "Restart", phoneActs = false),
    // The glasses ask with 0x01/0x44, not a pick; OpenMemo answers with its all-day recording.
    MEMO_MEMORY(18, "Memo Memory"),
    // Starts the glasses' own Pomodoro timer with OpenMemo's focus and rest lengths. Picked on the glasses, which
    // open its screen; whether a start sent without that (a ring press) shows anything is untested.
    POMODORO(20, "Pomodoro", phoneActs = false);

    companion object {
        fun byId(id: Int) = entries.firstOrNull { it.id == id }

        /**
         * What the glasses show for slot [id], in the official app's words (HCI capture of its Quick Launch list on
         * firmware 1.0.4.127). The ones not in [entries] OpenMemo doesn't handle when they're picked.
         */
        fun slotLabel(id: Int) = byId(id)?.label ?: when (id) {
            3 -> "Translator"
            else -> "Glasses action $id"
        }
    }
}

/** Who turns what you say into text. PHONE is Android's free recognizer; the others get the glasses-mic audio. */
enum class SpeechProvider(val label: String) {
    PHONE("Phone (free, phone mic)"),
    ON_DEVICE("Phone on-device (free, offline)"),
    OPENAI("OpenAI"),
    ELEVENLABS("ElevenLabs"),
    CUSTOM("Custom (OpenAI-compatible)")
}

/** How a recognized sentence becomes a command (next song, record meeting…) instead of an AI question. */
enum class CommandMatcher(val label: String) {
    KEYWORDS("Exact phrases"),
    GEMMA("EmbeddingGemma on the phone")
}

/** Who answers a question asked from the glasses (Settings → Agent Settings). */
enum class AiBrain(val label: String, val shortName: String) {
    SERVICE("AI service (WebSocket)", "AI service"),
    OPENAI("OpenAI-compatible", "AI server"),
    CLAUDE("Claude", "Claude"),
    GEMINI("Gemini", "Gemini")
}

/** Who reads an in-app agent's answer aloud (Settings → Agent Settings → Voice). */
enum class AnswerVoice(val label: String) {
    OFF("Off"),
    PHONE("Phone voice"),
    SERVER("Speech server")
}

object AppSettingsDefaults {
    const val DEVICE_NAME = "MemoMind One"
}

/** Who turns recordings into text: nobody, a Whisper model on the phone, or a cloud/server provider. */
enum class TranscriptionEngine(val label: String) {
    OFF("Off"),
    PHONE("On the phone (Whisper)"),
    CLOUD("Cloud or server")
}

/** What OpenMemo does when you long-press the glasses temple button (RX 0x0C/0x20). */
enum class LongPressAction(val label: String) {
    ASK_AI("Ask AI (say \"record meeting\" to record)"),
    TOGGLE_MEETING("Start / stop meeting recording"),
    DISMISS_NATIVE_UI("Dismiss native assistant"),
    NEXT_PAGE("Next page (Prompter)")
}

/**
 * The app's own pages. HOME and MORE always sit at the ends of the bottom bar; the others move between the
 * bar and More (see [BarLayout]). Settings is reached from every page's header.
 */
enum class AppTab(val label: String) {
    /** The Device tab; still HOME in saved settings, which name it so. */
    HOME("Device"),
    DAY("My day"),
    AI("AI"),
    RECORD("Record"),
    PROMPTER("Prompter"),
    NOTIFICATIONS("Notifications"),
    MORE("More")
}

/** The side the display stays on in monocular display, by firmware id (0x01/0x2B; 0 = both). */
enum class Eye(val id: Int, val label: String) {
    LEFT(2, "Left eye"), RIGHT(1, "Right eye")
}

data class TeleprompterScript(
    val id: String,
    val title: String,
    val content: String
)

data class AppSettings(
    // Language (Settings → System Language). Each has its own picker there; see AppLanguage.
    val appLanguage: AppLanguage = AppLanguage.fromDevice(),

    // Device & Connection
    val lastDeviceAddress: String = "",
    val lastDeviceName: String = AppSettingsDefaults.DEVICE_NAME,
    val autoReconnect: Boolean = true,

    // Display & Hardware
    val brightness: Int = 80,
    val verticalPosition: Int = 50,
    val focalDistance: Int = 50,
    val headUpWake: Boolean = true,
    val wearDetection: Boolean = true,
    val kwsWakeup: Boolean = true,
    val recordingLed: Boolean = true,
    val audioMute: Boolean = false,
    val autoVolume: Boolean = true,
    /**
     * The clock style last set from OpenMemo, by firmware id ([com.openmemo.glasses.protocol.ClockStyle]); 0 until
     * one is picked here. The glasses don't report theirs.
     */
    val dashboardTimeStyle: Int = 0,
    /** The glasses' clock: 24-hour (read back as `tf`) or 12-hour. */
    val clock24h: Boolean = true,
    /** The glasses' date: day first (DD/MM) or month first (MM/DD). The glasses don't report it. */
    val dateDayFirst: Boolean = false,
    val mediaDynamicDashboard: Boolean = true,
    val morningMemoEnabled: Boolean = false,

    // Draft only. The glasses do not report the active card and order in device status.
    val dashboardDraft: DashboardLayout = DashboardLayout(),
    val longPressAction: LongPressAction = LongPressAction.ASK_AI,

    // Calendar Sync (Android CalendarContract -> Glasses 0x02/0x08)
    val calendarSyncEnabled: Boolean = true,
    /** How far ahead calendar events go to the glasses: a week, as the Calendar card says ("the coming week"). */
    val calendarLookaheadHours: Int = 168,

    // To-Do card (a task app's list -> Glasses 0x02/0x08, card 9). No list means the card stays empty.
    val todoSourceId: String = "jtx",
    val todoListKey: String = "",
    val todoListName: String = "",
    /** Ticking a to-do off on the glasses marks it done in the task app too: OpenMemo's only write there. */
    val todoMarkDone: Boolean = false,
    /** Where the glasses' weather comes from: [WEATHER_OFF], [WEATHER_PLACE] (picked by name) or [WEATHER_PHONE]. */
    val weatherSource: String = AppSettings.WEATHER_OFF,
    val weatherPlaceName: String = "",
    val weatherPlaceLat: Double = 0.0,
    val weatherPlaceLon: Double = 0.0,
    val weatherFahrenheit: Boolean = java.util.Locale.getDefault().country in AppSettings.FAHRENHEIT_COUNTRIES,

    // Lens text in a script the glasses' own font may not hold (MemoMind firmware LVGL already handles
    // BiDi/RTL natively, so visual reversal defaults OFF). Which glyphs are preloaded follows [appLanguage].
    val autoUploadLanguageGlyphs: Boolean = true,
    val visualRtlOrder: Boolean = false,
    val glyphFontSizePx: Int = 24,

    // Notifications & Replies
    val notificationsEnabled: Boolean = true,
    val readFullMessage: Boolean = true,
    val autoPaginateLongMessages: Boolean = true,
    val notifCharsPerPage: Int = 120,
    val notifPageDelaySec: Int = 4,
    /** Minutes the glasses keep what their Notifications menu showed (0 never clears), as the official app's Auto Clear. */
    val notifAutoClearMin: Int = 5,
    /** Show only the app's icon while the glasses' screen is off (the official app's Icon style). */
    val notifIconStyle: Boolean = false,
    /** While the phone is unlocked with its screen on, the glasses save a notification without popping it up. */
    val notifQuietWhilePhoneInUse: Boolean = true,
    val notifTempleVoiceReply: Boolean = true,
    val notifUseAllowlist: Boolean = false,
    val allowedPackages: Set<String> = emptySet(),
    val blockedPackages: Set<String> = setOf("android", "com.android.systemui", "com.openmemo.glasses"),
    val quickReplies: List<String> = QuickReplies.defaults(appLanguage),

    // Teleprompter
    val teleCharsPerLine: Int = 28,
    val teleWpm: Int = 130,
    val teleVolumeKeyTurn: Boolean = true,

    // Pomodoro on the glasses (the official app's defaults)
    val pomodoroFocusMin: Int = 25,
    val pomodoroRestMin: Int = 5,
    val pomodoroCycles: Int = 1,
    /** The official app's Focus mode, sent as the start's `focus`. */
    val pomodoroFocusMode: Boolean = true,

    // Voice AI (Custom User Server)
    /** Speech language: an [AppLanguage.speechTag] or [MIXED_SPEECH]. */
    val aiLanguage: String = appLanguage.speechTag,
    val speechProvider: SpeechProvider = SpeechProvider.PHONE,
    /** Base address of an OpenAI-compatible server, e.g. https://host:8448 (tools/whisper-server). */
    val speechCustomUrl: String = "",
    /** The model the custom server is asked for. Shared with recordings, like the address. */
    val speechCustomModel: String = com.openmemo.glasses.ai.CloudSpeechToText.DEFAULT_CUSTOM_MODEL,
    val commandMatcher: CommandMatcher = CommandMatcher.GEMMA,
    val disabledVoiceCommands: Set<com.openmemo.glasses.ai.VoiceCommand> = emptySet(),

    // All-Day Recording
    val recorderChunkMinutes: Int = 10,
    val recorderUseBluetoothMic: Boolean = true,

    // App layout
    /** The apps between Home and More in the bottom bar, by [BarLayout] id. */
    val barApps: List<String> = BarLayout.DEFAULT,
    val startTab: AppTab = AppTab.HOME,

    // Who answers (Settings → Agent Settings). The in-app agents' keys live in SecretStore, not here.
    val aiBrain: AiBrain = AiBrain.SERVICE,
    val claudeModel: String = "claude-haiku-5-5",
    val geminiModel: String = "gemini-3.8-flash",
    /** Base address of an OpenAI-compatible server, e.g. https://host/v1. */
    val openAiUrl: String = "",
    val openAiModel: String = "",
    /** Sent as `reasoning_effort`; blank = the server's default, "none" = no thinking. */
    val openAiReasoningEffort: String = "",
    /** Reads in-app agents' answers aloud; the key of the speech server lives in SecretStore. */
    val answerVoice: AnswerVoice = AnswerVoice.OFF,
    /** Base address of an OpenAI-compatible server with /v1/audio/speech, e.g. https://host or https://host/v1. */
    val voiceServerUrl: String = "",
    val voiceServerModel: String = com.openmemo.glasses.ai.SpokenAnswers.DEFAULT_MODEL,
    val voiceServerVoice: String = com.openmemo.glasses.ai.SpokenAnswers.DEFAULT_VOICE,

    // Own AI service (docs/AI_SERVICE_PROTOCOL.md). The API key lives in SecretStore, not here.
    val aiServiceUrl: String = "",
    val aiPlayVoice: Boolean = true,
    val aiShowText: Boolean = true,
    val aiWorkingChime: Boolean = true,
    val aiAllowProactive: Boolean = true,

    // Recordings (meetings + all-day), uploaded to the user's storage via the AI service
    val allDayEnabled: Boolean = false,
    /** true = the glasses' own recording ("Memo Memory", Ogg Opus over the audio channel); false = phone mic. */
    val allDayUseGlassesMic: Boolean = true,
    val meetingUseGlassesMic: Boolean = true,
    val dailySummaryTime: String = "21:00",
    val uploadWifiOnly: Boolean = true,
    /** Off: recordings stay on the phone as raw audio and are never sent for transcription. */
    val uploadRecordings: Boolean = true,
    val transcriptionEngine: TranscriptionEngine = TranscriptionEngine.PHONE,
    val transcriptionModelId: String = "turbo",
    /** OPENAI, ELEVENLABS or CUSTOM; keys and the custom address are shared with Speech to text. */
    val transcriptionCloud: SpeechProvider = SpeechProvider.OPENAI,
    /** With the phone engine, recordings longer than this go to [transcriptionCloud]; 0 = never. */
    val cloudForLongerThanMin: Int = 0,
    /** Transcription language: an [AppLanguage.sttCode] or [DETECT_LANGUAGE]. */
    val transcriptionLanguage: String = appLanguage.sttCode,
    val autoTranscribe: Boolean = true,

    // Device-level display (applied by the glasses to every screen)
    val deviceBrightness: Int = 7,
    val autoBrightness: Boolean = false,
    val screenHeight: Int = 4,
    val screenDistance: Int = 2,
    val screenOnTimeSec: Int = 10,

    /** How far a head turn picks a Quick Launch slot, 1 (low) to 5 (high), as the official app counts. */
    val headSensitivity: Int = 4,

    /** Eco mode: the glasses dim and drop the wake word to save battery (read back as `psm`). */
    val ecoMode: Boolean = false,
    /** In eco mode, one side of the display only (read back as `sdm`), and which side. */
    val monocular: Boolean = false,
    val monocularEye: Eye = Eye.LEFT,
    /** The glasses' sound: Quiet mode (private sound, `eq_mode` 1) or Harman (0). Read back on connect. */
    val soundQuiet: Boolean = true
) {
    companion object {
        const val WEATHER_OFF = "off"
        const val WEATHER_PLACE = "place"
        const val WEATHER_PHONE = "phone"
        /** Countries that read temperatures in °F, for the first-run default. */
        val FAHRENHEIT_COUNTRIES = setOf("US", "LR", "MM", "BS", "BZ", "KY", "PW", "FM", "MH")

        /** Speech in more than one language: recognise whichever the user speaks. */
        const val MIXED_SPEECH = "auto"
        /** Transcription: let the model find the language of each recording. */
        const val DETECT_LANGUAGE = "auto"
        /** Every speech language OpenMemo can ask for, in [AppLanguage]'s order. */
        val speechTags: List<String> = AppLanguage.entries.map { it.speechTag }

        /** Languages a stored `ai_lang` may hold; anything else falls back to the app language. */
        val SPEECH_TAGS: Set<String> = speechTags.toSet() + MIXED_SPEECH

        /** Likewise for the stored `tx_lang`. */
        val TRANSCRIPTION_CODES: Set<String> = AppLanguage.entries.map { it.sttCode }.toSet() + DETECT_LANGUAGE
    }

    /**
     * The tag to ask the AI service (and to show on the lens) for the answer to be in. Mixed listening
     * hears any of the languages but answers in one: the app's own.
     */
    val aiAnswerLanguage: String get() = if (aiLanguage == MIXED_SPEECH) appLanguage.speechTag else aiLanguage

    /**
     * For [MIXED_SPEECH]: the languages to let the recognizer choose between, the app's own first. Android 14+
     * passes these to the recognizer; elsewhere they are a hint and only the first one is used.
     */
    val mixedSpeechTags: List<String>
        get() = listOf(appLanguage.speechTag) + speechTags.filter { it != appLanguage.speechTag }
}

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("openmemo_settings_v1", Context.MODE_PRIVATE)

    init {
        // Older versions kept an AI API key in plain-text prefs; keys now live in SecretStore (encrypted).
        prefs.edit().remove("ai_key").remove("ai_url").remove("ai_whisper_url").apply()
    }

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _scripts = MutableStateFlow(loadScripts(_settings.value.appLanguage))
    val scripts: StateFlow<List<TeleprompterScript>> = _scripts.asStateFlow()

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        if (next == _settings.value) return
        _settings.value = next
        saveSettings(next)
    }

    /** Settings → System Language → App: the language, its quick replies and the example script while they are untouched. */
    @Synchronized
    fun setAppLanguage(language: AppLanguage) {
        update { it.withAppLanguage(language) }
        val scripts = scriptsForLanguage(_scripts.value, language)
        if (scripts != _scripts.value) saveScripts(scripts)
    }

    fun saveScripts(list: List<TeleprompterScript>) {
        _scripts.value = list
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("title", s.title)
                put("content", s.content)
            })
        }
        prefs.edit().putString("tele_scripts_json", arr.toString()).apply()
    }

    private fun loadSettings(): AppSettings {
        val d = AppSettings()

        // An install made before the app had a language keeps the language its speech setting was already using.
        val language = AppLanguage.entries.firstOrNull { it.name == prefs.getString("app_language_v1", null) }
            ?: AppLanguage.fromStored(prefs.getString("ai_lang", null), prefs.getString("tx_lang", null))
            ?: d.appLanguage

        val repliesRaw = prefs.getString("quick_replies_v2", null)
        val replies = if (repliesRaw != null) {
            runCatching {
                val a = JSONArray(repliesRaw)
                List(a.length()) { a.getString(it) }
            }.getOrDefault(QuickReplies.defaults(language))
        } else QuickReplies.defaults(language)

        return AppSettings(
            appLanguage = language,
            lastDeviceAddress = prefs.getString("last_dev_addr", d.lastDeviceAddress) ?: d.lastDeviceAddress,
            lastDeviceName = prefs.getString("last_dev_name", d.lastDeviceName) ?: d.lastDeviceName,
            autoReconnect = prefs.getBoolean("auto_reconnect", d.autoReconnect),
            brightness = prefs.getInt("brightness", d.brightness),
            verticalPosition = prefs.getInt("vertical_pos", d.verticalPosition),
            focalDistance = prefs.getInt("focal_dist", d.focalDistance),
            headUpWake = prefs.getBoolean("head_up_wake", d.headUpWake),
            wearDetection = prefs.getBoolean("wear_detection", d.wearDetection),
            kwsWakeup = prefs.getBoolean("kws_wakeup", d.kwsWakeup),
            recordingLed = prefs.getBoolean("recording_led", d.recordingLed),
            audioMute = prefs.getBoolean("audio_mute", d.audioMute),
            autoVolume = prefs.getBoolean("auto_volume", d.autoVolume),
            dashboardTimeStyle = prefs.getInt("dash_time_style", d.dashboardTimeStyle),
            clock24h = prefs.getBoolean("clock_24h_v1", d.clock24h),
            dateDayFirst = prefs.getBoolean("date_day_first_v1", d.dateDayFirst),
            mediaDynamicDashboard = prefs.getBoolean("media_dyn_dash", d.mediaDynamicDashboard),
            morningMemoEnabled = prefs.getBoolean("morning_memo", d.morningMemoEnabled),
            dashboardDraft = prefs.getString("dashboard_draft_v1", null)?.let { raw ->
                runCatching { DashboardLayout.fromJson(raw) }
                    .onFailure { Log.w("OpenMemoSettings", "Discarding invalid dashboard draft", it) }.getOrNull()
            } ?: d.dashboardDraft,
            longPressAction = runCatching {
                LongPressAction.valueOf(prefs.getString("long_press_action", d.longPressAction.name) ?: d.longPressAction.name)
            }.getOrDefault(d.longPressAction),
            calendarSyncEnabled = prefs.getBoolean("cal_sync_enabled", d.calendarSyncEnabled),
            calendarLookaheadHours = prefs.getInt("cal_lookahead_hrs_v2", d.calendarLookaheadHours),
            todoSourceId = prefs.getString("todo_source_v1", d.todoSourceId) ?: d.todoSourceId,
            todoListKey = prefs.getString("todo_list_key_v1", d.todoListKey) ?: d.todoListKey,
            todoListName = prefs.getString("todo_list_name_v1", d.todoListName) ?: d.todoListName,
            todoMarkDone = prefs.getBoolean("todo_mark_done_v1", d.todoMarkDone),
            weatherSource = prefs.getString("weather_source", d.weatherSource) ?: d.weatherSource,
            weatherPlaceName = prefs.getString("weather_place_name", d.weatherPlaceName) ?: d.weatherPlaceName,
            weatherPlaceLat = prefs.getString("weather_place_lat", null)?.toDoubleOrNull() ?: d.weatherPlaceLat,
            weatherPlaceLon = prefs.getString("weather_place_lon", null)?.toDoubleOrNull() ?: d.weatherPlaceLon,
            weatherFahrenheit = prefs.getBoolean("weather_fahrenheit", d.weatherFahrenheit),
            // The key name is from the Hebrew-only builds; it now covers any language's glyph pack.
            autoUploadLanguageGlyphs = prefs.getBoolean("auto_upload_hebrew", d.autoUploadLanguageGlyphs),
            visualRtlOrder = prefs.getBoolean("visual_rtl_v2", d.visualRtlOrder),
            glyphFontSizePx = prefs.getInt("glyph_font_px_v2", d.glyphFontSizePx),
            notificationsEnabled = prefs.getBoolean("notif_enabled", d.notificationsEnabled),
            readFullMessage = prefs.getBoolean("notif_full_msg", d.readFullMessage),
            autoPaginateLongMessages = prefs.getBoolean("notif_paginate", d.autoPaginateLongMessages),
            notifCharsPerPage = prefs.getInt("notif_chars_page", d.notifCharsPerPage),
            notifPageDelaySec = prefs.getInt("notif_page_delay", d.notifPageDelaySec),
            notifAutoClearMin = prefs.getInt("notif_auto_clear_min", d.notifAutoClearMin),
            notifIconStyle = prefs.getBoolean("notif_icon_style", d.notifIconStyle),
            notifQuietWhilePhoneInUse = prefs.getBoolean("notif_quiet_phone_in_use", d.notifQuietWhilePhoneInUse),
            notifTempleVoiceReply = prefs.getBoolean("notif_temple_voice_reply", d.notifTempleVoiceReply),
            notifUseAllowlist = prefs.getBoolean("notif_use_allowlist", d.notifUseAllowlist),
            allowedPackages = prefs.getStringSet("allowed_pkgs", d.allowedPackages)?.toSet() ?: d.allowedPackages,
            blockedPackages = prefs.getStringSet("blocked_pkgs", d.blockedPackages)?.toSet() ?: d.blockedPackages,
            quickReplies = replies,
            teleCharsPerLine = prefs.getInt("tele_chars_line", d.teleCharsPerLine),
            teleWpm = prefs.getInt("tele_wpm", d.teleWpm),
            teleVolumeKeyTurn = prefs.getBoolean("tele_vol_turn", d.teleVolumeKeyTurn),
            pomodoroFocusMin = prefs.getInt("pomodoro_focus_min", d.pomodoroFocusMin),
            pomodoroRestMin = prefs.getInt("pomodoro_rest_min", d.pomodoroRestMin),
            pomodoroCycles = prefs.getInt("pomodoro_cycles", d.pomodoroCycles),
            pomodoroFocusMode = prefs.getBoolean("pomodoro_focus_mode", d.pomodoroFocusMode),
            aiLanguage = prefs.getString("ai_lang", language.speechTag)?.takeIf { it in AppSettings.SPEECH_TAGS } ?: language.speechTag,
            speechProvider = SpeechProvider.entries.firstOrNull { it.name == prefs.getString("stt_provider", null) } ?: d.speechProvider,
            speechCustomUrl = prefs.getString("stt_custom_url", d.speechCustomUrl) ?: d.speechCustomUrl,
            speechCustomModel = prefs.getString("stt_custom_model_v1", null)?.takeIf { it.isNotBlank() } ?: d.speechCustomModel,
            uploadRecordings = prefs.getBoolean("rec_upload", d.uploadRecordings),
            transcriptionEngine = TranscriptionEngine.entries.firstOrNull { it.name == prefs.getString("tx_engine", null) } ?: d.transcriptionEngine,
            transcriptionModelId = prefs.getString("tx_model", d.transcriptionModelId) ?: d.transcriptionModelId,
            transcriptionCloud = SpeechProvider.entries.firstOrNull { it.name == prefs.getString("tx_cloud", null) } ?: d.transcriptionCloud,
            cloudForLongerThanMin = prefs.getInt("tx_cloud_after_min", d.cloudForLongerThanMin),
            transcriptionLanguage = prefs.getString("tx_lang", language.sttCode)?.takeIf { it in AppSettings.TRANSCRIPTION_CODES } ?: language.sttCode,
            autoTranscribe = prefs.getBoolean("tx_auto", d.autoTranscribe),
            commandMatcher = CommandMatcher.entries.firstOrNull { it.name == prefs.getString("cmd_matcher_v2", null) } ?: d.commandMatcher,
            disabledVoiceCommands = prefs.getStringSet("cmd_disabled", null).orEmpty()
                .mapNotNull { n -> com.openmemo.glasses.ai.VoiceCommand.entries.firstOrNull { it.name == n } }.toSet(),
            recorderChunkMinutes = prefs.getInt("rec_chunk_min", d.recorderChunkMinutes),
            recorderUseBluetoothMic = prefs.getBoolean("rec_bt_mic", d.recorderUseBluetoothMic),
            barApps = prefs.getString("tabs_v1", null)
                ?.let { BarLayout.fromSaved(it, dayOffered = prefs.getBoolean("tab_day_offered", false)) }
                ?: d.barApps,
            startTab = prefs.getString("start_tab_v1", null)
                ?.let { n -> if (n == BarLayout.SAVED_MORE) AppTab.MORE else AppTab.entries.firstOrNull { it.name == n } }
                ?: d.startTab,
            // The first three keys are the ones Alebuen's builds use, so a phone moving over keeps its choice.
            aiBrain = AiBrain.entries.firstOrNull { it.name == prefs.getString("ai_brain_v1", null) } ?: d.aiBrain,
            claudeModel = prefs.getString("ai_claude_model_v1", d.claudeModel) ?: d.claudeModel,
            geminiModel = prefs.getString("ai_gemini_model_v1", d.geminiModel) ?: d.geminiModel,
            openAiUrl = prefs.getString("ai_openai_url_v1", d.openAiUrl) ?: d.openAiUrl,
            openAiModel = prefs.getString("ai_openai_model_v1", d.openAiModel) ?: d.openAiModel,
            openAiReasoningEffort = prefs.getString("ai_openai_reasoning_v1", d.openAiReasoningEffort) ?: d.openAiReasoningEffort,
            answerVoice = AnswerVoice.entries.firstOrNull { it.name == prefs.getString("ai_voice_v1", null) } ?: d.answerVoice,
            voiceServerUrl = prefs.getString("ai_voice_url_v1", d.voiceServerUrl) ?: d.voiceServerUrl,
            voiceServerModel = prefs.getString("ai_voice_model_v1", null)?.takeIf { it.isNotBlank() } ?: d.voiceServerModel,
            voiceServerVoice = prefs.getString("ai_voice_voice_v1", null)?.takeIf { it.isNotBlank() } ?: d.voiceServerVoice,
            aiServiceUrl = prefs.getString("ai_service_url_v1", d.aiServiceUrl) ?: d.aiServiceUrl,
            aiPlayVoice = prefs.getBoolean("ai_play_voice_v1", d.aiPlayVoice),
            aiShowText = prefs.getBoolean("ai_show_text_v1", d.aiShowText),
            aiWorkingChime = prefs.getBoolean("ai_working_chime_v1", d.aiWorkingChime),
            aiAllowProactive = prefs.getBoolean("ai_allow_proactive_v1", d.aiAllowProactive),
            allDayEnabled = prefs.getBoolean("allday_enabled_v2", d.allDayEnabled),
            allDayUseGlassesMic = prefs.getBoolean("allday_glasses_builtin_v2", d.allDayUseGlassesMic),
            meetingUseGlassesMic = prefs.getBoolean("meeting_glasses_mic_v1", d.meetingUseGlassesMic),
            dailySummaryTime = prefs.getString("daily_summary_time_v1", d.dailySummaryTime) ?: d.dailySummaryTime,
            uploadWifiOnly = prefs.getBoolean("upload_wifi_only_v1", d.uploadWifiOnly),
            deviceBrightness = prefs.getInt("device_brightness_v1", d.deviceBrightness),
            autoBrightness = prefs.getBoolean("auto_brightness_v1", d.autoBrightness),
            screenHeight = prefs.getInt("screen_height_v1", d.screenHeight),
            screenDistance = prefs.getInt("screen_distance_v1", d.screenDistance),
            screenOnTimeSec = prefs.getInt("screen_on_time_v1", d.screenOnTimeSec),
            headSensitivity = prefs.getInt("head_sens_v1", d.headSensitivity),
            ecoMode = prefs.getBoolean("eco_mode_v1", d.ecoMode),
            monocular = prefs.getBoolean("monocular_v1", d.monocular),
            monocularEye = Eye.entries.firstOrNull { it.name == prefs.getString("monocular_eye_v1", null) } ?: d.monocularEye,
            soundQuiet = prefs.getBoolean("sound_quiet_v1", d.soundQuiet)
        )
    }

    private fun saveSettings(s: AppSettings) {
        prefs.edit().apply {
            putString("app_language_v1", s.appLanguage.name)
            putString("last_dev_addr", s.lastDeviceAddress)
            putString("last_dev_name", s.lastDeviceName)
            putBoolean("auto_reconnect", s.autoReconnect)
            putInt("brightness", s.brightness)
            putInt("vertical_pos", s.verticalPosition)
            putInt("focal_dist", s.focalDistance)
            putBoolean("head_up_wake", s.headUpWake)
            putBoolean("wear_detection", s.wearDetection)
            putBoolean("kws_wakeup", s.kwsWakeup)
            putBoolean("recording_led", s.recordingLed)
            putBoolean("audio_mute", s.audioMute)
            putBoolean("auto_volume", s.autoVolume)
            putInt("dash_time_style", s.dashboardTimeStyle)
            putBoolean("clock_24h_v1", s.clock24h)
            putBoolean("date_day_first_v1", s.dateDayFirst)
            putBoolean("media_dyn_dash", s.mediaDynamicDashboard)
            putBoolean("morning_memo", s.morningMemoEnabled)
            putString("dashboard_draft_v1", s.dashboardDraft.toJson())
            putString("long_press_action", s.longPressAction.name)
            putBoolean("cal_sync_enabled", s.calendarSyncEnabled)
            putInt("cal_lookahead_hrs_v2", s.calendarLookaheadHours)
            putString("todo_source_v1", s.todoSourceId)
            putString("todo_list_key_v1", s.todoListKey)
            putString("todo_list_name_v1", s.todoListName)
            putBoolean("todo_mark_done_v1", s.todoMarkDone)
            putString("weather_source", s.weatherSource)
            putString("weather_place_name", s.weatherPlaceName)
            putString("weather_place_lat", s.weatherPlaceLat.toString())
            putString("weather_place_lon", s.weatherPlaceLon.toString())
            putBoolean("weather_fahrenheit", s.weatherFahrenheit)
            putBoolean("auto_upload_hebrew", s.autoUploadLanguageGlyphs)
            putBoolean("visual_rtl_v2", s.visualRtlOrder)
            putInt("glyph_font_px_v2", s.glyphFontSizePx)
            putBoolean("notif_enabled", s.notificationsEnabled)
            putBoolean("notif_full_msg", s.readFullMessage)
            putBoolean("notif_paginate", s.autoPaginateLongMessages)
            putInt("notif_chars_page", s.notifCharsPerPage)
            putInt("notif_page_delay", s.notifPageDelaySec)
            putInt("notif_auto_clear_min", s.notifAutoClearMin)
            putBoolean("notif_icon_style", s.notifIconStyle)
            putBoolean("notif_quiet_phone_in_use", s.notifQuietWhilePhoneInUse)
            putBoolean("notif_temple_voice_reply", s.notifTempleVoiceReply)
            putBoolean("notif_use_allowlist", s.notifUseAllowlist)
            putStringSet("allowed_pkgs", s.allowedPackages.toSet())
            putStringSet("blocked_pkgs", s.blockedPackages.toSet())
            putString("quick_replies_v2", JSONArray(s.quickReplies).toString())
            putInt("tele_chars_line", s.teleCharsPerLine)
            putInt("tele_wpm", s.teleWpm)
            putBoolean("tele_vol_turn", s.teleVolumeKeyTurn)
            putInt("pomodoro_focus_min", s.pomodoroFocusMin)
            putInt("pomodoro_rest_min", s.pomodoroRestMin)
            putInt("pomodoro_cycles", s.pomodoroCycles)
            putBoolean("pomodoro_focus_mode", s.pomodoroFocusMode)
            putString("ai_lang", s.aiLanguage)
            putString("stt_provider", s.speechProvider.name)
            putString("stt_custom_url", s.speechCustomUrl)
            putString("stt_custom_model_v1", s.speechCustomModel)
            putString("cmd_matcher_v2", s.commandMatcher.name)
            putBoolean("rec_upload", s.uploadRecordings)
            putString("tx_engine", s.transcriptionEngine.name)
            putString("tx_model", s.transcriptionModelId)
            putString("tx_cloud", s.transcriptionCloud.name)
            putInt("tx_cloud_after_min", s.cloudForLongerThanMin)
            putString("tx_lang", s.transcriptionLanguage)
            putBoolean("tx_auto", s.autoTranscribe)
            putStringSet("cmd_disabled", s.disabledVoiceCommands.map { it.name }.toSet())
            putInt("rec_chunk_min", s.recorderChunkMinutes)
            putBoolean("rec_bt_mic", s.recorderUseBluetoothMic)
            putString("tabs_v1", BarLayout.toSaved(s.barApps))
            putBoolean("tab_day_offered", true)
            putString("start_tab_v1", if (s.startTab == AppTab.MORE) BarLayout.SAVED_MORE else s.startTab.name)
            putString("ai_brain_v1", s.aiBrain.name)
            putString("ai_claude_model_v1", s.claudeModel)
            putString("ai_gemini_model_v1", s.geminiModel)
            putString("ai_openai_url_v1", s.openAiUrl)
            putString("ai_openai_model_v1", s.openAiModel)
            putString("ai_openai_reasoning_v1", s.openAiReasoningEffort)
            putString("ai_voice_v1", s.answerVoice.name)
            putString("ai_voice_url_v1", s.voiceServerUrl)
            putString("ai_voice_model_v1", s.voiceServerModel)
            putString("ai_voice_voice_v1", s.voiceServerVoice)
            putString("ai_service_url_v1", s.aiServiceUrl)
            putBoolean("ai_play_voice_v1", s.aiPlayVoice)
            putBoolean("ai_show_text_v1", s.aiShowText)
            putBoolean("ai_working_chime_v1", s.aiWorkingChime)
            putBoolean("ai_allow_proactive_v1", s.aiAllowProactive)
            putBoolean("allday_enabled_v2", s.allDayEnabled)
            putBoolean("allday_glasses_builtin_v2", s.allDayUseGlassesMic)
            putBoolean("meeting_glasses_mic_v1", s.meetingUseGlassesMic)
            putString("daily_summary_time_v1", s.dailySummaryTime)
            putBoolean("upload_wifi_only_v1", s.uploadWifiOnly)
            putInt("device_brightness_v1", s.deviceBrightness)
            putBoolean("auto_brightness_v1", s.autoBrightness)
            putInt("screen_height_v1", s.screenHeight)
            putInt("screen_distance_v1", s.screenDistance)
            putInt("screen_on_time_v1", s.screenOnTimeSec)
            putInt("head_sens_v1", s.headSensitivity)
            putBoolean("eco_mode_v1", s.ecoMode)
            putBoolean("monocular_v1", s.monocular)
            putString("monocular_eye_v1", s.monocularEye.name)
            putBoolean("sound_quiet_v1", s.soundQuiet)
            apply()
        }
    }

    private fun loadScripts(language: AppLanguage): List<TeleprompterScript> {
        val raw = prefs.getString("tele_scripts_json", null)
        if (raw != null) {
            runCatching {
                val arr = JSONArray(raw)
                return List(arr.length()) { i ->
                    val o = arr.getJSONObject(i)
                    TeleprompterScript(o.getString("id"), o.getString("title"), o.getString("content"))
                }
            }
        }
        return listOf(demoTeleprompterScript(language))
    }
}
