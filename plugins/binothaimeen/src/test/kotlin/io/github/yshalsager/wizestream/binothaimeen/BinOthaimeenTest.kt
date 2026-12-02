/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binothaimeen

import com.grack.nanojson.JsonObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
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

class BinOthaimeenTest {
    private lateinit var d: FixtureDownloader
    private lateinit var s: BinOthaimeenService
    @Before fun setup() { d = FixtureDownloader(); NewPipe.init(d); s = BinOthaimeenService(56789) }
    private fun search(q: String = "الصلاة", mode: Int = 0) = s.getSearchExtractor(s.searchQHFactory.fromQuery(q, listOf(FilterItem(mode, "mode")), emptyList())).apply { fetchPage() }
    private fun playlist(id: String = LEAF) = s.getPlaylistExtractor(BinOthaimeenUrls.url("playlist/section/$id")).apply { fetchPage() }
    private fun tab(id: String, tab: String) = s.getChannelTabExtractor(s.channelTabLHFactory.fromQuery(id, listOf(FilterItem(-1, tab)), emptyList())).apply { fetchPage() }
    private fun stream() = s.getStreamExtractor(BinOthaimeenUrls.url("audio/${uuid(1)}")).apply { fetchPage() }
    private fun saved(page: Page): Page {
        val out = ByteArrayOutputStream().also { b -> ObjectOutputStream(b).use { it.writeObject(page) } }
        return ObjectInputStream(ByteArrayInputStream(out.toByteArray())).use { it.readObject() as Page }
    }
    @Test fun `canonical recording identity is independent of collection context and factories are local`() {
        val canonical = "audio/${uuid(1)}"
        assertEquals(canonical, s.streamLHFactory.fromUrl("binothaimeen://$canonical/$LEAF").id)
        assertEquals(canonical, s.streamLHFactory.fromUrl("${BinOthaimeenUrls.BASE}/ar/voice_library/lessonDetails/القسم/الصوت/${uuid(1)}/الصوت?CategoryTree=true").id)
        assertEquals("section/$LEAF", s.channelLHFactory.fromUrl("${BinOthaimeenUrls.BASE}/ar/voice_library/الأقسام/المرأة/lesson/$LEAF").id)
        assertEquals("section/$LEAF", s.channelLHFactory.fromUrl("${BinOthaimeenUrls.BASE}/ar/voice_library/sectionDetails/الأول/الثاني/الثالث/$LEAF").id)
        for (key in listOf("root", "section/$LEAF", canonical, "playlist/section/$LEAF")) assertEquals(key, BinOthaimeenUrls.key(BinOthaimeenUrls.url(key)))
        assertEquals(LinkType.CHANNEL, s.getLinkTypeByUrl(BinOthaimeenUrls.BASE))
        assertEquals(LinkType.STREAM, s.getLinkTypeByUrl("${BinOthaimeenUrls.SOUND}/storage/test/1.mp3"))
        assertEquals(FEED_LABELS.values.toSet(), s.kioskList.availableKiosks)
        assertEquals(0, d.requests.size)
    }
    @Test fun `URL handling rejects foreign origins credentials traversal and malformed identifiers`() {
        for (url in listOf("http://sounds.binothaimeen.net/storage/a.mp3", "https://sounds.binothaimeen.net.evil/storage/a.mp3", "https://sounds.binothaimeen.net@evil/storage/a.mp3", "https://sounds.binothaimeen.net:443/storage/a.mp3", "${BinOthaimeenUrls.SOUND}/storage/%252e/a.mp3", "${BinOthaimeenUrls.SOUND}/storage/../a.mp3", "${BinOthaimeenUrls.SOUND}/storage/%2f/a.mp3", "${BinOthaimeenUrls.SOUND}/storage/a.mp3?q=1", "binothaimeen://audio/not-a-uuid", "binothaimeen://section/$LEAF/extra", "file:///a.mp3")) assertEquals(url, LinkType.NONE, s.getLinkTypeByUrl(url))
        assertEquals(LinkType.NONE, s.getLinkTypeByUrl("${BinOthaimeenUrls.BASE}/ar/voice_library/الفتاوى/فتاوى_المرأة/lesson/c1e5e0d7-f3e1-49e4-8e93-d74beecec709?CategoryTree=true"))
        assertThrows(ParsingException::class.java) { BinOthaimeenUrls.url("audio/not-a-uuid") }
        assertNull(BinOthaimeenUrls.media("/storage/a.m3u8"))
    }
    @Test fun `root directories preserve nested folders and cold section detail gives its own title`() {
        val roots = tab("root", ChannelTabs.CHANNELS).initialPage.items
        assertEquals(2, roots.size); assertTrue(roots.all { it is ChannelInfoItem })
        val nested = s.getChannelExtractor(BinOthaimeenUrls.url("section/$ROOT")).apply { fetchPage() }
        assertEquals("قسم تجريبي", nested.name)
        assertEquals(listOf(ChannelTabs.CHANNELS, ChannelTabs.PLAYLISTS), nested.tabs.map { it.contentFilters.single().name })
        assertEquals(LEAF, BinOthaimeenUrls.key(tab("section/$ROOT", ChannelTabs.CHANNELS).initialPage.items.single().url)!!.substringAfter('/'))
        assertThrows(ContentNotAvailableException::class.java) { playlist(ROOT) }
    }
    @Test fun `only actual direct collections are exposed as playlists and empty folders remain browsable`() {
        val items = tab("root", ChannelTabs.PLAYLISTS).initialPage.items
        assertEquals(1, items.size); assertTrue(items.single() is PlaylistInfoItem)
        assertEquals(1, tab("section/$LEAF", ChannelTabs.PLAYLISTS).initialPage.items.size)
        assertEquals(listOf(ChannelTabs.CHANNELS), tabs(section(lessons = 0)))
    }
    @Test fun `pagination removes boundary duplicate without changing server advancement after serialization`() {
        val p = playlist(); val a = p.initialPage
        assertEquals(-1L, p.streamCount)
        val b = s.getPlaylistExtractor(p.url).getPage(saved(a.nextPage))
        val c = p.getPage(saved(b.nextPage))
        val all = a.items + b.items + c.items
        assertEquals(42, all.size); assertEquals(42, all.map { it.url }.distinct().size)
        assertEquals(BinOthaimeenUrls.url("audio/${uuid(21)}"), b.items.first().url)
        assertFalse(c.hasNextPage())
        assertThrows(ParsingException::class.java) { p.getPage(Page("https://evil/#page=2")) }
        assertThrows(ParsingException::class.java) { s.getPlaylistExtractor(BinOthaimeenUrls.url("playlist/section/$ROOT")).getPage(a.nextPage) }
    }
    @Test fun `audio search POST is escaped paginated cached and never fetches card details`() {
        val q = "حكم \"الصلاة\" & سؤال"
        val e = search(q); val a = e.initialPage; val b = e.getPage(saved(a.nextPage)); val c = e.getPage(b.nextPage)
        assertEquals(42, (a.items + b.items + c.items).map { it.url }.distinct().size)
        assertEquals(listOf(1, 2, 3), d.posts.map { it.getInt("page") })
        assertTrue(d.posts.all { it.getString("searchTerm") == q && it.getString("type") == "audios" })
        search(q); assertEquals(3, d.requests.size)
    }
    @Test fun `sparse pages continue beyond SDK retry boundary but remain bounded`() {
        val row = audio(1)
        val result = paged("owner", null, { n -> ApiPage(if (n < 5) emptyList() else listOf(row), if (n < 6) n + 1 else null) }) { s.audioItem(it) }
        assertEquals(1, result.items.size); assertTrue(result.nextPage.url.endsWith("page=6"))
        var calls = 0
        assertThrows(ExtractionException::class.java) { paged("owner", null, { n -> calls++; ApiPage(emptyList(), n + 1) }) { s.audioItem(it) } }
        assertEquals(5, calls)
    }
    @Test fun `duplicate only continuation retains seen IDs and skips to the next unique page`() {
        val a = paged("owner", null, { ApiPage(listOf(audio(1)), 2) }) { s.audioItem(it) }
        val b = paged("owner", saved(a.nextPage), { n -> ApiPage(listOf(audio(if (n < 5) 1 else 2)), if (n < 5) n + 1 else null) }) { s.audioItem(it) }
        assertEquals(BinOthaimeenUrls.url("audio/${uuid(2)}"), b.items.single().url)
        assertFalse(b.hasNextPage())
    }
    @Test fun `fresh MP3 details provide readable permitted text without inventing timestamps or transcripts`() {
        val e = stream(); val info = StreamInfo.getInfo(e)
        assertEquals("تسجيل 1", info.name); assertEquals(MediaFormat.MP3, info.audioStreams.single().format)
        assertEquals("${BinOthaimeenUrls.SOUND}/storage/test/1.mp3", info.audioStreams.single().content)
        assertTrue(info.description.content.contains("السؤال & الجواب")); assertFalse(info.description.content.contains("hidden-"))
        assertEquals(-1L, info.duration); assertNull(info.uploadDate); assertTrue(info.subtitles.isEmpty())
        assertTrue(info.relatedItems.any { it is PlaylistInfoItem })
        stream(); assertEquals(2, d.requests.size)
        val hidden = audio(1).apply { getObject("objective").put("text_display", false) }
        assertEquals("", text(hidden))
    }
    @Test fun `unsupported and mismatched details fail rather than manufacturing playback`() {
        d.override = { _, _ -> detail(audio(2)) }
        assertThrows(ParsingException::class.java) { stream() }
        d.override = { _, _ -> detail(audio(1).apply { put("certificate_url", "https://evil/a.mp3") }) }
        assertThrows(ContentNotAvailableException::class.java) { stream() }
    }
    @Test fun `direct official MP3 restores without network or fabricated lesson metadata`() {
        val url = "${BinOthaimeenUrls.SOUND}/storage/test/1.mp3"
        val e = s.getStreamExtractor(url).apply { fetchPage() }
        assertEquals(url, e.url); assertEquals(url, e.audioStreams.single().content)
        assertEquals(-1L, e.length); assertEquals(0, d.requests.size)
    }
    @Test fun `bounded reads close on success declared oversize streamed oversize and malformed JSON`() {
        s.api.roots(1, d); assertEquals(1, d.closed.get())
        d.length = "4194305"
        assertThrows(ParsingException::class.java) { BinOthaimeenApi().roots(1, d) }
        d.length = null; d.stream = ByteArrayInputStream(ByteArray(4194305) { 32 })
        assertThrows(ParsingException::class.java) { BinOthaimeenApi().roots(1, d) }
        d.stream = null; d.override = { _, _ -> "not JSON" }
        assertThrows(ParsingException::class.java) { BinOthaimeenApi().roots(1, d) }
        assertEquals(4, d.closed.get())
    }
    @Test fun `search permits absent success flag but rejects explicit failures and the audio API requires it`() {
        d.override = { _, _ -> envelope(emptyList()).replace("\"success\":true", "\"success\":false") }
        assertThrows(ExtractionException::class.java) { search() }
        d.override = { _, _ -> envelope(emptyList()).replace("\"success\":true,", "") }
        assertThrows(ExtractionException::class.java) { s.api.roots(1, d) }
        assertTrue(search().initialPage.items.isEmpty())
    }
    @Test fun `TTL LRU and per origin cooldown are service local and never cache failures`() {
        var now = 1000L; val api = BinOthaimeenApi { now }
        api.roots(1, d); api.roots(1, d); assertEquals(1, d.requests.size)
        now += 300001; api.roots(1, d); assertEquals(2, d.requests.size)
        for (n in 1..17) api.search("سؤال $n", 1, d)
        api.roots(1, d); assertEquals(20, d.requests.size)
        d.status = 429
        assertThrows(ExtractionException::class.java) { api.search("جديد", 1, d) }
        val count = d.requests.size
        assertThrows(ExtractionException::class.java) { api.search("جديد", 1, d) }
        assertEquals(count, d.requests.size)
        d.status = 200; api.lesson(uuid(1), d)
        now += 2001; api.search("جديد", 1, d)
        assertEquals(count + 2, d.requests.size)
    }
    @Test fun `cache does not hold a lock while another request performs network IO`() {
        val api = BinOthaimeenApi(); api.roots(1, d)
        val entered = CountDownLatch(1); val release = CountDownLatch(1); val executor = Executors.newSingleThreadExecutor()
        d.before = { if (it.contains("/children/")) { entered.countDown(); check(release.await(3, TimeUnit.SECONDS)) } }
        try {
            val pending = executor.submit { api.children(ROOT, 1, d) }
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            assertEquals(2, api.roots(1, d).rows.size)
            release.countDown(); pending.get(3, TimeUnit.SECONDS)
        } finally { release.countDown(); executor.shutdownNow() }
    }
}
