/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.mp3quran

import com.grack.nanojson.JsonObject
import java.io.IOException
import java.util.Locale
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.MultiInfoItemsCollector
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamSegment
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import org.schabi.newpipe.extractor.stream.VideoStream

internal data class AyahCue(val ayah: Int, val start: Long, val end: Long, val text: String)
internal fun verseCues(timing: Any, text: Any, surah: Int): List<AyahCue> {
    val chapter = (text as JsonObject)["chapter"].objects()
    val verses = chapter.associate { row ->
        if (row.number("chapter") != surah) bad("Quran text chapter mismatch")
        val number = row.number("verse")
        val value = row.label("text").replace(Regex("\\s+"), " ").trim()
        if (value.length > 16384) bad("Quran verse too long")
        number to value
    }
    if (verses.size != chapter.size) bad("duplicate Quran verse")
    val rows = timing.objects()
    if (rows.size > 20000) bad("too many ayah timings")
    return rows.mapNotNull { row ->
        val ayah = row["ayah"]?.toString()?.toIntOrNull()?.takeIf { it >= 0 } ?: return@mapNotNull null
        val start = row["start_time"]?.toString()?.toLongOrNull() ?: return@mapNotNull null
        val end = row["end_time"]?.toString()?.toLongOrNull() ?: return@mapNotNull null
        if (start < 0 || end <= start || end > Int.MAX_VALUE.toLong() * 1000) return@mapNotNull null
        val line = if (ayah == 0) "" else verses[ayah] ?: return@mapNotNull null
        AyahCue(ayah, start, end, line)
    }.sortedBy { it.start }
}
internal fun vtt(cues: List<AyahCue>): String {
    fun stamp(ms: Long) = String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms % 1000)
    val out = StringBuilder("WEBVTT\n\n")
    for (cue in cues) if (cue.ayah > 0) {
        out.append("${stamp(cue.start)} --> ${stamp(cue.end)}\n${cue.text}\n\n")
        if (out.length > 1_000_000) bad("transcript too large")
    }
    return out.toString()
}
class Mp3QuranStreamExtractor(private val provider: Mp3QuranService, handler: LinkHandler) : StreamExtractor(provider, handler) {
    private var ref: Mp3Ref? = if (handler.id.startsWith("direct/")) null else Mp3QuranUrls.key(handler.id)
    private lateinit var row: Mp3Media
    private var language = "ar"
    private var cues = emptyList<AyahCue>()
    private var transcript = ""
    private var timingFailed = false
    override fun onFetchPage(downloader: Downloader) {
        language = provider.language
        val selected = ref ?: provider.resolveDirect(Mp3QuranUrls.direct(linkHandler.url) ?: unavailable(), language, downloader)
        ref = selected
        row = provider.media(selected, language, downloader, fresh = selected.kind != "track")
        if (selected.kind == "live-tv") downloader.getStreaming(row.url, mapOf("Accept" to listOf("application/vnd.apple.mpegurl")), null, 10000).use { response ->
            if (response.responseCode() in listOf(404, 410)) throw ContentNotAvailableException("MP3Quran TV is currently unavailable upstream")
            if (response.responseCode() != 200) throw ExtractionException("MP3Quran TV HTTP ${response.responseCode()}")
            val lines = readMp3Body(response).lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
            val entries = lines.filter { !it.startsWith('#') || it.startsWith("#EXTINF:") || it.startsWith("#EXT-X-STREAM-INF:") }
            val hasContent = entries.zipWithNext().any { (tag, target) ->
                val media = tag.startsWith("#EXTINF:") && tag.substringAfter(':').substringBefore(',').toDoubleOrNull()?.let { it.isFinite() && it >= 0 } == true
                val master = tag.startsWith("#EXT-X-STREAM-INF:") && tag.substringAfter(':').split(',').any { attribute ->
                    attribute.startsWith("BANDWIDTH=") && attribute.substringAfter('=').toLongOrNull()?.let { it > 0 } == true
                }
                (media || master) && !target.startsWith('#') && Mp3QuranUrls.uri(target)?.let { !it.isOpaque && it.scheme in listOf(null, "http", "https") } == true
            }
            if (lines.firstOrNull() != "#EXTM3U" || !hasContent) bad("invalid or empty TV HLS manifest")
        }
        if (selected.kind != "track" || !provider.ayahText) return
        val moshaf = provider.catalog.get(language, downloader).moshaf(selected.ids[0], selected.ids[1]) ?: unavailable()
        // The text edition is Hafs; never attach it to another riwayah solely because a timing exists.
        if (moshaf.riwayah != 1) return
        val deadline = System.nanoTime() + 5_000_000_000L
        fun remaining(): Long = ((deadline - System.nanoTime()) / 1_000_000).coerceAtMost(3000).takeIf { it > 0 } ?: throw IOException("Ayah metadata deadline")
        try {
            val reads = provider.api.get("ayat_timing/reads", language, downloader, timeoutMs = remaining()).objects()
            val read = reads.firstOrNull { Mp3QuranUrls.folder(it["folder_url"]) == moshaf.folder } ?: return
            val surah = selected.ids[2]
            val timing = provider.api.get("ayat_timing", language, downloader, mapOf("read" to read.number("id").toString(), "sura" to surah.toString()), timeoutMs = remaining())
            val text = provider.api.get("text/$surah", language, downloader, timeoutMs = remaining())
            cues = verseCues(timing, text, surah)
            if (cues.any { it.ayah > 0 }) transcript = vtt(cues)
        } catch (_: IOException) { timingFailed = true; cues = emptyList() } catch (_: ExtractionException) { timingFailed = true; cues = emptyList() }
    }
    override fun getName() = row.name
    override fun getId() = ref?.key ?: linkHandler.id
    override fun getUrl() = ref?.url ?: linkHandler.url
    override fun getOriginalUrl() = url
    override fun getUploaderName() = row.ownerName
    override fun getUploaderUrl() = row.owner.url
    override fun getThumbnailUrl() = row.thumbnail
    override fun getStreamType() = row.type
    override fun getLength() = -1L
    override fun getDescription() = Description(row.description + "\nالمصدر: ${row.url}" +
        (if (transcript.isNotEmpty()) "\nنص الآيات: fawazahmed0/quran-api (Arabic Simple). التوقيت: MP3Quran. حُوّل إلى WebVTT." else "") +
        (if (timingFailed) "\nتوقيت الآيات غير متاح حالياً؛ الصوت متاح." else ""), Description.PLAIN_TEXT)
    override fun getAudioStreams(): List<AudioStream> {
        if (row.ref.kind in listOf("video", "live-tv")) return emptyList()
        val builder = AudioStream.Builder().setId(row.ref.key).setContent(row.url, true).setMediaFormat(row.format).setCacheable(row.ref.kind != "radio")
        if (row.ref.kind != "radio") builder.setAudioLocale("ar")
        return listOf(builder.build())
    }
    override fun getVideoStreams(): List<VideoStream> = if (row.ref.kind !in listOf("video", "live-tv")) emptyList() else listOf(VideoStream.Builder()
        .setId(row.ref.key).setContent(row.url, true).setMediaFormat(row.format).setResolution("افتراضي").setIsVideoOnly(false)
        .setDeliveryMethod(if (row.ref.kind == "live-tv") DeliveryMethod.HLS else DeliveryMethod.PROGRESSIVE_HTTP).setCacheable(row.ref.kind != "live-tv").build())
    override fun getVideoOnlyStreams(): List<VideoStream> = emptyList()
    override fun getHlsUrl() = if (row.ref.kind == "live-tv") row.url else ""
    override fun getSubtitlesDefault(): List<SubtitlesStream> = getSubtitles(MediaFormat.VTT)
    override fun getSubtitles(format: MediaFormat): List<SubtitlesStream> = if (format != MediaFormat.VTT || transcript.isEmpty()) emptyList() else listOf(
        SubtitlesStream.Builder().setId("mp3quran-ayah-ar").setContent(transcript, false).setMediaFormat(MediaFormat.VTT).setLanguageCode("ar").setAutoGenerated(false).build()
    )
    override fun getStreamSegments(): List<StreamSegment> = cues.map { StreamSegment(if (it.ayah == 0) "افتتاح" else "${row.ref.ids[2]}:${it.ayah} ${it.text}", (it.start / 1000).toInt()) }
    override fun getRelatedItems() = MultiInfoItemsCollector(serviceId).apply {
        addAll(provider.directoryItems())
        val current = row.ref
        val c = provider.catalog.get(language, downloader)
        val related = if (current.kind == "track") {
            val m = c.moshaf(current.ids[0], current.ids[1]) ?: unavailable()
            val index = m.surahs.indexOf(current.ids[2])
            val adjacent = listOfNotNull(m.surahs.getOrNull(index + 1), m.surahs.getOrNull(index - 1)).map { Mp3QuranUrls.track(current.ids[0], current.ids[1], it) }
            (adjacent.asSequence() + c.reciters.asSequence().flatMap { r -> r.moshafs.asSequence().filter { current.ids[2] in it.surahs }.map { Mp3QuranUrls.track(r.id, it.id, current.ids[2]) } }).filter { it != current }.distinct().take(12).toList()
        } else {
            val mode = when (current.kind) { "radio" -> "radios"; "live-tv" -> "tv"; else -> current.kind + if (current.kind == "video") "s" else "" }
            provider.references(mode, c, if (current.kind == "tafsir") Selection(tafsir = current.ids[0]) else Selection(), "", downloader).filter { it != current }.take(12).toList()
        }
        addAll(related.map { provider.item(it, language, downloader) })
    }
}
