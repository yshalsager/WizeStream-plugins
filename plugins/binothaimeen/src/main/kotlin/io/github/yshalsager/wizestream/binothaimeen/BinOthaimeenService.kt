/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binothaimeen

import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.comments.CommentsExtractor
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import io.github.yshalsager.wizestream.shared.ArabicKioskList
import org.schabi.newpipe.extractor.linkhandler.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandlerFactory
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandlerFactory
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext
import org.schabi.newpipe.extractor.search.filter.Filter
import org.schabi.newpipe.extractor.search.filter.FilterGroup
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.suggestion.SuggestionExtractor

internal const val AUTHOR = "الشيخ محمد بن صالح العثيمين"
// shortcut: offline picker snapshot; the full library and directory still discover current roots dynamically.
internal val FOLDERS = linkedMapOf("الشروحات العلمية" to "df9776db-d45c-4318-a839-1910140b2cd2", "اللقاءات والفتاوى" to "59d21fb4-6758-4c4a-9240-440aca48eb59", "دروس الحرمين" to "e9f04658-0fd5-4bc3-b340-16d2a1cdabf2")
internal val LEAVES = linkedMapOf("المرأة" to "09168125-b1e7-4d18-b92c-fc1f21e0be02", "المحاضرات" to "2aa2d267-14d8-4504-8862-609c044fc16f", "الخطب" to "7effa690-52bb-4463-b91e-75d4508579a8")
internal val FEEDS = linkedMapOf("مختارات" to "featured") + FOLDERS + LEAVES
internal val FEED_LABELS = FEEDS.mapValues { (name, _) -> if (name == "مختارات") "المكتبة الصوتية" else name }
class BinOthaimeenPlugin : WizeStreamPlugin {
    override fun createService(serviceId: Int, context: WizeStreamPluginContext): StreamingService = BinOthaimeenService(serviceId)
}
class BinOthaimeenService(id: Int) : StreamingService(id, "BinOthaimeen", listOf(ServiceInfo.MediaCapability.AUDIO)) {
    internal val api = BinOthaimeenApi()
    override fun getBaseUrl() = BinOthaimeenUrls.BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = BinOthaimeenUrls.key(url)?.let { it.startsWith("audio/") || it.startsWith("file/") } == true
        override fun getId(url: String) = if (onAcceptUrl(url)) BinOthaimeenUrls.key(url)!! else invalid("رابط صوتي غير مدعوم")
        override fun getUrl(id: String) = BinOthaimeenUrls.url(id).also { if (!onAcceptUrl(it)) invalid("معرف صوتي غير صالح") }
    }
    override fun getChannelLHFactory() = BinOthaimeenChannelHandler()
    override fun getChannelTabLHFactory() = BinOthaimeenTabHandler()
    override fun getPlaylistLHFactory() = object : ListLinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = BinOthaimeenUrls.key(url)?.startsWith("playlist/section/") == true
        override fun getId(url: String) = if (onAcceptUrl(url)) BinOthaimeenUrls.key(url)!! else invalid("قائمة غير مدعومة")
        override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = BinOthaimeenUrls.url(id).also { if (!onAcceptUrl(it)) invalid("قائمة غير مدعومة") }
    }
    override fun getStreamExtractor(handler: LinkHandler) = BinOthaimeenStreamExtractor(this, handler)
    override fun getChannelExtractor(handler: ListLinkHandler) = BinOthaimeenChannelExtractor(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = BinOthaimeenTabExtractor(this, handler)
    override fun getPlaylistExtractor(handler: ListLinkHandler) = BinOthaimeenPlaylistExtractor(this, handler)
    override fun getSearchQHFactory() = object : SearchQueryHandlerFactory() {
        private val modes = arrayOf(FilterItem(0, "الصوتيات"), FilterItem(1, "الأقسام الرئيسية"), FilterItem(2, "قوائم الأقسام الرئيسية"))
        override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
            val mode = contentFilter.orEmpty().firstOrNull()?.identifier ?: 0
            if (query.length > 500 || mode !in 0..2) invalid("بحث غير صالح")
            return "binothaimeen://search?q=${BinOthaimeenUrls.encode(query)}&mode=$mode"
        }
        override fun getAvailableContentFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(0, "المحتوى", true, modes))).build()
        override fun getFilterItem(filterId: Int): FilterItem? = modes.getOrNull(filterId)
    }
    override fun getSearchExtractor(handler: SearchQueryHandler) = BinOthaimeenSearchExtractor(this, handler)
    override fun getSuggestionExtractor() = object : SuggestionExtractor(this) {
        override fun suggestionList(query: String) = listOf("الفتاوى", "الصلاة", "المرأة", "العقيدة", "التفسير", "الحج", "الصيام").filter { it.contains(query) }
    }
    override fun getKioskList() = ArabicKioskList(this, FEED_LABELS).apply {
        FEEDS.forEach { (name, key) ->
            val address = "binothaimeen://feed/$key"
            val factory = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(url: String) = url == address
                override fun getId(url: String) = if (onAcceptUrl(url)) name else invalid("مدخل غير صالح")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = if (id == name) address else invalid("مدخل غير صالح")
            }
            addKioskEntry({ _, _, _ -> BinOthaimeenKioskExtractor(this@BinOthaimeenService, factory.fromId(name), name, key) }, factory, name)
        }
        setDefaultKiosk("مختارات")
    }
    override fun getCommentsLHFactory(): ListLinkHandlerFactory? = null
    override fun getCommentsExtractor(handler: ListLinkHandler): CommentsExtractor = throw ExtractionException("التعليقات غير مدعومة")
    override fun getSubscriptionExtractor() = null
}
open class BinOthaimeenChannelHandler : ListLinkHandlerFactory() {
    override fun onAcceptUrl(url: String) = BinOthaimeenUrls.key(url)?.let { it == "root" || it.startsWith("section/") } == true
    override fun getId(url: String) = if (onAcceptUrl(url)) BinOthaimeenUrls.key(url)!! else invalid("قسم غير صالح")
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = BinOthaimeenUrls.url(id).also { if (!onAcceptUrl(it)) invalid("قسم غير صالح") }
}
class BinOthaimeenTabHandler : BinOthaimeenChannelHandler() {
    override fun getId(url: String) = super.getId(url.substringBefore('#'))
    override fun onAcceptUrl(url: String) = super.onAcceptUrl(url.substringBefore('#')) && url.substringAfter('#', ChannelTabs.TRACKS) in listOf(ChannelTabs.TRACKS, ChannelTabs.CHANNELS, ChannelTabs.PLAYLISTS)
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String = "${super.getUrl(id, emptyList(), emptyList())}#${contentFilter.orEmpty().firstOrNull()?.name ?: ChannelTabs.TRACKS}".also { if (!onAcceptUrl(it)) invalid("تبويب غير صالح") }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        if (!onAcceptUrl(url)) invalid("تبويب غير صالح")
        val filters = listOf(FilterItem(-1, url.substringAfter('#', ChannelTabs.TRACKS)))
        return ListLinkHandler(url, getUrl(getId(url), filters, emptyList()), getId(url), filters, emptyList())
    }
}
