/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binothaimeen

import com.grack.nanojson.JsonObject
import java.text.Normalizer
import java.util.Locale
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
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

internal fun BinOthaimeenService.audioItem(row: JsonObject): StreamInfoItem = StreamInfoItem(serviceId, BinOthaimeenUrls.url("audio/${row.requireType("audios").recordId()}"), row.title(), StreamType.AUDIO_STREAM).apply {
    uploaderName = AUTHOR; uploaderUrl = BinOthaimeenUrls.BASE; duration = -1; viewCount = -1
}
internal fun BinOthaimeenService.sectionItem(row: JsonObject) = ChannelInfoItem(serviceId, BinOthaimeenUrls.url("section/${row.requireType("audio_library").recordId()}"), row.title()).apply {
    subscriberCount = -1; streamCount = -1
}
internal fun BinOthaimeenService.playlistItem(row: JsonObject) = PlaylistInfoItem(serviceId, BinOthaimeenUrls.url("playlist/section/${row.requireType("audio_library").recordId()}"), row.title()).apply {
    uploaderName = AUTHOR; uploaderUrl = BinOthaimeenUrls.BASE; streamCount = -1
}
internal fun BinOthaimeenService.directory() = ChannelInfoItem(serviceId, BinOthaimeenUrls.BASE, "تصفح الأقسام").apply {
    subscriberCount = -1; streamCount = -1; description = "تابع الدليل لإضافته إلى تبويبات الصفحة الرئيسية."
}
internal fun tabs(row: JsonObject?): List<String> = if (row == null) listOf(ChannelTabs.CHANNELS, ChannelTabs.TRACKS, ChannelTabs.PLAYLISTS) else buildList {
    if (row.count("children_count") > 0) add(ChannelTabs.CHANNELS)
    if (row.count("many_lessons_count") > 0) add(ChannelTabs.TRACKS)
    if (row.count("children_count") > 0 || row.count("many_lessons_count") > 0) add(ChannelTabs.PLAYLISTS)
}.ifEmpty { listOf(ChannelTabs.CHANNELS) }
internal fun BinOthaimeenService.featured(d: Downloader): List<StreamInfoItem> = LEAVES.values.mapNotNull { id ->
    api.lessons(id, 1, d).rows.firstOrNull { BinOthaimeenUrls.media(it["certificate_url"]) != null }
}.distinctBy { it.recordId() }.map(::audioItem)

