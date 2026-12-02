/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.mp3quran

import com.grack.nanojson.JsonObject
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.comments.CommentsExtractor
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import io.github.yshalsager.wizestream.shared.ArabicKioskList
import io.github.yshalsager.wizestream.shared.ARABIC_SURAHS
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

internal val MODES = listOf("tracks" to "الصوتيات", "radios" to "الإذاعات", "tv" to "البث المباشر", "tafsir" to "التفاسير", "videos" to "المرئيات", "reciters" to "القراء", "playlists" to "المصاحف والقوائم")
internal val HOMES = linkedMapOf("Radios" to "radios", "Recitations" to "recitations", "Recent reads" to "recent", "Tafsir" to "tafsir", "Videos" to "videos", "Live TV" to "tv")
internal fun tabs(ref: Mp3Ref): List<String> = when (ref.kind) {
    "directory/reciters" -> listOf(ChannelTabs.CHANNELS)
    "directory/tafasir", "directory/videos" -> listOf(ChannelTabs.PLAYLISTS)
    else -> listOf(ChannelTabs.TRACKS, ChannelTabs.VIDEOS, ChannelTabs.PLAYLISTS)
}
internal val HOME_LABELS = mapOf("Radios" to "الإذاعات", "Recitations" to "التلاوات", "Recent reads" to "أحدث التلاوات", "Tafsir" to "التفاسير", "Videos" to "المرئيات", "Live TV" to "البث المباشر")
class Mp3QuranPlugin : WizeStreamPlugin {
    override fun createService(serviceId: Int, context: WizeStreamPluginContext): StreamingService = Mp3QuranService(serviceId, context.getPreferences())
}
class Mp3QuranService(id: Int, private val preferences: PluginPreferences) : StreamingService(id, "MP3Quran", listOf(ServiceInfo.MediaCapability.AUDIO, ServiceInfo.MediaCapability.VIDEO)) {
    internal val api = Mp3QuranApi()
    internal val catalog = Mp3QuranCatalog(preferences, api)
    internal val language get() = preferences.getString("language")?.trim()?.lowercase(java.util.Locale.ROOT)?.takeIf { it in LANGUAGES } ?: "ar"
    internal val ayahText get() = preferences.getBoolean("ayah_text")
    override fun getBaseUrl() = Mp3QuranUrls.BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = Mp3QuranUrls.ref(url)?.stream == true || Mp3QuranUrls.direct(url) != null
        override fun getId(url: String): String = Mp3QuranUrls.ref(url)?.takeIf { it.stream }?.key
            ?: Mp3QuranUrls.direct(url)?.let { "direct/${Mp3QuranUrls.encode(it)}" } ?: bad("unsupported stream URL")
        override fun getUrl(id: String): String = if (id.startsWith("direct/")) {
            try { Mp3QuranUrls.direct(Mp3QuranUrls.decode(id.removePrefix("direct/"))) ?: bad("invalid media URL") } catch (_: IllegalArgumentException) { bad("invalid media URL") }
        } else Mp3QuranUrls.key(id).takeIf { it.stream }?.url ?: bad("invalid stream ID")
    }
    override fun getChannelLHFactory() = Mp3QuranListHandler(false)
    override fun getChannelTabLHFactory() = Mp3QuranTabHandler()
    override fun getPlaylistLHFactory() = Mp3QuranListHandler(true)
    override fun getStreamExtractor(handler: LinkHandler) = Mp3QuranStreamExtractor(this, handler)
    override fun getChannelExtractor(handler: ListLinkHandler) = Mp3QuranChannelExtractor(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = Mp3QuranTabExtractor(this, handler)
    override fun getPlaylistExtractor(handler: ListLinkHandler) = Mp3QuranPlaylistExtractor(this, handler)
    override fun getSearchQHFactory() = Mp3QuranSearchHandler(this)
    override fun getSearchExtractor(handler: SearchQueryHandler) = Mp3QuranSearchExtractor(this, handler)
    override fun getSuggestionExtractor() = object : SuggestionExtractor(this) {
        override fun suggestionList(query: String): List<String> {
            val q = fold(query)
            if (q.isEmpty()) return emptyList()
            val c = catalog.get(language, NewPipe.getDownloader())
            return (c.reciters.map { it.name } + c.surahs.map { "${it.value} (${it.key})" } + c.riwayat.values).filter { matches(it, q) }.distinct().take(10)
        }
    }
    override fun getKioskList() = ArabicKioskList(this, HOME_LABELS).apply {
        HOMES.forEach { (name, mode) ->
            val url = "mp3quran://home/$mode"
            val handler = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(value: String) = value == url
                override fun getId(value: String) = if (onAcceptUrl(value)) name else bad("unsupported home feed")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = if (id == name) url else bad("invalid home feed ID")
            }
            addKioskEntry({ _, _, _ -> Mp3QuranKioskExtractor(this@Mp3QuranService, handler.fromId(name), name, mode) }, handler, name)
        }
        setDefaultKiosk("Radios")
    }
    override fun getCommentsLHFactory(): ListLinkHandlerFactory? = null
    override fun getCommentsExtractor(handler: ListLinkHandler): CommentsExtractor = throw ExtractionException("MP3Quran does not expose comments")
    override fun getSubscriptionExtractor() = null
}
open class Mp3QuranListHandler(private val playlist: Boolean) : ListLinkHandlerFactory() {
    override fun onAcceptUrl(url: String) = Mp3QuranUrls.ref(url)?.let { if (playlist) it.playlist else it.channel } == true
    override fun getId(url: String) = Mp3QuranUrls.ref(url)?.takeIf { if (playlist) it.playlist else it.channel }?.key ?: bad("unsupported collection URL")
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = Mp3QuranUrls.key(id).takeIf { if (playlist) it.playlist else it.channel }?.url ?: bad("invalid collection ID")
}
class Mp3QuranTabHandler : Mp3QuranListHandler(false) {
    override fun getId(url: String) = super.getId(url.substringBefore('#'))
    override fun onAcceptUrl(url: String): Boolean {
        val ref = Mp3QuranUrls.ref(url.substringBefore('#'))?.takeIf { it.channel } ?: return false
        return '#' !in url || url.substringAfter('#') in tabs(ref)
    }
    override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?): String {
        val ref = Mp3QuranUrls.key(id)
        val tab = contentFilter.orEmpty().firstOrNull()?.name ?: tabs(ref).first()
        if (tab !in tabs(ref)) bad("unsupported channel tab")
        return "${super.getUrl(id, emptyList(), emptyList())}#$tab"
    }
    override fun fromUrl(url: String, baseUrl: String): ListLinkHandler {
        if (!onAcceptUrl(url)) bad("unsupported channel tab URL")
        val ref = Mp3QuranUrls.key(getId(url))
        val filters = listOf(FilterItem(-1, url.substringAfter('#', tabs(ref).first())))
        return ListLinkHandler(url, getUrl(ref.key, filters, emptyList()), ref.key, filters, emptyList())
    }
}
internal fun selection(filters: List<FilterItem>): Selection {
    var s = Selection()
    for (f in filters) s = when (val id = f.identifier) {
        1000, 1_000_000, 2_000_000, 3_000_000, 4_000_000 -> s
        in 1001..1114 -> s.copy(surah = id - 1000)
        in 1_000_001..1_999_999 -> s.copy(reciter = id - 1_000_000)
        in 2_000_001..2_999_999 -> s.copy(riwayah = id - 2_000_000)
        in 3_000_001..3_999_999 -> s.copy(videoType = id - 3_000_000)
        in 4_000_001..4_999_999 -> s.copy(tafsir = id - 4_000_000)
        else -> bad("invalid search filter")
    }
    return s
}
class Mp3QuranSearchHandler(private val provider: Mp3QuranService) : SearchQueryHandlerFactory() {
    private val modes = MODES.mapIndexed { i, item -> FilterItem(i, item.second) }.toTypedArray()
    override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) = "${Mp3QuranUrls.BASE}/search?q=${Mp3QuranUrls.encode(query)}&mode=${contentFilter.orEmpty().firstOrNull()?.identifier ?: 0}&filters=${sortFilter.orEmpty().joinToString(",") { it.identifier.toString() }}"
    override fun getAvailableContentFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(0, "المحتوى", true, modes))).build()
    private fun groups(includeVideoReciters: Boolean = true): List<FilterGroup> {
        val c = provider.catalog.snapshot(provider.language)
        fun group(id: Int, name: String, base: Int, entries: Map<Int, String>) = FilterGroup(id, name, true,
            (listOf(FilterItem(base, "الكل")) + entries.map { FilterItem(base + it.key, it.value) }).toTypedArray())
        fun names(path: String, label: String): Map<Int, String> {
            var rows = (provider.api.snapshot(path, provider.language) as? JsonObject)?.get(path)?.objects().orEmpty()
            if (path == "tafasir" && rows.isEmpty() && provider.language != "ar") rows = (provider.api.snapshot(path, "ar") as? JsonObject)?.get(path)?.objects().orEmpty()
            return rows.associate { it.number("id") to it.label(label) }
        }
        val reciters = (if (includeVideoReciters) names("videos", "reciter_name") else emptyMap()) + c?.reciters?.associate { it.id to it.name }.orEmpty()
        return listOf(group(10, "السورة", 1000, c?.surahs ?: ARABIC_SURAHS),
            group(11, "القارئ", 1_000_000, reciters),
            group(12, "الرواية", 2_000_000, c?.riwayat.orEmpty()), group(13, "نوع المرئيات", 3_000_000, names("video_types", "video_type")),
            group(14, "التفسير", 4_000_000, names("tafasir", "name")))
    }
    override fun getAvailableSortFilter(): Filter = Filter.Builder(groups().toTypedArray()).build()
    override fun getContentFilterSortFilterVariant(contentFilterId: Int): Filter {
        val ids = when (contentFilterId) { 0 -> setOf(10, 11, 12); 3 -> setOf(10, 14); 4 -> setOf(11, 13); 6 -> setOf(10, 11, 12, 13, 14); else -> emptySet() }
        return Filter.Builder(groups(contentFilterId == 4 || contentFilterId == 6).filter { it.identifier in ids }.toTypedArray()).build()
    }
    override fun getFilterItem(filterId: Int): FilterItem? = modes.getOrNull(filterId) ?: groups().flatMap { it.filterItems.toList() }.firstOrNull { it.identifier == filterId }
        ?: if (filterId in 1001..1114 || filterId in 1_000_001..4_999_999) FilterItem(filterId, "مرشح محفوظ $filterId") else null
}
