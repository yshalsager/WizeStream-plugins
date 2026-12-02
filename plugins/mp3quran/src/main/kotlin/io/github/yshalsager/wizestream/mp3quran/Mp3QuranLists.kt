/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.mp3quran

import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelExtractor
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.kiosk.KioskExtractor
import org.schabi.newpipe.extractor.linkhandler.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.playlist.PlaylistExtractor
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.search.filter.FilterItem
import org.schabi.newpipe.extractor.stream.StreamInfoItem

internal val DIRECTORIES = mapOf("directory/reciters" to "تصفح القراء", "directory/tafasir" to "تصفح التفاسير", "directory/videos" to "تصفح مجموعات الفيديو")
internal fun Mp3QuranService.directoryItems() = DIRECTORIES.map { (kind, name) -> ChannelInfoItem(serviceId, Mp3Ref(kind).url, name).apply {
    subscriberCount = -1; streamCount = -1
    description = "تابع الدليل لإضافته إلى تبويبات الصفحة الرئيسية."
} }
internal fun Mp3QuranService.streamItem(item: Mp3Media) = StreamInfoItem(serviceId, item.ref.url, item.name, item.type).apply {
    uploaderName = item.ownerName; uploaderUrl = item.owner.url; thumbnailUrl = item.thumbnail; duration = -1; viewCount = -1
}
internal fun Mp3QuranService.reciter(ref: Mp3Ref, language: String, downloader: Downloader): Reciter {
    catalog.get(language, downloader).reciter(ref.ids.first())?.let { return it }
    val video = videos(language, downloader).firstOrNull { it.ref.ids.first() == ref.ids.first() } ?: unavailable()
    return Reciter(ref.ids.first(), video.ownerName, emptyList())
}
internal fun Mp3QuranService.item(ref: Mp3Ref, language: String, downloader: Downloader): InfoItem {
    if (ref.stream) return streamItem(media(ref, language, downloader))
    if (ref.kind == "reciter") {
        val r = reciter(ref, language, downloader)
        return ChannelInfoItem(serviceId, ref.url, r.name).apply { subscriberCount = -1; streamCount = r.moshafs.sumOf { it.surahs.size }.toLong() }
    }
    val c = catalog.get(language, downloader)
    var owner = Mp3Ref("root")
    var ownerName = "MP3Quran"
    var count = -1L
    val name = when (ref.kind) {
        "playlist/moshaf" -> {
            val r = c.reciter(ref.ids[0]) ?: unavailable(); val m = c.moshaf(r.id, ref.ids[1]) ?: unavailable()
            owner = Mp3Ref("reciter", listOf(r.id)); ownerName = r.name; count = m.surahs.size.toLong()
            "${r.name} — ${m.name}"
        }
        "playlist/tafsir" -> {
            val source = tafsirSources(language, downloader).second.firstOrNull { it.number("id") == ref.ids[0] } ?: unavailable()
            source.label()
        }
        "playlist/video-type" -> videoTypes(language, downloader)[ref.ids[0]] ?: unavailable()
        else -> unavailable()
    }
    return PlaylistInfoItem(serviceId, ref.url, name).apply { uploaderName = ownerName; uploaderUrl = owner.url; streamCount = count }
}
internal fun Mp3QuranService.collection(ref: Mp3Ref, language: String, downloader: Downloader): List<Mp3Ref> = when (ref.kind) {
    "playlist/moshaf" -> (catalog.get(language, downloader).moshaf(ref.ids[0], ref.ids[1]) ?: unavailable()).surahs.map { Mp3QuranUrls.track(ref.ids[0], ref.ids[1], it) }
    "playlist/tafsir" -> tafsirItems(language, ref.ids[0], downloader).map { it.ref }
    "playlist/video-type" -> {
        if (ref.ids[0] !in videoTypes(language, downloader)) unavailable()
        videos(language, downloader).filter { it.type == ref.ids[0] }.map { it.ref }
    }
    else -> unavailable()
}
internal fun Mp3QuranService.paged(refs: Sequence<Mp3Ref>, owner: String, page: Page?, language: String, downloader: Downloader): InfoItemsPage<InfoItem> {
    val prefix = "$owner#after="
    var selected = refs
    if (page != null) {
        if (!page.url.orEmpty().startsWith(prefix)) bad("invalid continuation owner")
        val parts = page.url.removePrefix(prefix).split("&language=")
        if (parts.size != 2 || parts[1] != language) bad("invalid continuation language")
        val anchor = try { Mp3QuranUrls.key(Mp3QuranUrls.decode(parts[0])) } catch (e: IllegalArgumentException) { bad("invalid continuation") }
        val iterator = refs.iterator()
        var found = false
        while (iterator.hasNext()) if (iterator.next() == anchor) { found = true; break }
        if (!found) bad("list changed; reopen it")
        selected = iterator.asSequence()
    }
    val batch = selected.take(25).toList()
    val visible = batch.take(24)
    return InfoItemsPage(visible.map { item(it, language, downloader) }, if (batch.size > 24) Page("$prefix${Mp3QuranUrls.encode(visible.last().key)}&language=$language") else null, emptyList())
}
internal fun pageLanguage(page: Page?, fallback: String): String {
    if (page == null) return fallback
    return page.url.orEmpty().substringAfterLast("&language=", "").takeIf { it in LANGUAGES } ?: bad("invalid continuation language")
}
class Mp3QuranKioskExtractor(private val provider: Mp3QuranService, handler: ListLinkHandler, name: String, private val mode: String) : KioskExtractor<InfoItem>(provider, handler, name) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    override fun getName() = HOME_LABELS[id] ?: id
    private fun load(page: Page?, downloader: Downloader): InfoItemsPage<InfoItem> {
        val lang = pageLanguage(page, provider.language); val core = provider.catalog.get(lang, downloader)
        return provider.paged(provider.references(mode, core, Selection(), "", downloader), url, page, lang, downloader)
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<InfoItem> = load(page, downloader)
}
class Mp3QuranSearchExtractor(private val provider: Mp3QuranService, handler: SearchQueryHandler) : SearchExtractor(provider, handler) {
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, downloader: Downloader): InfoItemsPage<InfoItem> {
        val lang = pageLanguage(page, provider.language); val c = provider.catalog.get(lang, downloader)
        val mode = MODES.getOrNull(linkHandler.contentFilters.firstOrNull()?.identifier ?: 0)?.first ?: bad("invalid search mode")
        val filters = selection(linkHandler.sortFilter.orEmpty())
        val result = provider.paged(provider.references(mode, c, filters, searchString, downloader), url, page, lang, downloader)
        val shortcut = when (mode) { "reciters" -> "directory/reciters"; "playlists" -> "directory/tafasir"; else -> null }
        return if (page == null && shortcut != null) InfoItemsPage(provider.directoryItems().filter { it.url == Mp3Ref(shortcut).url } + result.items, result.nextPage, result.errors) else result
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getInitialPageInternal(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPageInternal(page: Page): InfoItemsPage<InfoItem> = load(page, downloader)
}
class Mp3QuranChannelExtractor(private val provider: Mp3QuranService, handler: ListLinkHandler) : ChannelExtractor(provider, handler) {
    private val ref = Mp3QuranUrls.key(handler.id)
    private var name = "MP3Quran"
    private var description = "التلاوات والتفاسير والمرئيات والبث المباشر. تابع الأدلة لإضافتها إلى تبويبات الصفحة الرئيسية."
    override fun onFetchPage(downloader: Downloader) {
        if (ref.kind == "reciter") {
            val r = provider.reciter(ref, provider.language, downloader)
            name = r.name; description = r.moshafs.joinToString("\n") { "${it.name}: ${it.surahs.size} سورة" }
        } else name = DIRECTORIES[ref.kind]?.let { "MP3Quran — $it" } ?: "MP3Quran"
    }
    override fun getName() = name
    override fun getDescription() = description
    override fun getAvatarUrl() = ""
    override fun getSubscriberCount() = UNKNOWN_SUBSCRIBER_COUNT
    override fun getTabs() = tabs(ref).map { provider.channelTabLHFactory.fromQuery(ref.key, listOf(FilterItem(-1, it)), emptyList()) }
}
class Mp3QuranTabExtractor(private val provider: Mp3QuranService, handler: ListLinkHandler) : ChannelTabExtractor(provider, handler) {
    private val ref = Mp3QuranUrls.key(handler.id)
    private var initial: InfoItemsPage<InfoItem> = InfoItemsPage.emptyPage()
    private fun load(page: Page?, downloader: Downloader): InfoItemsPage<InfoItem> {
        if (tab !in tabs(ref)) bad("invalid channel tab")
        val lang = pageLanguage(page, provider.language); val c = provider.catalog.get(lang, downloader)
        val refs = when (ref.kind) {
            "directory/reciters" -> provider.references("reciters", c, Selection(), "", downloader)
            "directory/tafasir" -> provider.tafsirSources(lang, downloader).second.asSequence().map { Mp3Ref("playlist/tafsir", listOf(it.number("id"))) }
            "directory/videos" -> provider.videoTypes(lang, downloader).keys.asSequence().map { Mp3Ref("playlist/video-type", listOf(it)) }
            else -> {
                val r = if (ref.kind == "reciter") provider.reciter(ref, lang, downloader) else null
                if (r != null && tab == ChannelTabs.PLAYLISTS) r.moshafs.asSequence().map { Mp3Ref("playlist/moshaf", listOf(r.id, it.id)) }
                else if (r != null && tab == ChannelTabs.TRACKS) r.moshafs.asSequence().flatMap { m -> m.surahs.asSequence().map { Mp3QuranUrls.track(r.id, m.id, it) } }
                else provider.references(when (tab) { ChannelTabs.TRACKS -> "tracks"; ChannelTabs.VIDEOS -> "videos"; else -> "playlists" }, c, Selection(reciter = r?.id), "", downloader)
            }
        }
        return provider.paged(refs, url, page, lang, downloader)
    }
    override fun onFetchPage(downloader: Downloader) { initial = load(null, downloader) }
    override fun getInitialPage(): InfoItemsPage<InfoItem> { assertPageFetched(); return initial }
    override fun getPage(page: Page): InfoItemsPage<InfoItem> = load(page, downloader)
}
class Mp3QuranPlaylistExtractor(private val provider: Mp3QuranService, handler: ListLinkHandler) : PlaylistExtractor(provider, handler) {
    private val ref = Mp3QuranUrls.key(handler.id)
    private lateinit var metadata: PlaylistInfoItem
    private var refs = emptyList<Mp3Ref>()
    private var language = "ar"
    override fun onFetchPage(downloader: Downloader) {
        language = provider.language
        metadata = provider.item(ref, language, downloader) as PlaylistInfoItem
        refs = provider.collection(ref, language, downloader)
    }
    override fun getName() = metadata.name
    override fun getUploaderName() = metadata.uploaderName
    override fun getUploaderUrl() = metadata.uploaderUrl
    override fun getUploaderAvatarUrl() = ""
    override fun getThumbnailUrl() = metadata.thumbnailUrl.orEmpty()
    override fun isUploaderVerified() = false
    override fun getStreamCount() = refs.size.toLong()
    private fun load(page: Page?): InfoItemsPage<StreamInfoItem> {
        val lang = pageLanguage(page, language)
        val result = provider.paged((if (page == null) refs else provider.collection(ref, lang, downloader)).asSequence(), url, page, lang, downloader)
        return InfoItemsPage(result.items.map { it as StreamInfoItem }, result.nextPage, result.errors)
    }
    override fun getInitialPage(): InfoItemsPage<StreamInfoItem> { assertPageFetched(); return load(null) }
    override fun getPage(page: Page): InfoItemsPage<StreamInfoItem> { fetchPage(); return load(page) }
}
