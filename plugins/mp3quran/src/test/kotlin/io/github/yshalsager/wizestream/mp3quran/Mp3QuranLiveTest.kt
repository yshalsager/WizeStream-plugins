/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.mp3quran

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfo

class Mp3QuranLiveTest {
    private fun install(client: HttpClient) {
        NewPipe.init(object : Downloader() {
            override fun execute(request: Request): Response = error("Use streaming")
            override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
                check(url.startsWith(Mp3QuranUrls.API + "/") || url.startsWith(Mp3QuranUrls.TEXT + "/") || URI(url).host == "win.holol.com")
                val builder = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofMillis(timeoutMs)).GET()
                headers.orEmpty().forEach { (key, values) -> values.forEach { builder.header(key, it) } }
                val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream())
                return StreamingResponse(response.statusCode(), response.headers().map(), response.body())
            }
            override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
        })
    }
    @Test fun `expanded recording feeds follow actual surahs and cold continuations`() {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build().use { client ->
            install(client)
            val prefs = MemoryPreferences()
            val service = Mp3QuranService(56789, prefs)
            for (name in listOf("Recitations", "Recent reads")) {
                val k = service.kioskList.getExtractorById(name, null).apply { fetchPage() }
                assertEquals(24, k.initialPage.items.size); assertTrue(k.initialPage.hasNextPage())
                assertTrue(k.initialPage.items.map { Mp3QuranUrls.key(service.streamLHFactory.fromUrl(it.url).id).ids.last() }.distinct().size > 1)
                val more = Mp3QuranService(56789, prefs).kioskList.getExtractorById(name, null).getPage(k.initialPage.nextPage)
                assertTrue(more.items.isNotEmpty())
                assertTrue(k.initialPage.items.map { it.url }.intersect(more.items.map { it.url }.toSet()).isEmpty())
            }
        }
    }
    @Test fun `catalog feeds playlists timing text and representative media are reachable with TV availability explicit`() {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()
        install(client)
        val prefs = MemoryPreferences()
        val service = Mp3QuranService(56789, prefs)
        for (name in HOMES.keys) {
            val home = service.kioskList.getExtractorById(name, null).apply { fetchPage() }
            assertTrue(name, home.initialPage.items.isNotEmpty())
            if (name in listOf("Recitations", "Recent reads")) {
                assertTrue(home.initialPage.items.map { Mp3QuranUrls.key(service.streamLHFactory.fromUrl(it.url).id).ids.last() }.distinct().size > 1)
                if (home.initialPage.hasNextPage()) {
                    val more = Mp3QuranService(56789, prefs).kioskList.getExtractorById(name, null).getPage(home.initialPage.nextPage)
                    assertTrue(more.items.isNotEmpty())
                    assertTrue(home.initialPage.items.map { it.url }.intersect(more.items.map { it.url }.toSet()).isEmpty())
                }
            }
        }
        val reciters = service.getSearchExtractor(service.searchQHFactory.fromQuery("إبراهيم الأخضر", listOf(FilterItem(5, "Reciters")), emptyList())).apply { fetchPage() }
        assertTrue(reciters.initialPage.items.any { it.url == "mp3quran://reciter/1" })
        val core = service.catalog.get("ar", org.schabi.newpipe.extractor.NewPipe.getDownloader())
        val first = core.reciter(1)!!
        val moshaf = first.moshafs.first { 1 in it.surahs }
        val trackRef = Mp3QuranUrls.track(first.id, moshaf.id, 1)
        val info = StreamInfo.getInfo(service.getStreamExtractor(trackRef.url))
        assertTrue(info.subtitles.single().content.contains("الْحَمْد"))
        assertFalse(info.subtitles.single().isUrl)
        assertTrue(info.streamSegments.size >= 7)
        val playlist = service.getPlaylistExtractor(Mp3Ref("playlist/moshaf", listOf(first.id, moshaf.id)).url).apply { fetchPage() }
        assertEquals(moshaf.surahs.size.toLong(), playlist.streamCount)
        assertTrue(playlist.initialPage.hasNextPage())
        val next = service.getPlaylistExtractor(playlist.url).getPage(playlist.initialPage.nextPage)
        assertTrue(next.items.isNotEmpty())
        assertTrue(next.items.map { it.url }.intersect(playlist.initialPage.items.map { it.url }.toSet()).isEmpty())
        val tafsir = service.references("tafsir", core, Selection(surah = 1), "", NewPipe.getDownloader()).first()
        val video = service.references("videos", core, Selection(), "", NewPipe.getDownloader()).first()
        val radio = service.references("radios", core, Selection(), "", NewPipe.getDownloader()).first()
        for (ref in listOf(trackRef, tafsir, video, radio)) {
            val details = service.getStreamExtractor(ref.url).apply { fetchPage() }
            val media = (details.audioStreams.firstOrNull() ?: details.videoStreams.first()).content
            val request = HttpRequest.newBuilder(URI(media)).timeout(Duration.ofSeconds(20)).header("Range", "bytes=0-127").GET().build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
            response.body().use { input ->
                assertEquals(ref.url, if (ref.kind == "radio") 200 else 206, response.statusCode())
                assertEquals(128, input.readNBytes(128).size)
            }
        }
        for (ref in service.references("tv", core, Selection(), "", NewPipe.getDownloader())) {
            try {
                val tv = service.getStreamExtractor(ref.url).apply { fetchPage() }
                assertTrue(tv.hlsUrl.endsWith(".m3u8"))
                println("${ref.url}: HLS manifest reachable; Android playback not tested")
            } catch (e: ContentNotAvailableException) {
                println("${ref.url}: API-listed TV is currently unavailable upstream; not counted as working playback")
            }
        }
        prefs.putString("language", "eng")
        assertEquals("eng", service.catalog.get("eng", NewPipe.getDownloader()).language)
        assertTrue(service.tafsirSources("eng", NewPipe.getDownloader()).second.isNotEmpty())
    }
}
