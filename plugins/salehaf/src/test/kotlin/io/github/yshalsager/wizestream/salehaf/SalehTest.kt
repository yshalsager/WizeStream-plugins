/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.salehaf

import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.downloader.*
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.filter.FilterItem

internal abstract class StreamingDownloader : Downloader() {
    override fun execute(request: Request): Response = error("Expected streaming")
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unexpected async request")
}

class SalehTest {
    private val player = "<div class='audioplayer-tobe' data-source='/sites/default/files/%D8%A3.mp3' data-videoTitle='أُصول العلم'></div>"
    private fun view(content: String) = "<div class='views-element-container'>$content</div>"

    @Test fun `cold continuation and section search use actual audio with preserved escaping`() {
        NewPipe.init(object : StreamingDownloader() {
            override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
                val body = when (url) {
                    sectionUrl("mohadrat") -> view(player.replace("أُصول العلم", "محاضرة") + "<a rel='next' href='?page=1'>التالي</a>")
                    sectionUrl("mohadrat") + "?page=1" -> view(player.replace("%D8%A3.mp3", "%D8%A3%20ب.mp3"))
                    else -> error("Unexpected URL $url")
                }
                return StreamingResponse(200, emptyMap(), ByteArrayInputStream(body.toByteArray()))
            }
        })
        val provider = SalehService(48000)
        val first = provider.kioskList.getExtractorById("mohadrat", null).apply { fetchPage() }.initialPage
        val cold = SalehService(48000).kioskList.getExtractorById("mohadrat", null)
        val next = cold.getPage(Page(first.nextPage.url))
        val url = "$BASE/sites/default/files/%D8%A3%20%D8%A8.mp3"
        assertEquals(url, next.items.single().url)
        assertFalse(next.hasNextPage())
        assertThrows(ParsingException::class.java) { cold.getPage(Page("https://other.invalid#page=1")) }
        val search = provider.getSearchExtractor(provider.searchQHFactory.fromQuery("اصول", listOf(FilterItem(1, "المحاضرات")), emptyList()))
        assertEquals(url, search.apply { fetchPage() }.initialPage.items.single().url)
        val stream = provider.getStreamExtractor(provider.streamLHFactory.fromUrl(url)).apply { fetchPage() }
        assertEquals("أُصول العلم", stream.name)
        assertEquals(url, stream.audioStreams.single().content)
    }

    @Test fun `listings reject foreign continuations and exclude text and other hosts`() {
        val invalidPlayer = player.replace("/sites/default/files/", "https://else.invalid/sites/default/files/")
        val page = parsePage(view(player + invalidPlayer + "<div>فتوى نصية</div>"), "ftawa", 0)
        assertEquals(1, page.tracks.size)
        assertThrows(ParsingException::class.java) {
            parsePage(view(player + "<a rel='next' href='/ar/khotab?page=1'>التالي</a>"), "ftawa", 0)
        }
        assertNull(audioUrl("$BASE/sites/default/files/%2e%2e/a.mp3"))
    }
}
