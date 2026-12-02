/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import java.security.MessageDigest
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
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

internal fun fingerprint(rows: List<InfoItem>): String = MessageDigest.getInstance("SHA-256").digest(
    rows.joinToString("\n") { "${it.infoType}:${it.serviceId}:${it.url}:${it.name}" }.toByteArray(Charsets.UTF_8)
).joinToString("") { "%02x".format(it) }

internal fun <T : InfoItem> paginate(rows: List<T>, owner: String, page: Page?): InfoItemsPage<T> {
    val fingerprint = fingerprint(rows)
    val offset = if (page == null) 0 else {
        if (page.url != owner) throw ParsingException("Foreign Tilawat continuation")
        val match = Regex("([1-9][0-9]{0,6}):([a-f0-9]{64})").matchEntire(page.id.orEmpty()) ?: throw ParsingException("Invalid Tilawat continuation")
        if (match.groupValues[2] != fingerprint) throw ParsingException("Tilawat list changed; refresh required")
        match.groupValues[1].toInt().takeIf { it % 24 == 0 && it < rows.size } ?: throw ParsingException("Invalid Tilawat page boundary")
    }
    val end = minOf(rows.size, offset + 24)
    return InfoItemsPage(rows.subList(offset, end), if (end < rows.size) Page(owner, "$end:$fingerprint") else null, emptyList())
}
internal fun TilawatService.track(row: TilawatRow, ref: TilawatUrls.Ref) = StreamInfoItem(serviceId,
    ref.copy(path = row.path, type = "site").url, row.name, StreamType.AUDIO_STREAM).apply {
    thumbnailUrl = row.image
    duration = -1
    uploaderName = row.author.ifBlank { "تلاوات الحرمين" }
    uploaderUrl = when {
        row.author.isBlank() -> ref.copy(path = "/", type = "site", seconds = 0).url
        row.path.startsWith("/quran/") -> ref.copy(path = row.path, type = "reciter", seconds = 0).url // shortcut: follow/unfollow on the opened page until host menus resolve aliases.
        else -> ""
    }
}
internal fun TilawatService.channel(row: TilawatRow, ref: TilawatUrls.Ref) = ChannelInfoItem(serviceId,
    ref.copy(path = row.path, type = "site", seconds = 0).url, row.name).apply {
    thumbnailUrl = TilawatUrls.ICON
    streamCount = row.count
    subscriberCount = -1
}
internal fun TilawatService.directories(ref: TilawatUrls.Ref): List<ChannelInfoItem> {
    val city = TilawatUrls.mosqueNames.getValue(ref.mosque)
    return (listOf(TilawatRow("/", "تصفح $city")) + TilawatUrls.browseSections.map { (id, name) -> TilawatRow("/$id", "$name — $city") }).map { channel(it, ref) }
}
internal fun TilawatService.mainEntries(ref: TilawatUrls.Ref): List<ChannelInfoItem> {
    val cities = TilawatUrls.mosques.map { directories(ref.copy(mosque = it)) }
    return cities.map { it.first() } + cities.flatMap { it.drop(1) }
}
internal fun TilawatService.browse(ref: TilawatUrls.Ref): TilawatPage {
    val city = TilawatUrls.mosqueNames.getValue(ref.mosque)
    if (ref.path == "/") return TilawatPage("تصفح $city", emptyList(), TilawatUrls.browseSections.map { (id, name) -> TilawatRow("/$id", name) })
    val data = api.page(ref)
    val sectionName = TilawatUrls.sections[ref.path.removePrefix("/")]
    return if (sectionName == null) data else data.copy(name = "$sectionName — $city")
}
internal fun TilawatService.selfPlaylist(ref: TilawatUrls.Ref, data: TilawatPage) = PlaylistInfoItem(serviceId,
    ref.copy(type = "playlist").url, data.name).apply {
    thumbnailUrl = TilawatUrls.ICON
    uploaderName = "تلاوات الحرمين"
    uploaderUrl = ref.copy(type = "site").url
    streamCount = data.tracks.size.toLong()
}

