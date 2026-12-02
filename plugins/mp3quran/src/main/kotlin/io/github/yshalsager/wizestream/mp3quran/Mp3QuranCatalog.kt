/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.mp3quran

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import java.text.Normalizer
import java.util.Locale
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.plugin.PluginPreferences

private val marks = Regex("[\\u0300-\\u036f\\u064b-\\u065f\\u0670ـ]")
private val alifs = Regex("[أإآٱ]")
private val nonWords = Regex("[^\\p{L}\\p{N}]+")
internal fun fold(value: String): String = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFKD)
    .replace(marks, "").replace(alifs, "ا")
    .replace('ى', 'ي').replace('ة', 'ه').replace('ؤ', 'و').replace('ئ', 'ي').replace(nonWords, " ").trim()
internal fun matches(value: String, query: String) = query.isEmpty() || fold(value).contains(query)
internal data class Moshaf(val id: Int, val name: String, val riwayah: Int, val folder: String, val surahs: List<Int>) {
    fun audio(surah: Int) = "$folder${surah.toString().padStart(3, '0')}.mp3"
}
internal data class Reciter(val id: Int, val name: String, val moshafs: List<Moshaf>)
internal data class Core(val language: String, val at: Long, val reciters: List<Reciter>, val surahs: Map<Int, String>, val riwayat: Map<Int, String>) {
    fun reciter(id: Int) = reciters.firstOrNull { it.id == id }
    fun moshaf(r: Int, m: Int) = reciter(r)?.moshafs?.firstOrNull { it.id == m }
}
internal fun parseReciters(rows: List<JsonObject>): List<Reciter> = rows.map { row ->
    val moshafs = row["moshaf"].objects().map { m ->
        val surahs = m.getString("surah_list", "").split(',').filter { it.isNotBlank() }.map { token ->
            token.trim().toIntOrNull()?.takeIf { it in 1..114 } ?: bad("invalid surah list")
        }.distinct().sorted()
        Moshaf(m.number("id"), m.label(), m.number("rewaya_id"), Mp3QuranUrls.folder(m["server"]) ?: bad("invalid audio folder"), surahs)
    }
    if (moshafs.distinctBy { it.id }.size != moshafs.size) bad("duplicate moshafs")
    Reciter(row.number("id"), row.label(), moshafs)
}.also { if (it.distinctBy { r -> r.id }.size != it.size) bad("duplicate reciters") }
internal fun parseCore(body: String, language: String, at: Long): Core {
    if (body.length > 8 * 1024 * 1024) bad("saved catalog too large")
    val data = try { JsonParser.`object`().from(body) } catch (e: Exception) { throw ParsingException("Invalid MP3Quran catalog", e) }
    val reciters = parseReciters(data["reciters"].objects())
    val surahs = data["suwar"].objects().associate { it.number("id") to it.label() }
    val riwayat = data["riwayat"].objects().associate { it.number("id") to it.label() }
    if (reciters.isEmpty() || surahs.keys != (1..114).toSet() || riwayat.isEmpty()) bad("incomplete catalog")
    return Core(language, at, reciters, surahs, riwayat)
}
internal class Mp3QuranCatalog(private val preferences: PluginPreferences, private val api: Mp3QuranApi, private val now: () -> Long = System::currentTimeMillis) {
    @Volatile private var cached: Core? = null
    fun snapshot(language: String): Core? {
        cached?.takeIf { it.language == language }?.let { return it }
        val at = preferences.getString("core_${language}_at")?.toLongOrNull() ?: return null
        if (now() - at !in 0 until MAX_AGE) return null
        val restored = try { preferences.getString("core_${language}_json")?.let { parseCore(it, language, at) } } catch (_: ParsingException) { null }
        if (restored != null) cached = restored
        return restored
    }
    fun get(language: String, downloader: Downloader): Core {
        snapshot(language)?.takeIf { now() - it.at in 0 until MAX_AGE }?.let { return it }
        val data = JsonObject()
        for (path in listOf("reciters", "suwar", "riwayat")) data[path] = (api.get(path, language, downloader, fresh = true) as JsonObject)[path]
        val body = JsonWriter.string(data)
        val parsed = parseCore(body, language, now())
        synchronized(this) {
            preferences.putString("core_${language}_json", body)
            preferences.putString("core_${language}_at", parsed.at.toString())
            cached = parsed
        }
        return parsed
    }
    companion object { const val MAX_AGE = 86400000L }
}
