package com.openmemo.glasses.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.data.AppLanguage
import com.openmemo.glasses.data.AppSettings
import com.openmemo.glasses.data.withAppLanguage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings → System Language: a picker per language setting, each listing only what that setting supports. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ShadowEncryptedPreferences::class, ShadowMasterKeyBuilder::class],
    instrumentedPackages = ["androidx.security.crypto"])
class LanguageSettingsUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun picker(title: String) = compose.onNode(hasText(title) and hasClickAction())

    /** An option of the open picker, by its label. */
    private fun option(label: String) = compose.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(isDialog()))


    @Test fun eachPickerSetsOnlyItsOwnLanguage() {
        val app = ApplicationProvider.getApplicationContext<OpenMemoApp>()
        app.settingsStore.update { it.withAppLanguage(AppLanguage.ENGLISH).copy(aiLanguage = "en-US", transcriptionLanguage = "en") }
        compose.setContent { OpenMemoTheme { SettingsPageScreen(app, SettingsPage.LANGUAGE, {}, {}) } }

        // The glasses' menu needs the glasses; in a test nothing is connected.
        picker("👓 Glasses").assertDoesNotExist()
        compose.onNodeWithText("Connect the glasses to change").assertExists()
        compose.onNodeWithText("Visual RTL shaping").assertDoesNotExist()

        // The app offers its three languages and nothing else.
        picker("📱 App").performClick()
        option("עברית (Hebrew)").assertExists()
        option("日本語 (Japanese)").assertDoesNotExist()
        option("Mixed").assertDoesNotExist()
        option("Español (Spanish)").performClick()
        compose.runOnIdle {
            val s = app.settingsStore.settings.value
            assertEquals(AppLanguage.SPANISH, s.appLanguage)
            assertEquals("en-US", s.aiLanguage)
            assertEquals("en", s.transcriptionLanguage)
        }

        // Listening offers Mixed; answers then follow the app.
        picker("👂 Listens").performClick()
        option("Detect").assertDoesNotExist()
        option("Mixed").performClick()
        compose.runOnIdle { assertEquals(AppSettings.MIXED_SPEECH, app.settingsStore.settings.value.aiLanguage) }
        compose.onNodeWithText("Follows 📱 while 👂 is Mixed").assertExists()

        // Recordings offer Detect.
        picker("📝 Recordings").performClick()
        option("Mixed").assertDoesNotExist()
        option("Detect").performClick()
        compose.runOnIdle { assertEquals(AppSettings.DETECT_LANGUAGE, app.settingsStore.settings.value.transcriptionLanguage) }

        // Help explains each part, and hides again.
        compose.onNodeWithText("Help").performClick()
        compose.onNodeWithText("What recordings are transcribed in", substring = true).assertExists()
        compose.onNodeWithText("Hide help").performClick()
        compose.onNodeWithText("What recordings are transcribed in", substring = true).assertDoesNotExist()

        picker("📱 App").performClick()
        option("עברית (Hebrew)").performClick()
        compose.onNodeWithText("Visual RTL shaping").performScrollTo().assertExists()
    }

    @Test fun theSpeechSettingStillOffersMixedListeningOnItsOwn() {
        val app = ApplicationProvider.getApplicationContext<OpenMemoApp>()
        app.settingsStore.update { it.withAppLanguage(AppLanguage.ENGLISH) }
        compose.setContent { OpenMemoTheme { SettingsPageScreen(app, SettingsPage.AI_SERVICE, {}, {}) } }
        compose.onNodeWithText("Speech language").performScrollTo().performClick()
        compose.onNodeWithText("Mixed").performClick()
        compose.runOnIdle {
            val s = app.settingsStore.settings.value
            assertEquals(AppSettings.MIXED_SPEECH, s.aiLanguage)
            // Listening in all three, answering in the app's own language.
            assertEquals("en-US", s.aiAnswerLanguage)
        }
    }
}
