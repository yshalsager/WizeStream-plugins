/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranpedia

import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.filter.FilterItem

class QuranpediaTest {
    private val catalog = """[[
        {"id":9,"name":"أحمد","classification":{"id":1},"server":"https://cdn.mp3quran.net/audio/test/r2/","surahs_list":[114,88,88,115]},
        {"id":5,"name":"إبراهيم","classification":{"id":1},"server":"https://cdn.mp3quran.net/audio/test/r1","surahs_list":[${(1..25).joinToString()}]},
        {"id":6,"name":"Ayah","classification":{"id":2},"server":"https://cdn.mp3quran.net/audio/test/r1","surahs_list":[1]},
        {"id":7,"name":"Foreign","classification":{"id":1},"server":"https://cdn.mp3quran.net.evil/audio/test/r1","surahs_list":[1]}
    ]]"""

    private class Fixture(private val json: String) : Downloader() {
        var calls = 0
        var closed = 0
        override fun execute(request: Request): Response = error("Unexpected request")
        override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unexpected request")
        override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
            assertEquals(CATALOG, url)
            calls++
            return object : StreamingResponse(200, emptyMap(), ByteArrayInputStream(json.toByteArray())) {
                override fun close() { closed++; super.close() }
            }
        }
    }

    @Test fun `feed cold continuation crosses collections and partial playlist keeps actual surahs`() {
        val d = Fixture(catalog)
        NewPipe.init(d)
        fun feed() = QuranpediaService(48000).kioskList.getExtractorById("library", null, null)
        val first = feed().apply { fetchPage() }.initialPage
        assertEquals(24, first.items.size)
        val next = feed().getPage(Page(first.nextPage.url))
        assertEquals(listOf(Track(5, 25).url, Track(9, 88).url, Track(9, 114).url), next.items.map { it.url })
        assertFalse(next.hasNextPage())
        assertThrows(ParsingException::class.java) { feed().getPage(Page("https://other.invalid#after=5/24")) }
        val provider = QuranpediaService(48001)
        val playlist = provider.getPlaylistExtractor(provider.playlistLHFactory.fromUrl(playlistUrl(9))).apply { fetchPage() }
        assertEquals(2L, playlist.streamCount)
        assertEquals(listOf(Track(9, 88).url, Track(9, 114).url), playlist.initialPage.items.map { it.url })
        assertEquals(d.calls, d.closed)
    }

    @Test fun `Arabic search and public playback share the cached catalog`() {
        val d = Fixture(catalog)
        NewPipe.init(d)
        val provider = QuranpediaService(48000)
        fun search(query: String, mode: Int) = provider.getSearchExtractor(
            provider.searchQHFactory.fromQuery(query, listOf(FilterItem(mode, "mode")), emptyList())
        ).apply { fetchPage() }.initialPage.items
        assertEquals(listOf(Track(9, 88).url), search("احمد ٨٨", 0).map { it.url })
        assertEquals(listOf(playlistUrl(5)), search("ابراهيم", 1).map { it.url })
        val stream = provider.getStreamExtractor(provider.streamLHFactory.fromUrl("$BASE/listen?recitation=9&surah=88")).apply { fetchPage() }
        assertEquals("https://cdn.mp3quran.net/audio/test/r2/088.mp3", stream.audioStreams.single().content)
        assertThrows(ContentNotAvailableException::class.java) {
            provider.getStreamExtractor(provider.streamLHFactory.fromUrl(Track(9, 1).url)).fetchPage()
        }
        assertEquals(1, d.calls)
    }

    @Test fun `discovery feeds and reader directory expose real catalog groups and alternatives`() {
        fun row(id: Int, name: String, rawi: Int, style: Int, surahs: String) = """{"id":$id,"name":"$name",
            "classification":{"id":1},"server":"https://cdn.mp3quran.net/audio/test/r$id","surahs_list":[$surahs],
            "rawi":{"id":$rawi},"recitation_type":{"id":$style}}"""
        val first = row(10, "مصحف أحمد برواية حفص", 10, 2, (1..25).joinToString())
        val second = row(11, "مصحف أحمد برواية ورش", 2, 1, "1,88")
        val other = row(12, "مصحف إبراهيم برواية حفص", 10, 2, "1,3")
        NewPipe.init(Fixture("[[$first,$second],[$other]]"))
        val provider = QuranpediaService(48000)
        fun feed(id: String) = provider.kioskList.getExtractorById(id, null, null).apply { fetchPage() }
        val mujawwad = feed("mujawwad")
        assertEquals(listOf(Track(10, 25).url, Track(12, 1).url, Track(12, 3).url),
            mujawwad.getPage(mujawwad.initialPage.nextPage).items.map { it.url })
        assertEquals(listOf(Track(11, 1).url, Track(11, 88).url), feed("narrations").initialPage.items.map { it.url })
        fun tab(link: String): List<String> {
            val channel = provider.getChannelExtractor(provider.channelLHFactory.fromUrl(link)).apply { fetchPage() }
            val handler = provider.channelTabLHFactory.fromUrl(channel.tabs.single().url)
            return provider.getChannelTabExtractor(handler).apply { fetchPage() }.initialPage.items.map { it.url }
        }
        assertEquals(listOf(readerUrl("10"), readerUrl("12")), tab(readerUrl(DIRECTORY)))
        assertEquals(listOf(playlistUrl(10), playlistUrl(11)), tab(readerUrl("10")))
        val search = provider.getSearchExtractor(provider.searchQHFactory.fromQuery("احمد", listOf(FilterItem(2, "القراء")), emptyList()))
        assertEquals(listOf(readerUrl("10")), search.apply { fetchPage() }.initialPage.items.map { it.url })
        val stream = provider.getStreamExtractor(provider.streamLHFactory.fromUrl(Track(10, 1).url)).apply { fetchPage() }
        val related = stream.relatedItems.items.map { it.url }
        assertEquals(listOf(readerUrl(DIRECTORY), Track(12, 1).url), related.take(2))
        assertFalse(Track(11, 1).url in related)
    }

    @Test fun `catalog failures are bounded and close the response`() {
        val d = Fixture(" ".repeat(2 * 1024 * 1024 + 1))
        assertThrows(ParsingException::class.java) { QuranpediaCatalog().get(d) }
        assertEquals(1, d.closed)
        assertThrows(ParsingException::class.java) { parseRecitations("{}") }
        assertThrows(ParsingException::class.java) { parseRecitations("[]") }
    }
}
