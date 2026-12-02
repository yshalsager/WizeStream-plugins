/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.sunnahwadeha

import org.schabi.newpipe.extractor.StreamingService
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

// shortcut: bundle category labels for an offline picker; refresh if the site's taxonomy changes.
internal val FEEDS = linkedMapOf("Recent" to null, "العقيدة" to 1, "الحديث" to 13, "التفسير" to 11, "الفقه" to 2, "السيرة" to 4, "الرقائق والزهد" to 3)
class SunnahWadehaPlugin : WizeStreamPlugin {
    override fun createService(serviceId: Int, context: WizeStreamPluginContext): StreamingService = SunnahWadehaService(serviceId)
}
class SunnahWadehaService(id: Int) : StreamingService(id, "Sunnah Wadeha", listOf(ServiceInfo.MediaCapability.AUDIO)) {
    internal val api = SunnahWadehaApi()
    override fun getBaseUrl() = SunnahWadehaUrls.BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = SunnahWadehaUrls.lesson(url) != null
        override fun getId(url: String) = SunnahWadehaUrls.lesson(url)?.toString() ?: throw ParsingException("Unsupported Sunnah Wadeha lesson")
        override fun getUrl(id: String) = SunnahWadehaUrls.lessonUrl(SunnahWadehaUrls.number(id))
    }
    override fun getChannelLHFactory() = SunnahWadehaChannelHandler()
    override fun getChannelTabLHFactory() = SunnahWadehaTabHandler()
    override fun getPlaylistLHFactory() = object : ListLinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = SunnahWadehaUrls.series(url) != null
        override fun getId(url: String) = SunnahWadehaUrls.series(url)?.toString() ?: throw ParsingException("Unsupported Sunnah Wadeha series")
        override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = SunnahWadehaUrls.seriesUrl(SunnahWadehaUrls.number(id))
    }
    override fun getStreamExtractor(handler: LinkHandler) = SunnahWadehaStreamExtractor(this, handler)
    override fun getPlaylistExtractor(handler: ListLinkHandler) = SunnahWadehaPlaylistExtractor(this, handler)
    override fun getChannelExtractor(handler: ListLinkHandler) = SunnahWadehaChannelExtractor(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = SunnahWadehaTabExtractor(this, handler)
    override fun getSearchQHFactory() = SunnahWadehaSearchHandler()
    override fun getSearchExtractor(handler: SearchQueryHandler) = SunnahWadehaSearchExtractor(this, handler)
    override fun getSuggestionExtractor() = object : SuggestionExtractor(this) {
        override fun suggestionList(query: String) = FEEDS.keys.filter { it != "Recent" && it.contains(query) }
    }
    override fun getKioskList() = ArabicKioskList(this, mapOf("Recent" to "أحدث الدروس")).apply {
        FEEDS.forEach { (name, category) ->
            val feedUrl = if (category == null) SunnahWadehaUrls.BASE else "sunnahwadeha://feed/$category"
            val handler = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(url: String) = url == feedUrl || (category == null && url == "$feedUrl/")
                override fun getId(url: String) = if (onAcceptUrl(url)) name else throw ParsingException("Unsupported Sunnah Wadeha feed")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
                    if (id == name) feedUrl else throw ParsingException("Unknown Sunnah Wadeha feed")
            }
            addKioskEntry({ _, _, _ -> SunnahWadehaKioskExtractor(this@SunnahWadehaService, handler.fromId(name), name, category) }, handler, name)
        }
        setDefaultKiosk("Recent")
    }
    override fun getCommentsLHFactory(): ListLinkHandlerFactory? = null
    override fun getCommentsExtractor(handler: ListLinkHandler): CommentsExtractor = throw ExtractionException("Sunnah Wadeha does not expose comments here")
    override fun getSubscriptionExtractor() = null
}
open class SunnahWadehaChannelHandler : ListLinkHandlerFactory() {
    override fun getId(url: String) = SunnahWadehaUrls.channel(url) ?: throw ParsingException("Unsupported Sunnah Wadeha channel")
    override fun onAcceptUrl(url: String) = SunnahWadehaUrls.channel(url) != null
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = SunnahWadehaUrls.channelUrl(id)
}
class SunnahWadehaTabHandler : SunnahWadehaChannelHandler() {
    override fun getId(url: String) = super.getId(url.substringBefore('#'))
    override fun onAcceptUrl(url: String): Boolean {
        val id = SunnahWadehaUrls.channel(url.substringBefore('#')) ?: return false
        return '#' !in url || url.substringAfter('#') in if (id == "root") listOf(ChannelTabs.TRACKS, ChannelTabs.PLAYLISTS) else listOf(ChannelTabs.PLAYLISTS)
    }
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
        val tab = contentFilter.orEmpty().firstOrNull()?.name ?: if (id == "root") ChannelTabs.TRACKS else ChannelTabs.PLAYLISTS
        val url = "${SunnahWadehaUrls.channelUrl(id)}#$tab"
        if (!onAcceptUrl(url)) throw ParsingException("Unsupported Sunnah Wadeha channel tab")
        return url
    }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        if (!onAcceptUrl(url)) throw ParsingException("Unsupported Sunnah Wadeha channel tab")
        val id = getId(url)
        val filters = listOf(FilterItem(-1, url.substringAfter('#', if (id == "root") ChannelTabs.TRACKS else ChannelTabs.PLAYLISTS)))
        return ListLinkHandler(url, getUrl(id, filters, emptyList()), id, filters, emptyList())
    }
}
class SunnahWadehaSearchHandler : SearchQueryHandlerFactory() {
    private val modes = arrayOf(FilterItem(0, "الصوتيات"), FilterItem(1, "شروح الكتب"))
    override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
        "${SunnahWadehaUrls.BASE}/search?q=${SunnahWadehaUrls.encode(query)}&mode=${contentFilter.orEmpty().firstOrNull()?.identifier ?: 0}"
    override fun getAvailableContentFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(0, "المحتوى", true, modes))).build()
    override fun getFilterItem(filterId: Int): FilterItem? = modes.getOrNull(filterId)
}
