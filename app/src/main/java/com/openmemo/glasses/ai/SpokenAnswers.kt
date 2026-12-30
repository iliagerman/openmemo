package com.openmemo.glasses.ai

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.openmemo.glasses.data.AnswerVoice
import com.openmemo.glasses.data.AppLanguage
import com.openmemo.glasses.data.SecretStore
import com.openmemo.glasses.data.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Makes the voice for an in-app agent's answer (Settings → Agent Settings → Voice): the phone's own
 * text-to-speech ([PhoneVoice]) or an OpenAI-compatible speech server (`POST /v1/audio/speech`).
 * [ReplyPlayer] plays it through the phone's media output, which is the glasses' speakers when they are connected.
 */
class SpokenAnswers(
    private val context: Context,
    private val settingsStore: SettingsStore,
    private val secretStore: SecretStore,
    private val http: OkHttpClient = defaultHttp()
) {
    val phone = PhoneVoice(context)

    fun voice(): AnswerVoice = settingsStore.settings.value.answerVoice

    /** Asks the speech server for [text] and saves the audio in the cache. Throws an IOException that says why. */
    suspend fun serverAudio(text: String): File = withContext(Dispatchers.IO) {
        val s = settingsStore.settings.value
        if (s.voiceServerUrl.isBlank()) throw IOException("No speech server address. Settings → Agent Settings → Voice.")
        val request = speechRequest(s.voiceServerUrl, secretStore.voiceApiKey, s.voiceServerModel, s.voiceServerVoice, text)
        val call = http.newCall(request)
        val out = File.createTempFile("answer_", ".mp3", context.cacheDir)
        try {
            call.execute().use { res ->
                if (!res.isSuccessful) {
                    val body = res.body?.string().orEmpty()
                    throw IOException(errorMessage(res.code, body))
                }
                out.outputStream().use { res.body!!.byteStream().copyTo(it) }
            }
        } catch (e: Exception) {
            out.delete()
            throw when {
                e is kotlinx.coroutines.CancellationException -> e
                e is IOException && e.message?.startsWith("Speech server") == true -> e
                else -> IOException("Speech server unreachable: ${e.message}")
            }
        }
        out
    }

    /** The language answers are spoken in: the answer language (Settings → System Language). */
    fun languageTag(): String = settingsStore.settings.value.aiAnswerLanguage

    companion object {
        const val DEFAULT_MODEL = "tts-1"
        const val DEFAULT_VOICE = "alloy"

        /** What Settings → Voice → Test says, in the answer language. */
        fun sample(languageTag: String): String = when (languageTag.substringBefore('-').lowercase()) {
            "he", "iw" -> "שלום, ככה יישמעו התשובות."
            "es" -> "Hola, así sonarán las respuestas."
            else -> "Hello, this is how answers will sound."
        }

        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(90, TimeUnit.SECONDS)
            .build()

        /** `https://host` → `https://host/v1/audio/speech`; an address that already has /v1 or the full path is kept. */
        fun speechUrl(baseUrl: String): String {
            val base = baseUrl.trim().trimEnd('/')
            return when {
                base.endsWith("/audio/speech") -> base
                base.endsWith("/v1") -> "$base/audio/speech"
                else -> "$base/v1/audio/speech"
            }
        }

        /** `https://host` → `https://host/v1/audio/voices`, like [speechUrl]. */
        fun voicesUrl(baseUrl: String): String = speechUrl(baseUrl).removeSuffix("/speech") + "/voices"

        /**
         * The voice names in a `/v1/audio/voices` answer. Not part of OpenAI's API; Kokoro answers
         * `{"voices": ["af_heart", …]}`, other servers a list of objects with an id or name. Empty when unknown.
         */
        fun parseVoices(body: String): List<String> {
            val trimmed = body.trim()
            val list = runCatching {
                if (trimmed.startsWith("[")) org.json.JSONArray(trimmed)
                else JSONObject(trimmed).let { it.optJSONArray("voices") ?: it.optJSONArray("data") }
            }.getOrNull() ?: return emptyList()
            return (0 until list.length()).mapNotNull { i ->
                when (val v = list.opt(i)) {
                    is String -> v
                    is JSONObject -> listOf("id", "voice_id", "name").firstNotNullOfOrNull { k -> v.optString(k).takeIf { it.isNotBlank() } }
                    else -> null
                }?.trim()?.takeIf { it.isNotEmpty() }
            }.distinct()
        }

        private val voicesHttp by lazy {
            OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build()
        }

        /** Asks the speech server which voices it has. Empty when it can't say (OpenAI has no such list). */
        suspend fun listVoices(baseUrl: String, key: String): List<String> = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url(voicesUrl(baseUrl)).get()
                if (key.isNotBlank()) request.header("Authorization", "Bearer ${key.trim()}")
                voicesHttp.newCall(request.build()).execute().use { res ->
                    if (res.isSuccessful) parseVoices(res.body?.string().orEmpty()) else emptyList()
                }
            }.getOrDefault(emptyList())
        }

        fun speechRequest(baseUrl: String, key: String, model: String, voice: String, text: String): Request {
            val body = JSONObject()
                .put("model", model.trim().ifEmpty { DEFAULT_MODEL })
                .put("voice", voice.trim().ifEmpty { DEFAULT_VOICE })
                .put("input", text)
                .put("response_format", "mp3")
            val builder = Request.Builder()
                .url(speechUrl(baseUrl))
                .post(body.toString().toRequestBody("application/json".toMediaType()))
            if (key.isNotBlank()) builder.header("Authorization", "Bearer ${key.trim()}")
            return builder.build()
        }

        /** "Speech server HTTP 401: Bearer token required", from an OpenAI-style error or the plain body. */
        fun errorMessage(code: Int, body: String): String {
            val detail = runCatching {
                val json = JSONObject(body)
                json.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: json.optString("detail").takeIf { it.isNotBlank() }
                    ?: json.optString("message").takeIf { it.isNotBlank() }
            }.getOrNull() ?: body.trim().take(140)
            return "Speech server HTTP $code" + if (detail.isNotBlank()) ": $detail" else ""
        }
    }
}

