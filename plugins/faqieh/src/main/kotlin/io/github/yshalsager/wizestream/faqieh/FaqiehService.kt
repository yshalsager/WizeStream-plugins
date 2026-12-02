/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.faqieh

import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.comments.CommentsExtractor
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import io.github.yshalsager.wizestream.shared.ArabicKioskList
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

class FaqiehService(id: Int, private val preferences: PluginPreferences) : StreamingService(id, "Faqieh", listOf(ServiceInfo.MediaCapability.AUDIO, ServiceInfo.MediaCapability.VIDEO)) {
    internal val api = FaqiehApi()
    internal val preferVideo get() = preferences.getBoolean("prefer_video")
    private val searchHandler = FaqiehSearchHandler()
    internal val topicQueries = mapOf(
        "Tafsir" to "تفسير", "Hadith" to "الحديث", "Fiqh" to "الفقه", "Seerah" to "السيرة",
        "Aqeedah" to "العقيدة", "Usul al-Fiqh" to "أصول الفقه", "Arabic" to "العربية", "Tazkiyah" to "تزكية"
    )

    internal val feedLabels = mapOf("Audio" to "الصوتيات", "Video" to "المرئيات", "Tafsir" to "التفسير", "Hadith" to "الحديث", "Fiqh" to "الفقه", "Seerah" to "السيرة", "Aqeedah" to "العقيدة", "Usul al-Fiqh" to "أصول الفقه", "Arabic" to "اللغة العربية", "Tazkiyah" to "التزكية")
    override fun getBaseUrl() = FaqiehUrls.BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = FaqiehUrls.ref(url)?.kind == "media"
        override fun getId(url: String) = FaqiehUrls.ref(url, preferVideo)?.takeIf { it.kind == "media" }?.key
            ?: throw ParsingException("Unsupported Faqieh recording URL")
        override fun getUrl(id: String) = FaqiehUrls.fromKey(id).takeIf { it.kind == "media" }?.url
            ?: throw ParsingException("Invalid Faqieh recording ID")
    }
    override fun getChannelLHFactory() = FaqiehListHandler(this, setOf("speakers", "channels"))
    override fun getChannelTabLHFactory() = FaqiehTabHandler(this)
    override fun getPlaylistLHFactory() = FaqiehListHandler(this, setOf("playlists"))
    override fun getSearchQHFactory(): SearchQueryHandlerFactory = searchHandler
    override fun getSearchExtractor(handler: SearchQueryHandler) = FaqiehSearchExtractor(this, handler)
    override fun getChannelExtractor(handler: ListLinkHandler) = if (FaqiehUrls.directoryKey(handler.id) != null)
        FaqiehDirectoryExtractor(this, handler) else FaqiehChannelExtractor(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = if (FaqiehUrls.directoryKey(handler.id) != null)
        FaqiehDirectoryTabExtractor(this, handler) else FaqiehChannelTabExtractor(this, handler)
    override fun getPlaylistExtractor(handler: ListLinkHandler) = FaqiehPlaylistExtractor(this, handler)
    override fun getStreamExtractor(handler: LinkHandler): org.schabi.newpipe.extractor.stream.StreamExtractor {
        val ref = FaqiehUrls.fromKey(handler.id)
        // Keep YouTube ownership so its native transport and Listen/Video control remain available.
        val row = try { api.detail(ref, NewPipe.getDownloader(), fresh = true) } catch (error: java.io.IOException) {
            throw ExtractionException("Cannot load Faqieh recording", error)
        }
        val youtube = if (row.getBoolean("source_available", true)) FaqiehUrls.youtube(row.getString("source_url", null), ref.seconds) else null
        if (ref.video && youtube == null) throw ContentNotAvailableException("Faqieh video is unavailable for this recording")
        val cached = FaqiehUrls.file(row.getString("audio_url", null))
        if (cached == null && youtube == null) throw ContentNotAvailableException("Faqieh audio is unavailable for this recording")
        if (ref.video || cached == null) return NewPipe.getService("YouTube").getStreamExtractor(youtube!!)
        return FaqiehStreamExtractor(this, handler, row)
    }
    override fun getSuggestionExtractor() = object : SuggestionExtractor(this) {
        override fun suggestionList(query: String): List<String> {
            if (!searchable(query) || query.length > 500) return emptyList()
            val body = api.get("/search", mapOf("q" to query, "types" to "speakers,media"), NewPipe.getDownloader()).getObject("data")
            return listOf("speakers", "media").flatMap { body.getObject(it).rows("results") }.map { it.label() }.distinct().take(10)
        }
    }
    override fun getKioskList() = ArabicKioskList(this, feedLabels).apply {
        (listOf("Audio", "Video") + topicQueries.keys).forEach { name ->
            val homeUrl = "faqieh://home/${name.lowercase().replace(' ', '-')}"
            val factory = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(url: String) = url == homeUrl
                override fun getId(url: String) = if (onAcceptUrl(url)) name else throw ParsingException("Invalid Faqieh feed URL")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
                    if (id != name) throw ParsingException("Invalid Faqieh feed ID")
                    return homeUrl
                }
            }
            addKioskEntry({ _, _, _ -> FaqiehKioskExtractor(this@FaqiehService, factory.fromId(name), name) }, factory, name)
        }
        setDefaultKiosk("Audio")
    }
    override fun getCommentsLHFactory(): ListLinkHandlerFactory? = null
    override fun getCommentsExtractor(handler: ListLinkHandler): CommentsExtractor = throw ExtractionException("Faqieh does not provide comments")
    override fun getSubscriptionExtractor() = null
}

