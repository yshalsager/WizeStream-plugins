/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.albadr

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.MultiInfoItemsCollector
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamType

class AlBadrStreamExtractor(private val provider: AlBadrService, handler: LinkHandler) : StreamExtractor(provider, handler) {
    private var identity = handler.id
    private lateinit var row: Lesson
    override fun onFetchPage(downloader: Downloader) {
        row = when {
            identity == "live/mixlr" -> {
                val live = provider.site.live(downloader) ?: throw ContentNotAvailableException("لا يوجد بث عام مباشر حالياً. الجدول: https://www.al-badr.net/streaming")
                Lesson("", live.title, live.url, description = "البث المباشر الرسمي للشيخ عبر Mixlr. https://albadrnet.mixlr.com/")
            }
            identity.startsWith("lesson/") -> provider.site.detail(identity.substringAfter('/'), downloader)
            identity.startsWith("media/") -> {
                val audio = AlBadrUrls.media(AlBadrUrls.url(identity)) ?: invalid("unsupported MP3")
                val known = provider.site.cachedLessons().firstOrNull { it.audio == audio }
                if (known != null) {
                    identity = known.key
                    provider.site.detail(known.slug, downloader)
                } else Lesson("", AlBadrUrls.decode(audio.substringAfterLast('/').substringBeforeLast('.')), audio)
            }
            else -> invalid("unsupported recording")
        }
    }
    override fun getName() = row.title
    override fun getId() = identity
    override fun getUrl() = AlBadrUrls.url(identity)
    override fun getOriginalUrl() = url
    override fun getUploaderName() = AUTHOR
    override fun getUploaderUrl() = AlBadrUrls.BASE
    override fun getThumbnailUrl() = ""
    override fun getLength() = -1L
    override fun getStreamType() = if (identity == "live/mixlr") StreamType.AUDIO_LIVE_STREAM else StreamType.AUDIO_STREAM
    override fun getDescription() = Description(listOf(row.title, row.description, row.series?.let { provider.site.seriesName(it) }.orEmpty(), "المصدر: ${row.audio}").filter(String::isNotBlank).joinToString("\n"), Description.PLAIN_TEXT)
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder().setId(identity).setContent(row.audio, true)
        .setMediaFormat(if (identity == "live/mixlr") null else MediaFormat.MP3).setCacheable(identity != "live/mixlr").build())
    override fun getVideoStreams() = emptyList<org.schabi.newpipe.extractor.stream.VideoStream>()
    override fun getVideoOnlyStreams() = emptyList<org.schabi.newpipe.extractor.stream.VideoStream>()
    override fun getRelatedItems(): MultiInfoItemsCollector = MultiInfoItemsCollector(serviceId).apply {
        addAll(listOf(provider.channelItem("categories"), provider.channelItem("series")))
        row.series?.let { id -> addAll(listOf(provider.seriesItem(Series(id, provider.site.seriesName(id) ?: SPECIAL[id] ?: "سلسلة $id")))) }
        val cached = provider.site.cachedLessons().filter { it.slug != row.slug && (row.series == null || it.series == row.series) }.take(12)
        addAll(cached.map(provider::lessonItem))
    }
}
