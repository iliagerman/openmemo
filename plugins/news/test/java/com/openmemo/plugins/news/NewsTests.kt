package com.openmemo.plugins.news

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsTests {
    private fun feed(xml: String, name: String = "S") = RssParser.parse(xml.byteInputStream(), name)

    @Test
    fun readsRssItems() {
        val items = feed("""<rss><channel><title>Feed</title>
            <item><title>First &amp; best</title><link>https://a/1</link><pubDate>Sat, 28 Nov 2026 22:29:00 +0000</pubDate></item>
            </channel></rss>""")
        assertEquals("First & best", items.single().title)
        assertEquals("", items.single().summary)
        assertEquals(1795904940L, items.single().publishedSec)
    }

    @Test
    fun keepsTheDescriptionAsPlainText() {
        val items = feed("""<rss><channel><item><title>Ep 1</title>
            <description>&lt;p&gt;In this episode &amp;amp; more.&lt;/p&gt;</description></item></channel></rss>""")
        assertEquals("In this episode & more.", items.single().summary)
    }

    @Test
    fun readsAtomEntries() {
        val items = feed("""<feed xmlns="http://www.w3.org/2005/Atom"><title>F</title>
            <entry><title>Atom one</title><link href="https://b/1"/><updated>2026-11-28T22:29:00Z</updated></entry></feed>""")
        assertEquals("https://b/1", items.single().link)
        assertEquals(1795904940L, items.single().publishedSec)
    }

    @Test
    fun blueskyPostsUseTheirFirstLine() {
        val items = feed("""<rss><channel><title>@x</title><item><link>https://bsky.app/p</link>
            <description>Iran reportedly used Starlink&#xA;https://techcrunch.com/x</description>
            <pubDate>28 Nov 2026 22:29 +0000</pubDate></item></channel></rss>""")
        assertEquals("Iran reportedly used Starlink", items.single().title)
        assertEquals(1795904940L, items.single().publishedSec)
    }

    @Test
    fun readsEpisodeAudioAndLength() {
        val items = feed("""<rss xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel>
            <item><title>Episode 2</title><enclosure url="https://cdn.example/ep2.mp3" type="audio/mpeg" length="1"/>
              <itunes:duration>1:02:05</itunes:duration></item>
            <item><title>Episode 1</title><enclosure url="https://cdn.example/ep1.m4a?x=1" length="1"/>
              <itunes:duration>754</itunes:duration></item>
            <item><title>Cover art post</title><enclosure url="https://cdn.example/a.jpg" type="image/jpeg"/></item>
            </channel></rss>""")
        assertEquals(listOf("https://cdn.example/ep2.mp3", "https://cdn.example/ep1.m4a?x=1", ""), items.map { it.audioUrl })
        assertEquals(listOf(3725L, 754L, 0L), items.map { it.durationSec })
    }

    @Test
    fun readsAtomEpisodeAudio() {
        val items = feed("""<feed xmlns="http://www.w3.org/2005/Atom"><entry><title>Show</title>
            <link rel="alternate" href="https://show.example/1"/><link rel="enclosure" type="audio/ogg" href="https://show.example/1.ogg"/>
            </entry></feed>""")
        assertEquals("https://show.example/1", items.single().link)
        assertEquals("https://show.example/1.ogg", items.single().audioUrl)
    }

    @Test
    fun durationsThatCantBeReadAreZero() {
        assertEquals(0L, RssParser.parseDuration(""))
        assertEquals(0L, RssParser.parseDuration("about an hour"))
        assertEquals(3725L, RssParser.parseDuration(" 62:05 "))
    }

    @Test
    fun readItemsAreRememberedNewestLastAndCapped() {
        val state = NewsState(enabledIds = emptySet(), customSources = emptyList())
        val read = state.withRead("a", true).withRead("b", true).withRead("a", true)
        assertEquals(listOf("b", "a"), read.read)
        assertEquals(listOf("a"), read.withRead("b", false).read)
        val full = (1..NewsState.MAX_READ + 5).fold(state) { s, i -> s.withRead("k$i", true) }
        assertEquals(NewsState.MAX_READ, full.read.size)
        assertEquals("k${NewsState.MAX_READ + 5}", full.read.last())
    }

    @Test
    fun anItemWithoutALinkIsKnownBySourceAndTitle() {
        assertEquals("https://x/1", NewsItem("T", "S", "https://x/1", 0).key)
        assertEquals("S|T", NewsItem("T", "S", "", 0).key)
    }

    @Test
    fun keepsTheWholeArticleWhenTheFeedCarriesIt() {
        val rss = feed("""<rss xmlns:content="http://purl.org/rss/1.0/modules/content/"><channel><item><title>T</title>
            <description>Teaser.</description>
            <content:encoded><![CDATA[<p>First <b>paragraph</b>.</p><p>Second &amp; last.</p>]]></content:encoded>
            </item></channel></rss>""").single()
        assertEquals("Teaser.", rss.summary)
        assertEquals("First paragraph.\nSecond & last.", rss.content)
        val atom = feed("""<feed xmlns="http://www.w3.org/2005/Atom"><entry><title>A</title><summary>Short</summary>
            <content type="html">&lt;p&gt;Whole article.&lt;/p&gt;&lt;p&gt;More.&lt;/p&gt;</content></entry></feed>""").single()
        assertEquals("Whole article.\nMore.", atom.content)
        val teaserOnly = feed("<rss><channel><item><title>T</title><description>Only this.</description></item></channel></rss>").single()
        assertEquals("Only this.", teaserOnly.content)
    }

    @Test
    fun aPagesArticleParagraphsAreReadWithoutTheRest() {
        val html = """<html><head><script>var p = "<p>not this paragraph, it is inside a script tag</p>";</script></head>
            <body><nav><p>Home · World · Sport · a menu that is long enough to count as prose</p></nav>
            <p>A sidebar paragraph outside the article that is long enough to count.</p>
            <article><h1>Title</h1><p class="byline">By Someone</p>
              <p>The first real paragraph of the story, with <a href="/x">a link</a> in it.</p>
              <figure><p>A photo caption that is long enough to pass the length check.</p></figure>
              <p>The second paragraph&nbsp;goes on &mdash; and ends here, as it should.</p></article>
            <footer><p>Copyright and other footer text that is long enough to count.</p></footer></body></html>"""
        assertEquals(
            "The first real paragraph of the story, with a link in it.\nThe second paragraph goes on — and ends here, as it should.",
            PageText.extract(html)
        )
    }

    @Test
    fun aPageWithoutAnArticleUsesAllItsProse() {
        val html = "<body><p>Short.</p><p>One paragraph that is plainly long enough to be prose.</p></body>"
        assertEquals("One paragraph that is plainly long enough to be prose.", PageText.extract(html))
    }

    @Test
    fun mixTakesTurnsBetweenSources() {
        val busy = (1..10).map { NewsItem("busy $it", "A", "", 100L + it) }
        val quiet = listOf(NewsItem("quiet", "B", "", 50L))
        val mixed = NewsFeed.mix(listOf(busy, quiet), 3)
        assertEquals(listOf("busy 10", "quiet", "busy 9"), mixed.map { it.title })
    }

    @Test
    fun aRemovedDefaultFeedStaysOff() {
        val ars = NewsSources.BUILT_IN.first { it.id == "ars" }
        val state = NewsState(enabledIds = setOf("ars"), customSources = emptyList()).without("ars")
        assertFalse(ars in state.allSources)
        assertFalse("ars" in state.enabledIds)
        assertFalse(ars in state.copy(enabledIds = setOf("ars")).enabledSources)
    }

    @Test
    fun aFeedCanBeMovedToANewCategory() {
        val ars = NewsSources.BUILT_IN.first { it.id == "ars" }
        val state = NewsState(enabledIds = emptySet(), customSources = emptyList())
            .withCategory("cat-1", " Reading ").moved("ars", "cat-1")
        assertEquals("Reading", state.categories.last().name)
        assertEquals(listOf(ars), state.sourcesIn("cat-1"))
        assertFalse(ars in state.sourcesIn(NewsCategory.TECH.name))
    }

    @Test
    fun aCategoryCanBeRenamedButNotBlanked() {
        val state = NewsState(enabledIds = emptySet(), customSources = emptyList()).renamed("TECH", "Gadgets")
        assertEquals("Gadgets", state.categories.first { it.id == "TECH" }.name)
        assertEquals(state, state.renamed("TECH", "  "))
    }

    @Test
    fun onlyAnEmptyCategoryCanBeRemoved() {
        val state = NewsState(enabledIds = emptySet(), customSources = emptyList())
        assertEquals(state, state.withoutCategory("TECH"))
        assertFalse(state.withoutCategory("CUSTOM").categories.any { it.id == "CUSTOM" })
    }

    @Test
    fun aSourceWhoseCategoryIsGoneShowsInTheLast() {
        val mine = NewsSource("custom-1", "Mine", "https://example.com/feed", NewsCategory.CUSTOM)
        val state = NewsState(enabledIds = emptySet(), customSources = listOf(mine), placement = mapOf(mine.id to "cat-gone"))
        assertEquals(state.categories.last().id, state.categoryOf(mine))
    }

    @Test
    fun foldingACategoryIsAToggle() {
        val state = NewsState(enabledIds = emptySet(), customSources = emptyList())
        assertTrue("AI" in state.toggledCollapsed("AI").collapsed)
        assertEquals(state, state.toggledCollapsed("AI").toggledCollapsed("AI"))
    }

    @Test
    fun anExportedListReadsBackWithItsCategories() {
        val mine = NewsSource("custom-1", "Tom & Jerry's \"feed\"", "https://example.com/feed?a=1&b=2", NewsCategory.CUSTOM)
        val state = NewsState(enabledIds = emptySet(), customSources = listOf(mine)).withCategory("cat-1", "Reading").moved(mine.id, "cat-1")
        val feeds = Opml.parse(Opml.write(state).byteInputStream())
        assertEquals(state.allSources.size, feeds.size)
        assertEquals(OpmlFeed(mine.name, mine.url, "Reading"), feeds.last())
    }

    @Test
    fun importsAnotherReadersFileIntoMatchingOrNewCategories() {
        val opml = """<?xml version="1.0"?><opml version="1.0"><head/><body>
            <outline text="tech"><outline text="Ars again" type="rss" xmlUrl="https://feeds.arstechnica.com/arstechnica/index"/>
              <outline text="Some blog" type="rss" xmlUrl="https://blog.example/rss"/></outline>
            <outline text="Podcasts"><outline title="A show" xmlUrl="https://pod.example/feed"/></outline>
            <outline text="Loose" xmlUrl="https://loose.example/atom"/>
            <outline text="No address"/></body></opml>"""
        val state = NewsState(enabledIds = emptySet(), customSources = emptyList()).imported(Opml.parse(opml.byteInputStream())) { "x$it" }
        val byName = state.customSources.associateBy { it.name }
        assertEquals(setOf("Some blog", "A show", "Loose"), byName.keys)
        assertEquals("TECH", state.categoryOf(byName.getValue("Some blog")))
        assertEquals("Podcasts", state.categories.first { it.id == state.categoryOf(byName.getValue("A show")) }.name)
        assertEquals("CUSTOM", state.categoryOf(byName.getValue("Loose")))
        assertTrue(byName.values.all { it.id in state.enabledIds })
    }

    @Test
    fun removingYourOwnFeedForgetsIt() {
        val mine = NewsSource("custom-1", "Mine", "https://example.com/feed", NewsCategory.CUSTOM)
        val state = NewsState(enabledIds = setOf(mine.id), customSources = listOf(mine)).without(mine.id)
        assertTrue(state.customSources.isEmpty())
        assertTrue(state.removedIds.isEmpty())
    }
}

