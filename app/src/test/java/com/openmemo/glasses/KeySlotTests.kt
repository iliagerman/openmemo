package com.openmemo.glasses

import com.openmemo.glasses.data.AiBrain
import com.openmemo.glasses.data.KeySlot
import com.openmemo.glasses.data.SpeechProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Same key as…": which saved keys a key field offers. */
class KeySlotTests {
    @Test fun offersOtherSavedKeysOnceEach() {
        val keys = mapOf(
            KeySlot.AI_SERVICE to "shared", KeySlot.SPEECH_SERVER to "shared",
            KeySlot.CLAUDE to "sk-ant", KeySlot.GEMINI to ""
        )
        // The same key in two places is offered once, under the first; empty slots aren't offered.
        assertEquals(listOf(KeySlot.AI_SERVICE, KeySlot.CLAUDE), KeySlot.reusable(KeySlot.AGENT_SERVER, keys))
    }

    @Test fun neverOffersItsOwnKey() {
        val keys = mapOf(KeySlot.AGENT_SERVER to "shared", KeySlot.SPEECH_SERVER to "shared", KeySlot.CLAUDE to "sk-ant")
        assertEquals(listOf(KeySlot.CLAUDE), KeySlot.reusable(KeySlot.AGENT_SERVER, keys))
        assertEquals(emptyList<KeySlot>(), KeySlot.reusable(KeySlot.CLAUDE, mapOf(KeySlot.CLAUDE to "sk-ant")))
    }

    @Test fun everyAgentAndKeyedSpeechProviderHasASlot() {
        AiBrain.entries.forEach { assertEquals(it, KeySlot.of(it).brain) }
        listOf(SpeechProvider.OPENAI, SpeechProvider.ELEVENLABS, SpeechProvider.CUSTOM).forEach { assertEquals(it, KeySlot.of(it)!!.speech) }
        assertNull(KeySlot.of(SpeechProvider.PHONE))
    }

    @Test fun theVoiceServerCanReuseTheSpeechServersKey() {
        val keys = mapOf(KeySlot.SPEECH_SERVER to "shared", KeySlot.VOICE_SERVER to "")
        assertEquals(listOf(KeySlot.SPEECH_SERVER), KeySlot.reusable(KeySlot.VOICE_SERVER, keys))
        assertEquals(listOf(KeySlot.VOICE_SERVER), KeySlot.reusable(KeySlot.AGENT_SERVER, mapOf(KeySlot.VOICE_SERVER to "tts")))
    }
}
