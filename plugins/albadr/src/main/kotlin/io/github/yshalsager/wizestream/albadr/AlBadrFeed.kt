/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.albadr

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

private data class SeriesTask(val key: String, val offset: Int)

internal fun AlBadrService.libraryPage(owner: String, name: String, cursor: Page?, d: Downloader): InfoItemsPage<StreamInfoItem> {
    val roots = when (name) {
        "Recent" -> CATEGORIES.keys.map { "category/$it" } + SPECIAL.keys.map { "series/$it" }
        "Lectures" -> listOf("series/220", "series/221")
        "Sermons" -> SPECIAL.keys.filter { it !in listOf("220", "221") }.map { "series/$it" }
        else -> invalid("unknown recording library")
    }
    val pending = mutableListOf<SeriesTask>()
    val expanded = linkedSetOf<String>()
    val seen = linkedSetOf<String>()
    fun key(value: Any?): String {
        val id = value as? String ?: invalid("invalid collection identity")
        if (id !in roots && (name != "Recent" || !id.startsWith("series/"))) invalid("collection from another library")
        AlBadrUrls.url(id)
        return id
    }
    fun bounds() {
        // shortcut: bound saved library state; choose a specific series if the catalog exceeds it.
        if (pending.size > 1024 || expanded.size > 4096 || seen.size > 20000) throw ExtractionException("القائمة كبيرة جداً؛ يرجى اختيار سلسلة أصغر")
    }
    if (cursor == null) pending.addAll(roots.map { SeriesTask(it, 0) }) else {
        if (cursor.url != "$owner#collections" || cursor.id != "series-feed-v1") invalid("continuation from another library")
        val bytes = cursor.body ?: invalid("missing library state")
        if (bytes.size > 128 * 1024) invalid("library state too large")
        val json = try { JsonParser.`object`().from(bytes.toString(Charsets.UTF_8)) } catch (e: JsonParserException) { throw ParsingException("Invalid library state", e) }
        val visited = json["expanded"] as? JsonArray ?: invalid("missing collection history")
        val tasks = json["pending"] as? JsonArray ?: invalid("missing collection queue")
        val ids = cursor.ids ?: invalid("missing recording history")
        if (visited.size > 4096 || tasks.size !in 1..1024 || ids.size > 20000) invalid("library state too large")
        visited.forEach { if (!expanded.add(key(it))) invalid("duplicate collection in history") }
        ids.forEach { if (!Regex("[A-Za-z0-9_-]{1,128}").matches(it) || !seen.add(it)) invalid("invalid recording history") }
        if (bytes.size + seen.sumOf { it.length * 2 } > 768 * 1024) invalid("library state too large")
        tasks.forEach { raw ->
            val row = raw as? JsonArray ?: invalid("invalid collection task")
            if (row.size != 2) invalid("invalid collection task")
            val id = key(row[0])
            val offset = row[1]?.toString()?.toIntOrNull()?.takeIf { it in 0..2_000_000 } ?: invalid("invalid collection offset")
            if (id.startsWith("category/") && offset != 0) invalid("invalid category offset")
            pending += SeriesTask(id, offset)
        }
    }
    fun result(items: List<StreamInfoItem>): InfoItemsPage<StreamInfoItem> {
        bounds()
        val next = if (pending.isEmpty()) null else {
            val json = JsonObject().apply {
                put("expanded", JsonArray().apply { addAll(expanded) })
                put("pending", JsonArray().apply { pending.forEach { add(JsonArray().apply { add(it.key); add(it.offset) }) } })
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
        if (task.offset == 0 && !expanded.add(task.key)) continue
        key(task.key)
        requests++
        if (task.key.startsWith("category/")) {
            pending.addAll(0, site.category(task.key.substringAfter('/'), d).map { SeriesTask("series/${it.id}", 0) })
        } else {
            val data = site.series(task.key.substringAfter('/'), task.offset, d)
            data.next?.let { pending.add(0, task.copy(offset = it)) }
            output.addAll(data.lessons.filter { seen.add(it.slug) }.map(::lessonItem))
        }
        if (output.size >= 20) return result(output)
    }
    if (output.isNotEmpty() || pending.isEmpty()) return result(output)
    throw ExtractionException("صفحات بلا تسجيلات جديدة ضمن حد التصفح؛ يرجى اختيار سلسلة أصغر")
}
