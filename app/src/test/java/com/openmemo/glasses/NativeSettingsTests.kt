package com.openmemo.glasses.protocol

import com.openmemo.glasses.data.AppSettings
import com.openmemo.glasses.data.Eye
import com.openmemo.glasses.data.GlassesShortcut
import com.openmemo.glasses.ui.changeQuickMenuSlot
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NativeSettingsTests {
    private fun status(text: String) = DataPackage(1, 6, listOf(TlvField.string(text)))

    @Test fun stockStringReplySurvivesFragmentationAndPreservesTranslateSlot() {
        val json = javaClass.getResource("/native-settings/stock-status.json")!!.readText()
        val frames = TlvCodec.encodePackage(status(json), eventId = 17, mtu = 512)
        assertEquals(2, frames.size)
        val stream = PacketStreamAssembler()
        val received = frames.flatMap { frame -> frame.toList().chunked(35).flatMap { stream.feed(it.toByteArray()) } }
        val pkg = received.mapNotNull { it.fullPackage }.single()
        assertEquals(0, pkg.metadataObjects().single().getInt("bat"))
        assertEquals(listOf(1, 4, 3), pkg.reportedShortcutSlots())
    }

    /** The glasses report their own menu language as a position in [FirmwareLanguages.LIST]. */
    @Test fun statusReplyReportsTheGlassesOwnLanguageIndex() {
        val stock = javaClass.getResource("/native-settings/stock-status.json")!!.readText()
        assertEquals(0, status(stock).reportedFirmwareLanguage())
        assertEquals(3, status("""{"lang":3}""").reportedFirmwareLanguage())
        for (value in listOf("{}", "not json", """{"lang":"en"}""", """{"lang":null}""", """{"lang":1.5}""",
            """{"lang":256}""", """{"lang":-1}""", """{"language":3}""")) {
            assertNull(value, status(value).reportedFirmwareLanguage())
        }
        val pkg = status("""{"lang":3}""")
        assertNull(pkg.copy(commandId = 0x28).reportedFirmwareLanguage())
        assertNull(pkg.copy(serviceId = 2).reportedFirmwareLanguage())
    }

    @Test fun statusReaderKeepsUnlistedIdsButNeverGuessesMissingOrMalformedSlots() {
        assertEquals(listOf(99, 4, 99), status("""{"hd_feature":"[99,4,99]"}""").reportedShortcutSlots())
        for (value in listOf("{}", "not json", """{"hd_feature":[1,4,3]}""", """{"hd_feature":"oops"}""",
            """{"hd_feature":"[1,4]"}""", """{"hd_feature":"[1,4,3,2]"}""", """{"hd_feature":"[1,4,256]"}""",
            """{"hd_feature":"[1,null,3]"}""", """{"hd_feature":"[1,4,2.5]"}""", """{"hd_feature":"[1,4,\"3\"]"}""")) {
            assertNull(value, status(value).reportedShortcutSlots())
        }
        val settings = status("""{"hd_feature":"[1,4,3]"}""")
        for (other in listOf(settings.copy(commandId = 0x28), settings.copy(serviceId = 2), DataPackage(1, 6),
            settings.copy(bodyFields = listOf(TlvField.status(1)) + settings.bodyFields))) {
            assertNull(other.reportedShortcutSlots())
        }
        assertTrue(settings.copy(serviceId = 12).metadataObjects().isEmpty())
        assertEquals(78, DataPackage(1, 0x30, listOf(TlvField.json("""{"bat":78}"""))).metadataObjects().single().getInt("bat"))
    }

    @Test fun stockDisplayKeysUpdateOnlyTheSettingsReportedInRange() {
        val before = AppSettings(deviceBrightness = 7, screenOnTimeSec = 20)
        val fields = JSONObject("""{"pos":2,"dist":3,"brt":5,"autobrt":1,"hd_screenon":1,"light_ut":15}""")
        val expected = before.copy(screenHeight = 2, screenDistance = 3, deviceBrightness = 5, autoBrightness = true, screenOnTimeSec = 15)
        assertEquals(expected, before.withDisplayStatus(fields))
        assertEquals(before, before.withDisplayStatus(JSONObject("""{"brt":99,"autobrt":null,"pos":-1,"hd_screenon":1}""")))
        assertEquals(expected, before.withDisplayStatus(JSONObject("""{"screenHeight":2,"screenDistance":3,"brightness":5,"autoBrightness":1,"screenOnTime":15}""")))
    }

    @Test fun soundToggle_readsBackAndSwitchesAsTheOfficialApp() {
        // eq_mode 1 is Quiet mode, 0 Harman; Sound toggle is answered with 0x01/0x23 (HCI capture, firmware 1.0.4.127).
        assertEquals(false, AppSettings(soundQuiet = true).withDisplayStatus(JSONObject("""{"eq_mode":0}""")).soundQuiet)
        assertEquals(true, AppSettings(soundQuiet = false).withDisplayStatus(JSONObject("""{"eq_mode":1}""")).soundQuiet)
        assertEquals(true, AppSettings(soundQuiet = true).withDisplayStatus(JSONObject("""{"eq_mode":7}""")).soundQuiet)
        listOf(true to 1, false to 0).forEach { (quiet, byte) ->
            val pkg = MemoProtocol.setSoundQuiet(quiet)
            assertEquals(listOf(0x01, 0x23, byte), listOf(pkg.serviceId, pkg.commandId, pkg.bodyFields.single().asUint8()))
        }
    }

    @Test fun glassesOnlyShortcuts_areOfferedButNotForTheRing() {
        assertEquals("Sound toggle", GlassesShortcut.slotLabel(10))
        assertEquals(listOf(14, 15, 20), GlassesShortcut.entries.filter { !it.phoneActs }.map { it.id })
    }

    @Test fun pomodoro_startsAndReadsAsTheOfficialApp() {
        // 0x01/0x46 {"sid","work_s","rest_s","cycles","focus"} with its NUL; 0x01/0x48 has no fields (HCI capture, 1.0.4.127).
        val start = MemoProtocol.pomodoroStart(443758366, 1500, 300, 1)
        assertEquals(listOf(0x01, 0x46), listOf(start.serviceId, start.commandId))
        val text = start.bodyFields.single().asUtf8()
        assertTrue(text.endsWith("\u0000"))
        val json = JSONObject(text.trimEnd('\u0000'))
        assertEquals(listOf(443758366, 1500, 300, 1, 1), listOf("sid", "work_s", "rest_s", "cycles", "focus").map { json.getInt(it) })
        assertTrue(MemoProtocol.pomodoroStatusQuery().bodyFields.isEmpty())
        val unfocused = MemoProtocol.pomodoroStart(1, 1500, 300, 1, focusMode = false).bodyFields.single().asUtf8()
        assertEquals(0, JSONObject(unfocused.trimEnd('\u0000')).getInt("focus"))

        val running = PomodoroStatus.fromJson(JSONObject(
            """{"sid":443758366,"state":1,"phase":2,"remaining_s":300,"cycle":1,"cycles":1,"work_s":1500,"rest_s":300,"focus":1,"reason":8}"""
        ))!!
        assertTrue(running.running)
        // Stop: 0x01/0x47 {"sid","op":0,"work_s","rest_s","cycles","focus"} with its NUL (HCI capture, 1.0.4.127).
        val stop = MemoProtocol.pomodoroStop(running)
        assertEquals(listOf(0x01, 0x47), listOf(stop.serviceId, stop.commandId))
        val stopText = stop.bodyFields.single().asUtf8()
        assertTrue(stopText.endsWith("\u0000"))
        val stopJson = JSONObject(stopText.trimEnd('\u0000'))
        assertEquals(listOf(443758366, 0, 1500, 300, 1, 1),
            listOf("sid", "op", "work_s", "rest_s", "cycles", "focus").map { stopJson.getInt(it) })
        assertEquals(listOf(2, 300, 1), listOf(running.phase, running.remainingSeconds, running.cycle))
        assertFalse(PomodoroStatus.fromJson(JSONObject("""{"sid":0,"state":0,"phase":0,"remaining_s":0}"""))!!.running)
        assertNull(PomodoroStatus.fromJson(JSONObject("""{"bat":78}""")))
    }

    @Test fun headSensitivityTravelsAsTheGlassesCountIt_andReadsBack() {
        // The official app's 4 went out as 3 and came back as head_sens 3 (HCI capture, firmware 1.0.4.127).
        assertEquals(listOf(0x01, 0x6B, 3), MemoProtocol.setHeadSensitivity(4).let { listOf(it.serviceId, it.commandId, it.bodyFields.single().asUint8()) })
        assertEquals(0, MemoProtocol.setHeadSensitivity(0).bodyFields.single().asUint8())
        assertEquals(4, MemoProtocol.setHeadSensitivity(9).bodyFields.single().asUint8())
        assertEquals(4, AppSettings(headSensitivity = 2).withDisplayStatus(JSONObject("""{"head_sens":3}""")).headSensitivity)
        for (bad in listOf("""{"head_sens":5}""", """{"head_sens":-1}""", """{"head_sens":"3"}""", "{}")) {
            assertEquals(bad, 2, AppSettings(headSensitivity = 2).withDisplayStatus(JSONObject(bad)).headSensitivity)
        }
        // Only the stock settings reply carries it.
        assertEquals(2, AppSettings(headSensitivity = 2).withDisplayStatus(JSONObject("""{"head_sens":3}"""), stock = false).headSensitivity)
    }

    @Test fun theTimeSyncMatchesTheOfficialAppsPacket() {
        // 10:01:11 PST on 2026-12-30 with DD/MM and a 24-hour clock (HCI capture, firmware 1.0.4.127).
        val pkg = MemoProtocol.syncTime(1_798_653_671_714L, java.util.TimeZone.getTimeZone("America/Los_Angeles"), clock24h = true, dateDayFirst = true)
        assertEquals(0x01 to 0x03, pkg.serviceId to pkg.commandId)
        val f = pkg.bodyFields
        assertEquals(6, f.size)
        assertEquals(TlvType.TIMESTAMP.code, f[0].type)
        assertEquals(listOf(0x6b, 0x34, 0xd6, 0x67), f[0].value.map { it.toInt() and 0xFF }) // local time as Unix seconds
        assertEquals(listOf(1, 1, 1), f.subList(1, 4).map { it.asUint8() })
        assertEquals(listOf(0, 240), f[4].value.map { it.toInt() and 0xFF })
        assertEquals("android-V1.3.87", f[5].asUtf8())
        // 12-hour, month first: the official app's MM/DD, 12-hour packet.
        val other = MemoProtocol.syncTime(1_798_653_687_787L, java.util.TimeZone.getTimeZone("America/Los_Angeles"), clock24h = false, dateDayFirst = false)
        assertEquals(listOf(0, 0), other.bodyFields.subList(1, 3).map { it.asUint8() })
    }

    @Test fun clockStylesGoOutTwice_inTheOfficialAppsOrder() {
        assertEquals(listOf(4, 3, 1, 2), ClockStyle.entries.map { it.id })
        val sent = MemoProtocol.setDashboardTimeStyle(ClockStyle.ANALOG.id)
        assertEquals(listOf(0x02 to 0x01, 0x02 to 0x02), sent.map { it.serviceId to it.commandId })
        assertEquals(listOf(1, 1), sent.map { it.bodyFields.single().asUint8() })
        assertNull(ClockStyle.byId(0)) // none set from OpenMemo yet
        assertNull(ClockStyle.byId(99))
    }

    @Test fun theClockFormatReadsBack_theDateFormatDoesNot() {
        assertEquals(false, AppSettings(clock24h = true).withDisplayStatus(JSONObject("""{"tf":0}""")).clock24h)
        assertEquals(true, AppSettings(clock24h = false).withDisplayStatus(JSONObject("""{"tf":1}""")).clock24h)
        assertEquals(true, AppSettings(clock24h = true).withDisplayStatus(JSONObject("""{"tf":2}""")).clock24h)
        val stock = JSONObject(javaClass.getResource("/native-settings/stock-status.json")!!.readText())
        assertEquals(true, AppSettings(dateDayFirst = true).withDisplayStatus(stock).dateDayFirst)
    }

    @Test fun ecoAndMonocularSendWhatTheOfficialAppSends_andReadBack() {
        // HCI capture, firmware 1.0.4.127: 2A on/off; 2B 2 = left (the default), 1 = right, 0 = both sides.
        assertEquals(listOf(0x2A, 1), MemoProtocol.setEcoMode(true).let { listOf(it.commandId, it.bodyFields.single().asUint8()) })
        assertEquals(listOf(2, 1, 0), listOf(Eye.LEFT, Eye.RIGHT, null).map { MemoProtocol.setMonocular(it).bodyFields.single().asUint8() })
        assertEquals(0x2B, MemoProtocol.setMonocular(null).commandId)
        val read = AppSettings().withDisplayStatus(JSONObject("""{"psm":1,"sdm":1}"""))
        assertEquals(listOf(true, true), listOf(read.ecoMode, read.monocular))
        assertEquals(Eye.RIGHT, read.monocularEye)
        val bothSides = read.withDisplayStatus(JSONObject("""{"psm":1,"sdm":0}"""))
        assertEquals(false, bothSides.monocular)
        assertEquals(Eye.RIGHT, bothSides.monocularEye) // remembered for the next time it's turned on
        assertEquals(read, read.withDisplayStatus(JSONObject("""{"psm":3,"sdm":7}""")))
        assertEquals(read, read.withDisplayStatus(JSONObject("""{"psm":0,"sdm":0}"""), stock = false))
    }

    @Test fun changingOneSlotPreservesOtherReportedIdsAndRequiresReadback() = runBlocking {
        suspend fun apply(reply: DataPackage?, readback: DataPackage?): Pair<List<DataPackage>, String> {
            val requests = mutableListOf<DataPackage>()
            val result = changeQuickMenuSlot(listOf(1, 4, 99), 0, GlassesShortcut.NEXT) { request ->
                requests += request
                if (request.commandId == 0x37) reply else readback
            }
            return requests to result
        }
        val confirmed = status("""{"hd_feature":"[6,4,99]"}""")
        val write = DataPackage(1, 0x37, listOf(TlvField.json("[6,4,99]")))
        val ack = DataPackage(1, 0x37, listOf(TlvField.status(0)))
        for (reply in listOf(ack, DataPackage(1, 0x37), null)) {
            val (requests, message) = apply(reply, confirmed)
            assertEquals(listOf(write, DataPackage(1, 6)), requests)
            assertTrue(message, message.contains("confirmed by readback", ignoreCase = true))
        }
        for (unconfirmed in listOf(status("""{"hd_feature":"[1,4,99]"}"""), DataPackage(1, 6), null)) {
            assertTrue(apply(ack, unconfirmed).second.startsWith("Not confirmed"))
        }
        val (requests, rejected) = apply(DataPackage(1, 0x37, listOf(TlvField.status(3))), confirmed)
        assertEquals(listOf(write, DataPackage(1, 6)), requests)
        assertTrue(rejected.contains("Rejected") && rejected.contains("3"))
    }

    @Test fun reconnectQueriesSettingsNotUsageReporting() {
        assertEquals(DataPackage(0x01, 0x06, emptyList()), MemoProtocol.queryDeviceStatus())
    }

    /** Frames the official app sent when the language was changed, from an HCI capture on firmware 1.0.4.127. */
    @Test fun menuLanguageMatchesTheOfficialAppsFrames() {
        val captured = mapOf(
            0x1D to (7 to "fa00000e1d01080800000107013e"), // Español
            0x1E to (2 to "fa00000e1e01080800000102013a"), // English
            0x20 to (5 to "fa00000e2001080800000105013f")  // Deutsch
        )
        for ((eventId, pair) in captured) {
            val (index, hex) = pair
            val frame = TlvCodec.encodePackage(MemoProtocol.setMenuLanguage(index), eventId).single()
            assertEquals(hex, frame.joinToString("") { "%02x".format(it) })
        }
        assertEquals("Español (Spanish)", FirmwareLanguages.LIST[7].label)
        assertEquals("English", FirmwareLanguages.LIST[2].label)
        assertEquals("Deutsch (German)", FirmwareLanguages.LIST[5].label)
    }
}
