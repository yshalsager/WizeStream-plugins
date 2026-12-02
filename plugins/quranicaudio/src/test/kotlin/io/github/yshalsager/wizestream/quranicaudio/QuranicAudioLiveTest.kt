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
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.localization.Localization

class QuranicAudioLiveTest {
    @Test fun `upstream catalog search playlist and first MP3 are reachable`() {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()
        NewPipe.init(object : Downloader() {
            override fun execute(request: Request): Response = error("Use streaming")
            override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
                check(url == QuranicAudioUrls.CATALOG || Regex("https://quranicaudio\\.com/quran/[1-9][0-9]*/__data\\.json").matches(url))
                val builder = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofMillis(timeoutMs)).header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0").GET()
                headers.orEmpty().forEach { (key, values) -> values.forEach { builder.header(key, it) } }
                val response = client.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream())
                return StreamingResponse(response.statusCode(), response.headers().map(), response.body())
            }
            override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
        })
        val prefs = MemoryPreferences()
        val service = QuranicAudioService(12345, prefs)
        val home = service.kioskList.defaultKioskExtractor
        home.fetchPage()
        assertEquals(24, home.initialPage.items.size)
        assertTrue(home.initialPage.items.map { QuranicAudioUrls.track(it.url)!!.surah }.distinct().size > 1)
        val more = QuranicAudioService(12345, prefs).kioskList.defaultKioskExtractor.getPage(home.initialPage.nextPage)
        assertTrue(more.items.isNotEmpty())
        assertTrue(home.initialPage.items.map { it.url }.intersect(more.items.map { it.url }.toSet()).isEmpty())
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
        assertTrue(details.length > 0)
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
