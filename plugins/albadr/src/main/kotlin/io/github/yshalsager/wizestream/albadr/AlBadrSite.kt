/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.albadr

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonParserException
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

internal data class Lesson(val slug: String, val title: String, val audio: String = "", val series: String? = null, val offset: Int = 0, val description: String = "") {
    val key get() = "lesson/$slug"
}
internal data class Series(val id: String, val title: String)
internal data class LessonPage(val title: String, val lessons: List<Lesson>, val next: Int?)
internal data class LiveAudio(val title: String, val url: String)
internal fun main(doc: Document): Element = doc.selectFirst(".page-container .post-content") ?: invalid("missing main content")
internal fun label(element: Element): String = element.text().trim().takeIf(String::isNotEmpty) ?: invalid("missing title")
internal fun linkKey(element: Element): String? = AlBadrUrls.key(element.absUrl("href"))
internal fun nextOffset(main: Element, path: String, query: String, current: Int): Int? = main.select(".pager a[href]").mapNotNull { link ->
    val u = AlBadrUrls.web(link.absUrl("href")) ?: return@mapNotNull null
    if (u.path.trimEnd('/') != path.trimEnd('/') || u.rawFragment != null) return@mapNotNull null
    val params = u.rawQuery.orEmpty().split('&').filter(String::isNotBlank).associate {
        val parts = it.split('=', limit = 2); AlBadrUrls.decode(parts[0]) to AlBadrUrls.decode(parts.getOrElse(1) { "" })
    }
    if (params.keys.any { it !in setOf("q", "page") } || params["q"].orEmpty() != query) return@mapNotNull null
    params["page"]?.toIntOrNull()?.takeIf { it > current && it <= 2_000_000 }
}.minOrNull()
internal class AlBadrSite(private val now: () -> Long = System::currentTimeMillis) {
    private data class Cached(val until: Long, val body: String)
    private val cache = object : LinkedHashMap<String, Cached>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > 16
    }
    private val lessons = object : LinkedHashMap<String, Lesson>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lesson>?) = size > 128
    }
    private val names = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 256
    }
    private val retryUntil = ConcurrentHashMap<String, Long>()
    private fun fetch(url: String, downloader: Downloader): String {
        val origin = if (url == AlBadrUrls.MIXLR) "mixlr" else "site"
        if (now() < (retryUntil[origin] ?: 0L)) throw ExtractionException("AlBadr request cooldown; retry later")
        return try {
            downloader.getStreaming(url, mapOf("Accept" to listOf(if (origin == "mixlr") "application/json" else "text/html,application/xhtml+xml")), null, 30000).use { response ->
                val code = response.responseCode()
                if (code == 429) {
                    retryUntil[origin] = now() + (response.getHeader("Retry-After")?.toLongOrNull()?.coerceIn(1, 3600) ?: 60) * 1000
                    throw ExtractionException("AlBadr rate limited; retry later")
                }
                if (code == 404 || code == 410) throw ContentNotAvailableException("AlBadr page is unavailable")
                if (code != 200) throw ExtractionException("AlBadr HTTP $code")
                val limit = 4 * 1024 * 1024
                if ((response.getHeader("Content-Length")?.toLongOrNull() ?: 0) > limit) invalid("response too large")
                val out = ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while (true) {
                    val count = response.body().read(buffer, 0, minOf(buffer.size, limit - out.size() + 1))
                    if (count < 0) break
                    if (out.size() + count > limit) invalid("response too large")
                    out.write(buffer, 0, count)
                }
                out.toByteArray().toString(Charsets.UTF_8)
            }
        } catch (_: ReCaptchaException) {
            // shortcut: the host may hide Retry-After; wait 60 seconds until its headers are exposed.
            retryUntil[origin] = now() + 60000
            throw ExtractionException("AlBadr request blocked; retry later")
        }
    }
    fun document(path: String, downloader: Downloader, query: String = "", offset: Int = 0, fresh: Boolean = false): Document {
        val url = AlBadrUrls.request(path, query, offset)
        val cached = if (fresh) null else synchronized(cache) { cache[url]?.takeIf { it.until > now() }?.body }
        val text = (cached ?: fetch(url, downloader)).removePrefix("\uFEFF")
        val doc = Jsoup.parse(text, url)
        if (doc.title().isBlank()) invalid("missing page title")
        if (path == "/") { if (doc.select("#content .smallwidget").isEmpty()) invalid("missing home content") } else {
            val page = main(doc)
            if ((path.startsWith("/category/") || path == "/search/") && page.select("ul").isEmpty()) invalid("missing result list")
            if (path.startsWith("/sub/") && page.select("ul.list-file").isEmpty()) invalid("missing recording list")
        }
        if (cached == null) synchronized(cache) { cache[url] = Cached(now() + 600000, text) }
        return doc
    }
    private fun remember(rows: List<Lesson>) = synchronized(lessons) { rows.forEach { lessons[it.slug] = it } }
    fun cachedLessons(): List<Lesson> = synchronized(lessons) { lessons.values.toList() }
    fun seriesName(id: String): String? = synchronized(names) { names[id] }
    fun category(id: String, downloader: Downloader): List<Series> {
        if (id !in CATEGORIES) invalid("unknown category")
        val page = main(document("/category/$id", downloader))
        val rows = page.select("li > a[href]").mapNotNull { link ->
            val key = linkKey(link)?.takeIf { it.startsWith("series/") } ?: return@mapNotNull null
            Series(key.removePrefix("series/"), label(link))
        }.distinctBy { it.id }
        synchronized(names) { rows.forEach { names[it.id] = it.title } }
        return rows
    }
    fun series(id: String, offset: Int, downloader: Downloader): LessonPage {
        AlBadrUrls.number(id)
        val doc = document("/sub/$id/", downloader, offset = offset)
        val page = main(doc)
        val rows = page.select("ul.list-file > li:has(h3 > a[href])").mapNotNull { row ->
            val title = row.selectFirst("h3 > a[href]") ?: return@mapNotNull null
            val key = linkKey(title)?.takeIf { it.startsWith("lesson/") } ?: return@mapNotNull null
            val audio = row.select("a[href]").firstNotNullOfOrNull { AlBadrUrls.media(it.absUrl("href")) } ?: return@mapNotNull null
            Lesson(key.removePrefix("lesson/"), label(title), audio, id, offset)
        }.distinctBy { it.slug }
        val title = doc.title().trim()
        synchronized(names) { names[id] = title }
        remember(rows)
        return LessonPage(title, rows, nextOffset(page, "/sub/$id/", "", offset))
    }
    fun search(query: String, offset: Int, downloader: Downloader): LessonPage {
        val page = main(document("/search/", downloader, query, offset))
        val rows = page.select("li > a[href]").mapNotNull { link ->
            val key = linkKey(link)?.takeIf { it.startsWith("lesson/") } ?: return@mapNotNull null
            Lesson(key.removePrefix("lesson/"), label(link))
        }.distinctBy { it.slug }
        return LessonPage(query, rows, nextOffset(page, "/search/", query, offset))
    }
    fun detail(slug: String, downloader: Downloader): Lesson {
        if (AlBadrUrls.key("albadr://lesson/$slug") == null) invalid("invalid lesson")
        val doc = document("/detail/$slug", downloader, fresh = true); val page = main(doc)
        val audio = page.select("source[src]").firstNotNullOfOrNull { AlBadrUrls.media(it.absUrl("src")) }
            ?: page.select("a[href]").firstNotNullOfOrNull { AlBadrUrls.media(it.absUrl("href")) }
            ?: throw ContentNotAvailableException("This AlBadr page has no supported MP3 recording")
        val previous = synchronized(lessons) { lessons[slug] }
        val description = page.clone().apply { select("script,style,audio,iframe,.post-meta,.tahmilfile,h2").remove() }.text()
        return Lesson(slug, doc.selectFirst("article.post-content h2")?.let(::label) ?: doc.title(), audio, previous?.series, previous?.offset ?: 0, description).also { remember(listOf(it)) }
    }
    fun latest(downloader: Downloader): List<Lesson> {
        val doc = document("/", downloader)
        val widget = doc.select("#content .smallwidget").firstOrNull { it.selectFirst(".smallwidget-title")?.text()?.trim() == "جديد الدروس" }
            ?: invalid("missing latest section")
        return widget.select("a[href]").mapNotNull { link ->
            val u = AlBadrUrls.web(link.absUrl("href")) ?: return@mapNotNull null
            val key = AlBadrUrls.key("${AlBadrUrls.BASE}${u.rawPath}")?.takeIf { it.startsWith("series/") } ?: return@mapNotNull null
            val raw = u.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("page=") }?.substringAfter('=')
            val offset = raw?.toIntOrNull()?.takeIf { it in 0..2_000_000 } ?: if (raw == null) 0 else invalid("invalid latest offset")
            series(key.removePrefix("series/"), offset, downloader).lessons.lastOrNull()
        }.distinctBy { it.slug }
    }
    fun selected(downloader: Downloader): List<Lesson> = document("/", downloader).select("#content .smallwidget")
        .filter { it.selectFirst(".smallwidget-title")?.text()?.trim() in listOf("محاضرات مختارة", "خطب مختارة") }
        .flatMap { it.select("a[href]") }.mapNotNull { link ->
            linkKey(link)?.takeIf { it.startsWith("lesson/") }?.let { Lesson(it.removePrefix("lesson/"), label(link)) }
        }.distinctBy { it.slug }
    fun live(downloader: Downloader): LiveAudio? = try {
        liveAudio(JsonParser.`object`().from(fetch(AlBadrUrls.MIXLR, downloader)), "771", "6063850")
    } catch (e: JsonParserException) { throw ParsingException("Invalid Mixlr JSON", e) }
}
internal fun liveAudio(body: JsonObject, channelId: String, ownerId: String): LiveAudio? {
    val data = body["data"] as? JsonObject ?: invalid("missing Mixlr channel")
    val attributes = data["attributes"] as? JsonObject ?: invalid("missing Mixlr attributes")
    if (data.getString("id") != channelId || attributes["owner_id"]?.toString() != ownerId) invalid("wrong Mixlr channel")
    val private = attributes["private"] as? Boolean ?: invalid("missing Mixlr privacy state")
    val live = attributes["live"] as? Boolean ?: invalid("missing Mixlr live state")
    if (private || !live) return null
    val relationships = data["relationships"] as? JsonObject ?: invalid("missing Mixlr relationships")
    val public = (relationships["public_current_broadcasts"] as? JsonObject)?.get("data") as? JsonArray ?: invalid("missing public broadcasts")
    val ids = public.map { (it as? JsonObject)?.getString("id") ?: invalid("invalid broadcast ID") }.toSet()
    val included = body["included"] as? JsonArray ?: invalid("missing Mixlr included data")
    val broadcast = included.filterIsInstance<JsonObject>().firstOrNull { it.getString("type") == "broadcast" && it.getString("id") in ids && (it["attributes"] as? JsonObject)?.get("live") == true } ?: return null
    val row = broadcast["attributes"] as JsonObject
    if (row.getString("access_level", "public") != "public") return null
    val url = row.getString("progressive_stream_url", "")
    val u = AlBadrUrls.uri(url) ?: invalid("invalid Mixlr stream")
    if (u.scheme != "https" || u.host != "listen.mixlr.com" || u.rawUserInfo != null || u.port != -1 || u.rawFragment != null) invalid("unsupported Mixlr stream origin")
    return LiveAudio(row.getString("title", "البث المباشر").ifBlank { "البث المباشر" }, url)
}
