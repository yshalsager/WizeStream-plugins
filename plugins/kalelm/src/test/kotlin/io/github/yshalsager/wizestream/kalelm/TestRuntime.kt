/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.kalelm

import com.grack.nanojson.*
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import org.schabi.newpipe.extractor.downloader.*
import org.schabi.newpipe.extractor.localization.Localization

internal fun post(id: Int, source: String = "current", type: String = "lessons") = JsonObject().apply {
    put("id", id); put("type", type); put("status", "publish"); put("slug", "post-$id"); put("link", "${KalelmUrls.origin(source)}/$type/post-$id/"); put("lang", "ar")
    put("title", JsonObject().apply { put("rendered", "الدرس &amp; $id") })
    put("content", JsonObject().apply { put("rendered", "<p>وصف رسمي</p><script>hidden-script</script>"); put("protected", false) })
    val audio = if (id == 2) "" else "https://files.${if (source == "current") "kalelm" else "drosuae"}.com/Download/test%26folder/$id.mp3"
    if (source == "current") {
        put("acf", JsonObject().apply { put("wpcf-upload-mp3", if (id == 1) audio.replace("https:", "http:") else audio) })
        put("sheikh-name", JsonArray().apply { add(1710) }); put("lesson-category", JsonArray().apply { add(749) })
        put("sheikh_data", JsonObject().apply { put("name", "الشيخ التجريبي"); put("url", "https://kalelm.com/sheikh-name/speaker/") })
    } else put("wpcf-upload-mp3", audio)
}
internal fun term(id: Int, taxonomy: String) = JsonObject().apply {
    put("id", id); put("taxonomy", taxonomy); put("name", if (taxonomy == "sheikh-name") "اسم الشيخ $id" else "سلسلة علمية $id"); put("slug", "term-$id"); put("lang", "ar")
    put("link", "https://kalelm.com/${if (taxonomy == "sheikh-name") "sheikh-name" else "lesson-page"}/term-$id/")
    put("parent", if (id == 750) 749 else if (id == 1710) 1616 else 0); put("count", if (id in listOf(751, 1616)) 0 else 42)
}
internal class FixtureDownloader : Downloader() {
    val requests = CopyOnWriteArrayList<String>()
    val closed = AtomicInteger()
    var status = 200
    var pages: String? = null
    var length: String? = null
    var stream: InputStream? = null
    var override: ((String) -> String?)? = null
    var before: ((String) -> Unit)? = null
    override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
        val u = URI(url); val source = KalelmUrls.source(u.host) ?: error("Unexpected origin $url")
        check(u.path.startsWith("/wp-json/wp/v2/")); check(timeoutMs == 30000L); requests += url; before?.invoke(url)
        val p = KalelmUrls.query(u.rawQuery.orEmpty()); val path = u.path.removePrefix("/wp-json/wp/v2/").split('/'); val name = path[0]
        val page = p["page"]?.toInt() ?: 1
        var total = 3
        val value: Any = if (name in KalelmUrls.taxonomies) {
            total = 1
            when {
                path.size == 2 -> term(path[1].toInt(), name)
                p.containsKey("slug") -> JsonArray().apply { add(term(if (name == "sheikh-name") 1710 else 749, name)) }
                else -> JsonArray().apply {
                    val parent = p["parent"] ?: "0"
                    if (name == "sheikh-name") { if (parent == "0") add(term(1616, name)) else if (parent == "1616") add(term(1710, name)) }
                    else { if (parent == "0") add(term(749, name)) else if (parent == "749") add(term(750, name)) }
                }
            }
        } else when {
            path.size == 2 -> post(path[1].toInt(), source, name)
            p.containsKey("slug") -> JsonArray().apply { add(post(p["slug"]!!.substringAfterLast('-').toInt(), source, name)) }
            p["search"] == "لا نتائج" -> { total = 0; JsonArray() }
            else -> JsonArray().apply { for (n in ((page - 1) * 20 + 1)..minOf(page * 20, 42)) add(post(n, source, name)) }
        }
        val text = override?.invoke(url) ?: JsonWriter.string(value)
        return object : StreamingResponse(status, mapOf("X-WP-TotalPages" to listOf(pages ?: total.toString()), "Retry-After" to listOf("2")) + (length?.let { mapOf("Content-Length" to listOf(it)) } ?: emptyMap()), stream ?: ByteArrayInputStream(text.toByteArray())) {
            override fun close() { super.close(); closed.incrementAndGet() }
        }
    }
    override fun execute(request: Request): Response = error("Use streaming")
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
}
