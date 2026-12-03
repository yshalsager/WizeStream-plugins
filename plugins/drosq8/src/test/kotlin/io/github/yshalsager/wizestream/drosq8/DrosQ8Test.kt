/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.drosq8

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
    override fun execute(request: Request): Response = error("Unexpected non-streaming request")
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unexpected asynchronous request")
}

class DrosQ8Test {
    private fun html(main: String) = """<meta property='og:title' content='قسم - دروس الكويت'>
        <aside class='container-block'>${row(99)}</aside><div class='col-md-9'><div class='container-block'>$main</div></div>"""
    private fun row(id: Int) = """<li class='list-group-item'><i class='fa-volume-up'></i><h4 class='hedh4'><a href='/play/$id'>درس $id</a></h4></li>"""
    private fun fixture() = object : StreamingDownloader() {
        fun response(text: String) = StreamingResponse(200, emptyMap(), ByteArrayInputStream(text.toByteArray()))
        override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long) = response(when (url) {
            categoryUrl(FEATURED) -> html(row(1) + row(1) + "<ul class='pagination'><li><a href='/cat/221/2/'>2</a></li></ul>")
            categoryUrl(FEATURED) + "/2/" -> html(row(2))
            categoryUrl(AUDIO_ROOT) -> html("<h4 class='pull-right'><a href='/cat/id/221'>سلسلة</a></h4>")
            lessonUrl("1") -> html("<audio><source src='https://invalid.example/upload/no.mp3'><source src='/upload/one.mp3'></audio>")
            else -> error("Unexpected request: $url")
        })
        override fun postStreaming(url: String, headers: Map<String, List<String>>?, data: ByteArray?, localization: Localization?): StreamingResponse {
            assertEquals(SEARCH, url)
            assertEquals("search=${encode("توحيد & علم")}&action=${encode("ابحث")}", data!!.decodeToString())
            return response(html(row(3)))
        }
    }

    @Test fun `cold continuation and playlist preserve only direct audio`() {
        NewPipe.init(fixture())
        fun service() = DrosQ8Service(56789)
        val first = service().kioskList.getExtractorById("lessons", null).apply { fetchPage() }.initialPage
        assertEquals(listOf(lessonUrl("1")), first.items.map { it.url })
        val cold = service().kioskList.getExtractorById("lessons", null)
        assertEquals(listOf(lessonUrl("2")), cold.getPage(Page(first.nextPage.url)).items.map { it.url })
        assertThrows(ParsingException::class.java) { cold.getPage(Page("https://invalid.example/#page=2")) }
        val s = service()
        val playlist = s.getPlaylistExtractor(s.playlistLHFactory.fromUrl(playlistUrl(FEATURED))).apply { fetchPage() }
        assertEquals(listOf(lessonUrl("1")), playlist.initialPage.items.map { it.url })
        val channel = s.getChannelExtractor(s.channelLHFactory.fromUrl(categoryUrl(AUDIO_ROOT))).apply { fetchPage() }
        val tab = s.getChannelTabExtractor(s.channelTabLHFactory.fromUrl(channel.tabs.single().url)).apply { fetchPage() }
        assertEquals(listOf(categoryUrl(FEATURED)), tab.initialPage.items.map { it.url })
    }

    @Test fun `search encodes form and playback validates official routes`() {
        NewPipe.init(fixture())
        val s = DrosQ8Service(56789)
        val search = s.getSearchExtractor(s.searchQHFactory.fromQuery("توحيد & علم", emptyList<FilterItem>(), emptyList()))
        assertEquals(listOf(lessonUrl("3")), search.apply { fetchPage() }.initialPage.items.map { it.url })
        val stream = s.getStreamExtractor(s.streamLHFactory.fromUrl("$BASE/play/id/1")).apply { fetchPage() }
        assertEquals("$BASE/upload/one.mp3", stream.audioStreams.single().content)
        assertFalse(s.streamLHFactory.acceptUrl("https://www.drosq8.com.evil/upload/one.mp3"))
    }
}
