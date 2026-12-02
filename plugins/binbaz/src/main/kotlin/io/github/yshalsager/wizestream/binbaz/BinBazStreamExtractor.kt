/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binbaz

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.MultiInfoItemsCollector
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

class BinBazStreamExtractor(private val provider: BinBazService, handler: LinkHandler) : StreamExtractor(provider, handler) {
    private lateinit var recording: Recording
    override fun onFetchPage(downloader: Downloader) {
        recording = if (id.startsWith("file/")) {
            val audio = BinBazUrls.url(id)
            Recording(id, "ملف صوتي — " + BinBazUrls.decode(audio.substringAfterLast('/').substringBeforeLast('.').replace("+", "%2B")), audio, "")
        } else provider.site.recording(id, downloader)
    }
    override fun getName() = recording.title
    override fun getUrl() = BinBazUrls.url(id)
    override fun getOriginalUrl() = url
    override fun getUploaderName() = AUTHOR
    override fun getUploaderUrl() = BinBazUrls.BASE
    override fun getThumbnailUrl() = ""
    override fun getLength() = -1L
    override fun getViewCount() = -1L
    override fun getStreamType() = StreamType.AUDIO_STREAM
    override fun getDescription() = Description(listOf(recording.title, recording.description, "المصدر: ${recording.audio}").filter(String::isNotBlank).joinToString("\n\n"), Description.PLAIN_TEXT)
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder().setId(id).setContent(recording.audio, true).setMediaFormat(MediaFormat.MP3).build())
    override fun getVideoStreams() = emptyList<VideoStream>()
    override fun getVideoOnlyStreams() = emptyList<VideoStream>()
    override fun getRelatedItems(): MultiInfoItemsCollector = MultiInfoItemsCollector(serviceId).apply { addAll(listOf(provider.directory())) }
}
