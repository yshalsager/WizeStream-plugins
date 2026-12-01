/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import java.net.HttpCookie
import com.grack.nanojson.JsonParser
import com.grack.nanojson.JsonParserException
import org.jsoup.Jsoup
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ParsingException

/** Anonymous public form sessions, owned by this service/profile, never persisted. */
internal class TilawatApi(private val transport: TilawatTransport, private val clock: () -> Long = System::currentTimeMillis) {
    private class Session {
        var token = ""
        val cookies = mutableMapOf<String, HttpCookie>()
    }
    private data class Cached(val time: Long, val page: TilawatPage)
    private val sessions = mutableMapOf<String, Session>()
    private val cache = LinkedHashMap<String, Cached>(16, 0.75f, true)
    private var retryAt = 0L
    private class Expired : Exception()

    private fun applicable(cookie: HttpCookie, path: String) = !cookie.hasExpired() && cookie.value.isNotEmpty() &&
        (cookie.path == "/" || path == cookie.path || path.startsWith(cookie.path.trimEnd('/') + "/"))
    private fun hasSession(session: Session, path: String) = session.cookies["lase"]?.let { applicable(it, path) } == true
    private fun request(session: Session, path: String, form: Map<String, String>? = null): Response {
        check(path == "/search" || path == "/change-mosque" || TilawatUrls.publicRef(path) != null)
        if (clock() < retryAt) throw ExtractionException("Tilawat rate limit; retry later")
        val cookie = session.cookies.values.filter { applicable(it, path) }
            .joinToString("; ") { "${it.name}=${it.value}" }
        val headers = mutableMapOf("Accept" to listOf("text/html,application/json"), "Cookie" to listOf(cookie))
        val builder = Request.newBuilder().url(TilawatUrls.BASE + path).followRedirects(false)
        if (form == null) builder.httpMethod("GET") else {
            headers["Content-Type"] = listOf("application/x-www-form-urlencoded; charset=UTF-8")
            headers["X-CSRF-TOKEN"] = listOf(session.token)
            headers["Origin"] = listOf(TilawatUrls.BASE)
            headers["Referer"] = listOf(TilawatUrls.BASE + "/search")
            val body = (form + ("_token" to session.token)).entries.joinToString("&") { "${TilawatUrls.encode(it.key)}=${TilawatUrls.encode(it.value)}" }
            builder.httpMethod("POST").dataToSend(body.toByteArray(Charsets.UTF_8))
        }
        val response = transport.execute(builder.headers(headers).build())
        if (response.responseCode() == 419) throw Expired()
        if (response.responseCode() == 429) {
            retryAt = clock() + (response.getHeader("Retry-After")?.toLongOrNull()?.coerceIn(1, 3600) ?: 60) * 1000
            throw ExtractionException("Tilawat rate limit; retry later")
        }
        if (response.responseCode() !in 200..299) throw ExtractionException("Tilawat HTTP ${response.responseCode()}; retry later")
        if (response.latestUrl() != TilawatUrls.BASE + path) throw ExtractionException("Unexpected Tilawat redirect")
        if (response.responseBody().length > 4_000_000) throw ParsingException("Tilawat page is too large")
        response.responseHeaders().filterKeys { it.equals("Set-Cookie", true) }.values.flatten().forEach { header ->
            val cookies = try { HttpCookie.parse(header) } catch (_: IllegalArgumentException) { throw ParsingException("Invalid Tilawat session cookie") }
            cookies.filter { it.name in setOf("lase", "XSRF-TOKEN") && (it.domain == null || it.domain.trimStart('.').equals("tilawatalharamain.com", true)) &&
                !it.value.contains('\r') && !it.value.contains('\n') }.forEach { cookie ->
                if (cookie.path.isNullOrEmpty()) cookie.path = "/"
                if (cookie.hasExpired()) session.cookies.remove(cookie.name) else session.cookies[cookie.name] = cookie
            }
        }
        return response
    }
    private fun token(html: String): String? = Jsoup.parse(html).selectFirst("input[name=_token]")?.attr("value")?.takeIf {
        Regex("[A-Za-z0-9_-]{1,512}").matches(it)
    }
    private fun selectMosque(session: Session, mosque: String, path: String) {
        try {
            val response = request(session, "/change-mosque", mapOf("mosque" to mosque))
            val selected = try { JsonParser.`object`().from(response.responseBody())["status"] == true }
            catch (_: JsonParserException) { throw ParsingException("Invalid Tilawat mosque selection response") }
            if (!selected) throw ExtractionException("Tilawat mosque selection failed; retry later")
            if (!hasSession(session, path)) throw ParsingException("Missing live Tilawat public session cookie")
        } catch (error: Exception) {
            sessions.remove(mosque)
            throw error
        }
    }
    @Synchronized fun page(ref: TilawatUrls.Ref, query: String? = null, fresh: Boolean = false): TilawatPage {
        TilawatUrls.requireRef(ref.url)
        if (query != null && (query.isBlank() || query.length > 500)) throw ParsingException("Tilawat search requires 1–500 characters")
        val key = "${ref.mosque}:${ref.path}:${query.orEmpty()}"
        if (!fresh) cache[key]?.takeIf { clock() - it.time in 0..299_999 }?.let { return it.page }
        val path = if (query != null) "/search" else if (ref.type == "feed") "/" else ref.path
        repeat(2) { attempt ->
            try {
                sessions[ref.mosque]?.let { if (!hasSession(it, path)) sessions.remove(ref.mosque) }
                var created = false
                val session = sessions.getOrPut(ref.mosque) {
                    Session().also {
                        val bootstrap = request(it, "/search")
                        it.token = token(bootstrap.responseBody()) ?: throw ParsingException("Missing Tilawat public form token")
                        if (!hasSession(it, "/change-mosque")) throw ParsingException("Missing live Tilawat public session cookie")
                        selectMosque(it, ref.mosque, path)
                        created = true
                    }
                }
                // A live local cookie does not prove that the server still remembers this mosque.
                if (query == null && !created) selectMosque(session, ref.mosque, path)
                val response = request(session, path, query?.let { mapOf("search" to it, "_method" to "POST") })
                val html = response.responseBody()
                token(html)?.let { session.token = it }
                val parsed = TilawatHtml.parse(html, if (query == null) ref else ref.copy(path = "/search", type = "site"))
                cache[key] = Cached(clock(), parsed)
                while (cache.size > 16) cache.remove(cache.keys.first())
                return parsed
            } catch (_: Expired) {
                sessions.remove(ref.mosque)
                if (attempt == 1) throw ExtractionException("Tilawat public session expired; refresh and retry")
            }
        }
        throw ExtractionException("Tilawat public session unavailable; retry later")
    }
}
