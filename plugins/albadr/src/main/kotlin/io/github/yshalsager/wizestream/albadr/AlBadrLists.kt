/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.albadr

import java.text.Normalizer
import java.util.Locale
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor
import org.schabi.newpipe.extractor.downloader.Downloader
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

internal const val AUTHOR = "عبد الرزاق بن عبد المحسن البدر"
internal fun AlBadrService.lessonItem(row: Lesson) = StreamInfoItem(serviceId, AlBadrUrls.url(row.key), row.title, StreamType.AUDIO_STREAM).apply {
    uploaderName = AUTHOR; uploaderUrl = AlBadrUrls.BASE; duration = -1; viewCount = -1
}
internal fun AlBadrService.liveItem(row: LiveAudio) = StreamInfoItem(serviceId, AlBadrUrls.LIVE, row.title, StreamType.AUDIO_LIVE_STREAM).apply {
    uploaderName = AUTHOR; uploaderUrl = AlBadrUrls.BASE; duration = -1; viewCount = -1
}
internal fun AlBadrService.seriesItem(row: Series) = PlaylistInfoItem(serviceId, AlBadrUrls.url("series/${row.id}"), row.title).apply {
    uploaderName = AUTHOR; uploaderUrl = AlBadrUrls.BASE; streamCount = -1
}
internal fun AlBadrService.channelItem(key: String) = ChannelInfoItem(serviceId, AlBadrUrls.url(key), when (key) {
    "root" -> "البدر"; "categories" -> "تصفح التصنيفات"; "series" -> "تصفح السلاسل"; else -> CATEGORIES[key.substringAfter('/')] ?: invalid("unknown category")
}).apply { subscriberCount = -1; streamCount = -1; description = "تابع الدليل لإضافته إلى تبويبات الصفحة الرئيسية." }
internal fun AlBadrService.allSeries(downloader: Downloader): Sequence<Series> = sequence {
    for (id in CATEGORIES.keys) yieldAll(site.category(id, downloader))
    yieldAll(SPECIAL.map { Series(it.key, it.value) })
}.distinctBy { it.id }
internal fun <T : InfoItem> itemPage(items: Sequence<T>, owner: String, page: Page?): InfoItemsPage<T> {
    var selected = items
    if (page != null) {
        val prefix = "$owner#after="
        if (!page.url.orEmpty().startsWith(prefix)) invalid("invalid continuation owner")
        val anchor = AlBadrUrls.decode(page.url.removePrefix(prefix))
        val iterator = items.iterator(); var found = false
        while (iterator.hasNext()) if (iterator.next().url == anchor) { found = true; break }
        if (!found) invalid("list changed; reopen it")
        selected = iterator.asSequence()
    }
    val batch = selected.take(25).toList(); val rows = batch.take(24)
    return InfoItemsPage(rows, if (batch.size > 24) Page("$owner#after=${AlBadrUrls.encode(rows.last().url)}") else null, emptyList())
}
internal fun pageOffset(page: Page?, owner: String): Int {
    if (page == null) return 0
    val prefix = "$owner#offset="
    if (!page.url.orEmpty().startsWith(prefix)) invalid("invalid continuation owner")
    return page.url.removePrefix(prefix).toIntOrNull()?.takeIf { it in 1..2_000_000 } ?: invalid("invalid continuation offset")
}
internal fun AlBadrService.lessonPage(data: LessonPage, owner: String) = InfoItemsPage(data.lessons.map(::lessonItem), data.next?.let { Page("$owner#offset=$it") }, emptyList())
internal fun AlBadrService.feed(name: String, downloader: Downloader): List<StreamInfoItem> = when (name) {
    "Latest" -> site.latest(downloader).map(::lessonItem)
    "Selected" -> site.selected(downloader).map(::lessonItem)
    "البث المباشر" -> site.live(downloader)?.let { listOf(liveItem(it)) }.orEmpty()
    else -> invalid("unknown feed")
}
private val marks = Regex("[\\u0300-\\u036f\\u064b-\\u065f\\u0670ـ]")
private fun fold(value: String) = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFKD).replace(marks, "")
    .replace('ى', 'ي').replace('ة', 'ه').replace('ؤ', 'و').replace('ئ', 'ي')
