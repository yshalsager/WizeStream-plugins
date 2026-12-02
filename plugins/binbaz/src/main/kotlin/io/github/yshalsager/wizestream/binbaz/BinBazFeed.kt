/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binbaz

import com.grack.nanojson.JsonArray
import com.grack.nanojson.JsonObject
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonParserException
import com.grack.nanojson.JsonWriter
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.stream.StreamInfoItem

private data class SeriesTask(val key: String, val request: String?)

internal fun BinBazService.seriesFeed(owner: String, roots: List<String>, cursor: Page?, d: Downloader): InfoItemsPage<StreamInfoItem> {
    val pending = mutableListOf<SeriesTask>()
    val expanded = linkedSetOf<String>()
    val seen = linkedSetOf<String>()
    fun key(value: Any?): String {
        val id = value as? String ?: invalid("معرف سلسلة غير صالح")
        if (id !in roots && !id.startsWith("series/")) invalid("قسم من قائمة أخرى")
        BinBazUrls.url(id)
        return id
    }
    fun validate(task: SeriesTask) {
        key(task.key)
        task.request?.let { if (it.length > 4096) invalid("رابط صفحة طويل جداً"); BinBazUrls.listUrl(it, task.key) }
    }
    fun bounds() {
        // shortcut: bound saved library state; choose a specific series if the catalog exceeds it.
        if (pending.size > 1024 || expanded.size > 4096 || seen.size > 20000) throw ExtractionException("القائمة كبيرة جداً؛ يرجى اختيار سلسلة أصغر")
    }
    if (cursor == null) pending.addAll(roots.map { SeriesTask(it, null) }) else {
        if (cursor.url != "$owner#collections" || cursor.id != "series-feed-v1") invalid("مؤشر من قائمة أخرى")
        val bytes = cursor.body ?: invalid("حالة التصفح مفقودة")
        if (bytes.size > 128 * 1024) invalid("حالة التصفح كبيرة جداً")
        val json = try { JsonParser.`object`().from(bytes.toString(Charsets.UTF_8)) } catch (e: JsonParserException) { throw ParsingException("حالة تصفح غير صالحة", e) }
        val visited = json["expanded"] as? JsonArray ?: invalid("سجل السلاسل مفقود")
        val tasks = json["pending"] as? JsonArray ?: invalid("قائمة السلاسل مفقودة")
        val ids = cursor.ids ?: invalid("سجل التسجيلات مفقود")
        if (visited.size > 4096 || tasks.size !in 1..1024 || ids.size > 20000) invalid("حالة التصفح كبيرة جداً")
        visited.forEach { if (!expanded.add(key(it))) invalid("سلسلة مكررة في المؤشر") }
        ids.forEach { if (!Regex("audios/[1-9][0-9]{0,9}").matches(it) || !seen.add(it)) invalid("سجل تسجيلات غير صالح") }
        if (bytes.size + seen.sumOf { it.length * 2 } > 768 * 1024) invalid("حالة التصفح كبيرة جداً")
        tasks.forEach { raw ->
            val row = raw as? JsonArray ?: invalid("مهمة غير صالحة")
            if (row.size != 2 || row[1] != null && row[1] !is String) invalid("مهمة غير صالحة")
            pending += SeriesTask(key(row[0]), row[1] as String?).also(::validate)
        }
    }
    fun result(items: List<StreamInfoItem>): InfoItemsPage<StreamInfoItem> {
        bounds()
        val next = if (pending.isEmpty()) null else {
            val json = JsonObject().apply {
                put("expanded", JsonArray().apply { addAll(expanded) })
                put("pending", JsonArray().apply { pending.forEach { add(JsonArray().apply { add(it.key); add(it.request) }) } })
            }
            val body = JsonWriter.string(json).toByteArray(Charsets.UTF_8)
            if (body.size > 128 * 1024 || body.size + seen.sumOf { it.length * 2 } > 768 * 1024) throw ExtractionException("حالة التصفح كبيرة جداً؛ يرجى اختيار سلسلة أصغر")
            Page("$owner#collections", "series-feed-v1", seen.toList(), emptyMap(), body)
        }
        return InfoItemsPage(items, next, emptyList())
    }
    val output = mutableListOf<StreamInfoItem>()
    var requests = 0
    while (pending.isNotEmpty() && requests < 12) {
        bounds()
        val task = pending.removeAt(0)
        if (task.request == null && !expanded.add(task.key)) continue
        validate(task)
        val data = site.list(task.key, task.request ?: BinBazUrls.url(task.key), d)
        requests++
        data.next?.let { pending.add(0, task.copy(request = it)) }
        pending.addAll(0, data.items.filter { it.key.startsWith("series/") }.map { SeriesTask(it.key, null) })
        output.addAll(data.items.filter { it.key.startsWith("audios/") && seen.add(it.key) }.map(::audioItem))
        if (output.size >= 20) return result(output)
    }
    if (output.isNotEmpty() || pending.isEmpty()) return result(output)
    throw ExtractionException("صفحات بلا تسجيلات جديدة ضمن حد التصفح؛ يرجى اختيار سلسلة أصغر")
}
