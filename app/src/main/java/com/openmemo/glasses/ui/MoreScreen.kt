package com.openmemo.glasses.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp

private const val COLUMNS = 4

/**
 * More: every app that isn't in the bottom bar (pages and plugins), then the user's web mini-apps.
 * Holding an app picks it up to drag to the bar; an app dragged off the bar lands here.
 */
@Composable
fun MoreScreen(app: OpenMemoApp, apps: List<BarApp>, onOpen: (BarApp) -> Unit, drag: BarDrag, onDrop: () -> Unit) {
    // A bar app held up here goes to More when let go.
    val landing = drag.fromBar && drag.app != null && !drag.overBar
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("More")
        Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                when {
                    landing -> "Let go to move ${drag.app?.label} here"
                    drag.app != null && !drag.fromBar -> "Drop it on the bar"
                    else -> "Hold an app to drag it to the bar, or drag one up from the bar"
                },
                color = if (landing) Accent else TextMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp)
            )
            GroupCard(if (landing) Modifier.border(2.dp, Accent, RoundedCornerShape(22.dp)) else Modifier) {
                if (apps.isEmpty()) {
                    Text("Every app is in the bar.", color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 14.dp))
                }
                apps.chunked(COLUMNS).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        row.forEach { a ->
                            val tile = Modifier.weight(1f).alpha(if (drag.app?.id == a.id) 0.35f else 1f)
                                .dragsToBar(drag, enabled = true, fromBar = false, pick = { _, _ -> a }, onDrop = onDrop)
                            AppTile(a, tile) { onOpen(a) }
                        }
                        repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            SectionLabel("My web apps")
            CustomMiniAppsSection(app)
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** An app on More: its icon on a rounded square, its name underneath. */
@Composable
private fun AppTile(app: BarApp, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(54.dp).clip(RoundedCornerShape(18.dp)).background(CardRaised), contentAlignment = Alignment.Center) {
            Icon(app.icon, contentDescription = null, tint = Accent, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            app.label, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
        )
    }
}

/** A plugin opened from the bar, or from More (then with Back). It scrolls, so a long page shows all its settings. */
@Composable
fun PluginPage(app: OpenMemoApp, plugin: BarApp, onBack: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader(plugin.label, onBack = onBack)
        plugin.plugin?.Screen(app)
    }
}
