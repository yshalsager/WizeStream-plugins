/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binbaz

import java.io.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.StreamingService.LinkType
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.linkhandler.ChannelTabs
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfo

class BinBazTest {
    private lateinit var d: FixtureDownloader
    private lateinit var s: BinBazService
    @Before fun setup() { d = FixtureDownloader(); NewPipe.init(d); s = BinBazService(56789) }
    private fun search(q: String = "الصلاة", mode: Int = 0) = s.getSearchExtractor(s.searchQHFactory.fromQuery(q, listOf(FilterItem(mode, "mode")), emptyList())).apply { fetchPage() }
    private fun playlist() = s.getPlaylistExtractor(BinBazUrls.url("series/87")).apply { fetchPage() }
    private fun stream() = s.getStreamExtractor(BinBazUrls.url("fatwas/1")).apply { fetchPage() }
    private fun saved(page: Page): Page {
        val out = ByteArrayOutputStream().also { b -> ObjectOutputStream(b).use { it.writeObject(page) } }
        return ObjectInputStream(ByteArrayInputStream(out.toByteArray())).use { it.readObject() as Page }
    }
    @Test fun `full slug and explicit reference links share identity without confusing legacy bare numeric routes`() {
        for (key in listOf("fatwas/4177", "audios/187", "series/87", "root", "section/fatwas/2", "section/audios/1")) assertEquals(key, BinBazUrls.key(BinBazUrls.url(key)))
        val h = s.streamLHFactory.fromUrl("${BinBazUrls.BASE}/fatwas/4177/هل-يجب-الأذان")
        assertEquals("fatwas/4177", h.id); assertEquals("${BinBazUrls.BASE}/byreference/fatwas/4177", h.url)
        assertEquals(LinkType.NONE, s.getLinkTypeByUrl("${BinBazUrls.BASE}/fatwas/4177"))
        assertEquals(LinkType.PLAYLIST, s.getLinkTypeByUrl("${BinBazUrls.BASE}/audios/series/87/title"))
        assertEquals(LinkType.CHANNEL, s.getLinkTypeByUrl(BinBazUrls.BASE))
        assertEquals(FEED_LABELS.values.toSet(), s.kioskList.availableKiosks); assertEquals(0, d.requests.size)
    }
    @Test fun `URL handling rejects foreign origins credentials unsafe media and malformed references`() {
        for (url in listOf("http://binbaz.org.sa/byreference/fatwas/1", "https://binbaz.org.sa.evil/byreference/fatwas/1", "https://binbaz.org.sa@evil/byreference/fatwas/1", "${BinBazUrls.BASE}:443/byreference/fatwas/1", "${BinBazUrls.BASE}/byreference/fatwas/0", "${BinBazUrls.BASE}/byreference/audios/01", "${BinBazUrls.BASE}/byreference/fatwas/1?fake=1", "https://files.zadapps.info/other/a.mp3", "https://files.zadapps.info/binbaz.org.sa/../a.mp3", "https://files.zadapps.info/binbaz.org.sa/%252e/a.mp3", "https://files.zadapps.info/binbaz.org.sa/a.mp3?q=1", "file:///a.mp3")) assertEquals(url, LinkType.NONE, s.getLinkTypeByUrl(url))
        for (path in listOf("/fatwas/1/..", "/fatwas/1/%2e%2e", "/fatwas/1/a%2fb")) assertNull(BinBazUrls.key(BinBazUrls.BASE + path))
        val media = "https://files.zadapps.info/binbaz.org.sa/dros%26mohadrat/a.mp3"
        assertEquals(media, s.streamLHFactory.fromUrl(media).url)
        assertThrows(ParsingException::class.java) { BinBazUrls.url("fatwas/01") }
        assertFalse(s.channelTabLHFactory.acceptUrl("${BinBazUrls.BASE}/audios/kind/1#tracks"))
    }
    @Test fun `main DOM results exclude sidebar and retain every returned row without detail fanout`() {
        val rows = s.site.list("section/fatwas/2", BinBazUrls.url("section/fatwas/2"), d)
        assertEquals(15, rows.items.size); assertEquals("fatwas/1", rows.items.first().key); assertEquals("fatwas/15", rows.items.last().key)
        assertFalse(rows.items.any { it.key == "fatwas/999" }); assertEquals(1, d.requests.size)
    }
    @Test fun `official audio collection pages may omit the title tag without losing their known section label`() {
        d.override = { html(BinBazUrls.url("section/audios/1"), "", card("audios/series", 87)) }
        val data = s.site.list("section/audios/1", BinBazUrls.url("section/audios/1"), d)
        assertEquals("شروح الكتب", data.title); assertEquals("series/87", data.items.single().key)
    }
    @Test fun `series pagination retains full canonical slug URLs through cold serialized continuation`() {
        val p = playlist(); val a = p.initialPage; assertEquals(-1L, p.streamCount)
        assertTrue(a.nextPage.url.contains("/audios/series/87/series-title?page=2"))
        val b = s.getPlaylistExtractor(p.url).getPage(saved(a.nextPage)); val c = p.getPage(saved(b.nextPage))
        assertEquals(32, (a.items + b.items + c.items).map { it.url }.distinct().size)
        assertEquals(BinBazUrls.url("audios/16"), b.items.first().url); assertFalse(c.hasNextPage())
        assertTrue(d.requests.none { it.contains("/byreference/") && it.contains("page=") })
        assertThrows(ParsingException::class.java) { p.getPage(Page("https://evil/?page=2", "series/87")) }
        assertThrows(ParsingException::class.java) { s.getPlaylistExtractor(BinBazUrls.url("series/88")).getPage(a.nextPage) }
        assertThrows(ParsingException::class.java) { BinBazUrls.listUrl("${p.url}?page=2", "series/87") }
    }
    @Test fun `search uses reference not internal id and honors configured ten result pagination`() {
        val e = search(); val a = e.initialPage
        assertEquals(10, a.items.size); assertEquals(BinBazUrls.url("fatwas/1"), a.items.first().url)
        val b = e.getPage(saved(a.nextPage)); val c = e.getPage(b.nextPage)
        assertEquals(22, (a.items + b.items + c.items).map { it.url }.distinct().size); assertFalse(c.hasNextPage())
        assertEquals(4, d.requests.size); assertTrue(d.requests.all { it.contains("/api/search") })
        search(); assertEquals(4, d.requests.size)
        val series = search("البخاري", 2).initialPage.items
        assertTrue(series.all { it is PlaylistInfoItem }); assertEquals(BinBazUrls.url("series/87"), series.first().url)
        assertEquals(BinBazUrls.url("audios/1"), search("الصلاة", 1).initialPage.items.first().url)
    }
    @Test fun `search escapes query and rejects cursors from another query or mode`() {
        val q = "حكم & \"الصلاة\""; val a = search(q)
        assertTrue(d.requests.last().contains("q=" + BinBazUrls.encode(q)))
        assertThrows(ParsingException::class.java) { search("الصيام").getPage(a.initialPage.nextPage) }
        assertThrows(ParsingException::class.java) { search(q, 1).getPage(a.initialPage.nextPage) }
        assertTrue(search("ص").initialPage.items.isEmpty())
    }
    @Test fun `root sections and book directories are typed and locally pinnable`() {
        val root = s.getChannelExtractor(BinBazUrls.BASE).apply { fetchPage() }
        assertEquals(AUTHOR, root.name); assertEquals(1, root.tabs.size)
        val rows = s.getChannelTabExtractor(root.tabs.single()).apply { fetchPage() }.initialPage.items
        assertEquals(5, rows.size); assertTrue(rows.all { it is ChannelInfoItem }); assertEquals(0, d.requests.size)
        val books = s.getChannelExtractor(BinBazUrls.url("section/audios/1")).apply { fetchPage() }
        assertEquals(ChannelTabs.PLAYLISTS, books.tabs.single().contentFilters.single().name)
        val series = s.getChannelTabExtractor(books.tabs.single()).apply { fetchPage() }.initialPage
        assertEquals(15, series.items.size); assertTrue(series.items.all { it is PlaylistInfoItem }); assertTrue(series.hasNextPage())
        assertEquals(3, search("", 2).initialPage.items.size)
    }
    @Test fun `audio section feeds paginate real series instead of stopping at three samples`() {
        val k = s.kioskList.getExtractorById("شروح الكتب — مختارات", null).apply { fetchPage() }
        assertEquals("شروح الكتب", k.name)
        assertEquals(30, k.initialPage.items.size); assertTrue(k.initialPage.hasNextPage()); assertEquals(3, d.requests.size)
        assertTrue(d.requests.none { it.contains("/byreference/audios/") && !it.contains("/series/") })
        assertEquals(15, s.kioskList.getExtractorById("نور على الدرب", null).apply { fetchPage() }.initialPage.items.size)
    }
    @Test fun `stream descriptions contain official question and answer with no manufactured timings or import dates`() {
        val info = StreamInfo.getInfo(stream())
        assertEquals("عنوان التسجيل", info.name); assertEquals(MediaFormat.MP3, info.audioStreams.single().format)
        assertTrue(info.description.content.contains("السؤال: سؤال رسمي")); assertTrue(info.description.content.contains("جواب & توضيح")); assertFalse(info.description.content.contains("hidden-script"))
        assertEquals(-1L, info.duration); assertNull(info.uploadDate); assertTrue(info.subtitles.isEmpty())
        stream(); assertEquals(2, d.requests.size)
        val audio = s.getStreamExtractor(BinBazUrls.url("audios/187")).apply { fetchPage() }
        assertEquals("عنوان التسجيل", audio.name); assertTrue(audio.audioStreams.single().content.endsWith("/187.mp3"))
        assertTrue(audio.description.content.contains("جواب & توضيح")); assertFalse(audio.description.content.contains("hidden-script")); assertFalse(audio.description.content.contains("السؤال: سؤال رسمي"))
    }
    @Test fun `text only fatwas and mismatched canonical identity fail explicitly without fake audio`() {
        d.override = { html("${BinBazUrls.BASE}/fatwas/1/title", "نص", "<article class='fatwa'><h1 class='article-title'>نص فقط</h1></article>") }
        assertThrows(ContentNotAvailableException::class.java) { stream() }
        d.override = { html("${BinBazUrls.BASE}/fatwas/2/title", "نص", "") }
        assertThrows(ParsingException::class.java) { stream() }
    }
    @Test fun `direct official MP3 restoration performs no API request and preserves encoded ampersands`() {
        val url = "https://files.zadapps.info/binbaz.org.sa/dros%26mohadrat/a.mp3"
        val e = s.getStreamExtractor(url).apply { fetchPage() }
        assertEquals(url, e.url); assertEquals(url, e.audioStreams.single().content); assertEquals(0, d.requests.size)
    }
    @Test fun `unsupported only pages are scanned beyond SDK retry boundary with an explicit finite limit`() {
        var calls = 0
        val result = paged("owner", null, { calls++; Entries("", if (calls < 5) emptyList() else listOf(Entry("fatwas/1", "درس")), if (calls < 6) "next" else null) }) { s.audioItem(it) }
        assertEquals(5, calls); assertEquals(1, result.items.size)
        calls = 0
        assertThrows(ExtractionException::class.java) { paged("owner", null, { calls++; Entries("", emptyList(), "next") }) { s.audioItem(it) } }
        assertEquals(5, calls)
    }
    @Test fun `duplicate boundary entries stay suppressed across saved pages`() {
        val a = paged("owner", null, { Entries("", listOf(Entry("audios/1", "أ")), "next") }) { s.audioItem(it) }
        val b = paged("owner", saved(a.nextPage), { Entries("", listOf(Entry("audios/1", "أ"), Entry("audios/2", "ب")), null) }) { s.audioItem(it) }
        assertEquals(1, b.items.size); assertEquals(BinBazUrls.url("audios/2"), b.items.single().url)
    }
    @Test fun `bounded streaming closes success declared oversize streamed oversize and malformed JSON`() {
        s.site.search("الصلاة", "fatwa", 1, d); assertEquals(2, d.closed.get())
        d.length = "4194305"; assertThrows(ParsingException::class.java) { BinBazSite().search("الصلاة", "fatwa", 1, d) }
        d.length = null; d.stream = ByteArrayInputStream(ByteArray(4194305) { 32 }); assertThrows(ParsingException::class.java) { BinBazSite().search("الصلاة", "fatwa", 1, d) }
        d.stream = null; d.override = { "not JSON" }; assertThrows(ParsingException::class.java) { BinBazSite().search("الصلاة", "fatwa", 1, d) }
        assertEquals(5, d.closed.get())
    }
    @Test fun `cache TTL LRU cooldown and invalid responses remain bounded and retryable`() {
        var now = 1000L; val site = BinBazSite { now }
        site.list("section/fatwas/2", BinBazUrls.url("section/fatwas/2"), d); site.list("section/fatwas/2", BinBazUrls.url("section/fatwas/2"), d); assertEquals(1, d.requests.size)
        now += 300001; site.list("section/fatwas/2", BinBazUrls.url("section/fatwas/2"), d); assertEquals(2, d.requests.size)
        for (n in 1..17) site.search("سؤال $n", "fatwa", 1, d)
        val count = d.requests.size; site.list("section/fatwas/2", BinBazUrls.url("section/fatwas/2"), d); assertEquals(count + 1, d.requests.size)
        d.status = 429; assertThrows(ExtractionException::class.java) { site.search("جديد", "fatwa", 1, d) }
        val limited = d.requests.size; assertThrows(ExtractionException::class.java) { site.search("جديد", "fatwa", 1, d) }; assertEquals(limited, d.requests.size)
        now += 2001; d.status = 200; site.search("جديد", "fatwa", 1, d)
        val retry = BinBazSite(); d.override = { "bad" }; assertThrows(ParsingException::class.java) { retry.search("الصلاة", "fatwa", 1, d) }
        d.override = null; assertTrue(retry.search("الصلاة", "fatwa", 1, d).items.isNotEmpty())
    }
    @Test fun `no network IO is held under the cache lock`() {
        val site = BinBazSite(); site.list("section/fatwas/2", BinBazUrls.url("section/fatwas/2"), d)
        val entered = CountDownLatch(1); val release = CountDownLatch(1); val executor = Executors.newSingleThreadExecutor()
        d.before = { if (it.contains("/byreference/")) { entered.countDown(); check(release.await(3, TimeUnit.SECONDS)) } }
        try {
            val pending = executor.submit { site.list("series/87", BinBazUrls.url("series/87"), d) }
            assertTrue(entered.await(2, TimeUnit.SECONDS)); assertEquals(15, site.list("section/fatwas/2", BinBazUrls.url("section/fatwas/2"), d).items.size)
            release.countDown(); pending.get(3, TimeUnit.SECONDS)
        } finally { release.countDown(); executor.shutdownNow() }
    }
}
