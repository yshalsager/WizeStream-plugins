/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranpedia

import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.MultiInfoItemsCollector
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

internal class QuranpediaStream(private val provider: QuranpediaService, handler: LinkHandler) : StreamExtractor(provider, handler) {
    private val track = Track.fromId(handler.id) ?: throw ParsingException("Unsupported Quranpedia recording ID")
    private lateinit var recitation: Recitation
    private var catalog = emptyList<Recitation>()
    override fun onFetchPage(downloader: Downloader) {
        catalog = provider.catalog.get(downloader)
        recitation = catalog.collection(track.collection)
        if (track.surah !in recitation.surahs) throw ContentNotAvailableException("Quranpedia recording unavailable")
    }
    override fun getName() = trackName(recitation, track.surah)
    override fun getUploaderName() = recitation.readerName
    override fun getUploaderUrl() = readerUrl(recitation.reader.toString())
    override fun getStreamType() = StreamType.AUDIO_STREAM
    override fun getLength() = -1L
    override fun getDescription() = Description(listOf(recitation.labels, BASE).filter(String::isNotBlank).joinToString("\n"), Description.PLAIN_TEXT)
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder().setId("mp3")
        .setContent(recitation.audio(track.surah), true).setMediaFormat(MediaFormat.MP3).build())
    override fun getVideoStreams(): List<VideoStream> = emptyList()
    override fun getVideoOnlyStreams(): List<VideoStream> = emptyList()
    override fun getRelatedItems() = MultiInfoItemsCollector(serviceId).apply {
        addAll(listOf(readerItem(serviceId, DIRECTORY, READERS)))
        addAll(catalog.asSequence().filter { it.reader != recitation.reader && track.surah in it.surahs }
            .distinctBy { it.reader }.take(6).map { trackItem(serviceId, it, track.surah) }.toList())
        addAll(recitation.surahs.filter { it != track.surah }.sortedBy { kotlin.math.abs(it - track.surah) }
            .take(6).map { trackItem(serviceId, recitation, it) })
    }
}
