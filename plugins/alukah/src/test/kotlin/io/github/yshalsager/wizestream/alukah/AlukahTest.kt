/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.alukah

import java.io.File
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class AlukahTest {
    @Test fun `ordered tracks use source file IDs and reject foreign media`() {
        fun row(id: Int, host: String) = """<tr class="table-row"><td>جزء $id</td><td>
            <a href="/Content/Download.aspx?format=mp3&amp;FileID=$id">تحميل</a>
            <a onclick='updateSource("http://$host/books/$id.mp3")'>تشغيل</a></td></tr>"""
        val doc = Jsoup.parse("<meta property='og:title' content='كتاب'><table>${row(20, "dl.alukah.net")}${row(4, "dl.alukah.net")}${row(3, "evil.invalid")}</table>", bookUrl(FEATURED))
        val book = parseBook(doc)
        assertEquals(listOf("20", "4"), book.tracks.map(Track::id))
        assertEquals("https://dl.alukah.net/books/20.mp3", book.tracks.first().media)
        val service = AlukahService(48000)
        val track = "${bookUrl(FEATURED)}#track=20"
        assertEquals(track, service.streamLHFactory.fromUrl(track).url)
        assertFalse(service.playlistLHFactory.acceptUrl(track))
    }

    @Test fun `category uses only its own books and next page`() {
        val doc = Jsoup.parse("""<a id="one_lnkContent" href="/audio_books/5002/15648/عنوان/">كتاب</a>
            <a id="two_lnkContent" href="https://evil.invalid/audio_books/5002/123/">دخيل</a>
            <a href="/audio_books/5002/Page/2/">2</a>""", categoryUrl("5002"))
        val page = parseListing(doc, "5002", 1)
        assertEquals(listOf("5002/15648" to "كتاب"), page.books)
        assertEquals(2, page.next)
    }

    @Test fun `local site snapshots preserve the sixteen part book and category continuation`() {
        val path = System.getenv("ALUKAH_SNAPSHOTS")
        assumeTrue(!path.isNullOrBlank())
        val root = File(path!!)
        val book = parseBook(Jsoup.parse(File(root, "html/audio_books/15670.html").readText(), bookUrl(FEATURED)))
        assertEquals(FEATURED_NAME, book.title)
        assertEquals((4799..4814).map(Int::toString), book.tracks.map(Track::id))
        val category = categoryUrl("5002")
        val pages = (1..2).map { index ->
            parseListing(Jsoup.parse(File(root, "listing/audio_books/5002/$index.html").readText(), category), "5002", index)
        }
        assertEquals(2, pages.first().next)
        assertTrue(pages.last().books.any { it !in pages.first().books })
    }
}
