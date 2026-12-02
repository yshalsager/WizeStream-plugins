/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.albadr

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal fun invalid(message: String): Nothing = throw ParsingException("AlBadr: $message")
internal object AlBadrUrls {
    const val BASE = "https://www.al-badr.net"
    const val MIXLR = "https://apicdn.mixlr.com/v3/channel_view/albadrnet"
    const val LIVE = "$BASE/streaming"
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    fun decode(value: String): String = try { URLDecoder.decode(value, "UTF-8") } catch (_: IllegalArgumentException) { invalid("invalid encoding") }
    fun number(value: String): String = value.takeIf { Regex("[1-9][0-9]{0,5}").matches(it) } ?: invalid("invalid ID")
    fun uri(value: String): URI? = try { URI(value) } catch (_: Exception) { null }
    fun web(value: String): URI? = uri(value)?.takeIf { u ->
        u.scheme in listOf("https", "http") && u.host in listOf("www.al-badr.net", "al-badr.net") && u.port == -1 && u.rawUserInfo == null &&
            !Regex("(?i)%25|%00|%2e|%2f|%5c").containsMatchIn(u.rawPath) && u.rawPath.split('/').none { it == "." || it == ".." }
    }
    fun key(value: String): String? {
        if (value == LIVE) return "live/mixlr"
        val own = uri(value)?.takeIf { it.scheme == "albadr" && it.rawQuery == null && it.rawFragment == null && it.port == -1 && it.rawUserInfo == null }
        val path = if (own != null) own.rawAuthority + own.rawPath else {
            val u = web(value)?.takeIf { it.rawFragment == null } ?: return null
            if (u.rawQuery != null) {
                if (!Regex("/sub/[1-9][0-9]{0,5}/?").matches(u.path)) return null
                val pairs = u.rawQuery.split('&').map { it.split('=', limit = 2) }
                if (pairs.any { it.size != 2 } || pairs.map { it[0] }.distinct().size != pairs.size) return null
                if (pairs.any { (key, value) -> key != "q" && key != "page" || key == "q" && value.isNotEmpty() || key == "page" && value.toIntOrNull()?.let { it in 0..2_000_000 } != true }) return null
            }
            when {
                u.path.trim('/') == "" -> "root"
                u.path.startsWith("/detail/") -> "lesson/" + u.path.removePrefix("/detail/").trimEnd('/')
                u.path.startsWith("/category/") -> "category/" + u.path.removePrefix("/category/").trimEnd('/')
                u.path.startsWith("/sub/") -> "series/" + u.path.removePrefix("/sub/").trimEnd('/')
                u.path.trimEnd('/') == "/streaming" -> "live/mixlr"
                u.rawPath.startsWith("/download/esound/") && u.rawPath.endsWith(".mp3", true) -> "media/" + encode(u.rawPath.removePrefix("/download/esound/"))
                else -> return null
            }
        }
        return try {
            when {
                path in listOf("root", "categories", "series", "live/mixlr") -> path
                path.startsWith("lesson/") && Regex("[A-Za-z0-9_-]{1,128}").matches(path.removePrefix("lesson/")) -> path
                path.startsWith("category/") -> path.takeIf { number(it.removePrefix("category/")) in CATEGORIES }
                path.startsWith("series/") -> path.also { number(it.removePrefix("series/")) }
                path.startsWith("media/") -> media("$BASE/download/esound/${decode(path.removePrefix("media/"))}")?.let { "media/" + encode(uri(it)!!.rawPath.removePrefix("/download/esound/")) }
                else -> null
            }
        } catch (_: ParsingException) { null }
    }
    fun url(key: String): String = when {
        key == "root" -> BASE
        key in listOf("categories", "series") -> "albadr://$key"
        key == "live/mixlr" -> LIVE
        key.startsWith("lesson/") -> "$BASE/detail/${key.removePrefix("lesson/")}"
        key.startsWith("category/") -> "$BASE/category/${number(key.removePrefix("category/"))}"
        key.startsWith("series/") -> "$BASE/sub/${number(key.removePrefix("series/"))}"
        key.startsWith("media/") -> "$BASE/download/esound/${decode(key.removePrefix("media/"))}"
        else -> invalid("unsupported identity")
    }.also { if (AlBadrUrls.key(it) != key) invalid("invalid identity") }
    fun media(value: String): String? = web(value)?.takeIf { it.rawQuery == null && it.rawFragment == null && it.rawPath.startsWith("/download/esound/") &&
        it.rawPath.endsWith(".mp3", true) && it.rawPath.removePrefix("/download/esound/").isNotBlank() }?.let { "$BASE${it.rawPath}" }
    fun request(path: String, query: String = "", offset: Int = 0): String {
        if (offset !in 0..2_000_000) invalid("invalid offset")
        if (path != "/" && path != "/search/" && !Regex("/(category|sub)/[1-9][0-9]{0,5}/?").matches(path) &&
            !Regex("/detail/[A-Za-z0-9_-]{1,128}").matches(path)) invalid("invalid request path")
        return BASE + path + if (path == "/search/" || offset > 0) "?q=${encode(query)}" + if (offset > 0) "&page=$offset" else "" else ""
    }
}
