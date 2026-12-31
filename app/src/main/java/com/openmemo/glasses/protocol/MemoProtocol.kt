package com.openmemo.glasses.protocol

import org.json.JSONArray
import org.json.JSONObject

/**
 * Complete MemoMind One protocol command builders mapped directly from the official MemoMind app.
 * Every serviceId / commandId / TLV type matches the glasses firmware wire spec.
 */
object MemoProtocol {

    // Service IDs
    const val SVC_STORAGE = 0x0E // stored recordings and calls (docs/OFFLINE_AND_CALLS.md)
    const val SVC_SYSTEM = 0x01
    const val SVC_DASHBOARD = 0x02
    const val SVC_TRANSLATE = 0x03
    const val SVC_TELEPROMPTER = 0x04
    const val SVC_NOTIFICATION = 0x05
    const val SVC_NAVIGATION = 0x06
    const val SVC_HEAD_ANGLE = 0x0A
    const val SVC_VOICE_AI = 0x0C
    const val SVC_ADVISER = 0x0D
    const val SVC_CALL_RECORD = 0x0E
    const val SVC_TERMINAL = 0x11
    const val SVC_RECORD_CH = 0x12

    // --- System / Device (SVC_SYSTEM = 0x01) ---

    /** Main-channel probe sent immediately on SPP connect (0x01 / 0x01). */
    fun mainChannelProbe() = DataPackage(SVC_SYSTEM, 0x01, emptyList())

    /** Device info (model and firmware). Device status is a separate STRING-wrapped JSON reply. */
    fun queryDeviceInfo() = DataPackage(SVC_SYSTEM, 0x02, emptyList())
    fun queryDeviceStatus() = DataPackage(SVC_SYSTEM, 0x06, emptyList())

    /**
     * Sets the glasses' clock (0x01 / 0x03), with how they show it. As the official app sends it on connect and
     * when a format changes (**HCI capture** on 1.0.4.127): the local wall-clock time as Unix seconds, 1 for a
     * 24-hour clock, 1 for day-first dates, then three fields it always sends the same, copied as they are.
     */
    fun syncTime(nowMs: Long, zone: java.util.TimeZone, clock24h: Boolean, dateDayFirst: Boolean) = DataPackage(
        SVC_SYSTEM, 0x03, listOf(
            TlvField.timestamp((nowMs + zone.getOffset(nowMs)) / 1000),
            TlvField.int8(if (clock24h) 1 else 0),
            TlvField.int8(if (dateDayFirst) 1 else 0),
            TlvField.int8(1),
            TlvField.int16(240),
            TlvField.string(OFFICIAL_APP_VERSION)
        )
    )

    /** The client the official app names in its time sync; the meaning to the firmware is unknown, so it's kept. */
    private const val OFFICIAL_APP_VERSION = "android-V1.3.87"

    /** Keepalive heartbeat (0x01 / 0x7B). */
    fun heartbeat() = DataPackage(SVC_SYSTEM, 0x7B, emptyList())

    // --- Long recording ("Memo Memory"), docs/LONG_RECORDING.md; audio streams on bluetooth/RecordChannel ---

    /** Long recording on/off (0x01 / 0x32, Int8). **verified**: ACK, then the 0x01/0x3C status event. */
    fun setLongRecording(on: Boolean) = DataPackage(SVC_SYSTEM, 0x32, listOf(TlvField.int8(if (on) 1 else 0)))

    /** Enables the long-recording heartbeat notification (0x01 / 0x7B, Int8 1), sent before recording. **ACK verified** */
    fun longRecordingHeartbeat() = DataPackage(SVC_SYSTEM, 0x7B, listOf(TlvField.int8(1)))

    /**
     * Start downloading the stored recording the glasses announced with 0x0E/0x30 (0x0E/0x31 [Int8 1, Int8 1]).
     * The audio arrives on RecordChannel.STORED_RECORDINGS; 0x0E/0x32 [0] ends it and frees the glasses' space.
     * **verified** (docs/OFFLINE_AND_CALLS.md).
     */
    fun startStoredRecordingDownload() = DataPackage(SVC_STORAGE, 0x31, listOf(TlvField.int8(1), TlvField.int8(1)))

    /** The official app sends this when a call starts, before it records the call audio (0x0E/0x13, no fields). */
    fun startCallAudio() = DataPackage(SVC_STORAGE, 0x13, emptyList())

    /** Stops call audio (0x0E/0x0D [Int8 0]), as the official app does when the call ends. */
    fun stopCallAudio() = DataPackage(SVC_STORAGE, 0x0D, listOf(TlvField.int8(0)))

    /** Reply to the glasses' Memo Memory switch request (0x01/0x44): 0x01 / 0x45 Int8, 0 = done, 1 = failed. */
    fun memoMemoryResult(ok: Boolean) = DataPackage(SVC_SYSTEM, 0x45, listOf(TlvField.int8(if (ok) 0 else 1)))

