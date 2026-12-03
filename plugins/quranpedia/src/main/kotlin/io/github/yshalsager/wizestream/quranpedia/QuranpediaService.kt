/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranpedia

import io.github.yshalsager.wizestream.shared.ArabicKioskList
import java.net.URLEncoder
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.comments.CommentsExtractor
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ParsingException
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

internal const val BASE = "https://quranpedia.net"
internal const val LIBRARY = "المكتبة الصوتية"
internal const val FEED = "$BASE/reciters"
internal val feedLabels = linkedMapOf("library" to LIBRARY, "mujawwad" to "التلاوات المجوّدة", "narrations" to "الروايات الأخرى")
private val collectionLink = Regex("${Regex.escape(FEED)}#collection=([1-9][0-9]*)")
private val publicTrack = Regex("https://quranpedia\\.net/listen\\?(?:surah=([0-9]+)&recitation=([0-9]+)|recitation=([0-9]+)&surah=([0-9]+))")

internal data class Track(val collection: Int, val surah: Int) {
    val id get() = "$collection/$surah"
    val url get() = "$BASE/listen?surah=$surah&recitation=$collection"
    companion object {
        fun fromId(id: String): Track? = of(id.substringBefore('/'), id.substringAfter('/', ""))
        fun fromUrl(url: String): Track? {
            val m = publicTrack.matchEntire(url)?.groupValues ?: return null
            return if (m[1].isNotEmpty()) of(m[2], m[1]) else of(m[3], m[4])
        }
        private fun of(collection: String, surah: String): Track? {
            val id = collection.toIntOrNull()?.takeIf { it > 0 } ?: return null
            val number = surah.toIntOrNull()?.takeIf { it in 1..114 } ?: return null
            return Track(id, number)
        }
    }
}

internal fun playlistUrl(id: Int) = "$FEED#collection=$id"
internal fun List<Recitation>.collection(id: Int) = firstOrNull { it.id == id }
    ?: throw ContentNotAvailableException("Quranpedia collection unavailable")

class QuranpediaPlugin : WizeStreamPlugin {
    override fun createService(serviceId: Int, context: WizeStreamPluginContext): StreamingService = QuranpediaService(serviceId)
}

internal class QuranpediaService(id: Int) : StreamingService(id, "الموسوعة القرآنية", listOf(ServiceInfo.MediaCapability.AUDIO)) {
    internal val catalog = QuranpediaCatalog()
    override fun getBaseUrl() = BASE
    override fun getStreamLHFactory() = object : LinkHandlerFactory() {
        override fun onAcceptUrl(url: String) = Track.fromUrl(url) != null
        override fun getId(url: String) = Track.fromUrl(url)?.id ?: throw ParsingException("Unsupported Quranpedia recording URL")
        override fun getUrl(id: String) = Track.fromId(id)?.url ?: throw ParsingException("Unsupported Quranpedia recording ID")
    }
    override fun getPlaylistLHFactory() = object : ListLinkHandlerFactory() {
        private fun collectionId(url: String) = collectionLink.matchEntire(url)?.groupValues?.get(1)?.toIntOrNull()
        override fun onAcceptUrl(url: String) = collectionId(url) != null
        override fun getId(url: String) = collectionId(url)?.toString() ?: throw ParsingException("Unsupported Quranpedia playlist URL")
        override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
            id.toIntOrNull()?.takeIf { it > 0 }?.let(::playlistUrl) ?: throw ParsingException("Unsupported Quranpedia playlist ID")
    }
    override fun getSearchQHFactory(): SearchQueryHandlerFactory = QuranpediaSearchHandler
    override fun getSearchExtractor(handler: SearchQueryHandler) = QuranpediaSearch(this, handler)
    override fun getStreamExtractor(handler: LinkHandler) = QuranpediaStream(this, handler)
    override fun getPlaylistExtractor(handler: ListLinkHandler) = QuranpediaPlaylist(this, handler)
    override fun getChannelLHFactory() = QuranpediaReaderHandler(false)
    override fun getChannelTabLHFactory() = QuranpediaReaderHandler(true)
    override fun getChannelExtractor(handler: ListLinkHandler) = QuranpediaReaderChannel(this, handler)
    override fun getChannelTabExtractor(handler: ListLinkHandler) = QuranpediaReaderTab(this, handler)
    override fun getCommentsLHFactory() = null
    override fun getCommentsExtractor(handler: ListLinkHandler): CommentsExtractor = throw ContentNotAvailableException("No Quranpedia comments")
    override fun getSubscriptionExtractor() = null
    override fun getSuggestionExtractor() = null
    override fun getKioskList() = ArabicKioskList(this, feedLabels).apply {
        for (feed in feedLabels.keys) {
            val feedUrl = if (feed == "library") FEED else "$FEED?feed=$feed"
            val handler = object : ListLinkHandlerFactory() {
                override fun onAcceptUrl(url: String) = url == feedUrl
                override fun getId(url: String) = if (onAcceptUrl(url)) feed else throw ParsingException("Unsupported Quranpedia feed URL")
                override fun getUrl(id: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
                    if (id == feed) feedUrl else throw ParsingException("Unsupported Quranpedia feed ID")
            }
            addKioskEntry({ _, _, _ -> QuranpediaKiosk(this@QuranpediaService, handler.fromId(feed)) }, handler, feed)
        }
        setDefaultKiosk("library")
    }
}

internal object QuranpediaSearchHandler : SearchQueryHandlerFactory() {
    private val modes = arrayOf(FilterItem(0, "التلاوات"), FilterItem(1, "المصاحف"), FilterItem(2, "القراء"))
    override fun getAvailableContentFilter(): Filter = Filter.Builder(arrayOf(FilterGroup(0, "المحتوى", true, modes))).build()
    override fun getFilterItem(filterId: Int): FilterItem? = modes.getOrNull(filterId)
    override fun getUrl(query: String, contentFilter: List<FilterItem>?, sortFilter: List<FilterItem>?) =
        "$BASE/quran-search?q=${URLEncoder.encode(query, "UTF-8")}&mode=${contentFilter.orEmpty().firstOrNull()?.identifier ?: 0}"
}
