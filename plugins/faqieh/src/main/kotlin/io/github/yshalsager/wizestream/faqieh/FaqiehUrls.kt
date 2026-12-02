/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.faqieh

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal object FaqiehUrls {
    const val BASE = "https://faqieh.com"
    const val API = "$BASE/api/v1"
    const val ICON = "$BASE/favicon.ico"
    private val kinds = setOf("media", "speakers", "channels", "playlists")
    val tabs = setOf("tracks", "videos", "playlists")
    val directories = listOf("speakers", "channels", "playlists")

    data class Directory(val kind: String, val video: Boolean = false) {
        val key get() = "browse/$kind/${if (video) "video" else "audio"}"
        val url get() = "$BASE/ar/$kind?mode=${if (video) "video" else "audio"}"
        val tab get() = if (kind == "playlists") "playlists" else "channels"
        val name get() = when (kind) { "speakers" -> "تصفح العلماء"; "channels" -> "تصفح القنوات"; else -> "تصفح قوائم التشغيل" }
    }

    data class Ref(val kind: String, val number: Long, val video: Boolean = false, val seconds: Long = 0) {
        val key get() = "$kind/$number/${if (video) "video" else "audio"}/$seconds"
        val url get() = "faqieh://$kind/$number?mode=${if (video) "video" else "audio"}" + if (seconds > 0) "&t=$seconds" else ""
    }

    fun uri(value: String): URI? = try {
        URI(value).takeIf { it.userInfo == null && it.host != null && it.rawPath == it.path }
    } catch (_: Exception) { null }

    fun query(uri: URI): Map<String, String> {
        if (uri.rawQuery.isNullOrEmpty()) return emptyMap()
        val pairs = uri.rawQuery.split('&').map {
            val parts = it.split('=', limit = 2)
            URLDecoder.decode(parts[0], "UTF-8") to URLDecoder.decode(parts.getOrElse(1) { "" }, "UTF-8")
        }
        if (pairs.map { it.first }.distinct().size != pairs.size) throw ParsingException("Duplicate Faqieh URL parameter")
        return pairs.toMap()
    }

    private fun path(uri: URI): List<String>? = when {
        uri.scheme == "faqieh" && uri.port == -1 -> listOf(uri.host) + uri.path.removePrefix("/").split('/')
        uri.scheme in listOf("http", "https") && uri.host.lowercase() in setOf("faqieh.com", "www.faqieh.com") &&
            uri.port in listOf(-1, if (uri.scheme == "https") 443 else 80) -> uri.path.removePrefix("/").split('/').let {
                if (it.firstOrNull() in listOf("ar", "en")) it.drop(1) else it
            }
        else -> null
    }

    fun directory(value: String, defaultVideo: Boolean = false): Directory? { return try {
        val uri = uri(value) ?: return null
        val parts = path(uri) ?: return null
        val kind = when {
            uri.scheme != "faqieh" && parts.size == 1 -> parts[0]
            uri.scheme == "faqieh" && parts.size == 2 && parts[0] == "browse" -> parts[1]
            else -> return null
        }
        if (kind !in directories) return null
        val params = query(uri)
        if (params.keys.any { it != "mode" }) return null
        val video = when (params["mode"]) { null -> defaultVideo; "audio" -> false; "video" -> true; else -> return null }
        Directory(kind, video).takeIf { uri.fragment == null || uri.fragment == it.tab }
    } catch (_: Exception) { null } }

    fun directoryKey(key: String): Directory? {
        val parts = key.split('/')
        return if (parts.size == 3 && parts[0] == "browse" && parts[1] in directories && parts[2] in setOf("audio", "video"))
            Directory(parts[1], parts[2] == "video") else null
    }

    fun ref(value: String, defaultVideo: Boolean = false): Ref? { return try {
        val uri = uri(value) ?: return null
        val parts = path(uri) ?: return null
        if (parts.size != 2 || parts[0] !in kinds || !Regex("[1-9][0-9]*").matches(parts[1])) return null
        val number = parts[1].toLongOrNull() ?: return null
        val params = query(uri)
        if (params.keys.any { it !in setOf("mode", "t") }) return null
        val video = when (params["mode"]) { null -> defaultVideo; "audio" -> false; "video" -> true; else -> return null }
        val seconds = params["t"]?.let {
            if (!Regex("[0-9]+(\\.[0-9]+)?").matches(it)) return null
            it.toDoubleOrNull()?.takeIf { time -> time.isFinite() && time >= 0 && time <= Int.MAX_VALUE }?.toLong() ?: return null
        } ?: 0L
        if (parts[0] != "media" && seconds != 0L) return null
        if (uri.fragment != null && (parts[0] !in setOf("speakers", "channels") || uri.fragment !in tabs)) return null
        Ref(parts[0], number, video, seconds)
    } catch (_: Exception) { null } }

    fun fromKey(key: String): Ref {
        val parts = key.split('/')
        if (parts.size != 4) throw ParsingException("Invalid Faqieh resource ID")
        val ref = ref("faqieh://${parts[0]}/${parts[1]}?mode=${parts[2]}&t=${parts[3]}")
        return ref ?: throw ParsingException("Invalid Faqieh resource ID")
    }

    fun file(value: String?): String? = value?.takeIf {
        val uri = uri(it)
        uri != null && uri.scheme == "https" && uri.port in listOf(-1, 443) && uri.host.lowercase() == "files.faqieh.com" && uri.fragment == null
    }

    fun image(value: String?): String? = value?.takeIf {
        val uri = uri(it)
        uri != null && uri.scheme == "https" && uri.port in listOf(-1, 443) &&
            uri.host.lowercase() in setOf("faqieh.com", "files.faqieh.com", "i.ytimg.com", "img.youtube.com")
    }

    fun youtube(value: String?, seconds: Long = 0): String? { return try {
        val uri = value?.let(::uri) ?: return null
        if (uri.scheme !in setOf("http", "https") || uri.port !in listOf(-1, if (uri.scheme == "https") 443 else 80) ||
            uri.host.lowercase() !in setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be")) return null
        val id = NewPipe.getService("YouTube").streamLHFactory.getId(value)
        if (!Regex("[A-Za-z0-9_-]{11}").matches(id)) return null
        "https://www.youtube.com/watch?v=$id" + if (seconds > 0) "&t=${seconds}s" else ""
    } catch (_: Exception) { null } }

    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