    /** Restart glasses (0x01 / 0x04). */
    fun restartDevice() = DataPackage(SVC_SYSTEM, 0x04, emptyList())

    /** Head-up wake: screen turns on when you raise your head (0x01 / 0x33, docs/GLASSES_COMMANDS.md). */
    fun setHeadUpWake(enabled: Boolean) = DataPackage(
        SVC_SYSTEM, 0x33, listOf(TlvField.int8(if (enabled) 1 else 0))
    )

    // Device-level display settings (docs/GLASSES_COMMANDS.md "Device display settings"). The glasses apply each
    // value immediately (that is the live preview) and echo it back in their status JSON.

    /** Screen brightness 1..10 (0x01 / 0x0E). */
    fun setDeviceBrightness(level: Int) = DataPackage(SVC_SYSTEM, 0x0E, listOf(TlvField.int8(level.coerceIn(1, 10))))

    /** Auto brightness on/off (0x01 / 0x0F). */
    fun setAutoBrightness(enabled: Boolean) = DataPackage(SVC_SYSTEM, 0x0F, listOf(TlvField.int8(if (enabled) 1 else 0)))

    /** Image height 0..8 (0x01 / 0x0A). */
    fun setScreenHeight(level: Int) = DataPackage(SVC_SYSTEM, 0x0A, listOf(TlvField.int8(level.coerceIn(0, 8))))

    /** Virtual image distance 0..8 = 1.0 m .. 5.0 m in 0.5 m steps (0x01 / 0x0B). */
    fun setScreenDistance(level: Int) = DataPackage(SVC_SYSTEM, 0x0B, listOf(TlvField.int8(level.coerceIn(0, 8))))

    /**
     * The glasses' own menu language (0x01 / 0x08, Int8): an index into [FirmwareLanguages.LIST], which is
     * MemoMind's menu order counted from 0. **verified** from an HCI capture of the official app on firmware
     * 1.0.4.127: Español sent 7, English 2, Deutsch 5, each ACKed with status 0. The 0x01/0x06 reply reports
     * the same index as `lang`.
     */
    fun setMenuLanguage(index: Int) =
        DataPackage(SVC_SYSTEM, 0x08, listOf(TlvField.int8(index.coerceIn(0, FirmwareLanguages.LIST.lastIndex))))

    /**
     * Head movement sensitivity for Quick Launch, [level] 1 (low) to 5 (high) as the official app shows it; the
     * glasses take 0..4 (0x01 / 0x6B) and report it back as `head_sens`. **HCI capture** of the official app.
     */
    fun setHeadSensitivity(level: Int) = DataPackage(SVC_SYSTEM, 0x6B, listOf(TlvField.int8(level.coerceIn(1, 5) - 1)))

    /**
     * Eco mode (0x01 / 0x2A), read back as `psm`. The official app follows it with the wake word: off when eco
     * turns on, back on when it turns off, then monocular display off. **HCI capture** on 1.0.4.127.
     */
    fun setEcoMode(on: Boolean) = DataPackage(SVC_SYSTEM, 0x2A, listOf(TlvField.int8(if (on) 1 else 0)))

    /** Monocular display (0x01 / 0x2B): null = both sides, else the side left on. Read back as `sdm`. **HCI capture** */
    fun setMonocular(eye: com.openmemo.glasses.data.Eye?) = DataPackage(SVC_SYSTEM, 0x2B, listOf(TlvField.int8(eye?.id ?: 0)))

    /** Seconds the screen stays on, 5..20 (0x01 / 0x16). */
    fun setScreenOnTime(seconds: Int) = DataPackage(SVC_SYSTEM, 0x16, listOf(TlvField.int8(seconds.coerceIn(5, 20))))

    /** Wear detection enable/disable (0x01 / 0x10, docs/GLASSES_COMMANDS.md). */
    fun setWearDetection(enabled: Boolean) = DataPackage(
        SVC_SYSTEM, 0x10, listOf(TlvField.int8(if (enabled) 1 else 0))
    )

    /** On-glasses hotword / KWS wake-up enable/disable (0x01 / 0x38). */
    fun setKwsWakeupEnabled(enabled: Boolean) = DataPackage(
        SVC_SYSTEM, 0x38, listOf(TlvField.int8(if (enabled) 1 else 0))
    )

    /** Recording indicator LED (0x01 / 0x1B). */
    fun setRecordingIndicatorLight(enabled: Boolean) = DataPackage(
        SVC_SYSTEM, 0x1B, listOf(TlvField.int8(if (enabled) 1 else 0))
    )

    /** Audio mute toggle (0x01 / 0x76). */
    fun setAudioMute(muted: Boolean) = DataPackage(
        SVC_SYSTEM, 0x76, listOf(TlvField.int8(if (muted) 1 else 0))
    )

