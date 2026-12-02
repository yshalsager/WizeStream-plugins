/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.mp3quran

import java.io.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page

class Mp3QuranFeedTest {
    private lateinit var d: FixtureDownloader
    private lateinit var prefs: MemoryPreferences
    private lateinit var s: Mp3QuranService
    @Before fun setup() { d = FixtureDownloader(); prefs = MemoryPreferences(); NewPipe.init(d); s = Mp3QuranService(56789, prefs) }
    private fun saved(page: Page): Page {
        val out = ByteArrayOutputStream().also { b -> ObjectOutputStream(b).use { it.writeObject(page) } }
        return ObjectInputStream(ByteArrayInputStream(out.toByteArray())).use { it.readObject() as Page }
    }
    @Test fun `recitations cover every moshaf and actual surah while recent preserves collection ordering`() {
        val core = s.catalog.get("ar", d)
        val all = s.references("tracks", core, Selection(), "", d).toList()
        assertEquals(all, s.references("recitations", core, Selection(), "", d).toList())
        assertEquals(7, all.size); assertTrue(Mp3QuranUrls.track(1, 2, 2) in all)
        assertFalse(Mp3QuranUrls.track(2, 3, 1) in all)
        val recent = s.references("recent", core, Selection(), "", d).toList()
        assertEquals(all.toSet(), recent.toSet()); assertEquals(7, recent.size)
        assertEquals(listOf(Mp3QuranUrls.track(2, 3, 2), Mp3QuranUrls.track(2, 3, 3)), recent.take(2))
        assertEquals(4, d.requests.size)
        assertTrue(d.requests.none { it.contains("ayat_timing") || it.startsWith(Mp3QuranUrls.TEXT) })
    }
    @Test fun `full recitations resume cold within and across moshafs without extra metadata or language drift`() {
        val first = d.data.getObject("reciters").getArray("reciters").getObject(0).getArray("moshaf").getObject(0)
        first["surah_total"] = 114; first["surah_list"] = (1..114).joinToString(",")
        val k = s.kioskList.getExtractorById("Recitations", null).apply { fetchPage() }
        var result = k.initialPage
        assertEquals((1..24).map { "mp3quran://track/1/1/$it" }, result.items.map { it.url })
        val urls = result.items.map { it.url }.toMutableList()
        prefs.putString("language", "eng")
        while (result.hasNextPage()) {
            result = Mp3QuranService(56789, prefs).kioskList.getExtractorById("التلاوات", null).getPage(saved(result.nextPage))
            urls.addAll(result.items.map { it.url })
        }
        val expected = (1..114).map { "mp3quran://track/1/1/$it" } + listOf("mp3quran://track/1/2/1", "mp3quran://track/1/2/2", "mp3quran://track/2/3/2", "mp3quran://track/2/3/3")
        assertEquals(expected, urls); assertEquals(3, d.requests.size)
        assertTrue(d.requests.all { params(it)["language"] == "ar" })
    }
    @Test fun `existing sample anchors remain accepted after expanding their feed`() {
        val k = s.kioskList.getExtractorById("Recitations", null)
        val old = Page("${k.url}#after=${Mp3QuranUrls.encode("track/2/3/2")}&language=ar")
        val more = k.getPage(saved(old))
        assertEquals(listOf("mp3quran://track/2/3/3"), more.items.map { it.url }); assertFalse(more.hasNextPage())
        for (name in HOMES.keys) assertEquals(s.kioskList.getExtractorById(name, null).url, s.kioskList.getExtractorById(HOME_LABELS.getValue(name), null).url)
    }
}
