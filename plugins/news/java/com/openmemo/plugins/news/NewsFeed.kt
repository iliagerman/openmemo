package com.openmemo.plugins.news

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class NewsState(
    val enabledIds: Set<String>,
    val customSources: List<NewsSource>,
    /** Built-in sources the user took off the list, for good: only clearing the app's data brings them back. */
    val removedIds: Set<String> = emptySet(),
    val categories: List<NewsGroup> = NewsGroup.DEFAULTS,
    /** Source id to category id, for sources not in their starting category. */
    val placement: Map<String, String> = emptyMap(),
    /** Category ids shown folded up. */
    val collapsed: Set<String> = emptySet(),
    /** Sources whose items carried audio when last fetched: the podcasts the Media page lists. */
    val podcastIds: Set<String> = emptySet(),
    /** Read items' [NewsItem.key]s, oldest first. */
    val read: List<String> = emptyList(),
    val headlines: List<NewsItem> = emptyList(),
    val status: String = ""
) {
    val allSources get() = NewsSources.BUILT_IN.filterNot { it.id in removedIds } + customSources
    val enabledSources get() = allSources.filter { it.id in enabledIds }
    val podcasts get() = allSources.filter { it.id in podcastIds }

    /** The category a source shows under: where the user put it, else where it started, else the last category. */
    fun categoryOf(source: NewsSource): String {
        val id = placement[source.id] ?: source.category.name
        return if (categories.any { it.id == id }) id else categories.last().id
    }

    fun sourcesIn(categoryId: String) = allSources.filter { categoryOf(it) == categoryId }

    fun renamed(categoryId: String, name: String) =
        if (name.isBlank()) this else copy(categories = categories.map { if (it.id == categoryId) it.copy(name = name.trim()) else it })

    fun withCategory(id: String, name: String) =
        if (name.isBlank()) this else copy(categories = categories + NewsGroup(id, name.trim()))

    /** Only an empty category can go, and never the last one. */
    fun withoutCategory(categoryId: String) =
        if (categories.size <= 1 || sourcesIn(categoryId).isNotEmpty()) this
        else copy(categories = categories.filterNot { it.id == categoryId }, collapsed = collapsed - categoryId)

    fun moved(sourceId: String, categoryId: String) = copy(placement = placement + (sourceId to categoryId))

    /**
     * Adds the feeds not already listed (same address), switched on. Each goes in the category of the same name,
     * made if missing; one without a category goes in My feeds, or the last category if that's gone.
     */
    fun imported(feeds: List<OpmlFeed>, newId: (Int) -> String): NewsState {
        var next = this
        val known = allSources.map { it.url.trim() }.toMutableSet()
        feeds.forEachIndexed { i, f ->
            if (!known.add(f.url.trim())) return@forEachIndexed
            val categoryId = when (val name = f.category) {
                null -> next.categories.firstOrNull { it.id == NewsCategory.CUSTOM.name }?.id ?: next.categories.last().id
                else -> next.categories.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
                    ?: newId(i).let { "cat-$it" }.also { next = next.withCategory(it, name) }
            }
            val source = NewsSource("custom-${newId(i)}", f.name, f.url.trim(), NewsCategory.CUSTOM)
            next = next.copy(customSources = next.customSources + source, enabledIds = next.enabledIds + source.id).moved(source.id, categoryId)
        }
        return next
    }

    /** Marks an item read or unread; only the last [MAX_READ] read items are kept. */
    fun withRead(key: String, isRead: Boolean) =
        copy(read = if (isRead) (read - key + key).takeLast(MAX_READ) else read - key)

    fun toggledCollapsed(categoryId: String) =
        copy(collapsed = if (categoryId in collapsed) collapsed - categoryId else collapsed + categoryId)

    companion object {
        /** Enough to cover every feed's recent items without growing for ever. */
        const val MAX_READ = 1000
    }

    /** Takes a source off the list: one of the user's own is forgotten, a built-in one is hidden. */
    fun without(id: String) = copy(
        customSources = customSources.filterNot { it.id == id },
        removedIds = if (NewsSources.BUILT_IN.any { it.id == id }) removedIds + id else removedIds,
        enabledIds = enabledIds - id,
        placement = placement - id
    )
}

