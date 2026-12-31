package com.openmemo.plugins.news

import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.protocol.HebrewGlyphEngine
import com.openmemo.glasses.protocol.DataPackage
import com.openmemo.glasses.protocol.MemoProtocol
import com.openmemo.glasses.protocol.TlvField
import org.json.JSONArray
import org.json.JSONObject

/**
 * The dashboard news card, as the official app sends it (HCI capture on 1.0.4.127):
 * - 0x02/0x08 [INT8 6 (news), JSON items, INT8 1], at most 3 items, fills the card;
 * - the glasses opening the card ask with 0x02/0x10 [6, count] and take up to that many as 0x02/0x11, same fields;
 * - opening an item sends 0x02/0x12 [6, kind, {"id"}], answered by 0x02/0x13 [6, kind, {"id","detail"}] plus a NUL.
 * Items are {"c": headline, "id": positive int, "src": source, "t": time}. An item's id is its place in the headlines
 * sent, from 1, so an opened item can be found again.
 */
object NewsOnGlasses {
    const val CARD = 6
    const val MAX_ITEMS = 3
    /** The most items the glasses asked for when the card was opened (0x02/0x10 [6, 10]). */
    const val MAX_LIST = 10
    /** The official app's details ran to about 480 characters. */
    const val MAX_DETAIL = 600

    /** [shape] prepares text for the lens (Hebrew glyph order); [firstId] is the first item's id. */
    fun json(items: List<NewsItem>, firstId: Int = 1, max: Int = MAX_ITEMS, shape: (String) -> String = { it }): String =
        JSONArray(items.take(max).mapIndexed { i, item ->
            JSONObject()
                .put("c", shape(item.title))
                .put("id", firstId + i)
                .put("src", shape(item.source))
                .put("t", item.publishedSec.toString())
        }).toString()

    fun packet(itemsJson: String, reply: Boolean = false) = DataPackage(
        MemoProtocol.SVC_DASHBOARD, if (reply) 0x11 else 0x08,
        listOf(TlvField.int8(CARD), TlvField.json(itemsJson), TlvField.int8(1))
    )

    /** An opened item's text: its headline, then its summary, cut to [MAX_DETAIL]. */
    fun detail(item: NewsItem): String =
        listOf(item.title, item.summary).filter { it.isNotBlank() }.distinct().joinToString("\n").let {
            if (it.length <= MAX_DETAIL) it else it.take(MAX_DETAIL - 1).trimEnd() + "…"
        }

    fun detailPacket(kind: Int, id: Int, detail: String) = DataPackage(
        MemoProtocol.SVC_DASHBOARD, 0x13,
        listOf(TlvField.int8(CARD), TlvField.int8(kind), TlvField.json(JSONObject().put("id", id).put("detail", detail).toString() + "\u0000"))
    )

    private fun shaper(app: OpenMemoApp): (String) -> String {
        val rtl = app.settingsStore.settings.value.visualRtlOrder
        return { HebrewGlyphEngine.shapeForGlasses(it, rtl) }
    }

    /** Fills the card with [items], numbered from [firstId]; [reply] answers the glasses opening it. */
    suspend fun send(app: OpenMemoApp, items: List<NewsItem>, firstId: Int = 1, max: Int = MAX_ITEMS, reply: Boolean = false) {
        app.transport.ensureGlyphsForText(items.take(max).joinToString(" ") { it.title + " " + it.source })
        val itemsJson = json(items, firstId, max, shaper(app))
        app.transport.sendAckTracked(packet(itemsJson, reply), waitAck = true, timeoutMs = 3000L)
    }

    suspend fun sendDetail(app: OpenMemoApp, kind: Int, id: Int, item: NewsItem) {
        val text = detail(item)
        app.transport.ensureGlyphsForText(text)
        app.transport.sendAckTracked(detailPacket(kind, id, shaper(app)(text)), waitAck = true, timeoutMs = 3000L)
    }
}
