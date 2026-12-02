/*
 * SPDX-License-Identifier: AGPL-3.0-only
 * Provider behavior ported from yshalsager/grayjay-plugins ffd532d0.
 */
package io.github.yshalsager.wizestream.quranicaudio

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonParserException
import java.text.Normalizer
import java.util.Locale
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.plugin.PluginPreferences

internal data class Qari(val id: Int, val name: String, val arabicName: String, val path: String, val section: Int) {
    val displayName get() = arabicName.ifBlank { name }
    val sectionName get() = SECTIONS[section] ?: "القسم $section"
    fun mediaUrl(surah: Int) = "${QuranicAudioUrls.DOWNLOAD}/$path${surah.toString().padStart(3, '0')}.mp3"
    fun matches(query: String) = normalize("$displayName $name $path $sectionName ${SECTION_ALIASES[section].orEmpty()}").contains(query)
}

private val SECTION_ALIASES = mapOf(1 to "Recitations", 2 to "Haramain Taraweeh", 3 to "Non-Hafs Recitations", 4 to "Recitations with Translations")
internal val SECTIONS = linkedMapOf(1 to "التلاوات", 2 to "تراويح الحرمين", 3 to "الروايات الأخرى", 4 to "التلاوات مع الترجمة")

internal fun normalize(value: String): String = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(Regex("[\\u0300-\\u036f\\u064b-\\u065f\\u0670ـ]"), "")
    .replace(Regex("[إأآٱ]"), "ا").replace('ى', 'ي').replace('ة', 'ه').replace('ؤ', 'و').replace('ئ', 'ي')
    .replace(Regex("[^a-z0-9\\u0600-\\u06ff]+"), " ").trim()

internal class QuranicAudioCatalog(private val preferences: PluginPreferences) {
    private var fetchedAt = preferences.getString("catalog_fetched_at")?.toLongOrNull() ?: 0L
    @Volatile private var cached: List<Qari> = if (System.currentTimeMillis() - fetchedAt in 0 until MAX_AGE) {
        try { preferences.getString("catalog_json")?.let(::parse) ?: emptyList() } catch (_: ParsingException) { emptyList() }
    } else emptyList()

    fun snapshot(): List<Qari> = cached

    @Synchronized
    fun get(downloader: Downloader): List<Qari> {
        val now = System.currentTimeMillis()
        if (cached.isNotEmpty() && now - fetchedAt in 0 until MAX_AGE) return cached
        val response = downloader.get(QuranicAudioUrls.CATALOG, mapOf("Accept" to listOf("application/json")))
        if (response.responseCode() !in 200..299) throw ParsingException("QuranicAudio catalog returned HTTP ${response.responseCode()}")
        val body = response.responseBody()
        val parsed = parse(body)
        preferences.putString("catalog_json", body)
        preferences.putString("catalog_fetched_at", now.toString())
        fetchedAt = now
        cached = parsed
        return parsed
    }

    companion object {
        const val MAX_AGE = 24 * 60 * 60 * 1000L
        fun parse(body: String): List<Qari> {
            if (body.length > 2 * 1024 * 1024) throw ParsingException("QuranicAudio catalog is too large")
            val rows = try { JsonParser.array().from(body) } catch (error: JsonParserException) {
                throw ParsingException("Invalid QuranicAudio catalog JSON", error)
            }
            val qaris = rows.filterIsInstance<JsonObject>().mapNotNull { row ->
                if (!row["file_formats"].toString().contains("mp3", ignoreCase = true)) return@mapNotNull null
                val id = row.getInt("id", 0)
                val name = row.getString("name", "").trim()
                val path = row.getString("relative_path", "")
                if (id <= 0 || name.isBlank() || !QuranicAudioUrls.validPath(path)) return@mapNotNull null
                Qari(id, name, row.getString("arabic_name", ""), path, row.getInt("section_id", 1))
            }.distinctBy { it.id }
            if (qaris.isEmpty()) throw ParsingException("QuranicAudio returned no usable MP3 reciters")
            return qaris
        }
    }
}
