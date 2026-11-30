/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfo

/** Opt-in public HTTP checks, not Android playback or YouTube transport tests. */
class TilawatLiveTest {
    @Test fun `public forms both mosques hierarchical catalogs and official MP3 range remain usable`() {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build()
        fun request(url: String) = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(30))
            .header("User-Agent", "WizeStream-plugins/0.1.0 (+https://github.com/yshalsager/WizeStream-plugins)")
        RuntimeGlobals().use {
        NewPipe.init(object : Downloader() {
            override fun execute(input: Request): Response = error("Tilawat must use its production private transport, not the host downloader")
            override fun executeAsync(input: Request, callback: AsyncCallback): CancellableCall = error("Unused")
        })
        val service = TilawatService(12345, MemoryPreferences())
        val entries = service.mainEntries(TilawatUrls.Ref("/"))
        assertEquals(listOf("تصفح مكة", "تصفح المدينة"), entries.take(2).map { it.name })
        assertEquals(10, entries.size)
        for (entry in entries.take(2)) {
            val root = service.getChannelExtractor(entry.url).apply { fetchPage() }
            val sections = service.getChannelTabExtractor(root.tabs.single()).apply { fetchPage() }.initialPage.items
            assertEquals(listOf("المصاحف والقراء", "الفروض", "التراويح", "المنوعات"), sections.map { it.name })
            for (section in sections) {
                val page = service.getChannelExtractor(section.url).apply { fetchPage() }
                assertFalse(page.tabs.isEmpty())
                assertTrue(page.name.startsWith(section.name + " — "))
            }
        }
        for (name in service.kioskList.availableKiosks) {
            val home = service.kioskList.getExtractorById(name, null).apply { fetchPage() }
            val definition = TILAWAT_FEEDS.single { it.name == name }
            if (definition.ref.type == "feed") assertEquals("Expected the site's five cards in $name", 5, home.initialPage.items.size)
            else {
                assertTrue("Verified collection has recordings: $name", home.initialPage.items.isNotEmpty())
                assertTrue(home.initialPage.items.size <= 24)
                assertTrue(home.initialPage.items.all { it.serviceId == service.serviceId && TilawatUrls.requireRef(it.url).let { r -> r.mosque == definition.ref.mosque && r.path.startsWith("/quran/") } })
            }
        }
        val catalogs = TilawatUrls.mosques.mapIndexed { index, mosque ->
            val search = service.getSearchExtractor(service.searchQHFactory.fromQuery("الفاتحة", emptyList(), listOf(FilterItem(200 + index, mosque)))).apply { fetchPage() }
            assertTrue("Expected public form results for $mosque", search.initialPage.items.isNotEmpty())
            assertTrue(search.initialPage.items.all { TilawatUrls.requireRef(it.url).mosque == mosque })
            val section = service.getChannelExtractor(TilawatUrls.Ref("/quran", mosque).url).apply { fetchPage() }
            assertEquals(listOf("channels"), section.tabs.map { it.contentFilters.single().name })
            service.getChannelTabExtractor(section.tabs.single()).apply { fetchPage() }.initialPage.items.map { TilawatUrls.requireRef(it.url).path }.toSet()
        }
        assertNotEquals(catalogs[0], catalogs[1])
        val parent = service.getChannelExtractor("${TilawatUrls.BASE}/quran/c/67").apply { fetchPage() }
        assertTrue(parent.initialPage.items.isEmpty())
        assertEquals(listOf("channels"), parent.tabs.map { it.contentFilters.single().name })
        val children = service.getChannelTabExtractor(parent.tabs.single()).apply { fetchPage() }.initialPage.items
        assertTrue(children.all { it is ChannelInfoItem })
        assertTrue(children.any { TilawatUrls.requireRef(it.url).path == "/quran/c/61" })
        val leaf = service.getChannelExtractor("${TilawatUrls.BASE}/quran/c/61").apply { fetchPage() }
        assertEquals(listOf("tracks", "playlists"), leaf.tabs.map { it.contentFilters.single().name })
        val playlistCard = service.getChannelTabExtractor(leaf.tabs.last()).apply { fetchPage() }.initialPage.items.single()
        val playlist = service.getPlaylistExtractor(playlistCard.url).apply { fetchPage() }
        assertEquals(114L, playlist.streamCount)
        assertEquals(24, playlist.initialPage.items.size)
        assertEquals(24, playlist.getPage(playlist.initialPage.nextPage).items.size)
        val reciterParent = service.getChannelExtractor("${TilawatUrls.BASE}/quran/c/68").apply { fetchPage() }
        assertEquals(listOf("channels"), reciterParent.tabs.map { it.contentFilters.single().name })
        val badr = service.getChannelExtractor("${TilawatUrls.BASE}/quran/c/52").apply { fetchPage() }
        val badrTrack = badr.initialPage.items.first { it.uploaderName == "بدر التركي" }
        val openedReciter = ChannelInfo.getInfo(service, badrTrack.uploaderUrl)
        assertTrue(openedReciter.errors.isEmpty())
        assertEquals("/quran/c/52", TilawatUrls.requireRef(openedReciter.url).path)
        assertTrue(openedReciter.name.contains("بدر التركي"))
        assertTrue(openedReciter.relatedItems.isNotEmpty())
        val audio = service.getStreamExtractor("${TilawatUrls.BASE}/q/1?mode=audio&t=1").apply { fetchPage() }
        val info = StreamInfo.getInfo(audio)
        assertEquals(service.serviceId, info.serviceId)
        assertEquals(1L, info.startPosition)
        assertEquals(-1L, info.duration)
        assertEquals(MediaFormat.MP3, info.audioStreams.single().format)
        assertEquals("/quran/c/1", TilawatUrls.requireRef(audio.uploaderUrl).path)
        assertEquals(NewPipe.getService("YouTube").serviceId, audio.relatedItems!!.items.first().serviceId)
        val mediaUrl = info.audioStreams.single().content
        check(TilawatUrls.audio(mediaUrl, "audio/mpeg") != null)
        // Separate cookie-less media request; never forward the public form session to media hosts.
        val media = client.send(request(mediaUrl).header("Range", "bytes=0-31").GET().build(), HttpResponse.BodyHandlers.ofInputStream())
        media.body().use {
            assertEquals(206, media.statusCode())
            assertTrue(media.headers().firstValue("Content-Type").orElse("").startsWith("audio/mpeg"))
            assertEquals(32, it.readNBytes(32).size)
        }
        val older = service.getStreamExtractor("${TilawatUrls.BASE}/prayers/19164?mode=audio").apply { fetchPage() }
        val olderInfo = StreamInfo.getInfo(older)
        assertEquals(service.serviceId, olderInfo.serviceId)
        assertEquals(MediaFormat.MP3, olderInfo.audioStreams.single().format)
        assertEquals("h.top4top.io", URI(olderInfo.audioStreams.single().content).host)
        val olderRange = client.send(request(olderInfo.audioStreams.single().content).header("Range", "bytes=0-31").GET().build(), HttpResponse.BodyHandlers.ofInputStream())
        olderRange.body().use {
            assertEquals(206, olderRange.statusCode())
            assertTrue(olderRange.headers().firstValue("Content-Type").orElse("").startsWith("audio/mpeg"))
            assertEquals(32, it.readNBytes(32).size)
        }
        val preferred = TilawatService(12345, MemoryPreferences().apply { putBoolean("prefer_video", true) })
        val audioOnly = preferred.getStreamExtractor("${TilawatUrls.BASE}/prayers/37322").apply { fetchPage() }
        assertEquals(preferred.serviceId, audioOnly.serviceId)
        assertTrue(audioOnly.audioStreams.isNotEmpty())
        }
    }
}
