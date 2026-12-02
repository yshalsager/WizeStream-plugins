/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.sunnahwadeha

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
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
import org.schabi.newpipe.extractor.plugin.PluginPreferences
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class SunnahWadehaTest {
    private lateinit var downloader: FixtureDownloader
    private lateinit var service: SunnahWadehaService
    @Before fun setup() { downloader = FixtureDownloader(); NewPipe.init(downloader); service = SunnahWadehaService(45678) }
    private fun details(id: Int) = service.getStreamExtractor(SunnahWadehaUrls.lessonUrl(id.toLong())).apply { fetchPage() }
    private fun search(q: String, mode: Int = 0) = service.getSearchExtractor(service.searchQHFactory.fromQuery(q, listOf(FilterItem(mode, "mode")), emptyList())).apply { fetchPage() }
    private fun many(count: Int) {
        val row = copy(downloader.lessons.getObject(0))
        downloader.lessons.clear()
        for (i in 1..count) downloader.lessons.add(copy(row).apply { put("id", i); put("order", i); put("title", "درس $i") })
    }
    @Suppress("UNCHECKED_CAST") private fun <T> saved(value: T): T {
        val bytes = ByteArrayOutputStream().also { out -> ObjectOutputStream(out).use { it.writeObject(value) } }.toByteArray()
        return ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() as T }
    }

    @Test fun `manifest plugin uses host ID and advertises audio only`() {
        val m = JsonParser.`object`().from(javaClass.getResource("/plugin.json")!!.readText())
        val entry = Class.forName(m.getString("entryClass")).getConstructor().newInstance() as WizeStreamPlugin
        val created = entry.createService(12345, object : WizeStreamPluginContext {
            override fun getPluginId() = m.getString("pluginId")
            override fun getProfileId() = "test"
            override fun getPreferences(): PluginPreferences = error("No preferences needed")
            override fun getHostVersionCode() = 1056000
            override fun getHostVersionName() = "1.56.0"
        })
        assertEquals(12345, created.serviceId)
        assertEquals(m.getString("name"), created.serviceInfo.name)
        assertEquals(listOf("AUDIO"), created.serviceInfo.mediaCapabilities.map { it.name })
        assertEquals(3, m.getInt("versionCode"))
    }

    @Test fun `handlers strictly separate lessons playlists directories and unsupported live URLs`() {
        for (url in listOf("sunnahwadeha://lesson/1", "https://sunnahwadeha.com/api/lessons/1?depth=2")) {
            assertEquals(LinkType.STREAM, service.getLinkTypeByUrl(url))
            val h = service.streamLHFactory.fromUrl(url)
            assertEquals(h.id, service.streamLHFactory.fromUrl(service.streamLHFactory.getUrl(h.id)).id)
        }
        assertEquals(LinkType.PLAYLIST, service.getLinkTypeByUrl("https://sunnahwadeha.com/series/7?page=2#lessons"))
        assertEquals(LinkType.PLAYLIST, service.getLinkTypeByUrl("sunnahwadeha://series/7"))
        for (url in listOf(SunnahWadehaUrls.BASE, "sunnahwadeha://root", "${SunnahWadehaUrls.BASE}/series")) assertEquals(LinkType.CHANNEL, service.getLinkTypeByUrl(url))
        for (url in listOf("https://sunnahwadeha.com.evil/api/lessons/1", "https://sunnahwadeha.com@evil/api/lessons/1", "http://sunnahwadeha.com/api/lessons/1", "https://sunnahwadeha.com:8080/api/lessons/1", "https://sunnahwadeha.com/api/lessons/%31", "sunnahwadeha://lesson/0", "sunnahwadeha://lesson/9999999999999999999999", "sunnahwadeha://lesson/1/extra", "sunnahwadeha://live", "${SunnahWadehaUrls.BASE}/#live", "file:///api/lessons/1")) assertEquals(url, LinkType.NONE, service.getLinkTypeByUrl(url))
        assertFalse(service.channelTabLHFactory.acceptUrl("${SunnahWadehaUrls.BASE}/series#tracks"))
        assertThrows(ParsingException::class.java) { service.streamLHFactory.getUrl("-1") }
        assertEquals(0, downloader.requests.size)
    }

    @Test fun `home picker and static suggestions never make network requests`() {
        val kiosks = service.kioskList
        assertEquals(7, kiosks.availableKiosks.size)
        val urls = FEEDS.keys.map { name -> kiosks.getListLinkHandlerFactoryByType(name).fromId(name).url }
        assertEquals(7, urls.distinct().size)
        assertEquals("أحدث الدروس", kiosks.defaultKioskId)
        assertTrue(service.suggestionExtractor.suggestionList("العق").contains("العقيدة"))
        assertEquals(2, service.searchQHFactory.availableContentFilter.filterGroups.single().filterItems.size)
        assertEquals(0, downloader.requests.size)
    }

    @Test fun `feeds search and cards have exact sources and no per row requests`() {
        val home = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
        assertEquals(2, home.initialPage.items.size)
        assertTrue(home.initialPage.items.all { it is StreamInfoItem && it.duration == -1L && it.uploaderName == "السنة الواضحة" })
        assertEquals("https://cdn.sunnahwadeha.com/books/cover-400.png", home.initialPage.items.first().thumbnailUrl)
        for (name in FEEDS.keys) {
            val feed = service.kioskList.getExtractorById(name, null).apply { fetchPage() }
            assertEquals(if (name in listOf("Recent", "العقيدة")) 2 else 0, feed.initialPage.items.size)
        }
        assertEquals(7, downloader.requests.size)
        assertEquals(1, search("الأول").initialPage.items.size)
        assertTrue(search("غير موجود").initialPage.items.isEmpty())
        val series = search("تجريبي", 1).initialPage.items
        assertTrue(series.first() is ChannelInfoItem)
        assertTrue(series.last() is PlaylistInfoItem)
    }

    @Test fun `site channel and series directory have correctly typed tabs`() {
        val root = service.getChannelExtractor(SunnahWadehaUrls.BASE).apply { fetchPage() }
        assertEquals("السنة الواضحة", root.name)
        assertEquals(listOf(ChannelTabs.TRACKS, ChannelTabs.PLAYLISTS), root.tabs.map { it.contentFilters.first().name })
        val tracks = service.getChannelTabExtractor(root.tabs.first()).apply { fetchPage() }
        assertTrue(tracks.initialPage.items.all { it is StreamInfoItem })
        val directory = service.getChannelExtractor("${SunnahWadehaUrls.BASE}/series").apply { fetchPage() }
        val tab = service.getChannelTabExtractor(directory.tabs.single()).apply { fetchPage() }
        assertTrue(tab.initialPage.items.single() is PlaylistInfoItem)
        assertEquals(2, downloader.requests.size)
    }

    @Test fun `series plays in lesson order with serializable independent continuation`() {
        many(45)
        val playlist = service.getPlaylistExtractor("${SunnahWadehaUrls.BASE}/series/7").apply { fetchPage() }
        assertEquals(-1L, playlist.streamCount)
        var page = playlist.initialPage
        val ids = mutableListOf<Long>()
        while (true) {
            ids += page.items.map { SunnahWadehaUrls.lesson(it.url)!! }
            if (!page.hasNextPage()) break
            page = service.getPlaylistExtractor(playlist.url).getPage(saved(page.nextPage))
        }
        assertEquals((1L..45L).toList(), ids)
        assertTrue(downloader.requests.filter { it.contains("/lessons?") }.all { parameters(it)["sort"] == "order,id" })
        val cursor = playlist.initialPage.nextPage
        assertThrows(ParsingException::class.java) { service.kioskList.defaultKioskExtractor.getPage(cursor) }
        assertThrows(ParsingException::class.java) { search("درس").getPage(cursor) }
    }

    @Test fun `sparse pages advance without losing the backend continuation`() {
        many(121)
        downloader.lessons.filterIsInstance<JsonObject>().filter { it.recordId() > 1 }.forEach { it.getObject("audioFile")["mimeType"] = "audio/wav" }
        val home = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
        assertTrue(home.initialPage.items.isEmpty())
        assertTrue(home.initialPage.hasNextPage())
        val next = service.kioskList.defaultKioskExtractor.getPage(saved(home.initialPage.nextPage))
        assertEquals(1, next.items.size)
        assertFalse(next.hasNextPage())
        assertEquals(7, downloader.requests.size)
    }

    @Test fun `public search methods retain playable results beyond the SDK empty page retry limit`() {
        many(301)
        downloader.lessons.filterIsInstance<JsonObject>().filter { it.recordId() > 1 }.forEach { it.getObject("audioFile")["mimeType"] = "audio/wav" }
        val results = search("").initialPage
        assertEquals("sunnahwadeha://lesson/1", results.items.single().url)
        assertFalse(results.hasNextPage())
        assertEquals(16, downloader.requests.size)
        setup(); many(321)
        downloader.lessons.filterIsInstance<JsonObject>().filter { it.recordId() in 2L..320L }.forEach { it.getObject("audioFile")["mimeType"] = "audio/wav" }
        val first = search("").initialPage
        assertEquals("sunnahwadeha://lesson/321", first.items.single().url)
        val last = service.getSearchExtractor("").getPage(saved(first.nextPage))
        assertEquals("sunnahwadeha://lesson/1", last.items.single().url)
        assertFalse(last.hasNextPage())
    }

    @Test fun `sparse search limit reports an error rather than a successful false end`() {
        many(2001)
        downloader.lessons.filterIsInstance<JsonObject>().filter { it.recordId() > 1 }.forEach { it.getObject("audioFile")["mimeType"] = "audio/wav" }
        assertThrows(ExtractionException::class.java) { search("") }
        assertEquals(100, downloader.requests.size)
    }

    @Test fun `scope hidden missing visibility and future dates fail closed even if server ignores filters`() {
        for (change in listOf<(JsonObject) -> Unit>(
            { it.getObject("series")["scope"] = "institute" }, { it["hidden"] = true }, { it.remove("hidden") },
            { it["visibleFrom"] = "2999-01-01T00:00:00Z" }, { it["visibleFrom"] = "invalid" }
        )) {
            setup(); downloader.ignoreVisibility = true
            change(downloader.lessons.getObject(0))
            val home = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
            assertEquals(1, home.initialPage.items.size)
            assertEquals("sunnahwadeha://lesson/2", home.initialPage.items.single().url)
            assertThrows(ContentNotAvailableException::class.java) { details(1) }
            val related = details(2).relatedItems!!.items.filterIsInstance<StreamInfoItem>()
            assertTrue(related.none { it.url == "sunnahwadeha://lesson/1" })
        }
    }

    @Test fun `nonpublic series and wrong detail IDs never resolve as playable collections`() {
        downloader.ignoreVisibility = true
        downloader.series.getObject(0)["scope"] = "institute"
        assertThrows(ContentNotAvailableException::class.java) { service.getPlaylistExtractor("${SunnahWadehaUrls.BASE}/series/7").fetchPage() }
        assertEquals(1, search("", 1).initialPage.items.size) // Directory shortcut only.
        downloader.transform = { it.getArray("docs").filterIsInstance<JsonObject>().forEach { row -> row["id"] = 999 } }
        assertThrows(ContentNotAvailableException::class.java) { details(1) }
    }

    @Test fun `SDK info preserves Ogg MP3 rich text identity and unknown durations without fake transcripts`() {
        service.kioskList.defaultKioskExtractor.fetchPage()
        for ((id, format) in listOf(1 to MediaFormat.OGG, 2 to MediaFormat.MP3)) {
            val info = StreamInfo.getInfo(service.getStreamExtractor("${SunnahWadehaUrls.BASE}/api/lessons/$id"))
            assertEquals(StreamType.AUDIO_STREAM, info.streamType)
            assertEquals(format, info.audioStreams.single().format)
            assertTrue(info.audioStreams.single().content.contains("%D8%A7"))
            assertEquals(-1L, info.duration)
            assertEquals("sunnahwadeha://lesson/$id", info.url)
            assertEquals(info.url, saved(info).originalUrl)
            assertTrue(info.description.content.contains("مقدمة الدرس\nالأبواب ١–٢٠\nالخاتمة"))
            assertFalse(info.uploaderName.contains("مؤلف"))
            assertTrue(info.subtitles.isEmpty())
            assertEquals(format, StreamInfo.getInfo(service.getStreamExtractor(saved(info).url)).audioStreams.single().format)
        }
    }

    @Test fun `M4A MIME variants in real series remain playable rather than disappearing from playlists`() {
        val file = downloader.lessons.getObject(0).getObject("audioFile")
        file["url"] = "https://cdn.sunnahwadeha.com/books/lesson.m4a"
        for (mime in listOf("audio/mp4", "audio/x-m4a")) {
            file["mimeType"] = mime
            assertEquals(MediaFormat.M4A, details(1).audioStreams.single().format)
        }
    }

    @Test fun `unsupported audio and unsafe URLs do not become fabricated media`() {
        for (url in listOf("http://cdn.sunnahwadeha.com/file.mp3", "https://evil/file.mp3", "https://cdn.sunnahwadeha.com.evil/file.mp3", "https://cdn.sunnahwadeha.com@evil/file.mp3", "https://cdn.sunnahwadeha.com:8080/file.mp3", "https://cdn.sunnahwadeha.com/a/../file.mp3", "https://cdn.sunnahwadeha.com/%2e%2e/file.mp3")) assertNull(url, SunnahWadehaUrls.media(url))
        downloader.lessons.getObject(0).getObject("audioFile")["mimeType"] = "audio/wav"
        assertThrows(ContentNotAvailableException::class.java) { details(1) }
        downloader.lessons.getObject(0)["audioFile"] = null
        assertThrows(ContentNotAvailableException::class.java) { details(1) }
    }

    @Test fun `rich text handles missing unknown and oversized nodes without interpreting HTML`() {
        assertEquals("", plainText(null))
        assertEquals("<b>literal</b>", plainText("<b>literal</b>"))
        assertEquals("safe", plainText(JsonParser.`object`().from("""{"root":{"type":"unknown","children":[{"type":"text","text":"safe"}]}}""")))
        assertThrows(ParsingException::class.java) { plainText("x".repeat(65537)) }
        var node = JsonObject().apply { put("type", "text"); put("text", "leaf") }
        repeat(35) { node = JsonObject().apply { put("type", "unknown"); put("children", JsonArray().apply { add(node) }) } }
        assertThrows(ParsingException::class.java) { plainText(JsonObject().apply { put("root", node) }) }
    }

    @Test fun `API cache is per instance bounded expiring and playback details refresh`() {
        var time = 10_000_000L
        val api = SunnahWadehaApi { time }
        api.get("lessons", emptyMap(), 1, 0, downloader)
        api.get("lessons", emptyMap(), 1, 0, downloader)
        assertEquals(1, downloader.requests.size)
        for (i in 1..17) api.get("lessons", mapOf("where[title][contains]" to "$i"), 1, 0, downloader)
        api.get("lessons", emptyMap(), 1, 0, downloader)
        assertEquals(19, downloader.requests.size)
        time += 5 * 60000
        api.get("lessons", emptyMap(), 1, 0, downloader)
        assertEquals(20, downloader.requests.size)
        SunnahWadehaApi { time }.get("lessons", emptyMap(), 1, 0, downloader)
        assertEquals(21, downloader.requests.size)
        details(1)
        downloader.lessons.getObject(0)["hidden"] = true
        assertThrows(ContentNotAvailableException::class.java) { details(1) }
    }

    @Test fun `rate limits close responses enforce cooldown and remain retryable`() {
        var time = 10_000_000L
        val api = SunnahWadehaApi { time }
        downloader.status = 429
        assertThrows(ExtractionException::class.java) { api.get("lessons", emptyMap(), 1, 0, downloader) }
        assertEquals(1, downloader.closed)
        assertThrows(ExtractionException::class.java) { api.get("lessons", emptyMap(), 1, 0, downloader) }
        assertEquals(1, downloader.requests.size)
        time += 2000; downloader.status = 200
        assertEquals(2, api.get("lessons", emptyMap(), 1, 0, downloader).rows.size)
    }

    @Test fun `invalid pagination bodies status and oversized streams close and are retryable`() {
        downloader.transform = { it["nextPage"] = 1; it["hasNextPage"] = true }
        assertThrows(ParsingException::class.java) { service.kioskList.defaultKioskExtractor.fetchPage() }
        downloader.transform = null
        downloader.status = 503
        assertThrows(ExtractionException::class.java) { details(1) }
        downloader.status = 404
        assertThrows(ContentNotAvailableException::class.java) { details(1) }
        downloader.status = 200
        downloader.customBody = ByteArrayInputStream("invalid".toByteArray())
        assertThrows(ParsingException::class.java) { details(1) }
        var read = 0
        downloader.customBody = object : InputStream() { override fun read(): Int { read++; return 32 } }
        assertThrows(ParsingException::class.java) { details(1) }
        assertEquals(MAX_RESPONSE + 1, read)
        read = 0; downloader.contentLength = (MAX_RESPONSE + 1L).toString()
        assertThrows(ParsingException::class.java) { details(1) }
        assertEquals(0, read)
        assertEquals(6, downloader.closed)
        downloader.customBody = null; downloader.contentLength = null
        assertTrue(details(1).audioStreams.isNotEmpty())
    }

    @Test fun `an unrelated pending metadata request cannot block cached or fresh audio`() {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        service.kioskList.defaultKioskExtractor.fetchPage()
        downloader.beforeBody = { url -> if (url.contains("/series?")) { entered.countDown(); check(release.await(15, TimeUnit.SECONDS)) } }
        val pool = Executors.newFixedThreadPool(2)
        try {
            val slow = pool.submit { service.api.detail("series", 7, downloader) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val playback = pool.submit<StreamInfo> {
                service.kioskList.defaultKioskExtractor.fetchPage()
                StreamInfo.getInfo(service.getStreamExtractor("sunnahwadeha://lesson/1"))
            }.get(5, TimeUnit.SECONDS)
            assertEquals(MediaFormat.OGG, playback.audioStreams.single().format)
            assertFalse(slow.isDone)
            release.countDown(); slow.get(5, TimeUnit.SECONDS)
        } finally { release.countDown(); pool.shutdownNow(); assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS)) }
    }
}
