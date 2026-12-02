/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.sunnahwadeha

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonParserException
import java.io.ByteArrayOutputStream
import java.time.Instant
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

internal fun invalid(message: String): Nothing = throw ParsingException("Sunnah Wadeha: $message")
internal fun JsonObject.recordId() = SunnahWadehaUrls.number(this["id"])
internal fun JsonObject.title(): String = getString("title", "").takeIf { it.isNotBlank() } ?: invalid("missing title")
internal fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray ?: invalid("missing $key")).map { it as? JsonObject ?: invalid("invalid $key") }
internal fun publicSeries(row: JsonObject) = row.getString("scope", "") == "public"
internal fun visibleLesson(row: JsonObject, at: Long): Boolean {
    if (!publicSeries(row["series"] as? JsonObject ?: return false) || row["hidden"] != false) return false
    val visible = row["visibleFrom"] ?: return true
    return try { Instant.parse(visible as? String ?: return false).toEpochMilli() <= at } catch (_: Exception) { false }
}
internal fun audioFormat(row: JsonObject): MediaFormat? = when ((row["audioFile"] as? JsonObject)?.getString("mimeType", "")) {
    "audio/ogg", "application/ogg" -> MediaFormat.OGG
    "audio/mpeg" -> MediaFormat.MP3
    "audio/mp4", "audio/x-m4a" -> MediaFormat.M4A
    else -> null
}
internal fun audioUrl(row: JsonObject): String? = SunnahWadehaUrls.media((row["audioFile"] as? JsonObject)?.getString("url", null))
internal fun image(row: JsonObject): String {
    val series = row["series"] as? JsonObject
    val book = row["explainedBook"] as? JsonObject
    val image = (row["coverImage"] ?: series?.get("coverImage") ?: book?.get("coverImage")) as? JsonObject ?: return ""
    val sizes = image["sizes"] as? JsonObject
    return listOf("thumbnail", "card").firstNotNullOfOrNull { key -> SunnahWadehaUrls.media((sizes?.get(key) as? JsonObject)?.get("url")) }
        ?: SunnahWadehaUrls.media(image["url"]).orEmpty()
}
internal fun plainText(value: Any?): String {
    if (value is String) return value.also { if (it.length > 65536) invalid("description too long") }
    val root = (value as? JsonObject)?.get("root") as? JsonObject ?: return ""
    val out = StringBuilder()
    var nodes = 0
    fun visit(row: JsonObject, depth: Int) {
        if (++nodes > 10000 || depth > 32 || out.length > 65536) invalid("description too large")
        when (row.getString("type", "")) {
            "text" -> out.append(row.getString("text", ""))
            "linebreak" -> out.append('\n')
            else -> {
                (row["children"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().forEach { visit(it, depth + 1) }
                if (row.getString("type", "") in listOf("paragraph", "heading", "listitem")) out.append('\n')
            }
        }
        if (out.length > 65536) invalid("description too long")
    }
    visit(root, 0)
    return out.toString().replace(Regex("\n{3,}"), "\n\n").trim()
}
internal data class PayloadPage(val rows: List<JsonObject>, val next: Int?)
internal const val MAX_RESPONSE = 4 * 1024 * 1024
internal fun readBody(response: StreamingResponse): String {
    if ((response.getHeader("Content-Length")?.toLongOrNull() ?: 0L) > MAX_RESPONSE) invalid("response too large")
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = response.body().read(buffer, 0, minOf(buffer.size, MAX_RESPONSE - out.size() + 1))
        if (n < 0) break
        if (out.size() + n > MAX_RESPONSE) invalid("response too large")
        out.write(buffer, 0, n)
    }
    return out.toByteArray().toString(Charsets.UTF_8)
}

internal class SunnahWadehaApi(private val now: () -> Long = System::currentTimeMillis) {
    private data class Cached(val until: Long, val body: JsonObject)
    private val cache = object : LinkedHashMap<String, Cached>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > 16
    }
    @Volatile private var retryUntil = 0L
    fun cutoff() = now() / 60000 * 60000
    fun clock() = now()
    fun get(kind: String, params: Map<String, String>, page: Int, at: Long, downloader: Downloader, fresh: Boolean = false): PayloadPage {
        if (kind !in listOf("lessons", "series") || page < 1 || at < 0 || at > now()) invalid("invalid API request")
        val visibility = if (kind == "lessons") mapOf(
            "where[series.scope][equals]" to "public", "where[hidden][not_equals]" to "true",
            "where[or][0][visibleFrom][exists]" to "false", "where[or][1][visibleFrom][less_than_equal]" to Instant.ofEpochMilli(at).toString()
        ) else mapOf("where[scope][equals]" to "public")
        val query = (mapOf("depth" to "2", "limit" to "20", "sort" to "-createdAt,-id") + params + visibility + mapOf("page" to page.toString()))
            .toSortedMap().entries.joinToString("&") { "${SunnahWadehaUrls.encode(it.key)}=${SunnahWadehaUrls.encode(it.value)}" }
        val url = "${SunnahWadehaUrls.API}/$kind?$query"
        if (!fresh) synchronized(cache) { cache[url]?.takeIf { it.until > now() }?.let { return parsePage(it.body, page) } }
        if (now() < retryUntil) throw ExtractionException("Sunnah Wadeha rate limited; try again later")
        val parsed = try {
            downloader.getStreaming(url, mapOf("Accept" to listOf("application/json")), null, 30000).use { response ->
                if (response.responseCode() == 429) {
                    retryUntil = now() + (response.getHeader("Retry-After")?.toLongOrNull()?.coerceIn(1, 3600) ?: 60) * 1000
                    throw ExtractionException("Sunnah Wadeha rate limited; try again later")
                }
                if (response.responseCode() in listOf(404, 410)) throw ContentNotAvailableException("Sunnah Wadeha item unavailable")
                if (response.responseCode() != 200) throw ExtractionException("Sunnah Wadeha API HTTP ${response.responseCode()}")
                try { JsonParser.`object`().from(readBody(response)) } catch (e: JsonParserException) { throw ParsingException("Invalid Sunnah Wadeha JSON", e) }
            }
        } catch (_: ReCaptchaException) {
            // shortcut: the host can hide 429 headers; use a 60s cooldown until it exposes them.
            retryUntil = now() + 60000
            throw ExtractionException("Sunnah Wadeha request blocked; retry later")
        }
        val result = parsePage(parsed, page)
        if (!fresh) synchronized(cache) { cache[url] = Cached(now() + 5 * 60000, parsed) }
        return result
    }
    private fun parsePage(body: JsonObject, current: Int): PayloadPage {
        if (body["page"]?.toString()?.toIntOrNull() != current || body["hasNextPage"] !is Boolean) invalid("invalid pagination")
        val next = if (body.getBoolean("hasNextPage")) body["nextPage"]?.toString()?.toIntOrNull()?.takeIf { it.toLong() == current.toLong() + 1 }
            ?: invalid("invalid next page") else null
        if (next == null && body["nextPage"] != null) invalid("unexpected next page")
        val rows = body.objects("docs")
        rows.forEach { it.recordId(); it.title() }
        return PayloadPage(rows, next)
    }
    fun detail(kind: String, id: Long, downloader: Downloader): JsonObject {
        val page = get(kind, mapOf("where[id][equals]" to id.toString(), "limit" to "1"), 1, now(), downloader, fresh = true)
        val row = page.rows.singleOrNull()?.takeIf { it.recordId() == id } ?: throw ContentNotAvailableException("Sunnah Wadeha item unavailable")
        if (if (kind == "lessons") !visibleLesson(row, now()) else !publicSeries(row)) throw ContentNotAvailableException("Sunnah Wadeha item unavailable")
        return row
    }
    fun cachedLessons(): List<JsonObject> = synchronized(cache) {
        cache.entries.filter { it.key.startsWith("${SunnahWadehaUrls.API}/lessons?") && it.value.until > now() }
            .flatMap { it.value.body.objects("docs") }.distinctBy { it.recordId() }
    }
}
