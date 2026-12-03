/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.alukah

import java.net.URI
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal const val BASE = "https://www.alukah.net"
internal const val NAME = "الألوكة"
internal const val FEATURED = "0/15670"
internal const val FEATURED_NAME = "برامج من أحكام القرآن"
internal val categories = linkedMapOf("5002" to "فقه", "5040" to "منوع", "5054" to "المناهج الدراسية", "5096" to "المكتبة العامة")
private val bookPath = Regex("/audio_books/([0-9]{1,9}/[1-9][0-9]{0,9})(?:/[^/]*)?/?")
private val source = Regex("""\bupdateSource\(\s*["']([^"']+)["']\s*\)""")

internal fun uri(raw: String) = runCatching { URI(raw) }.getOrNull()
internal fun bookId(raw: String): String? = uri(raw)?.takeIf {
    it.scheme == "https" && it.rawAuthority in listOf("www.alukah.net", "alukah.net") && it.rawQuery == null && it.rawFragment == null
}?.rawPath?.let { bookPath.matchEntire(it)?.groupValues?.get(1) }
internal fun bookUrl(id: String) = "$BASE/audio_books/$id/".also { if (bookId(it) != id) invalid("book ID") }
internal fun categoryUrl(id: String) = "$BASE/audio_books/$id/".also { if (id !in categories) invalid("category") }
internal fun invalid(what: String): Nothing = throw ParsingException("Invalid Alukah $what")
internal data class Track(val id: String, val title: String, val media: String)
internal data class Book(val title: String, val tracks: List<Track>)
internal data class Listing(val books: List<Pair<String, String>>, val next: Int?)

internal fun parseBook(doc: Document): Book {
    val title = doc.select("meta[property=og:title]").firstOrNull()?.attr("content").orEmpty().trim().ifEmpty { invalid("book title") }
    val tracks = doc.select("tr.table-row, tr.table-alt").mapNotNull { row ->
        val file = row.select("a[href]").firstNotNullOfOrNull { link ->
            uri(link.absUrl("href"))?.takeIf { it.scheme == "https" && it.rawAuthority == "www.alukah.net" && it.path == "/Content/Download.aspx" }
                ?.rawQuery?.split('&')?.firstNotNullOfOrNull { Regex("FileID=([1-9][0-9]{0,9})", RegexOption.IGNORE_CASE).matchEntire(it)?.groupValues?.get(1) }
        } ?: return@mapNotNull null
        val raw = row.select("[onclick]").firstNotNullOfOrNull { source.find(it.attr("onclick"))?.groupValues?.get(1) }
            ?: return@mapNotNull null
        val media = uri(raw.replace(" ", "%20"))?.takeIf {
            it.scheme in listOf("http", "https") && it.rawAuthority == "dl.alukah.net" && it.rawFragment == null &&
                it.path.orEmpty().endsWith(".mp3", true) && it.path.orEmpty().split('/').none { part -> part == "." || part == ".." }
        } ?: return@mapNotNull null
        val name = row.select("td").firstOrNull()?.text().orEmpty().ifEmpty { return@mapNotNull null }
        Track(file, name, media.toASCIIString().replaceFirst("http:", "https:"))
    }.distinctBy { it.id }
    if (tracks.isEmpty()) invalid("book audio listing")
    return Book(title, tracks)
}

internal fun parseListing(doc: Document, id: String, page: Int): Listing {
    val books = doc.select("a[id$=_lnkContent][href]").mapNotNull { link ->
        val key = bookId(link.absUrl("href"))?.takeIf { it.substringBefore('/') == id } ?: return@mapNotNull null
        link.text().ifBlank { link.attr("title").trim() }.takeIf(String::isNotBlank)?.let { key to it }
    }.distinctBy { it.first }
    if (books.isEmpty()) invalid("category listing")
    val next = page + 1
    return Listing(books, next.takeIf { doc.select("a[href]").any { a -> a.absUrl("href") == "${categoryUrl(id)}Page/$next/" } })
}

internal fun html(url: String, d: Downloader): Document = d.getStreaming(url, mapOf("Accept" to listOf("text/html")), null, 15000).use { r ->
    val code = r.responseCode()
    if (code != 200) throw ParsingException("Alukah metadata returned HTTP $code")
    val body = r.body()
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = body.read(buffer)
        if (count < 0) break
        if (out.size() + count > 2 * 1024 * 1024) invalid("oversized metadata")
        out.write(buffer, 0, count)
    }
    Jsoup.parse(out.toString("UTF-8"), url)
}
