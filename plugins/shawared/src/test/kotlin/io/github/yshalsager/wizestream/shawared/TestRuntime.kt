/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shawared

import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import java.io.ByteArrayInputStream
import java.io.InputStream
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.plugin.PluginPreferences

internal class MemoryPreferences : PluginPreferences {
    val values = mutableMapOf<String, String>()
    override fun getString(key: String) = values[key]
    override fun getBoolean(key: String) = values[key]?.toBoolean() ?: false
    override fun putString(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
    override fun putBoolean(key: String, value: Boolean) { values[key] = value.toString() }
    override fun addChangeListener(listener: PluginPreferences.ChangeListener) = Unit
}
internal fun fixture(name: String): String = FixtureDownloader::class.java.getResource("/fixtures/$name.json")!!.readText()
internal class FixtureDownloader : Downloader() {
    val requests = mutableListOf<Request>()
    val catalog = JsonParser.`object`().from(fixture("catalog"))
    val poem = JsonParser.`object`().from(fixture("poem"))
    val person = JsonParser.`object`().from(fixture("person"))
    val extraBundles = mutableMapOf<String, JsonObject>()
    var status = 200
    var catalogStatus = 200
    var streamBody: InputStream? = null
    var contentLength: String? = null
    var opened = 0
    var closed = 0
    var beforeStream: ((String) -> Unit)? = null
    override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?): StreamingResponse {
        val response = execute(Request.newBuilder().get(url).headers(headers).build())
        beforeStream?.invoke(url)
        val body = streamBody ?: ByteArrayInputStream(response.responseBody().toByteArray())
        opened++
        return object : StreamingResponse(response.responseCode(), response.responseHeaders() +
            (contentLength?.let { mapOf("Content-Length" to listOf(it)) } ?: emptyMap()), body) {
            override fun close() { super.close(); closed++ }
        }
    }
    override fun execute(request: Request): Response {
        check(request.httpMethod() == "GET")
        requests += request
        val row: JsonObject
        val code: Int
        when (request.url()) {
            "${ShawaredUrls.CONTENT}/catalog.json" -> { row = catalog; code = catalogStatus }
            "${ShawaredUrls.CONTENT}/poems/test-poem/ar.json" -> { row = poem; code = status }
            "${ShawaredUrls.CONTENT}/reciters/reader-one/ar.json" -> { row = person; code = status }
            else -> { row = extraBundles[request.url()] ?: error("Unexpected request: ${request.url()}"); code = status }
        }
        val body = JsonWriter.string(row)
        return Response(code, "Fixture", mapOf("ETag" to listOf("\"fixture-v1\"")), body, body.toByteArray(), request.url())
    }
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
}
