/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shawared

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.InputStream
import java.io.IOException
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
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class ShawaredTest {
    private lateinit var downloader: FixtureDownloader
    private lateinit var prefs: MemoryPreferences
    private lateinit var service: ShawaredService
    @Before fun setup() {
        downloader = FixtureDownloader()
        prefs = MemoryPreferences()
        NewPipe.init(downloader)
        service = ShawaredService(34567, prefs)
    }
    private fun search(query: String, mode: Int = 0) = service.getSearchExtractor(service.searchQHFactory.fromQuery(query, listOf(FilterItem(mode, "mode")), emptyList())).apply { fetchPage() }
    private fun stream(url: String = "${ShawaredUrls.BASE}/poems/test-poem") = service.getStreamExtractor(url).apply { fetchPage() }
    private fun manyPoems() {
        val poems = downloader.catalog.getArray("poems")
        val source = JsonWriter.string(poems.getObject(0))
        poems.clear()
        for (i in 1..60) poems.add(JsonParser.`object`().from(source).apply { put("id", "poem-$i"); remove("recitations") })
        // Supply real catalog recordings, not an invented number of tracks.
        for (i in 0 until 60) poems.getObject(i)["recitations"] = JsonArray().apply {
            add(JsonParser.`object`().from("""{"id":"take","reciter":"reader-one","duration":1}"""))
        }
    }
    @Suppress("UNCHECKED_CAST") private fun <T> roundTrip(value: T): T {
        val bytes = ByteArrayOutputStream().also { out -> ObjectOutputStream(out).use { it.writeObject(value) } }.toByteArray()
        return ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() as T }
    }

    @Test fun `manifest entry retains assigned service identity and profile preferences`() {
        val manifest = JsonParser.`object`().from(javaClass.getResource("/plugin.json")!!.readText())
        val entry = Class.forName(manifest.getString("entryClass")).getConstructor().newInstance() as WizeStreamPlugin
        val created = entry.createService(45678, object : WizeStreamPluginContext {
            override fun getPluginId() = manifest.getString("pluginId")
            override fun getPreferences() = prefs
            override fun getProfileId() = "test-profile"
            override fun getHostVersionCode() = 1056000
            override fun getHostVersionName() = "1.56.0"
        })
        assertEquals(45678, created.serviceId)
        assertEquals("Shawared", created.serviceInfo.name)
        created.kioskList.defaultKioskExtractor.fetchPage()
        assertNotNull(prefs.getString("catalog_json"))
        assertEquals(listOf("AUDIO"), created.serviceInfo.mediaCapabilities.map { it.name })
    }

    @Test fun `strict stream and person handlers accept English aliases without networking`() {
        for (url in listOf("${ShawaredUrls.BASE}/poems/test-poem", "${ShawaredUrls.BASE}/en/poems/test-poem?b=2", "${ShawaredUrls.BASE}/poems/test-poem?recording=live-take&b=1")) {
            assertEquals(LinkType.STREAM, service.getLinkTypeByUrl(url))
            val handler = service.streamLHFactory.fromUrl(url)
            assertEquals(handler.id, service.streamLHFactory.fromUrl(service.streamLHFactory.getUrl(handler.id)).id)
        }
        for (path in listOf("reciters", "poets", "reciters/reader-one", "en/poets/poet-one")) assertEquals(LinkType.CHANNEL, service.getLinkTypeByUrl("${ShawaredUrls.BASE}/$path"))
        for (url in listOf(
            "https://shawared.com.evil/poems/test-poem", "https://shawared.com@evil/poems/test-poem", "http://shawared.com/poems/test-poem",
            "https://shawared.com:8080/poems/test-poem", "https://shawared.com/poems/%2e%2e", "https://shawared.com/poems/test-poem/extra",
            "https://shawared.com/poems/test-poem?b=0", "https://shawared.com/poems/test-poem?b=bad", "https://shawared.com/poems/test-poem?recording=bad/part",
            "https://shawared.com/poems/test-poem?b=1&b=2", "https://shawared.com/poems/test-poem?recording=%ZZ", "file:///poems/test-poem"
        )) assertFalse(url, service.streamLHFactory.acceptUrl(url))
        assertFalse(service.channelTabLHFactory.acceptUrl("${ShawaredUrls.BASE}/reciters#tracks"))
        assertFalse(service.channelTabLHFactory.acceptUrl("${ShawaredUrls.BASE}/reciters/reader-one#channels"))
        assertThrows(ParsingException::class.java) { service.streamLHFactory.getUrl("test-poem//0") }
        assertThrows(ParsingException::class.java) { ShawaredUrls.channelUrl("poets/../reciters") }
        assertEquals(0, downloader.requests.size)
    }

    @Test fun `recent feed and search return actual recordings without per card requests`() {
        assertEquals(SHAWARED_FEEDS.map { if (it.key == "recent") "أحدث القصائد" else it.name }.toSet(), service.kioskList.availableKiosks)
        val home = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
        assertEquals(2, home.initialPage.items.size)
        assertEquals(setOf("studio-take", "live-take"), home.initialPage.items.map { ShawaredUrls.track(it.url)!!.recording }.toSet())
        assertTrue(home.initialPage.items.all { it is StreamInfoItem && it.streamType == StreamType.AUDIO_STREAM && it.serviceId == 34567 })
        assertEquals(12L, (home.initialPage.items.first() as StreamInfoItem).duration)
        for (query in listOf("قصيدة تجربة", "Test poem", "شاعر التجربة", "Test Reader", "نص الشطر")) assertEquals(query, 2, search(query).initialPage.items.size)
        assertTrue(search("nothing matches").initialPage.items.isEmpty())
        assertEquals(1, downloader.requests.size)
        assertEquals(3, service.searchQHFactory.availableContentFilter.filterGroups.single().filterItems.size)
        assertNotNull(service.searchQHFactory.getFilterItem(2))
        assertNull(service.searchQHFactory.getFilterItem(3))
    }

    @Test fun `home picker exposes stable theme and reciter feeds without networking`() {
        val kiosks = service.kioskList
        assertEquals(36, kiosks.availableKiosks.size)
        assertEquals(22, SHAWARED_FEEDS.count { it.key.startsWith("theme/") })
        assertEquals(13, SHAWARED_FEEDS.count { it.key.startsWith("reciter/") })
        assertEquals("أحدث القصائد", kiosks.defaultKioskId)
        val urls = mutableSetOf<String>()
        for (feed in SHAWARED_FEEDS) {
            val handler = kiosks.getListLinkHandlerFactoryByType(feed.name)
            assertEquals(if (feed.key == "recent") "أحدث القصائد" else feed.name, handler.fromUrl(feed.url).id)
            assertEquals(feed.url, handler.fromId(feed.name).url)
            assertTrue(urls.add(feed.url))
            assertEquals(feed.name, kiosks.getExtractorByUrl(feed.url, null).id)
            assertThrows(ParsingException::class.java) { handler.fromId("unknown") }
        }
        assertEquals("Recent", kiosks.getExtractorByUrl("${ShawaredUrls.BASE}/", null).id)
        assertThrows(ExtractionException::class.java) { kiosks.getExtractorByUrl("shawared://feed/theme/unknown", null) }
        assertThrows(ExtractionException::class.java) { kiosks.getExtractorByUrl("shawared://feed/theme/hikma?extra=1", null) }
        assertEquals(0, downloader.requests.size)
    }

    @Test fun `theme feeds use primary subject and reciter feeds select recordings not whole poems`() {
        val poem = downloader.catalog.getArray("poems").getObject(0)
        poem["theme"] = "hikma"
        val reciter = downloader.catalog.getObject("reciters").remove("reader-one") as com.grack.nanojson.JsonObject
        reciter["id"] = "khalid-al-sharafi"
        downloader.catalog.getObject("reciters")["khalid-al-sharafi"] = reciter
        poem.getArray("recitations").getObject(0)["reciter"] = "khalid-al-sharafi"
        val kiosks = service.kioskList
        fun items(key: String) = kiosks.getExtractorById(SHAWARED_FEEDS.first { it.key == key }.name, null).apply { fetchPage() }.initialPage.items
        assertEquals(2, items("theme/hikma").size)
        assertEquals(1, items("reciter/khalid-al-sharafi").size)
        assertTrue(items("reciter/khalid-al-sharafi").single().url.contains("recording=studio-take"))
        assertTrue(items("theme/zuhd").isEmpty())
        assertTrue(items("reciter/ahmad-alnufais").isEmpty())
        assertEquals(1, downloader.requests.size)
    }

    @Test fun `filtered feed continuations retain their own membership after serialization`() {
        manyPoems()
        for ((i, row) in downloader.catalog.rows("poems").withIndex()) if (i != 59) row["theme"] = if (i % 2 == 0) "hikma" else "wasf"
        val kiosks = service.kioskList
        val first = kiosks.getExtractorById("الحكمة", null).apply { fetchPage() }.initialPage
        assertEquals(24, first.items.size)
        val last = kiosks.getExtractorByUrl("shawared://feed/theme/hikma", null).getPage(roundTrip(first.nextPage))
        assertEquals(6, last.items.size)
        assertFalse(last.hasNextPage())
        assertEquals((1..59 step 2).map { "poem-$it" }, (first.items + last.items).map { ShawaredUrls.track(it.url)!!.poem })
        assertThrows(ParsingException::class.java) { kiosks.getExtractorById("الوصف", null).getPage(first.nextPage) }
        assertEquals(1, downloader.requests.size)
    }

    @Test fun `people directories and tabs use typed people and recording cards`() {
        val search = search("reader", 1)
        assertTrue(search.initialPage.items.all { it is ChannelInfoItem })
        assertEquals(3, search.initialPage.items.size)
        val directory = service.getChannelExtractor(search.initialPage.items.first().url).apply { fetchPage() }
        assertTrue(directory.name.contains("شوارد"))
        assertEquals(ChannelTabs.CHANNELS, directory.tabs.single().contentFilters.single().name)
        val people = service.getChannelTabExtractor(directory.tabs.single()).apply { fetchPage() }
        assertEquals(2, people.initialPage.items.size)
        assertTrue(people.initialPage.items.all { it is ChannelInfoItem })
        val reader = service.getChannelExtractor(people.initialPage.items.first().url).apply { fetchPage() }
        assertEquals("سيرة تجريبية", reader.description)
        val tracks = service.getChannelTabExtractor(reader.tabs.single()).apply { fetchPage() }
        assertEquals(1, tracks.initialPage.items.size)
        assertTrue(tracks.initialPage.items.single() is StreamInfoItem)
        val poetTracks = service.getChannelTabExtractor(service.channelTabLHFactory.fromUrl("${ShawaredUrls.BASE}/en/poets/poet-one#tracks")).apply { fetchPage() }
        assertEquals(2, poetTracks.initialPage.items.size)
        assertEquals(2, downloader.requests.size)
        assertTrue(search("missing", 2).initialPage.items.single() is ChannelInfoItem)
        assertThrows(ContentNotAvailableException::class.java) { service.getChannelTabExtractor(service.channelTabLHFactory.fromUrl("${ShawaredUrls.BASE}/poets/unknown#tracks")).fetchPage() }
    }

    @Test fun `paging survives serialization and rejects mismatched lists and changed catalogs`() {
        manyPoems()
        val first = service.kioskList.defaultKioskExtractor.apply { fetchPage() }.initialPage
        assertEquals(24, first.items.size)
        val second = service.kioskList.defaultKioskExtractor.getPage(roundTrip(first.nextPage))
        val last = service.kioskList.defaultKioskExtractor.getPage(roundTrip(second.nextPage))
        assertEquals(24, second.items.size)
        assertEquals(12, last.items.size)
        assertFalse(last.hasNextPage())
        assertEquals(60, (first.items + second.items + last.items).map { it.url }.distinct().size)
        assertThrows(ParsingException::class.java) { search("").getPage(first.nextPage) }
        assertThrows(ParsingException::class.java) { service.kioskList.defaultKioskExtractor.getPage(Page("bad")) }
        assertThrows(ParsingException::class.java) { page(first.items, Page("owner#catalog=rev&offset=-1"), "owner", "rev") }
        downloader.catalog.getArray("poems").getObject(0)["title"] = "changed"
        val fresh = ShawaredService(34567, MemoryPreferences())
        assertThrows(ParsingException::class.java) { fresh.kioskList.defaultKioskExtractor.getPage(first.nextPage) }
    }

    @Test fun `audio source and inline transcript survive SDK info and serialization`() {
        val info = StreamInfo.getInfo(service.getStreamExtractor("${ShawaredUrls.BASE}/poems/test-poem"))
        assertEquals(StreamType.AUDIO_STREAM, info.streamType)
        assertEquals(MediaFormat.M4A, info.audioStreams.single().format)
        assertEquals("${ShawaredUrls.AUDIO}/test-poem/studio-take.012345abcdef.m4a", info.audioStreams.single().content)
        assertEquals(12L, info.duration)
        val caption = info.subtitles.single()
        assertFalse(caption.isUrl)
        assertFalse(caption.isAutoGenerated)
        assertEquals("ar", caption.languageTag)
        assertEquals(MediaFormat.SRT, caption.format)
        assertTrue(caption.content.startsWith("1\n00:00:00,480 --> 00:00:04,600\nنص الشطر الأول\n\n2\n00:00:05,160"))
        assertEquals(caption.content, roundTrip(info).subtitles.single().content)
        assertFalse(roundTrip(info).subtitles.single().isUrl)
        assertTrue(info.description.content.contains("CC BY-NC-SA 4.0"))
        assertTrue(info.description.content.contains("عجز ثان"))
        assertTrue(info.originalUrl.contains("recording=studio-take"))
        val restored = stream(info.originalUrl)
        assertEquals(info.audioStreams.single().content, restored.audioStreams.single().content)
        assertTrue(restored.getSubtitles(MediaFormat.VTT).isEmpty())
        val related = restored.relatedItems!!.items
        assertEquals(2, related.filterIsInstance<ChannelInfoItem>().size)
        assertEquals(1, related.filterIsInstance<StreamInfoItem>().size)
        assertTrue(related.none { it.url == restored.originalUrl })
        assertEquals(2, downloader.requests.size)
    }

    @Test fun `bare poem links acquire the canonical recording identity actually saved by the host`() {
        val info = StreamInfo.getInfo(service.getStreamExtractor("${ShawaredUrls.BASE}/poems/test-poem"))
        assertEquals("${ShawaredUrls.BASE}/poems/test-poem?recording=studio-take", info.url)
        assertEquals("test-poem/studio-take", info.id)
        val rows = downloader.poem.getArray("recitations")
        rows.add(rows.removeAt(0))
        val fresh = ShawaredService(34567, MemoryPreferences())
        val restored = StreamInfo.getInfo(fresh.getStreamExtractor(roundTrip(info).url))
        assertEquals(info.audioStreams.single().content, restored.audioStreams.single().content)
        assertEquals(info.id, restored.id)
        val newDefault = StreamInfo.getInfo(fresh.getStreamExtractor("${ShawaredUrls.BASE}/poems/test-poem"))
        assertTrue(newDefault.audioStreams.single().content.contains("live-take"))
    }

    @Test fun `explicit recording and verse links retain selection on reload`() {
        val detail = stream("${ShawaredUrls.BASE}/en/poems/test-poem?recording=live-take&b=1")
        assertTrue(detail.audioStreams.single().content.contains("live-take"))
        assertEquals(0L, detail.timeStamp)
        assertTrue(detail.originalUrl.endsWith("recording=live-take&b=1"))
        val verse = stream("${ShawaredUrls.BASE}/poems/test-poem?b=2")
        assertEquals(9L, verse.timeStamp)
        assertEquals(verse.originalUrl, stream(verse.originalUrl).originalUrl)
        assertThrows(ContentNotAvailableException::class.java) { stream("${ShawaredUrls.BASE}/poems/test-poem?b=99") }
        assertThrows(ContentNotAvailableException::class.java) { stream("${ShawaredUrls.BASE}/poems/test-poem?recording=removed") }
    }

    @Test fun `missing catalog audio uses the bundle and poems without recordings stay nonplayable`() {
        downloader.catalog.getArray("poems").getObject(0).getArray("recitations").getObject(0).remove("audio")
        assertNotNull(stream().audioStreams.single().content)
        setup()
        downloader.catalog.getArray("poems").getObject(0)["recitations"] = JsonArray()
        assertTrue(service.kioskList.defaultKioskExtractor.apply { fetchPage() }.initialPage.items.isEmpty())
        downloader.poem["recitations"] = JsonArray()
        assertThrows(ContentNotAvailableException::class.java) { stream() }
    }

    @Test fun `malformed and unsupported catalogs and unsafe audio keys are rejected`() {
        assertThrows(ParsingException::class.java) { parseCatalog("not json") }
        assertThrows(ParsingException::class.java) { parseCatalog("x".repeat(4 * 1024 * 1024 + 1)) }
        for ((key, value) in listOf("schema" to 2, "poems" to "bad", "poets" to "bad")) {
            val root = JsonParser.`object`().from(fixture("catalog"))
            root[key] = value
            assertThrows(ParsingException::class.java) { parseCatalog(JsonWriter.string(root)) }
        }
        for (audio in listOf("https://evil/file.m4a", "../test.m4a", "test-poem/../file.m4a", "test-poem/take.m4a?x=1", "other-poem/take.m4a", "test-poem/%2e%2e.m4a"))
            assertThrows(ParsingException::class.java) { ShawaredUrls.audio(audio, "test-poem") }
        val valid = JsonParser.`object`().from(fixture("catalog"))
        valid["future"] = "ignored"
        assertEquals(1, parseCatalog(JsonWriter.string(valid)).poems.size)
        valid.getArray("poems").add(valid.getArray("poems").getObject(0))
        assertThrows(ParsingException::class.java) { parseCatalog(JsonWriter.string(valid)) }
    }

    @Test fun `transcripts preserve repeated phrases and timing order and omit invalid cues`() {
        val row = downloader.poem.getArray("recitations").getObject(0)
        row["timeline"] = JsonParser.array().from("""[["1.1",5,6],["1.1",0.48,4.6],["missing",1,2],["99.1",2,3],["1.2",-1,2],["1.2",3,2],["1.2",3,99],["2.1",7,8]]""")
        val text = stream().subtitlesDefault.single().content
        assertEquals(2, Regex("نص الشطر الأول").findAll(text).count())
        assertTrue(text.indexOf("00:00:00,480") < text.indexOf("00:00:05,000"))
        assertTrue(text.contains("3\n00:00:07,000 --> 00:00:08,000\nصدر ثان"))
        setup()
        downloader.poem.getArray("recitations").getObject(0)["timeline"] = JsonArray()
        assertTrue(stream().subtitlesDefault.isEmpty())
    }

    @Test fun `whole verse timings also produce readable two line transcript cues`() {
        downloader.poem.getArray("recitations").getObject(0)["timeline"] = JsonParser.array().from("""[["1",0.48,9.26],["2",9.86,12.5]]""")
        val detail = stream("${ShawaredUrls.BASE}/poems/test-poem?b=2")
        assertEquals(9L, detail.timeStamp)
        assertTrue(detail.subtitlesDefault.single().content.contains("00:00:00,480 --> 00:00:09,260\nنص الشطر الأول\nنص الشطر الثاني\n\n"))
    }

    @Test fun `fresh saved catalogs restore within profile and expire or recover from corruption`() {
        service.catalog.get(downloader)
        val saved = ShawaredService(4, prefs)
        saved.catalog.get(downloader)
        assertEquals(1, downloader.requests.size)
        assertNull(ShawaredService(5, MemoryPreferences()).catalog.snapshot())
        prefs.putString("catalog_json", "broken")
        ShawaredService(6, prefs).catalog.get(downloader)
        assertEquals(2, downloader.requests.size)
        prefs.putString("catalog_fetched_at", "1")
        ShawaredService(7, prefs).catalog.get(downloader)
        assertEquals(3, downloader.requests.size)
    }

    @Test fun `catalog failures and bundle failures remain retryable and do not save invalid data`() {
        downloader.catalogStatus = 503
        assertThrows(ParsingException::class.java) { service.catalog.get(downloader) }
        assertNull(prefs.getString("catalog_json"))
        downloader.catalogStatus = 200
        service.catalog.get(downloader)
        downloader.status = 503
        assertThrows(ParsingException::class.java) { stream() }
        downloader.status = 404
        assertThrows(ContentNotAvailableException::class.java) { stream() }
        downloader.status = 200
        assertTrue(stream().audioStreams.isNotEmpty())
        assertEquals(5, downloader.requests.size)
        assertEquals(downloader.opened, downloader.closed)
    }

    @Test fun `ETag refresh keeps the catalog on 304 and retries failed refreshes`() {
        var time = 10_000_000L
        val cache = ShawaredCatalog(prefs) { time }
        val first = cache.get(downloader)
        time += ShawaredCatalog.MAX_AGE
        downloader.catalogStatus = 304
        assertSame(first, cache.get(downloader))
        assertEquals(listOf("\"fixture-v1\""), downloader.requests.last().headers()["If-None-Match"])
        assertEquals(time.toString(), prefs.getString("catalog_fetched_at"))
        time += ShawaredCatalog.MAX_AGE
        downloader.catalogStatus = 503
        assertThrows(ParsingException::class.java) { cache.get(downloader) }
        downloader.catalogStatus = 200
        downloader.catalog.getArray("poems").getObject(0)["title"] = "refreshed"
        assertNotEquals(first.revision, cache.get(downloader).revision)
        assertEquals(4, downloader.requests.size)
        assertEquals(downloader.opened, downloader.closed)
    }

    @Test fun `streamed JSON is bounded before parsing and responses close on every path`() {
        var consumed = 0
        downloader.streamBody = object : InputStream() {
            override fun read(): Int { consumed++; return 32 }
        }
        assertThrows(ParsingException::class.java) { service.catalog.get(downloader) }
        assertEquals(MAX_JSON_BYTES + 1, consumed)
        assertNull(prefs.getString("catalog_json"))
        assertEquals(1, downloader.closed)
        consumed = 0
        downloader.contentLength = (MAX_JSON_BYTES + 1L).toString()
        assertThrows(ParsingException::class.java) { service.catalog.get(downloader) }
        assertEquals(0, consumed)
        assertEquals(2, downloader.closed)
        downloader.contentLength = null
        downloader.streamBody = ByteArrayInputStream("invalid JSON".toByteArray())
        assertThrows(ParsingException::class.java) { service.catalog.get(downloader) }
        assertEquals(3, downloader.closed)
        downloader.streamBody = object : InputStream() { override fun read(): Int = throw IOException("Read failed") }
        assertThrows(IOException::class.java) { service.catalog.get(downloader) }
        assertEquals(4, downloader.closed)
        downloader.streamBody = null
        service.catalog.get(downloader)
        assertEquals(downloader.opened, downloader.closed)
        assertNotNull(prefs.getString("catalog_json"))
        downloader.streamBody = object : InputStream() { override fun read() = 32 }
        assertThrows(ParsingException::class.java) { stream() }
        assertEquals(downloader.opened, downloader.closed)
    }

    @Test fun `bundle cache evicts old entries and invalidates on catalog changes`() {
        var time = 10_000_000L
        val cache = ShawaredCatalog(prefs) { time }
        cache.get(downloader)
        for (i in 1..17) {
            downloader.extraBundles["${ShawaredUrls.CONTENT}/reciters/reader-$i/ar.json"] = JsonParser.`object`().from(fixture("person")).apply {
                getObject("person")["id"] = "reader-$i"
            }
            cache.bundle("reciters", "reader-$i", downloader)
        }
        cache.bundle("reciters", "reader-17", downloader)
        assertEquals(18, downloader.requests.size)
        cache.bundle("reciters", "reader-1", downloader)
        assertEquals(19, downloader.requests.size)
        time += ShawaredCatalog.MAX_AGE
        downloader.catalog["future"] = true
        cache.get(downloader)
        cache.bundle("reciters", "reader-17", downloader)
        assertEquals(21, downloader.requests.size)
    }

    @Test fun `pending person download does not block catalog browsing or poem playback`() {
        service.catalog.get(downloader)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        downloader.beforeStream = { url ->
            if (url.contains("/reciters/")) {
                entered.countDown()
                check(release.await(15, TimeUnit.SECONDS))
            }
        }
        val executor = Executors.newFixedThreadPool(2)
        try {
            val person = executor.submit { service.catalog.bundle("reciters", "reader-one", downloader) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val playback = executor.submit<StreamInfo> {
                val home = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
                assertEquals(2, home.initialPage.items.size)
                val info = StreamInfo.getInfo(service.getStreamExtractor(home.initialPage.items.first().url))
                assertEquals(info.url, StreamInfo.getInfo(service.getStreamExtractor(info.url)).url)
                info
            }.get(5, TimeUnit.SECONDS)
            assertTrue(playback.audioStreams.single().content.contains("studio-take"))
            assertFalse(person.isDone)
            release.countDown()
            person.get(5, TimeUnit.SECONDS)
            assertEquals(3, downloader.requests.size)
        } finally {
            release.countDown()
            executor.shutdownNow()
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test fun `bundle arriving after catalog refresh cannot repopulate the invalidated cache`() {
        var time = 10_000_000L
        val cache = ShawaredCatalog(prefs) { time }
        cache.get(downloader)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        downloader.beforeStream = { url ->
            if (url.contains("/reciters/")) {
                entered.countDown()
                check(release.await(15, TimeUnit.SECONDS))
            }
        }
        val executor = Executors.newFixedThreadPool(2)
        try {
            val old = executor.submit<com.grack.nanojson.JsonObject> { cache.bundle("reciters", "reader-one", downloader) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            time += ShawaredCatalog.MAX_AGE
            downloader.catalog["future"] = true
            executor.submit<Catalog> { cache.get(downloader) }.get(5, TimeUnit.SECONDS)
            downloader.person.getObject("person")["bio"] = "Updated biography"
            release.countDown()
            assertEquals("سيرة تجريبية", old.get(5, TimeUnit.SECONDS).getObject("person").getString("bio"))
            downloader.beforeStream = null
            assertEquals("Updated biography", cache.bundle("reciters", "reader-one", downloader).getObject("person").getString("bio"))
            assertEquals(4, downloader.requests.size)
        } finally {
            release.countDown()
            executor.shutdownNow()
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    @Test fun `malformed recording metadata is not cached and corrected responses can retry`() {
        downloader.poem.getArray("recitations").getObject(0)["audio"] = "../bad.m4a"
        assertThrows(ParsingException::class.java) { stream() }
        downloader.poem.getArray("recitations").getObject(0)["audio"] = "test-poem/studio-take.m4a"
        assertTrue(stream().audioStreams.single().content.endsWith("studio-take.m4a"))
        assertEquals(3, downloader.requests.size)
    }

    @Test fun `bundle identity mismatches are rejected and retryable`() {
        downloader.poem.getObject("poem")["id"] = "other"
        assertThrows(ParsingException::class.java) { stream() }
        downloader.poem.getObject("poem")["id"] = "test-poem"
        assertTrue(stream().audioStreams.isNotEmpty())
        assertEquals(3, downloader.requests.size)
    }
}
