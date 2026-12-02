/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranicaudio

import java.net.URLEncoder
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.comments.CommentsExtractor
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.kiosk.KioskExtractor
import io.github.yshalsager.wizestream.shared.ArabicKioskList
import io.github.yshalsager.wizestream.shared.surahName
import org.schabi.newpipe.extractor.linkhandler.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandlerFactory
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandlerFactory
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.plugin.PluginPreferences
import org.schabi.newpipe.extractor.search.filter.Filter
import org.schabi.newpipe.extractor.search.filter.FilterGroup
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.suggestion.SuggestionExtractor

internal const val HOME_KIOSK = "Featured"
internal val KIOSKS = linkedMapOf(HOME_KIOSK to null, "Recitations" to 1, "Haramain Taraweeh" to 2, "Non-Hafs Recitations" to 3, "With Translations" to 4)

internal val KIOSK_LABELS = mapOf("Featured" to "المكتبة الصوتية", "Recitations" to "التلاوات", "Haramain Taraweeh" to "تراويح الحرمين", "Non-Hafs Recitations" to "الروايات الأخرى", "With Translations" to "التلاوات مع الترجمة")

class QuranicAudioService(id: Int, preferences: PluginPreferences) :
    StreamingService(id, "QuranicAudio", listOf(ServiceInfo.MediaCapability.AUDIO)) {
    internal val catalog = QuranicAudioCatalog(preferences)
    internal val files = QuranicAudioFiles()
    private val searchHandler = QuranicAudioSearchHandler(this)

    override fun getBaseUrl() = QuranicAudioUrls.BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = QuranicAudioUrls.track(url) != null
        override fun getId(url: String) = QuranicAudioUrls.track(url)?.id ?: throw ParsingException("Unsupported QuranicAudio stream URL")
        override fun getUrl(id: String) = QuranicAudioUrls.trackId(id).url
    }
    override fun getChannelLHFactory() = QuranicAudioListHandler(false)
    override fun getChannelTabLHFactory() = QuranicAudioChannelTabHandler()
    override fun getPlaylistLHFactory() = QuranicAudioListHandler(true)
    override fun getSearchQHFactory(): SearchQueryHandlerFactory = searchHandler
    override fun getSearchExtractor(handler: SearchQueryHandler) = QuranicAudioSearchExtractor(this, handler)
    override fun getStreamExtractor(handler: LinkHandler) = QuranicAudioStreamExtractor(this, handler)
    override fun getChannelExtractor(handler: ListLinkHandler) = QuranicAudioChannelExtractor(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = QuranicAudioChannelTabExtractor(this, handler)
    override fun getPlaylistExtractor(handler: ListLinkHandler) = QuranicAudioPlaylistExtractor(this, handler)
    override fun getSuggestionExtractor() = object : SuggestionExtractor(this) {
        override fun suggestionList(query: String): List<String> {
            val q = normalize(query)
            val qaris = catalog.get(NewPipe.getDownloader())
            return (SECTIONS.values + qaris.flatMap { listOf(it.name, it.arabicName, it.path) } + (1..114).map { surahName(it) })
                .filter { it.isNotBlank() && normalize(it).contains(q) }.distinct().take(10)
        }
    }
    override fun getKioskList() = object : ArabicKioskList(this, KIOSK_LABELS) {
        // Existing v1 home tabs may still refer to the old root kiosk.
        override fun getExtractorById(id: String, page: Page?, localization: Localization?): KioskExtractor<*> =
            super.getExtractorById(if (id in listOf("root", "مختارات")) HOME_KIOSK else id, page, localization)
        override fun getListLinkHandlerFactoryByType(type: String): ListLinkHandlerFactory =
            super.getListLinkHandlerFactoryByType(if (type in listOf("root", "مختارات")) HOME_KIOSK else type)
    }.apply {
        KIOSKS.forEach { (kiosk, section) ->
            val feedUrl = if (section == null) QuranicAudioUrls.BASE else "quranicaudio://kiosk/$section"
            val handler = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(url: String) = if (section == null) QuranicAudioUrls.channelId(url) == "root" else url == feedUrl
                override fun getId(url: String): String = if (onAcceptUrl(url)) kiosk else throw ParsingException("Unsupported QuranicAudio feed URL")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
                    if (id != kiosk && !(section == null && id in listOf("root", "مختارات"))) throw ParsingException("Unknown QuranicAudio kiosk")
                    return feedUrl
                }
            }
            addKioskEntry({ _, _, _ -> QuranicAudioKioskExtractor(this@QuranicAudioService, handler.fromId(kiosk), kiosk, section) }, handler, kiosk)
        }
        setDefaultKiosk(HOME_KIOSK)
    }
    override fun getCommentsLHFactory(): ListLinkHandlerFactory? = null
    override fun getCommentsExtractor(handler: ListLinkHandler): CommentsExtractor = throw ExtractionException("QuranicAudio does not provide comments")
    override fun getSubscriptionExtractor() = null
}

