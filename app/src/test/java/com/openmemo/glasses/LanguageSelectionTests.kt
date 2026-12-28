package com.openmemo.glasses

import com.openmemo.glasses.data.AppLanguage
import com.openmemo.glasses.data.AppSettings
import com.openmemo.glasses.data.QuickReplies
import com.openmemo.glasses.data.TeleprompterScript
import com.openmemo.glasses.data.demoTeleprompterScript
import com.openmemo.glasses.data.scriptsForLanguage
import com.openmemo.glasses.data.withAppLanguage
import com.openmemo.glasses.protocol.FirmwareLanguages
import com.openmemo.glasses.protocol.HebrewGlyphEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Settings → System Language: the app's language (English, Hebrew or Spanish) and what follows it. */
class LanguageSelectionTests {

    @Test fun everyLanguageCarriesTheCodesItsConsumersNeed() {
        for (language in AppLanguage.entries) {
            assertTrue(language.name, language.languageCode in setOf("en", "he", "es"))
            // Recognizers and the AI service's `lang` take a BCP-47 tag; whisper and cloud STT take the ISO code.
            assertTrue(language.speechTag, language.speechTag.matches(Regex("^[a-z]{2}-[A-Z]{2}$")))
            assertEquals(language.languageCode, language.speechTag.substringBefore('-'))
            assertEquals(language.languageCode, language.sttCode)
            assertFalse(language.name, language.speechTag in setOf(AppSettings.MIXED_SPEECH, AppSettings.DETECT_LANGUAGE))
        }
        assertEquals(listOf("en-US", "he-IL", "es-MX"), AppSettings.speechTags)
        assertTrue(AppSettings.SPEECH_TAGS.containsAll(AppSettings.speechTags))
        assertTrue(AppSettings.TRANSCRIPTION_CODES.containsAll(AppLanguage.entries.map { it.sttCode }))
    }

