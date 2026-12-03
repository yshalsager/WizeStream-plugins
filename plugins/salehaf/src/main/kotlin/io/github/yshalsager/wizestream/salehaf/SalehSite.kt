/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.salehaf

import java.io.ByteArrayOutputStream
import java.net.URI
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import org.jsoup.Jsoup
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal const val BASE = "https://saleh.af.org.sa"
internal const val NAME = "صالح آل الشيخ"
internal val sections = linkedMapOf("mohadrat" to "المحاضرات", "khotab" to "الخطب", "ftawa" to "الفتاوى الصوتية")
internal fun sectionUrl(section: String) = "$BASE/ar/${section.takeIf { it in sections } ?: invalid("section")}"
internal fun invalid(what: String): Nothing = throw ParsingException("Invalid Saleh Al Sheikh $what")
private val marks = Regex("[\\p{M}ـ]")
internal fun normalize(text: String) = marks.replace(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD), "")

internal fun audioUrl(raw: String): String? {
    val uri = runCatching { URI(raw.trim().replace(" ", "%20")) }.getOrNull() ?: return null
    val path = uri.path ?: return null
    return uri.takeIf {
        it.scheme == "https" && it.rawAuthority == "saleh.af.org.sa" && it.rawFragment == null &&
            path.startsWith("/sites/default/files/") && path.endsWith(".mp3", true) &&
            path.split('/').none { segment -> segment == "." || segment == ".." } && '\\' !in path && path.none(Char::isISOControl)
    }?.toASCIIString()
}

internal data class Audio(val url: String, val title: String, val section: String)
internal data class AudioPage(val tracks: List<Audio>, val next: Int?)

internal fun parsePage(html: String, section: String, page: Int): AudioPage {
    val url = sectionUrl(section)
    val doc = Jsoup.parse(html, url)
    val view = doc.selectFirst(".views-element-container:has(.audioplayer-tobe), .views-element-container:has(.pager)")
        ?: throw ParsingException("Saleh Al Sheikh audio listing not found")
    val tracks = view.select(".audioplayer-tobe[data-source][data-videotitle]").mapNotNull { player ->
        val raw = player.attr("data-source").trim()
        val media = when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith('/') -> BASE + raw
            raw.startsWith("http://saleh.af.org.sa/") -> "https" + raw.removePrefix("http")
            else -> raw
        }
        val source = audioUrl(media) ?: return@mapNotNull null
        val title = player.attr("data-videotitle").trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
        Audio(source, title, section)
    }.distinctBy { it.url }
    val next = view.selectFirst("a[rel=next]")?.let { link ->
        val uri = runCatching { URI(link.absUrl("href")) }.getOrNull()
        if (uri == null || uri.scheme != "https" || uri.rawAuthority != "saleh.af.org.sa" ||
            uri.rawPath != "/ar/$section" || uri.rawQuery != "page=${page + 1}" || uri.rawFragment != null) invalid("next page")
        page + 1
    }
    return AudioPage(tracks, next)
}

internal class SalehSite {
    private val cache = LinkedHashMap<Pair<String, Int>, Pair<Long, AudioPage>>()

    fun cachedAudio(url: String): Audio? = synchronized(cache) {
        cache.values.asSequence().flatMap { it.second.tracks.asSequence() }.firstOrNull { it.url == url }
    }

    fun page(section: String, index: Int, downloader: Downloader): AudioPage {
        val key = section to index
        synchronized(cache) { cache[key]?.let { (at, page) -> if (System.nanoTime() - at < TimeUnit.HOURS.toNanos(1)) return page } }
        val url = sectionUrl(section) + if (index == 0) "" else "?page=$index"
        val html = downloader.getStreaming(url, mapOf("Accept" to listOf("text/html")), null, 10000).use { response ->
            if (response.responseCode() != 200) throw ParsingException("Saleh Al Sheikh returned HTTP ${response.responseCode()}")
            val output = ByteArrayOutputStream()
            val body = response.body()
            val buffer = ByteArray(8192)
            while (true) {
                val count = body.read(buffer)
                if (count < 0) break
                if (output.size() + count > 2 * 1024 * 1024) invalid("oversized metadata")
                output.write(buffer, 0, count)
            }
            output.toString("UTF-8")
        }
        val page = parsePage(html, section, index)
        synchronized(cache) {
            if (cache.size >= 24) cache.remove(cache.keys.first())
            cache[key] = System.nanoTime() to page
        }
        return page
    }

    fun catalog(selected: String?, downloader: Downloader): List<Audio> = (selected?.let(::listOf) ?: sections.keys).flatMap { section ->
        val tracks = mutableListOf<Audio>()
        var index = 0
        // shortcut: the live sections have at most five pages; revisit the bound if the archive grows.
        repeat(8) {
            val current = page(section, index, downloader)
            tracks += current.tracks
            index = current.next ?: return@flatMap tracks
        }
        throw ParsingException("Saleh Al Sheikh search exceeded its per-section page limit")
    }.distinctBy { it.url }
}
