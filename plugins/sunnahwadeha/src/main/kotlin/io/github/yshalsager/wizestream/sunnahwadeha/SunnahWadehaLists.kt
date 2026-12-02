/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.sunnahwadeha

import com.grack.nanojson.JsonObject
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor
import org.schabi.newpipe.extractor.downloader.Downloader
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

internal fun SunnahWadehaService.lessonItem(row: JsonObject): StreamInfoItem? {
    if (!visibleLesson(row, api.clock()) || audioFormat(row) == null || audioUrl(row) == null) return null
    return StreamInfoItem(serviceId, SunnahWadehaUrls.lessonUrl(row.recordId()), row.title(), StreamType.AUDIO_STREAM).apply {
        uploaderName = "السنة الواضحة"
        uploaderUrl = SunnahWadehaUrls.BASE
        thumbnailUrl = image(row)
        duration = -1
        viewCount = -1
    }
}
internal fun SunnahWadehaService.seriesItem(row: JsonObject): PlaylistInfoItem? = if (!publicSeries(row)) null else
    PlaylistInfoItem(serviceId, SunnahWadehaUrls.seriesUrl(row.recordId()), row.title()).apply {
        uploaderName = "السنة الواضحة"
        uploaderUrl = SunnahWadehaUrls.BASE
        thumbnailUrl = image(row)
        streamCount = -1
    }
internal fun SunnahWadehaService.directory() = ChannelInfoItem(serviceId, "${SunnahWadehaUrls.BASE}/series", "تصفح شروح الكتب").apply {
    description = "شروح الكتب في السنة الواضحة. تابع الدليل لإضافته إلى تبويبات الصفحة الرئيسية."
    subscriberCount = -1
    streamCount = -1
}
internal fun SunnahWadehaService.lessons(params: Map<String, String>, downloader: Downloader, owner: String, page: Page? = null, searching: Boolean = false): InfoItemsPage<StreamInfoItem> =
    listed("lessons", params, downloader, owner, page, searching) { row ->
        val series = row["series"] as? JsonObject ?: return@listed null
        if (params["where[series][equals]"]?.let { series.recordId().toString() != it } == true) return@listed null
        val category = params["where[series.category][equals]"]
        val actual = (series["category"] as? JsonObject)?.get("id") ?: series["category"]
        if (category != null && actual?.toString() != category) null else lessonItem(row)
    }
internal fun SunnahWadehaService.series(params: Map<String, String>, downloader: Downloader, owner: String, page: Page? = null, searching: Boolean = false): InfoItemsPage<InfoItem> =
    listed("series", mapOf("sort" to "-updatedAt,-id") + params, downloader, owner, page, searching) { seriesItem(it) }
