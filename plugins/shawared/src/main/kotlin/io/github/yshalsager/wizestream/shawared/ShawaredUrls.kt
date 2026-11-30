/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shawared

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal object ShawaredUrls {
    const val BASE = "https://shawared.com"
    const val CONTENT = "$BASE/content/v1"
    const val AUDIO = "https://audio.shawared.com"
    private val slug = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")
    fun validId(id: String) = slug.matches(id)
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
    fun decode(value: String): String = URLDecoder.decode(value, "UTF-8")

    data class Track(val poem: String, val recording: String? = null, val bayt: Int? = null) {
        val key get() = "$poem/${recording.orEmpty()}" + (bayt?.let { "/$it" } ?: "")
        val url get() = "$BASE/poems/$poem" + listOfNotNull(recording?.let { "recording=$it" }, bayt?.let { "b=$it" })
            .joinToString("&").let { if (it.isEmpty()) "" else "?$it" }
    }

    private fun uri(url: String): URI? = try {
        URI(url).takeIf { it.scheme == "https" && it.host == "shawared.com" && it.rawUserInfo == null && it.port == -1 }
    } catch (_: Exception) { null }
    private fun path(uri: URI): String = if (uri.rawPath.startsWith("/en/")) uri.rawPath.removePrefix("/en") else uri.rawPath

    fun track(url: String): Track? = try {
        val uri = uri(url)
        val match = uri?.let { Regex("/poems/([a-z0-9-]+)/?").matchEntire(path(it)) }
        if (match == null || !validId(match.groupValues[1])) null else {
            val query = uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.map { it.split('=', limit = 2) }
                .map { decode(it[0]) to decode(it.getOrElse(1) { "" }) }
            val recordings = query.filter { it.first == "recording" }.map { it.second }
            val verses = query.filter { it.first == "b" }.map { it.second }
            if (recordings.size > 1 || verses.size > 1 || recordings.any { !validId(it) } || verses.any { it.toIntOrNull()?.let { n -> n > 0 } != true }) null
            else Track(match.groupValues[1], recordings.firstOrNull(), verses.firstOrNull()?.toInt())
        }
    } catch (_: IllegalArgumentException) { null }

    fun trackKey(id: String): Track {
        val parts = id.split('/')
        if (parts.size !in 2..3 || !validId(parts[0]) || (parts[1].isNotEmpty() && !validId(parts[1]))) throw ParsingException("Invalid Shawared recording ID")
        val verse = parts.getOrNull(2)?.toIntOrNull()
        if (parts.size == 3 && (verse == null || verse <= 0)) throw ParsingException("Invalid Shawared verse")
        return Track(parts[0], parts[1].ifEmpty { null }, verse)
    }

    fun channel(url: String): String? {
        val uri = uri(url) ?: return null
        if (uri.rawQuery != null) return null
        val parts = path(uri).removePrefix("/").removeSuffix("/").split('/')
        if (parts.size !in 1..2 || parts[0] !in listOf("poets", "reciters") || (parts.size == 2 && !validId(parts[1]))) return null
        return parts.joinToString("/")
    }
    fun channelUrl(id: String): String = "$BASE/$id".also {
        if (channel(it) != id) throw ParsingException("Invalid Shawared channel ID")
    }
    fun audio(key: String, poem: String): String {
        if (!Regex("${Regex.escape(poem)}/[a-z0-9]+(?:-[a-z0-9]+)*(?:\\.[a-f0-9]{12})?\\.m4a").matches(key)) throw ParsingException("Invalid Shawared audio key")
        return "$AUDIO/$key"
    }
}
