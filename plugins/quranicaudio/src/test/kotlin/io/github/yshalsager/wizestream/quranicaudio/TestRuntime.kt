/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranicaudio

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.plugin.PluginPreferences

internal class MemoryPreferences : PluginPreferences {
    val values = mutableMapOf<String, String>()
    override fun getString(key: String) = values[key]
    override fun getBoolean(key: String) = values[key]?.toBoolean() ?: false
    override fun putString(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
    override fun putBoolean(key: String, value: Boolean) { values[key] = value.toString() }
    override fun addChangeListener(listener: PluginPreferences.ChangeListener) = Unit
}

internal fun fileMetadata(surahs: Iterable<Int> = 1..114, qari: Qari? = null): String {
    val page = JsonParser.`object`().from(FixtureDownloader::class.java.getResource("/fixtures/durations.json")!!.readText())
    val data = page.getArray("nodes").getObject(1).getArray("data")
    if (qari != null) {
        data[1] = qari.id
        data[14] = qari.path
        data.getObject(3)["surah_id"] = data.size
        data.add(1)
    }
    val files = data.getArray(2)
    files.clear()
    for (surah in surahs) {
        if (surah in 1..2) files.add(if (surah == 1) 3 else 9) else {
            val index = data.size
            data.add(JsonObject().apply {
                put("qari_id", 1); put("surah_id", index + 1); put("file_name", index + 2); put("extension", 5)
            })
            data.add(surah)
            data.add("${surah.toString().padStart(3, '0')}.mp3")
            files.add(index)
        }
    }
    files.addAll(listOf(15, 999, -1))
    return JsonWriter.string(page)
}

internal class FixtureDownloader : Downloader() {
    var requests = 0
    var status = 200
    var durationRequests = 0
    var durationStatus = 200
    private val defaultDurationBody = fileMetadata()
    var durationBody = defaultDurationBody
    val durationBodies = mutableMapOf<Int, String>()
    val urls = CopyOnWriteArrayList<String>()
    val closed = AtomicInteger()
    var contentLength: String? = null
    var stream: InputStream? = null
    var beforeResponse: (() -> Unit)? = null
    var beforeDurationResponse: (() -> Unit)? = null
    var body = javaClass.getResource("/fixtures/qaris.json")!!.readText()
    private fun response(url: String): Pair<Int, String> {
        requests++; urls += url
        if (Regex("https://quranicaudio\\.com/quran/[1-9][0-9]*/__data\\.json").matches(url)) {
            durationRequests++
            beforeDurationResponse?.invoke()
            val id = url.substringAfter("/quran/").substringBefore('/').toInt()
            val text = durationBodies[id] ?: if (id == 1 || durationBody != defaultDurationBody) durationBody else
                fileMetadata(qari = QuranicAudioCatalog.parse(body).first { it.id == id })
            return durationStatus to text
        }
        check(url == QuranicAudioUrls.CATALOG) { "Unexpected network request: $url" }
        beforeResponse?.invoke()
        return status to body
    }
    override fun execute(request: Request): Response {
        check(request.httpMethod() == "GET")
        val (code, text) = response(request.url())
        return Response(code, "Fixture", emptyMap(), text, text.toByteArray(), request.url())
    }
    override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
        check(timeoutMs == 30000L)
        val (code, text) = response(url)
        return object : StreamingResponse(code, contentLength?.let { mapOf("Content-Length" to listOf(it)) } ?: emptyMap(), stream ?: ByteArrayInputStream(text.toByteArray())) {
            override fun close() { super.close(); closed.incrementAndGet() }
        }
    }
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Async requests are not used")
}
