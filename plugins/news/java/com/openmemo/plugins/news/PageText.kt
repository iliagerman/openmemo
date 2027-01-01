package com.openmemo.plugins.news

/**
 * An article's text from its web page, for feeds that give only a teaser. A rough reading, not a full
 * reader view: the paragraphs of the page's <article> (or the whole page without one), leaving out
 * scripts, menus, headers, footers and asides, and lines too short to be prose (captions, bylines).
 */
object PageText {
    /** Feed text at least this long is taken as the whole article; shorter is fetched from the page. */
    const val ENOUGH = 800
    private const val MIN_PARAGRAPH = 40

    fun extract(html: String): String {
        var body = html.replace(Regex("(?is)<(script|style|noscript|nav|header|footer|aside|form|figure)\\b.*?</\\1\\s*>"), " ")
        Regex("(?is)<article\\b[^>]*>(.*?)</article\\s*>").findAll(body).maxByOrNull { it.groupValues[1].length }
            ?.let { body = it.groupValues[1] }
        return Regex("(?is)<p\\b[^>]*>(.*?)</p\\s*>").findAll(body)
            .map { RssParser.paragraphs(it.groupValues[1]).replace("\n", " ") }
            .map { decode(it) }
            .filter { it.length >= MIN_PARAGRAPH }
            .joinToString("\n")
    }

    /** The entities cleanTitle leaves, which pages use more than feeds. */
    private fun decode(s: String) = s.replace("&nbsp;", " ").replace("&#8217;", "’").replace("&#8220;", "“").replace("&#8221;", "”")
        .replace("&rsquo;", "’").replace("&lsquo;", "‘").replace("&ldquo;", "“").replace("&rdquo;", "”").replace("&mdash;", "—")
        .replace("&ndash;", "–").replace("&hellip;", "…").replace("&lt;", "<").replace("&gt;", ">").replace(Regex("\\s+"), " ").trim()
}
