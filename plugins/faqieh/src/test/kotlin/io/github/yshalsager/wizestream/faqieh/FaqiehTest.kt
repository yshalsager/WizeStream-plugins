/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.faqieh

import com.grack.nanojson.JsonParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class FaqiehTest {
    private lateinit var downloader: FixtureDownloader
    private lateinit var preferences: MemoryPreferences
    private lateinit var service: FaqiehService
    @Before fun setup() {
        downloader = FixtureDownloader()
        preferences = MemoryPreferences()
        NewPipe.init(downloader)
        service = FaqiehService(12345, preferences)
    }
    private fun search(mode: Int, query: String = "الصلاة") = service.getSearchExtractor(
        service.searchQHFactory.fromQuery(query, listOf(FilterItem(mode, "test")), emptyList())
    ).apply { fetchPage() }

    @Test fun `entry manifest settings and website icon are valid`() {
        val manifest = JsonParser.`object`().from(javaClass.getResource("/plugin.json")!!.readText())
        val entry = Class.forName(manifest.getString("entryClass")).getConstructor().newInstance() as WizeStreamPlugin
        val context = object : WizeStreamPluginContext {
            override fun getPluginId() = manifest.getString("pluginId")
            override fun getPreferences() = this@FaqiehTest.preferences
            override fun getProfileId() = "profile-a"
            override fun getHostVersionCode() = 1056000
            override fun getHostVersionName() = "1.56.0"
        }
        val created = entry.createService(54321, context)
        assertEquals(54321, created.serviceId)
        assertEquals(manifest.getString("name"), created.serviceInfo.name)
        assertEquals(4, manifest.getInt("versionCode"))
        assertEquals("boolean", manifest.getArray("settings").getObject(0).getString("type"))
        val icon = ImageIO.read(javaClass.getResource("/icon.png"))
        assertEquals(256, icon.width)
        assertEquals(256, icon.height)
        assertTrue(icon.colorModel.hasAlpha())
    }

    @Test fun `URL handlers are local strict and preserve mode and timestamp`() {
        val urls = listOf("https://faqieh.com/ar/media/1?t=42.75", "https://faqieh.com/en/media/1?mode=video&t=15", "faqieh://media/1?mode=audio&t=0")
        for (url in urls) {
            assertTrue(url, service.streamLHFactory.acceptUrl(url))
            val handler = service.streamLHFactory.fromUrl(url)
            assertEquals(handler.id, service.streamLHFactory.fromUrl(handler.url).id)
        }
        listOf("https://faqieh.com.evil/ar/media/1", "https://faqieh.com@evil/ar/media/1", "https://faqieh.com:8080/ar/media/1",
            "file:///ar/media/1", "faqieh://media/0", "faqieh://media/1/extra", "https://faqieh.com/ar/media/%31",
            "faqieh://media/1?t=-1", "faqieh://media/1?t=9223372036854775807", "faqieh://media/1?mode=bad",
            "faqieh://media/1?t=1&t=2", "faqieh://media/1#videos", "https://files.faqieh.com/cached-audio").forEach {
            assertFalse(it, service.streamLHFactory.acceptUrl(it))
        }
        assertFalse(service.channelLHFactory.acceptUrl("https://faqieh.com/ar/media/1"))
        assertTrue(service.channelLHFactory.acceptUrl("https://faqieh.com/ar/speakers/10"))
        assertTrue(service.channelLHFactory.acceptUrl("https://faqieh.com/en/channels/20"))
        assertTrue(service.playlistLHFactory.acceptUrl("faqieh://playlists/30?mode=video"))
        assertEquals(0, downloader.requests.size)
    }

    @Test fun `feeds keep cached audio native and use Arabic audio label without changing YouTube routing`() {
        val audio = service.kioskList.defaultKioskExtractor.apply { fetchPage() }.initialPage
        assertEquals(3, audio.items.size)
        assertEquals(service.serviceId, audio.items[0].serviceId)
        assertEquals(StreamType.AUDIO_STREAM, (audio.items[0] as StreamInfoItem).streamType)
        assertEquals(NewPipe.getService("YouTube").serviceId, audio.items[1].serviceId)
        assertEquals(StreamType.VIDEO_STREAM, (audio.items[1] as StreamInfoItem).streamType)
        assertEquals(downloader.row(2).label() + " صوتي", audio.items[1].name)
        assertEquals(downloader.row(1).label(), audio.items[0].name)
        assertTrue(audio.items[2].name.contains("unavailable"))
        val video = service.kioskList.getExtractorById("Video", null).apply { fetchPage() }.initialPage
        assertEquals(NewPipe.getService("YouTube").serviceId, video.items[0].serviceId)
        assertTrue(video.items[0].url.startsWith("https://www.youtube.com/watch?v="))
        assertEquals(downloader.row(1).label(), video.items[0].name)
        assertEquals(StreamType.VIDEO_STREAM, (video.items[0] as StreamInfoItem).streamType)
        assertTrue((video.items[0] as StreamInfoItem).uploaderUrl.startsWith("https://www.youtube.com/channel/"))
        assertEquals(1, downloader.requests.size)
    }

    @Test fun `continuations fetch the server next page and reject foreign owners`() {
        val home = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
        val page = home.initialPage.nextPage
        val bytes = ByteArrayOutputStream().also { ObjectOutputStream(it).use { out -> out.writeObject(page) } }.toByteArray()
        val restored = ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() as Page }
        val second = home.getPage(restored)
        assertEquals(1, second.items.size)
        assertEquals(4, FaqiehUrls.ref(second.items.single().url)!!.number.toInt())
        assertNull(second.nextPage)
        assertTrue(downloader.requests.last().contains("page=2"))
        val before = downloader.requests.size
        assertThrows(ParsingException::class.java) { home.getPage(Page("https://evil.invalid/#page=2")) }
        assertThrows(ParsingException::class.java) { home.getPage(Page("${home.url}#page=0")) }
        assertEquals(before, downloader.requests.size)
    }

    @Test fun `bad server continuations fail instead of looping`() {
        downloader.overrideNext = 1
        assertThrows(ParsingException::class.java) { service.kioskList.defaultKioskExtractor.fetchPage() }
        downloader.overrideNext = "bad"
        assertThrows(ParsingException::class.java) { service.kioskList.defaultKioskExtractor.fetchPage() }
        downloader.overrideNext = 2
        service.kioskList.defaultKioskExtractor.fetchPage()
    }

    @Test fun `all search content modes map to native types and short queries do not hit the API`() {
        assertEquals(7, service.searchQHFactory.availableContentFilter.filterGroups.single().filterItems.size)
        assertEquals(service.serviceId, search(0).initialPage.items[0].serviceId)
        assertEquals(NewPipe.getService("YouTube").serviceId, search(1).initialPage.items[0].serviceId)
        assertTrue(search(2).initialPage.items.last() is ChannelInfoItem)
        assertTrue(search(3).initialPage.items.last() is ChannelInfoItem)
        assertTrue(search(4).initialPage.items.last() is PlaylistInfoItem)
        val before = downloader.requests.size
        assertTrue(search(0, "ال").initialPage.items.isEmpty())
        assertTrue(service.suggestionExtractor.suggestionList("ال").isEmpty())
        assertEquals(before, downloader.requests.size)
        assertEquals(2, search(2, "").initialPage.items.size)
    }

    @Test fun `transcript hits stay timestamped without per result detail fetches`() {
        val extractor = search(5)
        val hits = extractor.initialPage.items
        assertEquals(2, hits.size)
        val ref = FaqiehUrls.ref(hits[0].url)!!
        assertEquals(1L, ref.number)
        assertEquals(42L, ref.seconds)
        assertFalse(ref.video)
        assertEquals(1, downloader.requests.size)
        val stream = service.getStreamExtractor(hits[0].url).apply { fetchPage() }
        assertEquals(service.serviceId, stream.serviceId)
        assertEquals(42L, stream.timeStamp)
        val videoHit = search(6).initialPage.items[0]
        val video = service.getStreamExtractor(videoHit.url)
        assertEquals(NewPipe.getService("YouTube").serviceId, video.serviceId)
        assertTrue(video.originalUrl.contains("t=42s"))
        assertTrue(downloader.requests.all { it.startsWith(FaqiehUrls.API) })
    }

    @Test fun `search page cap is enforced locally`() {
        val extractor = search(0)
        val before = downloader.requests.size
        assertThrows(ParsingException::class.java) { extractor.getPage(Page("${extractor.url}#page=101")) }
        assertEquals(before, downloader.requests.size)
    }

    @Test fun `speakers and channels expose media video and playlist tabs with correct filters`() {
        for ((kind, id, filter) in listOf(Triple("speakers", 10, "speaker_id"), Triple("channels", 20, "channel_id"))) {
            val channel = service.getChannelExtractor("https://faqieh.com/ar/$kind/$id").apply { fetchPage() }
            assertTrue(channel.name.isNotBlank())
            assertEquals(setOf("tracks", "videos", "playlists"), channel.tabs.map { it.contentFilters.single().name }.toSet())
            assertTrue(downloader.requests.any { it.contains("$filter=$id") })
            for (tab in channel.tabs) {
                val page = service.getChannelTabExtractor(tab).apply { fetchPage() }.initialPage
                if (tab.contentFilters.single().name == "playlists") assertTrue(page.items.single() is PlaylistInfoItem)
                else assertTrue(page.items[0] is StreamInfoItem)
            }
        }
    }

    @Test fun `playlist counts are server counts not fabricated page sizes`() {
        val playlist = service.getPlaylistExtractor("https://faqieh.com/ar/playlists/30").apply { fetchPage() }
        assertEquals("سلسلة الصلاة", playlist.name)
        assertEquals(4L, playlist.streamCount)
        assertEquals(3, playlist.initialPage.items.size)
        assertTrue(downloader.requests.any { it.contains("playlist_id=30") })
        assertEquals(1, playlist.getPage(playlist.initialPage.nextPage).items.size)
    }

    @Test fun `cached audio preserves source timestamps and lazily exposes safe SRT URLs`() {
        val extractor = service.getStreamExtractor("https://faqieh.com/ar/media/1?t=12").apply { fetchPage() }
        assertEquals(12L, extractor.timeStamp)
        assertEquals(162L, extractor.length)
        assertEquals(StreamType.AUDIO_STREAM, extractor.streamType)
        assertEquals("https://files.faqieh.com/cached-audio", extractor.audioStreams.single().content)
        assertNull(extractor.audioStreams.single().format)
        assertTrue(extractor.videoStreams.isEmpty())
        val subtitles = extractor.subtitlesDefault
        assertEquals("https://faqieh.com/api/v1/media/1/transcripts/ar/download.srt", subtitles.single().content)
        assertEquals(MediaFormat.SRT, subtitles.single().format)
        assertTrue(extractor.getSubtitles(MediaFormat.VTT).isEmpty())
        assertEquals(1, downloader.requests.size)
        assertEquals("https://faqieh.com/ar/media/1?mode=audio&t=12", extractor.originalUrl)
    }

    @Test fun `explicit audio mode survives public original URL reload under video preference`() {
        preferences.putBoolean("prefer_video", true)
        val audio = service.getStreamExtractor("faqieh://media/1?mode=audio&t=42.75").apply { fetchPage() }
        assertEquals(service.serviceId, audio.serviceId)
        assertTrue(audio.originalUrl.contains("mode=audio"))
        val reloaded = service.getStreamExtractor(audio.originalUrl).apply { fetchPage() }
        assertEquals(service.serviceId, reloaded.serviceId)
        assertEquals(42L, reloaded.timeStamp)
        assertEquals(42L, FaqiehUrls.ref("https://faqieh.com/ar/media/1?t=42.75")!!.seconds)
    }

    @Test fun `cold uncached URLs and video preference return the native owning YouTube extractor`() {
        val extractor = service.getStreamExtractor("https://faqieh.com/ar/media/2?t=15")
        assertEquals(NewPipe.getService("YouTube").serviceId, extractor.serviceId)
        assertTrue(extractor.originalUrl.contains("t=15s"))
        preferences.putBoolean("prefer_video", true)
        val video = service.getStreamExtractor("https://faqieh.com/ar/media/1")
        assertEquals(NewPipe.getService("YouTube").serviceId, video.serviceId)
        assertEquals(2, downloader.requests.size)
    }

    @Test fun `unavailable video never substitutes cached audio`() {
        assertThrows(ContentNotAvailableException::class.java) { service.getStreamExtractor("faqieh://media/3") }
        downloader.row(1)["source_available"] = false
        val item = service.mediaItem(downloader.row(1), true)
        assertEquals(service.serviceId, item.serviceId)
        assertEquals(StreamType.VIDEO_STREAM, item.streamType)
        assertTrue(item.name.endsWith("[unavailable]"))
        assertThrows(ContentNotAvailableException::class.java) { service.getStreamExtractor(item.url) }
        assertEquals(StreamType.AUDIO_STREAM, service.getStreamExtractor("faqieh://media/1?mode=audio").apply { fetchPage() }.streamType)
    }

    @Test fun `untrusted media image source and transcript URLs are not followed`() {
        assertNull(FaqiehUrls.file("https://files.faqieh.com.evil/audio"))
        assertNull(FaqiehUrls.file("https://files.faqieh.com@evil/audio"))
        assertNull(FaqiehUrls.file("http://files.faqieh.com/audio"))
        assertNull(FaqiehUrls.youtube("https://www.youtube.com.evil/watch?v=Q6Z2-dDd4-g"))
        assertNull(FaqiehUrls.youtube("file:///watch?v=Q6Z2-dDd4-g"))
        assertNull(FaqiehUrls.image("https://evil.invalid/image.png"))
        downloader.row(1)["audio_url"] = "https://evil.invalid/audio"
        val extractor = service.getStreamExtractor("faqieh://media/1")
        assertEquals(NewPipe.getService("YouTube").serviceId, extractor.serviceId)
        assertTrue(downloader.requests.all { it.startsWith(FaqiehUrls.API) })
    }

    @Test fun `related items use cached metadata without extra requests`() {
        service.kioskList.defaultKioskExtractor.fetchPage()
        val extractor = service.getStreamExtractor("faqieh://media/1").apply { fetchPage() }
        val before = downloader.requests.size
        val related = extractor.relatedItems!!.items
        assertEquals(6, related.size)
        assertTrue(related.first().name.startsWith("Play video — "))
        assertEquals(NewPipe.getService("YouTube").serviceId, related.first().serviceId)
        assertEquals(before, downloader.requests.size)
    }

    @Test fun `API cache expires and errors are retriable rather than cached`() {
        var clock = 0L
        val api = FaqiehApi { clock }
        api.get("/media", emptyMap(), downloader)
        api.get("/media", emptyMap(), downloader)
        assertEquals(1, downloader.requests.size)
        clock = 300_001
        api.get("/media", emptyMap(), downloader)
        assertEquals(2, downloader.requests.size)
        downloader.status = 500
        assertThrows(ExtractionException::class.java) { api.get("/speakers", emptyMap(), downloader) }
        downloader.status = 200
        api.get("/speakers", emptyMap(), downloader)
        assertEquals(4, downloader.requests.size)
    }

    @Test fun `API response cache is bounded`() {
        val api = FaqiehApi()
        for (index in 1..17) api.get("/media", mapOf("q" to "query$index"), downloader)
        api.get("/media", mapOf("q" to "query1"), downloader)
        assertEquals(18, downloader.requests.size)
    }

    @Test fun `rate limiting honors Retry After without automatic retries`() {
        var clock = 0L
        val api = FaqiehApi { clock }
        downloader.status = 429
        downloader.headers = mapOf("Retry-After" to listOf("60"))
        assertThrows(ExtractionException::class.java) { api.get("/media", emptyMap(), downloader) }
        downloader.status = 200
        assertThrows(ExtractionException::class.java) { api.get("/speakers", emptyMap(), downloader) }
        assertEquals(1, downloader.requests.size)
        clock = 60_000
        api.get("/media", emptyMap(), downloader)
        assertEquals(2, downloader.requests.size)
    }

    @Test fun `host converted 429 errors back off without opening a CAPTCHA flow`() {
        var clock = 0L
        val api = FaqiehApi { clock }
        downloader.hostThrottle = true
        val failure = assertThrows(ExtractionException::class.java) { api.get("/media", emptyMap(), downloader) }
        assertTrue(failure.message!!.contains("rate limit"))
        assertNull(failure.cause)
        downloader.hostThrottle = false
        assertThrows(ExtractionException::class.java) { api.get("/speakers", emptyMap(), downloader) }
        assertEquals(1, downloader.requests.size)
        clock = 60_000
        api.get("/media", emptyMap(), downloader)
        assertEquals(2, downloader.requests.size)
    }

    @Test fun `malformed data identities and timestamps fail validation`() {
        downloader.overrideBody = "{\"data\":null}"
        assertThrows(ParsingException::class.java) { service.kioskList.defaultKioskExtractor.fetchPage() }
        downloader.overrideBody = "not json"
        assertThrows(ParsingException::class.java) { service.kioskList.defaultKioskExtractor.fetchPage() }
        assertThrows(ParsingException::class.java) { resourceId(1.5) }
        assertThrows(ParsingException::class.java) { resourceId(0) }
        assertThrows(ParsingException::class.java) { resourceId("+1") }
    }

    @Test fun `service instances keep profile settings and caches isolated`() {
        service.kioskList.defaultKioskExtractor.fetchPage()
        val secondPreferences = MemoryPreferences().apply { putBoolean("prefer_video", true) }
        val second = FaqiehService(12345, secondPreferences)
        second.kioskList.defaultKioskExtractor.fetchPage()
        assertEquals(2, downloader.requests.size)
        assertEquals(service.serviceId, service.getStreamExtractor("https://faqieh.com/ar/media/1").serviceId)
        assertEquals(NewPipe.getService("YouTube").serviceId, second.getStreamExtractor("https://faqieh.com/ar/media/1").serviceId)
        assertFalse(preferences.getBoolean("prefer_video"))
    }

    @Test fun `foreign item identity survives page and Java item serialization`() {
        val item = service.mediaItem(downloader.row(1), true, 42)
        val bytes = ByteArrayOutputStream().also { ObjectOutputStream(it).use { out -> out.writeObject(item) } }.toByteArray()
        val restored = ObjectInputStream(ByteArrayInputStream(bytes)).use { it.readObject() as StreamInfoItem }
        assertEquals(NewPipe.getService("YouTube").serviceId, restored.serviceId)
        assertTrue(restored.url.endsWith("t=42s"))
        assertEquals(restored.serviceId, NewPipe.getService(restored.serviceId).getStreamExtractor(restored.url).serviceId)
        assertTrue(downloader.requests.isEmpty())
    }

    @Test fun `cached audio retains multiple FAQieh language tracks in StreamInfo`() {
        downloader.row(1).getArray("transcripts").add(json("language" to "en", "segments_count" to 8))
        val info = StreamInfo.getInfo(service.getStreamExtractor("faqieh://media/1?mode=audio&t=42"))
        assertEquals(service.serviceId, info.serviceId)
        assertEquals(StreamType.AUDIO_STREAM, info.streamType)
        assertEquals(setOf("ar", "en"), info.subtitles.map { it.languageTag }.toSet())
        assertTrue(info.subtitles.all { it.content.startsWith("${FaqiehUrls.API}/media/1/transcripts/") })
        assertEquals(42L, info.startPosition)
        assertTrue(info.videoStreams.isEmpty())
        assertTrue(info.videoOnlyStreams.isEmpty())
    }

    @Test fun `Play video shortcut retains timestamp and native ownership without extra requests`() {
        val audio = service.getStreamExtractor("faqieh://media/1?mode=audio&t=42").apply { fetchPage() }
        val before = downloader.requests.size
        val shortcut = audio.relatedItems!!.items.filterIsInstance<StreamInfoItem>().single()
        assertTrue(shortcut.name.startsWith("Play video — "))
        assertEquals(NewPipe.getService("YouTube").serviceId, shortcut.serviceId)
        assertEquals(StreamType.VIDEO_STREAM, shortcut.streamType)
        assertTrue(shortcut.url.endsWith("t=42s"))
        assertTrue(shortcut.uploaderUrl.startsWith("https://www.youtube.com/channel/"))
        assertEquals(shortcut.serviceId, NewPipe.getService(shortcut.serviceId).getStreamExtractor(shortcut.url).serviceId)
        assertEquals(before, downloader.requests.size)
    }

    @Test fun `cached only and unavailable sources do not invent Play video shortcuts`() {
        downloader.row(1)["source_available"] = false
        val unavailable = service.getStreamExtractor("faqieh://media/1").apply { fetchPage() }
        assertTrue(unavailable.relatedItems!!.items.none { it is StreamInfoItem })
        downloader.row(1)["source_available"] = true
        downloader.row(1)["source_url"] = "https://evil.invalid/watch?v=Q6Z2-dDd4-g"
        val unsupported = service.getStreamExtractor("faqieh://media/1").apply { fetchPage() }
        assertTrue(unsupported.relatedItems!!.items.none { it is StreamInfoItem })
    }

    @Test fun `ten home entries expose paginated topic searches using server keywords`() {
        assertEquals(setOf("Audio", "Video", "Tafsir", "Hadith", "Fiqh", "Seerah", "Aqeedah", "Usul al-Fiqh", "Arabic", "Tazkiyah"), service.kioskList.availableKiosks)
        for ((name, query) in service.topicQueries) {
            val factory = service.kioskList.getListLinkHandlerFactoryByType(name)
            assertEquals(name, factory.fromUrl(factory.fromId(name).url).id)
            val feed = service.kioskList.getExtractorById(name, null).apply { fetchPage() }
            assertEquals("faqieh://home/${name.lowercase().replace(' ', '-')}", feed.url)
            assertNotNull(FaqiehUrls.uri(feed.url))
            assertEquals(service.serviceId, feed.initialPage.items.first().serviceId)
            assertEquals(query, FaqiehUrls.query(FaqiehUrls.uri(downloader.requests.last())!!)["q"])
            assertEquals(1, feed.getPage(feed.initialPage.nextPage).items.size)
            val before = downloader.requests.size
            assertThrows(ParsingException::class.java) { feed.getPage(Page("${feed.url}#page=101")) }
            assertEquals(before, downloader.requests.size)
        }
        assertEquals(16, downloader.requests.size)
    }

    @Test fun `topic mode is captured while explicit Audio and Video ignore the default preference`() {
        val captured = service.kioskList.getExtractorById("Tafsir", null).apply { fetchPage() }
        preferences.putBoolean("prefer_video", true)
        assertEquals(service.serviceId, captured.getPage(captured.initialPage.nextPage).items.single().serviceId)
        val video = service.kioskList.getExtractorById("Tafsir", null).apply { fetchPage() }
        assertEquals(NewPipe.getService("YouTube").serviceId, video.initialPage.items.first().serviceId)
        val audio = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
        assertEquals(service.serviceId, audio.initialPage.items.first().serviceId)
    }
}
