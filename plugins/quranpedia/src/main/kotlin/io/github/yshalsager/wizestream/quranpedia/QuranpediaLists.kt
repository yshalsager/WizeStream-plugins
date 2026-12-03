/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranpedia

import io.github.yshalsager.wizestream.shared.surahName
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.kiosk.KioskExtractor
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.playlist.PlaylistExtractor
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

private val surahSearch = (1..114).associateWith { normalize("سورة ${surahName(it)} surah $it") }
internal fun trackName(r: Recitation, surah: Int) = "${surahName(surah)} — ${r.name}"

internal fun trackItem(service: Int, r: Recitation, surah: Int) =
    StreamInfoItem(service, Track(r.id, surah).url, trackName(r, surah), StreamType.AUDIO_STREAM).apply {
        uploaderName = r.readerName
        uploaderUrl = readerUrl(r.reader.toString())
        duration = -1
    }

internal fun playlistItem(service: Int, r: Recitation) = PlaylistInfoItem(service, playlistUrl(r.id), r.name).apply {
    streamCount = r.surahs.size.toLong()
}

internal fun <T : InfoItem> itemsPage(owner: String, cursor: Page?, candidates: Sequence<Pair<Track, () -> T>>): InfoItemsPage<T> {
    val prefix = "$owner#after="
    val after = cursor?.let {
        val raw = it.url.orEmpty()
        (if (raw.startsWith(prefix)) Track.fromId(raw.removePrefix(prefix)) else null)
            ?: throw ParsingException("Invalid Quranpedia continuation")
    }
    val page = candidates.dropWhile { (key, _) -> after != null &&
        (key.collection < after.collection || (key.collection == after.collection && key.surah <= after.surah)) }.take(25).toList()
    return InfoItemsPage(page.take(24).map { it.second() }, if (page.size > 24) Page(prefix + page[23].first.id) else null, emptyList())
}

private fun tracks(service: Int, collections: List<Recitation>, terms: List<String> = emptyList()) = collections.asSequence().flatMap { r ->
    val remaining = terms.filterNot { it in r.searchable }
    r.surahs.asSequence().filter { surah -> remaining.all { term ->
        if (term.all(Char::isDigit)) term.toIntOrNull() == surah else term in surahSearch.getValue(surah)
    } }.map { Track(r.id, it) to { trackItem(service, r, it) } }
}

internal class QuranpediaKiosk(private val provider: QuranpediaService, handler: ListLinkHandler) : KioskExtractor<StreamInfoItem>(provider, handler, handler.id) {
    override fun onFetchPage(downloader: Downloader) { provider.catalog.get(downloader) }
    override fun getName() = feedLabels.getValue(id)
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return load(null) }
    override fun getPage(page: Page) = load(page)
    private fun load(page: Page?): InfoItemsPage<StreamInfoItem> {
        val catalog = provider.catalog.get(downloader)
        val collections = when (id) {
            "mujawwad" -> catalog.filter { it.style == 2 }
            "narrations" -> catalog.filter { it.narration > 0 && it.narration != 10 }
            else -> catalog
        }
        return itemsPage(url, page, tracks(serviceId, collections))
    }
}

internal class QuranpediaSearch(private val provider: QuranpediaService, handler: SearchQueryHandler) : SearchExtractor(provider, handler) {
    override fun onFetchPage(downloader: Downloader) { provider.catalog.get(downloader) }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return load(null) }
    override fun getPageInternal(page: Page) = load(page)
    private fun load(page: Page?): InfoItemsPage<InfoItem> {
        val collections = provider.catalog.get(downloader)
        val terms = normalize(searchString).split(Regex("\\s+")).filter(String::isNotBlank)
        val candidates: Sequence<Pair<Track, () -> InfoItem>> = when (linkHandler.contentFilters.orEmpty().firstOrNull()?.identifier ?: 0) {
            0 -> tracks(serviceId, collections, terms)
            1 -> collections.asSequence().filter { r -> terms.all { it in r.searchable } }.map { r ->
                Track(r.id, 1) to { playlistItem(serviceId, r) }
            }
            2 -> {
                val results = readers(serviceId, collections, terms)
                if (terms.isEmpty() && page == null) sequenceOf(Track(0, 1) to { readerItem(serviceId, DIRECTORY, READERS) }) + results else results
            }
            else -> throw ParsingException("Unsupported Quranpedia search mode")
        }
        return itemsPage(url, page, candidates)
    }
}

internal class QuranpediaPlaylist(private val provider: QuranpediaService, handler: ListLinkHandler) : PlaylistExtractor(provider, handler) {
    private lateinit var recitation: Recitation
    override fun onFetchPage(downloader: Downloader) { recitation = provider.catalog.get(downloader).collection(id.toInt()) }
    override fun getName() = recitation.name
    override fun getUploaderName() = recitation.name
    override fun getUploaderUrl() = ""
    override fun getUploaderAvatarUrl() = ""
    override fun getThumbnailUrl() = ""
    override fun isUploaderVerified() = false
    override fun getStreamCount() = recitation.surahs.size.toLong()
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return load(null) }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); return load(page) }
    private fun load(page: Page?) = itemsPage(url, page, tracks(serviceId, listOf(recitation)))
}