/** The chosen news sources (saved on the phone) and the latest headlines fetched from them. */
class NewsFeed(context: Context) {
    private val prefs = context.getSharedPreferences("plugin_news", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<NewsState> = _state.asStateFlow()

    fun setEnabled(id: String, on: Boolean) = save(_state.value.copy(enabledIds = if (on) _state.value.enabledIds + id else _state.value.enabledIds - id))

    fun addCustom(name: String, url: String, categoryId: String) {
        val source = NewsSource("custom-${System.currentTimeMillis()}", name.ifBlank { url }, url.trim(), NewsCategory.CUSTOM)
        save(_state.value.copy(customSources = _state.value.customSources + source, enabledIds = _state.value.enabledIds + source.id)
            .moved(source.id, categoryId))
    }

    fun renameCategory(id: String, name: String) = save(_state.value.renamed(id, name))
    fun addCategory(name: String) = save(_state.value.withCategory("cat-${System.currentTimeMillis()}", name))
    fun removeCategory(id: String) = save(_state.value.withoutCategory(id))
    fun move(sourceId: String, categoryId: String) = save(_state.value.moved(sourceId, categoryId))
    fun toggleCollapsed(id: String) = save(_state.value.toggledCollapsed(id))
    fun setRead(item: NewsItem, isRead: Boolean) = save(_state.value.withRead(item.key, isRead))

    /** Adds an OPML file's feeds; returns how many were new. */
    fun importOpml(input: java.io.InputStream): Int {
        val before = _state.value.customSources.size
        val stamp = System.currentTimeMillis()
        save(_state.value.imported(Opml.parse(input)) { "$stamp-$it" })
        return _state.value.customSources.size - before
    }

    fun exportOpml(): String = Opml.write(_state.value)

    fun remove(id: String) = save(_state.value.without(id))

    /** Downloads every enabled feed and keeps a mix of the newest headlines. */
    suspend fun refresh(): List<NewsItem> {
        val sources = _state.value.enabledSources
        val results = sources.map { s -> scope.async { s to runCatching { fetch(s) } } }.awaitAll()
        val failed = results.filter { it.second.isFailure }.map { it.first.name }
        results.filter { it.second.isFailure }.forEach { (s, r) -> Log.w(TAG, "${s.name}: ${r.exceptionOrNull()?.message}") }
        val headlines = mix(results.mapNotNull { it.second.getOrNull() }, MAX_HEADLINES)
        // A feed that failed this time keeps whatever it was; the others say afresh whether they have episodes.
        val fetched = results.filter { it.second.isSuccess }
        val podcastIds = _state.value.podcastIds - fetched.map { it.first.id }.toSet() +
            fetched.filter { (_, r) -> r.getOrThrow().any { it.audioUrl.isNotEmpty() } }.map { it.first.id }
        if (podcastIds != _state.value.podcastIds) save(_state.value.copy(podcastIds = podcastIds))
        _state.value = _state.value.copy(
            headlines = headlines,
            status = "${headlines.size} headlines from ${sources.size - failed.size} sources" +
                if (failed.isEmpty()) "" else " (failed: ${failed.joinToString()})"
        )
        return headlines
    }

    /** A podcast feed's episodes, newest first: the whole feed, not just what made the headlines. */
    suspend fun episodes(sourceId: String): List<NewsItem> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val source = _state.value.allSources.firstOrNull { it.id == sourceId } ?: return@withContext emptyList()
        fetch(source).filter { it.audioUrl.isNotEmpty() }.sortedByDescending { it.publishedSec }
    }

