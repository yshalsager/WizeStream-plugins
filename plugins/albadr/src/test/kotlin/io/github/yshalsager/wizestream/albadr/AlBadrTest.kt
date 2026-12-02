/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.albadr

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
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
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class AlBadrTest {
    private lateinit var d: FixtureDownloader
    private lateinit var s: AlBadrService
    @Before fun setup() { d = FixtureDownloader(); NewPipe.init(d); s = AlBadrService(56789) }
    private fun search(q: String = "", mode: Int = 0) = s.getSearchExtractor(s.searchQHFactory.fromQuery(q, listOf(FilterItem(mode, "mode")), emptyList())).apply { fetchPage() }
    private fun playlist() = s.getPlaylistExtractor("${AlBadrUrls.BASE}/sub/33").apply { fetchPage() }
    private fun stream(slug: String = "rec1") = s.getStreamExtractor("${AlBadrUrls.BASE}/detail/$slug").apply { fetchPage() }
    @Suppress("UNCHECKED_CAST") private fun <T> saved(value: T): T {
        val out = ByteArrayOutputStream().also { b -> ObjectOutputStream(b).use { it.writeObject(value) } }
        return ObjectInputStream(ByteArrayInputStream(out.toByteArray())).use { it.readObject() as T }
    }
    private fun mixlr() = JsonParser.`object`().from(fixtureLive(true))
    @Test fun `manifest keeps host identity audio capability and five local feeds including main live entry`() {
        val json = JsonParser.`object`().from(javaClass.getResource("/plugin.json")!!.readText())
        val entry = Class.forName(json.getString("entryClass")).getConstructor().newInstance() as WizeStreamPlugin
        val service = entry.createService(12345, object : WizeStreamPluginContext {
            override fun getPluginId() = json.getString("pluginId")
            override fun getPreferences() = MemoryPreferences()
            override fun getProfileId() = "test-profile"
            override fun getHostVersionCode() = 1056000
            override fun getHostVersionName() = "1.56.0"
        })
        assertEquals(12345, service.serviceId); assertEquals("AlBadr", service.serviceInfo.name)
        assertEquals(listOf("AUDIO"), service.serviceInfo.mediaCapabilities.map { it.name })
        assertEquals(3, service.searchQHFactory.availableContentFilter.filterGroups.single().filterItems.size)
        assertEquals(FEEDS.values.toSet(), service.kioskList.availableKiosks)
        assertTrue("البث المباشر" in service.kioskList.availableKiosks)
        assertEquals(0, d.requests.size)
    }
    @Test fun `URL handling is local canonical and rejects other origins malformed IDs and traversal`() {
        for (url in listOf("http://al-badr.net/detail/rec1", "https://al-badr.net/detail/rec1/", "albadr://lesson/rec1")) {
            assertEquals("lesson/rec1", s.streamLHFactory.fromUrl(url).id)
            assertEquals("${AlBadrUrls.BASE}/detail/rec1", s.streamLHFactory.fromUrl(url).url)
        }
        assertEquals(LinkType.STREAM, s.getLinkTypeByUrl("${AlBadrUrls.BASE}/streaming"))
        assertEquals(LinkType.PLAYLIST, s.getLinkTypeByUrl("${AlBadrUrls.BASE}/sub/33"))
        assertEquals("series/33", s.playlistLHFactory.fromUrl("https://al-badr.net/sub/33/?q=&page=20").id)
        assertEquals(LinkType.CHANNEL, s.getLinkTypeByUrl("${AlBadrUrls.BASE}/category/9"))
        for (key in listOf("root", "categories", "series", "category/9", "series/33", "lesson/rec1", "live/mixlr", "media/test%2F1.mp3")) assertEquals(key, AlBadrUrls.key(AlBadrUrls.url(key)))
        for (url in listOf("https://al-badr.net.evil/detail/rec1", "https://al-badr.net@evil/detail/rec1", "https://www.al-badr.net:8443/detail/rec1", "https://www.al-badr.net/detail/../rec1", "${AlBadrUrls.BASE}/download/esound/%2e%2e/file.mp3", "${AlBadrUrls.BASE}/download/esound/%252e%252e/file.mp3", "${AlBadrUrls.BASE}/detail/rec1?fake=1", "albadr://lesson/rec1/extra", "albadr://series/0", "albadr://category/999", "file:///test.mp3")) assertEquals(url, LinkType.NONE, s.getLinkTypeByUrl(url))
        assertEquals("media/test%2F1.mp3", s.streamLHFactory.fromUrl("albadr://media/test%2f1.mp3").id)
        assertFalse(s.channelTabLHFactory.acceptUrl("albadr://categories#tracks"))
        assertEquals(0, d.requests.size)
    }
    @Test fun `UTF8 BOM is removed before string based HTML parsing so the real head is preserved`() {
        d.overrides[AlBadrUrls.request("/category/11")] = "\uFEFF" + html("عنوان عربي", "<ul><li><a href='/sub/33'>شرح تجريبي</a></li></ul>")
        assertEquals("عنوان عربي", s.site.document("/category/11", d).title())
        assertEquals("شرح تجريبي", s.site.category("11", d).single().title)
    }
    @Test fun `DOM series rows contain real paired media without sidebar duplicates`() {
        val data = s.site.series("33", 0, d)
        assertEquals(20, data.lessons.size)
        assertEquals("rec1", data.lessons.first().slug); assertEquals("rec20", data.lessons.last().slug)
        assertEquals("${AlBadrUrls.BASE}/download/esound/test/1.mp3", data.lessons.first().audio)
        assertEquals(20, data.next)
        assertTrue(data.lessons.all { it.series == "33" })
        assertTrue(data.lessons.none { it.slug == "sidebar" })
    }
    @Test fun `playlist follows server offsets through complete final page after serialization`() {
        val p = playlist(); val first = p.initialPage
        assertEquals(-1L, p.streamCount)
        assertEquals(20, first.items.size)
        val second = s.getPlaylistExtractor(p.url).getPage(saved(first.nextPage))
        val last = p.getPage(saved(second.nextPage))
        val all = first.items + second.items + last.items
        assertEquals(42, all.size); assertEquals(42, all.map { it.url }.distinct().size)
        assertEquals("${AlBadrUrls.BASE}/detail/rec21", second.items.first().url)
        assertEquals(2, last.items.size); assertFalse(last.hasNextPage())
        assertThrows(ParsingException::class.java) { p.getPage(Page("https://evil/?page=20")) }
        assertThrows(ParsingException::class.java) { p.getPage(Page("${p.url}#offset=0")) }
        assertThrows(ParsingException::class.java) { s.getPlaylistExtractor("${AlBadrUrls.BASE}/sub/34").getPage(first.nextPage) }
    }
    @Test fun `search preserves all twenty rows per server page and avoids detail N plus one`() {
        val a = search("التوحيد"); val first = a.initialPage
        assertEquals(20, first.items.size); assertEquals(1, d.requests.size)
        assertTrue(first.items.all { it is StreamInfoItem })
        val second = search("التوحيد").getPage(saved(first.nextPage))
        val last = a.getPage(second.nextPage)
        assertEquals(42, (first.items + second.items + last.items).map { it.url }.distinct().size)
        assertEquals(3, d.requests.size)
        assertTrue(d.requests.none { it.contains("/detail/") })
    }
    @Test fun `sparse search fills beyond SDK retry boundary or explicitly reports the scan limit`() {
        val q = "sparse"
        for (n in listOf(0, 20, 40, 60)) d.overrides[AlBadrUrls.request("/search/", q, n)] = html("Search", "<ul></ul><div class='pager'><a href='/search/?q=$q&amp;page=${n + 20}'>next</a></div>")
        d.overrides[AlBadrUrls.request("/search/", q, 80)] = html("Search", "<ul><li><a href='/detail/rec42'>result</a></li></ul>")
        assertEquals("${AlBadrUrls.BASE}/detail/rec42", search(q).initialPage.items.single().url)
        d.overrides[AlBadrUrls.request("/search/", q, 80)] = html("Search", "<ul></ul><div class='pager'><a href='/search/?q=$q&amp;page=100'>next</a></div>")
        s = AlBadrService(56789)
        assertThrows(ExtractionException::class.java) { search(q) }
    }
    @Test fun `latest preserves advertised series offset and selected needs only home metadata`() {
        val recent = s.kioskList.defaultKioskExtractor.apply { fetchPage() }
        assertEquals("${AlBadrUrls.BASE}/detail/rec40", recent.initialPage.items.single().url)
        assertTrue(d.requests.any { it.contains("page=20") })
        val requests = d.requests.size
        val selected = s.kioskList.getExtractorById("Selected", null).apply { fetchPage() }
        assertEquals(2, selected.initialPage.items.size)
        assertEquals(requests, d.requests.size)
        assertTrue(selected.initialPage.items.none { (it as StreamInfoItem).streamType == StreamType.AUDIO_LIVE_STREAM })
    }
    @Test fun `lecture and sermon feeds sample all declared collections without injecting live`() {
        for ((name, count) in mapOf("Lectures" to 2, "Sermons" to 9)) {
            val k = s.kioskList.getExtractorById(name, null).apply { fetchPage() }
            // Synthetic collections intentionally share a recording; de-duplicate that exact identity.
            assertEquals(1, k.initialPage.items.size)
            assertEquals(count, d.requests.count { it.contains("/sub/") } - if (name == "Sermons") 2 else 0)
        }
        assertTrue(d.requests.none { it == AlBadrUrls.MIXLR })
    }
    @Test fun `category channels and directory tabs are pinnable typed lists with anchor continuation`() {
        val c = s.getChannelExtractor("${AlBadrUrls.BASE}/category/9").apply { fetchPage() }
        assertEquals("العقيدة", c.name)
        assertEquals(listOf(ChannelTabs.PLAYLISTS), c.tabs.map { it.contentFilters.first().name })
        val t = s.getChannelTabExtractor(c.tabs.single()).apply { fetchPage() }
        val first = t.initialPage; assertEquals(24, first.items.size)
        assertTrue(first.items.all { it is PlaylistInfoItem })
        val second = s.getChannelTabExtractor(c.tabs.single()).getPage(saved(first.nextPage))
        assertEquals("${AlBadrUrls.BASE}/sub/25", second.items.first().url)
        val cats = s.getChannelExtractor("albadr://categories").apply { fetchPage() }
        assertTrue(s.getChannelTabExtractor(cats.tabs.single()).apply { fetchPage() }.initialPage.items.all { it is ChannelInfoItem })
        assertThrows(ParsingException::class.java) { s.getChannelTabExtractor(cats.tabs.single()).getPage(first.nextPage) }
    }
    @Test fun `series and category search expose browse shortcuts without flattening all recordings`() {
        val people = search("", 2).initialPage.items
        assertEquals(9, people.size); assertTrue(people.all { it is ChannelInfoItem }); assertEquals(0, d.requests.size)
        val series = search("شرح", 1).initialPage
        assertEquals(25, series.items.size)
        assertTrue(series.items.drop(1).all { it is PlaylistInfoItem })
        assertTrue(d.requests.all { it.contains("/category/") })
        assertEquals(8, search("", 2).initialPage.items.drop(1).size)
    }
    @Test fun `archived stream info has real metadata unknown duration no fabricated transcript and cached related`() {
        playlist()
        val info = StreamInfo.getInfo(s.getStreamExtractor("${AlBadrUrls.BASE}/detail/rec1"))
        assertEquals("lesson/rec1", info.id); assertEquals("${AlBadrUrls.BASE}/detail/rec1", info.url)
        assertEquals(info.url, info.originalUrl); assertEquals(-1L, info.duration)
        assertEquals(MediaFormat.MP3, info.audioStreams.single().format)
        assertTrue(info.subtitles.isEmpty()); assertTrue(info.streamSegments.isEmpty())
        assertTrue(info.description.content.contains("Official & readable")); assertFalse(info.description.content.contains("do not display"))
        assertTrue(info.relatedItems.any { it is PlaylistInfoItem && it.url.endsWith("/sub/33") })
        assertTrue(info.relatedItems.filterIsInstance<StreamInfoItem>().none { it.url == info.url })
        assertEquals(info.audioStreams.single().content, saved(info).audioStreams.single().content)
        assertEquals(info.id, StreamInfo.getInfo(s.getStreamExtractor(saved(info).url)).id)
    }
    @Test fun `direct MP3 has stable media identity and canonicalizes only when exact lesson association is cached`() {
        val audio = "${AlBadrUrls.BASE}/download/esound/test/1.mp3"
        val direct = s.getStreamExtractor(audio).apply { fetchPage() }
        assertEquals("media/test%2F1.mp3", direct.id); assertEquals(audio, direct.url)
        assertEquals(0, d.requests.size)
        playlist()
        val known = s.getStreamExtractor(audio).apply { fetchPage() }
        assertEquals("lesson/rec1", known.id); assertEquals("${AlBadrUrls.BASE}/detail/rec1", known.url)
        assertEquals(audio, known.audioStreams.single().content)
    }
    @Test fun `main live entry is honest offline and resolves native live audio when public broadcast exists`() {
        val kiosk = s.kioskList.getExtractorById("البث المباشر", null).apply { fetchPage() }
        assertTrue(kiosk.initialPage.items.isEmpty()); assertTrue(kiosk.name.contains("لا يوجد"))
        assertThrows(ContentNotAvailableException::class.java) { s.getStreamExtractor(AlBadrUrls.LIVE).fetchPage() }
        d.mixlr = fixtureLive(true)
        val onair = s.kioskList.getExtractorById("البث المباشر", null).apply { fetchPage() }
        assertEquals(StreamType.AUDIO_LIVE_STREAM, (onair.initialPage.items.single() as StreamInfoItem).streamType)
        assertEquals(onair.id, s.kioskList.getExtractorByUrl(onair.url, null).id)
        val live = StreamInfo.getInfo(s.getStreamExtractor(AlBadrUrls.LIVE))
        assertEquals(StreamType.AUDIO_LIVE_STREAM, live.streamType)
        assertEquals("https://listen.mixlr.com/test-stream", live.audioStreams.single().content)
        assertNull(live.audioStreams.single().format); assertEquals(-1L, live.duration)
        assertEquals(live.url, saved(live).url)
    }
    @Test fun `Mixlr requires exact owner public relationship actual live flag and safe advertised origin`() {
        fun parsed(obj: JsonObject) = liveAudio(obj, "771", "6063850")
        val wrong = mixlr(); wrong.getObject("data").getObject("attributes")["owner_id"] = 1
        assertThrows(ParsingException::class.java) { parsed(wrong) }
        val private = mixlr(); private.getObject("data").getObject("attributes")["private"] = true
        assertNull(parsed(private))
        val missing = mixlr(); missing.getObject("data").getObject("attributes").remove("live")
        assertThrows(ParsingException::class.java) { parsed(missing) }
        val unlinked = mixlr(); unlinked.getObject("data").getObject("relationships").getObject("public_current_broadcasts")["data"] = JsonArray()
        assertNull(parsed(unlinked))
        val old = mixlr(); old.getObject("data").getObject("attributes")["live"] = false
        assertNull(parsed(old))
        for (url in listOf("http://listen.mixlr.com/a", "https://listen.mixlr.com.evil/a", "https://listen.mixlr.com@evil/a", "https://listen.mixlr.com:443/a", "file:///a")) {
            val obj = mixlr(); obj.getArray("included").getObject(1).getObject("attributes")["progressive_stream_url"] = url
            assertThrows(ParsingException::class.java) { parsed(obj) }
        }
        val row = mixlr(); row.getArray("included").getObject(1).getObject("attributes")["access_level"] = "private"
        assertNull(parsed(row))
    }
    @Test fun `missing audio is explicit and malformed documents are not cached as empty content`() {
        val url = "${AlBadrUrls.BASE}/detail/rec1"
        d.overrides[url] = html("Text only", "<h2>No audio</h2>")
        assertThrows(ContentNotAvailableException::class.java) { stream() }
        d.overrides.remove(url); assertTrue(stream().audioStreams.isNotEmpty())
        d.overrides[AlBadrUrls.request("/category/11")] = "<html><title>Error</title><body>try later</body></html>"
        assertThrows(ParsingException::class.java) { s.site.category("11", d) }
        d.overrides[AlBadrUrls.request("/category/11")] = html("Error", "<p>no result container</p>")
        assertThrows(ParsingException::class.java) { s.site.category("11", d) }
        d.overrides.clear(); assertEquals(60, s.site.category("11", d).size)
    }
    @Test fun `bounded body closure errors cooldown and origin isolation hold`() {
        var time = 10_000_000L; val site = AlBadrSite { time }
        val url = AlBadrUrls.request("/category/9")
        d.statuses[url] = 429
        assertThrows(ExtractionException::class.java) { site.category("9", d) }
        assertThrows(ExtractionException::class.java) { site.category("9", d) }
        assertEquals(1, d.requests.size)
        assertNull(site.live(d)); assertEquals(2, d.requests.size)
        time += 2000; d.statuses.clear(); site.category("9", d)
        d.length = (4 * 1024 * 1024 + 1).toString()
        assertThrows(ParsingException::class.java) { site.document("/detail/rec1", d, fresh = true) }
        d.length = null; var bytes = 0
        d.stream = object : InputStream() { override fun read(): Int { bytes++; return 32 } }
        assertThrows(ParsingException::class.java) { site.document("/detail/rec1", d, fresh = true) }
        assertEquals(4 * 1024 * 1024 + 1, bytes)
        d.stream = ByteArrayInputStream("invalid".toByteArray())
        assertThrows(ParsingException::class.java) { site.document("/detail/rec1", d, fresh = true) }
        assertEquals(d.requests.size, d.closed.get()); assertTrue(d.timeouts.all { it == 30000L })
    }
    @Test fun `ten minute LRU is service local and bounded`() {
        var time = 10_000_000L; val site = AlBadrSite { time }
        site.category("9", d); site.category("9", d); assertEquals(1, d.requests.size)
        time += 600000; site.category("9", d); assertEquals(2, d.requests.size)
        for (id in 1..17) site.document("/detail/rec$id", d)
        site.category("9", d); assertEquals(20, d.requests.size)
        AlBadrSite().category("9", d); assertEquals(21, d.requests.size)
    }
    @Test fun `unrelated pending HTML cannot hold playback cache locks`() {
        playlist()
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        d.before = { url -> if (url.contains("/category/11")) { entered.countDown(); check(release.await(15, TimeUnit.SECONDS)) } }
        val pool = Executors.newFixedThreadPool(2)
        try {
            val slow = pool.submit { s.site.category("11", d) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val info = pool.submit<StreamInfo> { StreamInfo.getInfo(s.getStreamExtractor("${AlBadrUrls.BASE}/detail/rec1")) }.get(5, TimeUnit.SECONDS)
            assertEquals(MediaFormat.MP3, info.audioStreams.single().format); assertFalse(slow.isDone)
            release.countDown(); slow.get(5, TimeUnit.SECONDS)
        } finally { release.countDown(); pool.shutdownNow(); assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS)) }
    }
}