open class FaqiehListHandler(private val provider: FaqiehService, private val kinds: Set<String>) : ListLinkHandlerFactory() {
    override fun onAcceptUrl(url: String) = FaqiehUrls.ref(url)?.kind in kinds || "channels" in kinds && FaqiehUrls.directory(url) != null
    override fun getId(url: String) = FaqiehUrls.directory(url, provider.preferVideo)?.takeIf { "channels" in kinds }?.key
        ?: FaqiehUrls.ref(url, provider.preferVideo)?.takeIf { it.kind in kinds }?.key
        ?: throw ParsingException("Unsupported Faqieh collection URL")
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
        FaqiehUrls.directoryKey(id)?.takeIf { "channels" in kinds }?.url
            ?: FaqiehUrls.fromKey(id).takeIf { it.kind in kinds }?.url ?: throw ParsingException("Invalid Faqieh collection ID")
}

class FaqiehTabHandler(provider: FaqiehService) : FaqiehListHandler(provider, setOf("speakers", "channels")) {
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
        val directory = FaqiehUrls.directoryKey(id)
        val tab = contentFilter.orEmpty().firstOrNull()?.name ?: directory?.tab ?: "tracks"
        if (if (directory != null) tab != directory.tab else tab !in FaqiehUrls.tabs) throw ParsingException("Unsupported Faqieh tab")
        return "${super.getUrl(id, emptyList(), emptyList())}#$tab"
    }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        if (!onAcceptUrl(url)) throw ParsingException("Unsupported Faqieh tab URL")
        val id = getId(url)
        val filters = listOf(FilterItem(-1, FaqiehUrls.uri(url)?.fragment ?: FaqiehUrls.directoryKey(id)?.tab ?: "tracks"))
        return ListLinkHandler(url, getUrl(id, filters, emptyList()), id, filters, emptyList())
    }
}

internal class FaqiehSearchHandler : SearchQueryHandlerFactory() {
    private val modes = arrayOf("الصوتيات", "المرئيات", "العلماء", "القنوات", "قوائم التشغيل", "نصوص الصوتيات", "نصوص المرئيات")
        .mapIndexed { index, name -> FilterItem(index, name) }.toTypedArray()
    override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
        val mode = contentFilter.orEmpty().firstOrNull()?.identifier ?: 0
        if (mode !in modes.indices || query.length > 500) throw ParsingException("Invalid Faqieh search")
        return "faqieh://search?q=${FaqiehUrls.encode(query)}&mode=$mode"
    }
    override fun getAvailableContentFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(0, "المحتوى", true, modes))).build()
    override fun getFilterItem(filterId: Int): FilterItem? = modes.getOrNull(filterId)
}
