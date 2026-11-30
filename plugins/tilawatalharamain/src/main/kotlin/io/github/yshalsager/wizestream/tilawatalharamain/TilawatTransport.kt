/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.CookieHandler
import java.net.URI
import java.net.URL
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.X509TrustManager
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response

internal fun interface TilawatTransport {
    fun execute(request: Request): Response
}

/** Fixed-origin site forms only. Media and YouTube stay on their native host transports. */
internal class TilawatHttpsTransport(
    trust: X509TrustManager = TilawatTls.platformTrust(),
    private val open: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection }
) : TilawatTransport {
    private val tls = TilawatTls.context(trust)
    override fun execute(request: Request): Response {
        val uri = TilawatUrls.uri(request.url()) ?: throw IOException("Invalid Tilawat site URL")
        val path = uri.path
        if (uri.isOpaque || uri.scheme != "https" || uri.host != TilawatTls.HOST || uri.userInfo != null || uri.fragment != null || uri.rawQuery != null ||
            uri.rawAuthority !in setOf(TilawatTls.HOST, "${TilawatTls.HOST}:443") || uri.rawPath != path ||
            !(path in setOf("/search", "/change-mosque") || path != null && TilawatUrls.publicRef(path)?.path == path) ||
            request.httpMethod() !in setOf("GET", "POST") || request.httpMethod() == "POST" && path !in setOf("/search", "/change-mosque")) throw IOException("Unsupported Tilawat site request")
        // URLConnection has no per-connection cookie handler; fail closed rather than borrow global cookies.
        if (CookieHandler.getDefault() != null) throw IOException("Tilawat cannot isolate cookies with a global CookieHandler installed")
        val connection = open(URI("https", null, TilawatTls.HOST, 443, path, null, null).toURL())
        val started = System.nanoTime()
        try {
            if (CookieHandler.getDefault() != null) throw IOException("Tilawat global CookieHandler changed")
            connection.sslSocketFactory = tls.socketFactory
            connection.hostnameVerifier = javax.net.ssl.HostnameVerifier { host, session ->
                try { host == TilawatTls.HOST && TilawatTls.exactApexSan((session.peerCertificates.firstOrNull() as? X509Certificate)?.subjectAlternativeNames) }
                catch (_: CertificateException) { false } catch (_: SSLPeerUnverifiedException) { false }
            }
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.allowUserInteraction = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.requestMethod = request.httpMethod()
            connection.setRequestProperty("User-Agent", "WizeStream-plugins/0.1.0 (+https://github.com/yshalsager/WizeStream-plugins)")
            connection.setRequestProperty("Accept-Encoding", "identity")
            request.headers().forEach { (name, values) -> values.forEach { connection.addRequestProperty(name, it) } }
            val body = request.dataToSend()
            if (body != null) {
                if (body.size > 16_384 || request.httpMethod() != "POST") throw IOException("Invalid Tilawat form size")
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            if (code in 300..399) throw IOException("Tilawat redirects are not allowed")
            if (connection.contentLengthLong > MAX_BODY) throw IOException("Tilawat response is too large")
            val headers = connection.headerFields.filterKeys { it != null }
            if (headers.size > 128 || headers.entries.sumOf { (key, values) -> key.length + values.sumOf { it.length } } > 65_536) throw IOException("Tilawat response headers are too large")
            val output = ByteArrayOutputStream()
            (if (code >= 400) connection.errorStream else connection.inputStream)?.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    if (System.nanoTime() - started > 45_000_000_000L) throw IOException("Tilawat response timed out")
                    val size = input.read(buffer)
                    if (size == -1) break
                    if (output.size() + size > MAX_BODY) throw IOException("Tilawat response is too large")
                    output.write(buffer, 0, size)
                }
            }
            val bytes = output.toByteArray()
            return Response(code, "HTTP", headers, String(bytes, Charsets.UTF_8), bytes, request.url())
        } finally { connection.disconnect() }
    }
    companion object { const val MAX_BODY = 4_000_000 }
}
