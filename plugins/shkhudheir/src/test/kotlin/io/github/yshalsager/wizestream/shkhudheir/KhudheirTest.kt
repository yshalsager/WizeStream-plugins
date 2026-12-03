/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shkhudheir

import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.downloader.*
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.localization.Localization

internal abstract class StreamingDownloader : Downloader() {
    override fun execute(request: Request): Response = error("Expected streaming")
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unexpected async request")
}

class KhudheirTest {
    @Test fun `series and search round trip and cold pagination preserves order`() {
        fun row(id: Int) = "<tr><td class='views-field-title'><a href='/scientific-lesson/$id'>درس $id</a></td></tr>"
        fun view(rows: String, next: String = "") = "<main><h1 class='title'>تفسير</h1><div class='view-lessons-in-series'><table>$rows</table>$next</div></main>"
        NewPipe.init(object : StreamingDownloader() {
            override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
                val body = when (url) {
                    DIRECTORY -> "<main><h4><a href='/index.php/$FEATURED'>تفسير القرطبي</a></h4>" +
                        (1..24).joinToString("") { "<h4><a href='/series/$it'>سلسلة $it</a></h4>" } + "</main>"
                    url(FEATURED) -> view(row(1) + row(2), "<a rel='next' href='?page=1'>التالي</a>")
                    url(FEATURED) + "?page=1" -> view(row(3))
                    else -> error("Unexpected request: $url")
                }
                return StreamingResponse(200, emptyMap(), ByteArrayInputStream(body.toByteArray()))
            }
        })
        val service = KhudheirService(48000)
        val search = service.getSearchExtractor(service.searchQHFactory.fromQuery("القُرطبي", emptyList(), emptyList())).apply { fetchPage() }
        assertEquals(url(FEATURED), search.initialPage.items.single().url)
        val browse = service.getSearchExtractor(service.searchQHFactory.fromQuery("", emptyList(), emptyList())).apply { fetchPage() }
        assertEquals(DIRECTORY, browse.initialPage.items.first().url)
        val channel = service.getChannelExtractor(service.channelLHFactory.fromUrl(DIRECTORY)).apply { fetchPage() }
        val tab = service.channelTabLHFactory.fromUrl(channel.tabs.single().url)
        val directory = service.getChannelTabExtractor(tab).apply { fetchPage() }
        assertEquals(url(FEATURED), directory.initialPage.items.first().url)
        val coldDirectory = KhudheirService(48000).getChannelTabExtractor(tab)
        assertEquals(listOf(url("series/24")), coldDirectory.getPage(Page(directory.initialPage.nextPage.url)).items.map { it.url })
        val originalFeed = service.kioskList.getExtractorById("lessons", null)
        assertEquals("${url(FEATURED)}?feed=lessons", originalFeed.url)
        val playlist = service.getPlaylistExtractor(service.playlistLHFactory.fromUrl(url(FEATURED))).apply { fetchPage() }
        assertEquals(listOf("درس 1", "درس 2"), playlist.initialPage.items.map { it.name })
        val cold = KhudheirService(48000).getPlaylistExtractor(service.playlistLHFactory.fromUrl(url(FEATURED)))
        assertEquals("درس 3", cold.getPage(Page(playlist.initialPage.nextPage.url)).items.single().name)
        assertThrows(ParsingException::class.java) { cold.getPage(Page("https://other.invalid#page=1")) }
        assertFalse(service.streamLHFactory.acceptUrl("https://shkhudheir.com.evil/fatwa/12"))
    }
}
