/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.drosq8

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLEncoder
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal const val BASE = "https://www.drosq8.com"
internal const val NAME = "دروس الكويت"
internal const val AUDIO_ROOT = "218"
internal const val FEATURED = "221"
internal const val SEARCH = "$BASE/cat/search"
private val number = Regex("[1-9][0-9]{0,8}")
private val category = Regex("/cat/(?:id/)?([1-9][0-9]{0,8})/?")
private val lesson = Regex("/play/(?:id/)?([1-9][0-9]{0,8})/?")
private val paging = Regex("/cat/([1-9][0-9]{0,8})/([1-9][0-9]{0,5})/?")

private fun official(url: String): URI? = runCatching { URI(url) }.getOrNull()?.takeIf {
    it.scheme == "https" && it.rawAuthority in setOf("www.drosq8.com", "drosq8.com")
}
internal fun categoryId(url: String): String? = official(url)?.let {
    if (it.rawQuery != null || it.rawFragment != null) null
    else if (it.rawPath in listOf("", "/")) AUDIO_ROOT else category.matchEntire(it.rawPath)?.groupValues?.get(1)
}
internal fun lessonId(url: String): String? = official(url)?.let { lesson.matchEntire(it.rawPath)?.groupValues?.get(1) }
internal fun categoryUrl(id: String) = "$BASE/cat/${id.takeIf(number::matches) ?: invalid("category ID")}"
internal fun lessonUrl(id: String) = "$BASE/play/${id.takeIf(number::matches) ?: invalid("lesson ID")}"
internal fun mediaUrl(url: String): String? = official(url)?.takeIf {
    it.rawPath.startsWith("/upload/") && it.rawPath.endsWith(".mp3", true) && it.rawFragment == null
}?.toASCIIString()
internal fun invalid(what: String): Nothing = throw ParsingException("Invalid DrosQ8 $what")
internal fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

internal data class Entry(val id: String, val title: String)
internal data class CategoryPage(val title: String, val tracks: List<Entry>, val folders: List<Entry>, val next: Int?)
internal data class Recording(val title: String, val audio: String, val parent: Entry?, val description: String)

internal object DrosQ8Site {
    private const val LIMIT = 2 * 1024 * 1024
    private val headers = mapOf("Accept" to listOf("text/html,application/xhtml+xml"))

    private fun html(url: String, downloader: Downloader, form: ByteArray? = null): Document =
        (if (form == null) downloader.getStreaming(url, headers, null, 30000)
        else downloader.postStreaming(url, headers + ("Content-Type" to listOf("application/x-www-form-urlencoded")), form, null)).use { response ->
            if (response.responseCode() !in 200..299) throw ParsingException("DrosQ8 returned HTTP ${response.responseCode()}")
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            val body = response.body()
            while (true) {
                val count = body.read(buffer, 0, minOf(buffer.size, LIMIT - bytes.size() + 1))
                if (count < 0) break
                if (bytes.size() + count > LIMIT) invalid("oversized response")
                bytes.write(buffer, 0, count)
            }
            Jsoup.parse(bytes.toString("UTF-8"), url)
        }

    private fun Document.titleText() = selectFirst("meta[property=og:title]")?.attr("content").orEmpty().trim().removeSuffix(" - $NAME").trim()
    private fun Document.entries(selector: String, id: (String) -> String?) = select(selector).mapNotNull { link ->
        val key = id(link.absUrl("href")) ?: return@mapNotNull null
        link.text().takeIf(String::isNotBlank)?.let { Entry(key, it) }
    }.distinctBy { it.id }

    private fun parse(doc: Document, id: String?, page: Int): CategoryPage {
        val main = ".col-md-9 > .container-block"
        val title = doc.titleText().takeIf(String::isNotBlank) ?: invalid("page title")
        val tracks = doc.entries("$main li.list-group-item:has(.fa-volume-up) h4.hedh4 a[href]", ::lessonId)
        val folders = doc.entries("$main h4.pull-right a[href]", ::categoryId).filter { it.id != id && it.id != AUDIO_ROOT }
        val next = if (id == null) null else doc.select(".col-md-9 ul.pagination a[href]").firstNotNullOfOrNull { link ->
            val uri = official(link.absUrl("href")) ?: return@firstNotNullOfOrNull null
            val match = paging.matchEntire(uri.rawPath) ?: return@firstNotNullOfOrNull null
            match.groupValues[2].toInt().takeIf { uri.rawQuery == null && uri.rawFragment == null && match.groupValues[1] == id && it == page + 1 }
        }
        return CategoryPage(title, tracks, folders, next)
    }

    fun category(id: String, page: Int, downloader: Downloader) = parse(
        html(categoryUrl(id) + if (page == 1) "" else "/$page/", downloader), id, page)

    fun search(query: String, downloader: Downloader): CategoryPage {
        if (query.length > 200) invalid("search query")
        return parse(html(SEARCH, downloader, "search=${encode(query)}&action=${encode("ابحث")}".toByteArray(Charsets.UTF_8)), null, 1)
    }

    fun recording(id: String, downloader: Downloader): Recording {
        val doc = html(lessonUrl(id), downloader)
        val audio = doc.select(".col-md-9 audio source[src], .col-md-9 audio[src]").firstNotNullOfOrNull { mediaUrl(it.absUrl("src")) }
            ?: throw org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException("لا يوجد تسجيل صوتي مدعوم")
        val title = doc.titleText().takeIf(String::isNotBlank) ?: invalid("recording title")
        val parent = doc.entries(".col-md-9 .breadcrumb a[href]", ::categoryId).lastOrNull { it.id != AUDIO_ROOT }
        val description = doc.selectFirst("meta[name=description]")?.attr("content").orEmpty().trim().takeUnless { it == "موقع $NAME" }.orEmpty()
        return Recording(title, audio, parent, description)
    }
}

internal fun pageNumber(owner: String, cursor: Page?): Int {
    if (cursor == null) return 1
    val prefix = "$owner#page="
    return cursor.url?.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.toIntOrNull()?.takeIf { it in 2..999999 }
        ?: invalid("continuation")
}
