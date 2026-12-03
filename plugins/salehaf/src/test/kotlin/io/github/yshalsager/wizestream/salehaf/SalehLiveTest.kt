/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.salehaf

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.filter.FilterItem

class SalehLiveTest {
    @Test fun `official feeds paginate and a second-page search result plays`() {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build().use { http ->
            val downloader = object : StreamingDownloader() {
                override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
                    val request = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(15))
                    headers.orEmpty().forEach { (name, values) -> values.forEach { request.header(name, it) } }
                    val r = http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream())
                    return StreamingResponse(r.statusCode(), r.headers().map(), r.body())
                }
            }
            NewPipe.init(downloader)
            val provider = SalehService(48000)
            for (section in sections.keys) {
                val first = provider.site.page(section, 0, downloader)
                assertTrue(section, first.tracks.isNotEmpty())
                if (section != "khotab") {
                    assertEquals(1, first.next)
                    val more = provider.site.page(section, 1, downloader)
                    assertTrue(more.tracks.any { it.url !in first.tracks.map(Audio::url) })
                }
            }
            val first = provider.site.page("mohadrat", 0, downloader).tracks.map(Audio::url).toSet()
            val recording = provider.site.page("mohadrat", 1, downloader).tracks.first { it.url !in first }
            val search = provider.getSearchExtractor(provider.searchQHFactory.fromQuery(recording.title, listOf(FilterItem(1, "المحاضرات")), emptyList()))
            assertTrue(search.apply { fetchPage() }.initialPage.items.any { it.url == recording.url })
            val stream = provider.getStreamExtractor(provider.streamLHFactory.fromUrl(recording.url)).apply { fetchPage() }
            val request = HttpRequest.newBuilder(URI(stream.audioStreams.single().content)).timeout(Duration.ofSeconds(15))
                .header("Range", "bytes=0-127").build()
            val r = http.send(request, HttpResponse.BodyHandlers.ofInputStream())
            r.body().use { assertEquals(206, r.statusCode()); assertEquals(128, it.readNBytes(128).size) }
        }
    }
}
