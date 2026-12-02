/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.faqieh

import com.grack.nanojson.JsonObject
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.kiosk.KioskExtractor
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.playlist.PlaylistExtractor
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

internal fun ownerRef(row: JsonObject, video: Boolean): FaqiehUrls.Ref? =
    row.rows("speakers").firstOrNull()?.let { FaqiehUrls.Ref("speakers", it.resourceId(), video) }
        ?: row.rows("channels").firstOrNull()?.let { FaqiehUrls.Ref("channels", it.resourceId(), video) }
internal fun ownerName(row: JsonObject): String = row.rows("speakers").firstOrNull()?.label()
    ?: row.rows("channels").firstOrNull()?.label() ?: "فقيه"

internal fun FaqiehService.mediaItem(row: JsonObject, video: Boolean, seconds: Long = 0): StreamInfoItem {
    val id = row.resourceId()
    val cached = FaqiehUrls.file(row.getString("audio_url", null))
    val youtube = if (row.getBoolean("source_available", true)) FaqiehUrls.youtube(row.getString("source_url", null), seconds) else null
    val external = youtube != null && (video || cached == null)
    val available = if (video) youtube != null else cached != null || youtube != null
    return StreamInfoItem(if (external) NewPipe.getService("YouTube").serviceId else serviceId,
        if (external) youtube else FaqiehUrls.Ref("media", id, video, seconds).url,
        row.label() + when { !available -> " [unavailable]"; external && !video -> " صوتي"; else -> "" },
        if (video || external) StreamType.VIDEO_STREAM else StreamType.AUDIO_STREAM).apply {
        duration = (row["duration"] as? Number)?.toLong()?.takeIf { it >= 0 } ?: -1L
        uploaderName = ownerName(row)
        if (external) {
            val youtubeId = NewPipe.getService("YouTube").streamLHFactory.getId(youtube)
            thumbnailUrl = "https://i.ytimg.com/vi/$youtubeId/hqdefault.jpg"
            // Foreign items must carry channel links belonging to their owning service.
            uploaderUrl = row.rows("channels").firstNotNullOfOrNull {
                val url = it.getString("source_url", "")
                val uri = FaqiehUrls.uri(url)
                url.takeIf { uri?.scheme == "https" && uri.port in listOf(-1, 443) && uri.host in setOf("www.youtube.com", "youtube.com") &&
                    NewPipe.getService("YouTube").channelLHFactory.acceptUrl(url) }
            } ?: ""
        } else {
            thumbnailUrl = row.image("thumbnail_urls")
            uploaderUrl = ownerRef(row, video)?.url ?: ""
        }
        textualUploadDate = row.getString("published_at", null)
    }
}

internal fun FaqiehService.entityItem(row: JsonObject, kind: String, video: Boolean): InfoItem {
    val ref = FaqiehUrls.Ref(kind, row.resourceId(), video)
    return if (kind == "playlists") PlaylistInfoItem(serviceId, ref.url, row.label()).apply {
        thumbnailUrl = row.image("thumbnail_urls")
        streamCount = (row["media_count"] as? Number)?.toLong()?.takeIf { it >= 0 } ?: -1L
        uploaderName = ownerName(row)
        uploaderUrl = ownerRef(row, video)?.url ?: ""
    } else ChannelInfoItem(serviceId, ref.url, row.label()).apply {
        thumbnailUrl = row.image(if (kind == "speakers") "image_urls" else "profile_urls")
        description = row.getString("bio", row.getString("description", ""))
        streamCount = (row["media_count"] as? Number)?.toLong()?.takeIf { it >= 0 } ?: -1L
        subscriberCount = -1
    }
}

internal fun pageNumber(page: Page?, owner: String, searching: Boolean): Int {
    if (page == null) return 1
    val prefix = "$owner#page="
    if (!page.url.orEmpty().startsWith(prefix)) throw ParsingException("Foreign Faqieh continuation")
    return page.url.removePrefix(prefix).toIntOrNull()?.takeIf { it >= 2 && (!searching || it <= 100) }
        ?: throw ParsingException("Invalid Faqieh continuation")
}
internal fun nextPage(owner: String, number: Int?): Page? = number?.let { Page("$owner#page=$it") }

internal fun <T : InfoItem> FaqiehService.collection(
    path: String, params: Map<String, String>, downloader: Downloader, owner: String, page: Page?, map: (JsonObject) -> T
): InfoItemsPage<T> {
    val searching = params["q"].orEmpty().isNotBlank()
    val number = pageNumber(page, owner, searching)
    val body = api.get(path, mapOf("per_page" to "24", "embed" to "speakers,channels,playlists", "page" to number.toString()) + params, downloader)
    val rows = body["data"] as? com.grack.nanojson.JsonArray ?: throw ParsingException("Missing Faqieh collection")
    return InfoItemsPage(rows.objects().map(map), nextPage(owner, api.next(body, number, searching)), emptyList())
}