    /** Auto volume toggle (0x01 / 0x25). */
    fun setAutoVolume(enabled: Boolean) = DataPackage(
        SVC_SYSTEM, 0x25, listOf(TlvField.int8(if (enabled) 1 else 0))
    )

    /**
     * The glasses' sound (0x01 / 0x23, Int8): 0 Harman, 1 Quiet mode ("private sound effects"). The official app
     * sends it when Sound toggle is picked on the glasses; they report it as `eq_mode` in 0x01/0x06 (**HCI capture**
     * on 1.0.4.127).
     */
    fun setSoundQuiet(quiet: Boolean) = DataPackage(
        SVC_SYSTEM, 0x23, listOf(TlvField.int8(if (quiet) 1 else 0))
    )

    /**
     * Glasses shortcuts panel: the 3 slot shortcut ids [left, middle, right] (0x01 / 0x37, JSON array).
     * Picking a slot on the glasses sends `0x01 / 0x34` with that id back to the phone.
     */
    fun setShortcutsPanel(left: Int, middle: Int, right: Int) = DataPackage(
        SVC_SYSTEM, 0x37, listOf(TlvField.json("[$left,$middle,$right]"))
    )

    /** Request a live glasses lens framebuffer screenshot (`0x01 / 0x65`, chunks return on `0x01 / 0x66`). */
    fun requestGlassesScreenshot() = DataPackage(SVC_SYSTEM, 0x65, emptyList())

    /** Morning memo master switch (0x01 / 0x69). */
    fun setMorningMemoEnabled(enabled: Boolean) = DataPackage(
        SVC_SYSTEM, 0x69, listOf(TlvField.int8(if (enabled) 1 else 0))
    )

    /**
     * The Lyrics card's Dynamic Dashboard (0x01 / 0x84, Int8 1 or 0). The official app sends it only when its
     * switch changes, not on connect; its Auto Fullscreen sends nothing (**HCI capture** on 1.0.4.127).
     */
    fun setMediaDynamicDashboard(enabled: Boolean) = DataPackage(
        SVC_SYSTEM, 0x84, listOf(TlvField.int8(if (enabled) 1 else 0))
    )

    /** Long recording preset duration in minutes (0x01 / 0x3B) & toggle (0x01 / 0x88). */
    fun setLongRecordingPreset(minutes: Int) = DataPackage(
        SVC_SYSTEM, 0x3B, listOf(TlvField.int8(minutes))
    )

    fun toggleHardwareLongRecording() = DataPackage(SVC_SYSTEM, 0x88, emptyList())

    /**
     * Pomodoro (HCI capture of the official app on 1.0.4.127): `0x01 / 0x48` with no fields reads the timer's status
     * (JSON as in [PomodoroStatus]); `0x01 / 0x46` starts it; the glasses then run it themselves and report each
     * change as `0x01 / 0x49`. The official app sends both when Pomodoro is picked on the glasses, and reads the status
     * on every connect.
     */
    fun pomodoroStatusQuery() = DataPackage(SVC_SYSTEM, 0x48, emptyList())

    /**
     * Starts the glasses' Pomodoro: [cycles] of [workSeconds] focus and [restSeconds] rest, as session [sessionId].
     * [focusMode] goes as `focus`: the official app's Focus mode switch sends nothing itself, and it sent 1 with the
     * switch on; that 0 is its off is OpenMemo's reading, not captured.
     */
    fun pomodoroStart(sessionId: Int, workSeconds: Int, restSeconds: Int, cycles: Int, focusMode: Boolean = true): DataPackage {
        val json = JSONObject().apply {
            put("sid", sessionId)
            put("work_s", workSeconds)
            put("rest_s", restSeconds)
            put("cycles", cycles)
            put("focus", if (focusMode) 1 else 0)
        }
        return DataPackage(SVC_SYSTEM, 0x46, listOf(TlvField.json(json.toString() + "\u0000")))
    }

    /**
     * Ends the running Pomodoro [session] (0x01 / 0x47): `{"sid","op":0,"work_s","rest_s","cycles","focus"}` with the
     * session's own values, plus a NUL. The official app reads the status first and sends it from its Stop button;
     * the glasses answer `0x49` with `state` 0, `reason` 2 (**HCI capture** on 1.0.4.127).
     */
    fun pomodoroStop(session: PomodoroStatus): DataPackage {
        val json = JSONObject().apply {
            put("sid", session.sessionId)
            put("op", 0)
            put("work_s", session.workSeconds)
            put("rest_s", session.restSeconds)
            put("cycles", session.cycles)
            put("focus", if (session.focus) 1 else 0)
        }
        return DataPackage(SVC_SYSTEM, 0x47, listOf(TlvField.json(json.toString() + "\u0000")))
    }

