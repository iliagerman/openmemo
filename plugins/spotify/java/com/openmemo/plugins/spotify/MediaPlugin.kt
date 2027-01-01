package com.openmemo.plugins.spotify

import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.ai.VoiceCommand
import com.openmemo.plugins.news.NewsItem
import com.openmemo.plugins.news.NewsPlugin
import com.openmemo.plugins.news.NewsSource
import com.openmemo.glasses.ui.Accent
import com.openmemo.glasses.ui.RowDivider
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.RecordVoiceOver
import com.openmemo.glasses.media.Article
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import com.openmemo.glasses.bluetooth.ConnectionState
import com.openmemo.glasses.protocol.MemoProtocol
import com.openmemo.glasses.ui.ApplyResult
import com.openmemo.glasses.ui.rememberGlassesApply
import com.openmemo.glasses.plugins.OpenMemoPlugin
import com.openmemo.glasses.ui.GroupCard
import com.openmemo.glasses.ui.SectionLabel
import com.openmemo.glasses.ui.SwitchRow
import com.openmemo.glasses.ui.TextMuted
import com.openmemo.glasses.ui.TextPrimary
import kotlinx.coroutines.delay

/**
 * Media: whatever is playing on the phone (Spotify or any other app) with controls and seeking, and each new
 * track popped up on the glasses. The glasses shortcuts panel (Play/pause, Next, Previous) works through the
 * phone's media keys. The glasses' dashboard card for it is called Lyrics.
 */
object MediaPlugin : OpenMemoPlugin {
    override val title = "Media"
    // Was Spotify: the id keeps it where the user put it in the bar.
    override val id = "Spotify"
    override val subtitle = "Now playing on the glasses, playback controls for any app"
    override val icon = Icons.Default.LibraryMusic

    private const val PAGE = 20

    lateinit var watcher: MediaWatcher
        private set
    lateinit var podcasts: PodcastPlayer
        private set

    override fun start(app: OpenMemoApp) {
        watcher = MediaWatcher(app, app.transport)
        watcher.attach()
        podcasts = PodcastPlayer(app)
    }

    /** Any notification means notification access is granted, so media sessions can be read. */
    override fun onNotificationPosted(sbn: StatusBarNotification): Boolean {
        watcher.attach()
        return false
    }

    /** Long-press the temple and say "next song", "previous song", "pause" or "play" (also in Hebrew). */
    override fun onVoiceCommand(text: String): Boolean {
        // The app has already decided what was meant and sends the fixed phrase. Raw sentences are not
        // matched here, so they can't override the command model.
        val command = when (text) {
            VoiceCommand.NEXT_SONG.canonical -> MediaCommand.NEXT
            VoiceCommand.PREVIOUS_SONG.canonical -> MediaCommand.PREVIOUS
            VoiceCommand.PAUSE_MUSIC.canonical -> MediaCommand.PAUSE
            VoiceCommand.PLAY_MUSIC.canonical -> MediaCommand.PLAY
            else -> return false
        }
        watcher.run(command)
        return true
    }

