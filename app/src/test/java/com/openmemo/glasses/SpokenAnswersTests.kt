package com.openmemo.glasses

import com.openmemo.glasses.ai.SpokenAnswers
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Answers read aloud by an OpenAI-compatible speech server (issue #8). */
class SpokenAnswersTests {
    @Test fun findsTheSpeechEndpointFromAnyUsualAddress() {
        assertEquals("https://h/v1/audio/speech", SpokenAnswers.speechUrl("https://h"))
        assertEquals("https://h/v1/audio/speech", SpokenAnswers.speechUrl(" https://h/ "))
        assertEquals("https://h/v1/audio/speech", SpokenAnswers.speechUrl("https://h/v1"))
        assertEquals("https://h/v1/audio/speech", SpokenAnswers.speechUrl("https://h/v1/audio/speech"))
    }

    @Test fun asksForTheModelAndVoiceChosen() {
        val request = SpokenAnswers.speechRequest("https://h/v1", " sk-1 ", "kokoro", "af_heart", "Hi there")
        assertEquals("POST", request.method)
        assertEquals("Bearer sk-1", request.header("Authorization"))
        val body = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
        assertEquals("kokoro", body.getString("model"))
        assertEquals("af_heart", body.getString("voice"))
        assertEquals("Hi there", body.getString("input"))
        assertEquals("mp3", body.getString("response_format"))
    }

    @Test fun blankModelAndVoiceFallBackAndNoKeyMeansNoAuth() {
        val request = SpokenAnswers.speechRequest("https://h", "", " ", "", "Hi")
        assertNull(request.header("Authorization"))
        val body = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
        assertEquals(SpokenAnswers.DEFAULT_MODEL, body.getString("model"))
        assertEquals(SpokenAnswers.DEFAULT_VOICE, body.getString("voice"))
    }

    @Test fun errorsSayWhy() {
        assertEquals(
            "Speech server HTTP 401: Bad key",
            SpokenAnswers.errorMessage(401, """{"error":{"message":"Bad key"}}""")
        )
        assertEquals("Speech server HTTP 400: Unknown voice", SpokenAnswers.errorMessage(400, """{"detail":"Unknown voice"}"""))
        assertEquals("Speech server HTTP 502: Bad Gateway", SpokenAnswers.errorMessage(502, "Bad Gateway\n"))
        assertEquals("Speech server HTTP 500", SpokenAnswers.errorMessage(500, ""))
    }

    @Test fun theTestSentenceIsInTheAnswerLanguage() {
        assertEquals("Hola, así sonarán las respuestas.", SpokenAnswers.sample("es-MX"))
        assertFalse(SpokenAnswers.sample("he-IL").contains("Hello"))
        assertEquals("Hello, this is how answers will sound.", SpokenAnswers.sample("en-US"))
    }

    @Test fun findsTheVoicesListNextToTheSpeechEndpoint() {
        assertEquals("https://h/v1/audio/voices", SpokenAnswers.voicesUrl("https://h"))
        assertEquals("https://h/v1/audio/voices", SpokenAnswers.voicesUrl("https://h/v1/"))
        assertEquals("https://h/v1/audio/voices", SpokenAnswers.voicesUrl("https://h/v1/audio/speech"))
    }

    @Test fun readsTheVoiceListsServersSend() {
        // Kokoro
        assertEquals(listOf("af_heart", "am_adam"), SpokenAnswers.parseVoices("""{"voices":["af_heart","am_adam"]}"""))
        // Kokoro with names, as the speech server in use answers
        assertEquals(
            listOf("af_heart", "am_adam"),
            SpokenAnswers.parseVoices("""{"voices":[{"id":"af_heart","name":"af_heart"},{"id":"am_adam","name":"am_adam"}]}""")
        )
        // Lists of objects, under "data" or bare
        assertEquals(listOf("alloy", "nova"), SpokenAnswers.parseVoices("""{"data":[{"id":"alloy"},{"voice_id":"nova"}]}"""))
        assertEquals(listOf("Ana", "Ben"), SpokenAnswers.parseVoices("""[{"name":"Ana"}, "Ben", "Ben", " "]"""))
        // Anything else: no list, so the field stays a plain text field
        assertEquals(emptyList<String>(), SpokenAnswers.parseVoices("""{"error":{"message":"Not found"}}"""))
        assertEquals(emptyList<String>(), SpokenAnswers.parseVoices("Not Found"))
    }
}
