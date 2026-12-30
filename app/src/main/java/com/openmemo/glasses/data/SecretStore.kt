package com.openmemo.glasses.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Encrypted storage (Android Keystore) for API keys. Never log the values. */
class SecretStore(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context,
        "openmemo_secrets_v1",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var aiApiKey: String
        get() = prefs.getString(KEY_AI_API_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_AI_API_KEY, value.trim()).apply()

    /** API key for a speech-to-text provider (one per provider, so switching keeps each key). */
    fun speechApiKey(provider: SpeechProvider): String = prefs.getString("stt_key_${provider.name}", "").orEmpty()

    fun setSpeechApiKey(provider: SpeechProvider, value: String) =
        prefs.edit().putString("stt_key_${provider.name}", value.trim()).apply()

    /** API key for the agent that answers: one per provider, so switching keeps each key. SERVICE is [aiApiKey]. */
    fun llmApiKey(brain: AiBrain): String =
        if (brain == AiBrain.SERVICE) aiApiKey else prefs.getString("llm_key_${brain.name}", "").orEmpty()

    fun setLlmApiKey(brain: AiBrain, value: String) {
        if (brain == AiBrain.SERVICE) aiApiKey = value else prefs.edit().putString("llm_key_${brain.name}", value.trim()).apply()
    }

    /** API key for the speech server that reads answers aloud (Agent Settings → Voice). */
    var voiceApiKey: String
        get() = prefs.getString(KEY_VOICE_API_KEY, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_VOICE_API_KEY, value.trim()).apply()

    /** The saved key of [slot], or "" when there is none. */
    fun key(slot: KeySlot): String = when {
        slot.brain != null -> llmApiKey(slot.brain)
        slot.speech != null -> speechApiKey(slot.speech)
        else -> voiceApiKey
    }

    /** Saves the key of [from] as the key of [to] too, without it passing through the screen. */
    fun copyKey(from: KeySlot, to: KeySlot) {
        val value = key(from)
        if (value.isEmpty()) return
        when {
            to.brain != null -> setLlmApiKey(to.brain, value)
            to.speech != null -> setSpeechApiKey(to.speech, value)
            else -> voiceApiKey = value
        }
    }

    /** The other settings whose saved key [target] could reuse; see [KeySlot.reusable]. */
    fun reusableKeys(target: KeySlot): List<KeySlot> = KeySlot.reusable(target, KeySlot.entries.associateWith { key(it) })

    /** Sign-in with the user's own Google app (storage/OwnGoogleApp.kt): client secret and refresh token. */
    fun googleSecret(name: String): String = prefs.getString("google_$name", "").orEmpty()

    fun setGoogleSecret(name: String, value: String) = prefs.edit().putString("google_$name", value).apply()

    private companion object {
        const val KEY_AI_API_KEY = "ai_api_key"
        const val KEY_VOICE_API_KEY = "ai_voice_key_v1"
    }
}

/**
 * Every setting that keeps an API key. People who run their own server often use one key for all of them
 * (agent, speech to text, the AI service), so a key field offers the others' saved keys ("Same key as…").
 */
enum class KeySlot(val label: String, val brain: AiBrain? = null, val speech: SpeechProvider? = null) {
    AI_SERVICE("AI service", brain = AiBrain.SERVICE),
    AGENT_SERVER("AI server", brain = AiBrain.OPENAI),
    CLAUDE("Claude", brain = AiBrain.CLAUDE),
    GEMINI("Gemini", brain = AiBrain.GEMINI),
    SPEECH_SERVER("Speech server", speech = SpeechProvider.CUSTOM),
    OPENAI_SPEECH("OpenAI speech", speech = SpeechProvider.OPENAI),
    ELEVENLABS("ElevenLabs", speech = SpeechProvider.ELEVENLABS),
    /** The speech server that reads answers aloud: neither an agent nor speech to text. */
    VOICE_SERVER("Voice server");

    companion object {
        fun of(brain: AiBrain): KeySlot = entries.first { it.brain == brain }
        fun of(provider: SpeechProvider): KeySlot? = entries.firstOrNull { it.speech == provider }

        /**
         * The slots with a saved key [target] could take: not [target] itself, none whose key [target] already
         * has, and each distinct key once (under the first slot that holds it).
         */
        fun reusable(target: KeySlot, keys: Map<KeySlot, String>): List<KeySlot> {
            val own = keys[target].orEmpty()
            return entries.filter { it != target && keys[it].orEmpty().let { k -> k.isNotEmpty() && k != own } }
                .distinctBy { keys[it] }
        }
    }
}
