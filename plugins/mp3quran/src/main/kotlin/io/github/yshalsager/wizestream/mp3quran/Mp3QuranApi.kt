/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.mp3quran

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonParserException
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

internal fun bad(message: String): Nothing = throw ParsingException("MP3Quran: $message")
internal fun JsonObject.number(key: String) = Mp3QuranUrls.id(this[key])
internal fun JsonObject.label(key: String = "name"): String = getString(key, "").takeIf { it.isNotBlank() } ?: bad("missing $key")
internal fun Any?.objects(): List<JsonObject> = (this as? JsonArray ?: bad("expected an array")).map { it as? JsonObject ?: bad("invalid record") }
internal fun readMp3Body(response: StreamingResponse): String {
    val limit = 4 * 1024 * 1024
    if ((response.getHeader("Content-Length")?.toLongOrNull() ?: 0L) > limit) bad("response too large")
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = response.body().read(buffer, 0, minOf(buffer.size, limit - out.size() + 1))
        if (count < 0) break
        if (out.size() + count > limit) bad("response too large")
        out.write(buffer, 0, count)
    }
    return out.toByteArray().toString(Charsets.UTF_8)
}
internal val LANGUAGES = setOf("ar", "eng", "fr", "ru", "de", "es", "tr", "cn", "th", "ur", "bn", "bs", "ug", "fa", "tg", "ml", "tl", "id", "pt", "ha", "sw")
internal class Mp3QuranApi(private val now: () -> Long = System::currentTimeMillis) {
    private data class Cached(val until: Long, val value: Any)
    private val cache = object : LinkedHashMap<String, Cached>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > 16
    }
    private val retryUntil = ConcurrentHashMap<String, Long>()
    private fun url(path: String, language: String, params: Map<String, String>): String {
        if (language !in LANGUAGES) bad("invalid language")
        if (path.startsWith("text/")) {
            val surah = path.removePrefix("text/").toIntOrNull()?.takeIf { it in 1..114 } ?: bad("invalid Quran chapter")
            if (params.isNotEmpty()) bad("invalid Quran text parameters")
            return "${Mp3QuranUrls.TEXT}/$surah.min.json"
        }
        if (path !in setOf("reciters", "suwar", "riwayat", "radios", "live-tv", "recent_reads", "tafasir", "tafsir", "videos", "video_types", "ayat_timing/reads", "ayat_timing")) bad("invalid API path")
        val query = (if (path.startsWith("ayat_timing")) params else params + ("language" to language)).toSortedMap().entries.joinToString("&") {
            "${Mp3QuranUrls.encode(it.key)}=${Mp3QuranUrls.encode(it.value)}"
        }
        return "${Mp3QuranUrls.API}/$path" + if (query.isBlank()) "" else "?$query"
    }
    fun snapshot(path: String, language: String): Any? = synchronized(cache) { cache[url(path, language, emptyMap())]?.takeIf { it.until > now() }?.value }
    fun get(path: String, language: String, downloader: Downloader, params: Map<String, String> = emptyMap(), fresh: Boolean = false, timeoutMs: Long = 30000): Any {
        val address = url(path, language, params)
        val origin = if (path.startsWith("text/")) "text" else "api"
        if (!fresh) synchronized(cache) { cache[address]?.takeIf { it.until > now() }?.let { return it.value } }
        if (now() < (retryUntil[origin] ?: 0L)) throw ExtractionException("MP3Quran request cooldown; retry later")
        val value = try {
            downloader.getStreaming(address, mapOf("Accept" to listOf("application/json")), null, timeoutMs.coerceIn(1, 30000)).use { response ->
                if (response.responseCode() == 429) {
                    retryUntil[origin] = now() + (response.getHeader("Retry-After")?.toLongOrNull()?.coerceIn(1, 3600) ?: 60) * 1000
                    throw ExtractionException("MP3Quran rate limited; retry later")
                }
                if (response.responseCode() != 200) throw ExtractionException("MP3Quran API HTTP ${response.responseCode()}")
                val text = readMp3Body(response)
                val parsed: Any = try {
                    if (path.startsWith("ayat_timing")) JsonParser.array().from(text) else JsonParser.`object`().from(text)
                } catch (e: JsonParserException) { throw ParsingException("Invalid MP3Quran JSON", e) }
                if (parsed is JsonObject) {
                    when {
                        path.startsWith("text/") -> parsed["chapter"].objects()
                        path == "tafsir" -> (parsed["tafasir"] as? JsonObject ?: bad("missing tafsir")).get("soar").objects()
                        else -> parsed[when (path) { "live-tv" -> "livetv"; "recent_reads" -> "reads"; else -> path }].objects()
                    }
                } else parsed.objects()
                parsed
            }
        } catch (_: ReCaptchaException) {
            // shortcut: the host may hide 429 headers; use 60 seconds until they are exposed.
            retryUntil[origin] = now() + 60000
            throw ExtractionException("MP3Quran request blocked; retry later")
        }
        synchronized(cache) { cache[address] = Cached(now() + if (path.startsWith("text/") || path.startsWith("ayat_timing")) 86400000 else 300000, value) }
        return value
    }
    fun rows(path: String, language: String, downloader: Downloader, fresh: Boolean = false): List<JsonObject> {
        val body = get(path, language, downloader, fresh = fresh) as JsonObject
        return body[when (path) { "live-tv" -> "livetv"; "recent_reads" -> "reads"; else -> path }].objects().also { rows ->
            if (rows.distinctBy { it.number("id") }.size != rows.size) bad("duplicate catalog IDs")
        }
    }
}
