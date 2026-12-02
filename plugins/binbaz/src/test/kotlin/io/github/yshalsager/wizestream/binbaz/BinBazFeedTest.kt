/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binbaz

import java.io.*
import java.net.URI
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem

class BinBazFeedTest {
    private lateinit var d: FixtureDownloader
    private lateinit var s: BinBazService
    @Before fun setup() { d = FixtureDownloader(); NewPipe.init(d); s = BinBazService(56789) }
    private fun feed(name: String = "شروح الكتب") = s.kioskList.getExtractorById(name, null).apply { fetchPage() }
    private fun saved(page: Page): Page {
        val out = ByteArrayOutputStream().also { b -> ObjectOutputStream(b).use { it.writeObject(page) } }
        return ObjectInputStream(ByteArrayInputStream(out.toByteArray())).use { it.readObject() as Page }
    }
    @Test fun `new labels and legacy sample labels keep the exact saved feed URL`() {
        for (old in FEEDS.keys) {
            val current = FEED_LABELS.getValue(old)
            val a = s.kioskList.getExtractorById(old, null); val b = s.kioskList.getExtractorById(current, null)
            assertEquals(a.url, b.url); assertEquals(current, a.name)
            assertEquals(current, s.kioskList.getListLinkHandlerFactoryByType(current).fromUrl(a.url).id)
        }
        assertFalse(s.kioskList.availableKiosks.any { it.contains("مختارات") }); assertEquals(0, d.requests.size)
    }
    @Test fun `cold serialized feed crosses directory pages and series boundaries retaining overflow and removing repeats`() {
        d.override = { url ->
            val u = URI(url)
            if (BinBazUrls.key("${BinBazUrls.BASE}${u.rawPath}") == "series/88" && u.rawQuery == null) {
                val canonical = "${BinBazUrls.BASE}/audios/series/88/series-title"
                html(canonical, "سلسلة", card("audios", 32) + (1001..1015).joinToString("") { card("audios", it) }, "<ul class='pagination'><li><a rel='next' href='$canonical?page=2'>التالي</a></li></ul>")
            } else null
        }
        val first = feed().initialPage
        assertEquals(30, first.items.size); assertTrue(first.hasNextPage())
        assertTrue(first.items.all { it is StreamInfoItem })
        assertTrue(first.nextPage.body!!.toString(Charsets.UTF_8).contains("series-title?page=3"))
        val urls = first.items.map { it.url }.toMutableList()
        var next = first.nextPage; var pages = 0
        while (next != null) {
            assertTrue(++pages < 100)
            val extractor = BinBazService(56789).kioskList.getExtractorById("شروح الكتب — مختارات", null)
            val result = extractor.getPage(saved(next))
            urls.addAll(result.items.map { it.url }); next = result.nextPage
        }
        val expected = (0..31).flatMap { series -> (1..32).map { BinBazUrls.url("audios/${series * 1000 + it}") } }
        assertEquals(expected.toSet(), urls.toSet()); assertEquals(expected.size, urls.size)
        assertTrue(d.requests.any { it.contains("/audios/kind/1?page=3") })
        assertTrue(d.requests.none { it.contains("/byreference/") && it.contains("?page=") })
        assertTrue(d.requests.none { BinBazUrls.key(it)?.startsWith("audios/") == true })
    }
    @Test fun `both improved feeds and empty audio search paginate without per recording detail requests`() {
        for (name in listOf("شروح الكتب", "دروس ومحاضرات")) {
            val k = feed(name)
            assertTrue(k.initialPage.items.size > 3); assertTrue(k.initialPage.hasNextPage())
        }
        val search = s.getSearchExtractor(s.searchQHFactory.fromQuery("", listOf(FilterItem(1, "الصوتيات")), emptyList())).apply { fetchPage() }
        assertTrue(search.initialPage.items.size > 3); assertTrue(search.initialPage.hasNextPage())
        assertTrue(search.getPage(saved(search.initialPage.nextPage)).items.isNotEmpty())
    }
    @Test fun `foreign malformed and oversized cursors fail before any request`() {
        val k = feed(); val p = saved(k.initialPage.nextPage); val count = d.requests.size
        assertThrows(ParsingException::class.java) { s.kioskList.getExtractorById("دروس ومحاضرات", null).getPage(p) }
        for (body in listOf("bad JSON".toByteArray(), ByteArray(128 * 1024 + 1), "{\"expanded\":[],\"pending\":[[\"series/87\",\"https://evil/page\"]]}".toByteArray())) {
            assertThrows(ParsingException::class.java) { k.getPage(Page(p.url, p.id, emptyList(), emptyMap(), body)) }
        }
        val large = "{\"expanded\":[],\"pending\":[[\"series/87\",null]],\"padding\":\"${"a".repeat(110000)}\"}".toByteArray()
        assertThrows(ParsingException::class.java) { k.getPage(Page(p.url, p.id, (0 until 20000).map { "audios/${1000000000 + it}" }, emptyMap(), large)) }
        assertEquals(count, d.requests.size)
    }
    @Test fun `unsupported series have a finite scan limit instead of silently ending the feed`() {
        d.override = { url ->
            val u = URI(url); val key = BinBazUrls.key("${BinBazUrls.BASE}${u.rawPath}")
            if (key?.startsWith("series/") == true) html("${BinBazUrls.BASE}/audios/series/${key.substringAfter('/')}/series-title", "سلسلة", "") else null
        }
        assertThrows(ExtractionException::class.java) { feed() }
        assertEquals(12, d.requests.size)
    }
}
