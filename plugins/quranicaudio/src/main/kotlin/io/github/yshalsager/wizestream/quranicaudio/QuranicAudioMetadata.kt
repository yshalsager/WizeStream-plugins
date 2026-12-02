/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.quranicaudio

import java.io.ByteArrayOutputStream
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ParsingException

internal fun readMetadata(url: String, d: Downloader): String = d.getStreaming(url, mapOf("Accept" to listOf("application/json")), null, 30000).use { response ->
    if (response.responseCode() !in 200..299) throw ParsingException("QuranicAudio metadata returned HTTP ${response.responseCode()}")
    val limit = 2 * 1024 * 1024
    val length = response.getHeader("Content-Length")?.toLongOrNull()
    if (length != null && length > limit) throw ParsingException("QuranicAudio metadata is too large")
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = response.body().read(buffer, 0, minOf(buffer.size, limit - output.size() + 1))
        if (count < 0) break
        if (output.size() + count > limit) throw ParsingException("QuranicAudio metadata is too large")
        output.write(buffer, 0, count)
    }
    output.toString("UTF-8")
}
