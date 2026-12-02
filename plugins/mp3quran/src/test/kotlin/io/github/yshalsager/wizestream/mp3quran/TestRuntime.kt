/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.mp3quran

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI
import java.net.URLDecoder
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.plugin.PluginPreferences

internal class MemoryPreferences : PluginPreferences {
    val values = mutableMapOf("ayah_text" to "true")
    override fun getString(key: String) = values[key]
    override fun getBoolean(key: String) = values[key]?.toBoolean() ?: false
    override fun putString(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
    override fun putBoolean(key: String, value: Boolean) { values[key] = value.toString() }
    override fun addChangeListener(listener: PluginPreferences.ChangeListener) = Unit
}
internal fun copy(row: JsonObject): JsonObject = JsonParser.`object`().from(JsonWriter.string(row))
internal fun params(url: String): Map<String, String> = URI(url).rawQuery.orEmpty().split('&').filter(String::isNotBlank).associate {
    val p = it.split('=', limit = 2)
    URLDecoder.decode(p[0], "UTF-8") to URLDecoder.decode(p.getOrElse(1) { "" }, "UTF-8")
}
internal class FixtureDownloader : Downloader() {
    val data = JsonParser.`object`().from(javaClass.getResource("/fixtures/api.json")!!.readText())
    val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val timeouts: MutableList<Long> = Collections.synchronizedList(mutableListOf())
    val statuses = mutableMapOf<String, Int>()
    var emptyEnglishTafsir = false
    var contentLength: String? = null
    var customBody: InputStream? = null
    var beforeBody: ((String) -> Unit)? = null
    var transform: ((String, String, Any) -> Any)? = null
    val closed = AtomicInteger()
    override fun execute(request: Request): Response = error("Use streaming")
    override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
        timeouts += timeoutMs
        return getStreaming(url, headers, localization)
    }
    override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?): StreamingResponse {
        val u = URI(url)
        check(url.startsWith(Mp3QuranUrls.API + "/") || url.startsWith(Mp3QuranUrls.TEXT + "/") || u.host == "win.holol.com")
        val path = when (u.host) { "cdn.jsdelivr.net" -> "text"; "win.holol.com" -> "tv-manifest"; else -> u.path.removePrefix("/api/v3/") }
        val language = params(url)["language"] ?: "ar"
        requests += url
        val source = data[path] ?: if (path == "tv-manifest") "#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5,\nsegment.ts\n" else error("Unexpected fixture $path")
        var body: Any = when (source) { is JsonObject -> copy(source); is String -> source; else -> JsonParser.array().from(JsonWriter.string(source)) }
        if (path == "text") {
            val surah = u.path.substringAfterLast('/').substringBefore('.').toInt()
            (body as JsonObject).getArray("chapter").filterIsInstance<JsonObject>().forEach { it["chapter"] = surah }
        }
        if (language == "eng" && body is JsonObject) {
            when (path) {
                "reciters", "recent_reads" -> body[if (path == "reciters") "reciters" else "reads"].objects().forEach { it["name"] = "Reader ${it.number("id")}" }
                "suwar" -> body["suwar"].objects().forEach { it["name"] = "Surah ${it.number("id")}" }
                "riwayat" -> body["riwayat"].objects().forEach { it["name"] = "Riwayah ${it.number("id")}" }
                "tafasir" -> if (emptyEnglishTafsir) body["tafasir"] = JsonArray()
            }
        }
        body = transform?.invoke(path, language, body) ?: body
        val bytes = (if (body is String) body else JsonWriter.string(body)).toByteArray()
        beforeBody?.invoke(path)
        return object : StreamingResponse(statuses[path] ?: 200, mapOf("Retry-After" to listOf("2")) +
            (contentLength?.let { mapOf("Content-Length" to listOf(it)) } ?: emptyMap()), customBody ?: ByteArrayInputStream(bytes)) {
            override fun close() { super.close(); closed.incrementAndGet() }
        }
    }
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
}