    /**
     * Dynamic LVGL 1bpp glyph bitmap upload (0x01 / 0x11).
     * Allows native Hebrew (and any Unicode script!) rendering directly in glasses firmware.
     */
    fun uploadGlyphBitmaps(glyphs: List<GlyphUploadEntry>): DataPackage {
        val metaJson = glyphs.joinToString(prefix = "[", postfix = "]", separator = ",") { g ->
            "{\"unicode\":${g.unicode}, \"w\":${g.width}, \"h\":${g.height}, \"adv_w\":${g.advanceWidth}, \"ofs_x\":${g.offsetX}, \"ofs_y\":${g.offsetY}}"
        }
        val tlvs = mutableListOf<TlvField>()
        tlvs.add(TlvField.json(metaJson))
        for (g in glyphs) {
            tlvs.add(TlvField.bytes(g.bitmap1bpp))
        }
        return DataPackage(SVC_SYSTEM, 0x11, tlvs)
    }

    // --- Dashboard / Wake Screen (SVC_DASHBOARD = 0x02) ---

    /**
     * The clock style on the glasses' Home screen ([ClockStyle] id). The official app sends 0x02/0x01, then
     * 0x02/0x02, with the same id (**HCI capture** on 1.0.4.127); the glasses don't report it back.
     */
    fun setDashboardTimeStyle(style: Int): List<DataPackage> {
        val id = TlvField.int8(style.coerceIn(1, 4))
        return listOf(DataPackage(SVC_DASHBOARD, 0x01, listOf(id)), DataPackage(SVC_DASHBOARD, 0x02, listOf(id)))
    }

    /** Select a built-in Home card independently of its place in the visible order (stock 1.0.4.83). */
    fun setDashboardCards(layout: DashboardLayout) = DataPackage(
        SVC_DASHBOARD, 0x07, listOf(
            TlvField.int8(layout.wireId(layout.selected)), TlvField.json("[]"), TlvField.json(JSONArray(layout.wireOrder()).toString())
        )
    )

    /**
     * Push Android Calendar events to glasses Dashboard C-area (`0x02 / 0x08`):
     *   TLV[0]: INT8 card id: the Calendar card as the dashboard lists it, 11 Detailed or 10 Compact
     *           ([DashboardLayout.wireId]); an empty list shows "No schedule for the coming week".
     *   TLV[1]: JSON array of {"id": Int, "ti": title, "ts": the time as shown, e.g. "13:51 – 14:51", "c": location}.
     *   As the official app sends it (HCI capture, 1.0.4.127); the glasses print `ts` under the title as it is.
     */
    fun pushCalendarEvents(
        events: List<CalendarEventPayload>, reply: Boolean = false, card: Int = DashboardCard.CALENDAR.id
    ): DataPackage {
        val arr = JSONArray()
        for (ev in events.take(15)) {
            arr.put(JSONObject().apply {
                put("id", ev.id)
                put("ti", ev.title)
                put("ts", ev.time)
                put("c", ev.location)
            })
        }
        // Opening the card on the glasses asks for its events (0x02/0x10 [11, 15]); the answer is the same list
        // as 0x02/0x11 (HCI capture of the official app). Without it the glasses say "Loading timed out".
        return DataPackage(
            SVC_DASHBOARD,
            if (reply) 0x11 else 0x08,
            listOf(TlvField.int8(card), TlvField.json(arr.toString()))
        )
    }

    /**
     * The weather beside the clock on the glasses' Home screen (`0x02 / 0x03`): JSON {"c": place, "w": conditions,
     * "t": temperature, "i": QWeather icon code, "l": low, "h": high}, whole degrees. The official app sends it this
     * way when the weather or the unit changes, and on connect inside `0x02 / 0x02` after the clock style id; it
     * converts °F itself, as the glasses take no unit (**HCI capture** on 1.0.4.127).
     */
    fun pushWeather(w: WeatherPayload): DataPackage {
        val json = JSONObject().apply {
            put("c", w.place)
            put("w", w.text)
            put("t", w.temperature)
            put("i", w.icon)
            put("l", w.low)
            put("h", w.high)
        }
        return DataPackage(SVC_DASHBOARD, 0x03, listOf(TlvField.json(json.toString())))
    }

