package com.openmemo.plugins.news

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.RemoveDone
import androidx.compose.material.icons.filled.RecordVoiceOver
import com.openmemo.glasses.media.Article
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.FontWeight
import com.openmemo.glasses.ui.Accent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmemo.glasses.OpenMemoApp
import com.openmemo.glasses.bluetooth.ConnectionState
import com.openmemo.glasses.bluetooth.GlassesEvent
import com.openmemo.glasses.plugins.OpenMemoPlugin
import com.openmemo.glasses.ui.GroupCard
import com.openmemo.glasses.ui.RowDivider
import com.openmemo.glasses.ui.SectionLabel
import com.openmemo.glasses.ui.SwitchRow
import com.openmemo.glasses.ui.TextMuted
import com.openmemo.glasses.ui.TextPrimary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

/** Your own news on the glasses dashboard: pick RSS sources (AI, tech, finance, Bluesky) or add any feed. */
object NewsPlugin : OpenMemoPlugin {
    override val title = "News"
    override val subtitle = "Choose the headlines on your glasses dashboard"
    override val icon = Icons.Default.Newspaper

    lateinit var feed: NewsFeed
        private set

    private val _openedOnGlasses = kotlinx.coroutines.flow.MutableStateFlow<NewsItem?>(null)
    /** The item last opened on the glasses' News card, for the Media page to play or read aloud. */
    val openedOnGlasses: kotlinx.coroutines.flow.StateFlow<NewsItem?> = _openedOnGlasses
    private lateinit var app: OpenMemoApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun start(app: OpenMemoApp) {
        this.app = app
        feed = NewsFeed(app)
        // Fresh headlines on every connect. The card shows 3, so the next 3 rotate in every 10 minutes
        // and the feeds are downloaded again every 30.
        scope.launch {
            app.transport.status.distinctUntilChangedBy { it.state }.collect { status ->
                if (status.state == ConnectionState.CONNECTED) refreshAndSend()
            }
        }
        scope.launch {
            var tick = 0
            while (true) {
                delay(ROTATE_MS)
                tick++
                if (app.transport.status.value.state != ConnectionState.CONNECTED) continue
                if (tick % (REFRESH_MS / ROTATE_MS).toInt() == 0) refreshAndSend() else sendNextPage()
            }
        }
        // Opened on the glasses: the card asks for its list, an item for its text, or they time out.
        scope.launch {
            app.transport.events.collect { event ->
                when {
                    event is GlassesEvent.CardDataRequest && event.card == NewsOnGlasses.CARD -> {
                        val max = event.count.coerceIn(1, NewsOnGlasses.MAX_LIST)
                        NewsOnGlasses.send(app, sent, max = max, reply = true)
                    }
                    event is GlassesEvent.CardItemOpened && event.card == NewsOnGlasses.CARD ->
                        sent.getOrNull(event.itemId - 1)?.let {
                            NewsOnGlasses.sendDetail(app, event.kind, event.itemId, it)
                            feed.setRead(it, true)
                            _openedOnGlasses.value = it
                        }
                }
            }
        }
    }

    private var page = 0
    /** The headlines the glasses were last sent; an item's id is its place here, from 1. */
    @Volatile private var sent: List<NewsItem> = emptyList()

    private suspend fun refreshAndSend() {
        feed.refresh()
        page = 0
        sendPage()
    }

    private suspend fun sendNextPage() {
        page++
        sendPage()
    }

    private suspend fun sendPage() {
        val headlines = feed.state.value.headlines
        if (headlines.isEmpty() || app.transport.status.value.state != ConnectionState.CONNECTED) return
        sent = headlines
        val pages = (headlines.size + NewsOnGlasses.MAX_ITEMS - 1) / NewsOnGlasses.MAX_ITEMS
        val from = (page % pages) * NewsOnGlasses.MAX_ITEMS
        NewsOnGlasses.send(app, headlines.drop(from).take(NewsOnGlasses.MAX_ITEMS), firstId = from + 1)
    }

