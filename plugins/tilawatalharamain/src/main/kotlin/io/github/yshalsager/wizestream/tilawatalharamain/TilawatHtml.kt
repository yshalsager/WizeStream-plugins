/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal data class TilawatRow(val path: String, val name: String, val author: String = "", val image: String = TilawatUrls.ICON, val count: Long = -1)
internal data class TilawatPage(
    val name: String, val tracks: List<TilawatRow>, val categories: List<TilawatRow>,
    val audio: String? = null, val youtube: String? = null, val parent: TilawatRow? = null, val description: String = ""
)
internal object TilawatHtml {
    private fun title(element: Element?): String = element?.clone()?.apply { select("small").remove() }?.text().orEmpty().trim()
    fun parse(html: String, ref: TilawatUrls.Ref): TilawatPage {
        val doc = Jsoup.parse(html)
        if (doc.title().isBlank() || ref.path != "/" && ref.type != "feed" && doc.selectFirst("h2.title") == null) throw ParsingException("Unrecognized Tilawat page; refresh and retry")
        val scope = if (ref.type == "feed") doc.selectFirst("#tab-${ref.path.removePrefix("/")}")
            ?: throw ParsingException("Missing Tilawat home feed") else doc
        val tracks = scope.select("li.item.media, li.list-group-item").mapNotNull { item ->
            val a = item.select("a[href]").firstOrNull { TilawatUrls.publicRef(it.attr("href"))?.kind == "recording" } ?: return@mapNotNull null
            val path = TilawatUrls.publicRef(a.attr("href"))!!.path
            val heading = item.selectFirst("h6")
            val name = if (heading == null) a.text().trim() else heading.childNodes().takeWhile { it !is Element || it.tagName() != "br" }.joinToString("") { it.outerHtml() }.let { Jsoup.parseBodyFragment(it).text() }
            if (name.isBlank()) return@mapNotNull null
            TilawatRow(path, name, item.selectFirst("span.text-muted")?.text()?.takeUnless { it == "..." }.orEmpty(),
                TilawatUrls.image(item.selectFirst("img[src]")?.attr("src").orEmpty()))
        }.distinctBy { it.path }
        val categories = doc.select("#categories .item > a[href]").mapNotNull { a ->
            val child = TilawatUrls.publicRef(a.attr("href"))?.takeIf { it.kind == "channel" && it.path.contains("/c/") } ?: return@mapNotNull null
            val name = title(a)
            if (name.isBlank()) return@mapNotNull null
            val count = Regex("\\(([0-9]+)\\)").find(a.selectFirst("small")?.text().orEmpty())?.groupValues?.get(1)?.toLongOrNull() ?: -1
            TilawatRow(child.path, name, count = count)
        }.distinctBy { it.path }
        val parent = doc.select(".breadcrumb a[href]").mapNotNull { a ->
            TilawatUrls.publicRef(a.attr("href"))?.takeIf { it.kind == "channel" && it.path.contains("/c/") && it.path != ref.path }?.let { TilawatRow(it.path, a.text()) }
        }.lastOrNull()
        val audio = doc.select("audio source[src]").firstNotNullOfOrNull { TilawatUrls.audio(it.attr("src"), it.attr("type")) }
        val youtube = doc.select("iframe[src], a[href]").firstNotNullOfOrNull { TilawatUrls.youtube(it.attr(if (it.tagName() == "iframe") "src" else "href")) }
        val name = title(doc.selectFirst("h2.title")).ifBlank { "Tilawat Al Haramain" }
        return TilawatPage(name, tracks, categories, audio, youtube, parent, doc.selectFirst("meta[name=description]")?.attr("content").orEmpty())
    }
}
