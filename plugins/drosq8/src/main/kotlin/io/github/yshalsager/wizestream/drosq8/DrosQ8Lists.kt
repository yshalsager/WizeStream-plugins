/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.drosq8

import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.kiosk.KioskExtractor
import org.schabi.newpipe.extractor.linkhandler.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.playlist.PlaylistExtractor
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

internal fun folder(service: Int, entry: Entry) = ChannelInfoItem(service, categoryUrl(entry.id), entry.title).apply {
    subscriberCount = -1
    streamCount = -1
}
private fun track(service: Int, entry: Entry) = StreamInfoItem(service, lessonUrl(entry.id), entry.title, StreamType.AUDIO_STREAM).apply {
    uploaderName = NAME
    duration = -1
}
private fun recordings(service: Int, category: CategoryPage, owner: String) = InfoItemsPage(
    category.tracks.map { track(service, it) }, category.next?.let { Page("$owner#page=$it") }, emptyList())

internal class DrosFeed(service: DrosQ8Service, handler: ListLinkHandler) : KioskExtractor<StreamInfoItem>(service, handler, handler.id) {
    private lateinit var initial: CategoryPage
    override fun onFetchPage(downloader: Downloader) { initial = DrosQ8Site.category(FEATURED, 1, downloader) }
    override fun getName() = LESSONS
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return recordings(serviceId, initial, url) }
    override fun getPage(page: Page) = recordings(serviceId, DrosQ8Site.category(FEATURED, pageNumber(url, page), downloader), url)
}

internal class DrosSearch(service: DrosQ8Service, handler: SearchQueryHandler) : SearchExtractor(service, handler) {
    private var results = emptyList<InfoItem>()
    override fun onFetchPage(downloader: Downloader) {
        val query = searchString.trim()
        results = if (query.isEmpty()) listOf(folder(serviceId, Entry(AUDIO_ROOT, DIRECTORY))) else {
            val result = DrosQ8Site.search(query, downloader)
            result.tracks.map { track(serviceId, it) } + result.folders.map { folder(serviceId, it) }
        }
    }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return InfoItemsPage(results, null, emptyList()) }
    override fun getPageInternal(page: Page): InfoItemsPage<InfoItem> = invalid("search continuation")
}

internal class DrosChannel(private val provider: DrosQ8Service, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    private lateinit var initial: CategoryPage
    override fun onFetchPage(downloader: Downloader) { initial = DrosQ8Site.category(id, 1, downloader) }
    override fun getName() = if (id == AUDIO_ROOT) DIRECTORY else initial.title
    override fun getDescription() = NAME
    override fun getAvatarUrl() = ""
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = buildList {
        if (initial.folders.isNotEmpty()) add(ChannelTabs.CHANNELS)
        if (initial.tracks.isNotEmpty() || initial.next != null) {
            add(ChannelTabs.TRACKS)
            add(ChannelTabs.PLAYLISTS)
        }
    }.map { provider.channelTabLHFactory.fromQuery(id, listOf(FilterItem(-1, it)), emptyList()) }
}

internal class DrosTab(service: DrosQ8Service, handler: ListLinkHandler) : ChannelTabExtractor(service, handler) {
    private lateinit var initial: InfoItemsPage<InfoItem>
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page) = load(page, downloader)
    private fun load(page: Page?, d: Downloader): InfoItemsPage<InfoItem> {
        if (page != null && tab != ChannelTabs.TRACKS) invalid("tab continuation")
        val category = DrosQ8Site.category(id, pageNumber(url, page), d)
        return when (tab) {
            ChannelTabs.CHANNELS -> InfoItemsPage(category.folders.map { folder(serviceId, it) }, null, emptyList())
            ChannelTabs.TRACKS -> {
                val result = recordings(serviceId, category, url)
                InfoItemsPage(result.items.toList<InfoItem>(), result.nextPage, emptyList())
            }
            ChannelTabs.PLAYLISTS -> InfoItemsPage(
                if (category.tracks.isEmpty() && category.next == null) emptyList() else
                    listOf(PlaylistInfoItem(serviceId, playlistUrl(id), category.title).apply { streamCount = -1 }), null, emptyList())
            else -> invalid("tab")
        }
    }
}

internal class DrosPlaylist(service: DrosQ8Service, handler: ListLinkHandler) : PlaylistExtractor(service, handler) {
    private lateinit var initial: CategoryPage
    override fun onFetchPage(downloader: Downloader) {
        initial = DrosQ8Site.category(id, 1, downloader)
        if (initial.tracks.isEmpty() && initial.next == null) throw ContentNotAvailableException("لا توجد تسجيلات مباشرة في هذا القسم")
    }
    override fun getName() = initial.title
    override fun getUploaderName() = NAME
    override fun getUploaderUrl() = categoryUrl(id)
    override fun getUploaderAvatarUrl() = ""
    override fun getThumbnailUrl() = ""
    override fun isUploaderVerified() = false
    override fun getStreamCount() = if (initial.next == null) initial.tracks.size.toLong() else -1L
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return recordings(serviceId, initial, url) }
    override fun getPage(page: Page) = recordings(serviceId, DrosQ8Site.category(id, pageNumber(url, page), downloader), url)
}
