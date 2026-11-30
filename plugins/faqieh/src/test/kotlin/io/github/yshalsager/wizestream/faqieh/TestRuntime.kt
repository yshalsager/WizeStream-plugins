/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.faqieh

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import java.net.URI
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.plugin.PluginPreferences
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

internal class MemoryPreferences : PluginPreferences {
    val values = mutableMapOf<String, String>()
    override fun getString(key: String) = values[key]
    override fun getBoolean(key: String) = values[key]?.toBoolean() ?: false
    override fun putString(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
    override fun putBoolean(key: String, value: Boolean) { values[key] = value.toString() }
    override fun addChangeListener(listener: PluginPreferences.ChangeListener) = Unit
}

internal fun json(vararg values: Pair<String, Any?>) = JsonObject().apply { values.forEach { (key, value) -> put(key, value) } }
internal class FixtureDownloader : Downloader() {
    val fixture: JsonObject = JsonParser.`object`().from(javaClass.getResource("/fixtures/api.json")!!.readText())
    val requests = mutableListOf<String>()
    var status = 200
    var hostThrottle = false
    var overrideBody: String? = null
    var headers: Map<String, List<String>> = emptyMap()
    var overrideNext: Any? = 2
    var paginateDirectories = false
    fun row(id: Long) = fixture.rows("media").first { it.resourceId() == id }
    override fun execute(request: Request): Response {
        check(request.httpMethod() == "GET")
        val uri = URI(request.url())
        check(uri.scheme == "https" && uri.host == "faqieh.com") { "Unexpected network request: ${request.url()}" }
        requests += request.url()
        if (hostThrottle) throw ReCaptchaException("reCaptcha Challenge requested", request.url())
        val path = uri.path.removePrefix("/api/v1")
        val params = FaqiehUrls.query(uri)
        val page = params["page"]?.toInt() ?: 1
        val body = when {
            path == "/search" -> {
                val data = if (params["types"] == "transcripts") json("transcripts" to json(
                    "results" to if (page == 1) fixture["transcript_results"] else JsonArray(), "next_page" to if (page == 1) overrideNext else null
                )) else json("speakers" to json("results" to fixture["speakers"]), "media" to json("results" to JsonArray().apply { add(row(1)) }))
                json("data" to data)
            }
            Regex("/(media|speakers|channels|playlists)/[0-9]+").matches(path) -> {
                val parts = path.removePrefix("/").split('/')
                val row = fixture.rows(parts[0]).first { it.resourceId() == parts[1].toLong() }
                json("data" to row)
            }
            path in setOf("/media", "/speakers", "/channels", "/playlists") -> {
                val rows = fixture.rows(path.removePrefix("/"))
                val values = when {
                    path == "/media" -> if (page == 1) rows.take(3) else rows.drop(3)
                    paginateDirectories && page > 1 -> rows.map { original -> JsonObject().apply { putAll(original); put("id", original.resourceId() + 1) } }
                    else -> rows
                }
                json("data" to JsonArray().apply { addAll(values) }, "pagination" to json("current_page" to page,
                    "next_page" to if ((path == "/media" || paginateDirectories) && page == 1) overrideNext else null))
            }
            else -> error("Unexpected Faqieh request: $path")
        }
        val text = overrideBody ?: JsonWriter.string(body)
        return Response(status, "Fixture", headers, text, text.toByteArray(), request.url())
    }
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Async requests are not used")
}
