package com.openmemo.glasses

import com.openmemo.glasses.media.Reading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Reading an article aloud: what's spoken in which pieces, and in which language. */
class ReadingTests {
    @Test
    fun readsTheTitleThenEachParagraph() {
        assertEquals(listOf("Title", "One.", "Two."), Reading.chunks("Title", "One.\n\n  Two.  ", 4000))
    }

    @Test
    fun aTitleRepeatedAsTheFirstLineIsReadOnce() {
        assertEquals(listOf("Title", "Body."), Reading.chunks("Title", "Title\nBody.", 4000))
    }

    @Test
    fun aLongParagraphIsCutAtSentenceEnds() {
        val chunks = Reading.chunks("T", "First one. Second one. Third one.", 22)
        assertEquals(listOf("T", "First one. Second one.", "Third one."), chunks)
    }

    @Test
    fun aSentenceLongerThanTheLimitIsCutAnyway() {
        val chunks = Reading.chunks("T", "x".repeat(25), 10)
        assertTrue(chunks.drop(1).all { it.length <= 10 })
        assertEquals(25, chunks.drop(1).sumOf { it.length })
    }

    @Test
    fun hebrewTextIsReadInHebrew() {
        assertEquals("he", Reading.locale("שלום עולם").language)
        assertEquals(Locale.getDefault(), Reading.locale("Hello"))
    }

    @Test
    fun findsTheSentenceBeingSpoken() {
        val text = "First one. Second one! Third… Last"
        assertEquals("First one.", Reading.sentenceAt(text, 0))
        assertEquals("First one.", Reading.sentenceAt(text, 6))
        assertEquals("Second one!", Reading.sentenceAt(text, 11))
        assertEquals("Third…", Reading.sentenceAt(text, 24))
        assertEquals("Last", Reading.sentenceAt(text, 31))
    }
}
