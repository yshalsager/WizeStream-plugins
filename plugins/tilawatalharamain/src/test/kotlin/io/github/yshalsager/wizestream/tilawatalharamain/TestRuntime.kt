/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import java.net.URI
import java.net.URLDecoder
import org.schabi.newpipe.extractor.downloader.CancellableCall
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.plugin.PluginPreferences

internal class MemoryPreferences : PluginPreferences {
    private val values = mutableMapOf<String, String>()
    override fun getString(key: String) = values[key]
    override fun getBoolean(key: String) = values[key]?.toBoolean() ?: false
    override fun putString(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
    override fun putBoolean(key: String, value: Boolean) { values[key] = value.toString() }
    override fun addChangeListener(listener: PluginPreferences.ChangeListener) = Unit
}
internal fun fixture(name: String) = MemoryPreferences::class.java.getResource("/fixtures/$name.html")!!.readText()
internal class FixtureDownloader : Downloader(), TilawatTransport {
    val requests = mutableListOf<Request>()
    val selected = mutableMapOf<String, String>()
    var sessions = 0
    var status = 200
    var expireOnce = false
    var expireAlways = false
    var expireSelectionOnce = false
    var overrideBody: String? = null
    var manyTracks = false
    var changeList = false
    var malformedBootstrap = false
    var responseCookies: List<String> = emptyList()
    var latestUrl: String? = null
    var selectionStatus = true
    var bootstrapCookies = true
    var defaultMosqueGets = 0
    var lastSearch = ""
    override fun execute(request: Request): Response {
        requests += request
        check(!request.followRedirects())
        val uri = URI(request.url())
        check(uri.scheme == "https" && uri.rawAuthority == "tilawatalharamain.com" && uri.rawQuery == null)
        val cookie = request.headers()["Cookie"]!!.single()
        fun respond(body: String, code: Int = status, headers: Map<String, List<String>> = emptyMap()) =
            Response(code, "Fixture", headers + (if (code == 429) mapOf("Retry-After" to listOf("2")) else emptyMap()), body, body.toByteArray(), latestUrl ?: request.url())
        if (uri.path == "/search" && request.httpMethod() == "GET") {
            check(cookie.isEmpty())
            sessions++
            val token = "fixtureToken$sessions"
            return respond(if (malformedBootstrap) "<title>Missing form</title>" else "<title>Public search</title><input type=hidden name=_token value=$token>", headers = mapOf("sEt-CoOkIe" to listOf(
                "lase=fixture$sessions; Path=/; Secure; HttpOnly; Max-Age=${if (bootstrapCookies) 3600 else 0}", "XSRF-TOKEN=$token; Path=/; Secure", "ignored=notUsed; Path=/", "lase=foreign; Domain=evil.invalid; Path=/")))
        }
        val session = Regex("(?:^|; )lase=(fixture[0-9]+)(?:;|$)").find(cookie)?.groupValues?.get(1)
        if (session == null && request.httpMethod() == "GET") {
            defaultMosqueGets++
            return respond(fixture("quran"))
        }
        check(session != null) { "Missing public session" }
        check(!cookie.contains("ignored=") && !cookie.contains("foreign"))
        if (request.httpMethod() == "POST") {
            val form = String(request.dataToSend()!!, Charsets.UTF_8).split('&').associate {
                val parts = it.split('=', limit = 2)
                URLDecoder.decode(parts[0], "UTF-8") to URLDecoder.decode(parts[1], "UTF-8")
            }
            check(form["_token"] == "fixtureToken${session.removePrefix("fixture")}")
            check(request.headers()["X-CSRF-TOKEN"]!!.single() == form["_token"])
            if (uri.path == "/change-mosque") {
                if (expireSelectionOnce) { expireSelectionOnce = false; return respond("Expired", 419) }
                check(form["mosque"] in TilawatUrls.mosques)
                selected[session] = form["mosque"]!!
                return respond("{\"status\":$selectionStatus}")
            }
            check(uri.path == "/search" && form["_method"] == "POST" && form["search"]!!.isNotBlank())
            lastSearch = form["search"]!!
            if (expireAlways || expireOnce) { expireOnce = false; return respond("Expired", 419) }
        } else check(request.httpMethod() == "GET")
        if (request.httpMethod() == "GET" && selected[session] == null) {
            defaultMosqueGets++
            return respond(fixture("quran"))
        }
        check(selected[session] != null)
        val body = overrideBody ?: when (uri.path) {
            "/" -> fixture("home")
            "/search" -> if (manyTracks) "<title>البحث</title><h2 class='title'>البحث</h2><ul>" + (1..50).joinToString("") {
                "<li class='list-group-item'><a href='/quran/$it'>Fixture search $it</a><br><span class='text-muted'>Fixture reciter</span></li>"
            } + "</ul>" else fixture("search")
            "/quran" -> if (selected[session] == "makkah") fixture("quran") else fixture("quran").replace("/c/67", "/c/73").replace("/c/68", "/c/74")
            "/quran/c/67", "/quran/c/68" -> fixture("parent")
            "/quran/c/61" -> if (manyTracks) fixture("leaf").substringBefore("<ul>") + "<ul>" + (1..if (changeList) 49 else 50).joinToString("") {
                "<li class='item media'><a href='/quran/$it'><h6>Fixture track $it<br><span class='text-muted'>Fixture reciter</span></h6></a></li>"
            } + "</ul>" else fixture("leaf")
            "/quran/c/52" -> fixture("badr")
            "/quran/4517", "/quran/5206" -> fixture("badr-detail")
            "/quran/1" -> fixture("detail")
            "/prayers/37322" -> fixture("latest")
            "/prayers/19164" -> fixture("top4top")
            else -> fixture("empty")
        }
        return respond(body, headers = if (responseCookies.isNotEmpty()) mapOf("Set-Cookie" to responseCookies) else emptyMap())
    }
    override fun executeAsync(request: Request, callback: AsyncCallback): CancellableCall = error("Unused")
}