    @Test fun thePhonesLanguagePicksTheStartingPoint() {
        assertEquals(AppLanguage.HEBREW, AppLanguage.fromDevice(Locale("iw")))
        assertEquals(AppLanguage.HEBREW, AppLanguage.fromDevice(Locale("he")))
        assertEquals(AppLanguage.SPANISH, AppLanguage.fromDevice(Locale("es", "MX")))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromDevice(Locale("fr")))
    }

    /** An install made before the app had a language keeps the language its speech setting was already using. */
    @Test fun anExistingInstallIsReadOutOfTheSettingsItAlreadyHad() {
        assertEquals(AppLanguage.HEBREW, AppLanguage.fromStored("he-IL", "he"))
        assertEquals(AppLanguage.SPANISH, AppLanguage.fromStored(null, "es"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromStored("en-US", null))
        // "auto" says nothing about the language, and a fresh install has nothing stored at all.
        assertNull(AppLanguage.fromStored(AppSettings.MIXED_SPEECH, AppSettings.DETECT_LANGUAGE))
        assertNull(AppLanguage.fromStored(null, null))
    }

    /** Each language has its own picker: choosing the app's leaves listening and recordings where they were. */
    @Test fun theAppLanguageLeavesListeningAndRecordingsAlone() {
        val start = AppSettings().copy(aiLanguage = "he-IL", transcriptionLanguage = "en")
        val spanish = start.withAppLanguage(AppLanguage.SPANISH)
        assertEquals(AppLanguage.SPANISH, spanish.appLanguage)
        assertEquals("he-IL", spanish.aiLanguage)
        assertEquals("en", spanish.transcriptionLanguage)
        assertEquals("he-IL", spanish.aiAnswerLanguage)
    }

    /** While listening is Mixed, answers are in the app's language; otherwise in the speech language. */
    @Test fun mixedListeningAnswersInTheAppsLanguage() {
        val mixed = AppSettings().copy(aiLanguage = AppSettings.MIXED_SPEECH)
        val hebrew = mixed.copy(appLanguage = AppLanguage.HEBREW)
        assertEquals("he-IL", hebrew.aiAnswerLanguage)
        // The recognizer is offered the app's language first, then the others.
        assertEquals(listOf("he-IL", "en-US", "es-MX"), hebrew.mixedSpeechTags)
        assertEquals(listOf("en-US", "he-IL", "es-MX"), mixed.copy(appLanguage = AppLanguage.ENGLISH).mixedSpeechTags)
        assertEquals("es-MX", hebrew.copy(aiLanguage = "es-MX").aiAnswerLanguage)
    }

    @Test fun quickRepliesStartInEnglishPlusTheChosenLanguage() {
        val hebrew = QuickReplies.defaults(AppLanguage.HEBREW)
        assertEquals(12, hebrew.size)
        assertEquals("On my way!", hebrew.first())
        assertTrue(hebrew.contains("אני בדרך!"))
        assertFalse(hebrew.any { it.contains("junta") })
        val spanish = QuickReplies.defaults(AppLanguage.SPANISH)
        assertEquals(12, spanish.size)
        assertTrue(spanish.contains("¡Voy para allá!"))
        assertFalse(spanish.any { it.contains("אני") })
        assertEquals(6, QuickReplies.defaults(AppLanguage.ENGLISH).size)
    }

    @Test fun theScriptsLibraryStartsWithAnExampleInTheChosenLanguage() {
        assertEquals("demo_en", demoTeleprompterScript(AppLanguage.ENGLISH).id)
        assertEquals("demo_he", demoTeleprompterScript(AppLanguage.HEBREW).id)
        assertEquals("demo_es", demoTeleprompterScript(AppLanguage.SPANISH).id)
        assertTrue(HebrewGlyphEngine.containsHebrew(demoTeleprompterScript(AppLanguage.HEBREW).content))
        assertTrue(demoTeleprompterScript(AppLanguage.SPANISH).content.contains("Bienvenidos"))
        assertTrue(demoTeleprompterScript(AppLanguage.SPANISH).content.any { it.code in 0x00C0..0x00FF })
    }

    /** The lens preload is the language's own letters: none for ASCII, the alef-beit for Hebrew, accents for Spanish. */
    @Test fun theGlyphPackFollowsTheLanguage() {
        assertTrue(HebrewGlyphEngine.coreCodepoints(AppLanguage.ENGLISH).isEmpty())
        assertEquals(HebrewGlyphEngine.HEBREW_CORE_CODEPOINTS, HebrewGlyphEngine.coreCodepoints(AppLanguage.HEBREW))
        val spanish = HebrewGlyphEngine.coreCodepoints(AppLanguage.SPANISH)
        assertTrue(spanish.containsAll("ÁÉÍÓÚÑÜáéíóúñü¿¡".toList().map { it.code }))
        assertTrue(spanish.none { it < 0x80 })
        assertEquals(HebrewGlyphEngine.SPANISH_CORE_CODEPOINTS, spanish)
    }

    /** The glasses' menu languages, as the official MemoMind app lists them. */
    @Test fun theFirmwareMenuLanguagesAreTheOnesMemoMindShows() {
        assertEquals(11, FirmwareLanguages.LIST.size)
        assertEquals("简体中文 (Simplified Chinese)", FirmwareLanguages.LIST.first().label)
        assertEquals("Português (Portuguese)", FirmwareLanguages.LIST.last().label)
        assertEquals(FirmwareLanguages.LIST.size, FirmwareLanguages.LIST.map { it.label }.distinct().size)
        // The firmware has no Hebrew menu: everything Hebrew does happens on the phone.
        assertTrue(FirmwareLanguages.LIST.none { language -> language.nativeLabel.any { it in 'א'..'ת' } })
    }

    /** Untouched quick replies follow the picker; edited ones are the user's. */
    @Test fun quickRepliesFollowThePickerUntilEdited() {
        val english = AppSettings().copy(quickReplies = QuickReplies.defaults(AppLanguage.ENGLISH))
        assertEquals(QuickReplies.defaults(AppLanguage.SPANISH), english.withAppLanguage(AppLanguage.SPANISH).quickReplies)
        // Hebrew defaults (the old English + Hebrew list an older install may have stored) follow too.
        val hebrew = english.withAppLanguage(AppLanguage.HEBREW)
        assertEquals(QuickReplies.defaults(AppLanguage.HEBREW), hebrew.quickReplies)
        assertEquals(QuickReplies.defaults(AppLanguage.SPANISH), hebrew.withAppLanguage(AppLanguage.SPANISH).quickReplies)
        val edited = english.copy(quickReplies = listOf("Running late"))
        assertEquals(listOf("Running late"), edited.withAppLanguage(AppLanguage.SPANISH).quickReplies)
    }

    /** The untouched example script follows the picker; a library with anything of the user's in it is kept. */
    @Test fun theExampleScriptFollowsThePickerUntilTheLibraryIsEdited() {
        val english = listOf(demoTeleprompterScript(AppLanguage.ENGLISH))
        assertEquals(listOf(demoTeleprompterScript(AppLanguage.HEBREW)), scriptsForLanguage(english, AppLanguage.HEBREW))
        val mine = english + TeleprompterScript("mine", "Talk", "Hello")
        assertEquals(mine, scriptsForLanguage(mine, AppLanguage.SPANISH))
        val renamed = listOf(demoTeleprompterScript(AppLanguage.ENGLISH).copy(title = "My pitch"))
        assertEquals(renamed, scriptsForLanguage(renamed, AppLanguage.SPANISH))
    }
}
