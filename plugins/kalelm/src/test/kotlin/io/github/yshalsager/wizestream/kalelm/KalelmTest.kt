/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.kalelm

import com.grack.nanojson.*
import java.io.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.StreamingService.LinkType
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.exceptions.*
import org.schabi.newpipe.extractor.linkhandler.ChannelTabs
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfo

class KalelmTest {
    private lateinit var d: FixtureDownloader
    private lateinit var s: KalelmService
    @Before fun setup() { d = FixtureDownloader(); NewPipe.init(d); s = KalelmService(56789) }
    private fun search(q: String = "الصلاة", mode: Int = 0, section: Int = 0) = s.getSearchExtractor(s.searchQHFactory.fromQuery(q, listOf(FilterItem(mode, "mode"), FilterItem(100 + section, "section")), emptyList())).apply { fetchPage() }
    private fun playlist() = s.getPlaylistExtractor(KalelmUrls.url("playlist/749")).apply { fetchPage() }
    private fun channel(key: String) = s.getChannelExtractor(KalelmUrls.url(key)).apply { fetchPage() }
    private fun stream(key: String = "content/current/lessons/1") = s.getStreamExtractor(KalelmUrls.url(key)).apply { fetchPage() }
    private fun saved(page: Page): Page {
        val out = ByteArrayOutputStream().also { b -> ObjectOutputStream(b).use { it.writeObject(page) } }
        return ObjectInputStream(ByteArrayInputStream(out.toByteArray())).use { it.readObject() as Page }
    }
    @Test fun `current and archive namespaces never conflate migrated ids and picker is Arabic and local`() {
        for (key in listOf("root", "section/current/lessons", "section/archive/quran", "directory/sheikh-name", "term/lesson-category/749", "playlist/749", "content/current/lessons/1", "content/archive/lessons/1")) assertEquals(key, KalelmUrls.key(KalelmUrls.url(key)))
        assertNotEquals(streamUrl("current"), streamUrl("archive"))
        assertEquals(6, s.kioskList.availableKiosks.size); assertTrue(s.kioskList.availableKiosks.any { it.contains("أرشيف") })
        assertEquals(LinkType.CHANNEL, s.getLinkTypeByUrl(KalelmUrls.BASE)); assertEquals(0, d.requests.size)
    }
    private fun streamUrl(source: String) = s.streamLHFactory.fromId("content/$source/lessons/1").url
    @Test fun `public slugs resolve their own origin to canonical ids and reload without slug lookup`() {
        for (source in listOf("current", "archive")) {
            val e = s.getStreamExtractor("${KalelmUrls.origin(source)}/lessons/post-1/").apply { fetchPage() }
            assertEquals("content/$source/lessons/1", e.id); assertEquals(KalelmUrls.url(e.id), e.url)
        }
        assertEquals(4, d.requests.size)
        stream(); assertEquals(5, d.requests.size); assertFalse(d.requests.last().contains("slug="))
        val arabic = KalelmUrls.key("https://kalelm.com/lessons/الدرس-الأول/")!!
        assertEquals(arabic, KalelmUrls.key(KalelmUrls.url(arabic)))
    }
    @Test fun `URL handling rejects foreign origins unsafe paths queries invalid ids and foreign language routes`() {
        for (url in listOf("https://kalelm.com.evil/lessons/post/", "https://kalelm.com@evil/lessons/post/", "https://kalelm.com:443/lessons/post/", "https://kalelm.com/lessons/../", "https://kalelm.com/lessons/a%2fb/", "https://kalelm.com/lessons/post/?fake=1", "https://kalelm.com/ur/lessons/post/", "kalelm://content/current/lessons/0", "kalelm://content/current/quran/1", "kalelm://term/fake/1", "https://files.kalelm.com/Download/%252e/a.mp3", "https://files.kalelm.com/Download/../a.mp3", "https://files.kalelm.com/Download/a.mp3?fake=1", "file:///a.mp3")) assertEquals(url, LinkType.NONE, s.getLinkTypeByUrl(url))
        val audio = "https://files.kalelm.com/Download/a%26b/1.mp3"
        assertEquals(audio, s.streamLHFactory.fromUrl(audio).url)
        assertThrows(ParsingException::class.java) { KalelmUrls.url("content/current/lessons/01") }
    }
    @Test fun `captured legacy successor CDN HTTP metadata uses verified HTTPS paths without dropping members`() {
        val legacy = "http://files.kalelm.com/Download/shk_3azez_far7an/fatow/001.mp3"
        assertEquals(legacy.replace("http:", "https:"), KalelmUrls.media(legacy))
        assertTrue(stream().audioStreams.single().content.startsWith("https://files.kalelm.com/Download/"))
        assertNull(KalelmUrls.media("http://files.kalelm.com.evil/Download/a.mp3"))
        assertNull(KalelmUrls.media("http://files.kalelm.com@evil/Download/a.mp3"))
        assertNull(KalelmUrls.media("http://files.kalelm.com:80/Download/a.mp3"))
        assertNull(KalelmUrls.media("http://files.kalelm.com/Download/a.mp3#fragment"))
        assertNull(KalelmUrls.media("http://files.kalelm.com/Download/a.mp3?query=1"))
    }
    @Test fun `raw WordPress page headers preserve continuation after missing audio is filtered`() {
        val k = s.kioskList.getExtractorById("الدروس العلمية", null).apply { fetchPage() }
        val a = k.initialPage; assertEquals(19, a.items.size); assertTrue(a.hasNextPage())
        val b = k.getPage(saved(a.nextPage)); val c = k.getPage(saved(b.nextPage))
        assertEquals(41, (a.items + b.items + c.items).map { it.url }.distinct().size); assertFalse(c.hasNextPage())
        assertEquals(3, d.requests.size)
        assertTrue(d.requests.all { it.contains("lang=ar") && it.contains("orderby=id") && it.contains("order=desc") })
    }
    @Test fun `search traverses all six source sections without dropping later pages or making card detail calls`() {
        val e = search(); var p = e.initialPage; val urls = p.items.map { it.url }.toMutableList()
        while (p.hasNextPage()) { p = e.getPage(saved(p.nextPage)); urls.addAll(p.items.map { it.url }) }
        assertEquals(246, urls.size); assertEquals(246, urls.distinct().size); assertEquals(18, d.requests.size)
        assertTrue(urls.any { it.contains("content/archive/quran") }); assertTrue(urls.any { it.contains("content/current/clips") })
        assertTrue(d.requests.all { it.contains("search=") && it.contains("per_page=20") })
        assertTrue(d.requests.none { Regex("/(lessons|clips|lectures|seremons|quran|manthomat)/[0-9]+").containsMatchIn(it) })
    }
    @Test fun `empty search scans all six sections and section filters limit query scope`() {
        assertTrue(search("لا نتائج").initialPage.items.isEmpty()); assertEquals(6, d.requests.size)
        val e = search("حكم & سؤال", section = 5)
        assertEquals(19, e.initialPage.items.size); assertTrue(d.requests.last().contains("drosuae.com/wp-json/wp/v2/quran"))
        assertTrue(d.requests.last().contains("search=" + KalelmUrls.encode("حكم & سؤال")))
        assertThrows(ParsingException::class.java) { search("آخر", section = 5).getPage(e.initialPage.nextPage) }
        assertThrows(ParsingException::class.java) { e.getPage(Page("https://evil/", e.url)) }
    }
    @Test fun `root sections stay channels not fake giant section playlists`() {
        val root = channel("root"); assertEquals(PUBLISHER, root.name); assertEquals(0, d.requests.size)
        val rows = s.getChannelTabExtractor(root.tabs.single()).apply { fetchPage() }.initialPage.items
        assertEquals(8, rows.size); assertTrue(rows.all { it is ChannelInfoItem }); assertEquals(0, d.requests.size)
        val section = channel("section/current/lessons")
        assertEquals(listOf(ChannelTabs.TRACKS), section.tabs.map { it.contentFilters.single().name })
        assertFalse(s.playlistLHFactory.acceptUrl("https://kalelm.com/lessons/"))
    }
    @Test fun `taxonomy hierarchy exposes actual children and an actual series playlist only when nonempty`() {
        val group = channel("term/sheikh-name/1616")
        assertTrue(group.tabs.any { it.contentFilters.single().name == ChannelTabs.CHANNELS }); assertFalse(group.tabs.any { it.contentFilters.single().name == ChannelTabs.PLAYLISTS })
        val child = s.getChannelTabExtractor(group.tabs.first { it.contentFilters.single().name == ChannelTabs.CHANNELS }).apply { fetchPage() }.initialPage.items.single()
        assertEquals(KalelmUrls.url("term/sheikh-name/1710"), child.url)
        val series = channel("term/lesson-category/749")
        val playlists = s.getChannelTabExtractor(series.tabs.first { it.contentFilters.single().name == ChannelTabs.PLAYLISTS }).apply { fetchPage() }.initialPage.items
        assertTrue(playlists.single() is PlaylistInfoItem); assertEquals(KalelmUrls.url("playlist/749"), playlists.single().url)
        assertFalse(channel("term/lesson-category/751").tabs.any { it.contentFilters.single().name == ChannelTabs.PLAYLISTS })
    }
    @Test fun `series playlist keeps real membership asc id order and serialized continuation with unknown totals`() {
        val p = playlist(); val a = p.initialPage; assertEquals(-1L, p.streamCount)
        val b = s.getPlaylistExtractor(p.url).getPage(saved(a.nextPage)); val c = p.getPage(saved(b.nextPage))
        assertEquals(41, (a.items + b.items + c.items).map { it.url }.distinct().size)
        assertTrue(d.requests.filter { it.contains("/lessons?") }.all { it.contains("lesson-category=749") && it.contains("order=asc") })
        assertThrows(ParsingException::class.java) { s.getPlaylistExtractor(KalelmUrls.url("playlist/750")).getPage(a.nextPage) }
    }
    @Test fun `speaker tracks retain the taxonomy filter across all four current types`() {
        val h = s.channelTabLHFactory.fromQuery("term/sheikh-name/1710", listOf(FilterItem(-1, ChannelTabs.TRACKS)), emptyList())
        val t = s.getChannelTabExtractor(h).apply { fetchPage() }; var p = t.initialPage
        while (p.hasNextPage()) p = t.getPage(p.nextPage)
        assertTrue(d.requests.filter { Regex("/(lessons|clips|lectures|seremons)\\?").containsMatchIn(it) }.all { it.contains("sheikh-name=1710") })
        assertTrue(d.requests.none { it.startsWith(KalelmUrls.ARCHIVE) })
    }
    @Test fun `stream uses fresh metadata real speaker attribution and no invented timings or recording date`() {
        val info = StreamInfo.getInfo(stream())
        assertEquals("الدرس & 1", info.name); assertEquals(MediaFormat.MP3, info.audioStreams.single().format)
        assertEquals("الشيخ التجريبي", info.uploaderName); assertEquals(KalelmUrls.url("term/sheikh-name/1710"), info.uploaderUrl)
        assertTrue(info.description.content.contains("وصف رسمي")); assertFalse(info.description.content.contains("hidden-script"))
        assertEquals(-1L, info.duration); assertNull(info.uploadDate); assertTrue(info.subtitles.isEmpty())
        stream(); assertEquals(2, d.requests.size)
        val archive = stream("content/archive/quran/1"); assertTrue(archive.description.content.contains("أرشيف")); assertEquals(PUBLISHER, archive.uploaderName)
    }
    @Test fun `private protected mismatched and unsupported recordings never become playback sources`() {
        d.override = { JsonWriter.string(post(1).apply { put("status", "future") }) }
        assertThrows(ContentNotAvailableException::class.java) { stream() }
        d.override = { JsonWriter.string(post(1).apply { getObject("content").put("protected", true) }) }
        assertThrows(ContentNotAvailableException::class.java) { stream() }
        d.override = { JsonWriter.string(post(3)) }; assertThrows(ParsingException::class.java) { stream() }
        d.override = null; assertThrows(ContentNotAvailableException::class.java) { stream("content/current/lessons/2") }
    }
    @Test fun `direct official MP3 restoration needs no metadata and never invents a lesson identity`() {
        val url = "https://drosuae.com/Download/quran/a%26b/114.mp3"
        val e = s.getStreamExtractor(url).apply { fetchPage() }
        assertEquals(url, e.url); assertEquals(url, e.audioStreams.single().content); assertEquals(0, d.requests.size)
    }
    @Test fun `filtered empty pages continue within a finite scan rather than silently truncating`() {
        d.pages = "6"
        d.override = { url -> val n = KalelmUrls.query(java.net.URI(url).rawQuery)["page"]!!.toInt(); JsonWriter.string(JsonArray().apply { if (n == 5) add(post(99)) else add(post(2)) }) }
        val k = s.kioskList.getExtractorById("الدروس العلمية", null).apply { fetchPage() }
        assertEquals(1, k.initialPage.items.size); assertEquals(5, d.requests.size)
        d.override = { JsonWriter.string(JsonArray().apply { add(post(2)) }) }; d.pages = "100"
        val fresh = KalelmService(56789)
        assertThrows(ExtractionException::class.java) { fresh.kioskList.getExtractorById("الدروس العلمية", null).fetchPage() }
    }
    @Test fun `duplicate boundaries are removed without changing server page advancement`() {
        d.override = { url ->
            val n = KalelmUrls.query(java.net.URI(url).rawQuery)["page"]!!.toInt()
            JsonWriter.string(JsonArray().apply { for (id in when (n) { 1 -> 1..20; 2 -> 20..39; else -> 40..42 }) add(post(id)) })
        }
        val k = s.kioskList.getExtractorById("الدروس العلمية", null).apply { fetchPage() }
        val a = k.initialPage; val b = k.getPage(saved(a.nextPage)); val c = k.getPage(saved(b.nextPage))
        assertEquals(41, (a.items + b.items + c.items).map { it.url }.distinct().size)
        assertEquals(41, a.items.size + b.items.size + c.items.size); assertFalse(c.hasNextPage())
    }
    @Test fun `public taxonomy slugs resolve to verified cold term metadata and canonical tabs`() {
        val c = s.getChannelExtractor("https://kalelm.com/sheikh-name/term-1710/").apply { fetchPage() }
        assertEquals("term/sheikh-name/1710", c.id)
        assertTrue(c.tabs.all { it.id == "term/sheikh-name/1710" })
        d.override = { JsonWriter.string(JsonArray().apply { add(term(1710, "sheikh-name")) }) }
        assertThrows(ParsingException::class.java) { s.getChannelExtractor("https://kalelm.com/sheikh-name/other/").fetchPage() }
    }
    @Test fun `pagination headers are required and malformed JSON is not cached`() {
        d.pages = "bad"; assertThrows(ParsingException::class.java) { search(section = 1) }
        d.pages = null; d.override = { "not JSON" }; assertThrows(ParsingException::class.java) { search(section = 1) }
        d.override = null; assertTrue(search(section = 1).initialPage.items.isNotEmpty())
    }
    @Test fun `bounded streaming closes success declared oversize streamed oversize and errors`() {
        stream(); assertEquals(1, d.closed.get())
        d.length = "4194305"; assertThrows(ParsingException::class.java) { stream() }
        d.length = null; d.stream = ByteArrayInputStream(ByteArray(4194305) { 32 }); assertThrows(ParsingException::class.java) { stream() }
        d.stream = null; d.status = 404; assertThrows(ContentNotAvailableException::class.java) { stream() }
        assertEquals(4, d.closed.get())
    }
    @Test fun `TTL LRU and per origin cooldown stay local without blocking the other site`() {
        var now = 1000L; val api = KalelmApi { now }
        api.posts("current", "lessons", 1, "", d); api.posts("current", "lessons", 1, "", d); assertEquals(1, d.requests.size)
        now += 300001; api.posts("current", "lessons", 1, "", d); assertEquals(2, d.requests.size)
        for (n in 1..17) api.posts("current", "clips", 1, "سؤال $n", d)
        api.posts("current", "lessons", 1, "", d); assertEquals(20, d.requests.size)
        d.status = 429; assertThrows(ExtractionException::class.java) { api.detail("content/current/lessons/1", d) }
        val count = d.requests.size; assertThrows(ExtractionException::class.java) { api.detail("content/current/lessons/1", d) }; assertEquals(count, d.requests.size)
        d.status = 200; api.posts("archive", "quran", 1, "", d); assertEquals(count + 1, d.requests.size)
        now += 2001; api.detail("content/current/lessons/1", d)
    }
    @Test fun `cached browsing remains available while a different network request is blocked`() {
        val api = KalelmApi(); api.posts("current", "lessons", 1, "", d)
        val entered = CountDownLatch(1); val release = CountDownLatch(1); val executor = Executors.newSingleThreadExecutor()
        d.before = { if (it.contains("/clips?")) { entered.countDown(); check(release.await(3, TimeUnit.SECONDS)) } }
        try {
            val pending = executor.submit { api.posts("current", "clips", 1, "", d) }
            assertTrue(entered.await(2, TimeUnit.SECONDS)); assertEquals(19, api.posts("current", "lessons", 1, "", d).rows.size)
            release.countDown(); pending.get(3, TimeUnit.SECONDS)
        } finally { release.countDown(); executor.shutdownNow() }
    }
}
