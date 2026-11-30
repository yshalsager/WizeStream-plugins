/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranicaudio

import java.net.URI
import java.net.URISyntaxException
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal object QuranicAudioUrls {
    const val BASE = "https://quranicaudio.com"
    const val CATALOG = "$BASE/api/qaris"
    const val DOWNLOAD = "https://download.quranicaudio.com/quran"
    const val ICON = "$BASE/apple-touch-icon.png"

    data class Track(val qari: Int?, val path: String?, val surah: Int) {
        val id: String get() = if (qari != null) "$qari/$surah" else "direct/$path${surah.toString().padStart(3, '0')}"
        val url: String get() = if (qari != null) "quranicaudio://surah/$qari/$surah" else "$DOWNLOAD/$path${surah.toString().padStart(3, '0')}.mp3"
    }

    private fun uri(url: String): URI? {
        val uri = try { URI(url) } catch (_: URISyntaxException) { return null }
        if (uri.rawUserInfo != null || uri.port != -1 || uri.host == null) return null
        if (uri.scheme == "quranicaudio") {
            if (uri.rawQuery != null || uri.rawFragment != null) return null
        } else if (uri.scheme !in listOf("http", "https")) return null
        return uri
    }

    private fun site(uri: URI) = uri.scheme in listOf("http", "https") && uri.host.lowercase() in listOf("quranicaudio.com", "www.quranicaudio.com")
    private fun positive(value: String) = value.toIntOrNull()?.takeIf { it > 0 }
    fun validPath(path: String) = Regex("[A-Za-z0-9_./-]+/").matches(path) && path.split('/').none { it == "." || it == ".." } && !path.startsWith('/') && "//" !in path

    fun track(url: String): Track? {
        val uri = uri(url) ?: return null
        if (uri.scheme == "quranicaudio" && uri.host == "surah") {
            val match = Regex("/([1-9][0-9]*)/([0-9]{1,3})").matchEntire(uri.rawPath) ?: return null
            val qari = positive(match.groupValues[1]) ?: return null
            val surah = match.groupValues[2].toInt().takeIf { it in 1..114 } ?: return null
            return Track(qari, null, surah)
        }
        if (uri.scheme !in listOf("http", "https") || uri.host.lowercase() != "download.quranicaudio.com") return null
        val match = Regex("/quran/(.+/)([0-9]{3})\\.mp3").matchEntire(uri.rawPath) ?: return null
        val path = match.groupValues[1].takeIf(::validPath) ?: return null
        val surah = match.groupValues[2].toInt().takeIf { it in 1..114 } ?: return null
        return Track(null, path, surah)
    }

    fun trackId(id: String): Track = (if (id.startsWith("direct/")) {
        track("$DOWNLOAD/${id.removePrefix("direct/")}.mp3")
    } else track("quranicaudio://surah/$id"))
        ?: throw ParsingException("Invalid QuranicAudio stream ID")

    fun channelId(url: String): String? {
        val uri = uri(url) ?: return null
        if (site(uri)) {
            if (uri.rawPath in listOf("", "/")) return "root"
            val match = Regex("/quran/([1-9][0-9]*)").matchEntire(uri.rawPath) ?: return null
            return positive(match.groupValues[1])?.toString()
        }
        if (uri.scheme != "quranicaudio" || uri.host != "qari") return null
        return uri.rawPath.removePrefix("/").takeIf { Regex("[1-9][0-9]*").matches(it) }?.let(::positive)?.toString()
    }

    fun channelUrl(id: String): String {
        if (id == "root") return BASE
        val qari = positive(id) ?: throw ParsingException("Invalid QuranicAudio qari ID")
        return "quranicaudio://qari/$qari"
    }

    fun playlistId(url: String): String? {
        val uri = uri(url) ?: return null
        if (uri.scheme != "quranicaudio" || uri.host != "playlist") return null
        val match = Regex("/qari/([1-9][0-9]*)").matchEntire(uri.rawPath) ?: return null
        return positive(match.groupValues[1])?.toString()
    }

    fun playlistUrl(id: String): String {
        val qari = positive(id) ?: throw ParsingException("Invalid QuranicAudio playlist ID")
        return "quranicaudio://playlist/qari/$qari"
    }
}
