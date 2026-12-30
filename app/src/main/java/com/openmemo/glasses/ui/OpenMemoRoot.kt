package com.openmemo.glasses.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.data.AppTab
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.round
import com.openmemo.glasses.data.withBar

@Composable
fun OpenMemoRoot(app: OpenMemoApp) {
    val settings by app.settingsStore.settings.collectAsState()
    var selected by rememberSaveable { mutableStateOf(settings.startTab.name) }
    // The page an app was opened from when it isn't in the bar (More, or a card on Home): Back goes there.
    var openedFrom by rememberSaveable { mutableStateOf<String?>(null) }
    val pages = remember { mutableStateListOf<SettingsPage>() }
    val bar = remember(settings.barApps) {
        listOf(AppTab.HOME.asBarApp()) + settings.barApps.mapNotNull(::barApp) + AppTab.MORE.asBarApp()
    }
    val nav = Nav(
        selected = selected,
        openedFrom = openedFrom,
        inBar = { id -> bar.any { it.id == id } },
        go = { id, from -> selected = id; openedFrom = from }
    )

    BackHandler(enabled = pages.isNotEmpty() || selected != AppTab.HOME.name) {
        if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex) else nav.back()
    }

    // Settings pages slide in from the side; the tabs fade back in when the last page closes.
    AnimatedContent(
        targetState = pages.toList(),
        transitionSpec = {
            val forward = targetState.size > initialState.size
            (slideInHorizontally(tween(320)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(320)))
                .togetherWith(slideOutHorizontally(tween(240)) { if (forward) -it / 6 else it / 6 } + fadeOut(tween(200)))
        },
        label = "settingsPages",
        modifier = Modifier.fillMaxSize().background(BgDark)
    ) { stack ->
        if (stack.isNotEmpty()) {
            SettingsPageScreen(
                app, stack.last(),
                onOpen = { pages.add(it) },
                onBack = { pages.removeAt(pages.lastIndex) }
            )
        } else {
            Tabs(app, bar, nav, openSettings = { pages.add(it) })
        }
    }
}

/** Where the user is among the bar and More. */
private class Nav(
    val selected: String,
    val openedFrom: String?,
    val inBar: (String) -> Boolean,
    private val go: (id: String, from: String?) -> Unit
) {
    /** The bar item lit up: the open page, or the one it was opened from. */
    val highlighted: String? get() = if (inBar(selected)) selected else openedFrom

    fun select(id: String) = go(id, null)

    /** Opens [id] from the current page. An app in the bar opens as if tapped there. */
    fun open(id: String) = if (inBar(id)) select(id) else go(id, selected)

    fun back() = openedFrom?.let { go(it, null) } ?: select(AppTab.HOME.name)
}

@Composable
private fun Tabs(app: OpenMemoApp, bar: List<BarApp>, nav: Nav, openSettings: (SettingsPage) -> Unit) {
    val settings by app.settingsStore.settings.collectAsState()
    val drag = remember { BarDrag() }
    // Apps move between the bar and More by dragging, while More is open.
    val onMore = nav.selected == AppTab.MORE.name
    val drop: () -> Unit = { drag.finish(settings.barApps)?.let { newBar -> app.settingsStore.update { it.withBar(newBar) } } }
    // While an app is held over the bar, the bar shows where it would land.
    val preview = drag.preview(settings.barApps)
    val shown = if (preview == settings.barApps) bar else listOf(bar.first()) + preview.mapNotNull(::barApp) + bar.last()
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(preview) { if (drag.app != null) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = BgDark,
            bottomBar = { FloatingNavBar(shown, nav.highlighted, nav::select, drag, draggable = onMore, onDrop = drop) }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                CompositionLocalProvider(LocalOpenSettings provides { openSettings(SettingsPage.HOME) }) {
                    AnimatedContent(
                        targetState = nav.selected,
                        transitionSpec = {
                            (fadeIn(tween(280, delayMillis = 60)) + slideInVertically(tween(320)) { it / 40 })
                                .togetherWith(fadeOut(tween(140)))
                        },
                        label = "tabs"
                    ) { id ->
                        val home = @Composable {
                            HomeScreen(app, onOpenTab = { nav.open(it.name) }, onOpenAgentSettings = { openSettings(SettingsPage.AI_SERVICE) })
                        }
                        when (id) {
                            AppTab.HOME.name -> home()
                            AppTab.DAY.name -> DayScreen(app)
                            AppTab.AI.name -> AiScreen(app)
                            AppTab.RECORD.name -> RecordScreen(app)
                            AppTab.PROMPTER.name -> TeleprompterScreen(app)
                            AppTab.NOTIFICATIONS.name -> Column {
                                ScreenHeader("Notifications")
                                NotificationsScreen(app)
                            }
                            AppTab.MORE.name -> MoreScreen(
                                app,
                                apps = movableApps().filter { it.id !in settings.barApps },
                                onOpen = { nav.open(it.id) },
                                drag = drag,
                                onDrop = drop
                            )
                            else -> {
                                // A plugin; an id this build has no app for shows Home.
                                val plugin = barApp(id)?.takeIf { it.plugin != null }
                                if (plugin != null) PluginPage(app, plugin, onBack = if (nav.inBar(id)) null else nav::back) else home()
                            }
                        }
                    }
                }
            }
        }
        DraggedApp(drag)
    }
}

