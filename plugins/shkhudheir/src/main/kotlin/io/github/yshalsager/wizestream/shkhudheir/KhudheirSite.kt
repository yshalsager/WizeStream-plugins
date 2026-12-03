/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.shkhudheir

import java.io.ByteArrayOutputStream
import java.net.URI
import java.text.Normalizer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal const val BASE = "https://shkhudheir.com"
internal const val NAME = "عبد الكريم الخضير"
internal const val DIRECTORY = "$BASE/lessons"
internal const val FEATURED = "series/1054903076"
internal const val MUWAFAQAT = "series/1775116188"
internal const val LABEL = "التعليق على تفسير القرطبي"
private val route = Regex("(?:series|scientific-lesson|fatwa|fatawa)/[1-9][0-9]{0,9}")
private val marks = Regex("[\\p{M}ـ]")
internal fun normalize(text: String) = marks.replace(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD), "")
internal fun invalid(what: String): Nothing = throw ParsingException("Invalid Al-Khudheir $what")
internal fun url(id: String) = "$BASE/${id.takeIf(route::matches) ?: invalid("ID")}"
private fun official(raw: String) = runCatching { URI(raw) }.getOrNull()?.takeIf {
    it.scheme == "https" && it.rawAuthority == "shkhudheir.com"
}
internal fun key(raw: String): String? = official(raw)?.takeIf { it.rawQuery == null && it.rawFragment == null }
    ?.rawPath?.removePrefix("/")?.removePrefix("index.php/")?.removeSuffix("/")?.takeIf(route::matches)
private fun audio(raw: String) = official(raw)?.takeIf {
    val path = it.path.orEmpty()
    it.rawFragment == null && (path.startsWith("/files/lesson/mp3/") || path.startsWith("/files/fatawa/mp3/")) &&
        path.endsWith(".mp3", true) && '\\' !in path && path.split('/').none { part -> part == "." || part == ".." }
}?.toASCIIString()

internal data class Entry(val id: String, val title: String)
internal data class Series(val title: String, val tracks: List<Entry>, val next: Int?)
internal data class Recording(val title: String, val audio: String, val series: Entry?)

internal object Site {
    private fun html(url: String, d: Downloader): Document = d.getStreaming(url, mapOf("Accept" to listOf("text/html")), null, 15000).use { r ->
        if (r.responseCode() != 200) throw ParsingException("Al-Khudheir returned HTTP ${r.responseCode()}")
        val out = ByteArrayOutputStream()
        val body = r.body()
        val bytes = ByteArray(8192)
        while (true) {
            val count = body.read(bytes)
            if (count < 0) break
            if (out.size() + count > 2 * 1024 * 1024) invalid("oversized metadata")
            out.write(bytes, 0, count)
        }
        Jsoup.parse(out.toString("UTF-8"), url)
    }

    private fun Document.entries(selector: String, prefix: String) = select(selector).mapNotNull { link ->
        val id = key(link.absUrl("href"))?.takeIf { it.startsWith(prefix) } ?: return@mapNotNull null
        link.text().takeIf(String::isNotBlank)?.let { Entry(id, it) }
    }.distinctBy { it.id }

    private fun Document.heading() = selectFirst("main h1.title")?.text()?.takeIf(String::isNotBlank) ?: invalid("page title")

    fun directory(d: Downloader) = html(DIRECTORY, d).entries("main h4 a[href]", "series/")
        .ifEmpty { throw ParsingException("Al-Khudheir series directory unavailable") }

    fun series(id: String, index: Int, d: Downloader): Series {
        if (!id.startsWith("series/")) invalid("series ID")
        // The bare الموافقات URL serves page one again for ?page=1; the site's index.php alias serves the correct page.
        val request = when {
            index == 0 -> url(id)
            id == MUWAFAQAT -> "$BASE/index.php/$id?page=$index"
            else -> "${url(id)}?page=$index"
        }
        val doc = html(request, d)
        val tracks = doc.entries("main .view-lessons-in-series td.views-field-title a[href]", "scientific-lesson/")
        if (tracks.isEmpty()) throw ContentNotAvailableException("لا توجد دروس متاحة في هذه السلسلة")
        val nextLink = doc.select("main .view-lessons-in-series a[rel=next]").firstOrNull()
        val next = nextLink?.let {
            val target = official(it.absUrl("href")) ?: invalid("pagination origin")
            if (target.rawPath.removePrefix("/").removePrefix("index.php/").removeSuffix("/") != id ||
                target.rawQuery != "page=${index + 1}" || target.rawFragment != null) invalid("pagination target")
            index + 1
        }
        return Series(doc.heading(), tracks, next)
    }

    fun recording(id: String, d: Downloader): Recording {
        val doc = html(url(id), d)
        val stream = doc.select("main article audio source[src], main article audio[src]").firstNotNullOfOrNull { audio(it.absUrl("src")) }
            ?: throw ContentNotAvailableException("لا يوجد تسجيل صوتي متاح لهذه المادة")
        return Recording(doc.heading(), stream, doc.entries("main .breadcrumb a[href]", "series/").lastOrNull()
            ?: doc.entries("main .views-field-field-section-series a[href]", "series/").firstOrNull())
    }
}

internal fun offset(owner: String, cursor: Page?): Int {
    if (cursor == null) return 0
    val prefix = "$owner#page="
    return cursor.url?.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.toIntOrNull()?.takeIf { it in 1..99999 }
        ?: invalid("continuation")
}
