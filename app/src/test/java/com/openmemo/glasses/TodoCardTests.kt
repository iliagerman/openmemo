package com.openmemo.glasses

import com.openmemo.glasses.bluetooth.GlassesEvent
import com.openmemo.glasses.bluetooth.parseCardItem
import com.openmemo.glasses.protocol.TlvField
import com.openmemo.glasses.protocol.TodoPayload
import com.openmemo.glasses.service.glassesTodoPayloads
import com.openmemo.glasses.service.todoDueLabel
import com.openmemo.glasses.tasks.TaskItem
import com.openmemo.glasses.tasks.jtxListKey
import com.openmemo.glasses.tasks.parseJtxListKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

/** The glasses' To-Do card: what each to-do shows, their order, and to-dos ticked off on the glasses. */
class TodoCardTests {
    private val la = TimeZone.getTimeZone("America/Los_Angeles")

    @Test fun aDateOnlyDueReadsAsTheOfficialAppWritesIt() {
        // The official app sent "Dec 8 All Day" (HCI capture). Date-only dues are UTC midnights.
        val dec8 = 1_796_688_000_000L // 2026-12-08 00:00 UTC
        assertEquals("Dec 8 All Day", todoDueLabel(dec8, true, la, true, Locale.US))
        // No year, even for next year's dates.
        assertEquals("Jan 1 All Day", todoDueLabel(1_798_761_600_000L, true, la, true, Locale.US))
    }

    @Test fun aTimedDueShowsTheLocalTime() {
        val dec30at1350 = 1_798_667_400_000L // 13:50 in Los Angeles
        assertEquals("Dec 30 13:50", todoDueLabel(dec30at1350, false, la, true, Locale.US))
        assertEquals("Dec 30 1:50 PM", todoDueLabel(dec30at1350, false, la, false, Locale.US))
    }

    @Test fun noDueIsEmpty_asTheOfficialAppSendsIt() {
        assertEquals("", todoDueLabel(null, false, la, true, Locale.US))
    }

    @Test fun theSoonestGoesLastWithTheHighestId() {
        val soonest = TaskItem(70, "a", 1L, false)
        val later = TaskItem(71, "b", 2L, false)
        val undated = TaskItem(72, "c", null, false)
        val sent = glassesTodoPayloads(listOf(soonest, later, undated)) { TodoPayload(0, it.title, "") }
        assertEquals(listOf(1 to undated, 2 to later, 3 to soonest), sent.map { it.first.id to it.second })
    }

    @Test fun aJtxListKeyRoundTrips() {
        val key = jtxListKey("bitfire.at.davdroid", "me@example.org", 4)
        assertEquals(Triple("bitfire.at.davdroid", "me@example.org", 4L), parseJtxListKey(key))
        assertNull(parseJtxListKey(""))
    }

    @Test fun aTickedOffToDoIsReadAsTheGlassesSendIt() {
        // 0x02/0x12 [9, 2, {"id":2,"status":1}] with the JSON's trailing NUL (HCI capture).
        val done = parseCardItem(listOf(TlvField.int8(9), TlvField.int8(2), TlvField.json("{\"id\":2,\"status\":1}\u0000"))) as GlassesEvent.CardItemDone
        assertEquals(listOf(9, 2, 2), listOf(done.card, done.kind, done.itemId))
        // Echoed unchanged: without the NUL the glasses answer "invalid dashboard tlv" and the to-do stays grey.
        assertEquals("{\"id\":2,\"status\":1}\u0000", done.json)
        assertNull(parseCardItem(listOf(TlvField.int8(9), TlvField.int8(2), TlvField.json("{\"id\":2,\"status\":0}"))))
    }

    @Test fun anOpenedNewsItemIsReadAsTheGlassesSendIt() {
        // 0x02/0x12 [6, 1, {"id":1}] with no status: the glasses ask for the item's text (HCI capture).
        val opened = parseCardItem(listOf(TlvField.int8(6), TlvField.int8(1), TlvField.json("{\"id\":1}\u0000")))
        assertEquals(GlassesEvent.CardItemOpened(6, 1, 1), opened)
    }
}
