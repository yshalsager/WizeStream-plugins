/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binothaimeen

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal fun invalid(message: String): Nothing = throw ParsingException("ابن عثيمين: $message")
internal object BinOthaimeenUrls {
    const val BASE = "https://binothaimeen.net"
    const val API = "https://shekhapi.binothaimeen.net"
    const val SEARCH = "https://shekhcp.binothaimeen.net/api/search-data"
    const val SOUND = "https://sounds.binothaimeen.net"
    private val uuid = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    fun id(value: Any?): String = (value as? String)?.takeIf { uuid.matches(it) }?.lowercase(Locale.ROOT) ?: invalid("معرف غير صالح")
    fun uri(value: String): URI? = try { URI(value) } catch (_: Exception) { null }
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    fun decode(value: String): String = try { URLDecoder.decode(value, "UTF-8") } catch (_: IllegalArgumentException) { invalid("ترميز غير صالح") }
    fun media(value: Any?): String? {
        val raw = (value as? String)?.trim()?.takeIf { it.isNotBlank() && it.length <= 4096 } ?: return null
        val address = if (raw.startsWith("/storage/")) SOUND + raw else if (!raw.contains(":") && !raw.startsWith('/')) "$SOUND/storage/$raw" else raw
        val u = uri(address.replace(" ", "%20")) ?: return null
        return if (u.scheme == "https" && u.host == "sounds.binothaimeen.net" && u.rawUserInfo == null && u.port == -1 && u.rawQuery == null && u.rawFragment == null &&
            u.rawPath.startsWith("/storage/") && u.rawPath.endsWith(".mp3", true) && !Regex("(?i)%25|%00|%2e|%2f|%5c").containsMatchIn(u.rawPath) &&
            u.rawPath.split('/').none { it == "." || it == ".." }) u.toASCIIString() else null
    }
    private fun official(u: URI) = u.scheme == "https" && u.host in listOf("binothaimeen.net", "www.binothaimeen.net", "shekh.binothaimeen.net")
    private fun webKey(u: URI): String? {
        val parts = u.rawPath.trim('/').split('/').let { if (it.first().matches(Regex("[a-z]{2}"))) it.drop(1) else it }
        if (parts == listOf("") || parts.isEmpty()) return "root"
        if (parts.first() != "voice_library") return null
        val rest = parts.drop(2)
        return when {
            parts.getOrNull(1) == "lessonDetails" && rest.size in 2..4 -> "audio/${id(rest[if (rest.size == 2) 1 else 2])}"
            parts.getOrNull(1) == "sectionDetails" && rest.size in 4..5 -> "section/${id(rest[3])}"
            parts.size in 5..6 && parts[3] == "lesson" -> "section/${id(parts[4])}"
            parts.size in 3..4 -> "section/${id(parts[2])}"
            else -> null
        }
    }
    fun key(url: String): String? = try {
        val u = uri(url)
        when {
            u == null || u.rawUserInfo != null || u.port != -1 || u.rawFragment != null -> null
            u.rawQuery != null && !(official(u) && u.rawQuery in listOf("", "CategoryTree=true")) -> null
            official(u) -> webKey(u)?.takeUnless { u.rawQuery == "CategoryTree=true" && !it.startsWith("audio/") }
            media(url) != null -> "file/" + encode(media(url)!!)
            u.scheme == "binothaimeen" -> {
                val parts = (u.rawAuthority + u.rawPath).split('/')
                when {
                    parts == listOf("root") -> "root"
                    parts.size == 2 && parts[0] in listOf("section", "audio") -> "${parts[0]}/${id(parts[1])}"
                    parts.size == 3 && parts[0] == "playlist" && parts[1] == "section" -> "playlist/section/${id(parts[2])}"
                    parts.size == 3 && parts[0] == "audio" -> { id(parts[2]); "audio/${id(parts[1])}" }
                    else -> null
                }
            }
            else -> null
        }
    } catch (_: ParsingException) { null }
    fun url(key: String): String = when {
        key == "root" -> BASE
        key.startsWith("file/") -> media(decode(key.removePrefix("file/"))) ?: invalid("رابط صوتي غير صالح")
        else -> "binothaimeen://$key".also { if (BinOthaimeenUrls.key(it) != key) invalid("معرف غير صالح") }
    }
}