open class QuranicAudioListHandler(private val playlist: Boolean) : ListLinkHandlerFactory() {
    override fun getId(url: String): String = (if (playlist) QuranicAudioUrls.playlistId(url) else QuranicAudioUrls.channelId(url))
        ?: throw ParsingException("Unsupported QuranicAudio URL")
    override fun onAcceptUrl(url: String) = (if (playlist) QuranicAudioUrls.playlistId(url) else QuranicAudioUrls.channelId(url)) != null
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
        if (playlist) QuranicAudioUrls.playlistUrl(id) else QuranicAudioUrls.channelUrl(id)
}

class QuranicAudioChannelTabHandler : QuranicAudioListHandler(false) {
    override fun getId(url: String) = super.getId(url.substringBefore('#'))
    override fun onAcceptUrl(url: String) = url.substringAfter('#', ChannelTabs.TRACKS) in listOf(ChannelTabs.TRACKS, ChannelTabs.PLAYLISTS) &&
        super.onAcceptUrl(url.substringBefore('#'))
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
        val tab = contentFilter.orEmpty().firstOrNull()?.name ?: ChannelTabs.TRACKS
        if (tab !in listOf(ChannelTabs.TRACKS, ChannelTabs.PLAYLISTS)) throw ParsingException("Unsupported QuranicAudio channel tab")
        return "${super.getUrl(id, emptyList(), emptyList())}#$tab"
    }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        if (!onAcceptUrl(url)) throw ParsingException("Unsupported QuranicAudio channel tab URL")
        val filters = listOf(FilterItem(-1, url.substringAfter('#', ChannelTabs.TRACKS)))
        return ListLinkHandler(url, getUrl(getId(url), filters, emptyList()), getId(url), filters, emptyList())
    }
}

internal class QuranicAudioSearchHandler(private val service: QuranicAudioService) : SearchQueryHandlerFactory() {
    private val modes = arrayOf(FilterItem(0, "التلاوات"), FilterItem(1, "القراء"), FilterItem(2, "المصاحف"))
    private val sections = arrayOf(FilterItem(100, "جميع الأقسام")) + SECTIONS.map { (id, name) -> FilterItem(100 + id, name) }
    private val surahs = arrayOf(FilterItem(1000, "جميع السور")) + (1..114).map { FilterItem(1000 + it, surahName(it)) }
    override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
        "${QuranicAudioUrls.BASE}/search?q=${URLEncoder.encode(query, "UTF-8")}" +
            "&mode=${contentFilter.orEmpty().firstOrNull()?.identifier ?: 0}" +
            "&filters=${sortFilter.orEmpty().joinToString(",") { it.identifier.toString() }}"

    override fun getAvailableContentFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(0, "المحتوى", true, modes))).build()
    override fun getAvailableSortFilter(): Filter {
        // shortcut: reciter choices need a loaded catalog; preload off-thread if the host adds async filter loading.
        val qaris = arrayOf(FilterItem(10000, "جميع القراء")) + service.catalog.snapshot().map { FilterItem(10000 + it.id, it.displayName) }
        return Filter.Builder(arrayOf(
            FilterGroup(10, "القسم", true, sections), FilterGroup(11, "السورة", true, surahs), FilterGroup(12, "القارئ", true, qaris)
        )).build()
    }
    override fun getContentFilterSortFilterVariant(contentFilterId: Int) = availableSortFilter
    override fun getFilterItem(filterId: Int): FilterItem? = when {
        filterId in 0..2 -> modes[filterId]
        filterId in 100..104 -> sections[filterId - 100]
        filterId in 1000..1114 -> surahs[filterId - 1000]
        filterId == 10000 -> FilterItem(10000, "جميع القراء")
        filterId > 10000 -> FilterItem(filterId, service.catalog.snapshot().find { it.id == filterId - 10000 }?.displayName ?: "القارئ ${filterId - 10000}")
        else -> null
    }
}