    /**
     * The text to read aloud: what the feed gave when it's the whole article, else the article's page when that
     * has more. Falls back to the feed's text if the page can't be had.
     */
    suspend fun articleText(item: NewsItem): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val fromFeed = item.content.ifEmpty { item.summary }
        if (fromFeed.length >= PageText.ENOUGH || !item.link.startsWith("http")) return@withContext fromFeed
        val page = runCatching {
            val request = Request.Builder().url(item.link).header("User-Agent", "Mozilla/5.0 (Android) OpenMemo").build()
            http.newCall(request).execute().use { res ->
                check(res.isSuccessful) { "HTTP ${res.code}" }
                // At most the first 2 MB of a page.
                val source = res.body!!.source()
                source.request(MAX_PAGE)
                PageText.extract(source.buffer.readUtf8(minOf(source.buffer.size, MAX_PAGE)))
            }
        }.onFailure { Log.w(TAG, "article page: ${it.message}") }.getOrDefault("")
        if (page.length > fromFeed.length) page else fromFeed
    }

    private fun fetch(source: NewsSource): List<NewsItem> {
        val request = Request.Builder().url(source.url).header("User-Agent", "Mozilla/5.0 (Android) OpenMemo").build()
        http.newCall(request).execute().use { res ->
            check(res.isSuccessful) { "HTTP ${res.code}" }
            return RssParser.parse(res.body!!.byteStream(), source.name)
        }
    }

    private fun load(): NewsState {
        val enabled = prefs.getStringSet("enabled", null) ?: NewsSources.BUILT_IN.filter { it.enabledByDefault }.map { it.id }.toSet()
        val custom = JSONArray(prefs.getString("custom", "[]")).let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                NewsSource(o.getString("id"), o.getString("name"), o.getString("url"), NewsCategory.CUSTOM)
            }
        }
        val categories = prefs.getString("categories", null)?.let { JSONArray(it) }?.let { arr ->
            (0 until arr.length()).map { i -> arr.getJSONObject(i).let { NewsGroup(it.getString("id"), it.getString("name")) } }
        }?.takeIf { it.isNotEmpty() } ?: NewsGroup.DEFAULTS
        val placement = JSONObject(prefs.getString("placement", "{}")!!).let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
        return NewsState(
            enabled, custom, prefs.getStringSet("removed", null) ?: emptySet(),
            categories, placement, prefs.getStringSet("collapsed", null) ?: emptySet(),
            prefs.getStringSet("podcasts", null) ?: emptySet(),
            JSONArray(prefs.getString("read", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } }
        )
    }

    private fun save(next: NewsState) {
        _state.value = next
        val custom = JSONArray(next.customSources.map { JSONObject().put("id", it.id).put("name", it.name).put("url", it.url) })
        val categories = JSONArray(next.categories.map { JSONObject().put("id", it.id).put("name", it.name) })
        prefs.edit().putStringSet("enabled", next.enabledIds).putStringSet("removed", next.removedIds)
            .putString("categories", categories.toString()).putString("placement", JSONObject(next.placement as Map<*, *>).toString())
            .putStringSet("collapsed", next.collapsed).putStringSet("podcasts", next.podcastIds)
            .putString("read", JSONArray(next.read).toString()).putString("custom", custom.toString()).apply()
    }

    companion object {
        private const val TAG = "OpenMemoNews"
        const val MAX_HEADLINES = 15
        private const val MAX_PAGE = 2L * 1024 * 1024

        /** Newest first, taking turns between sources so one busy feed doesn't fill the dashboard. */
        fun mix(perSource: List<List<NewsItem>>, max: Int): List<NewsItem> {
            val queues = perSource.map { items -> items.sortedByDescending { it.publishedSec }.toMutableList() }
            val out = mutableListOf<NewsItem>()
            while (out.size < max && queues.any { it.isNotEmpty() }) {
                queues.filter { it.isNotEmpty() }.map { it.removeAt(0) }.sortedByDescending { it.publishedSec }
                    .forEach { if (out.size < max) out += it }
            }
            return out
        }
    }
}
