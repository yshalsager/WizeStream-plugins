/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.MultiInfoItemsCollector
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

class TilawatStreamExtractor internal constructor(private val provider: TilawatService, handler: LinkHandler, private val data: TilawatPage) : StreamExtractor(provider, handler) {
    private val ref = TilawatUrls.requireRef(handler.id)
    override fun onFetchPage(downloader: Downloader) = Unit
    override fun getName() = data.name
    override fun getUploaderName() = data.parent?.name ?: "Tilawat Al Haramain"
    override fun getUploaderUrl() = ref.copy(path = data.parent?.path ?: "/", video = false, seconds = 0).url
    override fun getThumbnailUrl() = data.youtube?.substringAfter("v=")?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" } ?: TilawatUrls.ICON
    override fun getDescription() = Description(data.description, Description.PLAIN_TEXT)
    override fun getTextualUploadDate(): String? = null
    override fun getStreamType() = StreamType.AUDIO_STREAM
    override fun getLength() = -1L
    override fun getTimeStamp() = ref.seconds
    override fun getOriginalUrl() = ref.copy(video = false).url
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder().setId("tilawat-mp3")
        .setContent(data.audio!!, true).setMediaFormat(MediaFormat.MP3).build())
    override fun getVideoStreams(): List<VideoStream> = emptyList()
    override fun getVideoOnlyStreams(): List<VideoStream> = emptyList()
    override fun getRelatedItems() = MultiInfoItemsCollector(serviceId).apply {
        // shortcut: keep host auto-enqueue off, until the SDK supports manual-only Related actions.
        data.youtube?.let { youtube ->
            addAll(listOf(StreamInfoItem(NewPipe.getService("YouTube").serviceId, TilawatUrls.youtube(youtube, ref.seconds),
                "Play video — ${data.name}", StreamType.VIDEO_STREAM).apply {
                duration = -1
                thumbnailUrl = this@TilawatStreamExtractor.thumbnailUrl
                uploaderName = this@TilawatStreamExtractor.uploaderName
                uploaderUrl = ""
            }))
        }
        addAll(provider.mainEntries(ref))
    }
}
