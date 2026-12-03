/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranpedia

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonParserException
import java.io.ByteArrayOutputStream
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal const val CATALOG = "https://api.quranpedia.net/v1/reciters"
private const val MAX_BYTES = 2 * 1024 * 1024
private val serverPattern = Regex("https://cdn\\.mp3quran\\.net/audio/(?:[A-Za-z0-9_-]+/)*[A-Za-z0-9_-]+/?")
private val marks = Regex("[\\p{M}ـ]")

internal fun normalize(text: String) = marks.replace(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD), "")
    .map { if (it in '٠'..'٩' || it in '۰'..'۹') it.digitToInt().digitToChar() else it }.joinToString("")

internal data class Recitation(val id: Int, val name: String, val server: String, val surahs: List<Int>, val labels: String,
    val narration: Int, val style: Int, val reader: Int) {
    val readerName = name.substringAfter("للقارئ ").removePrefix("مصحف ").substringBefore(" برواية ").trim().ifEmpty { name }
    val searchable = normalize("$name $labels")
    fun audio(surah: Int) = "$server/${surah.toString().padStart(3, '0')}.mp3"
}

internal fun parseRecitations(json: String): List<Recitation> {
    val groups = try { JsonParser.array().from(json) } catch (e: JsonParserException) {
        throw ParsingException("Invalid Quranpedia catalog", e)
    }
    return groups.filterIsInstance<JsonArray>().flatMap { group ->
        val recordings = group.filterIsInstance<JsonObject>()
        val reader = recordings.map { it.getInt("id") }.filter { it > 0 }.minOrNull() ?: return@flatMap emptyList()
        recordings.mapNotNull { item ->
            // shortcut: only the verified surah CDN; add other servers after checking playback.
            if (item.getObject("classification").getInt("id") != 1) return@mapNotNull null
            val server = item.getString("server", "").takeIf(serverPattern::matches) ?: return@mapNotNull null
            val id = item.getInt("id")
            val name = item.getString("name", "").trim()
            val surahs = item.getArray("surahs_list").filterIsInstance<Int>().filter { it in 1..114 }.distinct().sorted()
            if (id <= 0 || name.isEmpty() || surahs.isEmpty()) return@mapNotNull null
            val labels = listOf(item.getObject("rawi").getString("name", ""), item.getObject("recitation_type").getString("ar_name", ""))
                .filter(String::isNotBlank).joinToString(" · ")
            Recitation(id, name, server.trimEnd('/'), surahs, labels,
                item.getObject("rawi").getInt("id"), item.getObject("recitation_type").getInt("id"), reader)
        }
    }.distinctBy { it.id }.sortedBy { it.id }.ifEmpty { throw ParsingException("No supported Quranpedia recitations") }
}

internal class QuranpediaCatalog {
    @Volatile private var cached: Pair<Long, List<Recitation>>? = null

    fun get(downloader: Downloader): List<Recitation> {
        cached?.let { (at, items) -> if (System.nanoTime() - at < TimeUnit.HOURS.toNanos(1)) return items }
        val json = downloader.getStreaming(CATALOG, mapOf("Accept" to listOf("application/json")), null, 30000).use { response ->
            if (response.responseCode() != 200) throw ParsingException("Quranpedia catalog returned HTTP ${response.responseCode()}")
            val body = response.body()
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val read = body.read(buffer, 0, minOf(buffer.size, MAX_BYTES - output.size() + 1))
                if (read < 0) break
                if (output.size() + read > MAX_BYTES) throw ParsingException("Quranpedia catalog is too large")
                output.write(buffer, 0, read)
            }
            output.toString("UTF-8")
        }
        return parseRecitations(json).also { cached = System.nanoTime() to it }
    }
}
