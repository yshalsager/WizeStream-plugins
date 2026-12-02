/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.albadr

import java.io.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.stream.StreamInfoItem

class AlBadrFeedTest {
    private lateinit var d: FixtureDownloader
    private lateinit var s: AlBadrService
    private val series = listOf("101", "102") + SPECIAL.keys
    @Before fun setup() {
        d = FixtureDownloader(); NewPipe.init(d); s = AlBadrService(56789)
        for (id in CATEGORIES.keys) d.overrides[AlBadrUrls.request("/category/$id")] = html("تصنيف", "<ul><li><a href='/sub/101'>شرح أول</a></li><li><a href='/sub/102'>شرح ثان</a></li></ul>")
        for (id in series) {
            val slugs = (if (id == "102") listOf("s101r23") else emptyList()) + (1..23).map { "s${id}r$it" }
            for (offset in listOf(0, 20)) {
                val rows = slugs.drop(offset).take(20).joinToString("") { slug -> "<li><h3><a href='/detail/$slug'>درس $slug</a></h3><a href='/download/esound/$id/$slug.mp3'>MP3</a></li>" }
                val pager = if (offset == 0) "<div class='pager'><a href='/sub/$id/?q=&amp;page=20'>التالي</a></div>" else ""
                d.overrides[AlBadrUrls.request("/sub/$id/", offset = offset)] = html("شرح $id", "<ul class='list-file'>$rows</ul>$pager")
            }
        }
    }
    private fun feed(name: String = "Recent") = s.kioskList.getExtractorById(name, null).apply { fetchPage() }
    private fun saved(page: Page): Page {
        val out = ByteArrayOutputStream().also { b -> ObjectOutputStream(b).use { it.writeObject(page) } }
        return ObjectInputStream(ByteArrayInputStream(out.toByteArray())).use { it.readObject() as Page }
    }
    @Test fun `both saved default IDs and factories resolve to the upgraded library while genuine latest has its own entry`() {
        assertEquals("المكتبة الصوتية", s.kioskList.defaultKioskId)
        for (id in listOf("Recent", "جديد الدروس", "المكتبة الصوتية")) {
            val k = s.kioskList.getExtractorById(id, null)
            assertEquals("albadr://feed/Recent", k.url)
            assertEquals("المكتبة الصوتية", k.name)
            assertEquals(k.url, s.kioskList.getListLinkHandlerFactoryByType(id).fromId(id).url)
        }
        assertEquals(0, d.requests.size)
        val library = feed(); assertEquals(20, library.initialPage.items.size); assertTrue(library.initialPage.hasNextPage())
        assertTrue(library.initialPage.items.all { it is StreamInfoItem })
        assertEquals(2, d.requests.size); assertTrue(d.requests.none { it.contains("/detail/") || it == AlBadrUrls.MIXLR })
        val latest = feed("Latest"); assertEquals("${AlBadrUrls.BASE}/detail/rec40", latest.initialPage.items.single().url)
        assertFalse(latest.initialPage.hasNextPage()); assertFalse(feed("Selected").initialPage.hasNextPage())
    }
    @Test fun `cold library continuation visits actual categories and every series without losing overflow or repeated recordings`() {
        var result = feed().initialPage
        val urls = result.items.map { it.url }.toMutableList(); var pages = 0
        while (result.hasNextPage()) {
            assertTrue(++pages < 100)
            result = AlBadrService(56789).kioskList.getExtractorById("جديد الدروس", null).getPage(saved(result.nextPage))
            urls.addAll(result.items.map { it.url })
        }
        val expected = series.flatMap { id -> (1..23).map { "${AlBadrUrls.BASE}/detail/s${id}r$it" } }
        assertEquals(expected.toSet(), urls.toSet()); assertEquals(expected.size, urls.size)
        assertEquals(8, d.requests.count { it.contains("/category/") })
        assertEquals(series.size, d.requests.count { it.contains("/sub/") && !it.contains("page=") })
        assertTrue(d.requests.none { it.contains("/detail/") || it == AlBadrUrls.MIXLR })
    }
    @Test fun `lecture and sermon feeds exhaust all real collections with the original item offsets`() {
        for ((name, ids) in mapOf("Lectures" to listOf("220", "221"), "Sermons" to SPECIAL.keys.filter { it !in listOf("220", "221") })) {
            val before = d.requests.size
            var result = feed(name).initialPage
            val urls = result.items.map { it.url }.toMutableList()
            while (result.hasNextPage()) {
                result = AlBadrService(56789).kioskList.getExtractorById(name, null).getPage(saved(result.nextPage))
                urls.addAll(result.items.map { it.url })
            }
            assertEquals(ids.size * 23, urls.size)
            assertEquals(ids.flatMap { id -> (1..23).map { "${AlBadrUrls.BASE}/detail/s${id}r$it" } }.toSet(), urls.toSet())
            assertEquals(ids.size * 2, d.requests.size - before)
        }
        assertTrue(d.requests.any { it.contains("page=20") }); assertTrue(d.requests.none { it.contains("page=2&") })
    }
    @Test fun `root tracks use the full library and its owner bound continuations`() {
        val root = s.getChannelExtractor(AlBadrUrls.BASE).apply { fetchPage() }
        val tab = s.getChannelTabExtractor(root.tabs.first()).apply { fetchPage() }
        assertEquals(20, tab.initialPage.items.size); assertTrue(tab.initialPage.hasNextPage())
        assertTrue(s.getChannelTabExtractor(root.tabs.first()).getPage(saved(tab.initialPage.nextPage)).items.isNotEmpty())
    }
    @Test fun `foreign invalid offsets malformed and oversized cursor bodies fail without I O`() {
        val k = feed(); val p = saved(k.initialPage.nextPage); val count = d.requests.size
        assertThrows(ParsingException::class.java) { s.kioskList.getExtractorById("Sermons", null).getPage(p) }
        for (body in listOf("not JSON".toByteArray(), ByteArray(128 * 1024 + 1), "{\"expanded\":[],\"pending\":[[\"series/101\",-1]]}".toByteArray(), "{\"expanded\":[],\"pending\":[[\"category/9\",20]]}".toByteArray(), "{\"expanded\":[],\"pending\":[[\"https://evil\",0]]}".toByteArray())) {
            assertThrows(ParsingException::class.java) { k.getPage(Page(p.url, p.id, emptyList(), emptyMap(), body)) }
        }
        assertThrows(ParsingException::class.java) { k.getPage(Page(p.url, p.id, (0 until 4000).map { "${"a".repeat(120)}$it" }, emptyMap(), p.body)) }
        assertEquals(count, d.requests.size)
    }
    @Test fun `empty media pages stop at an explicit finite request budget`() {
        for (id in series) d.overrides[AlBadrUrls.request("/sub/$id/")] = html("شرح", "<ul class='list-file'></ul>")
        assertThrows(ExtractionException::class.java) { feed() }
        assertEquals(12, d.requests.size)
    }
}
