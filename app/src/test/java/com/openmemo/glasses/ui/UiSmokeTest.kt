package com.openmemo.glasses.ui

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performTextReplacement
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.test.core.app.ApplicationProvider
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.data.AiBrain
import com.openmemo.glasses.data.AppTab
import com.openmemo.glasses.data.BarLayout
import com.openmemo.glasses.data.AnswerVoice
import com.openmemo.glasses.data.CommandMatcher
import com.openmemo.glasses.data.SpeechProvider
import com.openmemo.glasses.data.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers
import java.io.File

// The JVM has no Android Keystore, so the encrypted preferences become plain ones in tests.
@Implements(EncryptedSharedPreferences::class)
class ShadowEncryptedPreferences {
    companion object {
        @JvmStatic
        @Implementation
        fun create(
            context: Context,
            fileName: String,
            masterKey: MasterKey,
            keyScheme: EncryptedSharedPreferences.PrefKeyEncryptionScheme,
            valueScheme: EncryptedSharedPreferences.PrefValueEncryptionScheme
        ): SharedPreferences = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
    }
}

@Implements(MasterKey.Builder::class)
class ShadowMasterKeyBuilder {
    @Implementation
    fun build(): MasterKey = ReflectionHelpers.callConstructor(
        MasterKey::class.java,
        ReflectionHelpers.ClassParameter.from(String::class.java, "test"),
        ReflectionHelpers.ClassParameter.from(Any::class.java, null)
    )
}

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    qualifiers = "w411dp-h891dp-xhdpi",
    shadows = [ShadowEncryptedPreferences::class, ShadowMasterKeyBuilder::class],
    instrumentedPackages = ["androidx.security.crypto"]
)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UiSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<OpenMemoApp>()

    private fun launch() = compose.setContent { OpenMemoTheme { OpenMemoRoot(app) } }

    private fun tapTab(label: String) = compose.onNodeWithContentDescription(label).performClick()

    private fun back() {
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun shows(text: String) =
        check(compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()) { "not on screen: $text" }

    private fun snapshot(name: String) {
        if (compose.mainClock.autoAdvance) compose.waitForIdle()
        val dir = File("build/ui-screens").apply { mkdirs() }
        lateinit var bitmap: Bitmap
        compose.activityRule.scenario.onActivity { activity ->
            val view = activity.window.decorView
            bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
        }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // Their screens animate forever (pulse rings), so the clock is stepped by hand.
    private fun settle() = compose.mainClock.advanceTimeBy(1_500)

    private fun open(label: String) {
        tapTab(label)
        settle()
    }

    @Test
    fun everyTabOpens() {
        compose.mainClock.autoAdvance = false
        launch()
        settle()
        snapshot("home")
        listOf("My day", "AI", "Record", "Prompter", "More", "Device").forEach { label ->
            open(label)
            snapshot("tab-" + label.lowercase().replace(' ', '-'))
        }
    }

    @Test
    fun everySettingsPageOpens() {
        launch()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.waitForIdle()
        listOf("Glasses", "System Language", "About me", "Storage", "Agent Settings", "Recordings", "Notifications", "App layout", "Advanced").forEach { row ->
            compose.onNodeWithText(row).performScrollTo().performClick()
            compose.waitForIdle()
            // The page replaced the list (the list's other rows are gone).
            check(compose.onAllNodesWithText("Which apps reach the glasses").fetchSemanticsNodes().isEmpty()) { "$row did not open" }
            compose.onNodeWithContentDescription("Back").assertExists()
            snapshot("settings-" + row.lowercase().replace(' ', '-'))
            back()
            compose.waitForIdle()
            shows("Which apps reach the glasses")
        }
    }

    @Test
    fun aMeetingStartedOnThePhoneGetsTheTypedTitle() {
        compose.mainClock.autoAdvance = false
        launch()
        settle()
        open("Record")
        compose.onNodeWithText("Title (optional)").performTextInput("Budget review")
        compose.onNodeWithText("Start from phone").performClick()
        settle()
        assertEquals("Budget review", app.recordings.active.value?.title)
        app.recordings.stopMeeting()
    }

    @Test
    fun commandModelIsOnByDefault_andTheAiPageSaysWhenItCannotRun() {
        // An older install stored "exact phrases" without the user ever choosing it.
        app.getSharedPreferences("openmemo_settings_v1", Context.MODE_PRIVATE).edit().putString("cmd_matcher", "KEYWORDS").commit()
        assertEquals(CommandMatcher.GEMMA, SettingsStore(app).settings.value.commandMatcher)
        compose.mainClock.autoAdvance = false
        launch()
        settle()
        open("AI")
        shows("Phrases only")
        snapshot("ai-model-off")
    }

    @Test
    fun theAiPageShowsTheFivePartsOfTheAgent_andOpensAgentSettings() {
        launch()
        tapTab("AI")
        compose.waitForIdle()
        listOf("Who", "STT", "TTS", "Commands", "Extended").forEach(::shows)
        snapshot("ai-agent")
        compose.onNodeWithContentDescription("Agent Settings").performClick()
        compose.waitForIdle()
        shows("Who answers")
        back()
        compose.waitForIdle()
        shows("Extended")
    }

    @Test
    fun agentSettingsKeepTheServiceByDefault_andOfferAnOpenAiCompatibleServer() {
        assertEquals(AiBrain.SERVICE, app.settingsStore.settings.value.aiBrain)
        launch()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Agent Settings").performScrollTo().performClick()
        compose.waitForIdle()
        shows("AI service (WebSocket)")
        shows("Server address (wss://…/openmemo/v1)")

        compose.onNodeWithText("Who answers").performClick()
        compose.onNodeWithText("OpenAI-compatible").performClick()
        compose.waitForIdle()
        assertEquals(AiBrain.OPENAI, app.settingsStore.settings.value.aiBrain)
        shows("Server address (https://…/v1)")
        shows("API key (if the server needs one)")
        shows("Thinking")
        // The WebSocket service stays available for uploads.
        shows("EXTENDED FEATURES")
        shows("Uploads and proactive messages")
        snapshot("settings-agent-openai")
    }

    @Test
    fun theAiPageSaysWhatTheChosenAgentStillNeeds() {
        app.settingsStore.update { it.copy(aiBrain = AiBrain.CLAUDE) }
        compose.mainClock.autoAdvance = false
        launch()
        settle()
        open("AI")
        shows("Not set up")
        shows("Add your Claude API key")
    }

    @Test
    fun aSavedKeyShowsAsDots() {
        app.settingsStore.update { it.copy(aiBrain = AiBrain.OPENAI) }
        app.secretStore.setLlmApiKey(AiBrain.OPENAI, "sk-test")
        launch()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Agent Settings").performScrollTo().performClick()
        compose.waitForIdle()
        shows("API key (saved, type to replace)")
        shows(SAVED_SECRET_DOTS)
        check(compose.onAllNodesWithText("sk-test", substring = true).fetchSemanticsNodes().isEmpty()) { "the key itself is on screen" }
        snapshot("settings-agent-saved-key")
    }

    @Test
    fun aKeyFieldCanReuseAnotherSettingsKey() {
        app.settingsStore.update { it.copy(aiBrain = AiBrain.OPENAI) }
        app.secretStore.setSpeechApiKey(SpeechProvider.CUSTOM, "shared-key")
        launch()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Agent Settings").performScrollTo().performClick()
        compose.waitForIdle()
        shows("Same key as")
        compose.onAllNodesWithText("Speech server")[0].performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("shared-key", app.secretStore.llmApiKey(AiBrain.OPENAI))
        shows("Key saved on this phone")
        snapshot("settings-agent-same-key")
    }

    @Test
    fun theCustomSpeechServerAsksForTheModelTyped() {
        app.settingsStore.update { it.copy(speechProvider = SpeechProvider.CUSTOM, speechCustomUrl = "https://stt.example") }
        launch()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Agent Settings").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("whisper-1").performScrollTo().performTextReplacement("large-v3-turbo")
        compose.onAllNodesWithText("Save")[0].performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("large-v3-turbo", app.settingsStore.settings.value.speechCustomModel)
        assertEquals("large-v3-turbo", SettingsStore(app).settings.value.speechCustomModel)
        snapshot("settings-speech-custom-model")
    }

    @Test
    fun answersCanBeReadAloudByASpeechServer() {
        app.settingsStore.update { it.copy(aiBrain = AiBrain.OPENAI) }
        launch()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Agent Settings").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Read answers aloud").performScrollTo().performClick()
        compose.onNodeWithText("Speech server").performClick()
        compose.waitForIdle()
        assertEquals(AnswerVoice.SERVER, app.settingsStore.settings.value.answerVoice)
        compose.onNodeWithText("Server address (https://…)").performScrollTo().performTextInput("https://tts.example")
        compose.onNodeWithText("alloy").performScrollTo().performTextReplacement("af_heart")
        snapshot("settings-agent-voice-server")
        compose.onAllNodesWithText("Save & test")[1].performScrollTo().performClick()
        compose.waitForIdle()
        val saved = SettingsStore(app).settings.value
        assertEquals("https://tts.example", saved.voiceServerUrl)
        assertEquals("af_heart", saved.voiceServerVoice)
        assertEquals("tts-1", saved.voiceServerModel)
    }

    @Test
    fun theAiServiceMakesItsOwnVoice() {
        launch()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Agent Settings").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Read answers aloud").fetchSemanticsNodes().size)
    }

    @Test
    fun moreHasEveryAppNotInTheBar_andBackReturnsToIt() {
        compose.mainClock.autoAdvance = false
        launch()
        settle()
        open("More")
        listOf("Notifications", "Maps", "News", "Spotify").forEach(::shows)
        // The bar's apps aren't repeated on More.
        assertEquals(1, compose.onAllNodesWithText("Prompter").fetchSemanticsNodes().size)
        snapshot("more")
        compose.onNodeWithText("Maps").performClick()
        settle()
        compose.onNodeWithContentDescription("Back").assertExists()
        back()
        settle()
        shows("Notifications")
    }

    @Test
    fun aPluginInTheBarOpensWithoutBack_andLeavesMore() {
        app.settingsStore.update { it.copy(barApps = listOf("DAY", BarLayout.pluginId("Maps"))) }
        compose.mainClock.autoAdvance = false
        launch()
        settle()
        open("Maps")
        assertEquals(0, compose.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().size)
        open("More")
        listOf("AI", "Record", "Prompter").forEach(::shows)
        assertEquals(1, compose.onAllNodesWithText("Maps").fetchSemanticsNodes().size)
        app.settingsStore.update { it.copy(barApps = BarLayout.DEFAULT) }
    }

    @Test
    fun theOldTabListAndAppsStartPageCarryOver() {
        app.getSharedPreferences("openmemo_settings_v1", Context.MODE_PRIVATE).edit()
            .putString("tabs_v1", "HOME,AI,NOTIFICATIONS,APPS").putBoolean("tab_day_offered", true)
            .putString("start_tab_v1", "APPS").commit()
        val store = SettingsStore(app)
        val loaded = store.settings.value
        assertEquals(listOf("AI", "NOTIFICATIONS"), loaded.barApps)
        assertEquals(AppTab.MORE, loaded.startTab)
        // Saved back under the same keys, in the same format, so an older build reads it too.
        store.update { it.copy(barApps = listOf("AI", BarLayout.pluginId("Maps"))) }
        val prefs = app.getSharedPreferences("openmemo_settings_v1", Context.MODE_PRIVATE)
        assertEquals("HOME,AI,plugin:Maps,APPS", prefs.getString("tabs_v1", null))
        assertEquals("APPS", prefs.getString("start_tab_v1", null))
    }

    /** Holds [from], then drags it to [to] (in root coordinates) and lets go. */
    private fun holdAndDrag(from: SemanticsNodeInteraction, to: Offset) {
        val start = from.fetchSemanticsNode().boundsInRoot
        from.performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            val target = to - start.topLeft
            (1..8).forEach { step -> moveTo(center + (target - center) * (step / 8f)) }
            up()
        }
        compose.waitForIdle()
    }

    private fun centerOf(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().boundsInRoot.center

    @Test
    fun anAppDraggedFromMoreOntoAFullBarTakesThatSlot() {
        launch()
        tapTab("More")
        compose.waitForIdle()
        holdAndDrag(compose.onNodeWithText("Maps"), centerOf(compose.onNodeWithContentDescription("AI")))
        assertEquals(listOf("DAY", BarLayout.pluginId("Maps"), "RECORD", "PROMPTER"), app.settingsStore.settings.value.barApps)
        // AI went to More, Maps left it.
        shows("AI")
        compose.onNodeWithContentDescription("Maps").assertExists()
        snapshot("more-after-drag")
    }

    @Test
    fun anAppDraggedOffTheBarGoesToMore() {
        launch()
        tapTab("More")
        compose.waitForIdle()
        holdAndDrag(compose.onNodeWithContentDescription("Record"), centerOf(compose.onNodeWithText("Spotify")))
        assertEquals(listOf("DAY", "AI", "PROMPTER"), app.settingsStore.settings.value.barApps)
        shows("Record")
    }

    @Test
    fun anAppDraggedAlongTheBarMoves() {
        launch()
        tapTab("More")
        compose.waitForIdle()
        holdAndDrag(compose.onNodeWithContentDescription("Prompter"), centerOf(compose.onNodeWithContentDescription("My day")))
        assertEquals(listOf("PROMPTER", "DAY", "AI", "RECORD"), app.settingsStore.settings.value.barApps)
    }

    @Test
    fun theBarOnlyRearrangesWhileMoreIsOpen() {
        launch()
        holdAndDrag(compose.onNodeWithContentDescription("Record"), Offset(200f, 300f))
        assertEquals(BarLayout.DEFAULT, app.settingsStore.settings.value.barApps)
    }

    @Test
    fun theDeviceTabHoldsTheGlassesSettings_andSettingsNoLongerRepeatsThem() {
        compose.mainClock.autoAdvance = false
        launch()
        settle()
        listOf("QUICK LAUNCH", "STATUS AREA", "COMPONENT AREA", "DISPLAY").forEach(::shows)
        snapshot("device")
        compose.mainClock.autoAdvance = true
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Glasses").performScrollTo().performClick()
        compose.waitForIdle()
        listOf("QUICK LAUNCH", "COMPONENT AREA", "Image height").forEach { text ->
            assertEquals(text, 0, compose.onAllNodesWithText(text).fetchSemanticsNodes().size)
        }
        shows("Wear detection")
    }

    @Test
    fun calendarEventsCoverTheComingWeek_evenWhereTheOld48HoursWasSaved() {
        // Every save wrote the old default, 48, though nothing could change it; it isn't read any more.
        app.getSharedPreferences("openmemo_settings_v1", Context.MODE_PRIVATE).edit().putInt("cal_lookahead_hrs", 48).commit()
        assertEquals(168, SettingsStore(app).settings.value.calendarLookaheadHours)
    }
}
