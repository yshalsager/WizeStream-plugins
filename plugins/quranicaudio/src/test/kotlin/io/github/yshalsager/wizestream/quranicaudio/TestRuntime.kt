/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranicaudio

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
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
    var durationBody = fileMetadata()
    var beforeResponse: (() -> Unit)? = null
    var beforeDurationResponse: (() -> Unit)? = null
    var body = javaClass.getResource("/fixtures/qaris.json")!!.readText()
    override fun execute(request: Request): Response {
        check(request.httpMethod() == "GET")
        requests++
        if (Regex("https://quranicaudio\\.com/quran/[1-9][0-9]*/__data\\.json").matches(request.url())) {
            durationRequests++
            beforeDurationResponse?.invoke()
            return Response(durationStatus, "Fixture", emptyMap(), durationBody, durationBody.toByteArray(), request.url())
        }
        check(request.url() == QuranicAudioUrls.CATALOG) { "Unexpected network request: ${request.url()}" }
        beforeResponse?.invoke()
        return Response(status, "Fixture", emptyMap(), body, body.toByteArray(), request.url())
    }
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Async requests are not used")
}