class TilawatKioskExtractor(private val provider: TilawatService, handler: ListLinkHandler, kiosk: String) : KioskExtractor<StreamInfoItem>(provider, handler, kiosk) {
    private val ref = TilawatUrls.requireRef(handler.id)
    private lateinit var rows: List<StreamInfoItem>
    override fun getName() = TILAWAT_FEED_LABELS[id] ?: id
    override fun onFetchPage(downloader: Downloader) { rows = provider.api.page(ref).tracks.map { provider.track(it, ref) } }
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return paginate(rows, ref.url, null) }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); return paginate(rows, ref.url, page) }
}
class TilawatChannelExtractor(private val provider: TilawatService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    private val ref = TilawatUrls.requireRef(handler.id)
    private lateinit var data: TilawatPage
    override fun onFetchPage(downloader: Downloader) { data = provider.browse(ref) }
    override fun getName() = data.name
    override fun getAvatarUrl() = TilawatUrls.ICON
    override fun getDescription() = "تلاوات الحرمين — ${TilawatUrls.mosqueNames.getValue(ref.mosque)}. تصفح المحتوى من التبويبات، وتابع الصفحة لإضافتها إلى الصفحة الرئيسية."
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getParentChannelName() = data.parent?.name
    override fun getParentChannelUrl() = data.parent?.let { ref.copy(path = it.path).url }
    override fun getTabs() = buildList {
        if (data.categories.isNotEmpty()) add("channels")
        if (data.tracks.isNotEmpty() || data.categories.isEmpty()) add("tracks")
        if (ref.path.contains("/c/") && data.tracks.isNotEmpty()) add("playlists")
    }.map { provider.channelTabLHFactory.fromQuery(ref.url, listOf(FilterItem(-1, it)), emptyList()) }
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return paginate(data.tracks.map { provider.track(it, ref) }, ref.url, null) }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); return paginate(provider.browse(ref).tracks.map { provider.track(it, ref) }, ref.url, page) }
}
class TilawatTabExtractor(private val provider: TilawatService, handler: ListLinkHandler) : ChannelTabExtractor(provider, handler) {
    private val ref = TilawatUrls.requireRef(handler.id)
    private lateinit var rows: List<InfoItem>
    override fun onFetchPage(downloader: Downloader) {
        val data = provider.browse(ref)
        rows = when (tab) {
            "channels" -> data.categories.map { provider.channel(it, ref) }
            "tracks" -> data.tracks.map { provider.track(it, ref) }
            "playlists" -> if (ref.path.contains("/c/") && data.tracks.isNotEmpty()) listOf(provider.selfPlaylist(ref, data)) else emptyList()
            else -> throw ParsingException("Unsupported Tilawat tab")
        }
    }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return paginate(rows, url, null) }
    override fun getPage(page: Page): InfoItemsPage<InfoItem> { fetchPage(); return paginate(rows, url, page) }
}
class TilawatPlaylistExtractor(private val provider: TilawatService, handler: ListLinkHandler) : PlaylistExtractor(provider, handler) {
    private val ref = TilawatUrls.requireRef(handler.id)
    private lateinit var data: TilawatPage
    override fun onFetchPage(downloader: Downloader) {
        data = provider.api.page(ref)
        if (data.tracks.isEmpty() && data.categories.isNotEmpty()) throw ParsingException("No direct recordings here; open this parent category as a browse channel")
    }
    override fun getName() = data.name
    override fun getThumbnailUrl() = TilawatUrls.ICON
    override fun getUploaderName() = data.parent?.name ?: "تلاوات الحرمين"
    override fun getUploaderUrl() = ref.copy(path = data.parent?.path ?: ref.path, type = "site", seconds = 0).url
    override fun getUploaderAvatarUrl() = TilawatUrls.ICON
    override fun isUploaderVerified() = false
    override fun getStreamCount() = data.tracks.size.toLong()
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return paginate(data.tracks.map { provider.track(it, ref) }, ref.url, null) }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); data = provider.api.page(ref); return paginate(data.tracks.map { provider.track(it, ref) }, ref.url, page) }
}
class TilawatSearchExtractor(private val provider: TilawatService, handler: SearchQueryHandler) : SearchExtractor(provider, handler) {
    private val uri = TilawatUrls.uri(handler.url) ?: throw ParsingException("Invalid Tilawat search")
    private val params = TilawatUrls.params(uri)
    init {
        if (uri.scheme != "tilawatalharamain" || uri.rawAuthority != "search" || uri.rawPath != "" || uri.fragment != null ||
            params.keys != setOf("q", "mode", "section", "mosque", "video") || params["q"] != handler.searchString || handler.searchString.length > 500 ||
            params["mode"] !in setOf("0", "1") || params["section"] !in (100..104).map { it.toString() } ||
            params["mosque"] !in setOf("200", "201") || params["video"] !in setOf("true", "false")) throw ParsingException("Invalid Tilawat search state")
    }
    private val ref = TilawatUrls.Ref("/", if (params["mosque"] == "201") "madinah" else "makkah", params["video"] == "true")
    private val section = TilawatUrls.sections.keys.toList().getOrNull((params["section"]?.toIntOrNull() ?: 100) - 101)
    private val collections = params["mode"] == "1"
    private lateinit var rows: List<InfoItem>
    override fun onFetchPage(downloader: Downloader) {
        if (collections) {
            val directories = provider.directories(ref).filter { section == null || TilawatUrls.requireRef(it.url).path == "/$section" }
            val categories = (section?.let { listOf(it) } ?: TilawatUrls.sections.keys.toList()).flatMap { id ->
                provider.api.page(ref.copy(path = "/$id")).categories.map { provider.channel(it, ref) }
            }
            val query = normalizeArabic(searchString)
            rows = (directories + categories).filter {
                // Preserve saved section-name searches after relabeling the browse entries.
                val oldName = when (TilawatUrls.requireRef(it.url).path) {
                    "/quran" -> "المصحف"
                    "/miscellanies" -> "المزيد"
                    else -> ""
                }
                normalizeArabic("${it.name} $oldName").contains(query)
            }.distinctBy { it.url }
        } else {
            rows = if (searchString.isBlank()) emptyList() else provider.api.page(ref, searchString).tracks
                .filter { section == null || it.path.startsWith("/$section/") }.map { provider.track(it, ref) }
        }
    }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return paginate(rows, url, null) }
    override fun getPageInternal(page: Page): InfoItemsPage<InfoItem> { fetchPage(); return paginate(rows, url, page) }
}
