package com.openmemo.glasses

import com.openmemo.glasses.ai.AgentPart
import com.openmemo.glasses.ai.AgentStatus
import com.openmemo.glasses.ai.AiLinkState
import com.openmemo.glasses.ai.CommandModelState
import com.openmemo.glasses.ai.StatusTone
import com.openmemo.glasses.data.AiBrain
import com.openmemo.glasses.data.AnswerVoice
import com.openmemo.glasses.data.AppSettings
import com.openmemo.glasses.data.CommandMatcher
import com.openmemo.glasses.data.SpeechProvider
import org.junit.Assert.assertEquals
import org.junit.Test

/** Home's agent card: Who, STT, TTS, Commands, Extended. */
class AgentStatusTests {
    private val live = AgentStatus.Live(
        link = AiLinkState.OFF, commandModel = CommandModelState.READY,
        agentNotReady = null, speechKeySaved = true, phoneRecognizer = true
    )

    /** The parts by name, without what to do about them (see [saysWhatToDoAboutIt]). */
    private fun parts(s: AppSettings, l: AgentStatus.Live = live) =
        AgentStatus.parts(s, l).associateBy({ it.name }, { it.copy(detail = null) })

    @Test fun alwaysShowsTheFivePartsInOrder() {
        AiBrain.entries.forEach { brain ->
            assertEquals(listOf("Who", "STT", "TTS", "Commands", "Extended"), AgentStatus.parts(AppSettings(aiBrain = brain), live).map { it.name })
        }
    }

    @Test fun anInAppAgentHasItsOwnVoiceAndExtendedFeatures() {
        // An OpenAI-compatible server with a speech server, a speech-to-text server and the AI service for extras.
        val s = AppSettings(
            aiBrain = AiBrain.OPENAI, speechProvider = SpeechProvider.CUSTOM, speechCustomUrl = "https://stt",
            answerVoice = AnswerVoice.SERVER, voiceServerUrl = "https://tts", aiServiceUrl = "wss://svc/openmemo/v1"
        )
        val p = parts(s, live.copy(link = AiLinkState.ONLINE))
        assertEquals(AgentPart("Who", "AI server", StatusTone.OK), p["Who"])
        assertEquals(AgentPart("STT", "Custom", StatusTone.OK), p["STT"])
        assertEquals(AgentPart("TTS", "Server", StatusTone.OK), p["TTS"])
        assertEquals(AgentPart("Commands", "Model", StatusTone.OK), p["Commands"])
        assertEquals(AgentPart("Extended", "Online", StatusTone.OK), p["Extended"])
    }

    @Test fun theAiServiceIsAlsoTheVoiceAndTheExtendedFeatures() {
        val p = parts(AppSettings(aiBrain = AiBrain.SERVICE, aiServiceUrl = "wss://svc", answerVoice = AnswerVoice.PHONE), live.copy(link = AiLinkState.ONLINE))
        assertEquals(AgentPart("Who", "Online", StatusTone.OK), p["Who"])
        assertEquals(AgentPart("TTS", AgentStatus.SAME_AS_WHO, StatusTone.IDLE), p["TTS"])
        assertEquals(AgentPart("Extended", AgentStatus.SAME_AS_WHO, StatusTone.IDLE), p["Extended"])
        // Speech to text is still the phone's job.
        assertEquals("Phone", p["STT"]!!.value)
    }

    @Test fun saysWhatIsMissing() {
        val p = parts(
            AppSettings(aiBrain = AiBrain.CLAUDE, speechProvider = SpeechProvider.OPENAI, answerVoice = AnswerVoice.SERVER),
            live.copy(agentNotReady = "Add your Claude key", speechKeySaved = false)
        )
        assertEquals(AgentPart("Who", "Not set up", StatusTone.WARN), p["Who"])
        assertEquals(AgentPart("STT", "No key", StatusTone.WARN), p["STT"])
        assertEquals(AgentPart("TTS", "No address", StatusTone.WARN), p["TTS"])
        assertEquals(AgentPart("Extended", "Off", StatusTone.IDLE), p["Extended"])
        assertEquals(AgentPart("Who", "Not set up", StatusTone.WARN), parts(AppSettings(aiBrain = AiBrain.SERVICE))["Who"])
        assertEquals(AgentPart("STT", "No address", StatusTone.WARN), parts(AppSettings(speechProvider = SpeechProvider.CUSTOM))["STT"])
    }

    @Test fun saysWhatToDoAboutIt() {
        val p = AgentStatus.parts(
            AppSettings(aiBrain = AiBrain.CLAUDE, speechProvider = SpeechProvider.OPENAI, answerVoice = AnswerVoice.OFF),
            live.copy(agentNotReady = "Add your Claude API key", speechKeySaved = false)
        ).associateBy { it.name }
        assertEquals("Add your Claude API key", p["Who"]!!.detail)
        assertEquals("Add your OpenAI key for speech to text", p["STT"]!!.detail)
        // Nothing to do about a part that works or is off.
        listOf("TTS", "Commands", "Extended").forEach { assertEquals(null, p[it]!!.detail) }
    }

    @Test fun aPhoneWithoutASpeechEngineCantSpeak() {
        val phoneVoice = AppSettings(aiBrain = AiBrain.OPENAI, answerVoice = AnswerVoice.PHONE)
        assertEquals(AgentPart("TTS", "Phone", StatusTone.OK), parts(phoneVoice)["TTS"])
        val missing = AgentStatus.parts(phoneVoice, live.copy(phoneVoice = false)).first { it.name == "TTS" }
        assertEquals("Not on phone", missing.value)
        assertEquals(StatusTone.ERROR, missing.tone)
        assertEquals(true, missing.detail!!.contains("SherpaTTS"))
    }

    @Test fun aPhoneWithoutASpeechRecognizerCantListen() {
        // GrapheneOS has no system recognizer.
        assertEquals(AgentPart("STT", "Not on phone", StatusTone.ERROR), parts(AppSettings(), live.copy(phoneRecognizer = false))["STT"])
    }

    @Test fun commandsSayWhichWayTheyAreUnderstood() {
        assertEquals(AgentPart("Commands", "Phrases", StatusTone.OK), parts(AppSettings(commandMatcher = CommandMatcher.KEYWORDS))["Commands"])
        val gemma = AppSettings(commandMatcher = CommandMatcher.GEMMA)
        assertEquals(AgentPart("Commands", "Phrases only", StatusTone.WARN), parts(gemma, live.copy(commandModel = CommandModelState.NOT_INSTALLED))["Commands"])
        assertEquals(AgentPart("Commands", "Loading", StatusTone.WAIT), parts(gemma, live.copy(commandModel = CommandModelState.LOADING))["Commands"])
        assertEquals(AgentPart("Commands", "Failed", StatusTone.ERROR), parts(gemma, live.copy(commandModel = CommandModelState.FAILED))["Commands"])
    }

    @Test fun theServiceLinkStatesShowOnWhoOrExtended() {
        val service = AppSettings(aiBrain = AiBrain.SERVICE, aiServiceUrl = "wss://svc")
        assertEquals(AgentPart("Who", "Check key", StatusTone.ERROR), parts(service, live.copy(link = AiLinkState.UNAUTHORIZED))["Who"])
        val extras = AppSettings(aiBrain = AiBrain.GEMINI, aiServiceUrl = "wss://svc")
        assertEquals(AgentPart("Extended", "Reconnecting", StatusTone.WAIT), parts(extras, live.copy(link = AiLinkState.OFFLINE))["Extended"])
    }
}
