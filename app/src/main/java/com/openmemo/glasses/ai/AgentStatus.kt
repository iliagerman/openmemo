package com.openmemo.glasses.ai

import com.openmemo.glasses.data.AiBrain
import com.openmemo.glasses.data.AnswerVoice
import com.openmemo.glasses.data.AppSettings
import com.openmemo.glasses.data.CommandMatcher
import com.openmemo.glasses.data.SpeechProvider

/** How a part of the agent is doing, from fine to not working. IDLE is off, or handled by another part. */
enum class StatusTone { OK, WAIT, WARN, ERROR, IDLE }

/**
 * One part of the agent on Home's status card: its [name] and, in a word or two, what it is or what's wrong.
 * [detail] says what to do about it, when there is something to do.
 */
data class AgentPart(val name: String, val value: String, val tone: StatusTone, val detail: String? = null)

/**
 * The five parts that answer a question from the glasses: who answers, speech to text, the voice that reads
 * answers aloud, voice commands, and the extended features of the AI service (WebSocket). With the AI service
 * answering, the voice and the extended features are that same service: they say "Same as Who".
 */
object AgentStatus {
    const val SAME_AS_WHO = "Same as Who"

    /** What the card needs besides the settings: the live states, and what only the phone can tell. */
    data class Live(
        val link: AiLinkState,
        val commandModel: CommandModelState,
        /** Why the in-app agent can't answer yet, or null when it can. */
        val agentNotReady: String?,
        /** Whether the chosen speech-to-text provider's key is saved (cloud providers). */
        val speechKeySaved: Boolean,
        /** Whether the chosen phone recognizer (Phone or On-device) exists on this phone. */
        val phoneRecognizer: Boolean,
        /** Whether a text-to-speech engine is installed for the phone voice. */
        val phoneVoice: Boolean = true
    )

    fun parts(s: AppSettings, live: Live): List<AgentPart> {
        val service = s.aiBrain == AiBrain.SERVICE
        return listOf(
            AgentPart("Who", who(s, live), whoTone(s, live), whoDetail(s, live)),
            speech(s, live),
            if (service) AgentPart("TTS", SAME_AS_WHO, StatusTone.IDLE) else voice(s, live),
            commands(s, live),
            if (service) AgentPart("Extended", SAME_AS_WHO, StatusTone.IDLE) else extended(s, live)
        )
    }

    private fun who(s: AppSettings, live: Live): String = when {
        s.aiBrain != AiBrain.SERVICE -> if (live.agentNotReady != null) "Not set up" else s.aiBrain.shortName
        s.aiServiceUrl.isBlank() -> "Not set up"
        else -> linkValue(live.link) ?: "Not set up"
    }

    private fun whoTone(s: AppSettings, live: Live): StatusTone = when {
        s.aiBrain != AiBrain.SERVICE -> if (live.agentNotReady != null) StatusTone.WARN else StatusTone.OK
        s.aiServiceUrl.isBlank() -> StatusTone.WARN
        else -> linkTone(live.link) ?: StatusTone.WARN
    }

    private fun whoDetail(s: AppSettings, live: Live): String? = when {
        s.aiBrain != AiBrain.SERVICE -> live.agentNotReady
        s.aiServiceUrl.isBlank() -> "Add your AI service's address"
        live.link == AiLinkState.UNAUTHORIZED -> REFUSED_KEY
        else -> null
    }

    private const val REFUSED_KEY = "The AI service turned down the API key"

    private fun speech(s: AppSettings, live: Live): AgentPart {
        val p = s.speechProvider
        return when {
            (p == SpeechProvider.PHONE || p == SpeechProvider.ON_DEVICE) && !live.phoneRecognizer ->
                AgentPart(
                    "STT", "Not on phone", StatusTone.ERROR,
                    "This phone has no speech recognizer set. Install a speech recognition app and make it the phone's " +
                        "default, or pick another speech-to-text provider"
                )
            p == SpeechProvider.CUSTOM && s.speechCustomUrl.isBlank() ->
                AgentPart("STT", "No address", StatusTone.WARN, "Add your speech-to-text server's address")
            (p == SpeechProvider.OPENAI || p == SpeechProvider.ELEVENLABS) && !live.speechKeySaved ->
                AgentPart("STT", "No key", StatusTone.WARN, "Add your ${speechName(p)} key for speech to text")
            else -> AgentPart("STT", speechName(p), StatusTone.OK)
        }
    }

    private fun speechName(p: SpeechProvider) = when (p) {
        SpeechProvider.PHONE -> "Phone"
        SpeechProvider.ON_DEVICE -> "On-device"
        SpeechProvider.OPENAI -> "OpenAI"
        SpeechProvider.ELEVENLABS -> "ElevenLabs"
        SpeechProvider.CUSTOM -> "Custom"
    }

    private fun voice(s: AppSettings, live: Live): AgentPart = when (s.answerVoice) {
        AnswerVoice.OFF -> AgentPart("TTS", "Off", StatusTone.IDLE)
        AnswerVoice.PHONE -> if (live.phoneVoice) AgentPart("TTS", "Phone", StatusTone.OK)
        else AgentPart(
            "TTS", "Not on phone", StatusTone.ERROR,
            "This phone has no text-to-speech engine. Install one, such as SherpaTTS, or pick another voice"
        )
        AnswerVoice.SERVER ->
            if (s.voiceServerUrl.isBlank()) AgentPart("TTS", "No address", StatusTone.WARN, "Add your speech server's address for the voice")
            else AgentPart("TTS", "Server", StatusTone.OK)
    }

    private fun commands(s: AppSettings, live: Live): AgentPart = when {
        s.commandMatcher == CommandMatcher.KEYWORDS -> AgentPart("Commands", "Phrases", StatusTone.OK)
        else -> when (live.commandModel) {
            CommandModelState.READY -> AgentPart("Commands", "Model", StatusTone.OK)
            CommandModelState.LOADING -> AgentPart("Commands", "Loading", StatusTone.WAIT)
            CommandModelState.NOT_INSTALLED ->
                AgentPart("Commands", "Phrases only", StatusTone.WARN, "Import the command model; until then only exact phrases work")
            CommandModelState.FAILED ->
                AgentPart("Commands", "Failed", StatusTone.ERROR, "The command model didn't load; only exact phrases work")
        }
    }

    private fun extended(s: AppSettings, live: Live): AgentPart =
        if (s.aiServiceUrl.isBlank()) AgentPart("Extended", "Off", StatusTone.IDLE)
        else AgentPart(
            "Extended", linkValue(live.link) ?: "Off", linkTone(live.link) ?: StatusTone.IDLE,
            REFUSED_KEY.takeIf { live.link == AiLinkState.UNAUTHORIZED }
        )

    private fun linkValue(link: AiLinkState): String? = when (link) {
        AiLinkState.ONLINE -> "Online"
        AiLinkState.CONNECTING -> "Connecting"
        AiLinkState.OFFLINE -> "Reconnecting"
        AiLinkState.UNAUTHORIZED -> "Check key"
        AiLinkState.OFF -> null
    }

    private fun linkTone(link: AiLinkState): StatusTone? = when (link) {
        AiLinkState.ONLINE -> StatusTone.OK
        AiLinkState.CONNECTING, AiLinkState.OFFLINE -> StatusTone.WAIT
        AiLinkState.UNAUTHORIZED -> StatusTone.ERROR
        AiLinkState.OFF -> null
    }
}