private fun <T : InfoItem> SunnahWadehaService.listed(
    kind: String, params: Map<String, String>, downloader: Downloader, owner: String, page: Page?, searching: Boolean, item: (JsonObject) -> T?
): InfoItemsPage<T> {
    val prefix = "$owner#page="
    var current = 1
    var at = api.cutoff()
    if (page != null) {
        if (!page.url.orEmpty().startsWith(prefix)) throw ParsingException("Invalid Sunnah Wadeha continuation owner")
        val parts = page.url.removePrefix(prefix).split("&at=")
        if (parts.size != 2) throw ParsingException("Invalid Sunnah Wadeha continuation")
        current = parts[0].toIntOrNull()?.takeIf { it > 1 } ?: invalid("invalid continuation page")
        at = parts[1].toLongOrNull()?.takeIf { it >= 0 && it <= api.clock() } ?: invalid("invalid continuation time")
    }
    // The SDK drops empty search batches after three retries, so do not return an intermediate empty search page.
    // shortcut: cap sparse searches at 100 API pages; raise if the archive grows and this limit is encountered.
    val limit = if (searching) 100 else 5
    repeat(limit) { attempt ->
        val data = api.get(kind, params, current, at, downloader)
        val rows = data.rows.mapNotNull(item)
        val next = data.next?.let { Page("$prefix$it&at=$at") }
        if (rows.isNotEmpty() || next == null) return InfoItemsPage(rows, next, emptyList())
        if (attempt == limit - 1) {
            if (searching) throw ExtractionException("Sunnah Wadeha search has too many unavailable records; narrow the query")
            return InfoItemsPage(rows, next, emptyList())
        }
        current = data.next!!
    }
    error("Unreachable")
}
class SunnahWadehaKioskExtractor(
    private val provider: SunnahWadehaService, handler: ListLinkHandler, name: String, private val category: Int?
) : KioskExtractor<StreamInfoItem>(provider, handler, name) {
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    private val filters get() = category?.let { mapOf("where[series.category][equals]" to it.toString()) }.orEmpty()
    override fun getName() = if (id == "Recent") "أحدث الدروس" else id
    override fun onFetchPage(downloader: Downloader) { initial = provider.lessons(filters, downloader, url) }
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> = provider.lessons(filters, downloader, url, page)
}
class SunnahWadehaSearchExtractor(private val provider: SunnahWadehaService, handler: SearchQueryHandler) : SearchExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    private fun load(page: Page?, downloader: Downloader): InfoItemsPage<InfoItem> {
        val params = if (searchString.isBlank()) emptyMap() else mapOf("where[title][contains]" to searchString)
        return when (linkHandler.contentFilters.firstOrNull()?.identifier ?: 0) {
            0 -> provider.lessons(params, downloader, url, page, searching = true).let { InfoItemsPage<InfoItem>(it.items.toList<InfoItem>(), it.nextPage, it.errors) }
            1 -> provider.series(params, downloader, url, page, searching = true).let { if (page == null) InfoItemsPage(listOf(provider.directory()) + it.items, it.nextPage, it.errors) else it }
            else -> invalid("unsupported search mode")
        }
    }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPageInternal(page: Page): InfoItemsPage<InfoItem> = load(page, downloader)
}
class SunnahWadehaChannelExtractor(private val provider: SunnahWadehaService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    override fun onFetchPage(downloader: Downloader) = Unit
    override fun getName() = if (id == "root") "السنة الواضحة" else "السنة الواضحة — شروح الكتب"
    override fun getDescription() = "الدروس الصوتية وشروح الكتب. تابع الدليل لإضافته إلى تبويبات الصفحة الرئيسية."
    override fun getAvatarUrl() = ""
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = (if (id == "root") listOf(ChannelTabs.TRACKS, ChannelTabs.PLAYLISTS) else listOf(ChannelTabs.PLAYLISTS)).map {
        provider.channelTabLHFactory.fromQuery(id, listOf(FilterItem(-1, it)), emptyList())
    }
}
class SunnahWadehaTabExtractor(private val provider: SunnahWadehaService, handler: ListLinkHandler) : ChannelTabExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    private fun load(page: Page?, downloader: Downloader): InfoItemsPage<InfoItem> = when (tab) {
        ChannelTabs.TRACKS -> provider.lessons(emptyMap(), downloader, url, page).let { InfoItemsPage<InfoItem>(it.items.toList<InfoItem>(), it.nextPage, it.errors) }
        ChannelTabs.PLAYLISTS -> provider.series(emptyMap(), downloader, url, page)
        else -> invalid("unsupported channel tab")
    }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<InfoItem> = load(page, downloader)
}
class SunnahWadehaPlaylistExtractor(private val provider: SunnahWadehaService, handler: ListLinkHandler) : PlaylistExtractor(provider, handler) {
    private lateinit var row: JsonObject
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, downloader: Downloader) = provider.lessons(mapOf("where[series][equals]" to id, "sort" to "order,id"), downloader, url, page)
    override fun onFetchPage(downloader: Downloader) { row = provider.api.detail("series", SunnahWadehaUrls.number(id), downloader); initial = load(null, downloader) }
    override fun getName() = row.title()
    override fun getUploaderName() = "السنة الواضحة"
    override fun getUploaderUrl() = SunnahWadehaUrls.BASE
    override fun getUploaderAvatarUrl() = ""
    override fun getThumbnailUrl() = image(row)
    override fun isUploaderVerified() = false
    override fun getStreamCount() = -1L
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); return load(page, downloader) }
}