/**
 * Rounded floating bar; the selected tab gets an amber pill that springs in. When [draggable], holding one
 * of the apps between Home and More picks it up.
 */
@Composable
private fun FloatingNavBar(
    items: List<BarApp>,
    highlighted: String?,
    onSelect: (String) -> Unit,
    drag: BarDrag,
    draggable: Boolean,
    onDrop: () -> Unit
) {
    Row(
        Modifier
            .barBounds(drag, inner = false)
            .fillMaxWidth()
            .background(BgDark)
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .barBounds(drag, inner = true)
            // Picked by position on the whole bar: the items themselves move while an app is dragged.
            .dragsToBar(drag, draggable, fromBar = true, pick = { at, coords ->
                val i = (at.x / coords.size.width * items.size).toInt()
                items.getOrNull(i)?.takeIf { i in 1 until items.lastIndex }
            }, onDrop = onDrop)
            .clip(RoundedCornerShape(24.dp))
            .background(SurfaceCard)
            .border(1.dp, if (drag.overBar) Accent else CardLine, RoundedCornerShape(24.dp))
            .height(66.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { item ->
            key(item.id) {
                // The held app shows faintly where it would land, or where it's leaving from.
                val held = item.id == drag.app?.id
                NavItem(item, item.id == highlighted, Modifier.weight(1f).alpha(if (held) 0.35f else 1f)) { onSelect(item.id) }
            }
        }
    }
}

/** The held app, under the finger. */
@Composable
private fun DraggedApp(drag: BarDrag) {
    val held = drag.app ?: return
    var origin by remember { mutableStateOf(Offset.Zero) }
    val size = 64.dp
    val half = with(LocalDensity.current) { size.toPx() / 2 }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        Box(
            Modifier
                .offset { (drag.finger - origin - Offset(half, half * 1.6f)).round() }
                .size(size)
                .shadow(12.dp, RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp))
                .background(CardRaised)
                .border(1.dp, Accent, RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(held.icon, contentDescription = null, tint = Accent, modifier = Modifier.size(30.dp))
        }
    }
}

@Composable
private fun NavItem(item: BarApp, isSelected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tint by animateColorAsState(if (isSelected) Accent else TextFaint, tween(250), label = "navTint")
    val pill by animateColorAsState(if (isSelected) AccentSoft else Color.Transparent, tween(250), label = "navPill")
    val pillScale by animateFloatAsState(
        if (isSelected) 1f else 0.7f, spring(dampingRatio = Spring.DampingRatioMediumBouncy), label = "navScale"
    )
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(width = 46.dp, height = 30.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().scale(pillScale).clip(RoundedCornerShape(12.dp)).background(pill))
            Icon(item.icon, contentDescription = item.label, tint = tint, modifier = Modifier.size(22.dp))
        }
        Text(item.label, color = tint, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
