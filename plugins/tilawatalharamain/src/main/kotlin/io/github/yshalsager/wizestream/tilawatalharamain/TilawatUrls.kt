/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal object TilawatUrls {
    const val BASE = "https://tilawatalharamain.com"
    const val ICON = "$BASE/img/mosques/app-name.png"
    val sections = linkedMapOf("prayers" to "الفروض", "taraweeh" to "التراويح", "quran" to "المصاحف والقراء", "miscellanies" to "المنوعات")
    // Browse order is separate: saved search filters rely on section IDs 101–104.
    val browseSections = listOf("quran", "prayers", "taraweeh", "miscellanies").associateWith { sections.getValue(it) }
    val mosques = listOf("makkah", "madinah")
    val mosqueNames = mapOf("makkah" to "مكة", "madinah" to "المدينة")
    private val section = sections.keys.joinToString("|")
    private val recording = Regex("/($section)/([1-9][0-9]{0,9})")
    private val category = Regex("/($section)/c/([1-9][0-9]{0,9})")
    data class Ref(val path: String, val mosque: String = "makkah", val video: Boolean = false, val seconds: Long = 0, val type: String = "site") {
        val kind get() = when {
            type == "feed" || type == "collection-feed" -> "feed"
            type == "playlist" -> "playlist"
            type == "reciter" -> "channel"
            recording.matches(path) -> "recording"
            else -> "channel"
        }
        val url get() = (if (type == "site") BASE else "tilawatalharamain://$type") + path +
            "?mosque=$mosque&mode=${if (video) "video" else "audio"}&t=$seconds"
        val section get() = path.split('/').getOrNull(1).orEmpty()
    }
    fun uri(value: String): URI? = try { URI(value) } catch (_: java.net.URISyntaxException) { null }
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    fun params(uri: URI): Map<String, String> {
        val pairs = uri.rawQuery?.split('&')?.map {
            val parts = it.split('=', limit = 2)
            if (parts.size != 2) throw ParsingException("Invalid Tilawat parameters")
            try { URLDecoder.decode(parts[0], "UTF-8") to URLDecoder.decode(parts[1], "UTF-8") }
            catch (_: IllegalArgumentException) { throw ParsingException("Invalid Tilawat encoding") }
        }.orEmpty()
        if (pairs.map { it.first }.distinct().size != pairs.size) throw ParsingException("Duplicate Tilawat parameters")
        return pairs.toMap()
    }
    fun ref(value: String, video: Boolean = false): Ref? = try {
        val u = uri(value)
        if (u == null || u.isOpaque || u.host == null || u.path == null || u.userInfo != null || u.fragment != null || u.rawPath != u.path ||
            u.rawAuthority !in listOf(u.host, "${u.host}:${if (u.scheme == "http") 80 else 443}")) null else {
            val type = when {
                u.scheme in setOf("https", "http") && u.host == "tilawatalharamain.com" -> "site"
                u.scheme == "tilawatalharamain" && u.port == -1 && u.host in listOf("site", "playlist", "feed", "reciter", "collection-feed") -> u.host
                else -> "invalid"
            }
            var path = u.path.ifEmpty { "/" }
            val short = Regex("/([ptqm])/([1-9][0-9]{0,9})").matchEntire(path)
            if (short != null) path = "/${mapOf("p" to "prayers", "t" to "taraweeh", "q" to "quran", "m" to "miscellanies")[short.groupValues[1]]}/${short.groupValues[2]}"
            val valid = when (type) {
                "site" -> path == "/" || path.removePrefix("/") in sections || recording.matches(path) || category.matches(path)
                "playlist" -> category.matches(path)
                "reciter" -> recording.matches(path) && path.startsWith("/quran/")
                "feed" -> path in listOf("/recent", "/random")
                "collection-feed" -> category.matches(path) && path.startsWith("/quran/")
                else -> false
            }
            val p = params(u)
            val time = p["t"] ?: "0"
            val seconds = time.takeIf { Regex("[0-9]{1,7}(\\.[0-9]{1,3})?").matches(it) }?.toDouble()?.takeIf { it <= 2_592_000 }?.toLong()
            val mosque = p["mosque"] ?: "makkah"
            val mode = p["mode"] ?: if (video) "video" else "audio"
            if (!valid || mosque !in mosques || mode !in listOf("audio", "video") || seconds == null || p.keys.any { it !in setOf("mosque", "mode", "t") }) null
            else Ref(path, mosque, mode == "video", seconds, type)
        }
    } catch (_: ParsingException) { null }
    fun requireRef(value: String): Ref = ref(value) ?: throw ParsingException("Invalid Tilawat reference")
    fun publicRef(value: String): Ref? = ref(if (value.startsWith('/') && !value.startsWith("//")) BASE + value else value)?.takeIf { it.type == "site" }
    private fun secure(value: String): URI? = uri(value)?.takeIf { !it.isOpaque && it.path != null && it.scheme == "https" && it.userInfo == null && it.port in listOf(-1, 443) &&
        it.fragment == null && it.host != null && it.rawAuthority in listOf(it.host, "${it.host}:443") }
    fun audio(value: String, mime: String): String? {
        val u = secure(value) ?: return null
        val host = u.host
        if (host !in setOf("media.altilawat.com", "tilawatalharamain.com", "tilawatalharamain1.com", "haramain.smart-fingers.com", "archive.org") && !Regex("ia[0-9]{6}\\.us\\.archive\\.org").matches(host) && !Regex("[a-l]\\.top4top\\.io").matches(host)) return null
        return value.takeIf { u.path.lowercase().endsWith(".mp3") && mime.lowercase() in setOf("", "audio/mpeg", "audio/mp3") }
    }
    fun youtube(value: String, seconds: Long = 0): String? {
        val u = secure(value) ?: return null
        val id = when (u.host) {
            "youtube.com", "www.youtube.com", "www.youtube-nocookie.com", "youtube-nocookie.com" -> when {
                u.path.startsWith("/embed/") -> u.path.removePrefix("/embed/")
                u.path == "/watch" -> try { params(u)["v"] } catch (_: ParsingException) { null }
                else -> null
            }
            "youtu.be" -> u.path.removePrefix("/")
            else -> null
        } ?: return null
        return if (Regex("[A-Za-z0-9_-]{11}").matches(id)) "https://www.youtube.com/watch?v=$id" + if (seconds > 0) "&t=${seconds}s" else "" else null
    }
    fun image(value: String): String {
        val u = secure(value) ?: return ICON
        return if (u.host == "tilawatalharamain.com" || u.host in setOf("img.youtube.com", "i.ytimg.com") && Regex("/vi/[A-Za-z0-9_-]{11}/[a-z]+\\.jpg").matches(u.path)) value else ICON
    }
}
