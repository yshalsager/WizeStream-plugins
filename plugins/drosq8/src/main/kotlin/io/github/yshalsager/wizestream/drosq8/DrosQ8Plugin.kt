/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.drosq8

import io.github.yshalsager.wizestream.shared.ArabicKioskList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.comments.CommentsExtractor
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
import org.schabi.newpipe.extractor.search.filter.FilterItem

internal const val DIRECTORY = "تصفح الأقسام"
internal const val LESSONS = "دروس الشيخ محمد هشام طاهري"
internal fun playlistUrl(id: String) = "${categoryUrl(id)}#playlist"

class DrosQ8Plugin : WizeStreamPlugin {
    override fun createService(serviceId: Int, context: WizeStreamPluginContext): StreamingService = DrosQ8Service(serviceId)
}

internal class DrosQ8Service(id: Int) : StreamingService(id, NAME, listOf(ServiceInfo.MediaCapability.AUDIO)) {
    override fun getBaseUrl() = BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = lessonId(url) != null || mediaUrl(url) != null
        override fun getId(url: String) = lessonId(url) ?: mediaUrl(url) ?: invalid("recording URL")
        override fun getUrl(id: String) = mediaUrl(id) ?: lessonUrl(id)
    }
    override fun getChannelLHFactory() = DrosListHandler("channel")
    override fun getChannelTabLHFactory() = DrosListHandler("tab")
    override fun getPlaylistLHFactory() = DrosListHandler("playlist")
    override fun getSearchQHFactory(): SearchQueryHandlerFactory = object : SearchQueryHandlerFactory() {
        override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = "$SEARCH?q=${encode(query)}"
        override fun getAvailableContentFilter(): Filter = Filter.Builder(emptyArray()).build()
    }
    override fun getSearchExtractor(handler: SearchQueryHandler) = DrosSearch(this, handler)
    override fun getStreamExtractor(handler: LinkHandler) = DrosStream(this, handler)
    override fun getChannelExtractor(handler: ListLinkHandler) = DrosChannel(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = DrosTab(this, handler)
    override fun getPlaylistExtractor(handler: ListLinkHandler) = DrosPlaylist(this, handler)
    override fun getSuggestionExtractor() = null
    override fun getCommentsLHFactory() = null
    override fun getCommentsExtractor(handler: ListLinkHandler): CommentsExtractor = invalid("comments")
    override fun getSubscriptionExtractor() = null
    override fun getKioskList() = ArabicKioskList(this, mapOf("lessons" to LESSONS)).apply {
        val handler = object : ListLinkHandlerFactory() {
            private val feed = "$BASE/cat/$FEATURED?feed=lessons"
            override fun onAcceptUrl(url: String) = url == feed
            override fun getId(url: String) = if (onAcceptUrl(url)) "lessons" else invalid("feed URL")
            override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
                if (id == "lessons") feed else invalid("feed ID")
        }
        addKioskEntry({ _, _, _ -> DrosFeed(this@DrosQ8Service, handler.fromId("lessons")) }, handler, "lessons")
        setDefaultKiosk("lessons")
    }
}

internal class DrosListHandler(private val kind: String) : ListLinkHandlerFactory() {
    private val tabs = listOf(ChannelTabs.CHANNELS, ChannelTabs.TRACKS, ChannelTabs.PLAYLISTS)
    private fun key(url: String): String? {
        val fragment = url.substringAfter('#', "")
        return when (kind) {
            "channel" -> categoryId(url)
            "playlist" -> if (fragment == "playlist") categoryId(url.substringBefore('#')) else null
            else -> if (fragment in tabs) categoryId(url.substringBefore('#')) else null
        }
    }
    override fun onAcceptUrl(url: String) = key(url) != null
    override fun getId(url: String) = key(url) ?: invalid("list URL")
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = when (kind) {
        "channel" -> categoryUrl(id)
        "playlist" -> playlistUrl(id)
        else -> "${categoryUrl(id)}#${contentFilter.orEmpty().firstOrNull()?.name?.takeIf { it in tabs } ?: invalid("tab")}"
    }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        val id = getId(url)
        val filters = if (kind == "tab") listOf(FilterItem(-1, url.substringAfter('#'))) else emptyList()
        return ListLinkHandler(url, getUrl(id, filters, emptyList()), id, filters, emptyList())
    }
}
