/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranicaudio

import io.github.yshalsager.wizestream.shared.surahName

import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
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

internal fun List<Qari>.qari(id: String): Qari = firstOrNull { it.id.toString() == id }
    ?: throw ContentNotAvailableException("QuranicAudio reciter not found")

internal fun trackItem(provider: QuranicAudioService, qari: Qari, surah: Int, files: Map<Int, Long>? = provider.files.cached(qari.id)): StreamInfoItem? {
    if (files != null && surah !in files) return null
    return StreamInfoItem(
        provider.serviceId, QuranicAudioUrls.Track(qari.id, null, surah).url, "${surahName(surah)} — ${qari.displayName}", StreamType.AUDIO_STREAM
    ).apply {
        uploaderName = qari.displayName
        uploaderUrl = QuranicAudioUrls.channelUrl(qari.id.toString())
        uploaderAvatarUrl = QuranicAudioUrls.ICON
        thumbnailUrl = QuranicAudioUrls.ICON
        duration = files?.get(surah) ?: -1L
    }
}

internal fun listedTracks(provider: QuranicAudioService, qari: Qari, downloader: Downloader): List<StreamInfoItem> {
    val files = provider.files.load(qari, downloader) ?: throw ExtractionException("QuranicAudio track list unavailable; please try again")
    return files.keys.mapNotNull { trackItem(provider, qari, it, files) }
}

internal fun playlistItem(provider: QuranicAudioService, qari: Qari) = PlaylistInfoItem(provider.serviceId, QuranicAudioUrls.playlistUrl(qari.id.toString()), qari.displayName).apply {
    uploaderName = qari.displayName
    uploaderUrl = QuranicAudioUrls.channelUrl(qari.id.toString())
    thumbnailUrl = QuranicAudioUrls.ICON
    streamCount = provider.files.cached(qari.id)?.size?.toLong() ?: -1L
}

internal fun <T : InfoItem> itemPage(items: List<T?>, page: Page?, owner: String): InfoItemsPage<T> {
    val prefix = "$owner#offset="
    val offset = if (page == null) 0 else {
        if (!page.url.orEmpty().startsWith(prefix)) throw ParsingException("Invalid QuranicAudio continuation URL")
        page.url.removePrefix(prefix).toIntOrNull()?.takeIf { it > 0 && it <= items.size }
            ?: throw ParsingException("Invalid QuranicAudio continuation offset")
    }
    val result = mutableListOf<T>()
    var end = offset
    // Cursors count catalog candidates, including cached-missing files, so metadata updates cannot shift them.
    while (end < items.size && result.size < 24) items[end++]?.let(result::add)
    return InfoItemsPage(result, if (end < items.size) Page("$prefix$end") else null, emptyList())
}

class QuranicAudioSearchExtractor(private val provider: QuranicAudioService, handler: SearchQueryHandler) : SearchExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader): InfoItemsPage<InfoItem> {
        val all = provider.catalog.get(d)
        val query = normalize(searchString)
        val filters = linkHandler.sortFilter.orEmpty().map { it.identifier }
        val section = filters.firstOrNull { it in 101..104 }?.minus(100)
        val qariId = filters.firstOrNull { it > 10000 }?.minus(10000)
        val surah = filters.firstOrNull { it in 1001..1114 }?.minus(1000)
        val matches = (1..114).filter { normalize("${surahName(it)} Surah $it ($it)").contains(query) }
        val qaris = all.filter {
            (section == null || it.section == section) && (qariId == null || it.id == qariId) &&
                (query.isBlank() || matches.isNotEmpty() || it.matches(query))
        }
        val items = when (linkHandler.contentFilters.firstOrNull()?.identifier ?: 0) {
            0 -> {
                val selected = surah?.let(::listOf) ?: matches.takeIf { query.isNotBlank() && it.isNotEmpty() }
                val p = provider.recordingPage(url, qaris, page, d, selected ?: (1..114).toList(), selected ?: listOf(1))
                return InfoItemsPage(p.items.toList<InfoItem>(), p.nextPage, p.errors)
            }
            1 -> qaris.map { qari -> ChannelInfoItem(serviceId, QuranicAudioUrls.channelUrl(qari.id.toString()), qari.displayName).apply {
                thumbnailUrl = QuranicAudioUrls.ICON
                description = qari.sectionName
                subscriberCount = -1
                streamCount = provider.files.cached(qari.id)?.size?.toLong() ?: -1L
            } }
            2 -> qaris.map { playlistItem(provider, it) }
            else -> throw ParsingException("Unsupported QuranicAudio search mode")
        }
        return itemPage(items, page, url)
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPageInternal(page: Page): InfoItemsPage<InfoItem> = load(page, downloader)
}

