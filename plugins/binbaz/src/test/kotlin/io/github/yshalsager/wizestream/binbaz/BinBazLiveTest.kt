/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binbaz

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.*
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.StreamInfo

class BinBazLiveTest {
    @Test fun `official feeds real search reference routes playlists descriptions and small audio ranges work`() {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build().use { http ->
            NewPipe.init(object : Downloader() {
                override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
                    check(url.startsWith(BinBazUrls.BASE + "/"))
                    val b = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofMillis(timeoutMs)).header("User-Agent", "Mozilla/5.0").GET()
                    headers.orEmpty().forEach { (key, values) -> values.forEach { b.header(key, it) } }
                    val r = http.send(b.build(), HttpResponse.BodyHandlers.ofInputStream())
                    return StreamingResponse(r.statusCode(), r.headers().map(), r.body())
                }
                override fun execute(request: Request): Response = error("Use streaming")
                override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
            })
            val s = BinBazService(56789)
            for (name in FEEDS.keys) {
                val k = s.kioskList.getExtractorById(name, null).apply { fetchPage() }
                assertTrue(name, k.initialPage.items.isNotEmpty())
                if (FEEDS.getValue(name).startsWith("audios/")) {
                    assertTrue(name, k.initialPage.items.size > 3); assertTrue(k.initialPage.hasNextPage())
                    val more = BinBazService(56789).kioskList.getExtractorById(FEED_LABELS.getValue(name), null).getPage(k.initialPage.nextPage)
                    assertTrue(more.items.isNotEmpty())
                    assertTrue(k.initialPage.items.map { it.url }.intersect(more.items.map { it.url }.toSet()).isEmpty())
                }
            }
            val p = s.getPlaylistExtractor(BinBazUrls.url("series/87")).apply { fetchPage() }
            val a = p.initialPage; val b = s.getPlaylistExtractor(p.url).getPage(a.nextPage)
            assertEquals(15, a.items.size); assertEquals(15, b.items.size)
            assertTrue(a.items.map { it.url }.intersect(b.items.map { it.url }.toSet()).isEmpty())
            val fatwas = s.site.search("الصلاة", "fatwa", 1, NewPipe.getDownloader())
            assertEquals(10, fatwas.items.size); assertEquals("fatwas/8054", fatwas.items.first().key)
            val audio = s.site.search("الصلاة", "audio", 1, NewPipe.getDownloader())
            assertEquals("audios/187", audio.items.first().key)
            val series = s.site.search("البخاري", "audio_series", 1, NewPipe.getDownloader())
            assertEquals("series/87", series.items.first().key)
            for (key in listOf("fatwas/4177", "audios/187")) {
                val info = StreamInfo.getInfo(s.getStreamExtractor(BinBazUrls.url(key)))
                assertTrue(info.name.isNotBlank()); assertTrue(info.description.content.contains("المصدر:")); assertTrue(info.subtitles.isEmpty())
                if (key.startsWith("fatwas")) { assertTrue(info.description.content.contains("السؤال")); assertTrue(info.description.content.contains("الجواب")) }
                else assertTrue(info.description.content.contains("رأس الأمر الإسلام"))
                val req = HttpRequest.newBuilder(URI(info.audioStreams.single().content)).timeout(Duration.ofSeconds(20)).header("Range", "bytes=0-127").GET().build()
                val r = http.send(req, HttpResponse.BodyHandlers.ofInputStream())
                r.body().use { input -> assertEquals(206, r.statusCode()); assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("audio/")); assertEquals(128, input.readNBytes(128).size) }
            }
        }
    }
}
