/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.drosq8

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.localization.Localization

class DrosQ8LiveTest {
    @Test fun `official directory feed search playlist and media`() {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build().use { http ->
            val downloader = object : StreamingDownloader() {
                fun request(url: String, headers: Map<String, List<String>>?, body: ByteArray?): StreamingResponse {
                    val request = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(15))
                    headers.orEmpty().forEach { (name, values) -> values.forEach { request.header(name, it) } }
                    if (body != null) request.POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    val response = http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream())
                    return StreamingResponse(response.statusCode(), response.headers().map(), response.body())
                }
                override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long) = request(url, headers, null)
                override fun postStreaming(url: String, headers: Map<String, List<String>>?, data: ByteArray?, localization: Localization?) = request(url, headers, data)
            }
            assertTrue(DrosQ8Site.category(AUDIO_ROOT, 1, downloader).folders.any { it.id == FEATURED })
            val first = DrosQ8Site.category(FEATURED, 1, downloader)
            assertEquals(2, first.next)
            val second = DrosQ8Site.category(FEATURED, 2, downloader)
            assertTrue(first.tracks.isNotEmpty() && second.tracks.isNotEmpty())
            assertTrue(first.tracks.map { it.id }.intersect(second.tracks.map { it.id }.toSet()).isEmpty())
            assertTrue(DrosQ8Site.category("313", 1, downloader).tracks.size >= 3)
            val search = DrosQ8Site.search("التوحيد", downloader)
            assertTrue(search.tracks.any { "التوحيد" in it.title })
            assertTrue(search.folders.isNotEmpty())
            val media = DrosQ8Site.recording("25058", downloader)
            val request = HttpRequest.newBuilder(URI(media.audio)).header("Range", "bytes=0-127").timeout(Duration.ofSeconds(15)).build()
            val r = http.send(request, HttpResponse.BodyHandlers.ofInputStream())
            r.body().use { assertEquals(206, r.statusCode()); assertEquals(128, it.readNBytes(128).size) }
        }
    }
}