class QuranicAudioKioskExtractor(
    private val provider: QuranicAudioService, handler: ListLinkHandler, kiosk: String, private val section: Int?
) : KioskExtractor<StreamInfoItem>(provider, handler, kiosk) {
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    override fun getName() = KIOSK_LABELS[id] ?: id
    private fun load(page: Page?, d: Downloader) = provider.recordingPage(url, provider.catalog.get(d).filter { section == null || it.section == section }, page, d)
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> = load(page, downloader)
}

class QuranicAudioChannelExtractor(private val provider: QuranicAudioService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    private var qaris = emptyList<Qari>()
    private var items = emptyList<StreamInfoItem?>()
    private val root get() = id == "root"
    override fun onFetchPage(downloader: Downloader) {
        qaris = provider.catalog.get(downloader)
        items = if (root) emptyList() else listedTracks(provider, qaris.qari(id), downloader)
    }
    override fun getName() = if (root) "QuranicAudio" else qaris.qari(id).displayName
    override fun getAvatarUrl() = QuranicAudioUrls.ICON
    override fun getDescription() = if (root) "تلاوات القرآن الكريم بالسور الكاملة." else "${qaris.qari(id).displayName}\n${qaris.qari(id).sectionName}"
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs(): List<ListLinkHandler> = listOf(ChannelTabs.TRACKS, ChannelTabs.PLAYLISTS).map {
        provider.channelTabLHFactory.fromQuery(id, listOf(FilterItem(-1, it)), emptyList())
    }
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return if (root) provider.recordingPage(url, qaris, null, downloader) else itemPage(items, null, url) }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> {
        if (root) return provider.recordingPage(url, provider.catalog.get(downloader), page, downloader)
        fetchPage(); return itemPage(items, page, url)
    }
}

class QuranicAudioChannelTabExtractor(private val provider: QuranicAudioService, handler: ListLinkHandler) : ChannelTabExtractor(provider, handler) {
    private var items = emptyList<InfoItem?>()
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    private val library get() = id == "root" && tab == ChannelTabs.TRACKS
    override fun onFetchPage(downloader: Downloader) {
        val all = provider.catalog.get(downloader)
        if (library) { initial = libraryPage(null, downloader); return }
        val qaris = if (id == "root") all else listOf(all.qari(id))
        items = when (tab) {
            ChannelTabs.TRACKS -> listedTracks(provider, qaris.single(), downloader)
            ChannelTabs.PLAYLISTS -> qaris.map { playlistItem(provider, it) }
            else -> throw ParsingException("Unsupported QuranicAudio channel tab")
        }
    }
    private fun libraryPage(page: Page?, d: Downloader): InfoItemsPage<InfoItem> {
        val p = provider.recordingPage(url, provider.catalog.get(d), page, d)
        return InfoItemsPage(p.items.toList<InfoItem>(), p.nextPage, p.errors)
    }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return if (library) initial else itemPage(items, null, url) }
    override fun getPage(page: Page): InfoItemsPage<InfoItem> {
        if (library) return libraryPage(page, downloader)
        fetchPage(); return itemPage(items, page, url)
    }
}

class QuranicAudioPlaylistExtractor(private val provider: QuranicAudioService, handler: ListLinkHandler) : PlaylistExtractor(provider, handler) {
    private lateinit var qari: Qari
    private var items = emptyList<StreamInfoItem>()
    override fun onFetchPage(downloader: Downloader) {
        qari = provider.catalog.get(downloader).qari(id)
        items = listedTracks(provider, qari, downloader)
    }
    override fun getName() = qari.displayName
    override fun getUploaderName() = qari.displayName
    override fun getUploaderUrl() = QuranicAudioUrls.channelUrl(qari.id.toString())
    override fun getUploaderAvatarUrl() = QuranicAudioUrls.ICON
    override fun getThumbnailUrl() = QuranicAudioUrls.ICON
    override fun isUploaderVerified() = false
    override fun getStreamCount() = items.size.toLong()
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return itemPage(items, null, url) }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); return itemPage(items, page, url) }
}
