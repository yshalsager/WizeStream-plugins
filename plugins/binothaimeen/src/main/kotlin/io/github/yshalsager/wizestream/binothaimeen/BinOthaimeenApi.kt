/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binothaimeen

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonParserException
import com.grack.nanojson.JsonWriter
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import org.jsoup.Jsoup
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

internal fun JsonObject.recordId() = BinOthaimeenUrls.id(this["id"])
internal fun JsonObject.title(): String = ((this["title"] as? JsonObject)?.getString("ar") ?: this["title"] as? String)
    ?.let { Jsoup.parseBodyFragment(it).text().trim() }?.takeIf(String::isNotBlank) ?: invalid("عنوان عربي مفقود")
internal fun JsonObject.count(key: String) = this[key]?.toString()?.toIntOrNull()?.takeIf { it >= 0 } ?: invalid("عدد غير صالح: $key")
internal fun JsonObject.requireType(type: String): JsonObject = also { if (getString("type") != type) invalid("نوع محتوى غير صالح") }
internal fun text(row: JsonObject): String {
    val objective = row["objective"] as? JsonObject ?: return ""
    if (objective["text_display"] != true) return ""
    val html = (objective["content"] as? JsonObject)?.getString("ar", "").orEmpty()
    return Jsoup.parseBodyFragment(html).apply { select("script,style,iframe").remove(); select("p,li,br").append("\n") }.wholeText().trim()
}
internal data class ApiPage(val rows: List<JsonObject>, val next: Int?)
internal class BinOthaimeenApi(private val now: () -> Long = System::currentTimeMillis) {
    private data class Cached(val until: Long, val value: JsonObject)
    private val cache = object : LinkedHashMap<String, Cached>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cached>?) = size > 16
    }
    private val retryUntil = ConcurrentHashMap<String, Long>()
    fun roots(page: Int, d: Downloader) = paged("${BinOthaimeenUrls.API}/course/sections/audio_library/10?page=${page(page)}", page, d)
    fun children(id: String, page: Int, d: Downloader) = paged("${BinOthaimeenUrls.API}/course/sections/audio_library/children/${BinOthaimeenUrls.id(id)}?pageSize=20&page=${page(page)}", page, d)
    fun lessons(id: String, page: Int, d: Downloader, size: Int = 20): ApiPage {
        if (size !in listOf(5, 20)) invalid("حجم صفحة غير صالح")
        return paged("${BinOthaimeenUrls.API}/course/sections/audio_library/many_lessons/${BinOthaimeenUrls.id(id)}/$size?page=${page(page)}", page, d)
    }
    fun section(id: String, d: Downloader): JsonObject = detail("${BinOthaimeenUrls.API}/course/sections/audio_library/show/${BinOthaimeenUrls.id(id)}/1?getSectionsOneLevel=1&getManySectionsWithAllParent=audio_library", id, "audio_library", d, false)
    fun lesson(id: String, d: Downloader): JsonObject = detail("${BinOthaimeenUrls.API}/lessons/audios/show/${BinOthaimeenUrls.id(id)}/0/1?getManySectionsWithAllParent=audio_library&getAllPaths=1", id, "audios", d, true)
    fun search(query: String, page: Int, d: Downloader): ApiPage {
        if (query.isBlank() || query.length > 500) invalid("استعلام غير صالح")
        val body = JsonWriter.string(JsonObject().apply { put("pageSize", 20); put("searchTerm", query); put("type", "audios"); put("page", page(page)); put("mode", "wide") }).toByteArray(Charsets.UTF_8)
        return paged(BinOthaimeenUrls.SEARCH, page, d, body)
    }
    private fun page(value: Int): Int = value.takeIf { it in 1..100000 } ?: invalid("صفحة غير صالحة")
    private fun detail(url: String, id: String, type: String, d: Downloader, fresh: Boolean): JsonObject {
        val row = get(url, d, fresh = fresh).getObject("data") ?: invalid("بيانات مفقودة")
        if (row.recordId() != BinOthaimeenUrls.id(id)) invalid("معرف الاستجابة لا يطابق الطلب")
        return row.requireType(type)
    }
    private fun paged(url: String, page: Int, d: Downloader, body: ByteArray? = null): ApiPage {
        val data = get(url, d, body)
        val rows = (data["data"] as? JsonArray ?: invalid("قائمة مفقودة")).map { it as JsonObject }
        val meta = data["meta"] as? JsonObject ?: invalid("بيانات التصفح مفقودة")
        val current = meta.count("current_page"); val last = meta.count("last_page")
        if (current != page || last < 1 || last > 100000 || last < current && rows.isNotEmpty()) invalid("ترقيم صفحات غير صالح")
        return ApiPage(rows, if (current < last) current + 1 else null)
    }
    private fun get(url: String, d: Downloader, body: ByteArray? = null, fresh: Boolean = false): JsonObject {
        val key = url + body?.toString(Charsets.UTF_8).orEmpty()
        if (!fresh) synchronized(cache) { cache[key]?.takeIf { it.until > now() }?.let { return it.value } }
        val origin = if (body == null) "api" else "search"
        if (now() < (retryUntil[origin] ?: 0L)) throw ExtractionException("يرجى الانتظار قليلاً قبل إعادة الطلب")
        val headers = mapOf("Accept" to listOf("application/json")) + if (body != null) mapOf("Content-Type" to listOf("application/json")) else emptyMap()
        val value = try {
            (if (body == null) d.getStreaming(url, headers, null, 30000) else d.postStreaming(url, headers, body, null)).use { response ->
                val code = response.responseCode()
                if (code == 429) {
                    retryUntil[origin] = now() + (response.getHeader("Retry-After")?.toLongOrNull()?.coerceIn(1, 3600) ?: 60) * 1000
                    throw ExtractionException("تجاوز حد الطلبات؛ يرجى المحاولة لاحقاً")
                }
                if (code == 404 || code == 410) throw ContentNotAvailableException("المحتوى غير متاح")
                if (code != 200) throw ExtractionException("تعذر الاتصال بالموقع: HTTP $code")
                val limit = 4 * 1024 * 1024
                if ((response.getHeader("Content-Length")?.toLongOrNull() ?: 0) > limit) invalid("الاستجابة أكبر من الحد المسموح")
                val out = ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while (true) {
                    val size = response.body().read(buffer, 0, minOf(buffer.size, limit - out.size() + 1))
                    if (size < 0) break
                    if (out.size() + size > limit) invalid("الاستجابة أكبر من الحد المسموح")
                    out.write(buffer, 0, size)
                }
                val json = try { JsonParser.`object`().from(out.toByteArray().toString(Charsets.UTF_8)) } catch (e: JsonParserException) { throw ParsingException("استجابة JSON غير صالحة", e) }
                // The search endpoint returns Laravel data/meta without the audio API's success flag.
                if ((body == null || json.containsKey("success")) && json["success"] != true) throw ExtractionException("لم يتمكن الموقع من تنفيذ الطلب")
                val rows = when (val data = json["data"]) { is JsonArray -> data.toList(); is JsonObject -> listOf(data); else -> invalid("بيانات غير صالحة") }
                rows.forEach { raw ->
                    val row = raw as? JsonObject ?: invalid("سجل غير صالح")
                    row.recordId(); row.title()
                    if (row.getString("type") !in listOf("audios", "audio_library")) invalid("نوع غير مدعوم")
                }
                json
            }
        } catch (_: ReCaptchaException) {
            // shortcut: the host may hide Retry-After; use 60 seconds until its headers are exposed.
            retryUntil[origin] = now() + 60000
            throw ExtractionException("الطلبات محجوبة مؤقتاً؛ يرجى المحاولة لاحقاً")
        }
        synchronized(cache) { cache[key] = Cached(now() + 300000, value) }
        return value
    }
}
