/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.binothaimeen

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

private data class LibraryTask(val kind: String, val id: String, val page: Int)

/** Lazily visit real folders; a recording feed is not a fabricated parent playlist. */
internal fun BinOthaimeenService.libraryPage(owner: String, cursor: Page?, d: Downloader, section: String? = null): InfoItemsPage<StreamInfoItem> {
    val pending = mutableListOf<LibraryTask>()
    val expanded = linkedSetOf<String>()
    val seen = linkedSetOf<String>()
    fun expand(rows: List<JsonObject>) {
        val tasks = mutableListOf<LibraryTask>()
        rows.forEach { row ->
            val id = row.requireType("audio_library").recordId()
            if (expanded.add(id)) {
                if (row.count("many_lessons_count") > 0) tasks += LibraryTask("lessons", id, 1)
                if (row.count("children_count") > 0) tasks += LibraryTask("children", id, 1)
            }
        }
        pending.addAll(0, tasks)
    }
    fun checkBounds() {
        // shortcut: bound saved traversal/dedupe state; select a smaller section if a catalog exceeds it.
        if (pending.size > 1024 || expanded.size > 4096 || seen.size > 20000) throw ExtractionException("القائمة كبيرة جداً؛ يرجى اختيار قسم أصغر")
    }
    if (cursor == null) {
        if (section == null) pending += LibraryTask("roots", "", 1) else expand(listOf(api.section(section, d)))
    } else {
        if (cursor.url != "$owner#tree" || cursor.id != "library-v1") invalid("مؤشر من قائمة أخرى")
        val body = cursor.body ?: invalid("حالة التصفح مفقودة")
        if (body.size > 128 * 1024) invalid("حالة تصفح كبيرة جداً")
        val json = try { JsonParser.`object`().from(body.toString(Charsets.UTF_8)) } catch (e: JsonParserException) { throw ParsingException("حالة تصفح غير صالحة", e) }
        val visited = json["expanded"] as? JsonArray ?: invalid("سجل الأقسام مفقود")
        val ids = cursor.ids ?: invalid("سجل التسجيلات مفقود")
        if (visited.size > 4096 || ids.size > 20000) invalid("سجل كبير جداً")
        visited.forEach { if (!expanded.add(BinOthaimeenUrls.id(it))) invalid("قسم مكرر في المؤشر") }
        ids.forEach { if (!seen.add(BinOthaimeenUrls.id(it))) invalid("تسجيل مكرر في المؤشر") }
        val tasks = json["pending"] as? JsonArray ?: invalid("قائمة الأقسام مفقودة")
        if (tasks.isEmpty() || tasks.size > 1024) invalid("قائمة أقسام غير صالحة")
        tasks.forEach { value ->
            val row = value as? JsonArray ?: invalid("مهمة غير صالحة")
            if (row.size != 3) invalid("مهمة غير صالحة")
            val kind = row[0] as? String ?: invalid("نوع مهمة غير صالح")
            val id = row[1] as? String ?: invalid("معرف مهمة غير صالح")
            val page = row[2]?.toString()?.toIntOrNull()?.takeIf { it in 1..100000 } ?: invalid("رقم صفحة غير صالح")
            if (kind !in listOf("roots", "children", "lessons") || if (kind == "roots") id.isNotEmpty() || section != null else BinOthaimeenUrls.id(id) != id) invalid("مهمة غير صالحة")
            pending += LibraryTask(kind, id, page)
        }
    }
    fun next(): Page? {
        if (pending.isEmpty()) return null
        checkBounds()
        val json = JsonObject().apply {
            put("expanded", JsonArray().apply { addAll(expanded) })
            put("pending", JsonArray().apply { pending.forEach { task -> add(JsonArray().apply { add(task.kind); add(task.id); add(task.page) }) } })
        }
        val bytes = JsonWriter.string(json).toByteArray(Charsets.UTF_8)
        if (bytes.size > 128 * 1024) throw ExtractionException("حالة التصفح كبيرة جداً؛ يرجى اختيار قسم أصغر")
        return Page("$owner#tree", "library-v1", seen.toList(), emptyMap(), bytes)
    }
    val output = mutableListOf<StreamInfoItem>()
    repeat(12) {
        checkBounds()
        if (pending.isEmpty()) return InfoItemsPage(output, null, emptyList())
        val task = pending.removeAt(0)
        val data = when (task.kind) {
            "roots" -> api.roots(task.page, d)
            "children" -> api.children(task.id, task.page, d)
            // Official five-row pages keep verbose lesson bodies within the existing download cap.
            else -> api.lessons(task.id, task.page, d, 5)
        }
        data.next?.let { pending.add(0, task.copy(page = it)) }
        if (task.kind == "lessons") {
            val rows = data.rows.filter { BinOthaimeenUrls.media(it["certificate_url"]) != null && seen.add(it.requireType("audios").recordId()) }.map(::audioItem)
            output.addAll(rows)
            checkBounds()
            if (output.size >= 20) return InfoItemsPage(output, next(), emptyList())
        } else expand(data.rows)
    }
    if (output.isNotEmpty()) return InfoItemsPage(output, next(), emptyList())
    if (pending.isEmpty()) return InfoItemsPage.emptyPage()
    throw ExtractionException("تعذر العثور على تسجيلات مدعومة ضمن حد التصفح؛ يرجى اختيار قسم أصغر")
}
