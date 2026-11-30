/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shawared

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonParserException
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.plugin.PluginPreferences

internal fun fail(message: String): Nothing = throw ParsingException("Shawared: $message")
internal fun JsonObject.text(key: String): String = (this[key] as? String)?.takeIf { it.isNotBlank() } ?: fail("missing $key")
internal fun JsonObject.identifier(key: String) = text(key).also { if (!ShawaredUrls.validId(it)) fail("invalid $key") }
internal fun JsonObject.rows(key: String): List<JsonObject> = (this[key] as? JsonArray ?: fail("missing $key")).map { it as? JsonObject ?: fail("invalid $key entry") }
internal const val MAX_JSON_BYTES = 4 * 1024 * 1024
internal fun boundedBody(response: StreamingResponse): String {
    if ((response.getHeader("Content-Length")?.toLongOrNull() ?: 0L) > MAX_JSON_BYTES) fail("response is too large")
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = response.body().read(buffer, 0, minOf(buffer.size, MAX_JSON_BYTES - output.size() + 1))
        if (count < 0) break
        if (output.size() + count > MAX_JSON_BYTES) fail("response is too large")
        output.write(buffer, 0, count)
    }
    return output.toByteArray().toString(Charsets.UTF_8)
}
internal fun json(body: String): JsonObject {
    if (body.length > MAX_JSON_BYTES) fail("response is too large")
    val row = try { JsonParser.`object`().from(body) } catch (error: JsonParserException) { throw ParsingException("Invalid Shawared JSON", error) }
    if ((row["schema"] as? Number)?.toDouble() != 1.0) fail("unsupported schema")
    return row
}
internal fun fold(value: String): String = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFKD)
    .replace(Regex("[\\u0300-\\u036f\\u064b-\\u065f\\u0670ـ]"), "")
    .replace(Regex("[إأآٱ]"), "ا").replace('ى', 'ي').replace('ة', 'ه').replace('ؤ', 'و').replace('ئ', 'ي')
    .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
internal fun matches(value: String, query: String) = fold(query).split(' ').filter(String::isNotEmpty).all { fold(value).contains(it) }

