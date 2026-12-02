/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranicaudio

import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException
import org.schabi.newpipe.extractor.stream.StreamInfoItem

internal fun QuranicAudioService.recordingPage(owner: String, qaris: List<Qari>, cursor: Page?, d: Downloader,
    surahs: List<Int> = (1..114).toList(), legacySurahs: List<Int> = listOf(1)): InfoItemsPage<StreamInfoItem> {
    var index = 0
    var start = 1
    if (cursor != null) {
        val value = cursor.url.orEmpty()
        if (value.startsWith("$owner#offset=")) {
            // Old samplers counted candidate slots, including unavailable files, not emitted recordings.
            val offset = value.removePrefix("$owner#offset=").toIntOrNull()?.takeIf { it > 0 && it.toLong() <= qaris.size.toLong() * legacySurahs.size }
                ?: throw ParsingException("Invalid QuranicAudio legacy continuation")
            index = offset / legacySurahs.size
            start = legacySurahs[offset % legacySurahs.size]
        } else {
            if (!value.startsWith("$owner#track=")) throw ParsingException("Invalid QuranicAudio continuation owner")
            val parts = value.removePrefix("$owner#track=")
            val match = Regex("([1-9][0-9]*)/([1-9][0-9]{0,2})").matchEntire(parts) ?: throw ParsingException("Invalid QuranicAudio track cursor")
            val id = match.groupValues[1].toIntOrNull() ?: throw ParsingException("Invalid QuranicAudio reciter cursor")
            start = match.groupValues[2].toInt().takeIf { it in 1..114 } ?: throw ParsingException("Invalid QuranicAudio surah cursor")
            index = qaris.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: throw ParsingException("QuranicAudio catalog changed; reopen the list")
        }
    }
    fun next(): Page? = qaris.getOrNull(index)?.let { Page("$owner#track=${it.id}/$start") }
    val output = mutableListOf<StreamInfoItem>()
    // shortcut: inspect at most five reciter manifests per raw page; narrow sparse searches rather than crawling the catalog.
    repeat(5) {
        val qari = qaris.getOrNull(index) ?: return InfoItemsPage(output, null, emptyList())
        val files = files.load(qari, d) ?: throw ExtractionException("QuranicAudio track list unavailable; please try again")
        val available = files.keys.filter { it >= start && it in surahs }
        for ((position, surah) in available.withIndex()) {
            output += trackItem(this, qari, surah, files)!!
            if (output.size == 24) {
                if (position + 1 < available.size) start = available[position + 1] else { index++; start = 1 }
                return InfoItemsPage(output, next(), emptyList())
            }
        }
        index++; start = 1
    }
    if (output.isNotEmpty() || index == qaris.size) return InfoItemsPage(output, next(), emptyList())
    throw ExtractionException("تعذر العثور على تلاوات ضمن حد التصفح؛ يرجى اختيار قارئ أو قسم أصغر")
}
