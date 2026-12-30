package com.openmemo.glasses.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.ai.AgentPart
import com.openmemo.glasses.ai.AgentStatus
import com.openmemo.glasses.ai.PhoneSpeech
import com.openmemo.glasses.ai.StatusTone
import com.openmemo.glasses.data.AiBrain
import com.openmemo.glasses.data.AnswerVoice
import com.openmemo.glasses.data.SpeechProvider

/**
 * The agent at a glance: who answers, speech to text, the voice, voice commands and the extended features,
 * each with a bar for how it's doing. Tapping it opens Agent Settings, where all five are set up.
 */
@Composable
internal fun AgentStatusCard(app: OpenMemoApp, onClick: () -> Unit) {
    val context = LocalContext.current
    val settings by app.settingsStore.settings.collectAsState()
    val link by app.aiClient.status.collectAsState()
    val model by app.commandClassifier.status.collectAsState()
    val parts = remember(settings, link.state, model.state) {
        AgentStatus.parts(
            settings,
            AgentStatus.Live(
                link = link.state,
                commandModel = model.state,
                agentNotReady = if (settings.aiBrain == AiBrain.SERVICE) null else app.directAi.notReadyReason(),
                speechKeySaved = app.secretStore.speechApiKey(settings.speechProvider).isNotEmpty(),
                phoneRecognizer = when (settings.speechProvider) {
                    SpeechProvider.PHONE -> PhoneSpeech.hasDefaultRecognizer(context)
                    SpeechProvider.ON_DEVICE -> PhoneSpeech.hasOnDeviceRecognizer(context)
                    else -> true
                },
                phoneVoice = settings.answerVoice != AnswerVoice.PHONE || PhoneSpeech.hasTtsEngine(context)
            )
        )
    }
    GroupCard(Modifier.clip(RoundedCornerShape(22.dp)).clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AutoAwesome, null, tint = Accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Agent", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Agent Settings", tint = TextMuted)
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp)) {
            parts.forEach { AgentPartCell(it, Modifier.weight(1f)) }
        }
        // What to do about each part that needs it.
        parts.filter { it.detail != null && (it.tone == StatusTone.WARN || it.tone == StatusTone.ERROR) }.forEach { part ->
            Text(
                "${part.name}: ${part.detail}", color = if (part.tone == StatusTone.ERROR) DangerRed else WarnAmber,
                fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun AgentPartCell(part: AgentPart, modifier: Modifier) {
    val color = when (part.tone) {
        StatusTone.OK -> OkGreen
        StatusTone.WAIT, StatusTone.WARN -> WarnAmber
        StatusTone.ERROR -> DangerRed
        StatusTone.IDLE -> TextFaint
    }
    Column(
        modifier.padding(horizontal = 2.dp).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(width = 18.dp, height = 3.dp).clip(CircleShape).background(color))
        Spacer(Modifier.height(5.dp))
        Text(part.name, color = TextMuted, fontSize = 11.sp, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(
            part.value, color = if (part.tone == StatusTone.IDLE) TextMuted else TextPrimary,
            fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, textAlign = TextAlign.Center, lineHeight = 14.sp
        )
    }
}
