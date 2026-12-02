/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.sunnahwadeha

import com.grack.nanojson.JsonObject
import org.schabi.newpipe.extractor.MultiInfoItemsCollector
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

class SunnahWadehaStreamExtractor(private val provider: SunnahWadehaService, handler: LinkHandler) : StreamExtractor(provider, handler) {
    private val lessonId = SunnahWadehaUrls.number(handler.id)
    private lateinit var row: JsonObject
    private lateinit var series: JsonObject
    override fun onFetchPage(downloader: Downloader) {
        row = provider.api.detail("lessons", lessonId, downloader)
        if (audioUrl(row) == null || audioFormat(row) == null) throw ContentNotAvailableException("Sunnah Wadeha lesson has no supported direct audio")
        series = row["series"] as JsonObject
    }
    override fun getName() = row.title()
    override fun getUrl() = SunnahWadehaUrls.lessonUrl(lessonId)
    override fun getOriginalUrl() = url
    override fun getUploaderName() = "السنة الواضحة"
    override fun getUploaderUrl() = SunnahWadehaUrls.BASE
    override fun getThumbnailUrl() = image(row)
    override fun getStreamType() = StreamType.AUDIO_STREAM
    override fun getLength() = -1L
    override fun getTextualUploadDate(): String? = row.getString("createdAt", null)
    override fun getDescription() = Description(
        listOf(plainText(row["description"]), series.title(), "المصدر: ${SunnahWadehaUrls.seriesUrl(series.recordId())}",
            "السنة الواضحة — الحقوق محفوظة لأصحابها.").filter(String::isNotBlank).joinToString("\n\n"), Description.PLAIN_TEXT
    )
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder().setId("audio-$lessonId")
        .setContent(audioUrl(row)!!, true).setMediaFormat(audioFormat(row)).setAudioLocale("ar").build())
    override fun getVideoStreams(): List<VideoStream> = emptyList()
    override fun getVideoOnlyStreams(): List<VideoStream> = emptyList()
    override fun getRelatedItems() = MultiInfoItemsCollector(serviceId).apply {
        addAll(listOfNotNull(provider.directory(), provider.seriesItem(series)))
        addAll(provider.api.cachedLessons().filter { candidate ->
            candidate.recordId() != lessonId && (candidate["series"] as? JsonObject)?.recordId() == series.recordId()
        }.take(12).mapNotNull { provider.lessonItem(it) })
    }
}