class FaqiehSearchExtractor(private val provider: FaqiehService, handler: SearchQueryHandler) : SearchExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    private val mode = handler.contentFilters.firstOrNull()?.identifier ?: 0
    private val preferVideo = provider.preferVideo
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    private fun load(page: Page?, downloader: Downloader): InfoItemsPage<InfoItem> {
        if (searchString.length > 500) throw ParsingException("Faqieh queries are limited to 500 characters")
        if (searchString.isNotBlank() && !searchable(searchString)) return InfoItemsPage.emptyPage()
        if (mode !in 0..6) throw ParsingException("Unsupported Faqieh search mode")
        if (mode >= 5) {
            if (!searchable(searchString)) return InfoItemsPage.emptyPage()
            val number = pageNumber(page, url, true)
            val section = provider.api.get("/search", mapOf("q" to searchString, "types" to "transcripts", "page" to number.toString()), downloader)
                .getObject("data").getObject("transcripts") ?: throw ParsingException("Missing Faqieh transcript results")
            val next = continuationNumber(section["next_page"], number, true)
            val items = section.rows("results").map { hit ->
                val id = resourceId(hit["medium_id"])
                val time = transcriptTime(hit)
                StreamInfoItem(serviceId, FaqiehUrls.Ref("media", id, mode == 6, time).url,
                    "${hit.getString("formatted_timestamp", time.toString())} — ${hit.getString("medium_title", "فقيه")}",
                    if (mode == 6) StreamType.VIDEO_STREAM else StreamType.AUDIO_STREAM).apply {
                    shortDescription = hit.getString("content", "")
                    thumbnailUrl = FaqiehUrls.ICON
                    duration = -1
                }
            }
            return InfoItemsPage(items, nextPage(url, next), emptyList())
        }
        val kind = when (mode) { 2 -> "speakers"; 3 -> "channels"; 4 -> "playlists"; else -> "media" }
        val params = if (searchString.isBlank()) emptyMap() else mapOf("q" to searchString)
        val result = provider.collection("/$kind", params, downloader, url, page) {
            if (kind == "media") provider.mediaItem(it, mode == 1) else provider.entityItem(it, kind, preferVideo)
        }
        if (page != null || kind == "media") return result
        val browse = provider.directoryItems(preferVideo).first { FaqiehUrls.directory(it.url)!!.kind == kind }
        return InfoItemsPage(listOf(browse) + result.items, result.nextPage, result.errors)
    }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPageInternal(page: Page): InfoItemsPage<InfoItem> { fetchPage(); return load(page, downloader) }
}

class FaqiehKioskExtractor(private val provider: FaqiehService, handler: ListLinkHandler, kiosk: String) : KioskExtractor<StreamInfoItem>(provider, handler, kiosk) {
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    private val video = when (kiosk) { "Audio" -> false; "Video" -> true; else -> provider.preferVideo }
    private val query = provider.topicQueries[kiosk]
    override fun getName() = provider.feedLabels[id] ?: id
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    private fun load(page: Page?, downloader: Downloader) = provider.collection("/media", query?.let { mapOf("q" to it) }.orEmpty(), downloader, url, page) {
        provider.mediaItem(it, video)
    }
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); return load(page, downloader) }
}

class FaqiehChannelExtractor(private val provider: FaqiehService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    private val ref = FaqiehUrls.fromKey(handler.id)
    private lateinit var row: JsonObject
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    override fun onFetchPage(downloader: Downloader) { row = provider.api.detail(ref, downloader); initial = load(null, downloader) }
    private fun load(page: Page?, downloader: Downloader) = provider.collection("/media", mapOf("${ref.kind.removeSuffix("s")}_id" to ref.number.toString()), downloader, url, page) {
        provider.mediaItem(it, ref.video)
    }
    override fun getName() = row.label()
    override fun getAvatarUrl() = row.image(if (ref.kind == "speakers") "image_urls" else "profile_urls")
    override fun getDescription() = row.getString("bio", row.getString("description", ""))
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = (if (ref.video) listOf("videos", "tracks", "playlists") else listOf("tracks", "videos", "playlists")).map {
        provider.channelTabLHFactory.fromQuery(ref.key, listOf(FilterItem(-1, it)), emptyList())
    }
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); return load(page, downloader) }
}

class FaqiehChannelTabExtractor(private val provider: FaqiehService, handler: ListLinkHandler) : ChannelTabExtractor(provider, handler) {
    private val ref = FaqiehUrls.fromKey(handler.id)
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    private fun load(page: Page?, downloader: Downloader): InfoItemsPage<InfoItem> {
        if (tab !in FaqiehUrls.tabs) throw ParsingException("Unsupported Faqieh tab")
        val kind = if (tab == "playlists") "playlists" else "media"
        return provider.collection("/$kind", mapOf("${ref.kind.removeSuffix("s")}_id" to ref.number.toString()), downloader, url, page) {
            if (kind == "playlists") provider.entityItem(it, kind, ref.video) else provider.mediaItem(it, tab == "videos")
        }
    }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<InfoItem> { fetchPage(); return load(page, downloader) }
}

class FaqiehPlaylistExtractor(private val provider: FaqiehService, handler: ListLinkHandler) : PlaylistExtractor(provider, handler) {
    private val ref = FaqiehUrls.fromKey(handler.id)
    private lateinit var row: JsonObject
    private var initial: InfoItemsPage<StreamInfoItem> = InfoItemsPage.emptyPage()
    override fun onFetchPage(downloader: Downloader) { row = provider.api.detail(ref, downloader); initial = load(null, downloader) }
    private fun load(page: Page?, downloader: Downloader) = provider.collection("/media", mapOf("playlist_id" to ref.number.toString()), downloader, url, page) {
        provider.mediaItem(it, ref.video)
    }
    override fun getName() = row.label()
    override fun getThumbnailUrl() = row.image("thumbnail_urls")
    override fun getUploaderName() = ownerName(row)
    override fun getUploaderUrl() = ownerRef(row, ref.video)?.url ?: ""
    override fun getUploaderAvatarUrl() = FaqiehUrls.ICON
    override fun isUploaderVerified() = false
    override fun getStreamCount() = (row["media_count"] as? Number)?.toLong()?.takeIf { it >= 0 } ?: -1L
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); return load(page, downloader) }
}
