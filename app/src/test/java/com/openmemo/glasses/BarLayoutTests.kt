package com.openmemo.glasses

import com.openmemo.glasses.data.AppSettings
import com.openmemo.glasses.data.AppTab
import com.openmemo.glasses.data.BarLayout
import com.openmemo.glasses.data.withBar
import com.openmemo.glasses.ui.barApp
import org.junit.Assert.assertEquals
import org.junit.Test

/** The bottom bar: Home, up to four apps, More; the rest live on More. */
class BarLayoutTests {
    private val maps = BarLayout.pluginId("Maps")

    @Test fun aRenamedPluginIsFoundByItsOldId() {
        // Media was Spotify; a bar saved with Spotify on it keeps it there.
        assertEquals("Media", barApp(BarLayout.pluginId("Spotify"))?.label)
    }

    @Test fun startsWithTheFourPagesTheBarAlwaysHad() {
        assertEquals(listOf("DAY", "AI", "RECORD", "PROMPTER"), AppSettings().barApps)
    }

    @Test fun savesInTheFormatOlderBuildsRead() {
        // Older builds show Home and Apps from this, and skip the plugin they don't know.
        assertEquals("HOME,DAY,plugin:Maps,APPS", BarLayout.toSaved(listOf("DAY", maps)))
        assertEquals("HOME,APPS", BarLayout.toSaved(emptyList()))
    }

    @Test fun readsWhatItSaves() {
        listOf(BarLayout.DEFAULT, listOf("DAY", maps, "NOTIFICATIONS"), emptyList()).forEach { bar ->
            assertEquals(bar, BarLayout.fromSaved(BarLayout.toSaved(bar), dayOffered = true))
        }
    }

    @Test fun readsWhatOlderBuildsSaved() {
        assertEquals(BarLayout.DEFAULT, BarLayout.fromSaved("HOME,DAY,AI,RECORD,PROMPTER,APPS", dayOffered = true))
        // Five apps fitted next to Home before More took a place: the last one goes to More.
        assertEquals(BarLayout.DEFAULT, BarLayout.fromSaved("HOME,DAY,AI,RECORD,PROMPTER,NOTIFICATIONS", dayOffered = true))
        // Before My day existed, it was offered once.
        assertEquals(listOf("DAY", "AI"), BarLayout.fromSaved("HOME,AI,GUITAR", dayOffered = false))
        assertEquals(listOf("AI"), BarLayout.fromSaved("HOME,AI", dayOffered = true))
    }

    @Test fun addsOnlyWhileThereIsRoom() {
        assertEquals(listOf("DAY", maps), BarLayout.add(listOf("DAY"), maps))
        assertEquals(BarLayout.DEFAULT, BarLayout.add(BarLayout.DEFAULT, maps))
        assertEquals(listOf("DAY"), BarLayout.add(listOf("DAY"), "DAY"))
    }

    @Test fun movesWithinTheBar() {
        assertEquals(listOf("AI", "DAY", "RECORD"), BarLayout.move(listOf("DAY", "AI", "RECORD"), "AI", -1))
        assertEquals(listOf("DAY", "AI", "RECORD"), BarLayout.move(listOf("DAY", "AI", "RECORD"), "DAY", -1))
        assertEquals(listOf("DAY", "AI", "RECORD"), BarLayout.move(listOf("DAY", "AI", "RECORD"), maps, 1))
    }

    @Test fun droppingFromMoreInsertsWhileThereIsRoom() {
        assertEquals(listOf("DAY", maps, "AI"), BarLayout.drop(listOf("DAY", "AI"), maps, 1))
        assertEquals(listOf("DAY", "AI", maps), BarLayout.drop(listOf("DAY", "AI"), maps, 9))
    }

    @Test fun droppingIntoAFullBarTakesThatSlot_andSendsItsAppToMore() {
        assertEquals(listOf("DAY", maps, "RECORD", "PROMPTER"), BarLayout.drop(BarLayout.DEFAULT, maps, 1))
    }

    @Test fun droppingAnAppAlreadyInTheBarMovesIt() {
        assertEquals(listOf("AI", "RECORD", "PROMPTER", "DAY"), BarLayout.drop(BarLayout.DEFAULT, "DAY", 3))
        assertEquals(listOf("PROMPTER", "DAY", "AI", "RECORD"), BarLayout.drop(BarLayout.DEFAULT, "PROMPTER", 0))
    }

    @Test fun findsTheSlotUnderTheFinger() {
        // A full bar with Maps held over it: Home, four slots, More, six equal parts.
        val full = BarLayout.DEFAULT
        assertEquals(0, BarLayout.slotAt(full, maps, 0.05f)) // over Home: the first slot
        assertEquals(0, BarLayout.slotAt(full, maps, 0.2f))
        assertEquals(2, BarLayout.slotAt(full, maps, 0.55f))
        assertEquals(3, BarLayout.slotAt(full, maps, 0.97f)) // over More: the last slot
        // Two apps plus Maps: Home, three slots, More.
        assertEquals(3, BarLayout.slotCount(listOf("DAY", "AI"), maps))
        assertEquals(2, BarLayout.slotAt(listOf("DAY", "AI"), maps, 0.65f))
        // An app moving within the bar doesn't count twice.
        assertEquals(2, BarLayout.slotCount(listOf("DAY", "AI"), "AI"))
    }

    @Test fun aStartPageThatLeavesTheBarFallsBackToHome() {
        val start = AppSettings(startTab = AppTab.AI)
        assertEquals(AppTab.HOME, start.withBar(listOf("DAY")).startTab)
        assertEquals(AppTab.AI, start.withBar(listOf("AI")).startTab)
        assertEquals(AppTab.MORE, AppSettings(startTab = AppTab.MORE).withBar(emptyList()).startTab)
    }
}
