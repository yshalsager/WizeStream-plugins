/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranicaudio

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import java.io.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.InfoItemsCollector
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException

class QuranicAudioFeedTest {
    private lateinit var d: FixtureDownloader
    private lateinit var prefs: MemoryPreferences
    private lateinit var s: QuranicAudioService
    @Before fun setup() { d = FixtureDownloader(); prefs = MemoryPreferences(); NewPipe.init(d); s = QuranicAudioService(56789, prefs) }
    private fun saved(page: Page): Page {
        val out = ByteArrayOutputStream().also { b -> ObjectOutputStream(b).use { it.writeObject(page) } }
        return ObjectInputStream(ByteArrayInputStream(out.toByteArray())).use { it.readObject() as Page }
    }
    @Test fun `full feed uses only actual partial files and resumes cold across empty and subsequent reciters`() {
        val qaris = QuranicAudioCatalog.parse(d.body)
        d.durationBodies[qaris[0].id] = fileMetadata(2..28, qaris[0])
        d.durationBodies[qaris[1].id] = fileMetadata(emptyList(), qaris[1])
        d.durationBodies[qaris[2].id] = fileMetadata(listOf(2, 112), qaris[2])
        val k = s.kioskList.defaultKioskExtractor.apply { fetchPage() }
        val first = k.initialPage
        assertEquals((2..25).map { "quranicaudio://surah/${qaris[0].id}/$it" }, first.items.map { it.url })
        assertEquals(1, d.durationRequests); assertEquals(2, d.requests)
        val more = QuranicAudioService(56789, prefs).kioskList.defaultKioskExtractor.getPage(saved(first.nextPage))
        val expected = (2..28).map { "quranicaudio://surah/${qaris[0].id}/$it" } + listOf(2, 112).map { "quranicaudio://surah/${qaris[2].id}/$it" }
        assertEquals(expected, (first.items + more.items).map { it.url }); assertFalse(more.hasNextPage())
        assertEquals(4, d.durationRequests); assertEquals(1, d.urls.count { it == QuranicAudioUrls.CATALOG })
    }
    @Test fun `old English Arabic and root IDs and factories keep the same default URL`() {
        for (id in listOf("Featured", "root", "مختارات", "المكتبة الصوتية")) {
            val k = s.kioskList.getExtractorById(id, null)
            assertEquals(QuranicAudioUrls.BASE, k.url); assertEquals("المكتبة الصوتية", k.name)
            assertEquals(k.url, s.kioskList.getListLinkHandlerFactoryByType(id).fromId(id).url)
        }
        assertEquals(0, d.requests)
    }
    @Test fun `legacy sampler offsets and multi surah search offsets resume at their original candidate positions`() {
        val k = s.kioskList.defaultKioskExtractor
        val qaris = s.catalog.get(d)
        assertEquals((1..24).map { "quranicaudio://surah/${qaris[1].id}/$it" }, k.getPage(saved(Page("${k.url}#offset=1"))).items.map { it.url })
        val search = s.getSearchExtractor("Surah")
        assertEquals((2..25).map { "quranicaudio://surah/${qaris[1].id}/$it" }, search.getPage(saved(Page("${search.url}#offset=115"))).items.map { it.url })
        assertTrue(k.getPage(Page("${k.url}#offset=${qaris.size}")).items.isEmpty())
    }
    @Test fun `foreign unknown and out of range cursors fail before any file lookup`() {
        s.catalog.get(d)
        val k = s.kioskList.defaultKioskExtractor
        for (value in listOf("elsewhere#track=1/25", "${k.url}#track=99999/1", "${k.url}#track=1/115", "${k.url}#track=01/1", "${k.url}#offset=99999")) {
            assertThrows(ParsingException::class.java) { k.getPage(Page(value)) }
        }
        assertEquals(0, d.durationRequests)
    }
    @Test fun `sparse browsing has a five manifest bound and metadata failures do not invent tracks`() {
        val rows = JsonParser.array().from(d.body)
        for (id in 100..105) rows.add(JsonObject().apply { put("id", id); put("name", "قارئ $id"); put("relative_path", "reciter_$id/"); put("section_id", 1); put("file_formats", "mp3") })
        d.body = JsonWriter.string(rows)
        for (qari in QuranicAudioCatalog.parse(d.body)) d.durationBodies[qari.id] = fileMetadata(emptyList(), qari)
        assertThrows(ExtractionException::class.java) { s.kioskList.defaultKioskExtractor.fetchPage() }
        assertEquals(5, d.durationRequests)
        s = QuranicAudioService(56789, prefs); d.durationStatus = 503
        assertThrows(ExtractionException::class.java) { s.kioskList.defaultKioskExtractor.fetchPage() }
        val count = d.durationRequests
        assertTrue(s.getStreamExtractor("quranicaudio://surah/1/1").apply { fetchPage() }.audioStreams.isNotEmpty())
        assertEquals(count, d.durationRequests)
    }
    @Test fun `host blocking keeps SDK search retries bounded to four raw pages and twenty manifests`() {
        val rows = JsonParser.array().from(d.body)
        for (id in 100..124) rows.add(JsonObject().apply { put("id", id); put("name", "قارئ $id"); put("relative_path", "reciter_$id/"); put("section_id", 1); put("file_formats", "mp3") })
        d.body = JsonWriter.string(rows)
        for (qari in QuranicAudioCatalog.parse(d.body)) d.durationBodies[qari.id] = fileMetadata(listOf(112), qari)
        s.filterTypes = setOf("search_result")
        s.filterConfig = InfoItemsCollector.FilterConfig(arrayListOf("—"), arrayListOf(), false, false)
        val search = s.getSearchExtractor("", emptyList(), listOf(FilterItem(1112, "الإخلاص")))
        val result = search.getPage(Page("${search.url}#track=1/1"))
        assertTrue(result.items.isEmpty()); assertFalse(result.hasNextPage())
        assertEquals(20, d.durationRequests); assertEquals(21, d.requests)
    }
    @Test fun `metadata reads close on header and streaming limits and preserve saved catalog state`() {
        s.catalog.get(d)
        val old = prefs.getString("catalog_json")
        d.contentLength = (2 * 1024 * 1024 + 1).toString()
        assertNull(s.files.load(s.catalog.snapshot().first(), d)); assertEquals(2, d.closed.get())
        d.contentLength = null
        val input = ByteArrayInputStream(ByteArray(2 * 1024 * 1024 + 8192)); d.stream = input
        assertNull(s.files.load(s.catalog.snapshot().first(), d)); assertEquals(8191, input.available()); assertEquals(3, d.closed.get())
        prefs.putString("catalog_fetched_at", "1")
        d.stream = ByteArrayInputStream(ByteArray(2 * 1024 * 1024 + 1))
        assertThrows(ParsingException::class.java) { QuranicAudioService(56789, prefs).catalog.get(d) }
        assertEquals(old, prefs.getString("catalog_json")); assertEquals(4, d.closed.get())
    }
    @Test fun `a cold manifest lookup does not hold a lock blocking another reciter`() {
        val qaris = s.catalog.get(d)
        val entered = CountDownLatch(1); val release = CountDownLatch(1); val calls = AtomicInteger()
        d.beforeDurationResponse = { if (calls.incrementAndGet() == 1) { entered.countDown(); check(release.await(10, TimeUnit.SECONDS)) } }
        val workers = Executors.newFixedThreadPool(2)
        try {
            val pending = workers.submit<Map<Int, Long>?> { s.files.load(qaris[1], d) }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val other = workers.submit<Map<Int, Long>?> { s.files.load(qaris[2], d) }
            assertEquals(114, other.get(2, TimeUnit.SECONDS)!!.size)
            release.countDown(); assertEquals(114, pending.get(5, TimeUnit.SECONDS)!!.size)
        } finally { release.countDown(); workers.shutdownNow(); workers.awaitTermination(5, TimeUnit.SECONDS) }
    }
}
