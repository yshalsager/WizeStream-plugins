/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.alukah

import io.github.yshalsager.wizestream.shared.ArabicKioskList
import org.schabi.newpipe.extractor.*
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.channel.*
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.kiosk.KioskExtractor
import org.schabi.newpipe.extractor.linkhandler.*
import org.schabi.newpipe.extractor.playlist.*
import org.schabi.newpipe.extractor.plugin.*
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.search.filter.Filter
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.*

class AlukahPlugin : WizeStreamPlugin {
    override fun createService(serviceId: Int, context: WizeStreamPluginContext): StreamingService = AlukahService(serviceId)
}

private fun trackId(url: String): String? {
    val candidate = uri(url) ?: return null
    val file = Regex("track=([1-9][0-9]{0,9})").matchEntire(candidate.rawFragment.orEmpty())?.groupValues?.get(1) ?: return null
    return bookId(url.substringBefore('#'))?.let { "$it/$file" }
}
private fun trackUrl(id: String) = "${bookUrl(id.substringBeforeLast('/'))}#track=${id.substringAfterLast('/')}".also {
    if (trackId(it) != id) invalid("track ID")
}

internal class AlukahService(id: Int) : StreamingService(id, NAME, listOf(ServiceInfo.MediaCapability.AUDIO)) {
    override fun getBaseUrl() = BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = trackId(url) != null
        override fun getId(url: String) = trackId(url) ?: invalid("track URL")
        override fun getUrl(id: String) = trackUrl(id)
    }
    override fun getPlaylistLHFactory() = object : ListLinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = bookId(url) != null
        override fun getId(url: String) = bookId(url) ?: invalid("book URL")
        override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = bookUrl(id)
    }
    override fun getChannelLHFactory() = CategoryHandler(false)
    override fun getChannelTabLHFactory() = CategoryHandler(true)
    override fun getChannelExtractor(handler: ListLinkHandler) = AlukahCategory(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = AlukahCategoryTab(this, handler)
    override fun getPlaylistExtractor(handler: ListLinkHandler) = AlukahPlaylist(this, handler)
    override fun getStreamExtractor(handler: LinkHandler) = AlukahTrack(this, handler)
    override fun getSearchQHFactory(): SearchQueryHandlerFactory = object : SearchQueryHandlerFactory() {
        override fun getAvailableContentFilter(): Filter = Filter.Builder(emptyArray()).build()
        override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
            "$BASE/audio_books/?q=${java.net.URLEncoder.encode(query, "UTF-8")}"
    }
    override fun getSearchExtractor(handler: SearchQueryHandler) = object : SearchExtractor(this, handler) {
        override fun onFetchPage(downloader: Downloader) = Unit
        override fun getInitialPageInternal(): InfoItemsPage<InfoItem> =
            InfoItemsPage(categoryItems(serviceId).filter { it.name.contains(searchString.trim()) }.toList<InfoItem>(), null, emptyList())
        override fun getPageInternal(page: Page): InfoItemsPage<InfoItem> = invalid("search continuation")
    }
    override fun getSuggestionExtractor() = null
    override fun getCommentsLHFactory() = null
    override fun getCommentsExtractor(handler: ListLinkHandler) = invalid("comments")
    override fun getSubscriptionExtractor() = null
    override fun getKioskList() = ArabicKioskList(this, mapOf("book" to FEATURED_NAME)).apply {
        val feed = "${bookUrl(FEATURED)}?feed=book"
        val handler = object : ListLinkHandlerFactory() {
            override fun onAcceptUrl(url: String) = url == feed
            override fun getId(url: String) = if (onAcceptUrl(url)) "book" else invalid("feed URL")
            override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
                if (id == "book") feed else invalid("feed ID")
        }
        addKioskEntry({ _, _, _ -> AlukahFeed(this@AlukahService, handler.fromId("book")) }, handler, "book")
        setDefaultKiosk("book")
    }
}

private fun tracks(service: Int, id: String, book: Book) = InfoItemsPage(book.tracks.map { track ->
    StreamInfoItem(service, trackUrl("$id/${track.id}"), track.title, StreamType.AUDIO_STREAM).apply { uploaderName = NAME; duration = -1 }
}, null, emptyList())

internal class AlukahFeed(service: AlukahService, handler: ListLinkHandler) : KioskExtractor<StreamInfoItem>(service, handler, handler.id) {
    private lateinit var book: Book
    override fun getName() = FEATURED_NAME
    override fun onFetchPage(downloader: Downloader) { book = parseBook(html(bookUrl(FEATURED), downloader)) }
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return tracks(serviceId, FEATURED, book) }
    override fun getPage(page: Page) = invalid("feed continuation")
}

