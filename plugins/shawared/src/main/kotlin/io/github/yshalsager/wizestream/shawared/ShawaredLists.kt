/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shawared

import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.kiosk.KioskExtractor
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

internal fun ShawaredService.trackItem(c: Catalog, poem: Poem, recording: Recording) = StreamInfoItem(
    serviceId, ShawaredUrls.Track(poem.id, recording.id).url, "${poem.title} — ${c.reciters[recording.reciter]?.name.orEmpty()}", StreamType.AUDIO_STREAM
).apply {
    uploaderName = c.reciters[recording.reciter]?.name.orEmpty()
    uploaderUrl = ShawaredUrls.channelUrl("reciters/${recording.reciter}")
    duration = recording.duration.toLong()
}
internal fun ShawaredService.personItem(c: Catalog, kind: String, person: Person) = ChannelInfoItem(serviceId, ShawaredUrls.channelUrl("$kind/${person.id}"), person.name).apply {
    subscriberCount = -1
    streamCount = c.recordings().count { (p, r) -> if (kind == "poets") p.poet == person.id else r.reciter == person.id }.toLong()
}
internal fun ShawaredService.directories(): List<ChannelInfoItem> = listOf("reciters", "poets").map { kind ->
    ChannelInfoItem(serviceId, ShawaredUrls.channelUrl(kind), if (kind == "poets") "تصفح الشعراء" else "تصفح الملقين").apply {
        description = "Shawared — Browse $kind. Follow and pin as a Channel home tab."
        subscriberCount = -1
        streamCount = -1
    }
}

internal fun <T : InfoItem> page(items: List<T>, page: Page?, owner: String, revision: String): InfoItemsPage<T> {
    val prefix = "$owner#catalog=$revision&offset="
    val offset = if (page == null) 0 else {
        if (!page.url.orEmpty().startsWith(prefix)) throw ParsingException("Shawared list changed or continuation is invalid; reopen the list")
        page.url.removePrefix(prefix).toIntOrNull()?.takeIf { it > 0 && it < items.size }
            ?: throw ParsingException("Invalid Shawared continuation offset")
    }
    val end = minOf(offset + 24, items.size)
    return InfoItemsPage(items.subList(offset, end), if (end < items.size) Page("$prefix$end") else null, emptyList())
}
internal fun channelItems(provider: ShawaredService, c: Catalog, id: String): List<InfoItem> {
    val kind = id.substringBefore('/')
    val people = if (kind == "poets") c.poets else c.reciters
    if ('/' !in id) return people.values.map { provider.personItem(c, kind, it) }
    val person = id.substringAfter('/')
    if (person !in people) throw ContentNotAvailableException("Shawared person not found")
    return c.recordings().filter { (p, r) -> if (kind == "poets") p.poet == person else r.reciter == person }
        .map { (p, r) -> provider.trackItem(c, p, r) }
}

class ShawaredKioskExtractor internal constructor(private val provider: ShawaredService, handler: ListLinkHandler, private val feed: ShawaredFeed) :
    KioskExtractor<StreamInfoItem>(provider, handler, feed.name) {
    private lateinit var catalog: Catalog
    private var items = emptyList<StreamInfoItem>()
    override fun getName() = if (feed.key == "recent") "أحدث القصائد" else feed.name
    override fun onFetchPage(downloader: Downloader) {
        catalog = provider.catalog.get(downloader)
        items = catalog.recordings().filter { (p, r) ->
            when (feed.key.substringBefore('/')) {
                "theme" -> p.theme == feed.key.substringAfter('/')
                "reciter" -> r.reciter == feed.key.substringAfter('/')
                else -> true
            }
        }.map { (p, r) -> provider.trackItem(catalog, p, r) }
    }
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return page(items, null, url, catalog.revision) }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); return page(items, page, url, catalog.revision) }
}
class ShawaredSearchExtractor(private val provider: ShawaredService, handler: SearchQueryHandler) : SearchExtractor(provider, handler) {
    private lateinit var catalog: Catalog
    private var items = emptyList<InfoItem>()
    override fun onFetchPage(downloader: Downloader) {
        catalog = provider.catalog.get(downloader)
        items = when (linkHandler.contentFilters.firstOrNull()?.identifier ?: 0) {
            0 -> catalog.poems.filter { matches(catalog.searchText(it), searchString) }.flatMap { p -> p.recordings.map { provider.trackItem(catalog, p, it) } }
            1, 2 -> {
                val kind = if (linkHandler.contentFilters.first().identifier == 1) "reciters" else "poets"
                val people = if (kind == "reciters") catalog.reciters else catalog.poets
                listOf(provider.directories().first { it.url == ShawaredUrls.channelUrl(kind) }) + people.values
                    .filter { matches((listOf(it.name) + it.names).joinToString(" "), searchString) }.map { provider.personItem(catalog, kind, it) }
            }
            else -> throw ParsingException("Unsupported Shawared search mode")
        }
    }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return page(items, null, url, catalog.revision) }
    override fun getPageInternal(page: Page): InfoItemsPage<InfoItem> { fetchPage(); return page(items, page, url, catalog.revision) }
}
class ShawaredChannelExtractor(private val provider: ShawaredService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    private lateinit var catalog: Catalog
    private var biography = ""
    override fun onFetchPage(downloader: Downloader) {
        catalog = provider.catalog.get(downloader)
        channelItems(provider, catalog, id)
        if ('/' in id) {
            val bundle = provider.catalog.bundle(id.substringBefore('/'), id.substringAfter('/'), downloader)
            biography = bundle.getObject("person").getString("bio", "")
        }
    }
    override fun getName(): String = if ('/' !in id) "Shawared — ${if (id == "poets") "الشعراء" else "الملقون"}" else
        (if (id.startsWith("poets/")) catalog.poets else catalog.reciters).getValue(id.substringAfter('/')).name
    override fun getAvatarUrl() = ""
    override fun getDescription() = if ('/' !in id) "Browse Shawared $id. Follow and pin this directory as a Channel home tab." else biography
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = listOf(provider.channelTabLHFactory.fromQuery(id, listOf(FilterItem(-1, channelTab(id))), emptyList()))
}
class ShawaredChannelTabExtractor(private val provider: ShawaredService, handler: ListLinkHandler) : ChannelTabExtractor(provider, handler) {
    private lateinit var catalog: Catalog
    private var items = emptyList<InfoItem>()
    override fun onFetchPage(downloader: Downloader) {
        if (tab != channelTab(id)) throw ParsingException("Unsupported Shawared channel tab")
        catalog = provider.catalog.get(downloader)
        items = channelItems(provider, catalog, id)
    }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return page(items, null, url, catalog.revision) }
    override fun getPage(page: Page): InfoItemsPage<InfoItem> { fetchPage(); return page(items, page, url, catalog.revision) }
}
