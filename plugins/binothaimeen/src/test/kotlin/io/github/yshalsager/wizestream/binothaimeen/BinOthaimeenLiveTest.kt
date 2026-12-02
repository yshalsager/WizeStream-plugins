/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binothaimeen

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

class BinOthaimeenLiveTest {
    @Test fun `official hierarchy boundary pagination search details and a small MP3 range work`() {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build().use { http ->
            val downloader = object : Downloader() {
                private fun send(url: String, headers: Map<String, List<String>>?, body: ByteArray?): StreamingResponse {
                    check(url.startsWith(BinOthaimeenUrls.API + "/") || url == BinOthaimeenUrls.SEARCH)
                    val builder = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(30)).header("User-Agent", "Mozilla/5.0")
                    headers.orEmpty().forEach { (key, values) -> values.forEach { builder.header(key, it) } }
                    if (body == null) builder.GET() else builder.POST(HttpRequest.BodyPublishers.ofByteArray(body))
                    val r = http.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream())
                    return StreamingResponse(r.statusCode(), r.headers().map(), r.body())
                }
                override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long) = send(url, headers, null)
                override fun postStreaming(url: String, headers: Map<String, List<String>>?, data: ByteArray?, localization: Localization?) = send(url, headers, data)
                override fun execute(request: Request): Response = error("Use streaming")
                override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
            }
            NewPipe.init(downloader)
            val s = BinOthaimeenService(56789)
            val roots = s.api.roots(1, downloader).rows
            assertEquals(6, roots.size)
            val library = s.kioskList.getExtractorById("المكتبة الصوتية", null).apply { fetchPage() }
            assertTrue(library.initialPage.items.size > 3); assertTrue(library.initialPage.hasNextPage())
            val more = BinOthaimeenService(56789).kioskList.getExtractorById("مختارات", null).getPage(library.initialPage.nextPage)
            assertTrue(more.items.isNotEmpty())
            assertTrue(library.initialPage.items.map { it.url }.intersect(more.items.map { it.url }.toSet()).isEmpty())
            for (name in FOLDERS.keys) {
                val feed = s.kioskList.getExtractorById(name, null).apply { fetchPage() }
                assertTrue(name, feed.initialPage.items.isNotEmpty())
            }
            val browse = s.getSearchExtractor("").apply { fetchPage() }.initialPage.items
            assertEquals(7, browse.size); assertTrue(browse.all { it is org.schabi.newpipe.extractor.channel.ChannelInfoItem })
            val parent = roots.first { it.count("children_count") > 0 }
            val child = s.api.children(parent.recordId(), 1, downloader).rows.first()
            assertEquals(child.title(), s.api.section(child.recordId(), downloader).title())
            val p = s.getPlaylistExtractor(BinOthaimeenUrls.url("playlist/section/${LEAVES.values.first()}")).apply { fetchPage() }
            val first = p.initialPage; val second = p.getPage(first.nextPage)
            val supported = s.api.lessons(LEAVES.values.first(), 1, downloader).rows.filter { BinOthaimeenUrls.media(it["certificate_url"]) != null }.map { BinOthaimeenUrls.url("audio/${it.recordId()}") }.distinct()
            assertEquals(supported, first.items.map { it.url }); assertTrue(supported.isNotEmpty()); assertTrue(second.items.isNotEmpty())
            assertTrue(first.items.map { it.url }.intersect(second.items.map { it.url }.toSet()).isEmpty())
            val result = s.getSearchExtractor("حكم صوم").apply { fetchPage() }
            assertTrue(result.initialPage.items.isNotEmpty())
            val info = StreamInfo.getInfo(s.getStreamExtractor("binothaimeen://audio/d0219051-2acd-4db9-b530-e3bf8d870f36"))
            assertEquals("حق أم الزوج على الزوجة", info.name); assertTrue(info.description.content.contains("السؤال"))
            assertTrue(info.subtitles.isEmpty())
            val request = HttpRequest.newBuilder(URI(info.audioStreams.single().content)).timeout(Duration.ofSeconds(20)).header("Range", "bytes=0-127").GET().build()
            val r = http.send(request, HttpResponse.BodyHandlers.ofInputStream())
            r.body().use { input ->
                assertEquals(206, r.statusCode()); assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("audio/"))
                assertEquals(128, input.readNBytes(128).size)
            }
        }
    }
}