    /**
     * Fill the To-Do card (`0x02 / 0x08`, card 9) with open to-dos, as the official app does (HCI capture, 1.0.4.127):
     * a JSON array of {"id": Int, "ti": text, "ts": the due date as shown, e.g. "Dec 8 All Day" or "", "c": "",
     * "do": 0}. [reply] answers the glasses opening the card (`0x02/0x10` [9, 15]) with the same list as `0x11`.
     * A to-do ticked off on the glasses comes back as `0x02/0x12` with its id ([todoDoneAck]).
     */
    fun pushTodos(todos: List<TodoPayload>, reply: Boolean = false): DataPackage {
        val arr = JSONArray()
        for (t in todos.take(15)) {
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("ti", t.title)
                put("ts", t.due)
                put("c", "")
                put("do", 0)
            })
        }
        return DataPackage(
            SVC_DASHBOARD,
            if (reply) 0x11 else 0x08,
            listOf(TlvField.int8(DashboardCard.TODO.id), TlvField.json(arr.toString()))
        )
    }

    /**
     * Confirms a to-do ticked off on the glasses (`0x02/0x12` [9, 2, {"id","status":1}]) by echoing it as `0x02/0x13`,
     * as the official app does before it sends the card's list again without that to-do (HCI capture).
     */
    fun todoDoneAck(card: Int, kind: Int, json: String): DataPackage =
        DataPackage(SVC_DASHBOARD, 0x13, listOf(TlvField.int8(card), TlvField.int8(kind), TlvField.json(json)))

    // --- Live Display / Translate Text Stream (SVC_TRANSLATE = 0x03) ---

    /** Open live text/caption display mode on glasses (0x03 / 0x01). */
    fun openLiveTextDisplay(headerLabel: String = "OpenMemo") = DataPackage(
        SVC_TRANSLATE, 0x01, listOf(TlvField.string(headerLabel))
    )

    /** Close live text/caption display mode (0x03 / 0x02). */
    fun closeLiveTextDisplay() = DataPackage(SVC_TRANSLATE, 0x02, emptyList())

    /**
     * Push 2-line live text to glasses Simultaneous Translation mode (`0x03 / 0x01` open -> `0x03 / 0x04` text -> `0x03 / 0x02` close).
     * Verified live against MemoMind One firmware: 0x03/0x01 opens sim-tran (STATUS=0); 0x03/0x04 sends 2-element JSON array [topLine, bottomLine].
     */
    fun sendLiveTextLines(lines: List<String>): DataPackage {
        val top = lines.getOrElse(0) { "" }
        val bottom = lines.drop(1).joinToString(" ")
        val arr = JSONArray().apply {
            put(top)
            put(bottom)
        }
        return DataPackage(SVC_TRANSLATE, 0x04, listOf(TlvField.json(arr.toString())))
    }

    /** Voice-translate text commands (for `0x03 / 0x05` sessions): 0x07 interim / 0x08 final. */
    fun sendLiveTextInterim(topLine: String, bottomLine: String): DataPackage {
        val arr = JSONArray().apply {
            put(topLine)
            put(bottomLine)
        }
        return DataPackage(SVC_TRANSLATE, 0x04, listOf(TlvField.json(arr.toString())))
    }

    fun sendLiveSubLines(lines: List<String>): DataPackage = sendLiveTextLines(lines)

    /** Set display brightness (0..100), vertical pos (0..100), focal distance (0..100) (0x03 / 0x13). */
    fun setDisplaySettings(brightness: Int, position: Int, distance: Int): DataPackage {
        val json = JSONObject().apply {
            put("brt", brightness.coerceIn(0, 100))
            put("pos", position.coerceIn(0, 100))
            put("dist", distance.coerceIn(0, 100))
        }
        return DataPackage(SVC_TRANSLATE, 0x13, listOf(TlvField.json(json.toString())))
    }

    // --- Teleprompter (SVC_TELEPROMPTER = 0x04) ---

    /**
     * Start teleprompter session (0x04 / 0x01):
     *   zTa mode wire values (`pp.txt`): 1 = manual, 2 = auto, 3 = ai (NOT 0!)
     *   v2 payload (8 elements): [fontOpt(1..2), spaceOpt(1..3), mode(1..3), speedOpt(1..5), brightness, position, 1, 2]
     */
    fun teleprompterStart(
        fontSize: Int = 28,
        lineSpace: Int = 8,
        mode: Int = 1, // 1=manual, 2=auto-scroll, 3=ai/voice-follow
        scrollSpeed: Int = 50,
        brightness: Int = 80,
        position: Int = 50,
        distance: Int = 50,
        showTimer: Boolean = true
    ): DataPackage {
        val fontOpt = if (fontSize <= 2) fontSize.coerceIn(1, 2) else if (fontSize >= 26) 2 else 1
        val spaceOpt = if (lineSpace <= 3) lineSpace.coerceIn(1, 3) else if (lineSpace >= 10) 3 else 2
        val wireMode = if (mode <= 0) 1 else mode.coerceIn(1, 3)
        val speedOpt = ((scrollSpeed / 20) + 1).coerceIn(1, 5)
        val timerFlag = if (showTimer) 1 else 0
        val payload = "[$fontOpt, $spaceOpt, $wireMode, $speedOpt, ${brightness.coerceIn(0, 100)}, ${position.coerceIn(0, 100)}, $timerFlag, 2]"
        return DataPackage(SVC_TELEPROMPTER, 0x01, listOf(TlvField.json(payload)))
    }

    /** Send teleprompter script metadata + content lines (0x04 / 0x0C). */
    fun teleprompterLoadScript(title: String, lines: List<String>, startPage: Int = 0): DataPackage {
        val arr = JSONArray()
        lines.forEach { arr.put(it) }
        return DataPackage(
            SVC_TELEPROMPTER,
            0x0C,
            listOf(
                TlvField.string(title),
                TlvField.json(arr.toString()),
                TlvField.int8(startPage)
            )
        )
    }

    /**
     * Send current page text to teleprompter (0x04 / 0x05):
     *   TLV[0]: INT8 (1-indexed page number, e.g. 1)
     *   TLV[1]: JSON 1-element array `["line1\nline2\nline3\nline4"]`
     * Must be followed immediately by `teleprompterSyncProgress` (0x04 / 0x04) so the glasses render the page!
     */
    fun teleprompterSendPage(pageIndex: Int, lines: List<String>): DataPackage {
        val pageText = lines.joinToString("\n")
        val arrJson = JSONArray().put(pageText).toString().replace("\\/", "/")
        return DataPackage(
            SVC_TELEPROMPTER,
            0x05,
            listOf(TlvField.int8(pageIndex.coerceAtLeast(1)), TlvField.json(arrJson))
        )
    }

    /** Sync teleprompter scroll progress & active line (0x04 / 0x04). */
    fun teleprompterSyncProgress(pageIndex: Int, progressPercent: Int, lineStart: Int, lineEnd: Int): DataPackage {
        return DataPackage(
            SVC_TELEPROMPTER,
            0x04,
            listOf(
                TlvField.int8(pageIndex),
                TlvField.int8(progressPercent.coerceIn(0, 100)),
                TlvField.json("[$lineStart,$lineEnd]")
            )
        )
    }

    /** Teleprompter pause / resume (0x04 / 0x0A = pause, 0x04 / 0x0B = resume/play — verified on the glasses). */
    fun teleprompterPause() = DataPackage(SVC_TELEPROMPTER, 0x0A, emptyList())
    fun teleprompterResume() = DataPackage(SVC_TELEPROMPTER, 0x0B, emptyList())

    /** Teleprompter control commands: 0x07=font/speed setter, 0x08=pageTurn. */
    fun teleprompterSetPaused(paused: Boolean) = if (paused) teleprompterPause() else teleprompterResume()

    fun teleprompterPageTurn(delta: Int) = DataPackage(
        SVC_TELEPROMPTER, 0x08, listOf(TlvField.int8(if (delta >= 0) 1 else 0))
    )

    /** Close teleprompter session (0x04 / 0x02). */
    fun teleprompterStop() = DataPackage(SVC_TELEPROMPTER, 0x02, emptyList())

    fun teleprompterDisplaySettings(brightness: Int, position: Int, distance: Int): DataPackage {
        val json = JSONObject().apply {
            put("brt", brightness.coerceIn(0, 100))
            put("pos", position.coerceIn(0, 100))
            put("dist", distance.coerceIn(0, 100))
        }
        return DataPackage(SVC_TELEPROMPTER, 0x13, listOf(TlvField.json(json.toString())))
    }

    // --- Navigation (service 0x06, docs/GLASSES_COMMANDS.md "Navigation") ---


    /** Opens the glasses navigation screen. The layout constant is sent byte-for-byte like the official app. */
    fun naviStart() = DataPackage(SVC_NAVIGATION, 0x01, listOf(TlvField.json("[0,1,216,0,168,102,0,176,600,160,1]")))

    fun naviStop() = DataPackage(SVC_NAVIGATION, 0x02, emptyList())

    /** Navigation images (NaviBitmapEncoder format): overview 600x160 = cmd 3, small 168x102 = cmd 4. */
    fun naviOverviewImage(encoded: ByteArray) = DataPackage(SVC_NAVIGATION, 0x03, listOf(TlvField.bytes(encoded)))
    fun naviSmallImage(encoded: ByteArray) = DataPackage(SVC_NAVIGATION, 0x04, listOf(TlvField.bytes(encoded)))

    /**
     * Turn-by-turn update. [picId] = maneuver icon, distances like "350m"/"1.2km", [remainingTime] like "9min",
     * [road] = road name (the glasses print "Enter <road>"), [iconChanged] = maneuver differs from the last update.
     */
    fun naviState(
        picId: Int, distanceToNext: String, remainingPercent: Int, remainingDistance: String,
        remainingTime: String, road: String, iconChanged: Boolean, travelMode: Int = 3
    ): DataPackage {
        val json = JSONObject()
            .put("id", picId)
            .put("dtn", distanceToNext)
            .put("sch", remainingPercent)
            .put("rd", remainingDistance)
            .put("et", remainingTime)
            .put("rc", road)
            .put("ik", if (iconChanged) 1 else 0)
            .put("type", travelMode)
        return DataPackage(SVC_NAVIGATION, 0x06, listOf(TlvField.json(json.toString())))
    }

    // --- Notifications (SVC_NOTIFICATION = 0x05) ---

    /**
     * Exact MemoMind notification packet (0x05 / 0x01):
     *   TLV[0]: INT8 how to show it: 1 the full text, 3 only the app's icon while the glasses' screen is off
     *           (the official app's Full Text and Icon styles, **HCI capture** on 1.0.4.127)
     *   TLV[1]: JSON {"id", "a": appName, "type", "ts": unixSec, "c": content, "ti": title, "pkg_name": pkg, "nd"}
     * The official app sends app notifications as type 0 and sets "nd" to 1 while the phone is unlocked with its
     * screen on, which the glasses save to their list without popping up (**HCI capture**).
     */
    fun sendNotification(
        id: Int,
        appName: String,
        title: String,
        content: String,
        packageName: String,
        type: Int = 0,
        timestampSeconds: Long = System.currentTimeMillis() / 1000L,
        action: Int = NOTIFY_FULL_TEXT,
        silent: Boolean = false
    ): DataPackage {
        val json = JSONObject().apply {
            put("id", id)
            put("a", appName)
            put("type", type)
            put("ts", timestampSeconds)
            put("c", content)
            put("ti", title)
            put("pkg_name", packageName)
            put("nd", if (silent) 1 else 0)
        }
        return DataPackage(
            SVC_NOTIFICATION,
            0x01,
            listOf(TlvField.int8(action), TlvField.json(json.toString()))
        )
    }

    /**
     * A sample notification in [action]'s style, as the official app sends when its style changes: `type` 1, id 0,
     * "Preview Title" / "Preview Content", no title or package (**HCI capture** on 1.0.4.127).
     */
    fun previewNotification(action: Int, timestampSeconds: Long = System.currentTimeMillis() / 1000L): DataPackage {
        val json = JSONObject().put("id", 0).put("type", 1).put("a", "Preview Title").put("ts", timestampSeconds)
            .put("c", "Preview Content")
        return DataPackage(SVC_NOTIFICATION, 0x01, listOf(TlvField.int8(action), TlvField.json(json.toString())))
    }

    /** Clear all floating/dashboard notifications on glasses (0x02 / 0x08: INT8(2) + JSON "[]"). */
    fun clearAllNotifications() = DataPackage(
        SVC_DASHBOARD,
        0x08,
        listOf(TlvField.int8(2), TlvField.json("[]"))
    )

    /** [sendNotification] styles: the full text, or only the app's icon while the glasses' screen is off. */
    const val NOTIFY_FULL_TEXT = 1
    const val NOTIFY_ICON = 3

    /**
     * Whether the phone forwards notifications (0x05 / 0x03, Int8 1 or 0). The official app sends it on connect and
     * when its Notifications switch changes (**HCI capture** on 1.0.4.127); without 1 the glasses' Notifications
     * menu doesn't keep what arrives.
     */
    fun setNotificationsEnabled(on: Boolean) = DataPackage(SVC_NOTIFICATION, 0x03, listOf(TlvField.int8(if (on) 1 else 0)))

    /**
     * Minutes after the Notifications menu is opened before the glasses clear what it showed (0x01 / 0x93, Int8;
     * 0 never). The official app's Auto Clear offers 5, 10, 15 and None (**HCI capture** on 1.0.4.127).
     */
    fun setNotificationAutoClear(minutes: Int) = DataPackage(SVC_SYSTEM, 0x93, listOf(TlvField.int8(minutes.coerceIn(0, 120))))

    /**
     * Empties the glasses' Notifications menu (0x01 / 0x92, no fields). The official app sends it after turning
     * notifications off (`0x05 / 0x03` 0) (**HCI capture** on 1.0.4.127).
     */
    fun clearNotificationsMenu() = DataPackage(SVC_SYSTEM, 0x92, emptyList())

    /** Notification scroll speed (0x05 / 0x04). */
    fun setNotificationSpeed(speed: Int) = DataPackage(SVC_NOTIFICATION, 0x04, listOf(TlvField.int8(speed)))

    // --- Voice AI / KWS (SVC_VOICE_AI = 0x0C) ---

    /** Open Voice AI overlay on glasses (0x0C / 0x21). */
    fun voiceAiOpen() = DataPackage(SVC_VOICE_AI, 0x21, emptyList())

    /** Close / dismiss glasses native Voice AI assistant UI cleanly (0x0C / 0x28). */
    fun voiceAiClose() = DataPackage(SVC_VOICE_AI, 0x28, emptyList())

    /**
     * Show user prompt inside native Voice AI UI (0x0C / 0x26):
     *   TLV[0]: INT32 (messageId), TLV[1]: STRING (userText)
     */
    fun voiceAiShowPrompt(userText: String, messageId: Int = 1) = DataPackage(
        SVC_VOICE_AI,
        0x26,
        listOf(TlvField.int32(messageId), TlvField.string(userText))
    )

    /**
     * Show AI answer inside native Voice AI UI (0x0C / 0x27):
     *   TLV[0]: INT32 (messageId), TLV[1]: INT8 (isFinal), TLV[2]: STRING (answerText)
     */
    fun voiceAiShowAnswer(answerText: String, isFinal: Boolean = true, messageId: Int = 1) = DataPackage(
        SVC_VOICE_AI,
        0x27,
        listOf(TlvField.int32(messageId), TlvField.int8(if (isFinal) 1 else 0), TlvField.string(answerText))
    )

    /** Update Voice AI state / dismiss error code (0x0C / 0x29 & 0x0C / 0x2B). */
    fun voiceAiState(state: Int, messageId: Int = 1) = DataPackage(
        SVC_VOICE_AI,
        0x29,
        listOf(TlvField.int32(messageId), TlvField.int8(state))
    )

    /** Show structured card/menu via Terminal Mode JSON (0x11 / 0x11, max 8192B). */
    fun showTerminalCard(
        id: String,
        header: String,
        question: String,
        options: List<Pair<String, String>> = emptyList()
    ): DataPackage {
        val opts = JSONArray()
        for ((label, desc) in options) {
            opts.put(JSONObject().apply {
                put("label", label)
                put("description", desc)
            })
        }
        val json = JSONObject().apply {
            put("id", id)
            put("header", header)
            put("question", question)
            put("options", opts)
        }
        return DataPackage(SVC_TERMINAL, 0x11, listOf(TlvField.json(json.toString())))
    }

    // --- Second device (service 0x09): the glasses can be connected to two hosts, e.g. a phone and a laptop for audio ---

    private const val SVC_MULTI_DEVICE = 0x09

    /** Allow a second device (audio) at the same time: 0x09/0x01 INT8 1/0. **verified (ACK)** */
    fun setSecondDeviceAllowed(allowed: Boolean) = DataPackage(SVC_MULTI_DEVICE, 0x01, listOf(TlvField.int8(if (allowed) 1 else 0)))

    /** Query: reply is INT8 1/0 (second device allowed). **verified** */
    fun querySecondDeviceAllowed() = DataPackage(SVC_MULTI_DEVICE, 0x02, emptyList())

    /** Query: reply is JSON [{"mac","n" (name),"sta" (1 = connected),"cod"}] of the devices the glasses know. **verified** */
    fun queryPairedDevices() = DataPackage(SVC_MULTI_DEVICE, 0x03, emptyList())

    /** Makes the glasses forget one device: 0x09/0x06 STRING mac. */
    fun forgetPairedDevice(mac: String) = DataPackage(SVC_MULTI_DEVICE, 0x06, listOf(TlvField.string(mac)))
}