internal fun <T : InfoItem> paged(owner: String, cursor: Page?, load: (Int) -> ApiPage, item: (JsonObject) -> T?): InfoItemsPage<T> {
    val prefix = "$owner#page="
    var current = 1
    val seen = linkedSetOf<String>()
    if (cursor != null) {
        if (!cursor.url.orEmpty().startsWith(prefix)) invalid("مؤشر تصفح من قائمة أخرى")
        current = cursor.url.removePrefix(prefix).toIntOrNull()?.takeIf { it in 2..100000 } ?: invalid("مؤشر صفحة غير صالح")
        val ids = cursor.ids ?: invalid("سجل التصفح مفقود")
        if (ids.size > 20000 || ids.any { BinOthaimeenUrls.id(it) != it } || ids.distinct().size != ids.size) invalid("سجل تصفح غير صالح")
        seen.addAll(ids)
    }
    repeat(5) {
        val data = load(current)
        val rows = data.rows.mapNotNull { row -> if (seen.add(row.recordId())) item(row) else null }
        // shortcut: retain up to 20,000 UUIDs; use a server cursor if a direct collection grows beyond this.
        if (seen.size > 20000) throw ExtractionException("القائمة كبيرة جداً؛ يرجى تضييق البحث")
        if (rows.isNotEmpty() || data.next == null) {
            val next = data.next?.let { Page("$prefix$it", null, seen.toList(), emptyMap(), null) }
            return InfoItemsPage(rows, next, emptyList())
        }
        current = data.next
    }
    // The host drops empty search continuations after three retries; never silently lose later unique rows.
    throw ExtractionException("صفحات متكررة أو بلا ملفات مدعومة؛ يرجى تضييق البحث أو إعادة فتح القائمة")
}
private val marks = Regex("[\\u0300-\\u036f\\u064b-\\u065f\\u0670ـ]")
private fun normalize(value: String) = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFKD).replace(marks, "").replace('ى', 'ي').replace('ة', 'ه')
class BinOthaimeenKioskExtractor(private val provider: BinOthaimeenService, handler: ListLinkHandler, name: String, private val section: String) : KioskExtractor<StreamInfoItem>(provider, handler, name) {
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader): InfoItemsPage<StreamInfoItem> {
        if (section == "featured") {
            if (page != null) invalid("المختارات بلا صفحة تالية")
            return InfoItemsPage(provider.featured(d), null, emptyList())
        }
        return paged(url, page, { provider.api.lessons(section, it, d) }) { row -> if (BinOthaimeenUrls.media(row["certificate_url"]) == null) null else provider.audioItem(row) }
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getName() = id
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> = load(page, downloader)
}
class BinOthaimeenSearchExtractor(private val provider: BinOthaimeenService, handler: SearchQueryHandler) : SearchExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader): InfoItemsPage<InfoItem> {
        val mode = linkHandler.contentFilters.firstOrNull()?.identifier ?: 0
        if (mode == 0) {
            if (searchString.isBlank()) {
                if (page != null) invalid("بحث فارغ بلا صفحة تالية")
                return InfoItemsPage(provider.featured(d).toList<InfoItem>(), null, emptyList())
            }
            return paged(url, page, { provider.api.search(searchString, it, d) }) { provider.audioItem(it) as InfoItem }
        }
        if (mode !in 1..2) invalid("نوع بحث غير صالح")
        val q = normalize(searchString)
        val result = paged<InfoItem>(url, page, { provider.api.roots(it, d) }) { row ->
            row.requireType("audio_library")
            if (!normalize(row.title()).contains(q)) null else if (mode == 1) provider.sectionItem(row) else if (row.count("many_lessons_count") > 0) provider.playlistItem(row) else null
        }
        return if (page == null) InfoItemsPage(listOf(provider.directory()) + result.items, result.nextPage, result.errors) else result
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPageInternal(page: Page): InfoItemsPage<InfoItem> = load(page, downloader)
}
class BinOthaimeenChannelExtractor(private val provider: BinOthaimeenService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    private var row: JsonObject? = null
    override fun onFetchPage(downloader: Downloader) { if (id != "root") row = provider.api.section(id.substringAfter('/'), downloader) }
    override fun getName() = row?.title() ?: AUTHOR
    override fun getDescription() = "المكتبة الصوتية الرسمية. تابع الأقسام لإضافتها إلى تبويبات الصفحة الرئيسية."
    override fun getAvatarUrl() = ""
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = tabs(row).map { provider.channelTabLHFactory.fromQuery(id, listOf(FilterItem(-1, it)), emptyList()) }
}
class BinOthaimeenTabExtractor(private val provider: BinOthaimeenService, handler: ListLinkHandler) : ChannelTabExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader): InfoItemsPage<InfoItem> {
        val row = if (id == "root") null else provider.api.section(id.substringAfter('/'), d)
        if (tab !in tabs(row)) invalid("لا يحتوي هذا القسم على التبويب المطلوب")
        if (tab == ChannelTabs.TRACKS && row == null) {
            if (page != null) invalid("المختارات بلا صفحة تالية")
            return InfoItemsPage(provider.featured(d).toList<InfoItem>(), null, emptyList())
        }
        if (tab == ChannelTabs.PLAYLISTS && row != null && row.count("children_count") == 0) {
            if (page != null) invalid("قائمة واحدة بلا صفحة تالية")
            return InfoItemsPage(listOf(provider.playlistItem(row)), null, emptyList())
        }
        return paged(url, page, { n -> when { row == null -> provider.api.roots(n, d); tab == ChannelTabs.TRACKS -> provider.api.lessons(row.recordId(), n, d); else -> provider.api.children(row.recordId(), n, d) } }) { item ->
            when (tab) {
                ChannelTabs.CHANNELS -> provider.sectionItem(item)
                ChannelTabs.PLAYLISTS -> if (item.count("many_lessons_count") > 0) provider.playlistItem(item) else null
                else -> if (BinOthaimeenUrls.media(item["certificate_url"]) != null) provider.audioItem(item) else null
            }
        }
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<InfoItem> = load(page, downloader)
}
class BinOthaimeenPlaylistExtractor(private val provider: BinOthaimeenService, handler: ListLinkHandler) : PlaylistExtractor(provider, handler) {
    private lateinit var row: JsonObject
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader) = paged(url, page, { provider.api.lessons(id.substringAfterLast('/'), it, d) }) { item -> if (BinOthaimeenUrls.media(item["certificate_url"]) != null) provider.audioItem(item) else null }
    override fun onFetchPage(downloader: Downloader) {
        row = provider.api.section(id.substringAfterLast('/'), downloader)
        if (row.count("many_lessons_count") == 0) throw ContentNotAvailableException("هذا القسم مجلد؛ افتحه من دليل الأقسام بدلاً من قائمة تشغيل")
        initial = load(null, downloader)
    }
    override fun getName() = row.title()
    override fun getUploaderName() = AUTHOR
    override fun getUploaderUrl() = BinOthaimeenUrls.BASE
    override fun getUploaderAvatarUrl() = ""
    override fun getThumbnailUrl() = ""
    override fun isUploaderVerified() = false
    override fun getStreamCount() = if (initial.nextPage == null) initial.items.size.toLong() else -1L
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); return load(page, downloader) }
}
