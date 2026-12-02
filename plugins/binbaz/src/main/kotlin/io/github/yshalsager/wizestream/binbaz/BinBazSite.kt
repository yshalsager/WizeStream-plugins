/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binbaz

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonParserException
import java.io.ByteArrayOutputStream
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

internal data class Entry(val key: String, val title: String, val description: String = "")
internal data class Entries(val title: String, val items: List<Entry>, val next: String?)
internal data class Recording(val key: String, val title: String, val audio: String, val description: String)
internal fun plain(s: String) = Jsoup.parseBodyFragment(s).apply { select("script,style,iframe").remove() }.text().trim()
internal class BinBazSite(private val now: () -> Long = System::currentTimeMillis) {
    private data class Cached(val until: Long, val text: String)
    private val cache = object : LinkedHashMap<String, Cached>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > 16
    }
    @Volatile private var retryUntil = 0L
    private fun fetch(url: String, d: Downloader): String {
        if (now() < retryUntil) throw ExtractionException("يرجى الانتظار قليلاً قبل إعادة الطلب")
        return try {
            d.getStreaming(url, mapOf("Accept" to listOf(if (url.contains("/api/")) "application/json" else "text/html")), null, 30000).use { r ->
                if (r.responseCode() == 429) {
                    retryUntil = now() + (r.getHeader("Retry-After")?.toLongOrNull()?.coerceIn(1, 3600) ?: 60) * 1000
                    throw ExtractionException("تجاوز حد الطلبات؛ يرجى المحاولة لاحقاً")
                }
                if (r.responseCode() in listOf(404, 410)) throw ContentNotAvailableException("المادة غير متاحة")
                if (r.responseCode() != 200) throw ExtractionException("تعذر الاتصال بالموقع: HTTP ${r.responseCode()}")
                val limit = 4 * 1024 * 1024
                if ((r.getHeader("Content-Length")?.toLongOrNull() ?: 0) > limit) invalid("استجابة كبيرة جداً")
                val out = ByteArrayOutputStream(); val bytes = ByteArray(8192)
                while (true) {
                    val size = r.body().read(bytes, 0, minOf(bytes.size, limit - out.size() + 1))
                    if (size < 0) break
                    if (out.size() + size > limit) invalid("استجابة كبيرة جداً")
                    out.write(bytes, 0, size)
                }
                out.toByteArray().toString(Charsets.UTF_8).removePrefix("\uFEFF")
            }
        } catch (_: ReCaptchaException) {
            // shortcut: the host may hide Retry-After; wait 60 seconds until its headers are exposed.
            retryUntil = now() + 60000; throw ExtractionException("الطلبات محجوبة مؤقتاً")
        }
    }
    private fun <T> cached(url: String, d: Downloader, fresh: Boolean = false, parse: (String) -> T): T {
        val previous = if (fresh) null else synchronized(cache) { cache[url]?.takeIf { it.until > now() }?.text }
        val text = previous ?: fetch(url, d)
        val value = parse(text)
        if (!fresh && previous == null) synchronized(cache) { cache[url] = Cached(now() + 300000, text) }
        return value
    }
    private fun json(s: String): JsonObject = try { JsonParser.`object`().from(s) } catch (e: JsonParserException) { throw ParsingException("استجابة JSON غير صالحة", e) }
    private fun doc(text: String, url: String, owner: String): Document {
        val doc = Jsoup.parse(text, url)
        val canonical = doc.selectFirst("link[rel=canonical]")?.absUrl("href") ?: invalid("الرابط الأصلي مفقود")
        val u = BinBazUrls.web(canonical) ?: invalid("رابط أصلي غير صالح")
        if (BinBazUrls.key("${BinBazUrls.BASE}${u.rawPath}") != owner) invalid("هوية الصفحة لا تطابق الطلب")
        if (doc.selectFirst(".col-md-9 > .box .box__body") == null) invalid("محتوى الصفحة مفقود")
        doc.setBaseUri(canonical)
        return doc
    }
    fun list(owner: String, request: String, d: Downloader): Entries {
        val url = BinBazUrls.listUrl(request, owner)
        return cached(url, d) { text ->
            val doc = doc(text, url, owner)
            val column = doc.selectFirst(".col-md-9:has(> .box)") ?: invalid("القائمة مفقودة")
            val box = column.selectFirst(".box")!!
            val items = box.select("article.box__body__element").mapNotNull { row ->
                val a = row.selectFirst("h1 > a[href], > a[href]") ?: return@mapNotNull null
                val key = BinBazUrls.key(a.absUrl("href"))?.takeIf { it.startsWith("series/") || it.substringBefore('/') in listOf("fatwas", "audios") } ?: return@mapNotNull null
                val title = a.text().trim().takeIf(String::isNotBlank) ?: invalid("عنوان مفقود")
                Entry(key, title, row.selectFirst("p")?.text().orEmpty())
            }.distinctBy { it.key }
            val current = BinBazUrls.params(BinBazUrls.web(url)!!)["page"]?.toInt() ?: 1
            val next = column.selectFirst(".pagination a[rel=next]")?.absUrl("href")?.let {
                val valid = BinBazUrls.listUrl(it, owner)
                val n = BinBazUrls.params(BinBazUrls.web(valid)!!)["page"]?.toInt() ?: invalid("رقم الصفحة مفقود")
                if (n <= current) invalid("صفحة تالية متكررة")
                valid
            }
            val title = SECTIONS[owner.removePrefix("section/")] ?: doc.title().trim().takeIf(String::isNotBlank) ?: invalid("عنوان السلسلة مفقود")
            Entries(title, items, next)
        }
    }
    fun search(query: String, type: String, page: Int, d: Downloader): Entries {
        val limit = cached("${BinBazUrls.BASE}/api/search/config", d) { json(it).getInt("limit").takeIf { n -> n in 1..100 } ?: invalid("حجم البحث غير صالح") }
        return cached(BinBazUrls.search(query, type, page), d) { text ->
            val data = json(text)["Search"] as? JsonObject ?: invalid("نتائج البحث مفقودة")
            val total = data["total"]?.toString()?.toIntOrNull()?.takeIf { it in 0..10_000_000 } ?: invalid("عدد نتائج غير صالح")
            val rows = data["results"] as? JsonArray ?: invalid("قائمة البحث مفقودة")
            if (rows.size > limit) invalid("عدد نتائج يتجاوز حجم الصفحة")
            val prefix = when (type) { "fatwa" -> "fatwas"; "audio" -> "audios"; else -> "series" }
            val items = rows.map { raw ->
                val row = raw as? JsonObject ?: invalid("نتيجة غير صالحة")
                val id = BinBazUrls.number(row["reference"].toString())
                val title = plain(row.getString("title", "")).takeIf(String::isNotBlank) ?: invalid("عنوان مفقود")
                Entry("$prefix/$id", title)
            }.distinctBy { it.key }
            val next = if (page.toLong() * limit < total) BinBazUrls.search(query, type, page + 1) else null
            Entries(query, items, next)
        }
    }
    fun recording(key: String, d: Downloader): Recording = cached(BinBazUrls.url(key), d, true) { text ->
        val doc = doc(text, BinBazUrls.url(key), key)
        val article = doc.selectFirst(".col-md-9 > .box")?.selectFirst("article.fatwa, article.audio") ?: invalid("المادة مفقودة")
        val title = article.selectFirst("h1.article-title")?.text()?.trim()?.takeIf(String::isNotBlank) ?: invalid("العنوان مفقود")
        val files = article.select("[data-files]").flatMap {
            try { JsonParser.array().from(it.attr("data-files")).filterIsInstance<JsonObject>() } catch (e: JsonParserException) { throw ParsingException("ملفات صوتية غير صالحة", e) }
        }
        val audio = files.firstNotNullOfOrNull { BinBazUrls.media(it.getString("link", "")) }
            ?: article.select("audio[src], source[src]").firstNotNullOfOrNull { BinBazUrls.media(it.absUrl("src")) }
            ?: throw ContentNotAvailableException("هذه المادة نصية أو لا يتوفر لها ملف MP3 مدعوم")
        val description = article.select("h2.article-title__question, [itemprop=articleBody], [itemprop=text]").map { part ->
            part.clone().apply { select("script,style,iframe,audio").remove(); select("p,br,li,div").append("\n") }.wholeText().trim()
        }.filter(String::isNotBlank).joinToString("\n\n")
        Recording(key, title, audio, description)
    }
}
