package com.openmemo.plugins.news

import org.w3c.dom.Element
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory

/** A feed read from an OPML file; [category] is the outline it sat in, if any. */
data class OpmlFeed(val name: String, val url: String, val category: String?)

/** OPML, the usual format for moving a feed list between readers: one outline per category, a feed outline per source. */
object Opml {
    fun write(state: NewsState): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<opml version=\"2.0\">\n")
        append("  <head><title>OpenMemo news feeds</title></head>\n  <body>\n")
        state.categories.forEach { category ->
            val sources = state.sourcesIn(category.id)
            if (sources.isEmpty()) return@forEach
            append("    <outline text=\"${attr(category.name)}\" title=\"${attr(category.name)}\">\n")
            sources.forEach { s ->
                append("      <outline type=\"rss\" text=\"${attr(s.name)}\" title=\"${attr(s.name)}\" xmlUrl=\"${attr(s.url)}\"/>\n")
            }
            append("    </outline>\n")
        }
        append("  </body>\n</opml>\n")
    }

    /** Every outline with an xmlUrl, wherever it sits; its category is the nearest enclosing outline's name. */
    fun parse(input: InputStream): List<OpmlFeed> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            // Same care as feeds: a file from elsewhere gets no DTDs where the parser can refuse them.
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val outlines = factory.newDocumentBuilder().parse(input).getElementsByTagName("outline")
        return (0 until outlines.length).mapNotNull { i ->
            val e = outlines.item(i) as Element
            val url = e.getAttribute("xmlUrl").trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) return@mapNotNull null
            val parent = e.parentNode as? Element
            val category = parent?.takeIf { it.tagName == "outline" }?.let(::label)?.ifBlank { null }
            OpmlFeed(label(e).ifBlank { url }, url, category)
        }
    }

    private fun label(e: Element) = e.getAttribute("title").ifBlank { e.getAttribute("text") }.trim()

    private fun attr(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
}
