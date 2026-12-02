/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binbaz

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal fun invalid(message: String): Nothing = throw ParsingException("ابن باز: $message")
internal object BinBazUrls {
    const val BASE = "https://binbaz.org.sa"
    fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")
    fun decode(s: String): String = try { URLDecoder.decode(s, "UTF-8") } catch (_: IllegalArgumentException) { invalid("ترميز غير صالح") }
    fun uri(s: String): URI? = try { URI(s) } catch (_: Exception) { null }
    fun number(s: String) = s.toLongOrNull()?.takeIf { it in 1..Int.MAX_VALUE && it.toString() == s }?.toString() ?: invalid("معرف غير صالح")
    fun web(s: String): URI? = uri(s)?.takeIf { it.scheme == "https" && it.host == "binbaz.org.sa" && it.port == -1 && it.rawUserInfo == null && it.rawFragment == null }
    fun media(value: String): String? {
        val u = uri(value.trim()) ?: return null
        return u.takeIf { it.scheme == "https" && it.host == "files.zadapps.info" && it.port == -1 && it.rawUserInfo == null && it.rawQuery == null && it.rawFragment == null &&
            it.rawPath.startsWith("/binbaz.org.sa/") && it.rawPath.endsWith(".mp3", true) && value.length <= 4096 &&
            !Regex("(?i)%25|%00|%2e|%2f|%5c").containsMatchIn(it.rawPath) && it.path.split('/').none { p -> p == "." || p == ".." } }?.toASCIIString()
    }
    fun key(s: String): String? = try {
        if (media(s) != null) "file/${encode(media(s)!!)}" else {
            val u = web(s)
            if (u == null || u.rawQuery != null) null else {
                val p = u.rawPath.trim('/').split('/')
                when {
                    p.any { decode(it.replace("+", "%2B")).let { part -> part in listOf(".", "..") || '/' in part || '\\' in part || part.any { c -> c.code < 32 || c.code == 127 } } } -> null
                    p == listOf("") -> "root"
                    p.size == 3 && p[1] == "kind" && "${p[0]}/${p[2]}" in SECTIONS -> "section/${p[0]}/${p[2]}"
                    p.size == 3 && p[0] in listOf("fatwas", "audios") && p[1] != "series" && p[2].isNotBlank() -> "${p[0]}/${number(p[1])}"
                    p.size == 4 && p.take(2) == listOf("audios", "series") && p[3].isNotBlank() -> "series/${number(p[2])}"
                    p.size == 3 && p[0] == "byreference" && p[1] in listOf("fatwas", "audios") -> "${p[1]}/${number(p[2])}"
                    p.size == 4 && p.take(3) == listOf("byreference", "audios", "series") -> "series/${number(p[3])}"
                    else -> null
                }
            }
        }
    } catch (_: ParsingException) { null }
    fun url(key: String): String = when {
        key == "root" -> BASE
        key.startsWith("section/") -> "$BASE/${key.removePrefix("section/").replace("/", "/kind/")}"
        key.startsWith("series/") -> "$BASE/byreference/audios/series/${number(key.substringAfter('/'))}"
        key.startsWith("file/") -> media(decode(key.substringAfter('/'))) ?: invalid("ملف غير صالح")
        key.substringBefore('/') in listOf("fatwas", "audios") && key.count { it == '/' } == 1 -> "$BASE/byreference/${key.substringBefore('/')}/${number(key.substringAfter('/'))}"
        else -> invalid("رابط غير صالح")
    }.also { if (BinBazUrls.key(it) != key) invalid("معرف غير صالح") }
    fun params(u: URI): Map<String, String> {
        val pairs = u.rawQuery.orEmpty().split('&').filter(String::isNotBlank).map { decode(it.substringBefore('=')) to decode(it.substringAfter('=', "")) }
        if (pairs.map { it.first }.distinct().size != pairs.size) invalid("معاملات مكررة")
        return pairs.toMap()
    }
    fun search(query: String, type: String, page: Int): String {
        if (query.length !in 2..500 || type !in listOf("fatwa", "audio", "audio_series") || page !in 1..100000) invalid("بحث غير صالح")
        return "$BASE/api/search?q=${encode(query)}&type=$type&operator=OR&page=$page"
    }
    fun listUrl(value: String, owner: String): String {
        val u = web(value) ?: invalid("صفحة غير صالحة")
        val params = params(u)
        if (params.keys.any { it != "page" } || params["page"]?.toIntOrNull()?.let { it !in 1..100000 } == true || params.containsKey("page") && params["page"]?.toIntOrNull() == null) invalid("صفحة غير صالحة")
        if (key("$BASE${u.rawPath}") != owner) invalid("صفحة من قائمة أخرى")
        if (params.containsKey("page") && u.rawPath.startsWith("/byreference/")) invalid("رابط مرجعي يفقد رقم الصفحة")
        return u.toASCIIString()
    }
}