data class GlyphUploadEntry(
    val unicode: Int,
    val width: Int,
    val height: Int,
    val advanceWidth: Int,
    val offsetX: Int,
    val offsetY: Int,
    val bitmap1bpp: ByteArray
)

/** One open to-do for the glasses' To-Do card: [due] is the text they print under it, empty when it has no date. */
/** The weather for [MemoProtocol.pushWeather]: whole degrees in the unit the user picked. */
data class WeatherPayload(val place: String, val text: String, val temperature: Int, val icon: Int, val low: Int, val high: Int)

/**
 * The glasses' Pomodoro as they report it (0x01/0x48 reply, 0x01/0x49 event): [state] 1 running, 0 idle; [phase]
 * 1 focus, 2 rest; [cycle] of [cycles].
 */
data class PomodoroStatus(
    val sessionId: Long, val state: Int, val phase: Int, val remainingSeconds: Int,
    val cycle: Int, val cycles: Int, val workSeconds: Int, val restSeconds: Int, val focus: Boolean = true
) {
    val running: Boolean get() = state == 1

    companion object {
        fun fromJson(json: JSONObject): PomodoroStatus? {
            if (!json.has("state") || !json.has("remaining_s")) return null
            return PomodoroStatus(
                json.optLong("sid"), json.optInt("state"), json.optInt("phase"), json.optInt("remaining_s"),
                json.optInt("cycle"), json.optInt("cycles"), json.optInt("work_s"), json.optInt("rest_s"),
                json.optInt("focus", 1) == 1
            )
        }
    }
}

data class TodoPayload(
    val id: Int,
    val title: String,
    val due: String
)

/** One calendar event for the glasses: [time] is the text they print under the title, [location] may be empty. */
data class CalendarEventPayload(
    val id: Int,
    val title: String,
    val time: String,
    val location: String
)
