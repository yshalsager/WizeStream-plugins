/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.albadr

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
import org.schabi.newpipe.extractor.plugin.PluginPreferences

internal class MemoryPreferences : PluginPreferences {
    private val values = mutableMapOf<String, String>()
    override fun getString(key: String) = values[key]
    override fun getBoolean(key: String) = values[key]?.toBoolean() ?: false
    override fun putString(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
    override fun putBoolean(key: String, value: Boolean) { values[key] = value.toString() }
    override fun addChangeListener(listener: PluginPreferences.ChangeListener) = Unit
}
internal fun html(title: String, content: String) = "<html><head><title>$title</title></head><body><div class='page-container'><article class='post-content'>$content</article></div><aside><a href='/detail/sidebar'>not a result</a><a href='/sub/999/?page=999'>not a next page</a></aside></body></html>"
internal fun fixtureLive(live: Boolean = false) = """{"data":{"id":"771","attributes":{"owner_id":6063850,"private":false,"live":$live},"relationships":{"current_broadcast":{"data":{"id":"123","type":"broadcast"}},"public_current_broadcasts":{"data":[{"id":"123","type":"broadcast"}]}}},"included":[{"id":"old","type":"event","attributes":{"active":true}},{"id":"123","type":"broadcast","attributes":{"live":true,"title":"البث التجريبي","progressive_stream_url":"https://listen.mixlr.com/test-stream"}}]}"""
internal class FixtureDownloader : Downloader() {
    val requests = CopyOnWriteArrayList<String>()
    val timeouts = CopyOnWriteArrayList<Long>()
    val closed = AtomicInteger()
    val overrides = mutableMapOf<String, String>()
    val statuses = mutableMapOf<String, Int>()
    var length: String? = null
    var stream: InputStream? = null
    var before: ((String) -> Unit)? = null
    var mixlr = fixtureLive()
    private fun body(url: String): String {
        if (url == AlBadrUrls.MIXLR) return mixlr
        val u = URI(url); val path = u.path.trimEnd('/').ifEmpty { "/" }
        val params = u.rawQuery.orEmpty().split('&').filter(String::isNotBlank).associate { it.substringBefore('=') to AlBadrUrls.decode(it.substringAfter('=', "")) }
        val offset = params["page"]?.toInt() ?: 0
        val pager = if (offset < 40) "<div class='pager'><a href='${u.path}?q=${AlBadrUrls.encode(params["q"].orEmpty())}&amp;page=${offset + 20}'>next</a></div>" else ""
        return when {
            path == "/" -> "<html><head><title>البدر</title></head><body><div id='content'><div class='smallwidget'><div class='smallwidget-title'>جديد الدروس</div><a href='/sub/33/?q=&amp;page=20'>new 40</a></div><div class='smallwidget'><div class='smallwidget-title'>محاضرات مختارة</div><a href='/detail/rec1'>Selected 1</a></div><div class='smallwidget'><div class='smallwidget-title'>خطب مختارة</div><a href='/detail/rec2'>Selected 2</a></div></div></body></html>"
            path.startsWith("/category/") -> html("Category", "<ul>" + (1..60).joinToString("") { "<li><a href='/sub/$it'>شرح تجريبي $it</a> (42)</li>" } + "</ul>")
            path.startsWith("/sub/") -> html("شرح تجريبي ${path.substringAfterLast('/')}", "<ul class='list-file'><li><h3>header</h3></li>" + ((offset + 1)..minOf(offset + 20, 42)).joinToString("") {
                "<li><h3><a href='/detail/rec$it'>${it.toString().padStart(3, '0')}/42 Lesson $it</a></h3><a href='/detail/rec$it'>play</a><a href='/download/esound/test/$it.mp3'>MP3</a></li>"
            } + "</ul>" + pager)
            path == "/search" -> html("Search", "<ul>" + ((offset + 1)..minOf(offset + 20, 42)).joinToString("") { "<li><a href='/detail/rec$it'>Search lesson $it</a></li>" } + "</ul>" + pager)
            path.startsWith("/detail/rec") -> {
                val id = path.removePrefix("/detail/rec")
                html("Lesson $id", "<h2><strong>Lesson $id</strong></h2><p>Official &amp; readable description</p><audio><source src='/download/esound/test/$id.mp3'></audio><script>do not display this</script>")
            }
            else -> error("Unexpected fixture $url")
        }
    }
    override fun execute(request: Request): Response = error("Use streaming")
    override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?, timeoutMs: Long): StreamingResponse {
        timeouts += timeoutMs
        return getStreaming(url, headers, localization)
    }
    override fun getStreaming(url: String, headers: Map<String, List<String>>?, localization: Localization?): StreamingResponse {
        check(url.startsWith(AlBadrUrls.BASE + "/") || url == AlBadrUrls.MIXLR)
        requests += url
        val text = overrides[url] ?: body(url)
        before?.invoke(url)
        return object : StreamingResponse(statuses[url] ?: 200, mapOf("Retry-After" to listOf("2")) + (length?.let { mapOf("Content-Length" to listOf(it)) } ?: emptyMap()), stream ?: ByteArrayInputStream(text.toByteArray())) {
            override fun close() { super.close(); closed.incrementAndGet() }
        }
    }
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
}
