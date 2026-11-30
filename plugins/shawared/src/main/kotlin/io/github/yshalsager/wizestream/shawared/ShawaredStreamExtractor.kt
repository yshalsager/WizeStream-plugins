/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shawared

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import java.util.Locale
import kotlin.math.roundToLong
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.MultiInfoItemsCollector
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.linkhandler.LinkHandler
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import org.schabi.newpipe.extractor.stream.VideoStream

internal data class Cue(val address: String, val start: Double, val end: Double, val text: String)
internal fun cues(poem: JsonObject, recitation: JsonObject, duration: Double): List<Cue> {
    val verses = poem.rows("abyat").associate { row ->
        val n = (row["n"] as? Number)?.toInt()?.takeIf { it > 0 } ?: fail("invalid verse number")
        n to row
    }
    return (recitation["timeline"] as? JsonArray).orEmpty().mapNotNull { value ->
        val row = value as? JsonArray ?: return@mapNotNull null
        if (row.size != 3) return@mapNotNull null
        val address = row[0] as? String ?: return@mapNotNull null
        val match = Regex("([1-9][0-9]*)(?:\\.([12]))?").matchEntire(address) ?: return@mapNotNull null
        val start = (row[1] as? Number)?.toDouble() ?: return@mapNotNull null
        val end = (row[2] as? Number)?.toDouble() ?: return@mapNotNull null
        if (!start.isFinite() || !end.isFinite() || start < 0 || end <= start || end > duration) return@mapNotNull null
        val verse = verses[match.groupValues[1].toIntOrNull()] ?: return@mapNotNull null
        val halves = when (match.groupValues[2]) { "1" -> listOf("sadr"); "2" -> listOf("ajuz"); else -> listOf("sadr", "ajuz") }
        val text = halves.map { verse.getString(it, "").replace(Regex("\\s+"), " ").trim() }.filter(String::isNotEmpty).joinToString("\n")
        if (text.isEmpty()) null else Cue(address, start, end, text)
    }.sortedBy { it.start }
}
internal fun srt(cues: List<Cue>): String {
    fun timestamp(seconds: Double): String {
        val ms = (seconds * 1000).roundToLong()
        return String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms % 1000)
    }
    return cues.mapIndexed { index, cue -> "${index + 1}\n${timestamp(cue.start)} --> ${timestamp(cue.end)}\n${cue.text}\n" }.joinToString("\n")
}

class ShawaredStreamExtractor(private val provider: ShawaredService, handler: LinkHandler) : StreamExtractor(provider, handler) {
    private val ref = ShawaredUrls.trackKey(handler.id)
    private lateinit var catalog: Catalog
    private lateinit var poem: JsonObject
    private lateinit var selected: Recording
    private var poet = ""
    private var reciter = ""
    private var transcript = ""
    private var lines = emptyList<Cue>()
    override fun onFetchPage(downloader: Downloader) {
        catalog = provider.catalog.get(downloader)
        val bundle = provider.catalog.bundle("poems", ref.poem, downloader)
        poem = bundle.getObject("poem")
        val recitations = bundle.rows("recitations")
        val row = (if (ref.recording == null) recitations.firstOrNull() else recitations.firstOrNull { it.getString("id", "") == ref.recording })
            ?: throw ContentNotAvailableException("Shawared recording is unavailable")
        selected = recording(row, ref.poem, requireAudio = true)
        poet = bundle.getObject("poet")?.getString("name", "").orEmpty()
        reciter = bundle.getObject("reciters")?.getObject(selected.reciter)?.getString("name", "")
            ?: catalog.reciters[selected.reciter]?.name ?: selected.reciter
        lines = cues(poem, row, selected.duration)
        if (ref.bayt != null && lines.none { it.address.substringBefore('.') == ref.bayt.toString() })
            throw ContentNotAvailableException("Shawared verse has no timing in this recording")
        transcript = srt(lines)
    }
    override fun getName() = "${poem.text("title")} — $reciter"
    override fun getUploaderName() = reciter
    override fun getUploaderUrl() = ShawaredUrls.channelUrl("reciters/${selected.reciter}")
    override fun getThumbnailUrl() = ""
    override fun getStreamType() = StreamType.AUDIO_STREAM
    override fun getLength() = selected.duration.toLong()
    override fun getId() = if (::selected.isInitialized) ShawaredUrls.Track(ref.poem, selected.id, ref.bayt).key else ref.key
    override fun getUrl() = if (::selected.isInitialized) ShawaredUrls.Track(ref.poem, selected.id, ref.bayt).url else ref.url
    override fun getOriginalUrl() = url
    override fun getTimeStamp() = ref.bayt?.let { n -> lines.first { it.address.substringBefore('.') == n.toString() }.start.toLong() } ?: 0L
    override fun getDescription() = Description(
        "الشاعر: $poet\nالإلقاء: $reciter\n\n" + poem.rows("abyat").joinToString("\n") { "${it.text("sadr")}\n${it.text("ajuz")}" } +
            "\n\nالمصدر: ${ShawaredUrls.BASE}/poems/${ref.poem}\n" +
            "النص المحرر والتوقيت: شوارد — الكتب المُيسّرة (EasyBooks)، CC BY-NC-SA 4.0\nhttps://creativecommons.org/licenses/by-nc-sa/4.0/\n" +
            "Transcript converted from Shawared verse timings. Recordings belong to their reciters.", Description.PLAIN_TEXT
    )
    override fun getAudioStreams(): List<AudioStream> = listOf(AudioStream.Builder().setId(selected.id)
        .setContent(ShawaredUrls.audio(selected.audio!!, ref.poem), true).setMediaFormat(MediaFormat.M4A).setAudioLocale("ar").build())
    override fun getVideoStreams(): List<VideoStream> = emptyList()
    override fun getVideoOnlyStreams(): List<VideoStream> = emptyList()
    override fun getSubtitlesDefault(): List<SubtitlesStream> = getSubtitles(MediaFormat.SRT)
    override fun getSubtitles(format: MediaFormat): List<SubtitlesStream> = if (format != MediaFormat.SRT || transcript.isEmpty()) emptyList() else listOf(
        SubtitlesStream.Builder().setId("shawared-ar").setLanguageCode("ar").setMediaFormat(MediaFormat.SRT).setAutoGenerated(false)
            .setContent(transcript, false).build()
    )
    override fun getRelatedItems() = MultiInfoItemsCollector(serviceId).apply {
        addAll(provider.directories())
        val recordings = catalog.recordings().filterNot { (p, r) -> p.id == ref.poem && r.id == selected.id }
        addAll(recordings.filter { (p, r) -> p.id == ref.poem || r.reciter == selected.reciter || p.poet == poem.getString("poet", "") }
            .sortedBy { (p, _) -> if (p.id == ref.poem) 0 else 1 }.take(12).map { (p, r) -> provider.trackItem(catalog, p, r) })
    }
}
