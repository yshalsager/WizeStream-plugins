/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binbaz

import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.kiosk.KioskExtractor
import org.schabi.newpipe.extractor.linkhandler.*
import org.schabi.newpipe.extractor.playlist.PlaylistExtractor
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

internal fun BinBazService.audioItem(e: Entry) = StreamInfoItem(serviceId, BinBazUrls.url(e.key), e.title, StreamType.AUDIO_STREAM).apply {
    uploaderName = AUTHOR; uploaderUrl = BinBazUrls.BASE; duration = -1; viewCount = -1; shortDescription = e.description
}
internal fun BinBazService.seriesItem(e: Entry) = PlaylistInfoItem(serviceId, BinBazUrls.url(e.key), e.title).apply {
    uploaderName = AUTHOR; uploaderUrl = BinBazUrls.BASE; streamCount = -1
}
internal fun BinBazService.directory(id: String = "root") = ChannelInfoItem(serviceId, BinBazUrls.url(id), if (id == "root") "تصفح أقسام الموقع" else SECTIONS[id.removePrefix("section/")] ?: invalid("قسم غير صالح")).apply {
    subscriberCount = -1; streamCount = -1; description = "تابع الدليل لإضافته إلى تبويبات الصفحة الرئيسية."
}
internal fun BinBazService.sample(section: String, d: Downloader): List<Entry> = site.list("section/$section", BinBazUrls.url("section/$section"), d).items.filter { it.key.startsWith("series/") }.take(3).mapNotNull {
    site.list(it.key, BinBazUrls.url(it.key), d).items.firstOrNull { e -> e.key.startsWith("audios/") }
}.distinctBy { it.key }
internal fun <T : InfoItem> paged(owner: String, cursor: Page?, load: (String?) -> Entries, convert: (Entry) -> T?): InfoItemsPage<T> {
    val seen = linkedSetOf<String>()
    if (cursor != null) {
        if (cursor.id != owner || cursor.url.isNullOrBlank()) invalid("مؤشر من قائمة أخرى")
        val ids = cursor.ids ?: invalid("سجل التصفح مفقود")
        if (ids.size > 20000 || ids.distinct().size != ids.size || ids.any { !Regex("(fatwas|audios|series)/[1-9][0-9]{0,9}").matches(it) }) invalid("سجل التصفح غير صالح")
        seen.addAll(ids)
    }
    var request = cursor?.url
    repeat(5) {
        val data = load(request)
        val items = data.items.mapNotNull { if (seen.add(it.key)) convert(it) else null }
        // shortcut: retain at most 20,000 keys; narrow the query until the API offers a stable cursor.
        if (seen.size > 20000) throw ExtractionException("القائمة كبيرة جداً؛ يرجى تضييق البحث")
        if (items.isNotEmpty() || data.next == null) return InfoItemsPage(items, data.next?.let { Page(it, owner, seen.toList(), emptyMap(), null) }, emptyList())
        request = data.next
    }
    throw ExtractionException("صفحات بلا نتائج مدعومة؛ يرجى تضييق البحث أو إعادة فتح القائمة")
}
internal fun BinBazService.list(owner: String, cursor: Page?, d: Downloader): InfoItemsPage<InfoItem> = paged(owner, cursor, { site.list(owner, it ?: BinBazUrls.url(owner), d) }) {
    when { it.key.startsWith("series/") -> seriesItem(it); else -> audioItem(it) }
}
class BinBazKioskExtractor(private val provider: BinBazService, handler: ListLinkHandler, name: String, private val section: String) : KioskExtractor<StreamInfoItem>(provider, handler, name) {
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader): InfoItemsPage<StreamInfoItem> {
        if (section.startsWith("audios/")) {
            if (page != null) invalid("المختارات بلا صفحة تالية")
            return InfoItemsPage(provider.sample(section, d).map(provider::audioItem), null, emptyList())
        }
        val owner = "section/$section"
        return paged(owner, page, { provider.site.list(owner, it ?: BinBazUrls.url(owner), d) }) { if (it.key.startsWith("fatwas/")) provider.audioItem(it) else null }
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getName() = id
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> = load(page, downloader)
}
class BinBazSearchExtractor(private val provider: BinBazService, handler: SearchQueryHandler) : SearchExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader): InfoItemsPage<InfoItem> {
        val mode = linkHandler.contentFilters.firstOrNull()?.identifier ?: 0
        if (mode !in 0..3) invalid("نوع بحث غير صالح")
        if (mode == 3 || searchString.isBlank() && mode == 2) {
            if (page != null) invalid("الأقسام بلا صفحة تالية")
            val sections = SECTIONS.filter { (key, title) -> if (mode == 2) key.startsWith("audios/") else title.contains(searchString.trim()) }
            return InfoItemsPage(listOf(provider.directory()) + sections.keys.map { provider.directory("section/$it") }, null, emptyList())
        }
        if (searchString.isBlank() && mode == 1) {
            if (page != null) invalid("المختارات بلا صفحة تالية")
            return InfoItemsPage(provider.sample("audios/1", d).map(provider::audioItem).toList<InfoItem>(), null, emptyList())
        }
        if (searchString.isBlank()) return provider.list("section/fatwas/2", page, d)
        if (searchString.length < 2) return InfoItemsPage.emptyPage()
        val type = listOf("fatwa", "audio", "audio_series")[mode]
        val owner = url
        return paged(owner, page, { next ->
            val n = if (next == null) 1 else {
                val u = BinBazUrls.web(next) ?: invalid("مؤشر بحث غير صالح")
                val n = BinBazUrls.params(u)["page"]?.toIntOrNull()?.takeIf { it in 2..100000 } ?: invalid("صفحة غير صالحة")
                if (next != BinBazUrls.search(searchString, type, n)) invalid("مؤشر من بحث آخر")
                n
            }
            provider.site.search(searchString, type, n, d)
        }) { if (mode == 2) provider.seriesItem(it) else provider.audioItem(it) }
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPageInternal(page: Page): InfoItemsPage<InfoItem> = load(page, downloader)
}
class BinBazChannelExtractor(private val provider: BinBazService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    override fun onFetchPage(downloader: Downloader) = Unit
    override fun getName() = if (id == "root") AUTHOR else SECTIONS[id.removePrefix("section/")] ?: invalid("قسم غير صالح")
    override fun getDescription() = "الموقع الرسمي للشيخ عبد العزيز بن باز. تابع الأقسام لإضافتها إلى الصفحة الرئيسية."
    override fun getAvatarUrl() = ""
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = tabs(id).map { provider.channelTabLHFactory.fromQuery(id, listOf(FilterItem(-1, it)), emptyList()) }
}
class BinBazTabExtractor(private val provider: BinBazService, handler: ListLinkHandler) : ChannelTabExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader): InfoItemsPage<InfoItem> {
        if (tab !in tabs(id)) invalid("تبويب غير صالح")
        if (id == "root") {
            if (page != null) invalid("الأقسام بلا صفحة تالية")
            return InfoItemsPage(SECTIONS.keys.map { provider.directory("section/$it") }, null, emptyList())
        }
        return paged(id, page, { provider.site.list(id, it ?: BinBazUrls.url(id), d) }) {
            if (tab == ChannelTabs.PLAYLISTS) { if (it.key.startsWith("series/")) provider.seriesItem(it) else null }
            else if (it.key.startsWith("fatwas/")) provider.audioItem(it) else null
        }
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<InfoItem> = load(page, downloader)
}
class BinBazPlaylistExtractor(private val provider: BinBazService, handler: ListLinkHandler) : PlaylistExtractor(provider, handler) {
    private var title = ""
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader) = paged(id, page, { provider.site.list(id, it ?: BinBazUrls.url(id), d).also { data -> title = data.title } }) { if (it.key.startsWith("audios/")) provider.audioItem(it) else null }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getName() = title
    override fun getUploaderName() = AUTHOR
    override fun getUploaderUrl() = BinBazUrls.BASE
    override fun getUploaderAvatarUrl() = ""
    override fun getThumbnailUrl() = ""
    override fun isUploaderVerified() = false
    override fun getStreamCount() = if (initial.nextPage == null) initial.items.size.toLong() else -1L
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> = load(page, downloader)
}