class NewsOnGlassesTest {
    @Test
    fun sendsAtMostThreeItemsWithTheOfficialKeys() {
        val items = (1..5).map { NewsItem("Headline $it", "Src", "https://x/$it", 1795904940L) }
        val arr = org.json.JSONArray(NewsOnGlasses.json(items))
        assertEquals(3, arr.length())
        val first = arr.getJSONObject(0)
        assertEquals(setOf("c", "id", "src", "t"), first.keys().asSequence().toSet())
        assertEquals("Headline 1", first.getString("c"))
        assertEquals("1795904940", first.getString("t"))
        org.junit.Assert.assertTrue(first.getInt("id") > 0)
    }

    @Test
    fun itemsAreNumberedByTheirPlaceInTheHeadlines() {
        val items = (1..12).map { NewsItem("Headline $it", "Src", "https://x/$it", 1795904940L) }
        val page = org.json.JSONArray(NewsOnGlasses.json(items.drop(3), firstId = 4))
        assertEquals(listOf(4, 5, 6), (0 until page.length()).map { page.getJSONObject(it).getInt("id") })
        // Opening the card asks for up to 10 (0x02/0x10 [6, 10]); the answer is 0x02/0x11 [6, items, 1] (HCI capture).
        val reply = NewsOnGlasses.packet(NewsOnGlasses.json(items, max = NewsOnGlasses.MAX_LIST), reply = true)
        assertEquals(listOf(0x02, 0x11, 6, 1), listOf(reply.serviceId, reply.commandId, reply.bodyFields.first().asUint8(), reply.bodyFields.last().asUint8()))
        assertEquals(10, org.json.JSONArray(reply.bodyFields[1].asUtf8()).length())
    }

    @Test
    fun anOpenedItemIsAnsweredWithItsText() {
        // 0x02/0x13 [6, kind, {"id","detail"}] with a trailing NUL, as the official app answers 0x02/0x12 (HCI capture).
        val item = NewsItem("Headline", "Src", "https://x/1", 0L, "What happened, in a few lines.")
        assertEquals("Headline\nWhat happened, in a few lines.", NewsOnGlasses.detail(item))
        val pkg = NewsOnGlasses.detailPacket(1, 7, NewsOnGlasses.detail(item))
        assertEquals(listOf(0x02, 0x13, 6, 1), listOf(pkg.serviceId, pkg.commandId, pkg.bodyFields[0].asUint8(), pkg.bodyFields[1].asUint8()))
        val text = pkg.bodyFields[2].asUtf8()
        org.junit.Assert.assertTrue(text.endsWith("\u0000"))
        assertEquals(7, org.json.JSONObject(text.trimEnd('\u0000')).getInt("id"))
        val long = NewsOnGlasses.detail(item.copy(summary = "x".repeat(2000)))
        assertEquals(NewsOnGlasses.MAX_DETAIL, long.length)
        assertEquals("Headline", NewsOnGlasses.detail(item.copy(summary = "")))
    }}
