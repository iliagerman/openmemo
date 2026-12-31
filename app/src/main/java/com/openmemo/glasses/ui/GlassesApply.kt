package com.openmemo.glasses.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.protocol.DataPackage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Sends one glasses setting and remembers what the glasses said, for [ApplyResult]. */
internal class GlassesApply(private val app: OpenMemoApp, private val scope: CoroutineScope) {
    var result by mutableStateOf<String?>(null)

    /** Sends [pkgs] in order, stopping at the first the glasses don't acknowledge. */
    fun send(vararg pkgs: DataPackage) {
        scope.launch {
            result = "Sending…"
            for (pkg in pkgs) {
                result = settingReply(app.transport.sendAckTracked(pkg, waitAck = true, timeoutMs = 3000L))
                if (!result!!.startsWith("Acknowledged")) break
            }
        }
    }
}

@Composable
internal fun rememberGlassesApply(app: OpenMemoApp): GlassesApply {
    val scope = rememberCoroutineScope()
    return remember { GlassesApply(app, scope) }
}

@Composable
internal fun ApplyResult(apply: GlassesApply) {
    val text = apply.result ?: return
    val color = when {
        text.startsWith("Acknowledged") -> OkGreen
        text == "Sending…" -> TextMuted
        else -> WarnAmber
    }
    Text(text, color = color, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
}
