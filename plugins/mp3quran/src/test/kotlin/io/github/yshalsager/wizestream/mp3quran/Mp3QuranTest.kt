/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.mp3quran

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
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class Mp3QuranTest {
    private lateinit var d: FixtureDownloader
    private lateinit var prefs: MemoryPreferences
    private lateinit var s: Mp3QuranService
    @Before fun setup() { d = FixtureDownloader(); prefs = MemoryPreferences(); NewPipe.init(d); s = Mp3QuranService(56789, prefs) }
    private fun search(q: String = "", mode: Int = 0, filters: List<Int> = emptyList()) = s.getSearchExtractor(s.searchQHFactory.fromQuery(q, listOf(FilterItem(mode, "mode")), filters.map { FilterItem(it, "filter") })).apply { fetchPage() }
    private fun stream(key: String) = s.getStreamExtractor("mp3quran://$key").apply { fetchPage() }
    @Suppress("UNCHECKED_CAST") private fun <T> saved(value: T): T {
        val out = ByteArrayOutputStream().also { b -> ObjectOutputStream(b).use { it.writeObject(value) } }
        return ObjectInputStream(ByteArrayInputStream(out.toByteArray())).use { it.readObject() as T }
    }
    private fun manyReciters() {
        val first = copy(d.data.getObject("reciters").getArray("reciters").getObject(0))
        d.data.getObject("reciters")["reciters"] = JsonArray().apply {
            for (id in 1..45) add(copy(first).apply { put("id", id); put("name", "القارئ $id"); put("moshaf", JsonArray().apply { add(copy(first.getArray("moshaf").getObject(0))) }) })
        }
    }

    @Test fun `manifest entry retains assigned ID profile settings and local filter construction`() {
        val m = JsonParser.`object`().from(javaClass.getResource("/plugin.json")!!.readText())
        val entry = Class.forName(m.getString("entryClass")).getConstructor().newInstance() as WizeStreamPlugin
        val service = entry.createService(12345, object : WizeStreamPluginContext {
            override fun getPluginId() = m.getString("pluginId")
            override fun getPreferences() = prefs
            override fun getProfileId() = "test-profile"
            override fun getHostVersionCode() = 1056000
            override fun getHostVersionName() = "1.56.0"
        })
        assertEquals(12345, service.serviceId)
        assertEquals("MP3Quran", service.serviceInfo.name)
        assertEquals(setOf("AUDIO", "VIDEO"), service.serviceInfo.mediaCapabilities.map { it.name }.toSet())
        assertEquals(7, service.searchQHFactory.availableContentFilter.filterGroups.single().filterItems.size)
        assertEquals(115, service.searchQHFactory.availableSortFilter.filterGroups.first().filterItems.size)
        assertNotNull(service.searchQHFactory.getFilterItem(1_000_001))
        assertEquals(0, d.requests.size)
        service.kioskList.defaultKioskExtractor.fetchPage()
        assertNotNull(prefs.getString("core_ar_json"))
    }

    @Test fun `URL handlers locally recognize typed stable identities and strict direct media candidates`() {
        for (key in listOf("track/1/1/1", "radio/1", "live-tv/3", "tafsir/1/9", "video/1/11")) {
            val h = s.streamLHFactory.fromUrl("mp3quran://$key")
            assertEquals(key, h.id)
            assertEquals(h.id, s.streamLHFactory.fromUrl(s.streamLHFactory.getUrl(h.id)).id)
        }
        for (key in listOf("playlist/moshaf/1/1", "playlist/tafsir/1", "playlist/video-type/2")) assertEquals(LinkType.PLAYLIST, s.getLinkTypeByUrl("mp3quran://$key"))
        for (key in listOf("root", "reciter/1", "directory/reciters", "directory/tafasir", "directory/videos")) assertEquals(LinkType.CHANNEL, s.getLinkTypeByUrl("mp3quran://$key"))
        assertEquals(LinkType.CHANNEL, s.getLinkTypeByUrl("https://mp3quran.net/ar"))
        for (url in listOf("https://cdn.mp3quran.net/audio/reader-one/r1/001.mp3", "https://backup.qurango.net/radio/reader_one", "https://upload.mp3quran.net/fixture/one.mp4")) assertTrue(s.streamLHFactory.acceptUrl(url))
        for (url in listOf("mp3quran://track/1/1/0", "mp3quran://track/1/1/115", "mp3quran://track/1/1/1/extra", "mp3quran://radio/0", "mp3quran://radio/1?t=1", "mp3quran://playlist/moshaf/1", "mp3quran://track/99999999999/1/1", "https://mp3quran.net.evil/", "https://cdn.mp3quran.net.evil/001.mp3", "https://cdn.mp3quran.net@evil/001.mp3", "https://cdn.mp3quran.net:8080/001.mp3", "https://cdn.mp3quran.net/a/../001.mp3", "https://cdn.mp3quran.net/%2e%2e/001.mp3", "http://cdn.mp3quran.net/a/001.mp3", "file:///001.mp3")) assertEquals(url, LinkType.NONE, s.getLinkTypeByUrl(url))
        assertFalse(s.channelTabLHFactory.acceptUrl("mp3quran://directory/reciters#tracks"))
        assertThrows(ParsingException::class.java) { Mp3QuranUrls.key("track/1/1/001") }
        assertEquals(0, d.requests.size)
    }

    @Test fun `all six feeds load independently and never fetch Quran text per card`() {
        assertEquals(HOME_LABELS.values.toSet(), s.kioskList.availableKiosks)
        assertEquals("الإذاعات", s.kioskList.defaultKioskId)
        val counts = mapOf("Radios" to 2, "Recitations" to 7, "Recent reads" to 7, "Tafsir" to 3, "Videos" to 3, "Live TV" to 2)
        val urls = mutableSetOf<String>()
        for (name in HOMES.keys) {
            val feed = s.kioskList.getExtractorById(name, null).apply { fetchPage() }
            assertTrue(urls.add(feed.url)); assertEquals(counts[name], feed.initialPage.items.size)
            assertTrue(feed.initialPage.items.all { it is StreamInfoItem && it.duration == -1L })
            assertEquals(name, s.kioskList.getExtractorByUrl(feed.url, null).id)
        }
        assertEquals(10, d.requests.size)
        assertTrue(d.requests.none { it.contains("ayat_timing") || it.startsWith(Mp3QuranUrls.TEXT) })
        val recent = s.kioskList.getExtractorById("Recent reads", null).apply { fetchPage() }.initialPage.items
        assertEquals("mp3quran://track/2/3/2", recent.first().url)
    }

    @Test fun `optional TV and video failures cannot break recitations`() {
        d.statuses["live-tv"] = 503; d.statuses["videos"] = 503
        assertEquals(7, s.kioskList.getExtractorById("Recitations", null).apply { fetchPage() }.initialPage.items.size)
        assertTrue(stream("track/1/1/1").audioStreams.isNotEmpty())
        assertThrows(ExtractionException::class.java) { s.kioskList.getExtractorById("Live TV", null).fetchPage() }
    }

    @Test fun `track search honors actual availability and readable surah reciter riwayah filters`() {
        assertEquals(7, search().initialPage.items.size)
        assertEquals(1, search("", filters = listOf(1114, 1_000_001)).initialPage.items.size)
        val warsh = search("", filters = listOf(2_000_002)).initialPage.items
        assertEquals(listOf("mp3quran://track/1/2/1", "mp3quran://track/1/2/2"), warsh.map { it.url })
        assertTrue(search("", filters = listOf(1003, 1_000_001)).initialPage.items.isEmpty())
        assertTrue(search("unknown reciter").initialPage.items.isEmpty())
        assertEquals(3, search("Surah 2").initialPage.items.size)
        val requests = d.requests.size
        assertTrue(s.searchQHFactory.getFilterItem(2_000_002)!!.name.contains("ورش"))
        assertEquals(3, s.searchQHFactory.getContentFilterSortFilterVariant(0).filterGroups.size)
        assertEquals(requests, d.requests.size)
        assertThrows(ParsingException::class.java) { search(filters = listOf(999)) }
    }

    @Test fun `persisted core cache restores within language and profile and retries corrupt or expired state`() {
        s.catalog.get("ar", d)
        Mp3QuranService(1, prefs).catalog.get("ar", d)
        assertEquals(3, d.requests.size)
        prefs.putString("language", "eng")
        assertTrue(search("Reader 1", 5).initialPage.items.any { it.name == "Reader 1" })
        assertEquals(6, d.requests.size)
        prefs.putString("language", "ar")
        assertEquals("قارئ التجربة الأول", s.catalog.get("ar", d).reciter(1)!!.name)
        assertEquals(6, d.requests.size)
        assertNull(Mp3QuranService(2, MemoryPreferences()).catalog.snapshot("ar"))
        prefs.putString("core_ar_json", "invalid")
        Mp3QuranService(3, prefs).catalog.get("ar", d)
        assertEquals(9, d.requests.size)
        prefs.putString("core_ar_at", "1")
        Mp3QuranService(4, prefs).catalog.get("ar", d)
        assertEquals(12, d.requests.size)
        prefs.putString("language", " ENG ")
        assertEquals("eng", s.language)
        prefs.putString("language", "../../bad")
        assertEquals("ar", s.language)
    }

    @Test fun `Tafsir fallback and multiple chunks retain independent recording identities`() {
        prefs.putString("language", "eng"); d.emptyEnglishTafsir = true
        val page = search("", 3, listOf(1002, 4_000_001)).initialPage
        assertEquals(listOf("mp3quran://tafsir/1/10", "mp3quran://tafsir/1/11"), page.items.map { it.url })
        assertTrue(d.requests.any { it.contains("/tafsir?") && params(it)["language"] == "ar" })
        val requests = d.requests.size
        assertEquals("تفسير تجريبي", s.searchQHFactory.getFilterItem(4_000_001)!!.name)
        assertEquals(requests, d.requests.size)
        val playlist = s.getPlaylistExtractor("mp3quran://playlist/tafsir/1").apply { fetchPage() }
        assertEquals(3L, playlist.streamCount)
        assertEquals(3, playlist.initialPage.items.size)
        assertEquals("https://server17.mp3quran.net/tafseer/fixture/001.mp3", stream("tafsir/1/9").audioStreams.single().content)
    }

    @Test fun `video identities include reciter and video only reciters have real channels`() {
        val page = search("", 4).initialPage
        assertEquals(3, page.items.map { it.url }.distinct().size)
        val requests = d.requests.size
        val videoReciters = s.searchQHFactory.getContentFilterSortFilterVariant(4).filterGroups.first { it.identifier == 11 }.filterItems
        val videoOnly = videoReciters.single { it.identifier == 1_000_009 }
        assertEquals("قارئ الفيديو فقط", videoOnly.name)
        assertTrue(s.searchQHFactory.getContentFilterSortFilterVariant(6).filterGroups.first { it.identifier == 11 }.filterItems.any { it.identifier == videoOnly.identifier })
        assertFalse(s.searchQHFactory.getContentFilterSortFilterVariant(0).filterGroups.first { it.identifier == 11 }.filterItems.any { it.identifier == videoOnly.identifier })
        assertEquals(requests, d.requests.size)
        assertEquals(1, search("", 4, listOf(videoOnly.identifier)).initialPage.items.size)
        val details = stream("video/9/11")
        assertEquals(StreamType.VIDEO_STREAM, details.streamType)
        assertEquals(MediaFormat.MPEG_4, details.videoStreams.single().format)
        assertTrue(details.audioStreams.isEmpty())
        val channel = s.getChannelExtractor(details.uploaderUrl).apply { fetchPage() }
        assertEquals("قارئ الفيديو فقط", channel.name)
        val tab = s.getChannelTabExtractor(channel.tabs.first { it.contentFilters.first().name == ChannelTabs.VIDEOS }).apply { fetchPage() }
        assertEquals(1, tab.initialPage.items.size)
        val playlist = s.getPlaylistExtractor("mp3quran://playlist/video-type/2").apply { fetchPage() }
        assertEquals(2L, playlist.streamCount)
    }

    @Test fun `playlist discovery applies family specific filter intersections`() {
        assertEquals(6, search("", 6).initialPage.items.filterIsInstance<PlaylistInfoItem>().size)
        val videos = search("", 6, listOf(3_000_002)).initialPage.items.filterIsInstance<PlaylistInfoItem>()
        assertEquals(listOf("mp3quran://playlist/video-type/2"), videos.map { it.url })
        val tafsir = search("", 6, listOf(4_000_001)).initialPage.items.filterIsInstance<PlaylistInfoItem>()
        assertEquals(listOf("mp3quran://playlist/tafsir/1"), tafsir.map { it.url })
        val surah = search("", 6, listOf(1114)).initialPage.items.filterIsInstance<PlaylistInfoItem>()
        assertEquals(listOf("mp3quran://playlist/moshaf/1/1"), surah.map { it.url })
    }

    @Test fun `directories and reciter tabs expose typed cards and actual partial playlists`() {
        val people = search("", 5).initialPage.items
        assertTrue(people.all { it is ChannelInfoItem })
        assertEquals(3, people.size)
        for ((key, name) in DIRECTORIES) {
            val directory = s.getChannelExtractor(Mp3Ref(key).url).apply { fetchPage() }
            assertTrue(directory.name.contains(name))
            val tab = s.getChannelTabExtractor(directory.tabs.single()).apply { fetchPage() }
            assertTrue(tab.initialPage.items.all { if (key == "directory/reciters") it is ChannelInfoItem else it is PlaylistInfoItem })
        }
        val r = s.getChannelExtractor("mp3quran://reciter/2").apply { fetchPage() }
        val tracks = s.getChannelTabExtractor(r.tabs.first()).apply { fetchPage() }.initialPage.items
        assertEquals(listOf("mp3quran://track/2/3/2", "mp3quran://track/2/3/3"), tracks.map { it.url })
        val partial = s.getPlaylistExtractor("mp3quran://playlist/moshaf/2/3").apply { fetchPage() }
        assertEquals(2L, partial.streamCount)
        assertThrows(ContentNotAvailableException::class.java) { stream("track/2/3/1") }
    }

    @Test fun `stable anchor pagination survives serialization insertions and language switches`() {
        manyReciters()
        val first = search().initialPage
        assertEquals(24, first.items.size)
        val cursor = saved(first.nextPage)
        prefs.putString("language", "eng")
        val second = s.getSearchExtractor("").getPage(cursor)
        assertEquals(24, second.items.size)
        assertEquals("mp3quran://track/9/1/1", second.items.first().url)
        assertTrue(second.items.first().name.contains("القارئ"))
        assertThrows(ParsingException::class.java) { s.kioskList.getExtractorById("Recitations", null).getPage(cursor) }
        val reciters = d.data.getObject("reciters").getArray("reciters")
        reciters.add(0, copy(reciters.getObject(0)).apply { put("id", 99); put("name", "new reader") })
        val fresh = Mp3QuranService(3, MemoryPreferences())
        val restored = fresh.getSearchExtractor("").getPage(cursor)
        assertEquals(second.items.map { it.url }, restored.items.map { it.url })
        reciters.removeIf { (it as JsonObject).number("id") == 8 }
        assertThrows(ParsingException::class.java) { Mp3QuranService(4, MemoryPreferences()).getSearchExtractor("").getPage(cursor) }
    }

    @Test fun `radio and HLS TV use correct live types native transport and unknown lengths`() {
        val radio = StreamInfo.getInfo(s.getStreamExtractor("mp3quran://radio/1"))
        assertEquals(StreamType.AUDIO_LIVE_STREAM, radio.streamType)
        assertEquals(-1L, radio.duration)
        assertNull(radio.audioStreams.single().format)
        val tv = StreamInfo.getInfo(s.getStreamExtractor("mp3quran://live-tv/3"))
        assertEquals(StreamType.LIVE_STREAM, tv.streamType)
        assertEquals(DeliveryMethod.HLS, tv.videoStreams.single().deliveryMethod)
        assertEquals("https://win.holol.com/live/quran/playlist.m3u8", tv.hlsUrl)
        assertTrue(tv.audioStreams.isEmpty())
        assertEquals(tv.hlsUrl, saved(tv).videoStreams.single().content)
    }

    @Test fun `upstream TV outages and invalid manifests stay explicitly unavailable without fabricated alternatives`() {
        d.statuses["tv-manifest"] = 404
        assertThrows(ContentNotAvailableException::class.java) { stream("live-tv/3") }
        assertTrue(stream("track/1/1/1").audioStreams.isNotEmpty())
        d.statuses.clear()
        for (invalid in listOf("not HLS", "#EXTM3Ugarbage\nnot a playlist", "#EXTM3U", "#EXTM3U\n#EXT-X-TARGETDURATION:5", "#EXTM3U\n#EXTINF:NaN,\nsegment.ts", "#EXTM3U\n#EXTINF:5,\nnot a URI", "#EXTM3U\n#EXTINF:5,\nfile:///local.ts")) {
            d.transform = { path, _, body -> if (path == "tv-manifest") invalid else body }
            assertThrows(ParsingException::class.java) { stream("live-tv/3") }
        }
        for (valid in listOf("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=100000,CODECS=\"avc1.42e01e,mp4a.40.2\"\nvideo.m3u8", "#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5,\n#EXT-X-BYTERANGE:500@0\nsegment.ts")) {
            d.transform = { path, _, body -> if (path == "tv-manifest") valid else body }
            assertEquals("https://win.holol.com/live/quran/playlist.m3u8", stream("live-tv/3").hlsUrl)
        }
        d.transform = null
        assertEquals("https://win.holol.com/live/quran/playlist.m3u8", stream("live-tv/3").hlsUrl)
        assertEquals(d.requests.size, d.closed.get())
    }

    @Test fun `exact matched Hafs timing produces inline Arabic transcript chapters and canonical restoration`() {
        val info = StreamInfo.getInfo(s.getStreamExtractor("mp3quran://track/1/1/1"))
        assertEquals(-1L, info.duration)
        assertEquals(MediaFormat.MP3, info.audioStreams.single().format)
        val subtitle = info.subtitles.single()
        assertFalse(subtitle.isUrl)
        assertEquals(MediaFormat.VTT, subtitle.format)
        assertTrue(subtitle.content.contains("00:00:00.150 --> 00:00:01.000\nنص تجريبي للآية الأولى"))
        assertEquals(3, info.streamSegments.size)
        assertEquals("افتتاح", info.streamSegments.first().title)
        assertEquals(subtitle.content, saved(info).subtitles.single().content)
        assertTrue(d.timeouts.takeLast(3).all { it in 1..3000 })
        val related = info.relatedItems.filterIsInstance<StreamInfoItem>()
        assertTrue(related.any { it.url == "mp3quran://track/1/1/2" })
        assertTrue(related.none { it.url == info.url })
        val direct = s.getStreamExtractor(info.audioStreams.single().content).apply { fetchPage() }
        assertEquals(info.url, direct.url)
        assertEquals(info.id, direct.id)
        assertEquals(info.audioStreams.single().content, direct.audioStreams.single().content)
        assertEquals(info.url, StreamInfo.getInfo(s.getStreamExtractor(saved(info).url)).originalUrl)
    }

    @Test fun `non Hafs disabled missing or failed timings never attach wrong text or break audio`() {
        assertTrue(stream("track/1/2/1").subtitlesDefault.isEmpty())
        assertTrue(d.requests.none { it.contains("ayat_timing") })
        prefs.putBoolean("ayah_text", false)
        assertTrue(stream("track/1/1/1").subtitlesDefault.isEmpty())
        assertTrue(d.requests.none { it.contains("ayat_timing") })
        setup(); d.statuses["ayat_timing/reads"] = 503
        val failed = stream("track/1/1/1")
        assertTrue(failed.subtitlesDefault.isEmpty())
        assertEquals(MediaFormat.MP3, failed.audioStreams.single().format)
        assertTrue(failed.description.content.contains("غير متاح"))
        setup(); d.data["ayat_timing/reads"] = JsonArray()
        assertTrue(stream("track/1/1/1").subtitlesDefault.isEmpty())
        assertTrue(d.requests.none { it.startsWith(Mp3QuranUrls.TEXT) || it.contains("ayat_timing?") })
    }

    @Test fun `Quran chapter mismatch malformed timings and repeated ayahs are handled without fabrication`() {
        val text = copy(d.data.getObject("text"))
        val timings = JsonParser.array().from("""[{"ayah":1,"start_time":2000,"end_time":2600},{"ayah":1,"start_time":150,"end_time":1000},{"ayah":99,"start_time":1000,"end_time":1500},{"ayah":2,"start_time":3000,"end_time":2000}]""")
        val cues = verseCues(timings, text, 1)
        assertEquals(listOf(150L, 2000L), cues.map { it.start })
        assertEquals(2, Regex("نص تجريبي للآية الأولى").findAll(vtt(cues)).count())
        assertThrows(ParsingException::class.java) { verseCues(timings, text, 2) }
        text.getArray("chapter").add(copy(text.getArray("chapter").getObject(0)))
        assertThrows(ParsingException::class.java) { verseCues(timings, text, 1) }
        assertThrows(ParsingException::class.java) { vtt(List(100) { AyahCue(1, 0, 1000, "x".repeat(16384)) }) }
    }

    @Test fun `direct video resolution does not depend on unrelated radio or TV endpoints`() {
        d.statuses["radios"] = 503; d.statuses["live-tv"] = 503
        val details = s.getStreamExtractor("https://upload.mp3quran.net/fixture/one.mp4").apply { fetchPage() }
        assertEquals("mp3quran://video/1/11", details.url)
        assertEquals(MediaFormat.MPEG_4, details.videoStreams.single().format)
        assertThrows(ContentNotAvailableException::class.java) { s.getStreamExtractor("https://cdn.mp3quran.net/unknown.mp4").fetchPage() }
    }

    @Test fun `duplicate optional catalog identities fail instead of creating repeating page anchors`() {
        val radios = d.data.getObject("radios").getArray("radios")
        radios.add(copy(radios.getObject(0)))
        assertThrows(ParsingException::class.java) { s.kioskList.defaultKioskExtractor.fetchPage() }
        val videos = d.data.getObject("videos").getArray("videos").getObject(0).getArray("videos")
        videos.add(copy(videos.getObject(0)))
        assertThrows(ParsingException::class.java) { stream("video/1/11") }
    }

    @Test fun `invalid catalogs never replace saved valid data and failures can retry`() {
        s.catalog.get("ar", d)
        val saved = prefs.getString("core_ar_json")
        prefs.putString("core_ar_at", "1")
        d.transform = { path, _, body ->
            if (path == "reciters") (body as JsonObject).getArray("reciters").getObject(0).getArray("moshaf").getObject(0)["server"] = "https://evil/"
            body
        }
        assertThrows(ParsingException::class.java) { Mp3QuranService(2, prefs).catalog.get("ar", d) }
        assertEquals(saved, prefs.getString("core_ar_json"))
        d.transform = null
        assertNotNull(Mp3QuranService(3, prefs).catalog.get("ar", d))
    }

    @Test fun `streaming bounds closure rate limit TTL and LRU hold without I O under locks`() {
        var time = 10_000_000L
        val api = Mp3QuranApi { time }
        d.statuses["radios"] = 429
        assertThrows(ExtractionException::class.java) { api.get("radios", "ar", d) }
        assertEquals(1, d.closed.get())
        assertThrows(ExtractionException::class.java) { api.get("radios", "ar", d) }
        assertEquals(1, d.requests.size)
        time += 2000; d.statuses.clear()
        api.get("radios", "ar", d); api.get("radios", "ar", d)
        assertEquals(2, d.requests.size)
        time += 300000; api.get("radios", "ar", d)
        assertEquals(3, d.requests.size)
        for (i in 1..17) api.get("radios", "ar", d, mapOf("test" to "$i"))
        api.get("radios", "ar", d)
        assertEquals(21, d.requests.size)
        d.contentLength = (4 * 1024 * 1024 + 1).toString()
        assertThrows(ParsingException::class.java) { api.get("radios", "ar", d, fresh = true) }
        d.contentLength = null
        var bytes = 0
        d.customBody = object : InputStream() { override fun read(): Int { bytes++; return 32 } }
        assertThrows(ParsingException::class.java) { api.get("radios", "ar", d, fresh = true) }
        assertEquals(4 * 1024 * 1024 + 1, bytes)
        d.customBody = ByteArrayInputStream("invalid".toByteArray())
        assertThrows(ParsingException::class.java) { api.get("radios", "ar", d, fresh = true) }
        assertEquals(d.requests.size, d.closed.get())
    }

    @Test fun `optional Quran text CDN cooldown does not block the MP3Quran API`() {
        var time = 10_000_000L
        val api = Mp3QuranApi { time }
        d.statuses["text"] = 429
        assertThrows(ExtractionException::class.java) { api.get("text/1", "ar", d) }
        assertEquals(2, api.rows("radios", "ar", d).size)
        d.statuses.clear()
        assertThrows(ExtractionException::class.java) { api.get("text/1", "ar", d) }
        time += 2000
        assertNotNull(api.get("text/1", "ar", d))
    }

    @Test fun `an unrelated pending response cannot block cached or fresh audio`() {
        prefs.putBoolean("ayah_text", false)
        s.catalog.get("ar", d)
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        d.beforeBody = { path -> if (path == "videos") { entered.countDown(); check(release.await(15, TimeUnit.SECONDS)) } }
        val pool = Executors.newFixedThreadPool(2)
        try {
            val slow = pool.submit { s.api.get("videos", "ar", d) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val playback = pool.submit<StreamInfo> { StreamInfo.getInfo(s.getStreamExtractor("mp3quran://track/1/1/1")) }.get(5, TimeUnit.SECONDS)
            assertEquals(MediaFormat.MP3, playback.audioStreams.single().format)
            assertFalse(slow.isDone)
            release.countDown(); slow.get(5, TimeUnit.SECONDS)
        } finally { release.countDown(); pool.shutdownNow(); assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS)) }
    }
}