    @Composable
    override fun Screen(app: OpenMemoApp) {
        val state by feed.state.collectAsState()
        val context = LocalContext.current
        val ui = rememberCoroutineScope()
        var busy by remember { mutableStateOf(false) }
        Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.status.ifEmpty { "${state.enabledSources.size} sources on" }, color = TextMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Button(enabled = !busy, onClick = {
                    busy = true
                    ui.launch(Dispatchers.IO) { refreshAndSend(); busy = false }
                }) { Text(if (busy) "Updating…" else "Update glasses") }
            }
            if (state.headlines.isNotEmpty()) {
                // Folded by default: a bar that opens to the whole list, so the sources sit near the top.
                var headlinesOpen by remember { mutableStateOf(false) }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp).clickable { headlinesOpen = !headlinesOpen },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(if (headlinesOpen) Icons.Default.ExpandMore else Icons.Default.ChevronRight, if (headlinesOpen) "Fold" else "Unfold", tint = TextMuted)
                    Text(
                        "HEADLINES (${state.headlines.size}; 3 AT A TIME ON THE GLASSES, CHANGING EVERY 10 MIN)",
                        color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp,
                        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 12.dp)
                    )
                }
                if (headlinesOpen) GroupCard {
                    state.headlines.forEachIndexed { i, item ->
                        if (i > 0) RowDivider()
                        val read = item.key in state.read
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Tapping opens the page and counts as reading it.
                            Column(Modifier.weight(1f).clickable(enabled = item.link.isNotEmpty()) {
                                feed.setRead(item, true)
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }.padding(vertical = 6.dp)) {
                                Text(item.title, color = if (read) TextMuted else TextPrimary, fontSize = 13.sp)
                                Text(if (read) "${item.source} · Read" else item.source, color = TextMuted, fontSize = 11.sp)
                            }
                            if (item.audioUrl.isEmpty()) IconButton(onClick = {
                                feed.setRead(item, true)
                                app.articleReader.read(Article(item.key, item.title, item.source, item.content.ifEmpty { item.summary }))
                            }) { Icon(Icons.Default.RecordVoiceOver, "Read aloud", tint = TextMuted) }
                            IconButton(onClick = { feed.setRead(item, !read) }) {
                                Icon(if (read) Icons.Default.RemoveDone else Icons.Default.Done, if (read) "Mark unread" else "Mark read", tint = TextMuted)
                            }
                        }
                    }
                }
            }
            state.categories.forEach { category -> CategorySection(state, category) }
            AddFeed(state)
            NewCategory()
            OpmlCard()
            Spacer(Modifier.height(16.dp))
        }
    }

    /** A category's header (tap to fold it, pencil to rename, trash when empty) and, unfolded, its sources. */
    @Composable
    private fun CategorySection(state: NewsState, category: NewsGroup) {
        val sources = state.sourcesIn(category.id)
        val open = category.id !in state.collapsed
        var editing by remember { mutableStateOf(false) }
        var name by remember(category.name) { mutableStateOf(category.name) }
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp).clickable(enabled = !editing) { feed.toggleCollapsed(category.id) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(if (open) Icons.Default.ExpandMore else Icons.Default.ChevronRight, if (open) "Fold" else "Unfold", tint = TextMuted)
            if (editing) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Category name") }, modifier = Modifier.weight(1f))
                IconButton(enabled = name.isNotBlank(), onClick = { feed.renameCategory(category.id, name); editing = false }) {
                    Icon(Icons.Default.Check, "Save name", tint = Accent)
                }
            } else {
                val on = sources.count { it.id in state.enabledIds }
                Text(
                    category.name.uppercase(), color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp,
                    modifier = Modifier.padding(start = 4.dp)
                )
                Text("  $on of ${sources.size} on", color = TextMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, "Rename", tint = TextMuted) }
                if (sources.isEmpty() && state.categories.size > 1) {
                    IconButton(onClick = { feed.removeCategory(category.id) }) { Icon(Icons.Default.Delete, "Remove category", tint = TextMuted) }
                }
            }
        }
        if (!open) return
        GroupCard {
            if (sources.isEmpty()) {
                Text("No feeds yet. Move one here with its folder button.", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 10.dp))
            }
            sources.forEachIndexed { i, source ->
                if (i > 0) RowDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        SwitchRow(source.name, source.id in state.enabledIds) { feed.setEnabled(source.id, it) }
                    }
                    var moving by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { moving = true }) { Icon(Icons.Default.DriveFileMove, "Move to another category", tint = TextMuted) }
                        DropdownMenu(expanded = moving, onDismissRequest = { moving = false }) {
                            state.categories.filter { it.id != category.id }.forEach { target ->
                                DropdownMenuItem(text = { Text(target.name) }, onClick = { feed.move(source.id, target.id); moving = false })
                            }
                        }
                    }
                    IconButton(onClick = { feed.remove(source.id) }) { Icon(Icons.Default.Delete, "Remove", tint = TextMuted) }
                }
            }
        }
    }

    @Composable
    private fun NewCategory() {
        var name by remember { mutableStateOf("") }
        SectionLabel("Add a category")
        GroupCard {
            OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
            Row(Modifier.padding(vertical = 6.dp)) {
                Spacer(Modifier.weight(1f))
                Button(enabled = name.isNotBlank(), onClick = { feed.addCategory(name); name = "" }) { Text("Add") }
            }
        }
    }

    /** Moves the feed list to or from another reader as an OPML file, through the system file picker. */
    @Composable
    private fun OpmlCard() {
        val context = LocalContext.current
        val ui = rememberCoroutineScope()
        var note by remember { mutableStateOf("") }
        val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            ui.launch(Dispatchers.IO) {
                note = runCatching {
                    val added = context.contentResolver.openInputStream(uri)!!.use { feed.importOpml(it) }
                    if (added == 0) "No new feeds in that file" else "Added $added feeds, switched on"
                }.getOrElse { "Couldn't read that file as OPML" }
            }
        }
        val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            ui.launch(Dispatchers.IO) {
                note = runCatching {
                    context.contentResolver.openOutputStream(uri)!!.use { it.write(feed.exportOpml().toByteArray()) }
                    "Saved"
                }.getOrElse { "Couldn't save the file" }
            }
        }
        SectionLabel("OPML")
        GroupCard {
            Text("Bring feeds in from another reader, or save these to use elsewhere. Imported feeds keep their categories.",
                color = TextMuted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(note, color = TextMuted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { open.launch(arrayOf("*/*")) }) { Text("Import") }
                TextButton(onClick = { create.launch("openmemo-feeds.opml") }) { Text("Export") }
            }
        }
    }

    @Composable
    private fun AddFeed(state: NewsState) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        var categoryId by remember { mutableStateOf(NewsCategory.CUSTOM.name) }
        val category = state.categories.firstOrNull { it.id == categoryId } ?: state.categories.last()
        var choosing by remember { mutableStateOf(false) }
        SectionLabel("Add a feed")
        GroupCard {
            OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(url, { url = it.trim() }, singleLine = true, label = { Text("RSS address (https://…)") }, modifier = Modifier.fillMaxWidth())
            Text("Any RSS or Atom feed works. For a Bluesky account use https://bsky.app/profile/<handle>/rss. " +
                "X (Twitter) has no free feed.", color = TextMuted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    TextButton(onClick = { choosing = true }) {
                        Text("Category: ${category.name}")
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                        state.categories.forEach { c -> DropdownMenuItem(text = { Text(c.name) }, onClick = { categoryId = c.id; choosing = false }) }
                    }
                }
                Button(enabled = url.startsWith("https://") || url.startsWith("http://"), onClick = {
                    feed.addCustom(name, url, category.id); name = ""; url = ""
                }) { Text("Add") }
            }
        }
    }

    private const val REFRESH_MS = 30 * 60 * 1000L
    private const val ROTATE_MS = 10 * 60 * 1000L
}
