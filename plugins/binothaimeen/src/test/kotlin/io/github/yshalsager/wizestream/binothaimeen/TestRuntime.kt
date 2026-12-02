/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binothaimeen

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonWriter
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.downloader.StreamingResponse
import org.schabi.newpipe.extractor.localization.Localization

internal fun uuid(n: Int) = "00000000-0000-0000-0000-${n.toString().padStart(12, '0')}"
internal val ROOT = uuid(100)
internal val LEAF = LEAVES.values.first()
internal fun section(id: String = LEAF, children: Int = 0, lessons: Int = 42) = JsonObject().apply {
    put("id", id); put("type", "audio_library"); put("title", JsonObject().apply { put("ar", "قسم تجريبي") }); put("children_count", children); put("many_lessons_count", lessons)
}
internal fun audio(n: Int) = JsonObject().apply {
    put("id", uuid(n)); put("type", "audios"); put("title", JsonObject().apply { put("ar", "تسجيل $n") }); put("certificate_url", "/storage/test/$n.mp3")
    put("objective", JsonObject().apply { put("text_display", true); put("content", JsonObject().apply { put("ar", "<p>السؤال &amp; الجواب</p><script>hidden-script</script><iframe>hidden-frame</iframe>") }) })
    put("created_at", "2026-01-01"); put("publish_date", "3316"); put("estimated_minutes", 0); put("many_sections", JsonArray().apply { add(section()) })
}
internal fun envelope(rows: List<JsonObject>, page: Int = 1, last: Int = 1) = JsonWriter.string(JsonObject().apply {
    put("success", true); put("data", JsonArray().apply { addAll(rows) }); put("meta", JsonObject().apply { put("current_page", page); put("last_page", last) })
})
internal fun detail(row: JsonObject) = JsonWriter.string(JsonObject().apply { put("success", true); put("data", row) })
internal class FixtureDownloader : Downloader() {
    val requests = CopyOnWriteArrayList<String>()
    val posts = CopyOnWriteArrayList<JsonObject>()
    val closed = AtomicInteger()
    var override: ((String, Int) -> String?)? = null
    var status = 200
    var length: String? = null
    var stream: InputStream? = null
    var before: ((String) -> Unit)? = null
    private fun response(url: String, post: ByteArray? = null): StreamingResponse {
        check(url.startsWith(BinOthaimeenUrls.API + "/") || url == BinOthaimeenUrls.SEARCH)
        requests += url
        val body = post?.let { JsonParser.`object`().from(it.toString(Charsets.UTF_8)).also(posts::add) }
        val page = body?.getInt("page") ?: URI(url).rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("page=") }?.substringAfter('=')?.toInt() ?: 1
        before?.invoke(url)
        val data = override?.invoke(url, page) ?: when {
            url == BinOthaimeenUrls.SEARCH -> JsonWriter.string(JsonParser.`object`().from(envelope(((page - 1) * 20 + 1..minOf(page * 20, 42)).map { audio(it).apply { remove("certificate_url") } }, page, 3)).apply { remove("success") })
            url.contains("/lessons/audios/show/") -> detail(audio(URI(url).path.split('/')[4].takeLast(12).toInt()))
            url.contains("/audio_library/show/") -> {
                val id = URI(url).path.split('/')[5]
                detail(if (id == ROOT || id in FOLDERS.values) section(id, 1, 0) else section())
            }
            url.contains("/many_lessons/") -> envelope((when (page) { 1 -> 1..20; 2 -> 20..39; else -> 40..42 }).map(::audio), page, 3)
            url.contains("/children/") -> envelope(listOf(section()))
            else -> envelope(listOf(section(ROOT, 1, 0), section()))
        }
        return object : StreamingResponse(status, mapOf("Retry-After" to listOf("2")) + (length?.let { mapOf("Content-Length" to listOf(it)) } ?: emptyMap()), stream ?: ByteArrayInputStream(data.toByteArray())) {
            override fun close() { super.close(); closed.incrementAndGet() }
        }
    }
    override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse { check(timeoutMs == 30000L); return response(url) }
    override fun postStreaming(url: String, headers: Map<String, List<String>>?, data: ByteArray?, localization: Localization?): StreamingResponse {
        check(headers?.get("Content-Type") == listOf("application/json")); return response(url, data)
    }
    override fun execute(request: Request): Response = error("Use streaming")
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
}
