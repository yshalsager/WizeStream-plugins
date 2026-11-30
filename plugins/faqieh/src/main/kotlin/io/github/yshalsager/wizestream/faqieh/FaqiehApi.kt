/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.faqieh

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

internal fun resourceId(value: Any?): Long = value?.toString()?.takeIf { Regex("[1-9][0-9]*").matches(it) }?.toLongOrNull()
    ?: throw ParsingException("Invalid Faqieh resource ID")
internal fun JsonObject.resourceId(): Long = resourceId(get("id"))
internal fun JsonArray.objects(): List<JsonObject> = map { it as? JsonObject ?: throw ParsingException("Invalid Faqieh record") }
internal fun JsonObject.rows(key: String): List<JsonObject> = getArray(key, JsonArray()).objects()
internal fun JsonObject.label(): String = getString("title", getString("name", "")).takeIf { it.isNotBlank() }
    ?: throw ParsingException("Missing Faqieh title")
internal fun JsonObject.image(key: String): String = getObject(key, JsonObject()).values.filterIsInstance<String>()
    .firstNotNullOfOrNull(FaqiehUrls::image) ?: FaqiehUrls.ICON
internal fun searchable(query: String) = query.count(Char::isLetterOrDigit) >= 3
internal fun continuationNumber(value: Any?, current: Int, searching: Boolean): Int? {
    if (value == null) return null
    return value.toString().toIntOrNull()?.takeIf { it > current && (!searching || it <= 100) }
        ?: throw ParsingException("Invalid Faqieh continuation page")
}
internal fun transcriptTime(hit: JsonObject): Long = (hit["start_time"] as? Number)?.toDouble()
    ?.takeIf { it.isFinite() && it >= 0 && it <= Int.MAX_VALUE }?.toLong()
    ?: throw ParsingException("Invalid Faqieh transcript timestamp")

internal class FaqiehApi(private val now: () -> Long = System::currentTimeMillis) {
    private data class Cached(val path: String, val expires: Long, val body: JsonObject)
    private val cache = object : LinkedHashMap<String, Cached>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>) = size > 16
    }
    @Volatile private var retryUntil = 0L

    fun get(path: String, params: Map<String, String>, downloader: Downloader, fresh: Boolean = false): JsonObject {
        if (!Regex("/(speakers|channels|playlists|media)(/[1-9][0-9]*)?|/search").matches(path)) throw ParsingException("Invalid Faqieh API path")
        val query = (mapOf("locale" to "ar") + params).toSortedMap().entries.joinToString("&") { (key, value) ->
            "${FaqiehUrls.encode(key)}=${FaqiehUrls.encode(value)}"
        }
        val url = "${FaqiehUrls.API}$path?$query"
        if (!fresh) synchronized(cache) { cache[url]?.takeIf { it.expires > now() }?.let { return it.body } }
        if (now() < retryUntil) throw ExtractionException("Faqieh rate limit: retry in ${(retryUntil - now() + 999) / 1000} seconds")
        val response = try { downloader.get(url) } catch (_: ReCaptchaException) {
            // shortcut: the host hides 429 headers; use the API's documented 60s until headers are exposed.
            retryUntil = now() + 60_000
            throw ExtractionException("Faqieh rate limit: retry in 60 seconds")
        }
        if (response.responseCode() == 429) {
            val delay = response.getHeader("Retry-After")?.toLongOrNull()?.coerceIn(1, 3600) ?: 60
            retryUntil = now() + delay * 1000
            throw ExtractionException("Faqieh rate limit: retry in $delay seconds")
        }
        if (response.responseCode() == 404) throw ContentNotAvailableException("Faqieh record not found")
        if (response.responseCode() != 200) throw ExtractionException("Faqieh API returned HTTP ${response.responseCode()}")
        val body = try { JsonParser.`object`().from(response.responseBody()) } catch (error: Exception) {
            throw ParsingException("Invalid Faqieh API response", error)
        }
        val detail = path == "/search" || path.count { it == '/' } > 1
        if (if (detail) body["data"] !is JsonObject else body["data"] !is JsonArray) throw ParsingException("Invalid Faqieh API data")
        if (path == "/search") {
            params["types"].orEmpty().split(',').filter { it.isNotBlank() }.forEach { type ->
                val section = body.getObject("data")[type] as? JsonObject ?: throw ParsingException("Missing Faqieh search section")
                val results = section["results"] as? JsonArray ?: throw ParsingException("Missing Faqieh search results")
                results.objects().forEach {
                    it.resourceId()
                    if (type == "transcripts") { resourceId(it["medium_id"]); transcriptTime(it) } else it.label()
                }
                continuationNumber(section["next_page"], params["page"]?.toIntOrNull() ?: 1, true)
            }
        } else if (detail) {
            val row = body.getObject("data")
            if (row.resourceId() != path.substringAfterLast('/').toLong()) throw ParsingException("Faqieh response ID mismatch")
            row.label()
        } else {
            body.getArray("data").objects().forEach { it.resourceId(); it.label() }
            next(body, params["page"]?.toIntOrNull() ?: 1, params["q"].orEmpty().isNotBlank())
        }
        synchronized(cache) { cache[url] = Cached(path, now() + 5 * 60_000, body) }
        return body
    }

    fun detail(ref: FaqiehUrls.Ref, downloader: Downloader, fresh: Boolean = false): JsonObject {
        val body = get("/${ref.kind}/${ref.number}", mapOf("embed" to "speakers,channels,playlists"), downloader, fresh)
        return body.getObject("data")
    }

    fun cachedMedia(): List<JsonObject> = synchronized(cache) {
        cache.values.filter { it.expires > now() && (it.path == "/media" || it.path.startsWith("/media/")) }.flatMap {
            when (val data = it.body["data"]) { is JsonArray -> data.objects(); is JsonObject -> listOf(data); else -> emptyList() }
        }.distinctBy { it.resourceId() }
    }

    fun next(body: JsonObject, current: Int, searching: Boolean): Int? {
        val pagination = body.getObject("pagination") ?: throw ParsingException("Missing Faqieh pagination")
        if (pagination["current_page"]?.toString()?.toIntOrNull() != current) throw ParsingException("Faqieh returned a different page")
        return continuationNumber(pagination["next_page"], current, searching)
    }
}
