/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranicaudio

import io.github.yshalsager.wizestream.shared.surahName

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

class QuranicAudioStreamExtractor(private val provider: QuranicAudioService, handler: LinkHandler) : StreamExtractor(provider, handler) {
    private val track = QuranicAudioUrls.trackId(handler.id)
    private lateinit var qari: Qari
    private var qaris = emptyList<Qari>()
    override fun onFetchPage(downloader: Downloader) {
        qaris = provider.catalog.get(downloader)
        qari = qaris.firstOrNull { if (track.qari != null) it.id == track.qari else it.path == track.path }
            ?: throw ContentNotAvailableException("QuranicAudio reciter not found")
        val files = provider.files.cached(qari.id)
        if (files != null && track.surah !in files) throw ContentNotAvailableException("QuranicAudio recording not available")
    }
    override fun getName() = "${surahName(track.surah)} — ${qari.displayName}"
    override fun getUploaderName() = qari.displayName
    override fun getUploaderUrl() = QuranicAudioUrls.channelUrl(qari.id.toString())
    override fun getUploaderAvatarUrl() = QuranicAudioUrls.ICON
    override fun getThumbnailUrl() = QuranicAudioUrls.ICON
    override fun getStreamType() = StreamType.AUDIO_STREAM
    override fun getLength() = provider.files.cached(qari.id)?.get(track.surah) ?: -1L
    override fun getDescription() = Description(
        "القارئ: ${qari.displayName}\nالقسم: ${qari.sectionName}\nالسورة: ${surahName(track.surah)}\nالمصدر: ${qari.mediaUrl(track.surah)}",
        Description.PLAIN_TEXT
    )
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder()
        .setId("mp3").setContent(qari.mediaUrl(track.surah), true).setMediaFormat(MediaFormat.MP3)
        .setAudioLocale("ar").build())
    override fun getVideoStreams(): List<VideoStream> = emptyList()
    override fun getVideoOnlyStreams(): List<VideoStream> = emptyList()
    override fun getRelatedItems() = StreamInfoItemsCollector(serviceId).apply {
        val related = mutableListOf<Pair<Qari, Int>>()
        if (track.surah < 114) related += qari to track.surah + 1
        if (track.surah > 1) related += qari to track.surah - 1
        related += qaris.filter { it.id != qari.id }.take(12 - related.size).map { it to track.surah }
        addAll(related.mapNotNull { (qari, surah) -> trackItem(provider, qari, surah) })
    }
}
