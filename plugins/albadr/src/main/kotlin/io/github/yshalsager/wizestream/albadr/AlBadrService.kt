/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.albadr

import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.comments.CommentsExtractor
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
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

// shortcut: offline taxonomy from the existing provider/site; update if official categories change.
internal val CATEGORIES = linkedMapOf("9" to "العقيدة", "11" to "الحديث", "14" to "التفسير وعلوم القرآن", "72" to "الآداب والأخلاق",
    "118" to "فقه وأصول الفقه", "238" to "الأذكار والأدعية", "240" to "السيرة", "274" to "دروس باللغة الإندونيسية")
internal val SPECIAL = linkedMapOf("220" to "المحاضرات", "221" to "الكلمات", "20" to "خطب العقيدة", "21" to "خطب العبادة", "22" to "خطب مواعظ",
    "23" to "خطب متنوعة", "229" to "خطب الأذكار والأدعية", "230" to "خطب الأعياد", "231" to "خطب الاستسقاء", "356" to "خطب اليوم الآخر", "372" to "خطب المناهي")
internal val FEEDS = linkedMapOf("Recent" to "المكتبة الصوتية", "Latest" to "جديد الدروس — مختارات الموقع", "Selected" to "محاضرات وخطب مختارة", "Lectures" to "المحاضرات والكلمات", "Sermons" to "الخطب", "البث المباشر" to "البث المباشر")
internal fun tabs(key: String) = when (key) {
    "root" -> listOf(ChannelTabs.TRACKS, ChannelTabs.CHANNELS, ChannelTabs.PLAYLISTS)
    "categories" -> listOf(ChannelTabs.CHANNELS)
    else -> listOf(ChannelTabs.PLAYLISTS)
}
class AlBadrPlugin : WizeStreamPlugin {
    override fun createService(serviceId: Int, context: WizeStreamPluginContext): StreamingService = AlBadrService(serviceId)
}
class AlBadrService(id: Int) : StreamingService(id, "AlBadr", listOf(ServiceInfo.MediaCapability.AUDIO)) {
    internal val site = AlBadrSite()
    override fun getBaseUrl() = AlBadrUrls.BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = AlBadrUrls.key(url)?.let { it.startsWith("lesson/") || it.startsWith("media/") || it == "live/mixlr" } == true
        override fun getId(url: String) = if (onAcceptUrl(url)) AlBadrUrls.key(url)!! else invalid("unsupported recording")
        override fun getUrl(id: String) = AlBadrUrls.url(id).also { if (!onAcceptUrl(it)) invalid("unsupported recording") }
    }
    override fun getChannelLHFactory() = AlBadrChannelHandler()
    override fun getChannelTabLHFactory() = AlBadrTabHandler()
    override fun getPlaylistLHFactory() = object : ListLinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = AlBadrUrls.key(url)?.startsWith("series/") == true
        override fun getId(url: String) = if (onAcceptUrl(url)) AlBadrUrls.key(url)!! else invalid("unsupported series")
        override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = AlBadrUrls.url(id).also { if (!onAcceptUrl(it)) invalid("unsupported series") }
    }
    override fun getStreamExtractor(handler: LinkHandler) = AlBadrStreamExtractor(this, handler)
    override fun getPlaylistExtractor(handler: ListLinkHandler) = AlBadrPlaylistExtractor(this, handler)
    override fun getChannelExtractor(handler: ListLinkHandler) = AlBadrChannelExtractor(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = AlBadrTabExtractor(this, handler)
    override fun getSearchQHFactory() = AlBadrSearchHandler()
    override fun getSearchExtractor(handler: SearchQueryHandler) = AlBadrSearchExtractor(this, handler)
    override fun getSuggestionExtractor() = object : SuggestionExtractor(this) {
        override fun suggestionList(query: String) = (CATEGORIES.values + SPECIAL.values + listOf("التوحيد", "الأدب المفرد", "شرح السنة")).distinct().filter { it.contains(query) }
    }
    override fun getKioskList() = object : ArabicKioskList(this, FEEDS) {
        // Both the old English and Arabic saved default IDs must open the upgraded library.
        override fun getExtractorById(id: String, page: Page?, localization: Localization?) =
            super.getExtractorById(if (id == "جديد الدروس") "Recent" else id, page, localization)
        override fun getListLinkHandlerFactoryByType(type: String) =
            super.getListLinkHandlerFactoryByType(if (type == "جديد الدروس") "Recent" else type)
    }.apply {
        FEEDS.keys.forEach { name ->
            val address = "albadr://feed/${AlBadrUrls.encode(name)}"
            val factory = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(url: String) = url == address
                override fun getId(url: String) = if (onAcceptUrl(url)) name else invalid("unsupported feed")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = if (id == name || name == "Recent" && id == "جديد الدروس") address else invalid("unsupported feed")
            }
            addKioskEntry({ _, _, _ -> AlBadrKioskExtractor(this@AlBadrService, factory.fromId(name), name) }, factory, name)
        }
        setDefaultKiosk("Recent")
    }
    override fun getCommentsLHFactory(): ListLinkHandlerFactory? = null
    override fun getCommentsExtractor(handler: ListLinkHandler): CommentsExtractor = throw ExtractionException("AlBadr comments are not supported")
    override fun getSubscriptionExtractor() = null
}
open class AlBadrChannelHandler : ListLinkHandlerFactory() {
    override fun onAcceptUrl(url: String) = AlBadrUrls.key(url)?.let { it in listOf("root", "categories", "series") || it.startsWith("category/") } == true
    override fun getId(url: String) = if (onAcceptUrl(url)) AlBadrUrls.key(url)!! else invalid("unsupported channel")
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = AlBadrUrls.url(id).also { if (!onAcceptUrl(it)) invalid("unsupported channel") }
}
class AlBadrTabHandler : AlBadrChannelHandler() {
    override fun getId(url: String): String = super.getId(url.substringBefore('#'))
    override fun onAcceptUrl(url: String): Boolean {
        val key = AlBadrUrls.key(url.substringBefore('#')) ?: return false
        return super.onAcceptUrl(url.substringBefore('#')) && ('#' !in url || url.substringAfter('#') in tabs(key))
    }
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
        val tab = contentFilter.orEmpty().firstOrNull()?.name ?: tabs(id).first()
        return "${AlBadrUrls.url(id)}#$tab".also { if (!onAcceptUrl(it)) invalid("unsupported tab") }
    }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        if (!onAcceptUrl(url)) invalid("unsupported tab")
        val key = getId(url); val filter = listOf(FilterItem(-1, url.substringAfter('#', tabs(key).first())))
        return ListLinkHandler(url, getUrl(key, filter, emptyList()), key, filter, emptyList())
    }
}
class AlBadrSearchHandler : SearchQueryHandlerFactory() {
    private val modes = arrayOf(FilterItem(0, "الصوتيات"), FilterItem(1, "السلاسل"), FilterItem(2, "التصنيفات"))
    override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = "${AlBadrUrls.BASE}/search/?q=${AlBadrUrls.encode(query)}&mode=${contentFilter.orEmpty().firstOrNull()?.identifier ?: 0}"
    override fun getAvailableContentFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(0, "المحتوى", true, modes))).build()
    override fun getFilterItem(filterId: Int): FilterItem? = modes.getOrNull(filterId)
}
