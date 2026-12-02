/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binbaz

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonWriter
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import org.schabi.newpipe.extractor.downloader.*
import org.schabi.newpipe.extractor.localization.Localization

internal fun html(canonical: String, title: String, body: String, pager: String = "") = "<html><head><title>$title</title><link rel='canonical' href='$canonical'></head><body><div class='col-md-9'><div class='box'><div class='box__body'>$body</div></div>$pager</div><aside><article class='box__body__element fatwa'><a href='${BinBazUrls.BASE}/fatwas/999/sidebar'>خارج القائمة</a></article></aside></body></html>"
internal fun card(kind: String, id: Int) = "<article class='box__body__element ${if (kind == "fatwas") "fatwa" else "audio"}'><h1><a href='${BinBazUrls.BASE}/$kind/$id/title-$id'>تسجيل $id</a></h1><p>وصف رسمي</p></article>"
internal class FixtureDownloader : Downloader() {
    val requests = CopyOnWriteArrayList<String>()
    val closed = AtomicInteger()
    var override: ((String) -> String?)? = null
    var status = 200
    var length: String? = null
    var stream: InputStream? = null
    var before: ((String) -> Unit)? = null
    private fun body(url: String): String {
        val u = URI(url); val p = BinBazUrls.params(u); val page = p["page"]?.toInt() ?: 1
        if (u.path == "/api/search/config") return "{\"limit\":10}"
        if (u.path == "/api/search") return JsonWriter.string(JsonObject().apply { put("Search", JsonObject().apply {
            put("total", 22); put("results", JsonArray().apply { for (i in (page - 1) * 10 + 1..minOf(page * 10, 22)) add(JsonObject().apply {
                put("id", 10000 + i); put("reference", if (p["type"] == "audio_series") 86 + i else i); put("title", "<em>نتيجة</em> $i")
            }) })
        }) })
        val key = BinBazUrls.key("${BinBazUrls.BASE}${u.rawPath}") ?: error("Unexpected fixture $url")
        if (u.path.startsWith("/byreference/")) check(p.isEmpty()) { "Reference redirects drop pagination queries" }
        val canonical = when {
            key.startsWith("section/") -> BinBazUrls.url(key)
            key.startsWith("series/") -> "${BinBazUrls.BASE}/audios/series/${key.substringAfter('/')}/series-title"
            else -> "${BinBazUrls.BASE}/$key/title"
        }
        if (key.startsWith("section/") || key.startsWith("series/")) {
            val last = if (key == "section/audios/2") 1 else 3
            val rows = ((page - 1) * 15 + 1..minOf(page * 15, if (last == 1) 3 else 32)).joinToString("") { n ->
                if (key.startsWith("section/audios/")) card("audios/series", 86 + n) else card(if (key.startsWith("series/")) "audios" else "fatwas", n + if (key.startsWith("series/")) (key.substringAfter('/').toInt() - 87) * 1000 else 0)
            }
            val pager = if (page < last) "<ul class='pagination'><li><a rel='next' href='$canonical?page=${page + 1}'>التالي</a></li></ul>" else ""
            return html(canonical, "عنوان القسم", rows, pager)
        }
        val file = "https://files.zadapps.info/binbaz.org.sa/test/${key.substringAfter('/')}.mp3"
        val files = JsonWriter.string(JsonArray().apply { add(JsonObject().apply { put("link", file); put("created_at", JsonObject().apply { put("date", "2017-01-01") }); put("mime", "audio/mpeg") }) }).replace("\"", "&quot;")
        return html(canonical, "عنوان التسجيل", "<article class='${if (key.startsWith("audios/")) "audio" else "fatwa"}'><h1 class='article-title'>عنوان التسجيل</h1>${if (key.startsWith("audios/")) "" else "<h2 class='article-title__question'>السؤال: سؤال رسمي</h2>"}<div data-files='$files'></div><div itemprop='${if (key.startsWith("audios/")) "text" else "articleBody"}'><p>الجواب: جواب &amp; توضيح</p><script>hidden-script</script></div></article>")
    }
    override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
        check(url.startsWith(BinBazUrls.BASE + "/")); check(timeoutMs == 30000L); requests += url; before?.invoke(url)
        val text = override?.invoke(url) ?: body(url)
        return object : StreamingResponse(status, mapOf("Retry-After" to listOf("2")) + (length?.let { mapOf("Content-Length" to listOf(it)) } ?: emptyMap()), stream ?: ByteArrayInputStream(text.toByteArray())) {
            override fun close() { super.close(); closed.incrementAndGet() }
        }
    }
    override fun execute(request: Request): Response = error("Use streaming")
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
}
