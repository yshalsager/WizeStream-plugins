/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.kalelm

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

private const val HOST_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
class KalelmLiveTest {
    @Test fun `official successor and archive feeds search taxonomy series slugs and small media ranges work`() {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build().use { http ->
            NewPipe.init(object : Downloader() {
                override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
                    check(url.startsWith(KalelmUrls.BASE + "/wp-json/wp/v2/") || url.startsWith(KalelmUrls.ARCHIVE + "/wp-json/wp/v2/"))
                    val b = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofMillis(timeoutMs)).header("User-Agent", HOST_UA).GET()
                    headers.orEmpty().forEach { (key, values) -> values.forEach { b.header(key, it) } }
                    val r = http.send(b.build(), HttpResponse.BodyHandlers.ofInputStream())
                    return StreamingResponse(r.statusCode(), r.headers().map(), r.body())
                }
                override fun execute(request: Request): Response = error("Use streaming")
                override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
            })
            val s = KalelmService(56789)
            for (name in SECTIONS.values) assertTrue(name, s.kioskList.getExtractorById(name, null).apply { fetchPage() }.initialPage.items.isNotEmpty())
            val search = s.getSearchExtractor("الصلاة").apply { fetchPage() }
            val a = search.initialPage; assertTrue(a.items.isNotEmpty()); assertTrue(a.hasNextPage())
            val b = search.getPage(a.nextPage)
            assertTrue(b.items.isNotEmpty()); assertTrue(a.items.map { it.url }.intersect(b.items.map { it.url }.toSet()).isEmpty())
            val c = s.getChannelExtractor(KalelmUrls.url("term/sheikh-name/1710")).apply { fetchPage() }
            assertEquals("الشيخ عبدالله منصور", c.name)
            val dir = s.getChannelTabExtractor(s.channelTabLHFactory.fromQuery("directory/lesson-category", listOf(org.schabi.newpipe.extractor.search.filter.FilterItem(-1, "channels")), emptyList())).apply { fetchPage() }
            assertTrue(dir.initialPage.items.isNotEmpty())
            val p = s.getPlaylistExtractor(KalelmUrls.url("playlist/922")).apply { fetchPage() }
            assertTrue(p.initialPage.items.isNotEmpty()); assertTrue(p.initialPage.hasNextPage())
            val next = s.getPlaylistExtractor(p.url).getPage(p.initialPage.nextPage)
            assertTrue(next.items.isNotEmpty()); assertTrue(p.initialPage.items.map { it.url }.intersect(next.items.map { it.url }.toSet()).isEmpty())
            val slug = "https://kalelm.com/lessons/" + KalelmUrls.encode("برنامج-الفتاوى-بتاريخ-_27_11_2026") + "/"
            val resolved = s.getStreamExtractor(slug).apply { fetchPage() }
            assertEquals("content/current/lessons/96704", resolved.id)
            for (key in listOf("content/current/lessons/96704", "content/archive/quran/52409", "content/archive/manthomat/50205")) {
                val info = StreamInfo.getInfo(s.getStreamExtractor(KalelmUrls.url(key)))
                assertTrue(info.name.isNotBlank()); assertTrue(info.subtitles.isEmpty())
                val req = HttpRequest.newBuilder(URI(info.audioStreams.single().content)).timeout(Duration.ofSeconds(20)).header("User-Agent", HOST_UA).header("Range", "bytes=0-127").GET().build()
                val r = http.send(req, HttpResponse.BodyHandlers.ofInputStream())
                r.body().use { input -> assertEquals(206, r.statusCode()); assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("audio/")); assertEquals(128, input.readNBytes(128).size) }
            }
        }
    }
}
