package com.openmemo.plugins.news

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * [summary] is the item's description as plain text, shown when the item is opened on the glasses; may be empty.
 * [audioUrl] is a podcast episode's audio (empty for an article), [durationSec] its length if the feed says (else 0).
 * [content] is the fullest text the feed gives (the whole article when it carries one), as paragraphs.
 */
data class NewsItem(
    val title: String, val source: String, val link: String, val publishedSec: Long, val summary: String = "",
    val audioUrl: String = "", val durationSec: Long = 0, val content: String = ""
) {
    /** Names the item for its read state: its link, or its source and title when it has none. */
    val key get() = link.ifEmpty { "$source|$title" }
}

/** Reads RSS 2.0 (<item>) and Atom (<entry>) feeds. */
object RssParser {
    fun parse(input: InputStream, sourceName: String): List<NewsItem> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            // Feeds are untrusted: refuse DTDs where the parser supports it (the JVM's does). Android's
            // parser doesn't support the flag but never loads external entities.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val doc = factory.newDocumentBuilder().parse(input)
        val nodes = doc.getElementsByTagName("item").takeIf { it.length > 0 } ?: doc.getElementsByTagName("entry")
        return (0 until nodes.length).mapNotNull { i ->
            val e = nodes.item(i) as Element
            // Bluesky posts have no <title>: use the first line of the post without links.
            val description = text(e, "description").ifEmpty { text(e, "summary") }.ifEmpty { text(e, "content") }
            val title = cleanTitle(text(e, "title").ifEmpty {
                description.lines().firstOrNull { it.isNotBlank() && !it.trim().startsWith("http") }.orEmpty()
            })
            if (title.isEmpty()) return@mapNotNull null
            val link = text(e, "link").ifEmpty { (e.getElementsByTagName("link").item(0) as? Element)?.getAttribute("href").orEmpty() }
            val date = listOf("pubDate", "published", "updated", "dc:date").firstNotNullOfOrNull { tag -> text(e, tag).takeIf { it.isNotEmpty() } }
            NewsItem(title, sourceName, link, date?.let(::parseDate) ?: 0L, cleanTitle(description),
                audio(e), parseDuration(text(e, "itunes:duration")),
                // RSS carries the whole article in content:encoded, Atom in content; else the description is all there is.
                listOf(text(e, "content:encoded"), text(e, "content"), description).map(::paragraphs).maxByOrNull { it.length }.orEmpty())
        }
    }

    /** RSS <enclosure url type="audio/…">, Atom <link rel="enclosure">, or <media:content> with audio. */
    private fun audio(e: Element): String {
        fun Element.isAudio() = getAttribute("type").startsWith("audio/") ||
            (getAttribute("type").isEmpty() && AUDIO_EXT.containsMatchIn(getAttribute("url").ifEmpty { getAttribute("href") }))
        fun elements(tag: String) = e.getElementsByTagName(tag).let { l -> (0 until l.length).map { l.item(it) as Element } }
        return elements("enclosure").firstOrNull { it.isAudio() }?.getAttribute("url")
            ?: elements("link").firstOrNull { it.getAttribute("rel") == "enclosure" && it.isAudio() }?.getAttribute("href")
            ?: elements("media:content").firstOrNull { it.isAudio() }?.getAttribute("url")
            ?: ""
    }

    private val AUDIO_EXT = Regex("\\.(mp3|m4a|aac|ogg|opus|wav)(\\?|$)", RegexOption.IGNORE_CASE)

    /** itunes:duration: "1:02:05", "62:05" or "3725" seconds; 0 when missing or unreadable. */
    fun parseDuration(raw: String): Long {
        val parts = raw.trim().split(":").map { it.trim().toLongOrNull() ?: return 0 }
        return parts.fold(0L) { acc, p -> acc * 60 + p }
    }

    private fun text(e: Element, tag: String): String {
        val n: Node = e.getElementsByTagName(tag).item(0) ?: return ""
        return n.textContent.orEmpty().trim()
    }

    /** HTML as plain text that keeps its paragraphs, one per line: for reading an article aloud. */
    fun paragraphs(html: String): String =
        html.replace(Regex("(?i)<\\s*(br|/p|/div|/h[1-6]|/li|/blockquote)[^>]*>"), "\n")
            .split("\n").map { cleanTitle(it).replace(Regex("\\s+([.,;:!?)])"), "$1") }.filter { it.isNotEmpty() }.joinToString("\n")

    /** Strips HTML and common entities and squeezes whitespace. */
    fun cleanTitle(raw: String): String =
        raw.replace(Regex("<[^>]+>"), " ").replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"")
            .replace(Regex("\\s+"), " ").trim()

    private val DATE_FORMATS = listOf("EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "dd MMM yyyy HH:mm Z")

    fun parseDate(raw: String): Long? = DATE_FORMATS.firstNotNullOfOrNull { f ->
        runCatching { SimpleDateFormat(f, Locale.US).parse(raw)!!.time / 1000 }.getOrNull()
    }
}
