/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shawared

import org.schabi.newpipe.extractor.NewPipe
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
import org.schabi.newpipe.extractor.plugin.PluginPreferences
import org.schabi.newpipe.extractor.plugin.WizeStreamPlugin
import org.schabi.newpipe.extractor.plugin.WizeStreamPluginContext
import org.schabi.newpipe.extractor.search.filter.Filter
import org.schabi.newpipe.extractor.search.filter.FilterGroup
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.suggestion.SuggestionExtractor

class ShawaredPlugin : WizeStreamPlugin {
    override fun createService(serviceId: Int, context: WizeStreamPluginContext): StreamingService = ShawaredService(serviceId, context.getPreferences())
}

class ShawaredService(id: Int, preferences: PluginPreferences) : StreamingService(id, "Shawared", listOf(ServiceInfo.MediaCapability.AUDIO)) {
    internal val catalog = ShawaredCatalog(preferences)
    override fun getBaseUrl() = ShawaredUrls.BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = ShawaredUrls.track(url) != null
        override fun getId(url: String) = ShawaredUrls.track(url)?.key ?: throw ParsingException("Unsupported Shawared recording URL")
        override fun getUrl(id: String) = ShawaredUrls.trackKey(id).url
    }
    override fun getChannelLHFactory() = ShawaredChannelHandler()
    override fun getChannelTabLHFactory() = ShawaredChannelTabHandler()
    override fun getPlaylistLHFactory(): ListLinkHandlerFactory? = null
    override fun getPlaylistExtractor(handler: ListLinkHandler): org.schabi.newpipe.extractor.playlist.PlaylistExtractor = throw ExtractionException("Shawared has no public playlists")
    override fun getSearchQHFactory() = ShawaredSearchHandler()
    override fun getSearchExtractor(handler: SearchQueryHandler) = ShawaredSearchExtractor(this, handler)
    override fun getStreamExtractor(handler: LinkHandler) = ShawaredStreamExtractor(this, handler)
    override fun getChannelExtractor(handler: ListLinkHandler) = ShawaredChannelExtractor(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = ShawaredChannelTabExtractor(this, handler)
    override fun getSuggestionExtractor() = object : SuggestionExtractor(this) {
        override fun suggestionList(query: String): List<String> {
            val c = catalog.get(NewPipe.getDownloader())
            return (c.poems.map { it.title } + c.poets.values.map { it.name } + c.reciters.values.map { it.name })
                .filter { matches(it, query) }.distinct().take(10)
        }
    }
    override fun getKioskList() = ArabicKioskList(this, mapOf("Recent" to "أحدث القصائد")).apply {
        SHAWARED_FEEDS.forEach { feed ->
            val handler = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(url: String) = url == feed.url || (feed.key == "recent" && url == "${ShawaredUrls.BASE}/")
                override fun getId(url: String) = if (onAcceptUrl(url)) feed.name else throw ParsingException("Unsupported Shawared feed")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
                    if (id == feed.name) feed.url else throw ParsingException("Unknown Shawared feed")
            }
            addKioskEntry({ _, _, _ -> ShawaredKioskExtractor(this@ShawaredService, handler.fromId(feed.name), feed) }, handler, feed.name)
        }
        setDefaultKiosk("Recent")
    }
    override fun getCommentsLHFactory(): ListLinkHandlerFactory? = null
    override fun getCommentsExtractor(handler: ListLinkHandler): CommentsExtractor = throw ExtractionException("Shawared has no comments")
    override fun getSubscriptionExtractor() = null
}

internal fun channelTab(id: String) = if ('/' in id) ChannelTabs.TRACKS else ChannelTabs.CHANNELS
open class ShawaredChannelHandler : ListLinkHandlerFactory() {
    override fun getId(url: String) = ShawaredUrls.channel(url) ?: throw ParsingException("Unsupported Shawared channel URL")
    override fun onAcceptUrl(url: String) = ShawaredUrls.channel(url) != null
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = ShawaredUrls.channelUrl(id)
}
class ShawaredChannelTabHandler : ShawaredChannelHandler() {
    override fun onAcceptUrl(url: String): Boolean {
        val id = ShawaredUrls.channel(url.substringBefore('#')) ?: return false
        return '#' !in url || url.substringAfter('#') == channelTab(id)
    }
    override fun getId(url: String) = super.getId(url.substringBefore('#'))
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
        val tab = contentFilter.orEmpty().firstOrNull()?.name ?: channelTab(id)
        if (tab != channelTab(id)) throw ParsingException("Unsupported Shawared channel tab")
        return "${ShawaredUrls.channelUrl(id)}#$tab"
    }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        if (!onAcceptUrl(url)) throw ParsingException("Unsupported Shawared channel tab URL")
        val id = getId(url)
        val filters = listOf(FilterItem(-1, channelTab(id)))
        return ListLinkHandler(url, getUrl(id, filters, emptyList()), id, filters, emptyList())
    }
}
class ShawaredSearchHandler : SearchQueryHandlerFactory() {
    private val modes = arrayOf(FilterItem(0, "القصائد"), FilterItem(1, "الملقون"), FilterItem(2, "الشعراء"))
    override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
        "${ShawaredUrls.BASE}/search?q=${ShawaredUrls.encode(query)}&mode=${contentFilter.orEmpty().firstOrNull()?.identifier ?: 0}"
    override fun getAvailableContentFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(0, "المحتوى", true, modes))).build()
    override fun getFilterItem(filterId: Int): FilterItem? = modes.getOrNull(filterId)
}
