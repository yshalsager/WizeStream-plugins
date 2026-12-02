/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.kalelm

import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.*
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.*
import org.schabi.newpipe.extractor.kiosk.KioskExtractor
import org.schabi.newpipe.extractor.linkhandler.*
import org.schabi.newpipe.extractor.playlist.*
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

internal val TYPE_NAMES = linkedMapOf("lessons" to "الدروس العلمية", "clips" to "المقاطع", "lectures" to "المحاضرات العامة", "seremons" to "الخطب", "quran" to "القرآن الكريم", "manthomat" to "المنظومات العلمية")
internal fun sectionName(key: String) = SECTIONS[key] ?: (TYPE_NAMES[key.substringAfter('/')] ?: invalid("قسم غير صالح")) + if (key.startsWith("archive/")) " — أرشيف دروس الإمارات" else ""
internal fun directoryName(taxonomy: String) = if (taxonomy == "sheikh-name") "تصفح المشايخ والتصنيفات" else "تصفح السلاسل العلمية"
internal fun Post.uploader() = speaker.takeIf(String::isNotBlank) ?: PUBLISHER
internal fun Post.uploaderUrl() = if (speaker.isNotBlank() && speakerId != null) KalelmUrls.url("term/sheikh-name/$speakerId") else KalelmUrls.BASE
internal fun KalelmService.audioItem(p: Post) = StreamInfoItem(serviceId, KalelmUrls.url(p.key), p.title, StreamType.AUDIO_STREAM).apply {
    uploaderName = p.uploader(); uploaderUrl = p.uploaderUrl(); duration = -1; viewCount = -1; shortDescription = p.description
}
internal fun KalelmService.channelItem(key: String, name: String) = ChannelInfoItem(serviceId, KalelmUrls.url(key), name).apply {
    subscriberCount = -1; streamCount = -1; description = "تابع الدليل لإضافته إلى تبويبات الصفحة الرئيسية."
}
internal fun KalelmService.playlistItem(t: Term) = PlaylistInfoItem(serviceId, KalelmUrls.url("playlist/${t.id}"), t.name).apply { uploaderName = PUBLISHER; uploaderUrl = KalelmUrls.BASE; streamCount = -1 }
internal fun <R, T : InfoItem> paged(owner: String, cursor: Page?, parts: Int, load: (Int, Int) -> Result<R>, key: (R) -> String, convert: (R) -> T?): InfoItemsPage<T> {
    var part = 0; var page = 1
    val seen = linkedSetOf<String>()
    if (cursor != null) {
        if (cursor.id != owner) invalid("مؤشر من قائمة أخرى")
        val match = Regex("kalelm://page/([0-9]+)/([0-9]+)").matchEntire(cursor.url.orEmpty()) ?: invalid("مؤشر غير صالح")
        part = match.groupValues[1].toIntOrNull()?.takeIf { it in 0 until parts } ?: invalid("قسم مؤشر غير صالح")
        page = match.groupValues[2].toIntOrNull()?.takeIf { it in 1..100000 && (part != 0 || it > 1) } ?: invalid("صفحة غير صالحة")
        val ids = cursor.ids ?: invalid("سجل التصفح مفقود")
        if (ids.size > 20000 || ids.distinct().size != ids.size || ids.any { (!it.startsWith("content/") && !it.startsWith("term/")) || KalelmUrls.key(KalelmUrls.url(it)) != it }) invalid("سجل غير صالح")
        seen.addAll(ids)
    }
    repeat(12) {
        val result = load(part, page)
        val items = result.rows.mapNotNull { if (seen.add(key(it))) convert(it) else null }
        // shortcut: cap serialized dedupe history at 20,000 items; narrow the section/query beyond that.
        if (seen.size > 20000) throw ExtractionException("القائمة كبيرة جداً؛ يرجى تحديد القسم أو تضييق البحث")
        val next = if (result.next != null) part to result.next else if (part + 1 < parts) part + 1 to 1 else null
        if (items.isNotEmpty() || next == null) return InfoItemsPage(items, next?.let { Page("kalelm://page/${it.first}/${it.second}", owner, seen.toList(), emptyMap(), null) }, emptyList())
        part = next.first; page = next.second
    }
    throw ExtractionException("صفحات بلا صوت مدعوم؛ يرجى تضييق البحث أو إعادة فتح القائمة")
}
internal fun KalelmService.postsPage(owner: String, cursor: Page?, sections: List<String>, query: String, d: Downloader, taxonomy: String = "", term: String = "", ascending: Boolean = false): InfoItemsPage<StreamInfoItem> = paged(owner, cursor, sections.size, { part, page ->
    val section = sections[part].split('/')
    api.posts(section[0], section[1], page, query, d, taxonomy, term, ascending)
}, { it.key }, ::audioItem)
internal fun KalelmService.termsPage(owner: String, cursor: Page?, taxonomy: String, parent: String?, query: String, d: Downloader, playlists: Boolean = false): InfoItemsPage<InfoItem> = paged(owner, cursor, 1, { _, page -> api.terms(taxonomy, parent, page, query, d) }, { it.key }) {
    if (playlists && it.count > 0) playlistItem(it) else channelItem(it.key, it.name)
}
class KalelmKioskExtractor(private val provider: KalelmService, handler: ListLinkHandler, name: String, private val section: String) : KioskExtractor<StreamInfoItem>(provider, handler, name) {
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    override fun onFetchPage(downloader: Downloader) { initial = provider.postsPage(url, null, listOf(section), "", downloader) }
    override fun getName() = id
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page) = provider.postsPage(url, page, listOf(section), "", downloader)
}
class KalelmSearchExtractor(private val provider: KalelmService, handler: SearchQueryHandler) : SearchExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader): InfoItemsPage<InfoItem> {
        val (mode, section) = selection(linkHandler.contentFilters)
        if (mode == 0) {
            val sources = if (section == 0) SECTIONS.keys.toList() else listOf(SECTIONS.keys.elementAt(section - 1))
            val p = provider.postsPage(url, page, sources, searchString.trim(), d)
            return InfoItemsPage(p.items.toList<InfoItem>(), p.nextPage, p.errors)
        }
        val taxonomy = if (mode == 1) "sheikh-name" else "lesson-category"
        val p = provider.termsPage(url, page, taxonomy, if (searchString.isBlank()) "0" else null, searchString.trim(), d, mode == 2)
        return if (page == null) InfoItemsPage(listOf(provider.channelItem("directory/$taxonomy", directoryName(taxonomy))) + p.items, p.nextPage, p.errors) else p
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPageInternal(page: Page) = load(page, downloader)
}
internal fun termTabs(t: Term, children: Boolean) = buildList {
    if (children) add(ChannelTabs.CHANNELS)
    add(ChannelTabs.TRACKS)
    if (t.taxonomy == "lesson-category" && t.count > 0) add(ChannelTabs.PLAYLISTS)
}
class KalelmChannelExtractor(private val provider: KalelmService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    private var resolved = handler.id
    private var term: Term? = null
    private var children = false
    override fun onFetchPage(downloader: Downloader) {
        if (resolved.startsWith("term")) {
            term = provider.api.termDetail(resolved, downloader); resolved = term!!.key
            children = provider.api.terms(term!!.taxonomy, term!!.id, 1, "", downloader).rows.isNotEmpty()
        }
    }
    override fun getId() = resolved
    override fun getUrl() = KalelmUrls.url(resolved)
    override fun getName() = when { term != null -> term!!.name; id == "root" -> PUBLISHER; id.startsWith("directory/") -> directoryName(id.substringAfter('/')); else -> sectionName(id.removePrefix("section/")) }
    override fun getDescription() = "أربعة أقسام محدثة من كنوز العلم، والقرآن والمنظومات من أرشيف دروس الإمارات. التصنيفات تبقى مجلدات، والسلاسل قوائمها الفعلية."
    override fun getAvatarUrl() = ""
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = (term?.let { termTabs(it, children) } ?: if (id == "root" || id.startsWith("directory/")) listOf(ChannelTabs.CHANNELS) else listOf(ChannelTabs.TRACKS)).map { provider.channelTabLHFactory.fromQuery(id, listOf(FilterItem(-1, it)), emptyList()) }
}
class KalelmTabExtractor(private val provider: KalelmService, handler: ListLinkHandler) : ChannelTabExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader): InfoItemsPage<InfoItem> {
        if (id == "root") {
            if (page != null || tab != ChannelTabs.CHANNELS) invalid("تبويب غير صالح")
            return InfoItemsPage(SECTIONS.map { provider.channelItem("section/${it.key}", it.value) } + KalelmUrls.taxonomies.map { provider.channelItem("directory/$it", directoryName(it)) }, null, emptyList())
        }
        if (id.startsWith("directory/")) {
            if (tab != ChannelTabs.CHANNELS) invalid("تبويب غير صالح")
            return provider.termsPage(url, page, id.substringAfter('/'), "0", "", d)
        }
        if (id.startsWith("section/")) {
            if (tab != ChannelTabs.TRACKS) invalid("تبويب غير صالح")
            val p = provider.postsPage(url, page, listOf(id.removePrefix("section/")), "", d)
            return InfoItemsPage(p.items.toList<InfoItem>(), p.nextPage, p.errors)
        }
        val t = provider.api.termDetail(id, d)
        val owner = KalelmUrls.url(t.key) + "#$tab"
        if (tab == ChannelTabs.CHANNELS) return provider.termsPage(owner, page, t.taxonomy, t.id, "", d)
        if (tab == ChannelTabs.PLAYLISTS) {
            if (page != null || t.taxonomy != "lesson-category" || t.count <= 0) invalid("قائمة غير صالحة")
            return InfoItemsPage(listOf(provider.playlistItem(t)), null, emptyList())
        }
        val sources = if (t.taxonomy == "lesson-category") listOf("current/lessons") else SECTIONS.keys.filter { it.startsWith("current/") }
        val p = provider.postsPage(owner, page, sources, "", d, t.taxonomy, t.id)
        return InfoItemsPage(p.items.toList<InfoItem>(), p.nextPage, p.errors)
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page) = load(page, downloader)
}
class KalelmPlaylistExtractor(private val provider: KalelmService, handler: ListLinkHandler) : PlaylistExtractor(provider, handler) {
    private lateinit var term: Term
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, d: Downloader) = provider.postsPage(id, page, listOf("current/lessons"), "", d, "lesson-category", id.substringAfter('/'), true)
    override fun onFetchPage(downloader: Downloader) {
        term = provider.api.termDetail("term/lesson-category/${id.substringAfter('/')}", downloader)
        if (term.count <= 0) throw ContentNotAvailableException("هذا التصنيف مجلد بلا تسجيلات مباشرة معلنة؛ تصفح أقسامه")
        initial = load(null, downloader)
    }
    override fun getName() = term.name
    override fun getUploaderName() = PUBLISHER
    override fun getUploaderUrl() = KalelmUrls.BASE
    override fun getUploaderAvatarUrl() = ""
    override fun getThumbnailUrl() = ""
    override fun isUploaderVerified() = false
    override fun getStreamCount() = if (initial.nextPage == null) initial.items.size.toLong() else -1L
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); return load(page, downloader) }
}
