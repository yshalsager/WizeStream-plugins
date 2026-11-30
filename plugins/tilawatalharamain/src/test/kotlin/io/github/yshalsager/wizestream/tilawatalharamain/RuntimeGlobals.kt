/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import java.net.Authenticator
import java.net.CookieHandler
import java.net.ProxySelector
import javax.net.ssl.HttpsURLConnection
import org.schabi.newpipe.extractor.NewPipe

/** Tests touching process-wide networking run serially and restore even NewPipe's poisoned TLS defaults. */
internal class RuntimeGlobals : AutoCloseable {
    private val sockets = HttpsURLConnection.getDefaultSSLSocketFactory()
    private val verifier = HttpsURLConnection.getDefaultHostnameVerifier()
    private val proxy = ProxySelector.getDefault()
    private val cookies = CookieHandler.getDefault()
    private val authenticator = Authenticator.getDefault()
    private val downloader = NewPipe.getDownloader()
    private val localization = NewPipe.getPreferredLocalization()
    private val country = NewPipe.getPreferredContentCountry()
    override fun close() {
        NewPipe.init(downloader, localization, country)
        HttpsURLConnection.setDefaultSSLSocketFactory(sockets)
        HttpsURLConnection.setDefaultHostnameVerifier(verifier)
        ProxySelector.setDefault(proxy)
        CookieHandler.setDefault(cookies)
        Authenticator.setDefault(authenticator)
    }
}
