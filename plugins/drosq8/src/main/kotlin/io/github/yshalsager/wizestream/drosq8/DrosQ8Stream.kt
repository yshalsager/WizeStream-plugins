/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.drosq8

import java.net.URI
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.MultiInfoItemsCollector
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

internal class DrosStream(service: DrosQ8Service, handler: LinkHandler) : StreamExtractor(service, handler) {
    private lateinit var recording: Recording
    override fun onFetchPage(downloader: Downloader) {
        recording = mediaUrl(id)?.let { Recording(URI(it).path.substringAfterLast('/').dropLast(4), it, null, "") }
            ?: DrosQ8Site.recording(id, downloader)
    }
    override fun getName() = recording.title
    override fun getUploaderName() = recording.parent?.title ?: NAME
    override fun getUploaderUrl() = categoryUrl(recording.parent?.id ?: AUDIO_ROOT)
    override fun getLength() = -1L
    override fun getDescription() = Description(recording.description, Description.PLAIN_TEXT)
    override fun getStreamType() = StreamType.AUDIO_STREAM
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder().setId("mp3")
        .setContent(recording.audio, true).setMediaFormat(MediaFormat.MP3).build())
    override fun getVideoStreams(): List<VideoStream> = emptyList()
    override fun getVideoOnlyStreams(): List<VideoStream> = emptyList()
    override fun getRelatedItems() = MultiInfoItemsCollector(serviceId).apply {
        addAll(listOfNotNull(folder(serviceId, Entry(AUDIO_ROOT, DIRECTORY)), recording.parent?.let { folder(serviceId, it) }))
    }
}
