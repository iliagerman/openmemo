package com.openmemo.glasses.data

/**
 * The bottom bar is Home, then up to [MAX_APPS] apps the user picked, then More. Every app that isn't in
 * the bar is on More. An app is named by an id: a built-in tab's [AppTab] name, or [pluginId] for a plugin.
 */
object BarLayout {
    const val MAX_APPS = 4

    /** Built-in tabs that move between the bar and More. Home and More stay put. */
    val MOVABLE_TABS: List<AppTab> = AppTab.entries - AppTab.HOME - AppTab.MORE

    val DEFAULT: List<String> = listOf(AppTab.DAY, AppTab.AI, AppTab.RECORD, AppTab.PROMPTER).map { it.name }

    /** Without commas, which separate the saved bar. */
    fun pluginId(title: String) = "plugin:" + title.replace(",", "")

    /** The bar with [app] taken out: it goes back to More. */
    fun remove(bar: List<String>, app: String): List<String> = bar - app

    /** The bar with [app] added at the end, if there is room. */
    fun add(bar: List<String>, app: String): List<String> =
        if (app in bar || bar.size >= MAX_APPS) bar else bar + app

    /** The bar with [app] moved [by] places (negative = left), kept within the bar. */
    fun move(bar: List<String>, app: String, by: Int): List<String> {
        val from = bar.indexOf(app)
        if (from < 0) return bar
        return bar.toMutableList().apply { add((from + by).coerceIn(0, lastIndex), removeAt(from)) }
    }

    /** How many app slots the bar shows while [app] is held over it. */
    fun slotCount(bar: List<String>, app: String): Int = minOf((bar - app).size + 1, MAX_APPS)

    /**
     * The slot under a finger [fraction] (0 to 1) of the way across the whole bar, Home and More included,
     * while [app] is held over it. The bar then shows [slotCount] apps plus Home and More, all the same width.
     */
    fun slotAt(bar: List<String>, app: String, fraction: Float): Int {
        val slots = slotCount(bar, app)
        return ((fraction * (slots + 2)).toInt() - 1).coerceIn(0, slots - 1)
    }

    /**
     * [app] dropped on [slot]: it moves there from wherever it was. Dropped into a full bar, it takes the
     * place of the app in that slot, which goes back to More.
     */
    fun drop(bar: List<String>, app: String, slot: Int): List<String> {
        val others = (bar - app).toMutableList()
        if (others.size >= MAX_APPS) {
            others[slot.coerceIn(0, MAX_APPS - 1)] = app
            return others.take(MAX_APPS)
        }
        others.add(slot.coerceIn(0, others.size), app)
        return others
    }

    /** Saved settings call More by its old name, Apps, so builds from before More still find it. */
    const val SAVED_MORE = "APPS"

    /**
     * The bar as saved (tabs_v1), in the format builds from before More read: Home, the apps, then APPS.
     * Those builds skip names they don't know, such as plugins.
     */
    fun toSaved(bar: List<String>): String = (listOf(AppTab.HOME.name) + bar + SAVED_MORE).joinToString(",")

    /**
     * The bar from what [toSaved] or an older build saved. Older builds kept up to five apps next to Home;
     * the first four make the bar. My day came later than that list: it is offered once unless [dayOffered].
     */
    fun fromSaved(saved: String, dayOffered: Boolean): List<String> {
        val apps = saved.split(",")
            .filter { n -> n.startsWith(pluginId("")) || MOVABLE_TABS.any { it.name == n } }
            .distinct()
        val withDay = if (AppTab.DAY.name !in apps && !dayOffered) listOf(AppTab.DAY.name) + apps else apps
        return withDay.take(MAX_APPS)
    }
}

/** These settings with [bar] in the bottom bar. A start page that left the bar falls back to Home. */
fun AppSettings.withBar(bar: List<String>): AppSettings = copy(
    barApps = bar,
    startTab = if (startTab in BarLayout.MOVABLE_TABS && startTab.name !in bar) AppTab.HOME else startTab
)