/**
 * Android's built-in text-to-speech, with whichever engine is installed (Google's, or SherpaTTS on phones
 * without Google). Offline and free. One answer at a time; [stop] ends the one being spoken.
 */
class PhoneVoice(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready: CompletableDeferred<Boolean>? = null

    /** Speaks [text] in [languageTag]. True when it finished, false when stopped; throws an IOException that says why. */
    suspend fun speak(text: String, languageTag: String): Boolean = withContext(Dispatchers.Main) {
        val engine = engine()
        val locale = Locale.forLanguageTag(languageTag)
        val result = engine.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            val name = AppLanguage.entries.firstOrNull { it.speechTag == languageTag }?.label ?: locale.displayName
            throw IOException("The phone's text-to-speech can't speak $name. Add that voice in Android's text-to-speech settings.")
        }
        val id = UUID.randomUUID().toString()
        suspendCancellableCoroutine { cont ->
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == id && cont.isActive) cont.resume(true)
                }
                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    if (utteranceId == id && cont.isActive) cont.resume(false)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = onError(utteranceId, TextToSpeech.ERROR)
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == id && cont.isActive) cont.resumeWithException(IOException("The phone's text-to-speech failed (error $errorCode)."))
                }
            })
            val clipped = text.take(TextToSpeech.getMaxSpeechInputLength())
            if (engine.speak(clipped, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS && cont.isActive) {
                cont.resumeWithException(IOException("The phone's text-to-speech didn't start."))
            }
            cont.invokeOnCancellation { engine.stop() }
        }
    }

    fun stop() {
        tts?.stop()
    }

    private suspend fun engine(): TextToSpeech {
        val pending = ready ?: CompletableDeferred<Boolean>().also { d ->
            ready = d
            tts = TextToSpeech(context.applicationContext) { status -> d.complete(status == TextToSpeech.SUCCESS) }
        }
        val ok = withTimeoutOrNull(INIT_TIMEOUT_MS) { pending.await() } == true
        val engine = tts
        if (!ok || engine == null) {
            tts?.shutdown()
            tts = null
            ready = null
            throw IOException("No text-to-speech engine on this phone. Install one (e.g. SherpaTTS) or pick another voice.")
        }
        engine.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA) // USAGE_ASSISTANT was inaudible on Bluetooth glasses
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        return engine
    }

    private companion object {
        const val INIT_TIMEOUT_MS = 5_000L
    }
}
