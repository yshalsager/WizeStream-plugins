/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shkhudheir

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.localization.Localization

class KhudheirLiveTest {
    @Test fun `directory and series paginate and lesson and fatwa expose MP3 audio`() {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build().use { http ->
            fun get(url: String, headers: Map<String, List<String>> = emptyMap()): HttpResponse<java.io.InputStream> {
                val request = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(15))
                headers.forEach { (key, values) -> values.forEach { request.header(key, it) } }
                return http.send(request.build(), HttpResponse.BodyHandlers.ofInputStream())
            }
            val downloader = object : StreamingDownloader() {
                override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
                    val r = get(url, headers.orEmpty())
                    return StreamingResponse(r.statusCode(), r.headers().map(), r.body())
                }
            }
            assertTrue(Site.directory(downloader).any { it.id == FEATURED })
            for (entry in feeds.values.filter { it.id != FEATURED }) {
                val series = Site.series(entry.id, 0, downloader)
                assertEquals(entry.title, series.title)
                assertTrue(series.tracks.isNotEmpty())
                series.next?.let { next ->
                    assertTrue(Site.series(entry.id, next, downloader).tracks.any { it !in series.tracks })
                }
            }
            val first = Site.series(FEATURED, 0, downloader)
            assertEquals(1, first.next)
            val more = Site.series(FEATURED, 1, downloader)
            assertTrue(more.tracks.any { it.id !in first.tracks.map(Entry::id) })
            val lesson = Site.recording(first.tracks.first().id, downloader)
            assertEquals(FEATURED, lesson.series?.id)
            val fatwa = Site.recording("fatawa/1414595258", downloader)
            for (recording in listOf(lesson, fatwa)) {
                val response = get(recording.audio, mapOf("Range" to listOf("bytes=0-127")))
                response.body().use {
                    assertTrue(response.statusCode() in listOf(200, 206))
                    assertTrue(response.headers().firstValue("Content-Type").orElse("").startsWith("audio/"))
                    assertEquals(128, it.readNBytes(128).size)
                }
            }
        }
    }
}
