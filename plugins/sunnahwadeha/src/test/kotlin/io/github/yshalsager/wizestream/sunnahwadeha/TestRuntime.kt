/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.sunnahwadeha

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI
import java.net.URLDecoder
import java.time.Instant
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.localization.Localization

internal fun copy(row: JsonObject): JsonObject = JsonParser.`object`().from(JsonWriter.string(row))
internal fun parameters(url: String): Map<String, String> = URI(url).rawQuery.split('&').associate {
    val parts = it.split('=', limit = 2)
    URLDecoder.decode(parts[0], "UTF-8") to URLDecoder.decode(parts[1], "UTF-8")
}
internal class FixtureDownloader : Downloader() {
    val fixture = JsonParser.`object`().from(javaClass.getResource("/fixtures/api.json")!!.readText())
    val lessons get() = fixture.getArray("lessons")
    val series get() = fixture.getArray("series")
    val requests = mutableListOf<String>()
    var status = 200
    var ignoreVisibility = false
    var closed = 0
    var beforeBody: ((String) -> Unit)? = null
    var customBody: InputStream? = null
    var contentLength: String? = null
    var transform: ((JsonObject) -> Unit)? = null
    override fun execute(request: Request): Response = error("Requests must stream")
    override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?): StreamingResponse {
        check(URI(url).host == "sunnahwadeha.com")
        requests += url
        val p = parameters(url)
        val lesson = URI(url).path == "/api/lessons"
        check(lesson || URI(url).path == "/api/series")
        check(p[if (lesson) "where[series.scope][equals]" else "where[scope][equals]"] == "public")
        if (lesson) check(p["where[hidden][not_equals]"] == "true" && p["where[or][0][visibleFrom][exists]"] == "false")
        val at = p["where[or][1][visibleFrom][less_than_equal]"]?.let(Instant::parse)?.toEpochMilli() ?: System.currentTimeMillis()
        var rows = (if (lesson) lessons else series).filterIsInstance<JsonObject>().filter { row ->
            (ignoreVisibility || if (lesson) visibleLesson(row, at) else publicSeries(row)) &&
                (p["where[id][equals]"]?.let { row.recordId().toString() == it } ?: true) &&
                (p["where[series][equals]"]?.let { row.getObject("series").recordId().toString() == it } ?: true) &&
                (p["where[series.category][equals]"]?.let { row.getObject("series").getObject("category").getLong("id").toString() == it } ?: true) &&
                (p["where[title][contains]"]?.let { row.title().contains(it) } ?: true)
        }
        rows = if (p["sort"] == "order,id") rows.sortedWith(compareBy({ it.getInt("order") }, { it.recordId() })) else rows.sortedByDescending { it.recordId() }
        val page = p.getValue("page").toInt()
        val limit = p.getValue("limit").toInt()
        val end = minOf(page * limit, rows.size)
        val body = JsonObject().apply {
            put("docs", JsonArray().apply { addAll(rows.drop((page - 1) * limit).take(limit)) })
            put("page", page); put("hasNextPage", end < rows.size); put("nextPage", if (end < rows.size) page + 1 else null); put("totalDocs", rows.size)
        }
        transform?.invoke(body)
        val bytes = JsonWriter.string(body).toByteArray()
        beforeBody?.invoke(url)
        return object : StreamingResponse(status, mapOf("Retry-After" to listOf("2")) +
            (contentLength?.let { mapOf("Content-Length" to listOf(it)) } ?: emptyMap()), customBody ?: ByteArrayInputStream(bytes)) {
            override fun close() { super.close(); closed++ }
        }
    }
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
}