internal class AlukahPlaylist(service: AlukahService, handler: ListLinkHandler) : PlaylistExtractor(service, handler) {
    private lateinit var book: Book
    override fun onFetchPage(downloader: Downloader) { book = parseBook(html(bookUrl(id), downloader)) }
    override fun getName() = book.title
    override fun getUploaderName() = NAME
    override fun getUploaderUrl() = ""
    override fun getUploaderAvatarUrl() = ""
    override fun getThumbnailUrl() = ""
    override fun isUploaderVerified() = false
    override fun getStreamCount() = book.tracks.size.toLong()
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return tracks(serviceId, id, book) }
    override fun getPage(page: Page) = invalid("playlist continuation")
}

internal class AlukahTrack(service: AlukahService, handler: LinkHandler) : StreamExtractor(service, handler) {
    private val bookId = id.substringBeforeLast('/')
    private lateinit var book: Book
    private lateinit var track: Track
    override fun onFetchPage(downloader: Downloader) {
        book = parseBook(html(bookUrl(bookId), downloader))
        track = book.tracks.firstOrNull { it.id == id.substringAfterLast('/') } ?: invalid("missing track")
    }
    override fun getName() = track.title
    override fun getUploaderName() = NAME
    override fun getUploaderUrl() = ""
    override fun getLength() = -1L
    override fun getStreamType() = StreamType.AUDIO_STREAM
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder().setId("mp3")
        .setContent(track.media, true).setMediaFormat(MediaFormat.MP3).build())
    override fun getVideoStreams(): List<VideoStream> = emptyList()
    override fun getVideoOnlyStreams(): List<VideoStream> = emptyList()
    override fun getRelatedItems() = MultiInfoItemsCollector(serviceId).apply {
        addAll(listOf(PlaylistInfoItem(serviceId, bookUrl(bookId), book.title).apply { streamCount = book.tracks.size.toLong() }))
        addAll(categoryItems(serviceId))
    }
}

private fun categoryItems(service: Int) = categories.map { (id, name) ->
    ChannelInfoItem(service, categoryUrl(id), name).apply { streamCount = -1; subscriberCount = -1 }
}

internal class CategoryHandler(private val forTab: Boolean) : ListLinkHandlerFactory() {
    private val filters = if (forTab) listOf(FilterItem(-1, ChannelTabs.PLAYLISTS)) else emptyList()
    private fun category(url: String) = categories.keys.firstOrNull {
        url == categoryUrl(it) || (forTab && url == "${categoryUrl(it)}#${ChannelTabs.PLAYLISTS}")
    }
    override fun onAcceptUrl(url: String) = category(url) != null
    override fun getId(url: String) = category(url) ?: invalid("category URL")
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
        categoryUrl(id) + if (forTab) "#${ChannelTabs.PLAYLISTS}" else ""
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        val id = getId(url)
        return ListLinkHandler(url, getUrl(id, filters, emptyList()), id, filters, emptyList())
    }
}

internal class AlukahCategory(private val provider: AlukahService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    override fun onFetchPage(downloader: Downloader) = Unit
    override fun getName() = categories.getValue(id)
    override fun getDescription() = "الكتب الناطقة — $NAME"
    override fun getAvatarUrl() = ""
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = listOf(provider.channelTabLHFactory.fromQuery(id, listOf(FilterItem(-1, ChannelTabs.PLAYLISTS)), emptyList()))
}

internal class AlukahCategoryTab(service: AlukahService, handler: ListLinkHandler) : ChannelTabExtractor(service, handler) {
    private lateinit var first: InfoItemsPage<InfoItem>
    override fun onFetchPage(downloader: Downloader) { first = load(1, downloader) }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return first }
    override fun getPage(page: Page): InfoItemsPage<InfoItem> {
        val prefix = "$url#page="
        val raw = page.url.orEmpty()
        if (!raw.startsWith(prefix)) invalid("category continuation owner")
        val index = raw.removePrefix(prefix).toIntOrNull()?.takeIf { it in 2..9999 } ?: invalid("category continuation")
        return load(index, downloader)
    }
    private fun load(index: Int, d: Downloader): InfoItemsPage<InfoItem> {
        val page = parseListing(html(categoryUrl(id) + if (index == 1) "" else "Page/$index/", d), id, index)
        return InfoItemsPage(page.books.map { (book, title) -> PlaylistInfoItem(serviceId, bookUrl(book), title).apply { streamCount = -1 } },
            page.next?.let { Page("$url#page=$it") }, emptyList())
    }
}
