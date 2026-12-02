/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.albadr

import com.grack.nanojson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType

private const val HOST_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
private fun client() = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()
private fun HttpClient.install() {
    NewPipe.init(object : Downloader() {
        override fun execute(request: Request): Response = error("Use streaming")
        override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
            check(url.startsWith(AlBadrUrls.BASE + "/") || url == AlBadrUrls.MIXLR)
            val builder = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofMillis(timeoutMs)).header("User-Agent", HOST_UA).GET()
            headers.orEmpty().forEach { (key, values) -> values.forEach { builder.header(key, it) } }
            val r = send(builder.build(), HttpResponse.BodyHandlers.ofInputStream())
            return StreamingResponse(r.statusCode(), r.headers().map(), r.body())
        }
        override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
    })
}
private fun HttpClient.sample(url: String, live: Boolean) {
    val builder = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(20)).header("User-Agent", HOST_UA).GET()
    if (!live) builder.header("Range", "bytes=0-127")
    val r = send(builder.build(), HttpResponse.BodyHandlers.ofInputStream())
    r.body().use { input ->
        assertEquals(if (live) 200 else 206, r.statusCode())
        assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("audio/"))
        assertEquals(128, input.readNBytes(128).size)
    }
}
class AlBadrLiveTest {
    @Test fun `official HTML archive search feeds and MP3 range work with explicit live status`() {
        client().use { http ->
            http.install()
            val s = AlBadrService(56789)
            for (name in FEEDS.keys) {
                val k = s.kioskList.getExtractorById(name, null).apply { fetchPage() }
                if (name == "البث المباشر") println("AlBadr public live items at check: ${k.initialPage.items.size}")
                else assertTrue(name, k.initialPage.items.isNotEmpty())
                if (name in listOf("Recent", "Lectures", "Sermons")) {
                    assertTrue(name, k.initialPage.items.size > 3); assertTrue(k.initialPage.hasNextPage())
                    val more = AlBadrService(56789).kioskList.getExtractorById(name, null).getPage(k.initialPage.nextPage)
                    assertTrue(more.items.isNotEmpty())
                    assertTrue(k.initialPage.items.map { it.url }.intersect(more.items.map { it.url }.toSet()).isEmpty())
                }
            }
            assertTrue(s.site.category("9", NewPipe.getDownloader()).size > 100)
            val p = s.getPlaylistExtractor("${AlBadrUrls.BASE}/sub/33").apply { fetchPage() }
            val first = p.initialPage; assertEquals(20, first.items.size)
            val second = s.getPlaylistExtractor(p.url).getPage(first.nextPage)
            assertEquals(20, second.items.size)
            assertTrue(first.items.map { it.url }.intersect(second.items.map { it.url }.toSet()).isEmpty())
            val result = s.getSearchExtractor("التوحيد").apply { fetchPage() }
            assertEquals(20, result.initialPage.items.size)
            val next = result.getPage(result.initialPage.nextPage)
            assertTrue(next.items.isNotEmpty())
            val info = StreamInfo.getInfo(s.getStreamExtractor(first.items.first().url))
            assertEquals(StreamType.AUDIO_STREAM, info.streamType)
            assertTrue(info.name.contains("001/162")); assertTrue(info.subtitles.isEmpty())
            http.sample(info.audioStreams.single().content, false)
            try {
                val live = s.getStreamExtractor(AlBadrUrls.LIVE).apply { fetchPage() }
                http.sample(live.audioStreams.single().content, true)
                println("AlBadr live: public direct audio sampled; Android playback not tested")
            } catch (_: ContentNotAvailableException) { println("AlBadr live: offline/private at check, not counted as working live playback") }
        }
    }
    @Test fun `a currently public Mixlr broadcast resolves to native progressive audio without a web player`() {
        client().use { http ->
            val discovery = HttpRequest.newBuilder(URI("https://mixlr.com/live/popular")).timeout(Duration.ofSeconds(20)).header("User-Agent", HOST_UA).GET().build()
            val r = http.send(discovery, HttpResponse.BodyHandlers.ofInputStream())
            val text = r.body().use { input -> assertEquals(200, r.statusCode()); input.readNBytes(2 * 1024 * 1024 + 1).also { assertTrue(it.size <= 2 * 1024 * 1024) }.toString(Charsets.UTF_8) }
            val slugs = Jsoup.parse(text).select("a[href]").mapNotNull { Regex("https://([a-z0-9-]+)\\.mixlr\\.com/events/[0-9]+.*").matchEntire(it.attr("href"))?.groupValues?.get(1) }.distinct().take(3)
            var sampled = false
            for (slug in slugs) {
                val req = HttpRequest.newBuilder(URI("https://apicdn.mixlr.com/v3/channel_view/$slug")).timeout(Duration.ofSeconds(20)).header("User-Agent", HOST_UA).GET().build()
                val response = http.send(req, HttpResponse.BodyHandlers.ofInputStream())
                val body = response.body().use { input -> assertEquals(200, response.statusCode()); input.readNBytes(1024 * 1024 + 1).also { assertTrue(it.size <= 1024 * 1024) }.toString(Charsets.UTF_8) }
                val json = JsonParser.`object`().from(body); val data = json.getObject("data")
                val live = liveAudio(json, data.getString("id"), data.getObject("attributes")["owner_id"].toString()) ?: continue
                http.sample(live.url, true)
                println("Public Mixlr native audio check: $slug, ${URI(live.url).host}, 128 bytes; not an AlBadr on-air receipt")
                sampled = true; break
            }
            assertTrue("No public live broadcast among the first three discovery candidates", sampled)
        }
    }
}
