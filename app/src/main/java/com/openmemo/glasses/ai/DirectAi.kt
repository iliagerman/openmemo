package com.openmemo.glasses.ai

import com.openmemo.glasses.data.AiBrain
import com.openmemo.glasses.data.AppLanguage
import com.openmemo.glasses.data.SecretStore
import com.openmemo.glasses.data.SettingsStore
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One turn of the conversation kept for context. [fromUser] false = the assistant's answer. */
data class ChatTurn(val fromUser: Boolean, val text: String)

/**
 * An agent asked straight from the phone, with no OpenMemo service in between: Claude, Gemini or any server
 * with an OpenAI-compatible `/v1/chat/completions` (gufo, llama.cpp, vLLM, Ollama, OpenAI itself). Only the
 * question and the short conversation before it leave the phone, and only to the chosen provider.
 *
 * Adapted from Alebuen's in-app Claude and Gemini (github.com/alebuen/openmemo, branch ab-upgrade).
 */
class DirectAi(
    private val settingsStore: SettingsStore,
    private val secretStore: SecretStore,
    private val http: OkHttpClient = defaultHttp()
) {
    /** The last few turns, so "and tomorrow?" makes sense. Forgotten after [FORGET_AFTER_MS] without a question. */
    private val history = ArrayDeque<ChatTurn>()
    private var lastTurnAtMs = 0L

    fun brain(): AiBrain = settingsStore.settings.value.aiBrain

    /** Why the chosen agent can't be asked yet, or null when it can. */
    fun notReadyReason(): String? {
        val s = settingsStore.settings.value
        return when (s.aiBrain) {
            AiBrain.SERVICE -> "The AI service answers, not an in-app agent"
            AiBrain.OPENAI -> when {
                s.openAiUrl.isBlank() -> "Add the server address in Settings → Agent Settings"
                s.openAiModel.isBlank() -> "Add the model name in Settings → Agent Settings"
                else -> null // a local server may need no key
            }
            AiBrain.CLAUDE, AiBrain.GEMINI ->
                if (secretStore.llmApiKey(s.aiBrain).isEmpty()) "Add your ${s.aiBrain.shortName} API key in Settings → Agent Settings" else null
        }
    }

    /** Asks the chosen agent and returns its answer. Cancelling the coroutine cancels the request. */
    suspend fun ask(question: String): String {
        val s = settingsStore.settings.value
        notReadyReason()?.let { throw IOException(it) }
        val now = System.currentTimeMillis()
        // Only the history is guarded: a slow request must not make the next question wait behind it.
        val turns = synchronized(history) {
            if (now - lastTurnAtMs > FORGET_AFTER_MS) history.clear()
            history.toList() + ChatTurn(true, question)
        }
        val system = systemPrompt(s.aiAnswerLanguage, now)
        val key = secretStore.llmApiKey(s.aiBrain)
        val request = when (s.aiBrain) {
            AiBrain.CLAUDE -> claudeRequest(key, s.claudeModel.trim(), system, turns)
            AiBrain.GEMINI -> geminiRequest(key, s.geminiModel.trim(), system, turns)
            AiBrain.OPENAI -> openAiRequest(s.openAiUrl, key, s.openAiModel.trim(), s.openAiReasoningEffort, system, turns)
            AiBrain.SERVICE -> throw IOException("The AI service answers this, not an in-app agent")
        }
        val res = execute(request, s.aiBrain.shortName)
        val answer = when (s.aiBrain) {
            AiBrain.CLAUDE -> textOfClaude(res)
            AiBrain.GEMINI -> textOfGemini(res)
            else -> textOfOpenAi(res)
        }.trim()
        if (answer.isEmpty()) throw IOException("${s.aiBrain.shortName} returned an empty answer")
        synchronized(history) {
            history.addLast(ChatTurn(true, question))
            history.addLast(ChatTurn(false, answer))
            while (history.size > MAX_TURNS) history.removeFirst()
            lastTurnAtMs = now
        }
        return answer
    }

    fun forget() = synchronized(history) { history.clear() }

    private suspend fun execute(request: Request, who: String): JSONObject = suspendCancellableCoroutine { cont ->
        val call = http.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isCancelled) cont.resumeWithException(IOException("$who: ${e.message ?: "no connection"}", e))
            }

            override fun onResponse(call: Call, response: Response) {
                val parsed = runCatching { response.use { parseResponse(it.code, it.body?.string().orEmpty(), who) } }
                parsed.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
            }
        })
    }

    companion object {
        const val ANTHROPIC_VERSION = "2023-06-01"
        private const val MAX_OUTPUT_TOKENS = 1024
        /** Six questions and their answers, as the openmemo-bridge sent. */
        const val MAX_TURNS = 12
        /** Thirty minutes without a question starts a new conversation. */
        const val FORGET_AFTER_MS = 30 * 60_000L
        private val JSON = "application/json".toMediaType()

        private fun defaultHttp() = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            // A model on the user's own computer may be slow to start; past this nobody is still looking at the lens.
            .callTimeout(120, TimeUnit.SECONDS)
            .build()

        fun systemPrompt(languageTag: String, nowMs: Long): String {
            val code = languageTag.substringBefore('-')
            val language = AppLanguage.entries.firstOrNull { it.languageCode == code }?.label ?: languageTag
            val now = SimpleDateFormat("EEEE yyyy-MM-dd HH:mm", Locale.US).format(Date(nowMs))
            return "You are a voice assistant on smart glasses. The user spoke to you and the phone transcribed it, " +
                "so expect transcription mistakes and guess what was meant. Your answer appears on a small lens of " +
                "about five lines of 36 characters: answer in one to three short sentences, with no markdown, tables, " +
                "emoji or preamble. Use short lines or a few '- ' items when listing. Answer in $language unless the " +
                "user asks for another language. You cannot control the phone or send anything yourself. " +
                "The current local time is $now."
        }

        fun claudeRequest(key: String, model: String, system: String, turns: List<ChatTurn>): Request {
            val messages = JSONArray()
            turns.forEach { messages.put(JSONObject().put("role", if (it.fromUser) "user" else "assistant").put("content", it.text)) }
            val body = JSONObject().put("model", model).put("max_tokens", MAX_OUTPUT_TOKENS).put("system", system).put("messages", messages)
            return Request.Builder().url("https://api.anthropic.com/v1/messages")
                .header("x-api-key", key)
                .header("anthropic-version", ANTHROPIC_VERSION)
                .post(body.toString().toRequestBody(JSON))
                .build()
        }

        fun geminiRequest(key: String, model: String, system: String, turns: List<ChatTurn>): Request {
            val contents = JSONArray()
            turns.forEach {
                contents.put(JSONObject().put("role", if (it.fromUser) "user" else "model").put("parts", JSONArray().put(JSONObject().put("text", it.text))))
            }
            val body = JSONObject()
                .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)
                .put("generationConfig", JSONObject().put("maxOutputTokens", MAX_OUTPUT_TOKENS))
            // The key goes in a header, never in the address, so it can't end up in logs of the request line.
            return Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                .header("x-goog-api-key", key)
                .post(body.toString().toRequestBody(JSON))
                .build()
        }

        /**
         * A Chat Completions request. [reasoningEffort] blank leaves thinking to the server; "none" turns it off
         * on servers that accept that (gufo, llama.cpp), which the lens needs to answer quickly.
         */
        fun openAiRequest(baseUrl: String, key: String, model: String, reasoningEffort: String, system: String, turns: List<ChatTurn>): Request {
            val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
            turns.forEach { messages.put(JSONObject().put("role", if (it.fromUser) "user" else "assistant").put("content", it.text)) }
            val body = JSONObject().put("model", model).put("messages", messages).put("max_tokens", MAX_OUTPUT_TOKENS).put("stream", false)
            if (reasoningEffort.isNotBlank()) body.put("reasoning_effort", reasoningEffort.trim())
            return Request.Builder().url(chatCompletionsUrl(baseUrl))
                .apply { if (key.isNotEmpty()) header("Authorization", "Bearer $key") }
                .post(body.toString().toRequestBody(JSON))
                .build()
        }

        /** `https://host/v1` (or the full `…/chat/completions` address) → the Chat Completions address. */
        fun chatCompletionsUrl(baseUrl: String): String {
            val base = baseUrl.trim().trimEnd('/')
            return if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        }

        /** The JSON of a successful reply, or an [IOException] that says what the provider said went wrong. */
        fun parseResponse(code: Int, body: String, who: String): JSONObject {
            if (code !in 200..299) {
                val reason = runCatching {
                    val error = JSONObject(body).get("error")
                    if (error is JSONObject) error.getString("message") else error.toString()
                }.getOrNull() ?: body.trim().take(140).takeIf { it.isNotEmpty() }
                throw IOException("$who HTTP $code" + (reason?.let { ": ${it.take(140)}" } ?: ""))
            }
            return runCatching { JSONObject(body) }.getOrElse { throw IOException("$who sent a reply that isn't JSON") }
        }

        /** Text of a Claude Messages reply: the `text` of every content block of type text. */
        fun textOfClaude(res: JSONObject): String {
            val content = res.optJSONArray("content") ?: return ""
            val out = StringBuilder()
            for (i in 0 until content.length()) {
                val block = content.optJSONObject(i) ?: continue
                if (block.optString("type") == "text") out.append(block.optString("text"))
            }
            return out.toString()
        }

        /** Text of a Gemini generateContent reply: the text parts of the first candidate. */
        fun textOfGemini(res: JSONObject): String {
            val parts = res.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
            val out = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (!part.optBoolean("thought")) out.append(part.optString("text"))
            }
            return out.toString()
        }

        /** Text of a Chat Completions reply, without the `<think>…</think>` some local models put before it. */
        fun textOfOpenAi(res: JSONObject): String {
            val message = res.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message") ?: return ""
            val content = if (message.isNull("content")) "" else message.optString("content")
            return content.replace(Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL), "")
        }
    }
}
