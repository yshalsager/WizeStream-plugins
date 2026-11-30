/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranicaudio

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

class QuranicAudioLiveTest {
    @Test fun `upstream catalog search playlist and first MP3 are reachable`() {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()
        NewPipe.init(object : Downloader() {
            override fun execute(request: Request): Response {
                check(request.url() == QuranicAudioUrls.CATALOG || Regex("https://quranicaudio\\.com/quran/[1-9][0-9]*/__data\\.json").matches(request.url()))
                val response = client.send(HttpRequest.newBuilder(URI(request.url())).timeout(Duration.ofSeconds(30)).GET().build(), HttpResponse.BodyHandlers.ofString())
                return Response(response.statusCode(), "HTTP", response.headers().map(), response.body(), response.body().toByteArray(), response.uri().toString())
            }
            override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
        })
        val service = QuranicAudioService(12345, MemoryPreferences())
        val home = service.kioskList.defaultKioskExtractor
        home.fetchPage()
        assertTrue(home.initialPage.items.isNotEmpty())
        for (name in service.kioskList.availableKiosks) {
            val feed = service.kioskList.getExtractorById(name, null)
            feed.fetchPage()
            assertTrue("Expected items in $name", feed.initialPage.items.isNotEmpty())
        }
        val search = service.getSearchExtractor("juhani")
        search.fetchPage()
        assertTrue(search.initialPage.items.isNotEmpty())
        val details = service.getStreamExtractor(search.initialPage.items.first().url)
        details.fetchPage()
        assertEquals(-1L, details.length)
        val channel = service.getChannelExtractor(details.uploaderUrl)
        channel.fetchPage()
        val playlists = service.getChannelTabExtractor(channel.tabs.last())
        playlists.fetchPage()
        val playlist = service.getPlaylistExtractor(playlists.initialPage.items.single().url)
        playlist.fetchPage()
        assertEquals(114L, playlist.streamCount)
        assertTrue("Expected upstream playlist item durations", playlist.initialPage.items.all { it.duration > 0 })
        assertTrue("Expected cached track duration", details.length > 0)
        val partial = service.getPlaylistExtractor("quranicaudio://playlist/qari/25").apply { fetchPage() }
        assertEquals(113L, partial.streamCount)
        val partialUrls = mutableListOf<String>()
        var page = partial.initialPage
        while (true) {
            partialUrls += page.items.map { it.url }
            if (!page.hasNextPage()) break
            page = service.getPlaylistExtractor(partial.url).getPage(page.nextPage)
        }
        assertEquals(113, partialUrls.distinct().size)
        assertFalse(partialUrls.contains("quranicaudio://surah/25/39"))
        val taraweeh = service.getPlaylistExtractor("quranicaudio://playlist/qari/140").apply { fetchPage() }
        assertEquals(24L, taraweeh.streamCount)
        assertEquals(24, taraweeh.initialPage.items.size)
        assertFalse(taraweeh.initialPage.hasNextPage())
        val request = HttpRequest.newBuilder(URI(details.audioStreams.single().content)).timeout(Duration.ofSeconds(20)).header("Range", "bytes=0-0").GET().build()
        val media = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        media.body().use {
            assertTrue("Media HTTP ${media.statusCode()}", media.statusCode() in 200..299)
            assertTrue(it.read() >= 0)
        }
    }
}
