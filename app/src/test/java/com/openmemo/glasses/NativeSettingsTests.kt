package com.openmemo.glasses.protocol

import com.openmemo.glasses.data.AppSettings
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