class AlBadrKioskExtractor(private val provider: AlBadrService, handler: ListLinkHandler, name: String) : KioskExtractor<StreamInfoItem>(provider, handler, name) {
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader): InfoItemsPage<StreamInfoItem> {
        if (id in listOf("Recent", "Lectures", "Sermons")) return provider.libraryPage(url, id, page, d)
        if (page != null) invalid("homepage selections and live have no continuation")
        return InfoItemsPage(provider.feed(id, d), null, emptyList())
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getName() = if (id == "البث المباشر" && isPageFetched && initial.items.isEmpty()) "البث المباشر — لا يوجد بث عام حالياً" else FEEDS[id] ?: invalid("unknown feed")
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> = load(page, downloader)
}
class AlBadrSearchExtractor(private val provider: AlBadrService, handler: SearchQueryHandler) : SearchExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    private fun load(page: Page?, downloader: Downloader): InfoItemsPage<InfoItem> {
        val words = fold(searchString).split(Regex("\\s+")).filter(String::isNotBlank)
        fun matches(value: String) = words.all { fold(value).contains(it) }
        return when (linkHandler.contentFilters.firstOrNull()?.identifier ?: 0) {
            0 -> {
                var offset = pageOffset(page, url)
                // The SDK drops empty search continuations after three retries; stop explicitly instead of losing later results.
                repeat(5) {
                    val data = provider.site.search(searchString, offset, downloader)
                    if (data.lessons.isNotEmpty() || data.next == null) {
                        val result = provider.lessonPage(data, url)
                        return InfoItemsPage<InfoItem>(result.items.toList(), result.nextPage, result.errors)
                    }
                    offset = data.next
                }
                throw ExtractionException("AlBadr search has too many unavailable pages; narrow the query")
            }
            1 -> itemPage(provider.allSeries(downloader).filter { matches(it.title) }.map { provider.seriesItem(it) as InfoItem }, url, page)
                .let { if (page == null) InfoItemsPage(listOf(provider.channelItem("series")) + it.items, it.nextPage, it.errors) else it }
            2 -> itemPage(CATEGORIES.asSequence().filter { matches(it.value) }.map { provider.channelItem("category/${it.key}") as InfoItem }, url, page)
                .let { if (page == null) InfoItemsPage(listOf(provider.channelItem("categories")) + it.items, it.nextPage, it.errors) else it }
            else -> invalid("unsupported search mode")
        }
    }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPageInternal(page: Page): InfoItemsPage<InfoItem> = load(page, downloader)
}
class AlBadrChannelExtractor(private val provider: AlBadrService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    override fun onFetchPage(downloader: Downloader) = Unit
    override fun getName() = provider.channelItem(id).name
    override fun getDescription() = "المكتبة الصوتية الرسمية للشيخ $AUTHOR. تابع التصنيفات والأدلة لإضافتها إلى تبويبات الصفحة الرئيسية."
    override fun getAvatarUrl() = ""
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = tabs(id).map { provider.channelTabLHFactory.fromQuery(id, listOf(FilterItem(-1, it)), emptyList()) }
}
class AlBadrTabExtractor(private val provider: AlBadrService, handler: ListLinkHandler) : ChannelTabExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    private fun load(page: Page?, downloader: Downloader): InfoItemsPage<InfoItem> {
        if (tab !in tabs(id)) invalid("unsupported tab")
        return when (tab) {
            ChannelTabs.TRACKS -> {
                val p = provider.libraryPage(url, "Recent", page, downloader)
                InfoItemsPage(p.items.toList<InfoItem>(), p.nextPage, p.errors)
            }
            ChannelTabs.CHANNELS -> itemPage(CATEGORIES.keys.asSequence().map { provider.channelItem("category/$it") as InfoItem }, url, page)
            else -> itemPage((if (id.startsWith("category/")) provider.site.category(id.substringAfter('/'), downloader).asSequence() else provider.allSeries(downloader))
                .map { provider.seriesItem(it) as InfoItem }, url, page)
        }
    }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<InfoItem> = load(page, downloader)
}
class AlBadrPlaylistExtractor(private val provider: AlBadrService, handler: ListLinkHandler) : PlaylistExtractor(provider, handler) {
    private lateinit var initial: LessonPage
    override fun onFetchPage(downloader: Downloader) { initial = provider.site.series(id.substringAfter('/'), 0, downloader) }
    override fun getName() = initial.title
    override fun getUploaderName() = AUTHOR
    override fun getUploaderUrl() = AlBadrUrls.BASE
    override fun getUploaderAvatarUrl() = ""
    override fun getThumbnailUrl() = ""
    override fun isUploaderVerified() = false
    override fun getStreamCount() = if (initial.next == null) initial.lessons.size.toLong() else -1L
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return provider.lessonPage(initial, url) }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> = provider.lessonPage(provider.site.series(id.substringAfter('/'), pageOffset(page, url), downloader), url)
}
