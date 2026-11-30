/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.comments.CommentsExtractor
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.kiosk.KioskList
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandlerFactory
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandlerFactory
import org.schabi.newpipe.extractor.plugin.PluginPreferences
import org.schabi.newpipe.extractor.search.filter.Filter
import org.schabi.newpipe.extractor.search.filter.FilterGroup
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.suggestion.SuggestionExtractor

class TilawatService internal constructor(id: Int, private val preferences: PluginPreferences, transport: TilawatTransport) : StreamingService(id, "Tilawat Al Haramain", listOf(ServiceInfo.MediaCapability.AUDIO, ServiceInfo.MediaCapability.VIDEO)) {
    constructor(id: Int, preferences: PluginPreferences) : this(id, preferences, TilawatHttpsTransport())
    internal val api = TilawatApi(transport)
    internal val preferVideo get() = preferences.getBoolean("prefer_video")
    private val searchHandler = TilawatSearchHandler(this)
    override fun getBaseUrl() = TilawatUrls.BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = TilawatUrls.ref(url)?.kind == "recording"
        override fun getId(url: String) = TilawatUrls.ref(url, preferVideo)?.takeIf { it.kind == "recording" }?.url ?: throw ParsingException("Unsupported Tilawat recording URL")
        override fun getUrl(id: String) = TilawatUrls.requireRef(id).takeIf { it.kind == "recording" }?.url ?: throw ParsingException("Invalid Tilawat recording ID")
    }
    override fun getChannelLHFactory() = TilawatListHandler(this, "channel")
    override fun getPlaylistLHFactory() = TilawatListHandler(this, "playlist")
    override fun getChannelTabLHFactory() = TilawatTabHandler(this)
    override fun getSearchQHFactory(): SearchQueryHandlerFactory = searchHandler
    override fun getSearchExtractor(handler: SearchQueryHandler) = TilawatSearchExtractor(this, handler)
    override fun getChannelExtractor(url: String): ChannelExtractor {
        val youtube = NewPipe.getService("YouTube")
        // Host sparse-author actions can return a YouTube URL with the original plugin service ID.
        return if (youtube.channelLHFactory.acceptUrl(url)) youtube.getChannelExtractor(url)
        else super.getChannelExtractor(url)
    }
    override fun getChannelExtractor(handler: ListLinkHandler) = TilawatChannelExtractor(this, resolveReciter(handler, channelLHFactory))
    override fun getChannelTabExtractor(handler: ListLinkHandler) = TilawatTabExtractor(this, resolveReciter(handler, channelTabLHFactory))
    private fun resolveReciter(handler: ListLinkHandler, factory: ListLinkHandlerFactory): ListLinkHandler {
        val ref = TilawatUrls.requireRef(handler.id)
        if (ref.type != "reciter") return handler
        // Listing authors are plain text; resolve the real collection only when its link is opened.
        val parent = api.page(ref.copy(type = "site")).parent?.takeIf { it.path.startsWith("/quran/c/") }
            ?: throw ContentNotAvailableException("This recording has no public reciter collection")
        val url = ref.copy(path = parent.path, type = "site", seconds = 0).url
        return factory.fromQuery(url, handler.contentFilters, handler.sortFilter)
    }
    override fun getPlaylistExtractor(handler: ListLinkHandler) = TilawatPlaylistExtractor(this, handler)
    override fun getStreamExtractor(handler: LinkHandler): org.schabi.newpipe.extractor.stream.StreamExtractor {
        val ref = TilawatUrls.requireRef(handler.id)
        val data = try { api.page(ref, fresh = true) } catch (error: java.io.IOException) {
            throw ExtractionException("Cannot load Tilawat recording; retry later", error)
        }
        val youtube = data.youtube?.let { TilawatUrls.youtube(it, ref.seconds) }
        // Return YouTube's extractor, never copy its transport-specific streams into plugin DTOs.
        if (youtube != null && (ref.video || data.audio == null)) return NewPipe.getService("YouTube").getStreamExtractor(youtube)
        if (data.audio == null) throw ContentNotAvailableException("No supported public MP3 or YouTube source for this recording")
        return TilawatStreamExtractor(this, handler, data)
    }
    override fun getSuggestionExtractor() = object : SuggestionExtractor(this) {
        override fun suggestionList(query: String) = listOf("الفاتحة", "البقرة", "التراويح", "الفروض", "ياسر الدوسري", "بندر بليلة").filter { normalizeArabic(it).contains(normalizeArabic(query)) }.take(6)
    }
    override fun getKioskList() = object : KioskList(this) {
        override fun getExtractorByUrl(url: String, nextPage: Page?, localization: Localization?): TilawatKioskExtractor {
            val ref = TilawatUrls.ref(url)?.takeIf { it.kind == "feed" } ?: throw ParsingException("Invalid Tilawat feed URL")
            val name = "${ref.path.removePrefix("/").replaceFirstChar { it.uppercase() }} — ${ref.mosque.replaceFirstChar { it.uppercase() }}"
            return TilawatKioskExtractor(this@TilawatService, ListLinkHandler(url, ref.url, ref.url, emptyList(), emptyList()), name)
        }
    }.apply {
        for (mosque in TilawatUrls.mosques) for (feed in listOf("recent", "random")) {
            val name = "${feed.replaceFirstChar { it.uppercase() }} — ${mosque.replaceFirstChar { it.uppercase() }}"
            val factory = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(url: String) = TilawatUrls.ref(url)?.let { it.type == "feed" && it.path == "/$feed" && it.mosque == mosque } == true
                override fun getId(url: String) = if (onAcceptUrl(url)) name else throw ParsingException("Invalid Tilawat feed")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
                    if (id == name) TilawatUrls.Ref("/$feed", mosque, preferVideo, type = "feed").url else throw ParsingException("Invalid Tilawat feed ID")
            }
            addKioskEntry({ _, url, _ -> TilawatKioskExtractor(this@TilawatService,
                ListLinkHandler(url, url, url, emptyList(), emptyList()), name) }, factory, name)
        }
        setDefaultKiosk("Recent — Makkah")
    }
    override fun getCommentsLHFactory(): ListLinkHandlerFactory? = null
    override fun getCommentsExtractor(handler: ListLinkHandler): CommentsExtractor = throw ExtractionException("Tilawat does not provide comments")
    override fun getSubscriptionExtractor() = null
}

