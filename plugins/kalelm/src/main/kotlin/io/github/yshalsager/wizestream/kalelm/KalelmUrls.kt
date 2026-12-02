/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.kalelm

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal fun invalid(message: String): Nothing = throw ParsingException("كنوز العلم: $message")
internal object KalelmUrls {
    const val BASE = "https://kalelm.com"
    const val ARCHIVE = "https://drosuae.com"
    val types = setOf("lessons", "clips", "lectures", "seremons", "quran", "manthomat")
    val currentTypes = types - setOf("quran", "manthomat")
    val taxonomies = setOf("sheikh-name", "lesson-category")
    fun origin(source: String) = when (source) { "current" -> BASE; "archive" -> ARCHIVE; else -> invalid("مصدر غير صالح") }
    fun source(host: String?) = when (host) { "kalelm.com", "www.kalelm.com" -> "current"; "drosuae.com", "www.drosuae.com" -> "archive"; else -> null }
    fun number(s: String) = s.toLongOrNull()?.takeIf { it in 1..Int.MAX_VALUE && it.toString() == s }?.toString() ?: invalid("معرف غير صالح")
    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    fun decode(s: String): String = try { URLDecoder.decode(s, "UTF-8") } catch (_: IllegalArgumentException) { invalid("ترميز غير صالح") }
    fun uri(s: String): URI? = try { URI(s) } catch (_: Exception) { null }
    private fun slug(s: String): String = decode(s.replace("+", "%2B")).takeIf { it.isNotBlank() && it.length <= 500 && it !in listOf(".", "..") && it.none { c -> c in "/\\%?#" || c.code < 32 || c.code == 127 } }?.let(::encode) ?: invalid("اسم رابط غير صالح")
    fun media(value: Any?): String? {
        val raw = (value as? String)?.trim()?.takeIf { it.length in 1..4096 } ?: return null
        val parsed = uri(raw.replace(" ", "%20")) ?: return null
        // The successor CDN serves captured legacy HTTP paths over HTTPS; preserve the exact path.
        val u = if (parsed.scheme == "http" && parsed.host == "files.kalelm.com") uri("https:" + parsed.toString().substringAfter(':')) ?: return null else parsed
        return u.takeIf { it.scheme == "https" && it.host in setOf("kalelm.com", "drosuae.com", "files.kalelm.com", "files.drosuae.com") && it.port == -1 && it.rawUserInfo == null && it.rawQuery == null && it.rawFragment == null &&
            (it.rawPath.startsWith("/Download/") || it.rawPath.startsWith("/wp-content/uploads/")) && it.rawPath.endsWith(".mp3", true) && !Regex("(?i)%25|%00|%2e|%2f|%5c").containsMatchIn(it.rawPath) && it.path.split('/').none { p -> p in listOf(".", "..") } }?.toASCIIString()
    }
    fun key(url: String): String? = try {
        val u = uri(url)
        when {
            u == null || u.port != -1 || u.rawUserInfo != null || u.rawQuery != null || u.rawFragment != null -> null
            media(url) != null -> "file/${encode(media(url)!!)}"
            u.scheme == "https" && source(u.host) != null -> {
                val src = source(u.host)!!
                val p = u.rawPath.trim('/').split('/').let { if (it.first() == "ar") it.drop(1) else it }
                when {
                    p.isEmpty() || p == listOf("") -> "root"
                    p.size == 1 && p[0] in types && (src == "archive" || p[0] in currentTypes) -> "section/$src/${p[0]}"
                    p.size == 2 && p[0] in types && (src == "archive" || p[0] in currentTypes) -> "slug/$src/${p[0]}/${slug(p[1])}"
                    src == "current" && p.size == 2 && p[0] in setOf("sheikh-name", "lesson-page") -> "term-slug/${if (p[0] == "lesson-page") "lesson-category" else p[0]}/${slug(p[1])}"
                    else -> null
                }
            }
            u.scheme == "kalelm" -> {
                val p = (u.rawAuthority + u.rawPath).split('/')
                when {
                    p == listOf("root") -> "root"
                    p.size == 2 && p[0] == "directory" && p[1] in taxonomies -> p.joinToString("/")
                    p.size == 3 && p[0] == "section" && p[1] in setOf("current", "archive") && p[2] in types && (p[1] == "archive" || p[2] in currentTypes) -> p.joinToString("/")
                    p.size == 4 && p[0] == "content" && p[1] in setOf("current", "archive") && p[2] in types && (p[1] == "archive" || p[2] in currentTypes) -> "${p.take(3).joinToString("/")}/${number(p[3])}"
                    p.size == 3 && p[0] == "term" && p[1] in taxonomies -> "term/${p[1]}/${number(p[2])}"
                    p.size == 2 && p[0] == "playlist" -> "playlist/${number(p[1])}"
                    p.size == 4 && p[0] == "slug" && p[1] in setOf("current", "archive") && p[2] in types && (p[1] == "archive" || p[2] in currentTypes) -> "${p.take(3).joinToString("/")}/${slug(p[3])}"
                    p.size == 3 && p[0] == "term-slug" && p[1] in taxonomies -> "term-slug/${p[1]}/${slug(p[2])}"
                    else -> null
                }
            }
            else -> null
        }
    } catch (_: ParsingException) { null }
    fun url(key: String): String = when {
        key == "root" -> BASE
        key.startsWith("file/") -> media(decode(key.substringAfter('/'))) ?: invalid("ملف غير صالح")
        else -> "kalelm://$key"
    }.also { if (KalelmUrls.key(it) != key) invalid("معرف غير صالح") }
    fun query(s: String): Map<String, String> {
        val pairs = s.split('&').filter(String::isNotBlank).map { decode(it.substringBefore('=')) to decode(it.substringAfter('=', "")) }
        if (pairs.map { it.first }.distinct().size != pairs.size) invalid("معاملات مكررة")
        return pairs.toMap()
    }
}