internal data class Person(val id: String, val name: String, val names: List<String>)
internal data class Recording(val id: String, val reciter: String, val duration: Double, val audio: String?)
internal data class Poem(val id: String, val title: String, val titles: List<String>, val poet: String, val opening: String, val recordings: List<Recording>, val theme: String?)
internal data class Catalog(val poems: List<Poem>, val poets: Map<String, Person>, val reciters: Map<String, Person>, val revision: String) {
    fun recordings() = poems.flatMap { p -> p.recordings.map { p to it } }
    fun searchText(poem: Poem) = (listOf(poem.title, poem.opening, poets[poem.poet]?.name.orEmpty()) + poem.titles +
        poets[poem.poet]?.names.orEmpty() + poem.recordings.flatMap { listOf(reciters[it.reciter]?.name.orEmpty()) + reciters[it.reciter]?.names.orEmpty() }).joinToString(" ")
}
internal fun recording(row: JsonObject, poem: String, requireAudio: Boolean = false): Recording {
    val duration = (row["duration"] as? Number)?.toDouble()?.takeIf { it.isFinite() && it >= 0 } ?: fail("invalid duration")
    val audio = if (row.containsKey("audio")) row.text("audio").also { ShawaredUrls.audio(it, poem) } else null
    if (requireAudio && audio == null) fail("missing audio")
    return Recording(row.identifier("id"), row.identifier("reciter"), duration, audio)
}
internal fun parseCatalog(body: String): Catalog {
    val root = json(body)
    fun people(kind: String): Map<String, Person> = (root[kind] as? JsonObject ?: fail("missing $kind")).entries.associate { (id, value) ->
        val row = value as? JsonObject ?: fail("invalid person")
        if (!ShawaredUrls.validId(id) || row.identifier("id") != id) fail("invalid person ID")
        id to Person(id, row.text("name"), (row["names"] as? JsonObject)?.values?.filterIsInstance<String>().orEmpty())
    }
    val poets = people("poets")
    val reciters = people("reciters")
    val poems = root.rows("poems").map { row ->
        val id = row.identifier("id")
        val poet = row.identifier("poet")
        if (poet !in poets) fail("unknown poet")
        val opening = row["opening"] as? JsonObject ?: fail("missing opening")
        val recordings = if (row.containsKey("recitations")) row.rows("recitations").map { recording(it, id) } else emptyList()
        if (recordings.distinctBy { it.id }.size != recordings.size || recordings.any { it.reciter !in reciters }) fail("invalid recordings")
        Poem(id, row.text("title"), (row["titles"] as? JsonObject)?.values?.filterIsInstance<String>().orEmpty(), poet,
            "${opening.text("sadr")} ${opening.text("ajuz")}", recordings, if (row.containsKey("theme")) row.identifier("theme") else null)
    }
    if (poems.distinctBy { it.id }.size != poems.size) fail("duplicate poems")
    val revision = MessageDigest.getInstance("SHA-256").digest(body.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    return Catalog(poems, poets, reciters, revision)
}

internal class ShawaredCatalog(private val preferences: PluginPreferences, private val now: () -> Long = System::currentTimeMillis) {
    private var fetchedAt = preferences.getString("catalog_fetched_at")?.toLongOrNull() ?: 0L
    @Volatile private var cached: Catalog? = if (now() - fetchedAt in 0 until MAX_AGE) {
        try { preferences.getString("catalog_json")?.let(::parseCatalog) } catch (_: ParsingException) { null }
    } else null
    private val bundles = object : LinkedHashMap<String, JsonObject>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, JsonObject>?) = size > 16
    }
    fun snapshot() = cached
    @Synchronized fun get(downloader: Downloader): Catalog {
        val time = now()
        cached?.let { if (time - fetchedAt in 0 until MAX_AGE) return it }
        val etag = preferences.getString("catalog_etag")?.takeIf { cached != null && !it.contains('\r') && !it.contains('\n') }
        val headers = mutableMapOf("Accept" to listOf("application/json"))
        if (etag != null) headers["If-None-Match"] = listOf(etag)
        downloader.getStreaming("${ShawaredUrls.CONTENT}/catalog.json", headers, null).use { response ->
            if (response.responseCode() == 304 && cached != null) {
                fetchedAt = time
                preferences.putString("catalog_fetched_at", time.toString())
                return cached!!
            }
            if (response.responseCode() != 200) fail("catalog returned HTTP ${response.responseCode()}")
            val body = boundedBody(response)
            val parsed = parseCatalog(body)
            if (cached?.revision != parsed.revision) bundles.clear()
            preferences.putString("catalog_json", body)
            preferences.putString("catalog_etag", response.getHeader("ETag"))
            preferences.putString("catalog_fetched_at", time.toString())
            fetchedAt = time
            cached = parsed
            return parsed
        }
    }
    fun bundle(kind: String, id: String, downloader: Downloader): JsonObject {
        if (kind !in listOf("poems", "poets", "reciters") || !ShawaredUrls.validId(id)) fail("invalid bundle path")
        val key = "$kind/$id"
        val revision = synchronized(this) {
            bundles[key]?.let { return it }
            cached?.revision
        }
        val parsed = downloader.getStreaming("${ShawaredUrls.CONTENT}/$key/ar.json", mapOf("Accept" to listOf("application/json")), null).use { response ->
            if (response.responseCode() in listOf(404, 410)) throw ContentNotAvailableException("Shawared $kind item is unavailable")
            if (response.responseCode() != 200) fail("$kind returned HTTP ${response.responseCode()}")
            json(boundedBody(response))
        }
        val entity = parsed[if (kind == "poems") "poem" else "person"] as? JsonObject ?: fail("missing bundle entity")
        if (entity.identifier("id") != id || parsed.text("lang") != "ar") fail("bundle identity mismatch")
        if (kind == "poems") {
            entity.text("title")
            entity.identifier("poet")
            val verses = entity.rows("abyat")
            val numbers = verses.map { verse ->
                verse.text("sadr"); verse.text("ajuz")
                (verse["n"] as? Number)?.toDouble()?.takeIf { it.isFinite() && it > 0 && it <= Int.MAX_VALUE && it % 1 == 0.0 }
                    ?: fail("invalid verse number")
            }
            if (numbers.distinct().size != numbers.size) fail("duplicate verse number")
            val recordings = parsed.rows("recitations").map { recording(it, id, requireAudio = true) }
            if (recordings.distinctBy { it.id }.size != recordings.size) fail("duplicate recordings")
        } else entity.text("name")
        synchronized(this) {
            if (cached?.revision == revision) bundles[key] = parsed
        }
        return parsed
    }
    companion object { const val MAX_AGE = 60 * 60 * 1000L }
}