open class TilawatListHandler(private val provider: TilawatService, private val kind: String) : ListLinkHandlerFactory() {
    override fun onAcceptUrl(url: String) = TilawatUrls.ref(url)?.kind == kind
    override fun getId(url: String) = TilawatUrls.ref(url, provider.preferVideo)?.takeIf { it.kind == kind }?.url ?: throw ParsingException("Unsupported Tilawat collection URL")
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = TilawatUrls.requireRef(id).takeIf { it.kind == kind }?.url ?: throw ParsingException("Invalid Tilawat collection ID")
}
class TilawatTabHandler(provider: TilawatService) : TilawatListHandler(provider, "channel") {
    override fun onAcceptUrl(url: String) = url.substringAfter('#', "tracks") in listOf("channels", "tracks", "playlists") && super.onAcceptUrl(url.substringBefore('#'))
    override fun getId(url: String) = super.getId(url.substringBefore('#'))
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
        val tab = contentFilter.orEmpty().singleOrNull()?.name ?: "tracks"
        if (tab !in listOf("channels", "tracks", "playlists")) throw ParsingException("Invalid Tilawat tab")
        return "${super.getUrl(id, emptyList(), emptyList())}#$tab"
    }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        if (!onAcceptUrl(url)) throw ParsingException("Unsupported Tilawat tab URL")
        val filters = listOf(FilterItem(-1, url.substringAfter('#', "tracks")))
        return ListLinkHandler(url, getUrl(getId(url), filters, emptyList()), getId(url), filters, emptyList())
    }
}
internal class TilawatSearchHandler(private val provider: TilawatService) : SearchQueryHandlerFactory() {
    private val modes = arrayOf(FilterItem(0, "Recordings"), FilterItem(1, "Collections"))
    private val sections = arrayOf(FilterItem(100, "All sections")) + TilawatUrls.sections.values.mapIndexed { i, name -> FilterItem(101 + i, name) }
    private val mosques = arrayOf(FilterItem(200, "Makkah"), FilterItem(201, "Madinah"))
    override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
        val mode = contentFilter.orEmpty().singleOrNull()?.identifier ?: 0
        val filters = sortFilter.orEmpty().map { it.identifier }
        if (query.length > 500 || contentFilter.orEmpty().size > 1 || mode !in 0..1 || filters.any { it !in 100..104 && it !in 200..201 } || filters.count { it in 100..104 } > 1 || filters.count { it in 200..201 } > 1) throw ParsingException("Invalid Tilawat search filters")
        return "tilawatalharamain://search?q=${TilawatUrls.encode(query)}&mode=$mode&section=${filters.firstOrNull { it in 100..104 } ?: 100}&mosque=${filters.firstOrNull { it in 200..201 } ?: 200}&video=${provider.preferVideo}"
    }
    override fun getAvailableContentFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(0, "Content", true, modes))).build()
    override fun getAvailableSortFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(1, "Section", true, sections), FilterGroup(2, "Mosque", true, mosques))).build()
    override fun getContentFilterSortFilterVariant(contentFilterId: Int) = availableSortFilter
    override fun getFilterItem(filterId: Int): FilterItem? = (modes.toList() + sections + mosques).firstOrNull { it.identifier == filterId }
}
