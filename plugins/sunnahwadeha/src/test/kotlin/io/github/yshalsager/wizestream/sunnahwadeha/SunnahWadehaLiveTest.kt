/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.sunnahwadeha

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfo

class SunnahWadehaLiveTest {
    @Test fun `public feeds ordered series search and small Ogg MP3 M4A ranges are usable`() {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()
        NewPipe.init(object : Downloader() {
            override fun execute(request: Request): Response = error("Use streaming")
            override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?): StreamingResponse {
                check(url.startsWith("${SunnahWadehaUrls.API}/lessons?") || url.startsWith("${SunnahWadehaUrls.API}/series?"))
                val builder = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(30)).GET()
                headers.orEmpty().forEach { (key, values) -> values.forEach { builder.header(key, it) } }
                val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream())
                return StreamingResponse(response.statusCode(), response.headers().map(), response.body())
            }
            override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
        })
        val service = SunnahWadehaService(45678)
        for (name in FEEDS.keys) {
            val feed = service.kioskList.getExtractorById(name, null).apply { fetchPage() }
            assertTrue(name, feed.initialPage.items.isNotEmpty())
        }
        val recent = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
        assertTrue(recent.initialPage.hasNextPage())
        val next = service.kioskList.defaultKioskExtractor.getPage(recent.initialPage.nextPage)
        assertTrue(next.items.isNotEmpty())
        assertTrue(recent.initialPage.items.map { it.url }.intersect(next.items.map { it.url }.toSet()).isEmpty())
        for (mode in 0..1) {
            val search = service.getSearchExtractor(service.searchQHFactory.fromQuery("مسند الإمام أحمد", listOf(FilterItem(mode, "mode")), emptyList())).apply { fetchPage() }
            assertTrue(search.initialPage.items.size > if (mode == 1) 1 else 0)
        }
        val playlist = service.getPlaylistExtractor("${SunnahWadehaUrls.BASE}/series/93").apply { fetchPage() }
        val ids = mutableListOf<Long>()
        var page = playlist.initialPage
        while (true) {
            ids += page.items.map { SunnahWadehaUrls.lesson(it.url)!! }
            if (!page.hasNextPage()) break
            page = service.getPlaylistExtractor(playlist.url).getPage(page.nextPage)
        }
        assertTrue(ids.size >= 49)
        assertEquals(927L, ids.first())
        assertEquals(ids.size, ids.distinct().size)
        for ((id, format) in listOf(1011 to MediaFormat.OGG, 1010 to MediaFormat.MP3, 961 to MediaFormat.M4A)) {
            val info = StreamInfo.getInfo(service.getStreamExtractor(SunnahWadehaUrls.lessonUrl(id.toLong())))
            assertEquals(format, info.audioStreams.single().format)
            assertEquals(-1L, info.duration)
            assertTrue(info.subtitles.isEmpty())
            val request = HttpRequest.newBuilder(URI(info.audioStreams.single().content)).timeout(Duration.ofSeconds(20)).header("Range", "bytes=0-127").GET().build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
            response.body().use { body ->
                assertEquals(206, response.statusCode())
                assertTrue(response.headers().firstValue("Content-Range").orElse("").startsWith("bytes 0-127/"))
                assertEquals(128, body.readNBytes(129).size)
            }
        }
    }
}
