/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shkhudheir

import io.github.yshalsager.wizestream.shared.ArabicKioskList
import java.net.URLEncoder
import org.schabi.newpipe.extractor.*
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.kiosk.KioskExtractor
import org.schabi.newpipe.extractor.linkhandler.*
import org.schabi.newpipe.extractor.playlist.PlaylistExtractor
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.search.filter.Filter
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.*

class KhudheirPlugin : WizeStreamPlugin {
    override fun createService(serviceId: Int, context: WizeStreamPluginContext): StreamingService = KhudheirService(serviceId)
}

private const val BROWSE = "تصفح السلاسل"
internal val feeds = linkedMapOf(
    "lessons" to Entry(FEATURED, LABEL),
    "muwafaqat" to Entry(MUWAFAQAT, "التعليق على الموافقات"),
    "muqizah" to Entry("series/1244069620", "الموقظة في علم مصطلح الحديث"),
)

internal class KhudheirService(id: Int) : StreamingService(id, NAME, listOf(ServiceInfo.MediaCapability.AUDIO)) {
    override fun getBaseUrl() = BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = key(url)?.startsWith("series/") == false
        override fun getId(url: String) = key(url)?.takeUnless { it.startsWith("series/") } ?: invalid("recording URL")
        override fun getUrl(id: String) = url(id).also { getId(it) }
    }
    override fun getPlaylistLHFactory() = object : ListLinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = key(url)?.startsWith("series/") == true
        override fun getId(url: String) = key(url)?.takeIf { it.startsWith("series/") } ?: invalid("series URL")
        override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = url(id).also { getId(it) }
    }
    override fun getSearchQHFactory(): SearchQueryHandlerFactory = object : SearchQueryHandlerFactory() {
        override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
            "$DIRECTORY?q=${URLEncoder.encode(query, "UTF-8")}"
        override fun getAvailableContentFilter(): Filter = Filter.Builder(emptyArray()).build()
    }
    override fun getSearchExtractor(handler: SearchQueryHandler) = SeriesSearch(this, handler)
    override fun getPlaylistExtractor(handler: ListLinkHandler) = LessonPlaylist(this, handler)
    override fun getStreamExtractor(handler: LinkHandler) = LessonStream(this, handler)
    override fun getChannelLHFactory() = DirectoryHandler(false)
    override fun getChannelTabLHFactory() = DirectoryHandler(true)
    override fun getChannelExtractor(handler: ListLinkHandler) = SeriesDirectory(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = DirectoryTab(this, handler)
    override fun getCommentsLHFactory() = null
    override fun getCommentsExtractor(handler: ListLinkHandler) = invalid("comments")
    override fun getSubscriptionExtractor() = null
    override fun getSuggestionExtractor() = null
    override fun getKioskList() = ArabicKioskList(this, feeds.mapValues { it.value.title }).apply {
        for ((key, series) in feeds) {
            val feed = "${url(series.id)}?feed=$key"
            val handler = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(url: String) = url == feed
                override fun getId(url: String) = if (onAcceptUrl(url)) key else invalid("feed URL")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
                    if (id == key) feed else invalid("feed ID")
            }
            addKioskEntry({ _, _, _ -> LessonFeed(this@KhudheirService, handler.fromId(key), series) }, handler, key)
        }
        setDefaultKiosk("lessons")
    }
}

private fun playlistItem(service: Int, entry: Entry) = PlaylistInfoItem(service, url(entry.id), entry.title).apply { streamCount = -1 }
private fun recordings(service: Int, owner: String, series: Series) = InfoItemsPage(series.tracks.map { entry ->
    StreamInfoItem(service, url(entry.id), entry.title, StreamType.AUDIO_STREAM).apply { uploaderName = NAME; duration = -1 }
}, series.next?.let { Page("$owner#page=$it") }, emptyList())

internal class LessonFeed(service: KhudheirService, handler: ListLinkHandler, private val series: Entry) : KioskExtractor<StreamInfoItem>(service, handler, handler.id) {
    private lateinit var first: Series
    override fun getName() = series.title
    override fun onFetchPage(downloader: Downloader) { first = Site.series(series.id, 0, downloader) }
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return recordings(serviceId, url, first) }
    override fun getPage(page: Page) = recordings(serviceId, url, Site.series(series.id, offset(url, page), downloader))
}

