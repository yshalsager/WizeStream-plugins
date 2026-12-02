/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.mp3quran

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal data class Mp3Ref(val kind: String, val ids: List<Int> = emptyList()) {
    val key get() = kind + ids.joinToString("", transform = { "/$it" })
    val url get() = if (kind == "root") Mp3QuranUrls.BASE else "mp3quran://$key"
    val stream get() = kind in listOf("track", "radio", "live-tv", "tafsir", "video")
    val channel get() = kind == "root" || kind == "reciter" || kind.startsWith("directory/")
    val playlist get() = kind.startsWith("playlist/")
}
internal object Mp3QuranUrls {
    const val BASE = "https://www.mp3quran.net"
    const val API = "$BASE/api/v3"
    const val TEXT = "https://cdn.jsdelivr.net/gh/fawazahmed0/quran-api@1/editions/ara-quransimple"
    private val counts = mapOf("track" to 3, "radio" to 1, "live-tv" to 1, "tafsir" to 2, "video" to 2,
        "reciter" to 1, "root" to 0, "playlist/moshaf" to 2, "playlist/tafsir" to 1, "playlist/video-type" to 1,
        "directory/reciters" to 0, "directory/tafasir" to 0, "directory/videos" to 0)
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    fun decode(value: String): String = URLDecoder.decode(value, "UTF-8")
    fun id(value: Any?): Int = value?.toString()?.takeIf { Regex("[1-9][0-9]*").matches(it) }?.toIntOrNull()
        ?.takeIf { it < 1_000_000 } ?: throw ParsingException("Invalid MP3Quran ID")
    fun key(value: String): Mp3Ref {
        val kind = counts.keys.sortedByDescending { it.length }.firstOrNull { value == it || value.startsWith("$it/") }
            ?: throw ParsingException("Unsupported MP3Quran ID")
        val parts = value.removePrefix(kind).removePrefix("/").takeIf(String::isNotEmpty)?.split('/').orEmpty()
        if (parts.size != counts.getValue(kind)) throw ParsingException("Invalid MP3Quran ID")
        val ref = Mp3Ref(kind, parts.map(::id))
        if (ref.key != value || kind == "track" && ref.ids[2] !in 1..114) throw ParsingException("Invalid MP3Quran ID")
        return ref
    }
    fun uri(value: String): URI? = try { URI(value) } catch (_: Exception) { null }
    fun ref(url: String): Mp3Ref? = try {
        val u = uri(url)
        when {
            u == null || u.rawUserInfo != null || u.port != -1 -> null
            u.scheme == "mp3quran" && u.rawQuery == null && u.rawFragment == null -> key(u.rawAuthority + u.rawPath)
            u.scheme == "https" && u.host in listOf("mp3quran.net", "www.mp3quran.net") && u.rawQuery == null && u.rawFragment == null &&
                u.rawPath in listOf("", "/", "/ar", "/ar/", "/en", "/en/") -> Mp3Ref("root")
            else -> null
        }
    } catch (_: IllegalArgumentException) { null } catch (_: ParsingException) { null }
    fun media(value: Any?): String? = (value as? String)?.trim()?.takeIf { text ->
        val u = uri(text) ?: return@takeIf false
        val host = u.host.orEmpty()
        u.scheme == "https" && u.rawUserInfo == null && u.port == -1 && u.rawFragment == null &&
            (host == "mp3quran.net" || host.endsWith(".mp3quran.net") || host == "backup.qurango.net" || host == "stream.radiojar.com" || host == "win.holol.com") &&
            !Regex("(?i)%2e|%2f|%5c").containsMatchIn(u.rawPath) && u.rawPath.split('/').none { it == "." || it == ".." }
    }
    fun direct(value: String): String? = media(value)?.takeIf {
        val u = uri(it)!!
        Regex("(?i).*\\.(mp3|mp4|m3u8)").matches(u.rawPath) || u.host == "stream.radiojar.com" || u.rawPath.startsWith("/radio/")
    }
    fun folder(value: Any?): String? = media(value)?.takeIf { uri(it)?.rawQuery == null }?.trimEnd('/')?.plus("/")
    fun track(reciter: Int, moshaf: Int, surah: Int) = Mp3Ref("track", listOf(reciter, moshaf, surah))
}