    @Composable
    override fun Screen(app: OpenMemoApp) {
        val now by watcher.nowPlaying.collectAsState()
        val access by watcher.hasAccess.collectAsState()
        val show by watcher.showOnGlasses.collectAsState()
        LaunchedEffect(Unit) { watcher.attach() }
        Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!access) {
                Text("Give OpenMemo notification access (Settings → Notifications) to see what's playing.", color = TextMuted, fontSize = 13.sp)
            }
            GroupCard { Player(app, now) }
            GroupCard {
                SwitchRow("Show new tracks on glasses", show) { watcher.setShowOnGlasses(it) }
            }
            OpenedOnGlasses(app)
            Podcasts()
            LyricsCard(app)
            OpenApp(now)
            Text(
                "On the glasses: long-press the temple and say \"next song\", \"previous song\", \"pause\" or \"play\" " +
                    "(\"שיר הבא\", \"שיר קודם\", \"עצור\", \"נגן\"). Or put Play / pause, Next and Previous on the " +
                    "shortcuts panel (Settings → Glasses).",
                color = TextMuted, fontSize = 12.sp
            )
        }
    }

    @Composable
    private fun Player(app: OpenMemoApp, n: NowPlaying?) {
        if (n != null) Text(n.appName, color = TextMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 12.dp))
        Text(n?.title ?: "Nothing playing", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = if (n == null) 14.dp else 2.dp))
        Text(listOfNotNull(n?.artist, n?.album).filter { it.isNotBlank() }.joinToString(" · "), color = TextMuted, fontSize = 13.sp)
        if (n != null && n.durationMs > 0) Position(n)
        // Both of OpenMemo's players have its name: the title says which. Only podcasts have speed and a timer here.
        val episode by podcasts.episode.collectAsState()
        val ours = n != null && n.packageName == LocalContext.current.packageName
        // Read aloud's title is the sentence being spoken, so it's told apart as the one that isn't the episode.
        val kind = when {
            ours && n?.title == episode?.title -> MediaMath.Kind.PODCAST
            ours -> MediaMath.Kind.READ_ALOUD
            else -> MediaMath.Kind.OTHER
        }
        if (kind == MediaMath.Kind.PODCAST) PodcastExtras()
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { watcher.previous() }, enabled = n != null) { Icon(Icons.Default.SkipPrevious, "Previous") }
            FilledIconButton(onClick = { watcher.playPause() }, enabled = n != null) {
                Icon(if (n?.playing == true) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause")
            }
            IconButton(onClick = { watcher.next() }, enabled = n != null) { Icon(Icons.Default.SkipNext, "Next") }
        }
        // Back 30 10 5, forward 5 10 30: the player's seek, so only for apps that allow it (not read aloud).
        if (kind != MediaMath.Kind.READ_ALOUD) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                val seek = n?.canSeek == true
                (MediaMath.SKIPS.reversed().map { -it } + MediaMath.SKIPS).forEach { s ->
                    IconButton(onClick = { watcher.seekBy(s * 1000L) }, enabled = seek) {
                        Icon(skipIcon(s), if (s < 0) "Back ${-s} seconds" else "Forward $s seconds")
                    }
                }
            }
        }
        if (n != null) {
            Text(MediaMath.buttonsHint(kind, n.appName), color = TextMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
        }
    }

    private fun skipIcon(s: Int) = when (s) {
        -5 -> Icons.Default.Replay5
        -10 -> Icons.Default.Replay10
        -30 -> Icons.Default.Replay30
        5 -> Icons.Default.Forward5
        10 -> Icons.Default.Forward10
        else -> Icons.Default.Forward30
    }

    /** The item last opened on the glasses' News card: play it if it's an episode, else read it aloud. */
    @Composable
    private fun OpenedOnGlasses(app: OpenMemoApp) {
        val item = NewsPlugin.openedOnGlasses.collectAsState().value ?: return
        SectionLabel("Opened on the glasses")
        GroupCard {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(item.title, color = TextPrimary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(item.source, color = TextMuted, fontSize = 11.sp)
                }
                if (item.audioUrl.isNotEmpty()) {
                    TextButton(onClick = { podcasts.play(item) }) { Icon(Icons.Default.PlayArrow, null); Text("Play") }
                } else {
                    val ui = rememberCoroutineScope()
                    TextButton(onClick = {
                        ui.launch { app.articleReader.read(Article(item.key, item.title, item.source, NewsPlugin.feed.articleText(item)), podcasts.speed.value) }
                    }) { Icon(Icons.Default.RecordVoiceOver, null); Text("Read aloud") }
                }
            }
        }
    }

    /** The News page's feeds that have episodes, each opening to its episode list. */
    @Composable
    private fun Podcasts() {
        val news by NewsPlugin.feed.state.collectAsState()
        SectionLabel("Podcasts")
        if (news.podcasts.isEmpty()) {
            Text("Add a podcast's RSS feed on the News page and switch it on. Its episodes show here after the next update.",
                color = TextMuted, fontSize = 12.sp)
            return
        }
        news.podcasts.forEach { source -> PodcastFeed(source) }
    }

    @Composable
    private fun PodcastFeed(source: NewsSource) {
        var open by remember { mutableStateOf(false) }
        var episodes by remember { mutableStateOf<List<NewsItem>?>(null) }
        var failed by remember { mutableStateOf(false) }
        var shown by remember { mutableIntStateOf(PAGE) }
        LaunchedEffect(open) {
            if (open && episodes == null) {
                runCatching { NewsPlugin.feed.episodes(source.id) }
                    .onSuccess { episodes = it }.onFailure { failed = true }
            }
        }
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (open) Icons.Default.ExpandMore else Icons.Default.ChevronRight, if (open) "Fold" else "Unfold", tint = TextMuted)
            Text(source.name, color = TextPrimary, fontSize = 14.sp, modifier = Modifier.padding(start = 4.dp))
        }
        if (!open) return
        GroupCard {
            val list = episodes
            when {
                failed -> Text("Couldn't load the feed.", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 10.dp))
                list == null -> Text("Loading…", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 10.dp))
                list.isEmpty() -> Text("No episodes with audio.", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 10.dp))
                else -> {
                    list.take(shown).forEachIndexed { i, item ->
                        if (i > 0) RowDivider()
                        EpisodeRow(item, list)
                    }
                    if (list.size > shown) TextButton(onClick = { shown += PAGE }) { Text("Show more (${list.size - shown})") }
                }
            }
        }
    }

    @Composable
    private fun EpisodeRow(item: NewsItem, queue: List<NewsItem>) {
        val progress by podcasts.progress.collectAsState()
        val loaded by podcasts.episode.collectAsState()
        val playing by podcasts.playing.collectAsState()
        val p = progress[item.audioUrl]
        val isThis = loaded?.audioUrl == item.audioUrl
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(item.title, color = if (p?.played == true) TextMuted else TextPrimary, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val date = if (item.publishedSec > 0) DateUtils.getRelativeTimeSpanString(item.publishedSec * 1000).toString() else ""
                Text(listOf(date, Episodes.label(p, item.durationSec)).filter { it.isNotEmpty() }.joinToString(" · "), color = TextMuted, fontSize = 11.sp)
            }
            IconButton(onClick = { if (isThis && playing) podcasts.pause() else podcasts.play(item, queue) }) {
                Icon(if (isThis && playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (isThis && playing) "Pause" else "Play", tint = Accent)
            }
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More for this episode", tint = TextMuted) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (p?.played == true) {
                        DropdownMenuItem(text = { Text("Mark unplayed") }, onClick = { podcasts.record(item.audioUrl, Episodes.unplayed(p)); menu = false })
                    } else {
                        DropdownMenuItem(text = { Text("Mark played") }, onClick = { podcasts.record(item.audioUrl, Episodes.markedPlayed(p, item.durationSec)); menu = false })
                    }
                    if (p != null && p.positionMs > 0) {
                        DropdownMenuItem(text = { Text("Start over") }, onClick = {
                            podcasts.record(item.audioUrl, null)
                            if (isThis) podcasts.seekTo(0)
                            menu = false
                        })
                    }
                }
            }
        }
    }

    /** The glasses' dashboard card for media, Lyrics, and its one setting. */
    @Composable
    private fun LyricsCard(app: OpenMemoApp) {
        val apply = rememberGlassesApply(app)
        val connected = app.transport.status.collectAsState().value.state == ConnectionState.CONNECTED
        val dynamic = app.settingsStore.settings.collectAsState().value.mediaDynamicDashboard
        SectionLabel("Lyrics card on the glasses")
        Text("The glasses fill it themselves from whatever is playing: title, artist and progress, and the lines of " +
            "players that put lyrics in the title (Salt Player) or of OpenMemo's read aloud. Put the card on the " +
            "dashboard on the Device page, under Component area.", color = TextMuted, fontSize = 12.sp)
        GroupCard {
            SwitchRow("Dynamic dashboard", dynamic,
                subtitle = "The official app's Lyrics setting of the same name.",
                enabled = connected) { on ->
                app.settingsStore.update { it.copy(mediaDynamicDashboard = on) }
                apply.send(MemoProtocol.setMediaDynamicDashboard(on))
            }
        }
        ApplyResult(apply)
    }

    /** Speed and sleep timer, for OpenMemo's own player. */
    @Composable
    private fun PodcastExtras() {
        val speed by podcasts.speed.collectAsState()
        val sleep by podcasts.sleep.collectAsState()
        var speeds by remember { mutableStateOf(false) }
        var sleeps by remember { mutableStateOf(false) }
        var clock by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
        LaunchedEffect(sleep) { while (sleep != null) { clock = SystemClock.elapsedRealtime(); delay(15_000) } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Box {
                TextButton(onClick = { speeds = true }) { Text("Speed ${speedLabel(speed)}"); Icon(Icons.Default.ArrowDropDown, null) }
                DropdownMenu(expanded = speeds, onDismissRequest = { speeds = false }) {
                    PodcastPlayer.SPEEDS.forEach { s -> DropdownMenuItem(text = { Text(speedLabel(s)) }, onClick = { podcasts.setSpeed(s); speeds = false }) }
                }
            }
            Box {
                val until = sleep?.untilMs
                val label = if (until == null) "Sleep timer" else "Sleep: ${((until - clock + 59_999) / 60_000).coerceAtLeast(1)} min"
                TextButton(onClick = { sleeps = true }) { Text(label); Icon(Icons.Default.ArrowDropDown, null) }
                DropdownMenu(expanded = sleeps, onDismissRequest = { sleeps = false }) {
                    PodcastPlayer.Sleep.MINUTES.forEach { m -> DropdownMenuItem(text = { Text("$m min") }, onClick = { podcasts.setSleep(m); sleeps = false }) }
                    if (sleep != null) DropdownMenuItem(text = { Text("Off") }, onClick = { podcasts.setSleep(PodcastPlayer.Sleep.OFF); sleeps = false })
                }
            }
        }
    }

    private fun speedLabel(s: Float) = if (s % 1f == 0f) "${s.toInt()}×" else "$s×"

    /** A bar that follows playback and seeks where it's let go. */
    @Composable
    private fun Position(n: NowPlaying) {
        var clock by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
        LaunchedEffect(n.playing) {
            while (n.playing) { clock = SystemClock.elapsedRealtime(); delay(500) }
        }
        var dragging by remember { mutableStateOf(false) }
        var dragTo by remember { mutableFloatStateOf(0f) }
        val at = if (dragging) dragTo.toLong() else n.positionAt(clock)
        Slider(
            value = at.toFloat().coerceIn(0f, n.durationMs.toFloat()),
            onValueChange = { dragging = true; dragTo = it },
            onValueChangeFinished = { watcher.seekTo(dragTo.toLong()); dragging = false },
            valueRange = 0f..n.durationMs.toFloat(),
            enabled = n.canSeek,
            modifier = Modifier.padding(top = 6.dp)
        )
        Row(Modifier.fillMaxWidth()) {
            Text(MediaMath.time(at), color = TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text(MediaMath.time(n.durationMs), color = TextMuted, fontSize = 11.sp)
        }
    }

    /** Opens the playing app, or any installed media app from the menu. */
    @Composable
    private fun OpenApp(n: NowPlaying?) {
        var choosing by remember { mutableStateOf(false) }
        val apps = remember { watcher.mediaApps() }
        SectionLabel("Open an app")
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (n != null) OutlinedButton(onClick = { watcher.openPlaying() }) { Text("Open ${n.appName}") }
            Box {
                TextButton(onClick = { choosing = true }, enabled = apps.isNotEmpty()) {
                    Text(if (n == null) "Media apps" else "Others")
                    Icon(Icons.Default.ArrowDropDown, null)
                }
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    apps.forEach { a -> DropdownMenuItem(text = { Text(a.name) }, onClick = { watcher.open(a.packageName); choosing = false }) }
                }
            }
        }
    }
}