internal class LessonPlaylist(service: KhudheirService, handler: ListLinkHandler) : PlaylistExtractor(service, handler) {
    private lateinit var first: Series
    override fun onFetchPage(downloader: Downloader) { first = Site.series(id, 0, downloader) }
    override fun getName() = first.title
    override fun getUploaderName() = NAME
    override fun getUploaderUrl() = ""
    override fun getUploaderAvatarUrl() = ""
    override fun getThumbnailUrl() = ""
    override fun isUploaderVerified() = false
    override fun getStreamCount() = if (first.next == null) first.tracks.size.toLong() else -1L
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return recordings(serviceId, url, first) }
    override fun getPage(page: Page) = recordings(serviceId, url, Site.series(id, offset(url, page), downloader))
}

internal class SeriesSearch(service: KhudheirService, handler: SearchQueryHandler) : SearchExtractor(service, handler) {
    private lateinit var first: List<Entry>
    private fun load(d: Downloader): List<Entry> {
        val terms = normalize(searchString.trim()).split(Regex("\\s+")).filter(String::isNotBlank)
        return Site.directory(d).filter { entry -> normalize(entry.title).let { title -> terms.all { it in title } } }
    }
    override fun onFetchPage(downloader: Downloader) { first = load(downloader) }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> {
        assertPageFetched()
        val firstPage = seriesPage(serviceId, url, first, null)
        return if (searchString.isBlank()) InfoItemsPage(listOf(directoryItem(serviceId)) + firstPage.items, firstPage.nextPage, emptyList()) else firstPage
    }
    override fun getPageInternal(page: Page) = seriesPage(serviceId, url, load(downloader), page)
}

private fun seriesPage(service: Int, owner: String, entries: List<Entry>, cursor: Page?): InfoItemsPage<InfoItem> {
    val start = offset(owner, cursor)
    if (start % 24 != 0) invalid("directory continuation")
    return InfoItemsPage(entries.drop(start).take(24).map { playlistItem(service, it) },
        (start + 24).takeIf { it < entries.size }?.let { Page("$owner#page=$it") }, emptyList())
}

private fun directoryItem(service: Int) = ChannelInfoItem(service, DIRECTORY, BROWSE).apply {
    subscriberCount = -1
    streamCount = -1
}

internal class DirectoryHandler(private val forTab: Boolean) : ListLinkHandlerFactory() {
    private val tabUrl = "$DIRECTORY#${ChannelTabs.PLAYLISTS}"
    private val filters = if (forTab) listOf(FilterItem(-1, ChannelTabs.PLAYLISTS)) else emptyList()
    override fun onAcceptUrl(url: String) = url == DIRECTORY || (forTab && url == tabUrl)
    override fun getId(url: String) = if (onAcceptUrl(url)) "directory" else invalid("directory URL")
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
        if (id != "directory" || contentFilter.orEmpty().any { !forTab || it.name != ChannelTabs.PLAYLISTS }) invalid("directory tab")
        return if (forTab) tabUrl else DIRECTORY
    }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler =
        ListLinkHandler(url, if (forTab) tabUrl else DIRECTORY, getId(url), filters, emptyList())
}

internal class SeriesDirectory(private val provider: KhudheirService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    override fun onFetchPage(downloader: Downloader) = Unit
    override fun getName() = BROWSE
    override fun getDescription() = "السلاسل العلمية للشيخ $NAME"
    override fun getAvatarUrl() = ""
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = listOf(provider.channelTabLHFactory.fromQuery(id, listOf(FilterItem(-1, ChannelTabs.PLAYLISTS)), emptyList()))
}

internal class DirectoryTab(service: KhudheirService, handler: ListLinkHandler) : ChannelTabExtractor(service, handler) {
    private lateinit var entries: List<Entry>
    override fun onFetchPage(downloader: Downloader) { entries = Site.directory(downloader) }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return seriesPage(serviceId, url, entries, null) }
    override fun getPage(page: Page) = seriesPage(serviceId, url, Site.directory(downloader), page)
}

internal class LessonStream(service: KhudheirService, handler: LinkHandler) : StreamExtractor(service, handler) {
    private lateinit var recording: Recording
    override fun onFetchPage(downloader: Downloader) { recording = Site.recording(id, downloader) }
    override fun getName() = recording.title
    override fun getUploaderName() = NAME
    override fun getUploaderUrl() = ""
    override fun getLength() = -1L
    override fun getStreamType() = StreamType.AUDIO_STREAM
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder().setId("mp3")
        .setContent(recording.audio, true).setMediaFormat(MediaFormat.MP3).build())
    override fun getVideoStreams(): List<VideoStream> = emptyList()
    override fun getVideoOnlyStreams(): List<VideoStream> = emptyList()
    override fun getRelatedItems() = MultiInfoItemsCollector(serviceId).apply {
        addAll(listOfNotNull(recording.series?.let { playlistItem(serviceId, it) }, directoryItem(serviceId)))
    }
}
