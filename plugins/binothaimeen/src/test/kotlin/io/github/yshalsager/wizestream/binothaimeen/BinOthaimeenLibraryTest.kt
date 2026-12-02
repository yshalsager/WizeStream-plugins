/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binothaimeen

import com.grack.nanojson.JsonObject
import java.io.*
import java.net.URI
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.linkhandler.ChannelTabs
import org.schabi.newpipe.extractor.stream.StreamInfoItem

class BinOthaimeenLibraryTest {
    private lateinit var d: FixtureDownloader
    private lateinit var s: BinOthaimeenService
    private val science = FOLDERS.values.elementAt(0)
    private val qa = FOLDERS.values.elementAt(1)
    private val haram = FOLDERS.values.elementAt(2)
    private val nodes = linkedMapOf<String, JsonObject>()
    private val children = mutableMapOf<String, List<String>>()
    private val recordings = mutableMapOf<String, List<Int>>()
    @Before fun setup() {
        d = FixtureDownloader(); NewPipe.init(d); s = BinOthaimeenService(56789)
        fun folder(id: String, kids: List<String>) { nodes[id] = section(id, kids.size, 0); children[id] = kids }
        fun leaf(id: String, audio: List<Int>) { nodes[id] = section(id, 0, audio.size); recordings[id] = audio }
        folder(science, listOf(uuid(1001), uuid(1002)))
        folder(uuid(1001), listOf(uuid(2001)))
        leaf(uuid(2001), (1..3).toList()); leaf(uuid(1002), (4..7).toList())
        folder(qa, listOf(uuid(3001))); leaf(uuid(3001), listOf(8, 9))
        folder(haram, listOf(uuid(4001))); leaf(uuid(4001), listOf(1, 10, 11))
        leaf(LEAF, (12..51).toList())
        leaf(LEAVES.values.elementAt(1), (52..54).toList()); leaf(LEAVES.values.elementAt(2), (55..57).toList())
        d.override = { url, page ->
            val path = URI(url).path
            when {
                path.endsWith("/audio_library/10") -> envelope((FOLDERS.values + LEAVES.values).map { nodes.getValue(it) })
                path.contains("/audio_library/show/") -> detail(nodes.getValue(path.split('/')[5]))
                path.contains("/children/") -> {
                    val rows = children[path.substringAfter("/children/")].orEmpty().map { nodes.getValue(it) }
                    envelope(rows.drop((page - 1) * 20).take(20), page, maxOf(1, (rows.size + 19) / 20))
                }
                path.contains("/many_lessons/") -> {
                    val ids = recordings[path.substringAfter("/many_lessons/").substringBefore('/')].orEmpty()
                    val size = path.substringAfterLast('/').toInt()
                    envelope(ids.drop((page - 1) * size).take(size).map(::audio), page, maxOf(1, (ids.size + size - 1) / size))
                }
                else -> null
            }
        }
    }
    private fun saved(page: Page): Page {
        val out = ByteArrayOutputStream().also { b -> ObjectOutputStream(b).use { it.writeObject(page) } }
        return ObjectInputStream(ByteArrayInputStream(out.toByteArray())).use { it.readObject() as Page }
    }
    private fun library() = s.kioskList.getExtractorById("المكتبة الصوتية", null).apply { fetchPage() }
    @Test fun `picker exposes all six roots and preserves the old default feed identity`() {
        assertEquals(7, s.kioskList.availableKiosks.size)
        assertEquals("المكتبة الصوتية", s.kioskList.defaultKioskId)
        assertTrue(s.kioskList.availableKiosks.containsAll(FOLDERS.keys + LEAVES.keys))
        val old = s.kioskList.getExtractorById("مختارات", null)
        val current = s.kioskList.getExtractorById("المكتبة الصوتية", null)
        assertEquals("binothaimeen://feed/featured", old.url); assertEquals(old.url, current.url)
        assertEquals("المكتبة الصوتية", old.name); assertEquals(0, d.requests.size)
    }
    @Test fun `default library is not a three item sample and includes real descendants without fake folders`() {
        val k = library(); val info = KioskInfo.getInfo(k)
        assertTrue(info.relatedItems.size >= 20)
        for (item in info.relatedItems) assertTrue(item is StreamInfoItem)
        assertTrue(k.initialPage.hasNextPage())
        assertTrue(d.requests.any { it.contains("/children/$science") })
        assertFalse(d.requests.any { it.contains("/audios/show/") })
        assertTrue(d.requests.filter { it.contains("/many_lessons/") }.all { URI(it).path.endsWith("/5") })
    }
    @Test fun `serialized library traversal reaches every root without losing rows or duplicate multi section audio`() {
        val k = library(); var p = k.initialPage
        val urls = p.items.map { it.url }.toMutableList()
        while (p.hasNextPage()) {
            p = BinOthaimeenService(56789).kioskList.getExtractorById("المكتبة الصوتية", null).getPage(saved(p.nextPage))
            urls.addAll(p.items.map { it.url })
        }
        assertEquals((1..57).map { BinOthaimeenUrls.url("audio/${uuid(it)}") }.toSet(), urls.toSet())
        assertEquals(57, urls.size)
        assertTrue(d.requests.any { it.contains("/children/$qa") })
        assertTrue(d.requests.any { it.contains("/children/$haram") })
    }
    @Test fun `each formerly missing root has a working descendant recording feed`() {
        for ((name, _) in FOLDERS) {
            val k = s.kioskList.getExtractorById(name, null).apply { fetchPage() }
            assertTrue(name, k.initialPage.items.isNotEmpty())
            assertTrue(k.initialPage.items.all { it is StreamInfoItem })
        }
        assertFalse(d.requests.any { it.contains("/many_lessons/$science/") || it.contains("/many_lessons/$qa/") || it.contains("/many_lessons/$haram/") })
    }
    @Test fun `empty search directly exposes all six section folders and keeps nested channel navigation`() {
        val search = s.getSearchExtractor("").apply { fetchPage() }
        assertEquals(7, search.initialPage.items.size)
        assertTrue(search.initialPage.items.all { it is ChannelInfoItem })
        val h = s.channelTabLHFactory.fromQuery("root", listOf(org.schabi.newpipe.extractor.search.filter.FilterItem(-1, ChannelTabs.CHANNELS)), emptyList())
        val roots = s.getChannelTabExtractor(h).apply { fetchPage() }.initialPage.items
        assertEquals(6, roots.size)
        assertThrows(org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException::class.java) { s.getPlaylistExtractor(BinOthaimeenUrls.url("playlist/section/$science")).fetchPage() }
    }
    @Test fun `foreign malformed and oversized tree cursors fail before any network request`() {
        val k = library(); val next = saved(k.initialPage.nextPage); val count = d.requests.size
        assertThrows(ParsingException::class.java) { s.kioskList.getExtractorById("الشروحات العلمية", null).getPage(next) }
        assertThrows(ParsingException::class.java) { k.getPage(Page(next.url, next.id, next.ids, emptyMap(), "not JSON".toByteArray())) }
        assertThrows(ParsingException::class.java) { k.getPage(Page(next.url, next.id, next.ids, emptyMap(), ByteArray(128 * 1024 + 1))) }
        assertThrows(ParsingException::class.java) { k.getPage(Page(next.url, next.id, emptyList(), emptyMap(), "{\"expanded\":[],\"pending\":[[\"evil\",\"https://evil\",1]]}".toByteArray())) }
        assertEquals(count, d.requests.size)
    }
    @Test fun `cycles do not recurse forever and long empty traversals have a finite network bound`() {
        children[science] = listOf(science)
        val cyclic = s.kioskList.getExtractorById("الشروحات العلمية", null).apply { fetchPage() }
        assertTrue(cyclic.initialPage.items.isEmpty()); assertEquals(2, d.requests.size)
        for (n in 0..15) {
            val id = if (n == 0) science else uuid(9000 + n)
            nodes[id] = section(id, 1, 0); children[id] = listOf(uuid(9001 + n))
        }
        val fresh = BinOthaimeenService(56789)
        val before = d.requests.size
        assertThrows(ExtractionException::class.java) { fresh.kioskList.getExtractorById("الشروحات العلمية", null).fetchPage() }
        assertTrue(d.requests.size - before <= 13)
    }
}
