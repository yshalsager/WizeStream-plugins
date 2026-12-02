/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.mp3quran

import com.grack.nanojson.JsonObject
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.stream.StreamType

internal data class Mp3Media(
    val ref: Mp3Ref, val name: String, val url: String, val owner: Mp3Ref, val ownerName: String,
    val type: StreamType, val format: MediaFormat? = MediaFormat.MP3, val thumbnail: String = "", val description: String = ""
)
internal data class Video(val ref: Mp3Ref, val ownerName: String, val type: Int, val url: String, val image: String)
internal data class Tafsir(val ref: Mp3Ref, val name: String, val sourceName: String, val surah: Int, val url: String)
internal fun unavailable(): Nothing = throw ContentNotAvailableException("MP3Quran recording or collection is unavailable")
internal fun Mp3QuranService.videos(language: String, downloader: Downloader, fresh: Boolean = false): List<Video> = api.rows("videos", language, downloader, fresh).flatMap { group ->
    group["videos"].objects().map { row ->
        Video(Mp3Ref("video", listOf(group.number("id"), row.number("id"))), group.label("reciter_name"), row.number("video_type"),
            Mp3QuranUrls.media(row["video_url"]) ?: bad("invalid video URL"), Mp3QuranUrls.media(row["video_thumb_url"]).orEmpty())
    }
}.also { if (it.distinctBy { video -> video.ref }.size != it.size) bad("duplicate videos") }
internal fun Mp3QuranService.videoTypes(language: String, downloader: Downloader): Map<Int, String> = api.rows("video_types", language, downloader).associate { it.number("id") to it.label("video_type") }
internal fun Mp3QuranService.tafsirSources(language: String, downloader: Downloader): Pair<String, List<JsonObject>> {
    val rows = api.rows("tafasir", language, downloader)
    return if (rows.isEmpty() && language != "ar") "ar" to api.rows("tafasir", "ar", downloader) else language to rows
}
internal fun Mp3QuranService.tafsirItems(language: String, source: Int, downloader: Downloader, fresh: Boolean = false): List<Tafsir> {
    val (lang, sources) = tafsirSources(language, downloader)
    if (sources.none { it.number("id") == source }) unavailable()
    val data = (api.get("tafsir", lang, downloader, mapOf("tafsir" to source.toString()), fresh) as JsonObject)["tafasir"] as JsonObject
    return data["soar"].objects().map { row ->
        if (row.number("tafsir_id") != source || row.number("sura_id") !in 1..114) bad("invalid tafsir identity")
        Tafsir(Mp3Ref("tafsir", listOf(source, row.number("id"))), row.label(), data.label(), row.number("sura_id"),
            Mp3QuranUrls.media(row["url"]) ?: bad("invalid tafsir URL"))
    }.also { if (it.distinctBy { item -> item.ref }.size != it.size) bad("duplicate tafsir items") }
}
internal fun Mp3QuranService.media(ref: Mp3Ref, language: String, downloader: Downloader, fresh: Boolean = false): Mp3Media = when (ref.kind) {
    "track" -> {
        val c = catalog.get(language, downloader)
        val r = c.reciter(ref.ids[0]) ?: unavailable()
        val m = c.moshaf(r.id, ref.ids[1]) ?: unavailable()
        val s = ref.ids[2]
        if (s !in m.surahs) unavailable()
        Mp3Media(ref, "${c.surahs.getValue(s)} — ${r.name} — ${m.name}", m.audio(s), Mp3Ref("reciter", listOf(r.id)), r.name,
            StreamType.AUDIO_STREAM, description = "القارئ: ${r.name}\nالمصحف: ${m.name}\nالرواية: ${c.riwayat[m.riwayah].orEmpty()}\nالسورة: $s")
    }
    "radio", "live-tv" -> {
        val row = api.rows(if (ref.kind == "radio") "radios" else "live-tv", language, downloader, fresh).firstOrNull { it.number("id") == ref.ids[0] } ?: unavailable()
        Mp3Media(ref, row.label(), Mp3QuranUrls.media(row["url"]) ?: bad("invalid live source"), Mp3Ref("root"), "MP3Quran",
            if (ref.kind == "radio") StreamType.AUDIO_LIVE_STREAM else StreamType.LIVE_STREAM,
            format = null, description = "${row.label()} — بث مباشر")
    }
    "tafsir" -> {
        val item = tafsirItems(language, ref.ids[0], downloader, fresh).firstOrNull { it.ref == ref } ?: unavailable()
        Mp3Media(ref, item.name, item.url, Mp3Ref("root"), item.sourceName, StreamType.AUDIO_STREAM,
            description = "التفسير: ${item.sourceName}\nالسورة: ${item.surah}")
    }
    "video" -> {
        val item = videos(language, downloader, fresh).firstOrNull { it.ref == ref } ?: unavailable()
        val label = videoTypes(language, downloader)[item.type] ?: "فيديو"
        Mp3Media(ref, "${item.ownerName} — $label (#${ref.ids[1]})", item.url, Mp3Ref("reciter", listOf(ref.ids[0])), item.ownerName,
            StreamType.VIDEO_STREAM, MediaFormat.MPEG_4, item.image, "${item.ownerName}\n$label")
    }
    else -> unavailable()
}
internal data class Selection(val surah: Int? = null, val riwayah: Int? = null, val reciter: Int? = null, val videoType: Int? = null, val tafsir: Int? = null)
internal fun Mp3QuranService.references(mode: String, c: Core, selection: Selection, query: String, downloader: Downloader): Sequence<Mp3Ref> = sequence {
    val words = fold(query).split(' ').filter(String::isNotEmpty)
    fun hit(value: String): Boolean {
        if (words.isEmpty()) return true
        val text = fold(value)
        return words.all { text.contains(it) }
    }
    when (mode) {
        "tracks", "recitations", "recent" -> {
            val reciters = if (mode == "recent") parseReciters(api.rows("recent_reads", c.language, downloader)) else c.reciters
            val surahSearch = if (words.isEmpty()) emptyMap() else c.surahs.mapValues { (id, name) -> fold("$name $id Surah $id") }
            for (r in reciters) {
                if (selection.reciter != null && r.id != selection.reciter) continue
                val moshafs = if (mode == "recitations") listOfNotNull(r.moshafs.firstOrNull { it.surahs.size == 114 } ?: r.moshafs.firstOrNull()) else r.moshafs
                for (m in moshafs) {
                    if (selection.riwayah != null && m.riwayah != selection.riwayah) continue
                    val canonical = c.moshaf(r.id, m.id) ?: continue
                    val surahs = if (mode in listOf("recitations", "recent")) m.surahs.take(1) else m.surahs
                    val ownerSearch = if (words.isEmpty()) "" else fold("${r.name} ${m.name} ${c.riwayat[m.riwayah].orEmpty()}")
                    for (s in surahs) if (s in canonical.surahs && (selection.surah == null || selection.surah == s) &&
                        words.all { ownerSearch.contains(it) || surahSearch[s]?.contains(it) == true }) yield(Mp3QuranUrls.track(r.id, m.id, s))
                }
            }
        }
        "radios", "tv" -> for (row in api.rows(if (mode == "radios") "radios" else "live-tv", c.language, downloader)) {
            if (hit(row.label())) yield(Mp3Ref(if (mode == "radios") "radio" else "live-tv", listOf(row.number("id"))))
        }
        "tafsir" -> for (source in tafsirSources(c.language, downloader).second) {
            val id = source.number("id")
            if (selection.tafsir != null && selection.tafsir != id) continue
            for (item in tafsirItems(c.language, id, downloader)) if ((selection.surah == null || item.surah == selection.surah) &&
                hit("${item.name} ${item.sourceName} ${c.surahs[item.surah]} ${item.surah}")) yield(item.ref)
        }
        "videos" -> {
            val types = videoTypes(c.language, downloader)
            for (video in videos(c.language, downloader)) if ((selection.reciter == null || video.ref.ids[0] == selection.reciter) &&
                (selection.videoType == null || video.type == selection.videoType) && hit("${video.ownerName} ${types[video.type]} ${video.ref.ids[1]}")) yield(video.ref)
        }
        "reciters" -> for (r in c.reciters) if ((selection.reciter == null || selection.reciter == r.id) && hit(r.name)) yield(Mp3Ref("reciter", listOf(r.id)))
        "playlists" -> {
            if (selection.videoType == null && selection.tafsir == null) for (r in c.reciters) for (m in r.moshafs)
                if ((selection.reciter == null || selection.reciter == r.id) && (selection.riwayah == null || selection.riwayah == m.riwayah) &&
                    (selection.surah == null || selection.surah in m.surahs) && hit("${r.name} ${m.name}")) yield(Mp3Ref("playlist/moshaf", listOf(r.id, m.id)))
            if (selection.reciter == null && selection.riwayah == null && selection.videoType == null) for (source in tafsirSources(c.language, downloader).second) {
                val id = source.number("id")
                if ((selection.tafsir == null || selection.tafsir == id) && hit(source.label()) &&
                    (selection.surah == null || tafsirItems(c.language, id, downloader).any { it.surah == selection.surah })) yield(Mp3Ref("playlist/tafsir", listOf(id)))
            }
            if (selection.surah == null && selection.riwayah == null && selection.tafsir == null) for ((id, name) in videoTypes(c.language, downloader))
                if ((selection.videoType == null || selection.videoType == id) && hit(name) &&
                    (selection.reciter == null || videos(c.language, downloader).any { it.type == id && it.ref.ids[0] == selection.reciter })) yield(Mp3Ref("playlist/video-type", listOf(id)))
        }
        else -> bad("unsupported listing")
    }
}
internal fun Mp3QuranService.resolveDirect(url: String, language: String, downloader: Downloader): Mp3Ref {
    val c = catalog.get(language, downloader)
    for (r in c.reciters) for (m in r.moshafs) {
        if (url.startsWith(m.folder)) {
            val leaf = url.removePrefix(m.folder)
            val surah = Regex("([0-9]{3})\\.mp3").matchEntire(leaf)?.groupValues?.get(1)?.toIntOrNull()
            if (surah != null && surah in m.surahs) return Mp3QuranUrls.track(r.id, m.id, surah)
        }
    }
    val path = Mp3QuranUrls.uri(url)?.rawPath.orEmpty()
    when {
        path.endsWith(".mp4", ignoreCase = true) -> for (item in videos(language, downloader)) if (item.url == url) return item.ref
        path.endsWith(".m3u8", ignoreCase = true) -> for (item in api.rows("live-tv", language, downloader))
            if (Mp3QuranUrls.media(item["url"]) == url) return Mp3Ref("live-tv", listOf(item.number("id")))
        path.startsWith("/radio/") || Mp3QuranUrls.uri(url)?.host == "stream.radiojar.com" -> for (item in api.rows("radios", language, downloader))
            if (Mp3QuranUrls.media(item["url"]) == url) return Mp3Ref("radio", listOf(item.number("id")))
        path.endsWith(".mp3", ignoreCase = true) -> for (source in tafsirSources(language, downloader).second)
            for (item in tafsirItems(language, source.number("id"), downloader)) if (item.url == url) return item.ref
    }
    unavailable()
}
