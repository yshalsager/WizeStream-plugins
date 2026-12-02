/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binbaz

import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.comments.CommentsExtractor
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import io.github.yshalsager.wizestream.shared.ArabicKioskList
import org.schabi.newpipe.extractor.linkhandler.*
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext
import org.schabi.newpipe.extractor.search.filter.Filter
import org.schabi.newpipe.extractor.search.filter.FilterGroup
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.suggestion.SuggestionExtractor

internal const val AUTHOR = "الشيخ عبد العزيز بن باز"
// shortcut: offline picker snapshot of verified audio-bearing sections; browse if the taxonomy changes.
internal val SECTIONS = linkedMapOf("fatwas/2" to "نور على الدرب", "fatwas/3" to "فتاوى الدروس", "fatwas/4" to "فتاوى الجامع الكبير", "audios/1" to "شروح الكتب", "audios/2" to "دروس ومحاضرات")
internal val FEEDS = SECTIONS.entries.associate { (key, title) -> (if (key.startsWith("audios/")) "$title — مختارات" else title) to key }
internal val FEED_LABELS = FEEDS.mapValues { (_, section) -> SECTIONS.getValue(section) }
internal fun tabs(id: String) = when { id == "root" -> listOf(ChannelTabs.CHANNELS); id.startsWith("section/audios/") -> listOf(ChannelTabs.PLAYLISTS); else -> listOf(ChannelTabs.TRACKS) }
class BinBazPlugin : WizeStreamPlugin {
    override fun createService(serviceId: Int, context: WizeStreamPluginContext): StreamingService = BinBazService(serviceId)
}
class BinBazService(id: Int) : StreamingService(id, "BinBaz", listOf(ServiceInfo.MediaCapability.AUDIO)) {
    internal val site = BinBazSite()
    override fun getBaseUrl() = BinBazUrls.BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = BinBazUrls.key(url)?.substringBefore('/') in listOf("fatwas", "audios", "file")
        override fun getId(url: String) = if (onAcceptUrl(url)) BinBazUrls.key(url)!! else invalid("رابط صوتي غير مدعوم")
        override fun getUrl(id: String) = BinBazUrls.url(id).also { if (!onAcceptUrl(it)) invalid("معرف صوتي غير صالح") }
    }
    override fun getChannelLHFactory() = BinBazChannelHandler()
    override fun getChannelTabLHFactory() = BinBazTabHandler()
    override fun getPlaylistLHFactory() = object : ListLinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = BinBazUrls.key(url)?.startsWith("series/") == true
        override fun getId(url: String) = if (onAcceptUrl(url)) BinBazUrls.key(url)!! else invalid("سلسلة غير صالحة")
        override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = BinBazUrls.url(id).also { if (!onAcceptUrl(it)) invalid("سلسلة غير صالحة") }
    }
    override fun getStreamExtractor(handler: LinkHandler) = BinBazStreamExtractor(this, handler)
    override fun getPlaylistExtractor(handler: ListLinkHandler) = BinBazPlaylistExtractor(this, handler)
    override fun getChannelExtractor(handler: ListLinkHandler) = BinBazChannelExtractor(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = BinBazTabExtractor(this, handler)
    override fun getSearchQHFactory() = object : SearchQueryHandlerFactory() {
        private val modes = arrayOf(FilterItem(0, "الفتاوى"), FilterItem(1, "الصوتيات"), FilterItem(2, "السلاسل"), FilterItem(3, "الأقسام"))
        override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
            val mode = contentFilter.orEmpty().firstOrNull()?.identifier ?: 0
            if (query.length > 500 || mode !in 0..3) invalid("بحث غير صالح")
            return "binbaz://search?q=${BinBazUrls.encode(query)}&mode=$mode"
        }
        override fun getAvailableContentFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(0, "المحتوى", true, modes))).build()
        override fun getFilterItem(filterId: Int): FilterItem? = modes.getOrNull(filterId)
    }
    override fun getSearchExtractor(handler: SearchQueryHandler) = BinBazSearchExtractor(this, handler)
    override fun getSuggestionExtractor() = object : SuggestionExtractor(this) {
        override fun suggestionList(query: String) = (SECTIONS.values + listOf("الصلاة", "الزكاة", "الصيام", "الحج", "التوحيد")).filter { it.contains(query) }
    }
    override fun getKioskList() = ArabicKioskList(this, FEED_LABELS).apply {
        FEEDS.forEach { (name, section) ->
            val address = "binbaz://feed/$section"
            val factory = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(url: String) = url == address
                override fun getId(url: String) = if (onAcceptUrl(url)) name else invalid("مدخل غير صالح")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = if (id == name) address else invalid("مدخل غير صالح")
            }
            addKioskEntry({ _, _, _ -> BinBazKioskExtractor(this@BinBazService, factory.fromId(name), name, section) }, factory, name)
        }
        setDefaultKiosk("نور على الدرب")
    }
    override fun getCommentsLHFactory(): ListLinkHandlerFactory? = null
    override fun getCommentsExtractor(handler: ListLinkHandler): CommentsExtractor = throw ExtractionException("التعليقات غير مدعومة")
    override fun getSubscriptionExtractor() = null
}
open class BinBazChannelHandler : ListLinkHandlerFactory() {
    override fun onAcceptUrl(url: String) = BinBazUrls.key(url)?.let { it == "root" || it.startsWith("section/") } == true
    override fun getId(url: String) = if (onAcceptUrl(url)) BinBazUrls.key(url)!! else invalid("قسم غير صالح")
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = BinBazUrls.url(id).also { if (!onAcceptUrl(it)) invalid("قسم غير صالح") }
}
class BinBazTabHandler : BinBazChannelHandler() {
    override fun getId(url: String) = super.getId(url.substringBefore('#'))
    override fun onAcceptUrl(url: String): Boolean {
        val id = BinBazUrls.key(url.substringBefore('#')) ?: return false
        return super.onAcceptUrl(url.substringBefore('#')) && ('#' !in url || url.substringAfter('#') in tabs(id))
    }
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = "${BinBazUrls.url(id)}#${contentFilter.orEmpty().firstOrNull()?.name ?: tabs(id).first()}".also { if (!onAcceptUrl(it)) invalid("تبويب غير صالح") }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        if (!onAcceptUrl(url)) invalid("تبويب غير صالح")
        val id = getId(url); val filters = listOf(FilterItem(-1, url.substringAfter('#', tabs(id).first())))
        return ListLinkHandler(url, getUrl(id, filters, emptyList()), id, filters, emptyList())
    }
}
