/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranpedia

import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.linkhandler.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandlerFactory
import org.schabi.newpipe.extractor.search.filter.FilterItem

internal const val READERS = "تصفح القراء"
internal const val DIRECTORY = "readers"
private const val DIRECTORY_URL = "$FEED?browse=readers"
internal fun readerUrl(id: String) = if (id == DIRECTORY) DIRECTORY_URL else "$FEED?reader=$id"
private val readerLink = Regex("${Regex.escape(FEED)}\\?reader=([1-9][0-9]*)")
private fun readerTab(id: String) = if (id == DIRECTORY) ChannelTabs.CHANNELS else ChannelTabs.PLAYLISTS

internal class QuranpediaReaderHandler(private val forTab: Boolean) : ListLinkHandlerFactory() {
    private fun readerId(url: String): String? {
        val base = if (forTab) url.substringBefore('#') else url
        val id = if (base == DIRECTORY_URL) DIRECTORY else readerLink.matchEntire(base)?.groupValues?.get(1)
            ?.takeIf { it.toIntOrNull() != null } ?: return null
        return id.takeIf { !forTab || url.substringAfter('#', readerTab(id)) == readerTab(id) }
    }
    override fun onAcceptUrl(url: String) = readerId(url) != null
    override fun getId(url: String) = readerId(url) ?: throw ParsingException("Unsupported Quranpedia reader URL")
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
        (readerUrl(id) + if (forTab) "#${contentFilter.orEmpty().firstOrNull()?.name ?: readerTab(id)}" else "")
            .also { if (readerId(it) != id) throw ParsingException("Unsupported Quranpedia reader ID or tab") }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        val id = getId(url)
        val filters = if (forTab) listOf(FilterItem(-1, readerTab(id))) else emptyList()
        return ListLinkHandler(url, getUrl(id, filters, emptyList()), id, filters, emptyList())
    }
}

internal fun readerItem(service: Int, id: String, name: String) = ChannelInfoItem(service, readerUrl(id), name).apply {
    subscriberCount = -1
    streamCount = -1
}

internal fun readers(service: Int, collections: List<Recitation>, terms: List<String> = emptyList()): Sequence<Pair<Track, () -> InfoItem>> =
    collections.groupBy { it.reader }.toSortedMap().asSequence().filter { (_, entries) ->
        terms.all { term -> entries.any { term in it.searchable } }
    }.map { (id, entries) -> Track(id, 1) to { readerItem(service, id.toString(), entries.first().readerName) } }

private fun List<Recitation>.forReader(id: String): List<Recitation> {
    val key = id.toIntOrNull()
    val current = firstOrNull { it.reader == key || it.id == key }?.reader
        ?: throw ContentNotAvailableException("Quranpedia reader unavailable")
    return filter { it.reader == current }
}

internal class QuranpediaReaderChannel(private val provider: QuranpediaService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    private var name = READERS
    override fun onFetchPage(downloader: Downloader) {
        if (id != DIRECTORY) name = provider.catalog.get(downloader).forReader(id).first().readerName
    }
    override fun getName() = name
    override fun getDescription() = if (id == DIRECTORY) "تصفح مصاحف القراء في الموسوعة القرآنية" else "مصاحف القارئ في الموسوعة القرآنية"
    override fun getAvatarUrl() = ""
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = listOf(provider.channelTabLHFactory.fromQuery(id, listOf(FilterItem(-1, readerTab(id))), emptyList()))
}

internal class QuranpediaReaderTab(private val provider: QuranpediaService, handler: ListLinkHandler) : ChannelTabExtractor(provider, handler) {
    override fun onFetchPage(downloader: Downloader) { provider.catalog.get(downloader) }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return load(null) }
    override fun getPage(page: Page) = load(page)
    private fun load(page: Page?): InfoItemsPage<InfoItem> {
        val catalog = provider.catalog.get(downloader)
        val items = if (id == DIRECTORY) readers(serviceId, catalog) else catalog.forReader(id).asSequence().map { r ->
            Track(r.id, 1) to { playlistItem(serviceId, r) }
        }
        return itemsPage(url, page, items)
    }
}
