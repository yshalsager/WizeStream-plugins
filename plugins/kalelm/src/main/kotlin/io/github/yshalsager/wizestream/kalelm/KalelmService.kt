/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.kalelm

import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.comments.CommentsExtractor
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.kiosk.KioskList
import org.schabi.newpipe.extractor.linkhandler.*
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext
import org.schabi.newpipe.extractor.search.filter.*
import org.schabi.newpipe.extractor.suggestion.SuggestionExtractor

internal const val PUBLISHER = "كنوز العلم"
// shortcut: verified public post-type snapshot; Quran and poetry remain explicitly archived on the old site.
internal val SECTIONS = linkedMapOf("current/lessons" to "الدروس العلمية", "current/clips" to "المقاطع", "current/lectures" to "المحاضرات العامة", "current/seremons" to "الخطب", "archive/quran" to "القرآن الكريم — أرشيف دروس الإمارات", "archive/manthomat" to "المنظومات العلمية — أرشيف دروس الإمارات")
internal fun selection(filters: List<FilterItem>): Pair<Int, Int> {
    val ids = filters.map { it.identifier }
    if (ids.any { it !in 0..2 && it !in 100..106 } || ids.count { it in 0..2 } > 1 || ids.count { it in 100..106 } > 1) invalid("مرشحات غير صالحة")
    return (ids.firstOrNull { it in 0..2 } ?: 0) to ((ids.firstOrNull { it in 100..106 } ?: 100) - 100)
}
class KalelmPlugin : WizeStreamPlugin {
    override fun createService(serviceId: Int, context: WizeStreamPluginContext): StreamingService = KalelmService(serviceId)
}
class KalelmService(id: Int) : StreamingService(id, "كنوز العلم", listOf(ServiceInfo.MediaCapability.AUDIO)) {
    internal val api = KalelmApi()
    override fun getBaseUrl() = KalelmUrls.BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = KalelmUrls.key(url)?.substringBefore('/') in listOf("content", "slug", "file")
        override fun getId(url: String) = if (onAcceptUrl(url)) KalelmUrls.key(url)!! else invalid("مادة غير صالحة")
        override fun getUrl(id: String) = KalelmUrls.url(id).also { if (!onAcceptUrl(it)) invalid("مادة غير صالحة") }
    }
    override fun getChannelLHFactory() = KalelmChannelHandler()
    override fun getChannelTabLHFactory() = KalelmTabHandler()
    override fun getPlaylistLHFactory() = object : ListLinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = KalelmUrls.key(url)?.startsWith("playlist/") == true
        override fun getId(url: String) = if (onAcceptUrl(url)) KalelmUrls.key(url)!! else invalid("قائمة غير صالحة")
        override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = KalelmUrls.url(id).also { if (!onAcceptUrl(it)) invalid("قائمة غير صالحة") }
    }
    override fun getStreamExtractor(handler: LinkHandler) = KalelmStreamExtractor(this, handler)
    override fun getChannelExtractor(handler: ListLinkHandler) = KalelmChannelExtractor(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = KalelmTabExtractor(this, handler)
    override fun getPlaylistExtractor(handler: ListLinkHandler) = KalelmPlaylistExtractor(this, handler)
    override fun getSearchQHFactory() = object : SearchQueryHandlerFactory() {
        private val modes = arrayOf(FilterItem(0, "الصوتيات"), FilterItem(1, "المشايخ"), FilterItem(2, "السلاسل العلمية"))
        private val sections = arrayOf(FilterItem(100, "كل الأقسام")) + SECTIONS.values.mapIndexed { i, label -> FilterItem(101 + i, label) }
        override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
            if (query.length > 500) invalid("بحث طويل جداً")
            val (mode, section) = selection(contentFilter.orEmpty())
            return "kalelm://search?q=${KalelmUrls.encode(query)}&mode=$mode&section=$section"
        }
        override fun getAvailableContentFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(0, "نوع البحث", true, modes), FilterGroup(1, "القسم (للصوتيات)", true, sections))).build()
        override fun getFilterItem(filterId: Int): FilterItem? = (modes.toList() + sections).firstOrNull { it.identifier == filterId }
    }
    override fun getSearchExtractor(handler: SearchQueryHandler) = KalelmSearchExtractor(this, handler)
    override fun getSuggestionExtractor() = object : SuggestionExtractor(this) {
        override fun suggestionList(query: String) = listOf("الصلاة", "الصيام", "التوحيد", "الحج", "العلم", "رمضان").filter { it.contains(query) }
    }
    override fun getKioskList() = KioskList(this).apply {
        SECTIONS.forEach { (section, name) ->
            val address = "kalelm://feed/$section"
            val factory = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(url: String) = url == address
                override fun getId(url: String) = if (onAcceptUrl(url)) name else invalid("مدخل غير صالح")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = if (id == name) address else invalid("مدخل غير صالح")
            }
            addKioskEntry({ _, _, _ -> KalelmKioskExtractor(this@KalelmService, factory.fromId(name), name, section) }, factory, name)
        }
        setDefaultKiosk("الدروس العلمية")
    }
    override fun getCommentsLHFactory(): ListLinkHandlerFactory? = null
    override fun getCommentsExtractor(handler: ListLinkHandler): CommentsExtractor = throw ExtractionException("التعليقات غير مدعومة")
    override fun getSubscriptionExtractor() = null
}
open class KalelmChannelHandler : ListLinkHandlerFactory() {
    override fun onAcceptUrl(url: String) = KalelmUrls.key(url)?.substringBefore('/') in listOf("root", "section", "directory", "term", "term-slug")
    override fun getId(url: String) = if (onAcceptUrl(url)) KalelmUrls.key(url)!! else invalid("دليل غير صالح")
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = KalelmUrls.url(id).also { if (!onAcceptUrl(it)) invalid("دليل غير صالح") }
}
class KalelmTabHandler : KalelmChannelHandler() {
    override fun getId(url: String) = super.getId(url.substringBefore('#'))
    override fun onAcceptUrl(url: String) = super.onAcceptUrl(url.substringBefore('#')) && ('#' !in url || url.substringAfter('#') in listOf(ChannelTabs.CHANNELS, ChannelTabs.TRACKS, ChannelTabs.PLAYLISTS))
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = "${KalelmUrls.url(id)}#${contentFilter.orEmpty().firstOrNull()?.name ?: if (id == "root" || id.startsWith("directory/")) ChannelTabs.CHANNELS else ChannelTabs.TRACKS}".also { if (!onAcceptUrl(it)) invalid("تبويب غير صالح") }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        if (!onAcceptUrl(url)) invalid("تبويب غير صالح")
        val id = getId(url); val filter = listOf(FilterItem(-1, url.substringAfter('#', if (id == "root" || id.startsWith("directory/")) ChannelTabs.CHANNELS else ChannelTabs.TRACKS)))
        return ListLinkHandler(url, getUrl(id, filter, emptyList()), id, filter, emptyList())
    }
}
