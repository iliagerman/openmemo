package com.openmemo.glasses.protocol

import org.json.JSONArray
import org.json.JSONObject

/** The clock styles in the official app's order, by firmware id, named for what they look like. */
enum class ClockStyle(val id: Int, val label: String) {
    OUTLINE(4, "Outline"), BOLD(3, "Bold, with card icons"), ANALOG(1, "Analog"), SEGMENT(2, "Segment");

    companion object {
        /** The style with [id], or null when none was set from OpenMemo (0). */
        fun byId(id: Int) = entries.firstOrNull { it.id == id }
    }
}

/**
 * Home cards by firmware id. Calendar has two ids: 11 is the official app's Detailed card and 10 its Compact one
 * (HCI capture on 1.0.4.127); [DashboardLayout.calendarCompact] picks which one goes to the glasses.
 */
enum class DashboardCard(val id: Int, val label: String) {
    NOTIFICATIONS(2, "Notifications"), CALENDAR(11, "Calendar"), STOCKS(4, "Stocks"), NEWS(6, "News"),
    IDEA_NOTES(8, "Idea Notes"), MEDIA(12, "Media / lyrics"), TODO(9, "To-Do");

    companion object {
        /** The card with [id], counting Calendar's Compact id 10. */
        fun byId(id: Any?): DashboardCard = if (id == CALENDAR_COMPACT_ID) CALENDAR else entries.single { it.id == id }

        /** The Compact Calendar card. */
        const val CALENDAR_COMPACT_ID = 10
    }
}

/**
 * The phone's proposed Home cards, not a layout read from the glasses. [menuEntry] puts the function menu's entry
 * after the cards (firmware card 14), as the official app's "Show function menu entry" does; it doesn't count as a card.
 */
data class DashboardLayout(
    val selected: DashboardCard = DashboardCard.NOTIFICATIONS,
    val order: List<DashboardCard> = listOf(DashboardCard.NOTIFICATIONS, DashboardCard.CALENDAR, DashboardCard.STOCKS, DashboardCard.NEWS),
    val menuEntry: Boolean = true,
    /** The Calendar card in its Compact form (10) rather than Detailed (11), as the official app's display preference. */
    val calendarCompact: Boolean = false
) {
    init {
        require(order.size in 1..4 && order.distinct().size == order.size && selected in order) {
            "Choose one to four distinct cards, including the wake card"
        }
    }

    fun move(card: DashboardCard, by: Int): DashboardLayout {
        val from = order.indexOf(card)
        require(from >= 0 && by in listOf(-1, 1) && from + by in order.indices)
        return copy(order = order.toMutableList().apply { add(from + by, removeAt(from)) })
    }

    fun show(card: DashboardCard) = copy(order = order + card)

    fun hide(card: DashboardCard): DashboardLayout {
        require(card in order && order.size > 1)
        val remaining = order - card
        return copy(selected = if (selected == card) remaining.first() else selected, order = remaining)
    }

    /** The card ids the glasses get, in order, with the function menu entry last when it's shown. */
    fun wireOrder(): List<Int> = order.map { wireId(it) } + if (menuEntry) listOf(MENU_ENTRY_ID) else emptyList()

    /** The id [card] goes to the glasses as: Calendar's follows [calendarCompact]. */
    fun wireId(card: DashboardCard): Int =
        if (card == DashboardCard.CALENDAR && calendarCompact) DashboardCard.CALENDAR_COMPACT_ID else card.id

    fun toJson(): String = JSONObject().put("selected", selected.id).put("order", JSONArray(order.map { it.id }))
        .put("menu", menuEntry).put("calendarCompact", calendarCompact).toString()

    companion object {
        /** The function menu's entry; the firmware draws it as `cstyle_shortcut`. */
        const val MENU_ENTRY_ID = 14

        fun fromJson(text: String): DashboardLayout {
            val obj = JSONObject(text)
            val order = obj.getJSONArray("order")
            return DashboardLayout(
                DashboardCard.byId(obj.get("selected")), List(order.length()) { DashboardCard.byId(order.get(it)) },
                // Drafts saved before this switch: on, as on the glasses until OpenMemo's Apply left it out.
                menuEntry = obj.optBoolean("menu", true),
                calendarCompact = obj.optBoolean("calendarCompact", false)
            )
        }
    }
}
