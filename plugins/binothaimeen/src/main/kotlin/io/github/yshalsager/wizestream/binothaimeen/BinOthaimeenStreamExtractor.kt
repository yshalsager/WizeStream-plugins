/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binothaimeen

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.MultiInfoItemsCollector
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

class BinOthaimeenStreamExtractor(private val provider: BinOthaimeenService, handler: LinkHandler) : StreamExtractor(provider, handler) {
    private var row: JsonObject? = null
    private var name = ""
    private var audio = ""
    override fun onFetchPage(downloader: Downloader) {
        if (id.startsWith("audio/")) {
            row = provider.api.lesson(id.substringAfter('/'), downloader)
            name = row!!.title()
            audio = BinOthaimeenUrls.media(row!!["certificate_url"]) ?: throw ContentNotAvailableException("لا يوجد ملف MP3 مدعوم لهذا التسجيل")
        } else {
            audio = BinOthaimeenUrls.media(BinOthaimeenUrls.url(id)) ?: invalid("ملف صوتي غير صالح")
            name = "ملف صوتي — " + BinOthaimeenUrls.decode(audio.substringAfterLast('/').substringBeforeLast('.').replace("+", "%2B"))
        }
    }
    override fun getName() = name
    override fun getUrl() = BinOthaimeenUrls.url(id)
    override fun getOriginalUrl() = url
    override fun getUploaderName() = AUTHOR
    override fun getUploaderUrl() = BinOthaimeenUrls.BASE
    override fun getThumbnailUrl() = ""
    override fun getLength() = -1L
    override fun getViewCount() = row?.get("views")?.toString()?.toLongOrNull()?.takeIf { it >= 0 } ?: -1L
    override fun getStreamType() = StreamType.AUDIO_STREAM
    override fun getDescription() = Description(listOf(name, row?.let(::text).orEmpty(), "المصدر: $audio").filter(String::isNotBlank).joinToString("\n\n"), Description.PLAIN_TEXT)
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder().setId(id).setContent(audio, true).setMediaFormat(MediaFormat.MP3).build())
    override fun getVideoStreams() = emptyList<VideoStream>()
    override fun getVideoOnlyStreams() = emptyList<VideoStream>()
    override fun getRelatedItems(): MultiInfoItemsCollector = MultiInfoItemsCollector(serviceId).apply {
        addAll(listOf(provider.directory()))
        val sections = (row?.get("many_sections") as? JsonArray).orEmpty().filterIsInstance<JsonObject>().filter { it.getString("type") == "audio_library" }.distinctBy { it.recordId() }
        addAll(sections.take(8).map { if ((it["many_lessons_count"]?.toString()?.toIntOrNull() ?: 0) > 0) provider.playlistItem(it) else provider.sectionItem(it) })
    }
}
