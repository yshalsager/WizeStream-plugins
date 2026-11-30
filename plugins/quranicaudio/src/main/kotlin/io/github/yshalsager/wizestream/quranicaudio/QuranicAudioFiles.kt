/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranicaudio

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonParserException
import java.io.IOException
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal class QuranicAudioFiles {
    private val cache = object : LinkedHashMap<Int, Map<Int, Long>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Map<Int, Long>>) = size > 16
    }

    fun cached(qariId: Int): Map<Int, Long>? = synchronized(cache) { cache[qariId] }

    fun load(qari: Qari, downloader: Downloader): Map<Int, Long>? {
        cached(qari.id)?.let { return it }
        return synchronized(this) {
            cached(qari.id)?.let { return it }
            val files = try {
                val response = downloader.get("${QuranicAudioUrls.BASE}/quran/${qari.id}/__data.json")
                if (response.responseCode() !in 200..299) throw ParsingException("QuranicAudio file list unavailable")
                parse(response.responseBody(), qari)
            } catch (_: IOException) {
                return null
            } catch (_: ExtractionException) {
                return null
            }
            synchronized(cache) { cache[qari.id] = files }
            files
        }
    }

    companion object {
        fun parse(body: String, qari: Qari): Map<Int, Long> {
            if (body.length > 2 * 1024 * 1024) throw ParsingException("QuranicAudio file metadata is too large")
            val page = try { JsonParser.`object`().from(body) } catch (error: JsonParserException) {
                throw ParsingException("Invalid QuranicAudio file metadata", error)
            }
            val nodes = page.getArray("nodes") ?: throw ParsingException("Missing QuranicAudio page data")
            for (node in nodes.filterIsInstance<JsonObject>()) {
                val data = node.getArray("data") ?: continue
                // SvelteKit's JSON stores object/array values as indices into this node's data table.
                fun value(reference: Any?): Any? {
                    val number = reference as? Number ?: return null
                    val index = number.toInt()
                    return if (number.toDouble() == index.toDouble()) data.getOrNull(index) else null
                }
                val root = data.firstOrNull() as? JsonObject ?: continue
                if ((value(root["id"]) as? Number)?.toDouble() != qari.id.toDouble()) continue
                val reciter = value(root["qari"]) as? JsonObject ?: continue
                if (value(reciter["relative_path"]) != qari.path) continue
                val files = value(root["files"]) as? JsonArray ?: continue
                val result = sortedMapOf<Int, Long>()
                for (reference in files) {
                    val file = value(reference) as? JsonObject ?: continue
                    if ((value(file["qari_id"]) as? Number)?.toDouble() != qari.id.toDouble()) continue
                    val number = (value(file["surah_id"]) as? Number)?.toDouble() ?: continue
                    if (number !in 1.0..114.0 || number % 1.0 != 0.0) continue
                    val surah = number.toInt()
                    if (value(file["extension"]) != "mp3" || value(file["file_name"]) != "${surah.toString().padStart(3, '0')}.mp3") continue
                    val format = value(file["format"]) as? JsonObject
                    val seconds = value(format?.get("duration"))?.toString()?.toDoubleOrNull()
                    result.putIfAbsent(surah, seconds?.takeIf { it.isFinite() && it in 1.0..Int.MAX_VALUE.toDouble() }?.toLong() ?: -1L)
                }
                return result
            }
            throw ParsingException("Missing QuranicAudio reciter file list")
        }
    }
}
