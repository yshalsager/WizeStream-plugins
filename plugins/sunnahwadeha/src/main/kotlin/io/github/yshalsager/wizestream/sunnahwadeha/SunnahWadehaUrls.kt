/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.sunnahwadeha

import java.net.URI
import java.net.URLEncoder
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal object SunnahWadehaUrls {
    const val BASE = "https://sunnahwadeha.com"
    const val API = "$BASE/api"
    const val CDN = "cdn.sunnahwadeha.com"
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    fun number(value: Any?): Long = value?.toString()?.takeIf { Regex("[1-9][0-9]*").matches(it) }?.toLongOrNull()
        ?: throw ParsingException("Invalid Sunnah Wadeha ID")
    private fun uri(value: String): URI? = try { URI(value) } catch (_: Exception) { null }
    private fun publicPath(value: String): String? = uri(value)?.takeIf {
        it.scheme == "https" && it.host in listOf("sunnahwadeha.com", "www.sunnahwadeha.com") && it.port == -1 && it.rawUserInfo == null
    }?.rawPath
    fun lesson(value: String): Long? = ref(value, "lesson", "api/lessons")
    fun series(value: String): Long? = ref(value, "series", "series")
    private fun ref(value: String, kind: String, path: String): Long? {
        val u = uri(value) ?: return null
        val id = if (u.scheme == "sunnahwadeha" && u.rawAuthority == kind && u.rawQuery == null && u.rawFragment == null) {
            Regex("/([1-9][0-9]*)").matchEntire(u.rawPath)?.groupValues?.get(1)
        } else publicPath(value)?.let { Regex("/$path/([1-9][0-9]*)/?").matchEntire(it)?.groupValues?.get(1) }
        return id?.toLongOrNull()
    }
    fun channel(value: String): String? {
        if (value == "sunnahwadeha://root") return "root"
        val u = uri(value) ?: return null
        if (u.rawQuery != null || u.rawFragment != null) return null
        return when (publicPath(value)) { "", "/" -> "root"; "/series", "/series/" -> "series"; else -> null }
    }
    fun lessonUrl(id: Long) = "sunnahwadeha://lesson/${number(id)}"
    fun seriesUrl(id: Long) = "$BASE/series/${number(id)}"
    fun channelUrl(id: String) = when (id) { "root" -> BASE; "series" -> "$BASE/series"; else -> throw ParsingException("Invalid Sunnah Wadeha channel") }
    fun media(value: Any?): String? = (value as? String)?.takeIf { text ->
        val u = uri(text) ?: return@takeIf false
        u.scheme == "https" && u.host == CDN && u.rawUserInfo == null && u.port == -1 && u.rawFragment == null &&
            !Regex("(?i)(%2e|%2f|%5c)").containsMatchIn(u.rawPath) && u.rawPath.split('/').none { it == "." || it == ".." }
    }
}
