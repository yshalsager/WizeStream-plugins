/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shawared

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
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.StreamInfo

class ShawaredLiveTest {
    @Test fun `published catalog poem person transcript and small audio range are usable`() {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()
        NewPipe.init(object : Downloader() {
            override fun execute(request: Request): Response = error("JSON requests must stream")
            override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?): StreamingResponse {
                check(url.startsWith("${ShawaredUrls.CONTENT}/"))
                val builder = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(30)).GET()
                headers.orEmpty().forEach { (key, values) -> values.forEach { builder.header(key, it) } }
                val result = client.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream())
                return StreamingResponse(result.statusCode(), result.headers().map(), result.body())
            }
            override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
        })
        val service = ShawaredService(34567, MemoryPreferences())
        val home = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
        assertTrue(home.initialPage.items.isNotEmpty())
        val catalog = service.catalog.snapshot()!!
        for (feed in SHAWARED_FEEDS) {
            val extractor = service.kioskList.getExtractorById(feed.name, null).apply { fetchPage() }
            var page = extractor.initialPage
            val urls = mutableListOf<String>()
            while (true) {
                urls += page.items.map { it.url }
                if (!page.hasNextPage()) break
                page = service.kioskList.getExtractorByUrl(feed.url, null).getPage(page.nextPage)
            }
            val expected = catalog.recordings().filter { (p, r) ->
                when (feed.key.substringBefore('/')) {
                    "theme" -> p.theme == feed.key.substringAfter('/')
                    "reciter" -> r.reciter == feed.key.substringAfter('/')
                    else -> true
                }
            }.map { (p, r) -> ShawaredUrls.Track(p.id, r.id).url }
            assertEquals(feed.name, expected, urls)
        }
        val info = StreamInfo.getInfo(service.getStreamExtractor("${ShawaredUrls.BASE}/poems/a-ankarta-daran"))
        assertTrue(info.duration > 0)
        assertTrue(info.subtitles.single().content.contains("00:00:00,480"))
        assertFalse(info.subtitles.single().isUrl)
        val person = service.getChannelExtractor(info.uploaderUrl).apply { fetchPage() }
        val tracks = service.getChannelTabExtractor(person.tabs.single()).apply { fetchPage() }
        assertTrue(tracks.initialPage.items.isNotEmpty())
        val request = HttpRequest.newBuilder(URI(info.audioStreams.single().content)).timeout(Duration.ofSeconds(20))
            .header("Range", "bytes=0-63").GET().build()
        val media = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        media.body().use {
            assertEquals(206, media.statusCode())
            assertTrue(media.headers().firstValue("Content-Type").orElse("").startsWith("audio/"))
            assertTrue(media.headers().firstValue("Content-Range").orElse("").startsWith("bytes 0-63/"))
            assertEquals(64, it.readNBytes(65).size)
        }
    }
}
