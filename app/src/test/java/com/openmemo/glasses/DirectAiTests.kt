package com.openmemo.glasses

import com.openmemo.glasses.ai.ChatTurn
import com.openmemo.glasses.ai.DirectAi
import okhttp3.Request
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** Settings → Agent Settings: the in-app agents (Claude, Gemini, an OpenAI-compatible server). */
class DirectAiTests {
    private val turns = listOf(ChatTurn(true, "weather?"), ChatTurn(false, "Sunny."), ChatTurn(true, "and tomorrow?"))

    private fun Request.json(): JSONObject = JSONObject(Buffer().also { body!!.writeTo(it) }.readUtf8())

    @Test fun chatCompletionsAddressFromABaseUrl() {
        assertEquals("https://gufo.example/v1/chat/completions", DirectAi.chatCompletionsUrl("https://gufo.example/v1"))
        assertEquals("https://gufo.example/v1/chat/completions", DirectAi.chatCompletionsUrl(" https://gufo.example/v1/ "))
        assertEquals("http://10.0.0.2:8081/v1/chat/completions", DirectAi.chatCompletionsUrl("http://10.0.0.2:8081/v1/chat/completions"))
    }

    @Test fun openAiRequestCarriesSystemPromptHistoryKeyAndReasoning() {
        val request = DirectAi.openAiRequest("https://gufo.example/v1", "k1", "flash-next", "none", "SYS", turns)
        assertEquals("https://gufo.example/v1/chat/completions", request.url.toString())
        assertEquals("Bearer k1", request.header("Authorization"))
        val body = request.json()
        assertEquals("flash-next", body.getString("model"))
        assertEquals("none", body.getString("reasoning_effort"))
        assertFalse(body.getBoolean("stream"))
        val messages = body.getJSONArray("messages")
        assertEquals(4, messages.length())
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        assertEquals("SYS", messages.getJSONObject(0).getString("content"))
        assertEquals("assistant", messages.getJSONObject(2).getString("role"))
        assertEquals("and tomorrow?", messages.getJSONObject(3).getString("content"))
    }

    @Test fun openAiRequestWithoutKeyOrReasoningSendsNeither() {
        val request = DirectAi.openAiRequest("http://localhost:8080/v1", "", "m", " ", "SYS", turns)
        assertNull(request.header("Authorization"))
        assertFalse(request.json().has("reasoning_effort"))
    }

    @Test fun claudeRequestUsesTheMessagesApi() {
        val request = DirectAi.claudeRequest("ck", "claude-haiku-5-5", "SYS", turns)
        assertEquals("https://api.anthropic.com/v1/messages", request.url.toString())
        assertEquals("ck", request.header("x-api-key"))
        assertEquals(DirectAi.ANTHROPIC_VERSION, request.header("anthropic-version"))
        val body = request.json()
        assertEquals("SYS", body.getString("system"))
        assertEquals(3, body.getJSONArray("messages").length())
        assertTrue(body.getInt("max_tokens") > 0)
    }

    @Test fun geminiKeyStaysOutOfTheAddress() {
        val request = DirectAi.geminiRequest("gk", "gemini-x", "SYS", turns)
        assertFalse(request.url.toString().contains("gk"))
        assertEquals("gk", request.header("x-goog-api-key"))
        assertEquals("model", request.json().getJSONArray("contents").getJSONObject(1).getString("role"))
    }

    @Test fun answersAreReadFromEachProvidersReply() {
        assertEquals("Hi there", DirectAi.textOfOpenAi(JSONObject("""{"choices":[{"message":{"role":"assistant","content":"<think>hmm\nok</think>Hi there"}}]}""")).trim())
        assertEquals("", DirectAi.textOfOpenAi(JSONObject("""{"choices":[{"message":{"role":"assistant","content":null}}]}""")))
        assertEquals("AB", DirectAi.textOfClaude(JSONObject("""{"content":[{"type":"text","text":"A"},{"type":"tool_use"},{"type":"text","text":"B"}]}""")))
        assertEquals("Yes", DirectAi.textOfGemini(JSONObject("""{"candidates":[{"content":{"parts":[{"text":"pondering","thought":true},{"text":"Yes"}]}}]}""")))
    }

    @Test fun errorsSayWhatTheProviderSaid() {
        fun message(code: Int, body: String) = try {
            DirectAi.parseResponse(code, body, "Claude"); fail(); ""
        } catch (e: IOException) { e.message.orEmpty() }
        assertEquals("Claude HTTP 401: invalid x-api-key", message(401, """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}"""))
        assertEquals("Claude HTTP 403: Forbidden: Invalid API key", message(403, "Forbidden: Invalid API key\n"))
        assertEquals("Claude HTTP 500", message(500, ""))
        assertEquals("ok", DirectAi.parseResponse(200, """{"id":"ok"}""", "Claude").getString("id"))
    }

    @Test fun systemPromptNamesTheAnswerLanguageAndTime() {
        val prompt = DirectAi.systemPrompt("es-MX", 0L)
        assertTrue(prompt, prompt.contains("Answer in Spanish"))
        assertTrue(prompt, prompt.contains("1970") || prompt.contains("1969"))
    }
}
