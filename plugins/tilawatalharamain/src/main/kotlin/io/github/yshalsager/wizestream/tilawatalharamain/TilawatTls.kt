/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import java.lang.reflect.InvocationTargetException
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

internal object TilawatTls {
    const val HOST = "tilawatalharamain.com"
    fun exactApexSan(names: Collection<List<*>>?): Boolean = names?.any { entry ->
        val name = entry.getOrNull(1) as? String
        entry.getOrNull(0) == 2 && name != null && name.all { it.code in 1..127 } && name.equals(HOST, ignoreCase = true)
    } == true
    fun trustManager(store: KeyStore?): X509TrustManager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
        init(store)
    }.trustManagers.filterIsInstance<X509TrustManager>().single()
    // Rebuilding a store from acceptedIssuers would discard the platform's domain-specific policy.
    fun platformTrust(): X509TrustManager = trustManager(null)
    private fun androidExtensions(): Class<*>? = try {
        Class.forName("android.net.http.X509TrustManagerExtensions")
    } catch (_: ClassNotFoundException) { null }
    fun serverTrust(delegate: X509TrustManager, extensionsType: Class<*>? = androidExtensions()): X509TrustManager {
        val extensions = extensionsType?.getConstructor(X509TrustManager::class.java)?.newInstance(delegate)
        val check = extensionsType?.getMethod("checkServerTrusted", Array<X509Certificate>::class.java, String::class.java, String::class.java)
        return object : X509TrustManager {
            override fun getAcceptedIssuers() = delegate.acceptedIssuers
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = delegate.checkClientTrusted(chain, authType)
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                // Android's domain-specific trust policy requires the hostname-aware public API.
                if (check == null) delegate.checkServerTrusted(chain, authType) else try {
                    check.invoke(extensions, chain, authType, HOST)
                } catch (error: InvocationTargetException) {
                    throw error.cause as? CertificateException ?: CertificateException("Android server trust check failed", error.cause)
                }
                // Identity must run during authentication: API-24/JVM URLConnection verifiers are not unconditional gates.
                if (chain.isEmpty() || !exactApexSan(chain[0].subjectAlternativeNames)) throw CertificateException("Tilawat requires the exact apex DNS SAN")
            }
        }
    }
    fun context(delegate: X509TrustManager): SSLContext = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(serverTrust(delegate)), null)
    }
}
