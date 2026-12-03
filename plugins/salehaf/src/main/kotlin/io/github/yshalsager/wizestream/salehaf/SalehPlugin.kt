/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.salehaf

import io.github.yshalsager.wizestream.shared.ArabicKioskList
import java.net.URI
import java.net.URLEncoder
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.kiosk.KioskExtractor
import org.schabi.newpipe.extractor.linkhandler.*
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.search.filter.Filter
import org.schabi.newpipe.extractor.search.filter.FilterGroup
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.*

class SalehPlugin : WizeStreamPlugin {
    override fun createService(serviceId: Int, context: WizeStreamPluginContext): StreamingService = SalehService(serviceId)
}

private val filters = arrayOf(FilterItem(0, "جميع الأقسام")) + sections.values.mapIndexed { i, label -> FilterItem(i + 1, label) }
private fun selected(id: Int) = when (id) {
    0 -> null
    else -> sections.keys.elementAtOrNull(id - 1) ?: invalid("search filter")
}

internal class SalehService(id: Int) : StreamingService(id, NAME, listOf(ServiceInfo.MediaCapability.AUDIO)) {
    internal val site = SalehSite()
    override fun getBaseUrl() = BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = audioUrl(url) != null
        override fun getId(url: String) = audioUrl(url) ?: invalid("audio URL")
        override fun getUrl(id: String) = getId(id)
    }
    override fun getSearchQHFactory(): SearchQueryHandlerFactory = object : SearchQueryHandlerFactory() {
        override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
            "$BASE/ar?audio=${URLEncoder.encode(query, "UTF-8")}&section=${contentFilter.orEmpty().firstOrNull()?.identifier ?: 0}"
        override fun getAvailableContentFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(0, "القسم", true, filters))).build()
        override fun getFilterItem(filterId: Int): FilterItem? = filters.getOrNull(filterId)
    }
    override fun getSearchExtractor(handler: SearchQueryHandler) = SalehSearch(this, handler)
    override fun getStreamExtractor(handler: LinkHandler) = SalehStream(this, handler)
    override fun getChannelLHFactory() = null
    override fun getChannelTabLHFactory() = null
    override fun getPlaylistLHFactory() = null
    override fun getChannelExtractor(handler: ListLinkHandler) = invalid("channel")
    override fun getChannelTabExtractor(handler: ListLinkHandler) = invalid("channel tab")
    override fun getPlaylistExtractor(handler: ListLinkHandler) = invalid("playlist")
    override fun getCommentsLHFactory() = null
    override fun getCommentsExtractor(handler: ListLinkHandler) = invalid("comments")
    override fun getSubscriptionExtractor() = null
    override fun getSuggestionExtractor() = null
    override fun getKioskList() = ArabicKioskList(this, sections).apply {
        sections.keys.forEach { section ->
            val handler = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(url: String) = url == sectionUrl(section)
                override fun getId(url: String) = if (onAcceptUrl(url)) section else invalid("feed URL")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
                    if (id == section) sectionUrl(section) else invalid("feed ID")
            }
            addKioskEntry({ _, _, _ -> SalehFeed(this@SalehService, handler.fromId(section)) }, handler, section)
        }
        setDefaultKiosk("mohadrat")
    }
}

private fun card(serviceId: Int, audio: Audio) = StreamInfoItem(serviceId, audio.url, audio.title, StreamType.AUDIO_STREAM).apply {
    uploaderName = NAME
    duration = -1
}

private fun offset(owner: String, cursor: Page?, max: Int): Int {
    if (cursor == null) return 0
    val prefix = "$owner#page="
    val value = cursor.url.orEmpty()
    if (!value.startsWith(prefix)) invalid("continuation owner")
    return value.removePrefix(prefix).toIntOrNull()?.takeIf { it in 1..max } ?: invalid("continuation")
}

internal class SalehFeed(private val provider: SalehService, handler: ListLinkHandler) : KioskExtractor<StreamInfoItem>(provider, handler, handler.id) {
    override fun onFetchPage(downloader: Downloader) { provider.site.page(id, 0, downloader) }
    override fun getName() = sections.getValue(id)
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return load(null) }
    override fun getPage(page: Page) = load(page)
    private fun load(cursor: Page?): InfoItemsPage<StreamInfoItem> {
        val page = provider.site.page(id, offset(url, cursor, 9999), downloader)
        return InfoItemsPage(page.tracks.map { card(serviceId, it) }, page.next?.let { Page("$url#page=$it") }, emptyList())
    }
}

internal class SalehSearch(private val provider: SalehService, handler: SearchQueryHandler) : SearchExtractor(provider, handler) {
    private fun load(downloader: Downloader): List<Audio> {
        val section = selected(linkHandler.contentFilters.orEmpty().firstOrNull()?.identifier ?: 0)
        val terms = normalize(searchString.trim()).split(Regex("\\s+")).filter(String::isNotBlank)
        return provider.site.catalog(section, downloader).filter { audio -> normalize(audio.title).let { title -> terms.all { it in title } } }
    }
    private var initial = emptyList<Audio>()
    override fun onFetchPage(downloader: Downloader) { initial = load(downloader) }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return page(initial, 0) }
    override fun getPageInternal(page: Page): InfoItemsPage<InfoItem> {
        val start = offset(url, page, Int.MAX_VALUE - 25)
        if (start % 25 != 0) invalid("search continuation")
        return page(load(downloader), start)
    }
    private fun page(items: List<Audio>, start: Int): InfoItemsPage<InfoItem> {
        val end = start + 25
        return InfoItemsPage(items.drop(start).take(25).map { card(serviceId, it) },
            if (end < items.size) Page("$url#page=$end") else null, emptyList())
    }
}

internal class SalehStream(private val provider: SalehService, handler: LinkHandler) : StreamExtractor(provider, handler) {
    private lateinit var source: String
    private var audio: Audio? = null
    override fun onFetchPage(downloader: Downloader) {
        source = audioUrl(id) ?: invalid("audio URL")
        audio = provider.site.cachedAudio(source)
    }
    override fun getName() = audio?.title ?: URI(source).path.substringAfterLast('/').dropLast(4)
    override fun getUploaderName() = NAME
    override fun getUploaderUrl() = BASE
    override fun getLength() = -1L
    override fun getDescription() = Description(audio?.let { sections.getValue(it.section) }.orEmpty(), Description.PLAIN_TEXT)
    override fun getStreamType() = StreamType.AUDIO_STREAM
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder().setId("mp3")
        .setContent(source, true).setMediaFormat(MediaFormat.MP3).build())
    override fun getVideoStreams(): List<VideoStream> = emptyList()
    override fun getVideoOnlyStreams(): List<VideoStream> = emptyList()
}
