/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranicaudio

import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor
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
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class QuranicAudioTest {
    private lateinit var downloader: FixtureDownloader
    private lateinit var preferences: MemoryPreferences
    private lateinit var service: QuranicAudioService
    @Before fun setup() {
        downloader = FixtureDownloader()
        NewPipe.init(downloader)
        preferences = MemoryPreferences()
        service = QuranicAudioService(12345, preferences)
    }

    @Test fun `manifest entry is public no arg and retains host identity and bound preferences`() {
        val manifest = JsonParser.`object`().from(javaClass.getResource("/plugin.json")!!.readText())
        val entry = Class.forName(manifest.getString("entryClass")).getConstructor().newInstance() as WizeStreamPlugin
        val context = object : WizeStreamPluginContext {
            override fun getPluginId() = manifest.getString("pluginId")
            override fun getPreferences() = this@QuranicAudioTest.preferences
            override fun getProfileId() = "test-profile"
            override fun getHostVersionCode() = 1056000
            override fun getHostVersionName() = "1.56.0"
        }
        val created = entry.createService(45678, context)
        assertEquals(45678, created.serviceId)
        assertEquals(manifest.getString("name"), created.serviceInfo.name)
        created.kioskList.defaultKioskExtractor.fetchPage()
        assertNotNull(preferences.getString("catalog_json"))
    }

    @Test fun `filter UI never fetches the catalog`() {
        assertEquals(3, service.searchQHFactory.availableContentFilter.filterGroups.single().filterItems.size)
        assertEquals(1, service.searchQHFactory.availableSortFilter.filterGroups.last().filterItems.size)
        assertNotNull(service.searchQHFactory.getFilterItem(10001))
        assertEquals(0, downloader.requests)
    }

    @Test fun `URL handlers are strict local and round trip`() {
        val stream = service.streamLHFactory
        val urls = listOf("quranicaudio://surah/1/112", "https://download.quranicaudio.com/quran/abdullaah_3awwaad_al-juhaynee/112.mp3?download=1")
        urls.forEach { url ->
            assertTrue(stream.acceptUrl(url))
            val handler = stream.fromUrl(url)
            assertEquals(handler.id, stream.fromUrl(stream.getUrl(handler.id)).id)
        }
        listOf(
            "quranicaudio://surah/1/0", "quranicaudio://surah/1/115", "quranicaudio://surah/0/1", "quranicaudio://surah/1/1/extra",
            "https://download.quranicaudio.com.evil/quran/test/001.mp3", "https://download.quranicaudio.com@evil/quran/test/001.mp3",
            "https://download.quranicaudio.com/quran/../test/001.mp3", "https://download.quranicaudio.com/quran/%2e%2e/test/001.mp3",
            "https://download.quranicaudio.com:8080/quran/test/001.mp3", "file:///quran/test/001.mp3", "not a URL"
        ).forEach { assertFalse(it, stream.acceptUrl(it)) }
        assertThrows(ParsingException::class.java) { stream.getUrl("1/115") }
        assertEquals(LinkType.CHANNEL, service.getLinkTypeByUrl("https://quranicaudio.com/quran/1"))
        assertEquals(LinkType.CHANNEL, service.getLinkTypeByUrl("quranicaudio://qari/1"))
        assertEquals(LinkType.PLAYLIST, service.getLinkTypeByUrl("quranicaudio://playlist/qari/1"))
        assertEquals(LinkType.NONE, service.getLinkTypeByUrl("https://quranicaudio.com.evil/quran/1"))
        assertEquals(0, downloader.requests)
    }

    @Test fun `home details direct media and related items use host types`() {
        val kiosks = service.kioskList
        assertEquals(KIOSK_LABELS.values.toSet(), kiosks.availableKiosks)
        assertEquals("المكتبة الصوتية", kiosks.defaultKioskId)
        val home = kiosks.defaultKioskExtractor
        assertEquals("Featured", home.id)
        assertEquals("المكتبة الصوتية", home.name)
        assertEquals("Featured", kiosks.getExtractorByUrl(QuranicAudioUrls.BASE, null).id)
        assertEquals("Featured", kiosks.getExtractorById("root", null).id)
        assertEquals(QuranicAudioUrls.BASE, kiosks.getListLinkHandlerFactoryByType("root").fromId("root").url)
        home.fetchPage()
        assertEquals(24, home.initialPage.items.size)
        assertEquals("https://quranicaudio.com/apple-touch-icon.png", home.initialPage.items.first().thumbnailUrl)
        assertEquals(1, downloader.durationRequests)
        val detail = service.getStreamExtractor(home.initialPage.items.first().url)
        detail.fetchPage()
        assertEquals(12345, detail.serviceId)
        assertEquals(StreamType.AUDIO_STREAM, detail.streamType)
        assertTrue(detail.name.contains("الجهني"))
        assertEquals(43L, detail.length)
        assertEquals(1, downloader.durationRequests)
        val audio = detail.audioStreams.single()
        assertEquals(MediaFormat.MP3, audio.format)
        assertEquals("https://download.quranicaudio.com/quran/abdullaah_3awwaad_al-juhaynee/001.mp3", audio.content)
        assertTrue(detail.videoStreams.isEmpty())
        val related = requireNotNull(detail.relatedItems).items
        assertEquals("quranicaudio://surah/1/2", related.first().url)
        assertTrue(related.none { it.url == detail.url })
        val direct = service.getStreamExtractor(audio.content)
        direct.fetchPage()
        assertEquals(detail.audioStreams.single().content, direct.audioStreams.single().content)
        service.getPlaylistExtractor("quranicaudio://playlist/qari/1").fetchPage()
        assertEquals(43L, detail.length)
        assertEquals(5972L, (detail.relatedItems!!.items.first() as StreamInfoItem).duration)
        assertEquals(2, downloader.requests)
        assertEquals(1, downloader.durationRequests)
    }

    @Test fun `section feeds have distinct URLs and paginate actual available surahs`() {
        val catalog = JsonParser.array().from(downloader.body)
        catalog.add(com.grack.nanojson.JsonObject().apply {
            put("id", 6); put("name", "Translation Reciter"); put("relative_path", "translated/"); put("section_id", 4); put("file_formats", "mp3")
        })
        for (id in 100..124) catalog.add(com.grack.nanojson.JsonObject().apply {
            put("id", id); put("name", "Taraweeh $id"); put("relative_path", "taraweeh_$id/"); put("section_id", 2); put("file_formats", "mp3")
        })
        downloader.body = JsonWriter.string(catalog)
        for (qari in QuranicAudioCatalog.parse(downloader.body)) downloader.durationBodies[qari.id] = fileMetadata(listOf(2, 112), qari)
        val kiosks = service.kioskList
        val urls = mutableSetOf<String>()
        for ((name, section) in KIOSKS) {
            val feed = kiosks.getExtractorById(name, null)
            assertTrue(urls.add(feed.url))
            assertEquals(KIOSK_LABELS.getValue(name), feed.name)
            assertEquals(name, kiosks.getExtractorByUrl(feed.url, null).id)
            feed.fetchPage()
            val expected = service.catalog.snapshot().filter { section == null || it.section == section }.flatMap { qari -> listOf(2, 112).map { "quranicaudio://surah/${qari.id}/$it" } }
            val actual = mutableListOf<String>()
            var page = feed.initialPage
            while (true) {
                actual += page.items.map { it.url }
                if (!page.hasNextPage()) break
                page = kiosks.getExtractorByUrl(feed.url, null).getPage(page.nextPage)
            }
            assertEquals(expected, actual)
        }
        val taraweeh = kiosks.getExtractorById("Haramain Taraweeh", null).apply { fetchPage() }
        val cursor = taraweeh.initialPage.nextPage
        assertThrows(ParsingException::class.java) { kiosks.getExtractorById("Featured", null).getPage(cursor) }
        assertThrows(ExtractionException::class.java) { kiosks.getExtractorByUrl("quranicaudio://kiosk/99", null) }
        assertTrue(downloader.durationRequests > 0)
        assertEquals(downloader.durationRequests + 1, downloader.requests)
    }

    @Test fun `catalog cursors survive availability changes and cache eviction on every sampler surface`() {
        val catalog = JsonParser.array().from(downloader.body)
        while (catalog.size > 1) catalog.removeAt(1)
        for (id in 100..159) catalog.add(com.grack.nanojson.JsonObject().apply {
            put("id", id); put("name", "Reciter $id"); put("relative_path", "reciter_$id/"); put("section_id", 1); put("file_formats", "mp3")
        })
        downloader.body = JsonWriter.string(catalog)
        val sources = listOf<() -> ListExtractor<out InfoItem>>(
            { service.kioskList.getExtractorById("Recitations", null) },
            { service.getSearchExtractor("") },
            { service.getChannelExtractor(QuranicAudioUrls.BASE) },
            { service.getChannelTabExtractor(service.channelTabLHFactory.fromQuery("root", listOf(FilterItem(-1, ChannelTabs.TRACKS)), emptyList())) }
        )
        val firstPages = sources.map { it().apply { fetchPage() }.initialPage }
        firstPages.forEach { assertEquals((1..24).map { n -> "quranicaudio://surah/1/$n" }, it.items.map { item -> item.url }) }
        for (qari in service.catalog.snapshot().filter { it.id in 100..115 }) {
            downloader.durationBodies[qari.id] = fileMetadata(qari = qari)
            service.files.load(qari, downloader)
        }
        assertNull(service.files.cached(1))
        downloader.durationBodies[1] = fileMetadata(emptyList())
        sources.zip(firstPages).forEach { (create, first) ->
            val second = create().getPage(first.nextPage)
            assertEquals((1..24).map { "quranicaudio://surah/100/$it" }, second.items.map { it.url })
            assertEquals((25..48).map { "quranicaudio://surah/100/$it" }, create().getPage(second.nextPage).items.map { it.url })
        }
    }

    @Test fun `paging fills past unavailable candidates without empty intermediate pages`() {
        val item = trackItem(service, service.catalog.get(downloader).first(), 1)!!
        val candidates = List(30) { null } + List(25) { item }
        val first = itemPage(candidates, null, "feed")
        assertEquals(24, first.items.size)
        assertEquals("feed#offset=54", first.nextPage.url)
        val last = itemPage(candidates, first.nextPage, "feed")
        assertEquals(1, last.items.size)
        assertFalse(last.hasNextPage())
        val empty = itemPage<StreamInfoItem>(List(30) { null }, null, "feed")
        assertTrue(empty.items.isEmpty())
        assertFalse(empty.hasNextPage())
    }

    @Test fun `partial recitations omit absent files across playlists channels search and related`() {
        val available = (1..114).filter { it != 39 }
        downloader.durationBody = fileMetadata(available.reversed())
        val playlist = service.getPlaylistExtractor("quranicaudio://playlist/qari/1").apply { fetchPage() }
        assertEquals(113L, playlist.streamCount)
        val urls = mutableListOf<String>()
        var page = playlist.initialPage
        while (true) {
            urls += page.items.map { it.url }
            if (!page.hasNextPage()) break
            page = service.getPlaylistExtractor(playlist.url).getPage(page.nextPage)
        }
        assertEquals(available.map { "quranicaudio://surah/1/$it" }, urls)
        assertEquals(-1L, playlist.initialPage.items[2].duration)
        val channel = service.getChannelExtractor("quranicaudio://qari/1").apply { fetchPage() }
        val tracks = service.getChannelTabExtractor(channel.tabs.first()).apply { fetchPage() }
        assertEquals(playlist.initialPage.items.map { it.url }, channel.initialPage.items.map { it.url })
        assertEquals(channel.initialPage.items.map { it.url }, tracks.initialPage.items.map { it.url })
        val playlists = service.getChannelTabExtractor(channel.tabs.last()).apply { fetchPage() }
        assertEquals(113L, (playlists.initialPage.items.single() as PlaylistInfoItem).streamCount)
        val search = service.getSearchExtractor("", emptyList(), listOf(FilterItem(10001, "Qari"), FilterItem(1039, "Surah 39")))
        search.fetchPage()
        assertTrue(search.initialPage.items.isEmpty())
        val detail = service.getStreamExtractor("quranicaudio://surah/1/38").apply { fetchPage() }
        assertTrue(detail.relatedItems!!.items.none { it.url == "quranicaudio://surah/1/39" })
        assertThrows(ContentNotAvailableException::class.java) { service.getStreamExtractor("quranicaudio://surah/1/39").fetchPage() }
        assertEquals(1, downloader.durationRequests)
    }

    @Test fun `playback never requests metadata or waits behind another reciter lookup`() {
        val qaris = service.catalog.get(downloader)
        service.files.load(qaris.first(), downloader)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        downloader.beforeDurationResponse = {
            started.countDown()
            check(release.await(10, TimeUnit.SECONDS))
        }
        val workers = Executors.newFixedThreadPool(2)
        try {
            val pending = workers.submit { service.files.load(qaris[1], downloader) }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            val playback = workers.submit {
                assertEquals(43L, service.files.load(qaris.first(), downloader)?.get(1) ?: -1L)
                for (id in listOf(1, 2)) {
                    val stream = service.getStreamExtractor("quranicaudio://surah/$id/1")
                    stream.fetchPage()
                    assertTrue(stream.audioStreams.isNotEmpty())
                    assertEquals(if (id == 1) 43L else -1L, stream.length)
                }
            }
            playback.get(2, TimeUnit.SECONDS)
            assertEquals(2, downloader.durationRequests)
            release.countDown()
            pending.get(5, TimeUnit.SECONDS)
        } finally {
            release.countDown()
            workers.shutdownNow()
            workers.awaitTermination(5, TimeUnit.SECONDS)
        }
    }

    @Test fun `known empty file lists are distinct from unavailable metadata`() {
        downloader.durationBody = fileMetadata(emptyList())
        val playlist = service.getPlaylistExtractor("quranicaudio://playlist/qari/1").apply { fetchPage() }
        assertEquals(0L, playlist.streamCount)
        assertTrue(playlist.initialPage.items.isEmpty())
        assertNotNull(service.files.cached(1))
        for (qari in service.catalog.snapshot().filter { it.id != 1 }) downloader.durationBodies[qari.id] = fileMetadata(qari = qari)
        val home = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
        assertTrue(home.initialPage.items.none { it.url == "quranicaudio://surah/1/1" })
        assertThrows(ContentNotAvailableException::class.java) { service.getStreamExtractor("quranicaudio://surah/1/1").fetchPage() }
    }

    @Test fun `search modes section qari and surah filters work without unrelated fallback`() {
        val search = service.getSearchExtractor("juhani")
        search.fetchPage()
        assertEquals((1..24).map { "quranicaudio://surah/1/$it" }, search.initialPage.items.map { it.url })
        val selected = service.getSearchExtractor("", emptyList(), listOf(FilterItem(10001, "Qari"), FilterItem(1112, "Surah 112")))
        selected.fetchPage()
        assertEquals("quranicaudio://surah/1/112", selected.initialPage.items.single().url)
        val section = service.getSearchExtractor("", listOf(FilterItem(1, "Reciters")), listOf(FilterItem(102, "Taraweeh")))
        section.fetchPage()
        assertEquals("quranicaudio://qari/2", section.initialPage.items.single().url)
        assertTrue(section.initialPage.items.single() is ChannelInfoItem)
        val playlists = service.getSearchExtractor("juhani", listOf(FilterItem(2, "Playlists")), emptyList())
        playlists.fetchPage()
        assertEquals(114L, (playlists.initialPage.items.single() as PlaylistInfoItem).streamCount)
        val empty = service.getSearchExtractor("no matching reciter")
        empty.fetchPage()
        assertTrue(empty.initialPage.items.isEmpty())
        assertEquals(2, downloader.requests)
        assertEquals(1, downloader.durationRequests)
    }

    @Test fun `all playlist pages have exactly 114 distinct surahs and cursors survive serialization`() {
        val playlist = service.getPlaylistExtractor("quranicaudio://playlist/qari/1")
        playlist.fetchPage()
        assertEquals(114L, playlist.streamCount)
        val urls = mutableListOf<String>()
        var page = playlist.initialPage
        while (true) {
            urls += page.items.map { it.url }
            if (!page.hasNextPage()) break
            val output = ByteArrayOutputStream()
            ObjectOutputStream(output).use { it.writeObject(page.nextPage) }
            val cursor = ObjectInputStream(ByteArrayInputStream(output.toByteArray())).use { it.readObject() as Page }
            page = service.getPlaylistExtractor(playlist.url).getPage(cursor)
        }
        assertEquals((1..114).map { "quranicaudio://surah/1/$it" }, urls)
        assertThrows(ParsingException::class.java) { playlist.getPage(Page("quranicaudio://playlist/qari/2#offset=24")) }
        assertThrows(ParsingException::class.java) { playlist.getPage(Page("${playlist.url}#offset=-1")) }
    }

    @Test fun `channels expose tracks and playlists tabs`() {
        val channel = service.getChannelExtractor("https://quranicaudio.com/quran/1")
        channel.fetchPage()
        assertEquals(listOf(ChannelTabs.TRACKS, ChannelTabs.PLAYLISTS), channel.tabs.map { it.contentFilters.single().name })
        assertEquals(2, channel.tabs.map { it.url }.distinct().size)
        assertTrue(channel.tabs.none { it.url == channel.url })
        channel.tabs.forEach { tab ->
            val restored = service.channelTabLHFactory.fromUrl(tab.url)
            assertEquals(tab.url, restored.url)
            assertEquals(tab.contentFilters.single().name, restored.contentFilters.single().name)
        }
        assertEquals(24, channel.initialPage.items.size)
        val tracks = service.getChannelTabExtractor(channel.tabs.first())
        tracks.fetchPage()
        assertEquals(24, tracks.initialPage.items.size)
        val playlists = service.getChannelTabExtractor(channel.tabs.last())
        playlists.fetchPage()
        assertEquals("quranicaudio://playlist/qari/1", playlists.initialPage.items.single().url)
        assertThrows(ParsingException::class.java) { playlists.getPage(tracks.initialPage.nextPage) }
        val root = service.getChannelExtractor(QuranicAudioUrls.BASE)
        root.fetchPage()
        assertEquals("QuranicAudio", root.name)
        assertEquals(24, root.initialPage.items.size)
    }

    @Test fun `filter snapshots do not wait for a pending catalog fetch`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        downloader.beforeResponse = {
            started.countDown()
            check(release.await(10, TimeUnit.SECONDS))
        }
        val workers = Executors.newFixedThreadPool(2)
        try {
            val load = workers.submit<List<Qari>> { service.catalog.get(downloader) }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            val snapshot = workers.submit<List<Qari>> { service.catalog.snapshot() }
            assertTrue(snapshot.get(2, TimeUnit.SECONDS).isEmpty())
            release.countDown()
            assertEquals(3, load.get(5, TimeUnit.SECONDS).size)
            assertEquals(3, service.catalog.snapshot().size)
        } finally {
            release.countDown()
            workers.shutdownNow()
            workers.awaitTermination(5, TimeUnit.SECONDS)
        }
    }

    @Test fun `opened playlists have upstream durations without fetching per track`() {
        val playlist = service.getPlaylistExtractor("quranicaudio://playlist/qari/1")
        playlist.fetchPage()
        assertEquals(43L, playlist.initialPage.items[0].duration)
        assertEquals(5972L, playlist.initialPage.items[1].duration)
        assertEquals(-1L, playlist.initialPage.items[2].duration)
        assertTrue(playlist.initialPage.items.sumOf { it.duration } > 0)
        service.getPlaylistExtractor(playlist.url).getPage(playlist.initialPage.nextPage)
        val channel = service.getChannelExtractor("quranicaudio://qari/1")
        channel.fetchPage()
        assertEquals(43L, channel.initialPage.items.first().duration)
        assertEquals(1, downloader.durationRequests)
    }

    @Test fun `file parser checks identities and keeps files without valid durations`() {
        val qari = service.catalog.get(downloader).first()
        val files = QuranicAudioFiles.parse(downloader.durationBody, qari)
        assertEquals((1..114).toSet(), files.keys)
        assertEquals(43L, files[1])
        assertEquals(5972L, files[2])
        assertEquals(-1L, files[3])
        assertThrows(ParsingException::class.java) { QuranicAudioFiles.parse(downloader.durationBody, qari.copy(id = 99)) }
        assertThrows(ParsingException::class.java) { QuranicAudioFiles.parse(downloader.durationBody, qari.copy(path = "other/")) }
        for (invalid in listOf("NaN", "Infinity", "-1", "0", "1e100")) {
            val page = JsonParser.`object`().from(downloader.durationBody)
            page.getArray("nodes").getObject(1).getArray("data")[7] = invalid
            val parsed = QuranicAudioFiles.parse(JsonWriter.string(page), qari)
            assertEquals(files.keys, parsed.keys)
            assertEquals(-1L, parsed[1])
            assertEquals(5972L, parsed[2])
        }
        assertThrows(ParsingException::class.java) { QuranicAudioFiles.parse("not JSON", qari) }
    }

    @Test fun `unavailable file lists never invent playlists and do not stop direct playback`() {
        downloader.durationStatus = 503
        val stream = service.getStreamExtractor("quranicaudio://surah/1/1")
        stream.fetchPage()
        assertEquals(-1L, stream.length)
        assertTrue(stream.audioStreams.isNotEmpty())
        assertEquals(0, downloader.durationRequests)
        val playlist = service.getPlaylistExtractor("quranicaudio://playlist/qari/1")
        assertThrows(ExtractionException::class.java) { playlist.fetchPage() }
        assertThrows(ExtractionException::class.java) { service.getChannelExtractor("quranicaudio://qari/1").fetchPage() }
        assertEquals(2, downloader.durationRequests)
        stream.fetchPage()
        assertTrue(stream.audioStreams.isNotEmpty())
        assertEquals(2, downloader.durationRequests)
        downloader.durationStatus = 200
        playlist.fetchPage()
        assertEquals(114L, playlist.streamCount)
        assertEquals(3, downloader.durationRequests)
        val fresh = QuranicAudioService(12345, preferences)
        val qari = fresh.catalog.get(downloader).first()
        for (id in 1..17) {
            val reciter = qari.copy(id = id)
            downloader.durationBody = fileMetadata(qari = reciter)
            assertNotNull(fresh.files.load(reciter, downloader))
        }
        assertNull(fresh.files.cached(1))
        downloader.durationBody = fileMetadata()
        fresh.files.load(qari, downloader)
        assertEquals(43L, fresh.files.cached(1)?.get(1) ?: -1L)
    }

    @Test fun `bundled icon is square monochrome and transparent`() {
        val manifest = JsonParser.`object`().from(javaClass.getResource("/plugin.json")!!.readText())
        val icon = ImageIO.read(javaClass.getResource("/${manifest.getString("icon")}"))
        assertEquals(256, icon.width)
        assertEquals(256, icon.height)
        assertTrue(icon.colorModel.hasAlpha())
        var transparent = false
        var opaque = false
        for (y in 0 until icon.height) for (x in 0 until icon.width) {
            val pixel = icon.getRGB(x, y)
            val alpha = pixel ushr 24
            if (alpha == 0) transparent = true else assertEquals(0, pixel and 0xffffff)
            if (alpha == 255) opaque = true
        }
        assertTrue(transparent)
        assertTrue(opaque)
    }

    @Test fun `catalog cache is persisted profile local and refreshed after expiry`() {
        service.catalog.get(downloader)
        QuranicAudioService(12345, preferences).catalog.get(downloader)
        assertEquals(1, downloader.requests)
        QuranicAudioService(12345, MemoryPreferences()).catalog.get(downloader)
        assertEquals(2, downloader.requests)
        preferences.putString("catalog_fetched_at", "1")
        QuranicAudioService(12345, preferences).catalog.get(downloader)
        assertEquals(3, downloader.requests)
        preferences.putString("catalog_json", "not JSON")
        QuranicAudioService(12345, preferences).catalog.get(downloader)
        assertEquals(4, downloader.requests)
    }

    @Test fun `catalog errors do not overwrite valid saved state`() {
        service.catalog.get(downloader)
        val original = preferences.getString("catalog_json")
        preferences.putString("catalog_fetched_at", "1")
        downloader.status = 503
        assertThrows(ParsingException::class.java) { QuranicAudioService(12345, preferences).catalog.get(downloader) }
        assertEquals(original, preferences.getString("catalog_json"))
        downloader.status = 200
        downloader.body = "{\"wrong\":true}"
        assertThrows(ParsingException::class.java) { QuranicAudioService(12345, preferences).catalog.get(downloader) }
        assertEquals(original, preferences.getString("catalog_json"))
        assertThrows(ParsingException::class.java) { QuranicAudioCatalog.parse("[]") }
    }

    @Test fun `unknown reciters fail and Arabic normalization and suggestions work`() {
        assertThrows(ContentNotAvailableException::class.java) { service.getStreamExtractor("quranicaudio://surah/9999/1").fetchPage() }
        assertEquals("القران", normalize("القُرْآن"))
        assertTrue(service.suggestionExtractor.suggestionList("juhani").any { it.contains("Juhani") })
        assertTrue(service.searchQHFactory.getFilterItem(10001)!!.name.contains("الجهني"))
        assertTrue(service.searchQHFactory.availableSortFilter.filterGroups.last().filterItems.size > 1)
        for (query in listOf("Haramain Taraweeh", "تراويح الحرمين")) {
            val result = service.getSearchExtractor(query).apply { fetchPage() }.initialPage.items
            assertEquals((1..24).map { "quranicaudio://surah/2/$it" }, result.map { it.url })
        }
    }
}
