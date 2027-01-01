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
    fun piecesAreSentencesThatKnowTheirParagraph() {
        val pieces = Reading.pieces("Title", "One. Two.\nThree.", 4000)
        assertEquals(listOf("Title", "One.", "Two.", "Three."), pieces.map { it.text })
        assertEquals(listOf(0, 1, 1, 2), pieces.map { it.paragraph })
    }

    @Test
    fun previousAndNextGoToAParagraphsFirstSentence() {
        val pieces = Reading.pieces("Title", "One. Two.\nThree. Four.", 4000)
        // From "Two." (paragraph 1): next is "Three.", previous the title, staying put at either end.
        assertEquals(pieces.indexOfFirst { it.text == "Three." }, Reading.paragraphStart(pieces, 2, 1))
        assertEquals(0, Reading.paragraphStart(pieces, 2, -1))
        assertEquals(pieces.indexOfFirst { it.text == "Three." }, Reading.paragraphStart(pieces, 4, 1))
    }

    @Test
    fun aWavHeaderThatUndercountsTheSoundIsCorrected() {
        val f = java.io.File.createTempFile("speech", ".wav")
        fun le(v: Int) = java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(v).array()
        val fmt = ByteArray(16)
        // Written as if the sound were 10 bytes, with 1000 bytes of it really there.
        f.writeBytes("RIFF".toByteArray() + le(36 + 10) + "WAVE".toByteArray() + "fmt ".toByteArray() + le(16) + fmt +
            "data".toByteArray() + le(10) + ByteArray(1000))
        com.openmemo.glasses.media.Wav.fixLengths(f)
        val b = java.nio.ByteBuffer.wrap(f.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(f.length().toInt() - 8, b.getInt(4))
        assertEquals(1000, b.getInt(40))
        f.delete()
    }

    @Test
    fun aLongSentenceIsShownInLinesTheGlassesFit() {
        val sentence = "If you have a previous version of Rust installed via rustup, you can update it with one command."
        val lines = Reading.displayLines(sentence)
        assertEquals(listOf("If you have a previous version of Rust installed via rustup,", "you can update it with one command."), lines)
        assertTrue(lines.all { it.length <= Reading.LINE_MAX })
        // No pause to break at: the last space that fits.
        val plain = "Rust is a programming language empowering everyone to build reliable and efficient software"
        assertTrue(Reading.displayLines(plain).all { it.length <= Reading.LINE_MAX })
        assertEquals(plain, Reading.displayLines(plain).joinToString(" "))
        assertEquals(listOf("Short."), Reading.displayLines("Short."))
    }
}
