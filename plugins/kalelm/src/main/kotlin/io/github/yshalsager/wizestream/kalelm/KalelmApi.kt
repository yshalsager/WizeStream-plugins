/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.kalelm

import com.grack.nanojson.*
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import org.jsoup.Jsoup
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.*

internal fun plain(s: String) = Jsoup.parseBodyFragment(s).apply { select("script,style,iframe").remove() }.text().trim()
internal data class Post(val key: String, val title: String, val audio: String, val description: String, val speaker: String, val speakerId: String?)
internal data class Term(val taxonomy: String, val id: String, val name: String, val parent: String, val count: Int) { val key get() = "term/$taxonomy/$id" }
internal data class Result<T>(val rows: List<T>, val next: Int?)
internal class KalelmApi(private val now: () -> Long = System::currentTimeMillis) {
    private data class Cached(val until: Long, val json: Any, val pages: Int)
    private val cache = object : LinkedHashMap<String, Cached>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > 16
    }
    private val retryUntil = ConcurrentHashMap<String, Long>()
    private val fields = "id,type,status,title,slug,link,content,excerpt,acf,lang,sheikh_data,sheikh-name,lesson-category,wpcf-upload-mp3,yoast_head_json.description"
    private fun endpoint(source: String, path: String, params: Map<String, String> = emptyMap()) = "${KalelmUrls.origin(source)}/wp-json/wp/v2/$path" + if (params.isEmpty()) "" else "?" + params.entries.joinToString("&") { "${KalelmUrls.encode(it.key)}=${KalelmUrls.encode(it.value)}" }
    private fun <T> request(source: String, url: String, d: Downloader, fresh: Boolean = false, parse: (Any, Int) -> T): T {
        val previous = if (fresh) null else synchronized(cache) { cache[url]?.takeIf { it.until > now() } }
        val data = previous ?: run {
            if (now() < (retryUntil[source] ?: 0L)) throw ExtractionException("يرجى الانتظار قليلاً قبل إعادة الطلب")
            try {
                d.getStreaming(url, mapOf("Accept" to listOf("application/json")), null, 30000).use { r ->
                    if (r.responseCode() == 429) {
                        retryUntil[source] = now() + (r.getHeader("Retry-After")?.toLongOrNull()?.coerceIn(1, 3600) ?: 60) * 1000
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
                    val text = out.toByteArray().toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
                    val json: Any = try { if (text.startsWith('[')) JsonParser.array().from(text) else JsonParser.`object`().from(text) } catch (e: JsonParserException) { throw ParsingException("استجابة JSON غير صالحة", e) }
                    Cached(now() + 300000, json, r.getHeader("X-WP-TotalPages")?.toIntOrNull() ?: -1)
                }
            } catch (_: ReCaptchaException) {
                // shortcut: the host may hide Retry-After; wait 60 seconds until its headers are exposed.
                retryUntil[source] = now() + 60000; throw ExtractionException("الطلبات محجوبة مؤقتاً")
            }
        }
        val result = parse(data.json, data.pages)
        if (!fresh && previous == null) synchronized(cache) { cache[url] = data }
        return result
    }
    private fun page(n: Int) = n.takeIf { it in 1..100000 } ?: invalid("صفحة غير صالحة")
    private fun next(page: Int, pages: Int, size: Int): Int? {
        if (pages !in 0..100000 || size !in 0..20 || pages == 0 && size != 0 || page > pages && size != 0) invalid("بيانات التصفح غير صالحة")
        return if (page < pages) page + 1 else null
    }
    private fun objects(value: Any) = (value as? JsonArray ?: invalid("قائمة مفقودة")).map { it as? JsonObject ?: invalid("سجل غير صالح") }
    private fun ids(value: Any?): List<String> = (value as? JsonArray).orEmpty().map { KalelmUrls.number(it.toString()) }
    private fun post(row: JsonObject, source: String, type: String): Post? {
        if (row.getString("status") != "publish" || (row["content"] as? JsonObject)?.get("protected") == true) return null
        if (row.getString("type") != type) invalid("نوع المادة لا يطابق الطلب")
        val id = KalelmUrls.number(row["id"].toString())
        val link = KalelmUrls.key(row.getString("link", ""))
        if (link?.startsWith("slug/$source/$type/") != true) invalid("رابط المادة لا يطابق مصدرها")
        val title = plain((row["title"] as? JsonObject)?.getString("rendered", "").orEmpty()).takeIf(String::isNotBlank) ?: invalid("عنوان مفقود")
        val acf = row["acf"] as? JsonObject
        val audio = KalelmUrls.media(if (source == "current") acf?.get("wpcf-upload-mp3") else row["wpcf-upload-mp3"]).orEmpty()
        val text = listOf("content", "excerpt").mapNotNull { (row[it] as? JsonObject)?.getString("rendered") }.map(::plain).firstOrNull(String::isNotBlank)
            ?: plain((row["yoast_head_json"] as? JsonObject)?.getString("description", "").orEmpty())
        val speakerId = if (source == "current") ids(row["sheikh-name"]).singleOrNull() else null
        val speaker = if (speakerId != null) plain((row["sheikh_data"] as? JsonObject)?.getString("name", "").orEmpty()) else ""
        return Post("content/$source/$type/$id", title, audio, text, speaker, speakerId)
    }
    fun posts(source: String, type: String, page: Int, query: String, d: Downloader, taxonomy: String = "", term: String = "", ascending: Boolean = false): Result<Post> {
        if (type !in KalelmUrls.types || source == "current" && type !in KalelmUrls.currentTypes || query.length > 500) invalid("قسم غير صالح")
        val params = linkedMapOf("per_page" to "20", "page" to page(page).toString(), "orderby" to "id", "order" to if (ascending) "asc" else "desc", "_fields" to fields)
        if (source == "current") params["lang"] = "ar"
        if (query.isNotBlank()) params["search"] = query
        if (taxonomy.isNotBlank()) {
            if (source != "current" || taxonomy !in KalelmUrls.taxonomies || taxonomy == "lesson-category" && type != "lessons") invalid("تصنيف غير صالح")
            params[taxonomy] = KalelmUrls.number(term)
        }
        return request(source, endpoint(source, type, params), d) { value, pages ->
            val rows = objects(value)
            val next = next(page, pages, rows.size)
            Result(rows.filter { source != "current" || it.getString("lang") == "ar" }.mapNotNull { post(it, source, type) }.filter { it.audio.isNotBlank() }, next)
        }
    }
    fun detail(key: String, d: Downloader): Post {
        val p = key.split('/')
        if (p.size != 4 || p[0] !in listOf("content", "slug") || KalelmUrls.key(KalelmUrls.url(key)) != key) invalid("مادة غير صالحة")
        val source = p[1]; val type = p[2]
        if (p[0] == "slug") {
            val params = linkedMapOf("slug" to KalelmUrls.decode(p[3]), "per_page" to "1", "_fields" to fields)
            if (source == "current") params["lang"] = "ar"
            val id = request(source, endpoint(source, type, params), d, true) { value, _ ->
                val rows = objects(value)
                val row = rows.singleOrNull() ?: throw ContentNotAvailableException("المادة غير متاحة")
                if (KalelmUrls.key(row.getString("link", "")) != key) invalid("اسم الرابط لا يطابق الاستجابة")
                post(row, source, type)?.key ?: throw ContentNotAvailableException("المادة غير متاحة")
            }
            return detail(id, d)
        }
        return request(source, endpoint(source, "$type/${KalelmUrls.number(p[3])}", mapOf("_fields" to fields)), d, true) { value, _ ->
            val row = value as? JsonObject ?: invalid("مادة مفقودة")
            val post = post(row, source, type) ?: throw ContentNotAvailableException("المادة غير منشورة أو محمية")
            if (post.key != key) invalid("هوية المادة لا تطابق الطلب")
            if (post.audio.isBlank()) throw ContentNotAvailableException("لا يوجد ملف MP3 مدعوم لهذه المادة")
            post
        }
    }
    private fun term(row: JsonObject, taxonomy: String): Term {
        if (row.getString("taxonomy") != taxonomy) invalid("تصنيف لا يطابق الطلب")
        val id = KalelmUrls.number(row["id"].toString())
        val name = plain(row.getString("name", "")).takeIf(String::isNotBlank) ?: invalid("اسم التصنيف مفقود")
        val parent = row["parent"]?.toString()?.let { if (it == "0") it else KalelmUrls.number(it) } ?: invalid("تصنيف أب غير صالح")
        val count = row["count"]?.toString()?.toIntOrNull()?.takeIf { it >= 0 } ?: invalid("عدد غير صالح")
        return Term(taxonomy, id, name, parent, count)
    }
    fun terms(taxonomy: String, parent: String?, page: Int, query: String, d: Downloader): Result<Term> {
        if (taxonomy !in KalelmUrls.taxonomies || query.length > 500) invalid("تصنيف غير صالح")
        val params = linkedMapOf("per_page" to "20", "page" to page(page).toString(), "hide_empty" to "true", "lang" to "ar", "orderby" to "name", "order" to "asc", "_fields" to "id,name,parent,count,taxonomy,lang")
        if (parent != null) params["parent"] = if (parent == "0") parent else KalelmUrls.number(parent)
        if (query.isNotBlank()) params["search"] = query
        return request("current", endpoint("current", taxonomy, params), d) { value, pages ->
            val rows = objects(value); val next = next(page, pages, rows.size)
            Result(rows.filter { it.getString("lang") == "ar" }.map { term(it, taxonomy) }.filter { it.name != "zHidden" }, next)
        }
    }
    fun termDetail(key: String, d: Downloader): Term {
        val p = key.split('/')
        if (p.size != 3 || p[1] !in KalelmUrls.taxonomies || p[0] !in listOf("term", "term-slug")) invalid("تصنيف غير صالح")
        if (p[0] == "term-slug") return request("current", endpoint("current", p[1], mapOf("slug" to KalelmUrls.decode(p[2]), "lang" to "ar")), d) { value, _ ->
            val row = objects(value).singleOrNull() ?: throw ContentNotAvailableException("التصنيف غير متاح")
            if (KalelmUrls.key(row.getString("link", "")) != key) invalid("اسم التصنيف لا يطابق الاستجابة")
            term(row, p[1])
        }
        return request("current", endpoint("current", "${p[1]}/${KalelmUrls.number(p[2])}"), d) { value, _ ->
            val t = term(value as? JsonObject ?: invalid("تصنيف مفقود"), p[1])
            if (t.key != key) invalid("هوية التصنيف لا تطابق الطلب")
            t
        }
    }
}
