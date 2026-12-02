/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.faqieh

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
import org.schabi.newpipe.extractor.search.filter.FilterItem

class FaqiehLiveTest {
    @Test fun `public catalog search cached audio and transcript exports remain usable`() {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()
        fun request(url: String) = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(30))
            .header("User-Agent", "WizeStream-plugins/0.1.0 (+https://github.com/yshalsager/WizeStream-plugins)")
        NewPipe.init(object : Downloader() {
            override fun execute(input: Request): Response {
                check(input.url().startsWith("${FaqiehUrls.API}/") && input.httpMethod() == "GET")
                val response = client.send(request(input.url()).GET().build(), HttpResponse.BodyHandlers.ofString())
                return Response(response.statusCode(), "HTTP", response.headers().map(), response.body(), response.body().toByteArray(), response.uri().toString())
            }
            override fun executeAsync(input: Request, callback: AsyncCallback): CancellableCall = error("Unused")
        })
        val service = FaqiehService(12345, MemoryPreferences())
        val home = service.kioskList.defaultKioskExtractor.apply { fetchPage() }
        assertTrue(home.initialPage.items.isNotEmpty())
        assertNotNull(home.initialPage.nextPage)
        assertTrue(home.getPage(home.initialPage.nextPage).items.isNotEmpty())
        val video = service.kioskList.getExtractorById("Video", null).apply { fetchPage() }
        assertTrue(video.initialPage.items.any { it.serviceId == NewPipe.getService("YouTube").serviceId })
        for (name in service.topicQueries.keys) {
            val topic = service.kioskList.getExtractorById(name, null).apply { fetchPage() }
            assertTrue("Expected $name topic results", topic.initialPage.items.isNotEmpty())
        }
        for (kind in FaqiehUrls.directories) {
            val directory = service.getChannelExtractor(FaqiehUrls.Directory(kind).url).apply { fetchPage() }
            val entries = service.getChannelTabExtractor(directory.tabs.single()).apply { fetchPage() }.initialPage
            assertTrue("Expected $kind directory entries", entries.items.isNotEmpty())
            assertTrue(entries.items.all { FaqiehUrls.ref(it.url)!!.kind == kind })
        }
        for (mode in 0..6) {
            val query = if (mode in 2..3) "" else "الصلاة"
            val search = service.getSearchExtractor(service.searchQHFactory.fromQuery(query, listOf(FilterItem(mode, "test")), emptyList())).apply { fetchPage() }
            assertTrue("Expected search results for mode $mode", search.initialPage.items.isNotEmpty())
        }
        // This short recording was checked during API feasibility research and has cached audio/SRT.
        val audio = service.getStreamExtractor("https://faqieh.com/ar/media/493213?t=1").apply { fetchPage() }
        assertEquals(service.serviceId, audio.serviceId)
        assertEquals(1L, audio.timeStamp)
        val shortcut = audio.relatedItems!!.items.first { it.name.startsWith("مشاهدة الفيديو — ") }
        assertEquals(NewPipe.getService("YouTube").serviceId, shortcut.serviceId)
        assertTrue(shortcut.url.endsWith("t=1s"))
        val speaker = service.getChannelExtractor(audio.uploaderUrl).apply { fetchPage() }
        assertTrue(speaker.initialPage.items.isNotEmpty())
        val playlists = service.getChannelTabExtractor(speaker.tabs.last()).apply { fetchPage() }
        assertTrue(playlists.initialPage.items.isNotEmpty())
        val playlist = service.getPlaylistExtractor(playlists.initialPage.items.first().url).apply { fetchPage() }
        assertTrue(playlist.initialPage.items.isNotEmpty())
        val media = client.send(request(audio.audioStreams.single().content).header("Range", "bytes=0-31").GET().build(), HttpResponse.BodyHandlers.ofInputStream())
        media.body().use {
            assertTrue("Cached audio HTTP ${media.statusCode()}", media.statusCode() in 200..299)
            assertTrue(media.headers().firstValue("content-type").orElse("").startsWith("audio/"))
            assertTrue(it.read() >= 0)
        }
        val subtitles = audio.subtitlesDefault.first { it.languageTag == "ar" }
        val srt = client.send(request(subtitles.content).GET().build(), HttpResponse.BodyHandlers.ofString())
        assertEquals(200, srt.statusCode())
        assertTrue(srt.body().contains(" --> "))
    }
}
