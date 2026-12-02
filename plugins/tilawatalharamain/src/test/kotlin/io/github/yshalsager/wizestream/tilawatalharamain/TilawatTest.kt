/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import com.grack.nanojson.JsonParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Before
import org.junit.After
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class TilawatTest {
    private lateinit var downloader: FixtureDownloader
    private lateinit var preferences: MemoryPreferences
    private lateinit var service: TilawatService
    private lateinit var globals: RuntimeGlobals
    @After fun restore() { globals.close() }
    @Before fun setup() {
        globals = RuntimeGlobals()
        downloader = FixtureDownloader()
        preferences = MemoryPreferences()
        NewPipe.init(downloader)
        service = TilawatService(12345, preferences, downloader)
    }
    private fun channel(path: String = "/quran/c/61", mosque: String = "makkah") = service.getChannelExtractor(
        TilawatUrls.Ref(path, mosque).url).apply { fetchPage() }
    private fun search(mode: Int = 0, query: String = "الفاتحة", mosque: Int = 200, section: Int = 100) = service.getSearchExtractor(
        service.searchQHFactory.fromQuery(query, listOf(FilterItem(mode, "test")), listOf(FilterItem(mosque, "test"), FilterItem(section, "test")))
    ).apply { fetchPage() }
    private fun playlist() = service.getPlaylistExtractor(TilawatUrls.Ref("/quran/c/61", type = "playlist").url).apply { fetchPage() }
    @Suppress("UNCHECKED_CAST") private fun <T> restored(value: T): T {
        val bytes = ByteArrayOutputStream().also { ObjectOutputStream(it).use { out -> out.writeObject(value) } }.toByteArray()
        return ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() as T }
    }
    @Test fun `manifest entry requirements icon and profile context agree`() {
        val manifest = JsonParser.`object`().from(javaClass.getResource("/plugin.json")!!.readText())
        val entry = Class.forName(manifest.getString("entryClass")).getConstructor().newInstance() as WizeStreamPlugin
        val context = object : WizeStreamPluginContext {
            override fun getPluginId() = "io.github.yshalsager.wizestream.tilawatalharamain"
            override fun getProfileId() = "fixture-profile"
            override fun getPreferences() = this@TilawatTest.preferences
            override fun getHostVersionCode() = 1056000
            override fun getHostVersionName() = "1.56.0"
        }
        val created = entry.createService(54321, context)
        assertEquals(context.getPluginId(), manifest.getString("pluginId"))
        assertEquals(manifest.getString("name"), created.serviceInfo.name)
        assertEquals(54321, created.serviceId)
        assertEquals(9, manifest.getInt("versionCode"))
        assertEquals("0.1.8", manifest.getString("versionName"))
        assertEquals("2.0", manifest.getString("apiVersion"))
        assertEquals(1056000, manifest.getInt("minHostVersionCode"))
        assertEquals(24, manifest.getInt("minAndroidSdk"))
        assertEquals("boolean", manifest.getArray("settings").getObject(0).getString("type"))
        val icon = ImageIO.read(javaClass.getResource("/icon.png"))
        assertEquals(256, icon.width)
        assertEquals(256, icon.height)
        assertTrue(icon.colorModel.hasAlpha())
        assertTrue((0 until 256).any { x -> (0 until 256).any { y -> icon.getRGB(x, y).ushr(24) > 0 } })
        assertNotNull(javaClass.getResource("/TILAWAT_ARTWORK_NOTICE.txt"))
    }
    @Test fun `URL trust and roundtrips preserve mosque preference and original timestamp`() {
        for (prefix in listOf("p", "t", "q", "m", "prayers", "taraweeh", "quran", "miscellanies")) {
            val handler = service.streamLHFactory.fromUrl("${TilawatUrls.BASE}/$prefix/1?mosque=madinah&mode=video&t=42.75")
            val ref = TilawatUrls.requireRef(handler.id)
            assertEquals("madinah", ref.mosque)
            assertEquals(42L, ref.seconds)
            assertTrue(ref.video)
            assertEquals(handler.id, service.streamLHFactory.fromUrl(handler.url).id)
        }
        listOf("https://tilawatalharamain.com.evil/q/1", "https://tilawatalharamain.com@evil/q/1", "https://user@tilawatalharamain.com/q/1",
            "https://tilawatalharamain.com:8080/q/1", "https://tilawatalharamain.com:/q/1", "http://tilawatalharamain.com:443/q/1", "file:///q/1", "${TilawatUrls.BASE}/q/0", "${TilawatUrls.BASE}/q/-1",
            "${TilawatUrls.BASE}/q/%31", "${TilawatUrls.BASE}/q/1/extra", "${TilawatUrls.BASE}/q/1?mode=bad", "${TilawatUrls.BASE}/q/1?t=-1",
            "${TilawatUrls.BASE}/q/1?t=2592001", "${TilawatUrls.BASE}/q/1?t=1&t=2", "${TilawatUrls.BASE}/q/1?mosque=all", "${TilawatUrls.BASE}/q/1?next=https://evil.invalid",
            "${TilawatUrls.BASE}/q/1#tracks", "tilawatalharamain://other/quran/1").forEach { assertFalse(it, service.streamLHFactory.acceptUrl(it)) }
        assertTrue(service.channelLHFactory.acceptUrl(TilawatUrls.BASE))
        assertTrue(service.channelLHFactory.acceptUrl("${TilawatUrls.BASE}/quran/c/67"))
        assertFalse(service.playlistLHFactory.acceptUrl("${TilawatUrls.BASE}/quran/c/67"))
        assertTrue(service.playlistLHFactory.acceptUrl(TilawatUrls.Ref("/quran/c/61", type = "playlist").url))
        assertFalse(service.channelTabLHFactory.acceptUrl("${TilawatUrls.BASE}/quran#evil"))
        assertTrue(downloader.requests.isEmpty())
    }
    @Test fun `media and YouTube sources use strict approved hosts formats and IDs`() {
        listOf("media.altilawat.com", "tilawatalharamain.com", "tilawatalharamain1.com", "haramain.smart-fingers.com", "archive.org", "ia800001.us.archive.org").forEach {
            assertNotNull(TilawatUrls.audio("https://$it/file.mp3", "audio/mpeg"))
        }
        listOf("http://media.altilawat.com/file.mp3", "https://media.altilawat.com.evil/file.mp3", "https://user@media.altilawat.com/file.mp3",
            "https://media.altilawat.com:8080/file.mp3", "https://media.altilawat.com:/file.mp3", "https://archive.org/page.html", "https://evil.invalid/file.mp3", "https://ia1.us.archive.org/file.mp3").forEach {
            assertNull(it, TilawatUrls.audio(it, "audio/mpeg"))
        }
        assertNull(TilawatUrls.audio("https://media.altilawat.com/file.mp3", "text/html"))
        assertNotNull(TilawatUrls.youtube("https://youtu.be/a88Q5oiRJkY"))
        assertNotNull(TilawatUrls.youtube("https://www.youtube-nocookie.com/embed/a88Q5oiRJkY"))
        listOf("https://youtube.com.evil/embed/a88Q5oiRJkY", "https://user@youtube.com/embed/a88Q5oiRJkY", "https://youtube.com:8080/embed/a88Q5oiRJkY",
            "https://www.youtube.com/embed/a88Q5oiRJkY/extra", "https://youtu.be/short", "file:///embed/a88Q5oiRJkY").forEach { assertNull(TilawatUrls.youtube(it)) }
        assertEquals(TilawatUrls.ICON, TilawatUrls.image("https://evil.invalid/image.png"))
    }
    @Test fun `Top4Top MP3 shards support the older prayer without accepting arbitrary hosts or formats`() {
        for (shard in 'a'..'l') assertNotNull(TilawatUrls.audio("https://$shard.top4top.io/file.mp3", "audio/mpeg"))
        for (url in listOf("http://h.top4top.io/file.mp3", "https://h.top4top.io.evil/file.mp3", "https://user@h.top4top.io/file.mp3",
            "https://h.top4top.io:8080/file.mp3", "https://evil.top4top.io/file.mp3", "https://m.top4top.io/file.mp3", "https://h.top4top.io/page.html")) {
            assertNull(url, TilawatUrls.audio(url, "audio/mpeg"))
        }
        assertNull(TilawatUrls.audio("https://h.top4top.io/file.mp3", "text/html"))
        for (video in listOf(false, true)) {
            preferences.putBoolean("prefer_video", video)
            val extractor = service.getStreamExtractor("${TilawatUrls.BASE}/prayers/19164").apply { fetchPage() }
            val info = StreamInfo.getInfo(extractor)
            assertEquals(service.serviceId, info.serviceId)
            assertEquals(StreamType.AUDIO_STREAM, info.streamType)
            assertEquals(MediaFormat.MP3, info.audioStreams.single().format)
            assertEquals("https://h.top4top.io/m_29160vxhm8.mp3", info.audioStreams.single().content)
            assertTrue(info.audioStreams.single().requestHeaders.isNullOrEmpty())
            assertTrue(info.videoStreams.isEmpty())
        }
        assertTrue(downloader.requests.all { it.url().startsWith(TilawatUrls.BASE) })
    }
    @Test fun `home tabs parse separately and all four kiosks contain streams only without detail fanout`() {
        val original = setOf("Recent — Makkah", "Random — Makkah", "Recent — Madinah", "Random — Madinah")
        assertEquals(65, service.kioskList.availableKiosks.size)
        assertTrue(service.kioskList.availableKiosks.containsAll(original.map { TILAWAT_FEED_LABELS[it] ?: it }))
        for (name in original) {
            val feed = service.kioskList.getExtractorById(name, null).apply { fetchPage() }
            val items = feed.initialPage.items
            assertEquals(if (name.startsWith("Recent")) 2 else 1, items.size)
            assertTrue(items.all { it is StreamInfoItem && it.serviceId == service.serviceId })
            assertTrue(items.all { TilawatUrls.requireRef(it.url).mosque == if (name.endsWith("Madinah")) "madinah" else "makkah" })
            assertFalse(items.first().name.contains("عبدالله"))
        }
        assertEquals(2, downloader.sessions)
        assertTrue(downloader.requests.none { it.url().contains("/quran/") || it.url().contains("/prayers/") })
    }
    @Test fun `all collection feed picker entries build offline with stable URLs and captured modes`() {
        preferences.putBoolean("prefer_video", true)
        val kiosks = service.kioskList
        assertEquals(65, TILAWAT_FEEDS.size)
        assertEquals(65, TILAWAT_FEEDS.map { it.name }.distinct().size)
        val collections = TILAWAT_FEEDS.filter { it.ref.type == "collection-feed" }
        assertEquals(mapOf("makkah" to 34, "madinah" to 27), collections.groupingBy { it.ref.mosque }.eachCount())
        for (feed in TILAWAT_FEEDS) {
            val factory = kiosks.getListLinkHandlerFactoryByType(feed.name)
            val saved = restored(factory.fromId(feed.name))
            assertEquals(TILAWAT_FEED_LABELS[feed.name] ?: feed.name, factory.fromUrl(saved.url).id)
            val ref = TilawatUrls.requireRef(saved.url)
            assertTrue(feed.matches(ref))
            assertTrue(ref.video)
            assertEquals("feed", ref.kind)
            assertEquals(0L, ref.seconds)
            val reopened = kiosks.getExtractorByUrl(saved.url, null)
            assertEquals(TILAWAT_FEED_LABELS[feed.name] ?: feed.name, reopened.name)
        }
        assertTrue(downloader.requests.isEmpty())
        assertThrows(ParsingException::class.java) { kiosks.getExtractorByUrl(TilawatUrls.Ref("/quran/c/999", type = "collection-feed").url, null) }
        assertThrows(ParsingException::class.java) { kiosks.getExtractorByUrl(TilawatUrls.Ref("/quran/c/52", "madinah", type = "collection-feed").url, null) }
        assertThrows(ParsingException::class.java) { kiosks.getExtractorByUrl("${TilawatUrls.BASE}/quran/c/52", null) }
    }
    @Test fun `Badr main entry is a real SDK recording feed not a browse card and has no detail fanout`() {
        val feed = TILAWAT_FEEDS.single { it.ref.path == "/quran/c/52" }
        val info = KioskInfo.getInfo(service, feed.ref.url)
        assertTrue(info.errors.isEmpty())
        assertEquals(service.serviceId, info.serviceId)
        assertEquals(feed.name, info.name)
        assertTrue(info.name.contains("بدر التركي"))
        assertEquals(2, info.relatedItems.size)
        assertTrue(info.relatedItems.all { it is StreamInfoItem && it.serviceId == service.serviceId })
        assertEquals(channel("/quran/c/52").initialPage.items.map { it.url }, info.relatedItems.map { it.url })
        assertTrue(downloader.requests.none { Regex("/quran/[0-9]+$").containsMatchIn(it.url()) })
    }
    @Test fun `collection feed pages restore independently of later preference changes`() {
        downloader.manyTracks = true
        preferences.putBoolean("prefer_video", true)
        val descriptor = TILAWAT_FEEDS.single { it.ref.path == "/quran/c/61" }
        val first = service.kioskList.getExtractorById(descriptor.name, null).apply { fetchPage() }
        assertEquals(24, first.initialPage.items.size)
        val next = restored(first.initialPage.nextPage)
        val saved = restored(first.linkHandler)
        preferences.putBoolean("prefer_video", false)
        val reopened = service.kioskList.getExtractorByUrl(saved.url, null)
        val second = reopened.getPage(next)
        assertEquals(24, second.items.size)
        assertEquals(2, reopened.getPage(second.nextPage).items.size)
        assertTrue(second.items.all { TilawatUrls.requireRef(it.url).let { r -> r.mosque == "makkah" && r.video } })
        assertThrows(ParsingException::class.java) { reopened.getPage(Page(next.url.replace("makkah", "madinah"), next.id)) }
    }
    @Test fun `hierarchy keeps aggregate counts on channels and actual direct counts on playlists`() {
        val section = channel("/quran")
        assertEquals(listOf("channels"), section.tabs.map { it.contentFilters.single().name })
        val parents = service.getChannelTabExtractor(section.tabs.single()).apply { fetchPage() }.initialPage.items
        assertTrue(parents.all { it is ChannelInfoItem })
        assertEquals(1213L, (parents.first() as ChannelInfoItem).streamCount)
        val parent = channel("/quran/c/67")
        assertTrue(parent.initialPage.items.isEmpty())
        assertEquals(listOf("channels"), parent.tabs.map { it.contentFilters.single().name })
        val children = service.getChannelTabExtractor(parent.tabs.single()).apply { fetchPage() }.initialPage.items
        assertEquals(2, children.size)
        assertTrue(children.all { it is ChannelInfoItem })
        val leaf = channel()
        assertEquals(listOf("tracks", "playlists"), leaf.tabs.map { it.contentFilters.single().name })
        assertEquals(2, leaf.initialPage.items.size)
        val cards = service.getChannelTabExtractor(leaf.tabs.last()).apply { fetchPage() }.initialPage.items
        assertEquals(2L, (cards.single() as PlaylistInfoItem).streamCount)
        val playlistInfo = PlaylistInfo.getInfo(service, TilawatUrls.Ref("/quran/c/61", type = "playlist").url)
        assertTrue(playlistInfo.errors.isEmpty())
        assertEquals(2L, playlistInfo.streamCount)
        assertEquals(leaf.parentChannelName, playlistInfo.uploaderName)
        assertEquals(leaf.parentChannelUrl, playlistInfo.uploaderUrl)
        assertEquals("سورة الفاتحة Surat-Al-Fatiha", leaf.initialPage.items.first().name)
        assertEquals(-1L, leaf.initialPage.items.first().duration)
        assertEquals("/quran/c/67", TilawatUrls.requireRef(leaf.parentChannelUrl!!).path)
        assertTrue(downloader.requests.none { Regex("/(quran|prayers)/[0-9]+$").containsMatchIn(it.url()) })
        val badPlaylist = service.getPlaylistExtractor(TilawatUrls.Ref("/quran/c/67", type = "playlist").url)
        assertThrows(ParsingException::class.java) { badPlaylist.fetchPage() }
    }
    @Test fun `root and four section directories are discoverable and pinnable without recursive search`() {
        val root = channel("/")
        assertEquals(0, downloader.requests.size)
        assertEquals(listOf("channels"), root.tabs.map { it.contentFilters.single().name })
        assertEquals(4, service.getChannelTabExtractor(root.tabs.single()).apply { fetchPage() }.initialPage.items.size)
        val collections = search(1, "").initialPage.items
        assertEquals(7, collections.size)
        assertTrue(collections.all { it is ChannelInfoItem && service.channelLHFactory.acceptUrl(it.url) })
        assertTrue(downloader.requests.none { it.url().contains("/c/") })
        val queries = downloader.requests.filter { it.httpMethod() == "GET" && !it.url().endsWith("/search") }
        assertEquals(4, queries.size)
    }
    @Test fun `all main entries are typed local browse pages with both cities first`() {
        val entries = service.mainEntries(TilawatUrls.Ref("/quran/1", "madinah", true, 42))
        assertEquals(listOf("تصفح مكة", "تصفح المدينة", "المصاحف والقراء — مكة", "الفروض — مكة", "التراويح — مكة", "المنوعات — مكة",
            "المصاحف والقراء — المدينة", "الفروض — المدينة", "التراويح — المدينة", "المنوعات — المدينة"), entries.map { it.name })
        assertEquals(10, entries.map { it.url }.distinct().size)
        for (entry in entries) {
            assertEquals(service.serviceId, entry.serviceId)
            assertTrue(service.channelLHFactory.acceptUrl(entry.url))
            val ref = TilawatUrls.requireRef(restored(entry).url)
            assertTrue(ref.video)
            assertEquals(0L, ref.seconds)
        }
        assertTrue(downloader.requests.isEmpty())
    }
    @Test fun `both pinnable city roots expose all four sections reciters first with captured context`() {
        for ((city, name) in listOf("makkah" to "مكة", "madinah" to "المدينة")) {
            val saved = TilawatUrls.Ref("/", city, true).url
            preferences.putBoolean("prefer_video", false)
            val root = ChannelInfo.getInfo(service, saved)
            assertTrue(root.errors.isEmpty())
            assertEquals(service.serviceId, root.serviceId)
            assertEquals("تصفح $name", root.name)
            assertEquals(listOf("channels"), root.tabs.map { it.contentFilters.single().name })
            val children = service.getChannelTabExtractor(restored(root.tabs.single())).apply { fetchPage() }.initialPage.items
            assertEquals(listOf("المصاحف والقراء", "الفروض", "التراويح", "المنوعات"), children.map { it.name })
            assertEquals(listOf("/quran", "/prayers", "/taraweeh", "/miscellanies"), children.map { TilawatUrls.requireRef(it.url).path })
            assertTrue(children.all { it is ChannelInfoItem && it.serviceId == service.serviceId })
            assertTrue(children.all { TilawatUrls.requireRef(it.url).let { ref -> ref.mosque == city && ref.video } })
        }
        assertTrue(downloader.requests.isEmpty())
        assertEquals("المصاحف والقراء — المدينة", channel("/quran", "madinah").name)
    }
    @Test fun `reciter first browse order never remaps saved search section identifiers`() {
        for ((id, path) in listOf(101 to "/prayers", 102 to "/taraweeh", 103 to "/quran", 104 to "/miscellanies")) {
            val items = search(1, "", section = id).initialPage.items
            assertEquals(path, TilawatUrls.requireRef(items.first().url).path)
        }
        assertEquals("المصاحف والقراء", service.searchQHFactory.getFilterItem(103)!!.name)
        assertEquals("المنوعات", service.searchQHFactory.getFilterItem(104)!!.name)
        assertTrue(search(1, "المزيد").initialPage.items.any { TilawatUrls.requireRef(it.url).path == "/miscellanies" })
        assertTrue(search(1, "المصاحف").initialPage.items.any { TilawatUrls.requireRef(it.url).path == "/quran" })
    }
    @Test fun `Badr reciter clicks resolve real canonical collection without listing detail fanout`() {
        downloader.overrideBody = "<title>البحث</title><h2 class='title'>البحث</h2><li class='list-group-item'><a href='/quran/4517'>الفاتحة</a><span class='text-muted'>بدر التركي</span></li>"
        val row = restored(search(query = "الفاتحة").initialPage.items.single() as StreamInfoItem)
        assertEquals("بدر التركي", row.uploaderName)
        val target = row.uploaderUrl
        assertTrue(service.channelLHFactory.acceptUrl(target))
        assertFalse(service.streamLHFactory.acceptUrl(target))
        assertEquals("reciter", TilawatUrls.requireRef(target).type)
        assertTrue(downloader.requests.none { it.url().endsWith("/quran/4517") })
        downloader.overrideBody = null
        preferences.putBoolean("prefer_video", true)
        val info = ChannelInfo.getInfo(service, target)
        assertTrue(info.errors.isEmpty())
        assertEquals("المصحف المرتل للشيخ بدر التركي", info.name)
        assertEquals("/quran/c/52", TilawatUrls.requireRef(info.url).path)
        assertEquals("makkah", TilawatUrls.requireRef(info.url).mosque)
        assertFalse(TilawatUrls.requireRef(info.url).video)
        assertEquals(2, info.relatedItems.size)
        assertEquals(1, downloader.requests.count { it.url().endsWith("/quran/4517") })
        val second = ChannelInfo.getInfo(service, info.relatedItems.last().uploaderUrl)
        assertEquals(info.url, second.url)
        assertTrue(downloader.requests.none { it.url().contains("youtube") })
    }
    @Test fun `direct reciter tabs retain captured context and unknown authors never link a city root`() {
        val ref = TilawatUrls.Ref("/quran/4517", "madinah", true, type = "reciter")
        val handler = service.channelTabLHFactory.fromQuery(ref.url, listOf(FilterItem(-1, "tracks")), emptyList())
        val tab = service.getChannelTabExtractor(restored(handler)).apply { fetchPage() }
        assertEquals("/quran/c/52", TilawatUrls.requireRef(tab.linkHandler.id).path)
        assertEquals(2, tab.initialPage.items.size)
        assertTrue(tab.initialPage.items.all { TilawatUrls.requireRef(it.url).let { r -> r.mosque == "madinah" && r.video } })
        val prayer = service.track(TilawatRow("/prayers/37322", "الفروض", "بدر التركي"), TilawatUrls.Ref("/"))
        assertEquals("", prayer.uploaderUrl)
        assertFalse(service.channelLHFactory.acceptUrl(TilawatUrls.Ref("/prayers/37322", type = "reciter").url))
        val missing = TilawatUrls.Ref("/quran/999", type = "reciter")
        assertThrows(ContentNotAvailableException::class.java) { service.getChannelExtractor(missing.url) }
    }
    @Test fun `real public form protocol uses independent mosque sessions and server result markup`() {
        val first = search().initialPage.items
        assertEquals(2, first.size)
        assertEquals("عبدالله البعيجان", (first.first() as StreamInfoItem).uploaderName)
        assertEquals(3, downloader.requests.size)
        assertEquals(listOf("GET", "POST", "POST"), downloader.requests.map { it.httpMethod() })
        val second = search(mosque = 201, section = 103).initialPage.items
        assertEquals(1, second.size)
        assertEquals("madinah", TilawatUrls.requireRef(second.single().url).mosque)
        assertEquals(setOf("makkah", "madinah"), downloader.selected.values.toSet())
        assertEquals(6, downloader.requests.size)
        search()
        assertEquals(6, downloader.requests.size)
        val makkah = channel("/quran").tabs.single()
        val madinah = channel("/quran", "madinah").tabs.single()
        val a = service.getChannelTabExtractor(makkah).apply { fetchPage() }.initialPage.items.first().url
        val b = service.getChannelTabExtractor(madinah).apply { fetchPage() }.initialPage.items.first().url
        assertNotEquals(TilawatUrls.requireRef(a).path, TilawatUrls.requireRef(b).path)
    }
    @Test fun `CSRF expiry renews only the affected session once and fails clearly after bounded retry`() {
        downloader.expireOnce = true
        assertEquals(2, search().initialPage.items.size)
        assertEquals(2, downloader.sessions)
        assertEquals(6, downloader.requests.size)
        downloader.expireAlways = true
        val error = assertThrows(ExtractionException::class.java) { search(query = "البقرة") }
        assertTrue(error.message!!.contains("expired"))
        assertEquals(3, downloader.sessions)
        downloader.expireAlways = false
        assertEquals(2, search(query = "البقرة").initialPage.items.size)
        assertEquals(4, downloader.sessions)
    }
    @Test fun `serialized local pagination rejects foreign boundaries and changed evicted snapshots`() {
        downloader.manyTracks = true
        val first = playlist()
        assertEquals(50L, first.streamCount)
        assertEquals(24, first.initialPage.items.size)
        val page = restored(first.initialPage.nextPage)
        preferences.putBoolean("prefer_video", true)
        val second = first.getPage(page)
        assertEquals(24, second.items.size)
        assertFalse(TilawatUrls.requireRef(second.items.first().url).video)
        val third = first.getPage(restored(second.nextPage))
        assertEquals(2, third.items.size)
        assertNull(third.nextPage)
        assertThrows(ParsingException::class.java) { first.getPage(Page("https://evil.invalid", page.id)) }
        assertThrows(ParsingException::class.java) { first.getPage(Page(page.url, "25:${page.id.substringAfter(':')}")) }
        assertThrows(ParsingException::class.java) { first.getPage(Page(page.url, "-1:bad")) }
        // A new service emulates cache eviction/process restoration without sharing public sessions.
        downloader.changeList = true
        val nextService = TilawatService(12345, preferences, downloader)
        val reloaded = nextService.getPlaylistExtractor(TilawatUrls.Ref("/quran/c/61", type = "playlist").url).apply { fetchPage() }
        val error = assertThrows(ParsingException::class.java) { reloaded.getPage(page) }
        assertTrue(error.message!!.contains("refresh required"))
    }
    @Test fun `search and list preferences are captured in stable URLs not mutable continuations`() {
        downloader.manyTracks = true
        val handler = service.searchQHFactory.fromQuery("الفاتحة", emptyList(), emptyList())
        preferences.putBoolean("prefer_video", true)
        val captured = service.getSearchExtractor(handler).apply { fetchPage() }
        assertFalse(TilawatUrls.requireRef(captured.initialPage.items.first().url).video)
        val resumed = service.getSearchExtractor(restored(handler)).getPage(restored(captured.initialPage.nextPage))
        assertEquals(24, resumed.items.size)
        assertTrue(resumed.items.all { !TilawatUrls.requireRef(it.url).video })
        val preferred = search()
        assertTrue(TilawatUrls.requireRef(preferred.initialPage.items.first().url).video)
        val list = service.getChannelExtractor("${TilawatUrls.BASE}/quran/c/61").apply { fetchPage() }
        assertTrue(TilawatUrls.requireRef(list.id).video)
        preferences.putBoolean("prefer_video", false)
        val restoredChannel = service.getChannelExtractor(list.url).apply { fetchPage() }
        assertEquals(list.id, restoredChannel.id)
        val tracks = list.tabs.first()
        val tab = service.getChannelTabExtractor(tracks).apply { fetchPage() }
        val restoredTab = service.getChannelTabExtractor(service.channelTabLHFactory.fromUrl(tracks.url))
        assertTrue(restoredTab.getPage(restored(tab.initialPage.nextPage)).items.all { TilawatUrls.requireRef(it.url).video })
    }
    @Test fun `MP3 details retain unknown metadata breadcrumb owner and source timestamp through StreamInfo`() {
        val audio = service.getStreamExtractor("${TilawatUrls.BASE}/q/1?mosque=madinah&mode=audio&t=42.75").apply { fetchPage() }
        assertEquals(service.serviceId, audio.serviceId)
        assertEquals("سورة الفاتحة Surat Al-Fatihah", audio.name)
        assertEquals("مصحف الشيخ عبدالله الجهني من المسجد الحرام", audio.uploaderName)
        assertEquals("/quran/c/1", TilawatUrls.requireRef(audio.uploaderUrl).path)
        assertEquals("madinah", TilawatUrls.requireRef(audio.originalUrl).mosque)
        assertEquals(42L, audio.timeStamp)
        assertEquals(-1L, audio.length)
        assertNull(audio.textualUploadDate)
        assertEquals(MediaFormat.MP3, audio.audioStreams.single().format)
        assertEquals("https://media.altilawat.com/AlFatihah.mp3", audio.audioStreams.single().content)
        val info = StreamInfo.getInfo(audio)
        assertEquals(StreamType.AUDIO_STREAM, info.streamType)
        assertEquals(42L, info.startPosition)
        assertTrue(info.videoStreams.isEmpty())
        assertTrue(info.subtitles.isEmpty())
        preferences.putBoolean("prefer_video", true)
        assertEquals(service.serviceId, service.getStreamExtractor(audio.originalUrl).serviceId)
        assertTrue(downloader.requests.all { it.url().startsWith(TilawatUrls.BASE) })
    }
    @Test fun `native YouTube ownership and Related shortcut survive serialization without YouTube networking`() {
        val audio = service.getStreamExtractor("${TilawatUrls.BASE}/quran/1?t=15").apply { fetchPage() }
        val before = downloader.requests.size
        val related = audio.relatedItems!!.items
        val video = restored(related.filterIsInstance<StreamInfoItem>().single())
        assertTrue(video.name.startsWith("مشاهدة الفيديو — "))
        assertEquals(NewPipe.getService("YouTube").serviceId, video.serviceId)
        assertTrue(video.url.endsWith("t=15s"))
        assertEquals("", video.uploaderUrl)
        assertEquals(10, related.filterIsInstance<ChannelInfoItem>().size)
        assertEquals(listOf("تصفح مكة", "تصفح المدينة"), related.filterIsInstance<ChannelInfoItem>().take(2).map { it.name })
        assertEquals(before, downloader.requests.size)
        val owner = NewPipe.getService(video.serviceId).getStreamExtractor(video.url)
        assertEquals(video.serviceId, owner.serviceId)
        preferences.putBoolean("prefer_video", true)
        val handedOff = service.getStreamExtractor("${TilawatUrls.BASE}/quran/1?t=15")
        assertEquals(video.serviceId, handedOff.serviceId)
        assertTrue(handedOff.originalUrl.endsWith("t=15s"))
        assertTrue(downloader.requests.none { it.url().contains("youtube") })
    }
    @Test fun `host sparse-author channel calls hand off whole native YouTube extractors without claiming their URLs`() {
        val youtube = NewPipe.getService("YouTube")
        val urls = listOf("https://www.youtube.com/channel/UCKhfVQD2rleusA3sn2S1zSw", "https://www.youtube.com/@Haramayn")
        for (url in urls) {
            assertFalse(service.channelLHFactory.acceptUrl(url))
            val opened = (service as org.schabi.newpipe.extractor.StreamingService).getChannelExtractor(url)
            assertSame(youtube, opened.service)
            assertEquals(youtube.serviceId, opened.serviceId)
            assertEquals(youtube.getChannelExtractor(url).javaClass, opened.javaClass)
            assertEquals(youtube.channelLHFactory.fromUrl(url).id, restored(opened.linkHandler).id)
        }
        assertTrue(downloader.requests.isEmpty())
        val own = service.getChannelExtractor(TilawatUrls.Ref("/", "madinah", true).url).apply { fetchPage() }
        assertSame(service, own.service)
        assertEquals("تصفح المدينة", own.name)
        assertTrue(TilawatUrls.requireRef(own.id).video)
        assertTrue(downloader.requests.isEmpty())
    }
    @Test fun `misrouted channel compatibility never accepts foreign lookalikes or video URLs`() {
        for (url in listOf("https://youtube.com.evil/channel/UCKhfVQD2rleusA3sn2S1zSw", "https://evil.invalid/channel/UCKhfVQD2rleusA3sn2S1zSw",
            "file:///channel/UCKhfVQD2rleusA3sn2S1zSw", "https://www.youtube.com/watch?v=a88Q5oiRJkY")) {
            assertThrows(ParsingException::class.java) { service.getChannelExtractor(url) }
        }
        assertTrue(downloader.requests.isEmpty())
    }
    @Test fun `video is a preference so audio only recordings remain playable and never invent a video card`() {
        preferences.putBoolean("prefer_video", true)
        val audio = service.getStreamExtractor("${TilawatUrls.BASE}/prayers/37322").apply { fetchPage() }
        assertEquals(service.serviceId, audio.serviceId)
        assertEquals(StreamType.AUDIO_STREAM, audio.streamType)
        assertTrue(audio.relatedItems!!.items.none { it is StreamInfoItem })
        assertEquals("https://media.altilawat.com/20261130-2033.mp3", audio.audioStreams.single().content)
    }
    @Test fun `untrusted detail sources are never followed and unusable recordings fail clearly`() {
        downloader.overrideBody = fixture("detail").replace("https://media.altilawat.com/", "https://evil.invalid/")
        assertEquals(NewPipe.getService("YouTube").serviceId, service.getStreamExtractor("${TilawatUrls.BASE}/quran/1").serviceId)
        downloader.overrideBody = downloader.overrideBody!!.replace("https://www.youtube.com/", "https://evil.invalid/")
        assertThrows(ContentNotAvailableException::class.java) { service.getStreamExtractor("${TilawatUrls.BASE}/quran/1") }
        assertTrue(downloader.requests.all { it.url().startsWith(TilawatUrls.BASE) })
    }
    @Test fun `empty categories search and malformed pages do not fabricate recordings or fan out`() {
        val empty = channel("/quran/c/999")
        assertEquals(listOf("tracks"), empty.tabs.map { it.contentFilters.single().name })
        assertTrue(empty.initialPage.items.isEmpty())
        val before = downloader.requests.size
        assertTrue(search(query = "").initialPage.items.isEmpty())
        assertEquals(before, downloader.requests.size)
        downloader.overrideBody = fixture("empty")
        assertTrue(search(query = "no match").initialPage.items.isEmpty())
        downloader.overrideBody = "<html>not the site</html>"
        assertThrows(ParsingException::class.java) { channel("/quran/c/998") }
        assertThrows(ParsingException::class.java) { service.searchQHFactory.fromQuery("x".repeat(501)) }
        assertEquals(2, service.searchQHFactory.availableContentFilter.filterGroups.single().filterItems.size)
        assertEquals(2, service.searchQHFactory.availableSortFilter.filterGroups.size)
    }
    @Test fun `bounded cache expires errors are retryable and rate limits do not trigger immediate retries`() {
        var now = 0L
        val api = TilawatApi(downloader) { now }
        val ref = TilawatUrls.Ref("/quran")
        api.page(ref)
        api.page(ref)
        assertEquals(3, downloader.requests.size)
        now = 300_000
        api.page(ref)
        assertEquals(5, downloader.requests.size)
        for (i in 1..17) api.page(ref.copy(path = "/quran/c/$i"))
        api.page(ref)
        assertEquals(41, downloader.requests.size)
        downloader.status = 500
        assertThrows(ExtractionException::class.java) { api.page(ref.copy(path = "/prayers")) }
        downloader.status = 200
        api.page(ref.copy(path = "/prayers"))
        downloader.status = 429
        assertThrows(ExtractionException::class.java) { api.page(ref.copy(path = "/taraweeh")) }
        val count = downloader.requests.size
        downloader.status = 200
        assertThrows(ExtractionException::class.java) { api.page(ref.copy(path = "/miscellanies")) }
        assertEquals(count, downloader.requests.size)
        now += 2000
        api.page(ref.copy(path = "/miscellanies"))
    }
    @Test fun `profile instances isolate public sessions caches and preferences without persisting anonymous state`() {
        channel("/quran")
        val otherPreferences = MemoryPreferences().apply { putBoolean("prefer_video", true) }
        val other = TilawatService(12345, otherPreferences, downloader)
        val otherChannel = other.getChannelExtractor("${TilawatUrls.BASE}/quran").apply { fetchPage() }
        assertTrue(TilawatUrls.requireRef(otherChannel.id).video)
        assertEquals(2, downloader.sessions)
        assertEquals(6, downloader.requests.size)
        assertFalse(preferences.getBoolean("prefer_video"))
        assertNull(preferences.getString("cookies"))
        assertNull(otherPreferences.getString("token"))
    }
    @Test fun `kiosk URLs retain their captured preference when reopened by the native SDK`() {
        val feed = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
        preferences.putBoolean("prefer_video", true)
        val reopened = service.kioskList.getExtractorByUrl(feed.url, null).apply { fetchPage() }
        assertTrue(reopened.initialPage.items.all { !TilawatUrls.requireRef(it.url).video })
        val fresh = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
        assertTrue(fresh.initialPage.items.all { TilawatUrls.requireRef(it.url).video })
        val factory = service.kioskList.getListLinkHandlerFactoryByType("Recent — Makkah")
        assertEquals("أحدث التلاوات — الحرم المكي", factory.fromUrl(factory.fromId("Recent — Makkah").url).id)
    }
    @Test fun `cookie rotation expiration and path scope use only approved public session cookies`() {
        val api = TilawatApi(downloader)
        val ref = TilawatUrls.Ref("/quran")
        downloader.responseCookies = listOf("XSRF-TOKEN=scoped; Path=/quran; Secure", "lase=foreign; Domain=evil.invalid; Path=/")
        api.page(ref)
        downloader.responseCookies = emptyList()
        api.page(ref.copy(path = "/prayers"))
        assertFalse(downloader.requests.last().headers()["Cookie"]!!.single().contains("XSRF-TOKEN="))
        api.page(ref.copy(path = "/quran/c/67"))
        assertTrue(downloader.requests.last().headers()["Cookie"]!!.single().contains("XSRF-TOKEN=scoped"))
        downloader.responseCookies = listOf("XSRF-TOKEN=deleted; Max-Age=0; Path=/quran; Secure")
        api.page(ref.copy(path = "/quran/c/68"))
        downloader.responseCookies = emptyList()
        api.page(ref.copy(path = "/quran/c/61"))
        assertFalse(downloader.requests.last().headers()["Cookie"]!!.single().contains("XSRF-TOKEN="))
    }
    @Test fun `redirects and bad search states fail locally without following remote continuations`() {
        val handler = service.searchQHFactory.fromQuery("الفاتحة")
        for (bad in listOf(handler.url.replace("mode=0", "mode=9"), handler.url.replace("mosque=200", "mosque=999"),
            handler.url.replace("tilawatalharamain://search", "https://evil.invalid/search"), handler.url + "&mode=0")) {
            val forged = org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler(bad, bad, handler.searchString, emptyList(), emptyList())
            assertThrows(ParsingException::class.java) { service.getSearchExtractor(forged) }
        }
        assertTrue(downloader.requests.isEmpty())
        downloader.status = 302
        assertThrows(ExtractionException::class.java) { search() }
        assertEquals(1, downloader.requests.size)
        downloader.status = 200
        downloader.latestUrl = "https://evil.invalid/search"
        assertThrows(ExtractionException::class.java) { search() }
        assertEquals(2, downloader.requests.size)
        downloader.latestUrl = null
        assertTrue(search().initialPage.items.isNotEmpty())
    }
    @Test fun `failed mosque selection never produces mislabeled recording lists and can be retried`() {
        downloader.selectionStatus = false
        assertThrows(ExtractionException::class.java) { search(mosque = 201) }
        assertEquals(2, downloader.requests.size)
        downloader.selectionStatus = true
        assertTrue(search(mosque = 201).initialPage.items.all { TilawatUrls.requireRef(it.url).mosque == "madinah" })
        assertEquals(2, downloader.sessions)
    }
    @Test fun `opaque and missing host inputs are rejected by every URL predicate without throwing`() {
        for (url in listOf("mailto:test@example.com", "https:opaque", "data:text/html,test", "https:///quran/1", "tilawatalharamain:opaque", "", "//evil.invalid/q/1")) {
            assertFalse(service.streamLHFactory.acceptUrl(url))
            assertFalse(service.channelLHFactory.acceptUrl(url))
            assertFalse(service.playlistLHFactory.acceptUrl(url))
            assertFalse(service.channelTabLHFactory.acceptUrl(url))
            assertNull(TilawatUrls.publicRef(url))
            assertNull(TilawatUrls.audio(url, "audio/mpeg"))
            assertNull(TilawatUrls.youtube(url))
            assertEquals(TilawatUrls.ICON, TilawatUrls.image(url))
        }
        val legacy = service.streamLHFactory.fromUrl("http://tilawatalharamain.com:80/q/1?mosque=madinah&t=42")
        assertEquals("/quran/1", TilawatUrls.requireRef(legacy.id).path)
        assertTrue(legacy.url.startsWith("https://tilawatalharamain.com/"))
        assertTrue(service.channelLHFactory.acceptUrl("http://tilawatalharamain.com/quran/c/67"))
        assertFalse(service.streamLHFactory.acceptUrl("http://user@tilawatalharamain.com/q/1"))
        assertTrue(downloader.requests.isEmpty())
    }
    @Test fun `missing or deleted required lase cookie reselects Madinah before a data GET`() {
        val api = TilawatApi(downloader)
        val ref = TilawatUrls.Ref("/quran", "madinah")
        downloader.responseCookies = listOf("lase=deleted; Max-Age=0; Path=/; Secure")
        assertEquals("/quran/c/73", api.page(ref).categories.first().path)
        downloader.responseCookies = emptyList()
        assertEquals("/quran/c/73", api.page(ref, fresh = true).categories.first().path)
        assertEquals(2, downloader.sessions)
        assertEquals(0, downloader.defaultMosqueGets)
        downloader.bootstrapCookies = false
        val before = downloader.requests.size
        assertThrows(ParsingException::class.java) { TilawatApi(downloader).page(ref) }
        assertEquals(before + 1, downloader.requests.size)
        assertEquals(0, downloader.defaultMosqueGets)
    }
    @Test fun `server forgotten mosque with a live local cookie is reselected before a would-be Makkah 200 GET`() {
        var now = 0L
        val api = TilawatApi(downloader) { now }
        val ref = TilawatUrls.Ref("/quran", "madinah")
        assertEquals("/quran/c/73", api.page(ref).categories.first().path)
        downloader.selected.clear()
        now = 300_001
        assertEquals("/quran/c/73", api.page(ref).categories.first().path)
        assertEquals(1, downloader.sessions)
        assertEquals(0, downloader.defaultMosqueGets)
        assertEquals(2, downloader.requests.count { it.url().endsWith("/change-mosque") })
        val before = downloader.requests.size
        api.page(ref)
        assertEquals(before, downloader.requests.size)
    }
    @Test fun `GET reconfirmation renews expired server sessions and failed selection is never reused by search`() {
        val api = TilawatApi(downloader)
        val ref = TilawatUrls.Ref("/quran", "madinah")
        api.page(ref)
        downloader.expireSelectionOnce = true
        assertEquals("/quran/c/73", api.page(ref, fresh = true).categories.first().path)
        assertEquals(2, downloader.sessions)
        assertEquals(0, downloader.defaultMosqueGets)
        downloader.selectionStatus = false
        assertThrows(ExtractionException::class.java) { api.page(ref.copy(path = "/prayers")) }
        downloader.selectionStatus = true
        assertTrue(api.page(ref.copy(path = "/"), query = "الفاتحة").tracks.isNotEmpty())
        assertEquals(3, downloader.sessions)
        assertEquals("madinah", downloader.selected.values.last())
    }
    @Test fun `feed channel and playlist share one category cache without mixing cities or searches`() {
        val api = TilawatApi(downloader)
        val ref = TilawatUrls.Ref("/quran/c/61", type = "collection-feed")
        val first = api.page(ref)
        assertSame(first, api.page(ref.copy(type = "site")))
        assertSame(first, api.page(ref.copy(type = "playlist")))
        assertSame(first, api.page(ref.copy(type = "site", video = true)))
        assertEquals(3, downloader.requests.size)
        assertEquals(1, downloader.requests.count { it.url().endsWith("/quran/c/61") })
        api.page(ref.copy(mosque = "madinah"))
        assertEquals(2, downloader.sessions)
        assertEquals(2, downloader.requests.count { it.url().endsWith("/quran/c/61") })
        api.page(ref.copy(type = "site"), query = "الفاتحة")
        assertEquals("الفاتحة", downloader.lastSearch)
        assertSame(first, api.page(ref.copy(type = "playlist")))
    }
    @Test fun `local Arabic matching normalizes variants while server form text stays unchanged`() {
        assertTrue(service.suggestionExtractor.suggestionList("الفَاتِحَة").contains("الفاتحة"))
        assertTrue(service.suggestionExtractor.suggestionList("ألبقره").contains("البقرة"))
        assertTrue(search(1, "ألْمُصْحَف").initialPage.items.any { TilawatUrls.requireRef(it.url).path == "/quran" })
        val query = "  الفَاتِحَة  "
        search(query = query)
        assertEquals(query, downloader.lastSearch)
        val empty = service.getPlaylistExtractor(TilawatUrls.Ref("/quran/c/999", type = "playlist").url).apply { fetchPage() }
        assertEquals(0L, empty.streamCount)
        assertTrue(empty.initialPage.items.isEmpty())
    }
    @Test fun `SDK downloader parameters never override the injected site transport`() {
        NewPipe.init(object : org.schabi.newpipe.extractor.downloader.Downloader() {
            override fun execute(request: org.schabi.newpipe.extractor.downloader.Request): org.schabi.newpipe.extractor.downloader.Response = error("Host site downloader used")
            override fun executeAsync(request: org.schabi.newpipe.extractor.downloader.Request, callback: AsyncCallback): org.schabi.newpipe.extractor.downloader.CancellableCall = error("Unused")
        })
        assertTrue(channel().initialPage.items.isNotEmpty())
        assertTrue(search().initialPage.items.isNotEmpty())
        assertTrue(service.getStreamExtractor("${TilawatUrls.BASE}/quran/1").apply { fetchPage() }.audioStreams.isNotEmpty())
    }
    @Test fun `missing CSRF public form fails before mosque or search POST`() {
        downloader.malformedBootstrap = true
        assertThrows(ParsingException::class.java) { search() }
        assertEquals(1, downloader.requests.size)
        downloader.malformedBootstrap = false
        assertTrue(search().initialPage.items.isNotEmpty())
    }
}
