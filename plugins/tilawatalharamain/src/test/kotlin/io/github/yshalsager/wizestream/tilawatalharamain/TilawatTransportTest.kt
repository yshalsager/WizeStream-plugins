/* SPDX-License-Identifier: AGPL-3.0-only */
package io.github.yshalsager.wizestream.tilawatalharamain

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.CookieHandler
import java.net.CookieManager
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.ServerSocket
import java.net.SocketAddress
import java.net.URI
import java.net.URL
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Request

class TilawatTransportTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun get(url: String = "${TilawatUrls.BASE}/quran") = Request.newBuilder().get(url).build()
    private fun certificate(san: String?, name: String): KeyStore {
        val file = temporary.root.resolve("$name.p12")
        val args = mutableListOf("${System.getProperty("java.home")}/bin/keytool", "-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "2", "-dname", "CN=tilawatalharamain.com", "-storetype", "PKCS12", "-storepass", "test-only-password", "-keypass", "test-only-password", "-keystore", file.path)
        if (san != null) args += listOf("-ext", "SAN=$san")
        val process = ProcessBuilder(args).redirectErrorStream(true).redirectOutput(temporary.root.resolve("$name-keytool.log")).start()
        if (!process.waitFor(30, TimeUnit.SECONDS)) { process.destroyForcibly(); fail("Bounded test keytool timed out") }
        assertEquals("Test keytool failed", 0, process.exitValue())
        return KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "test-only-password".toCharArray()) } }
    }
    private fun anchors(keys: KeyStore): KeyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
        load(null, null); setCertificateEntry("fixture", keys.getCertificate("server"))
    }

    /** One loopback thread terminates CONNECT+TLS itself; it never resolves or forwards any origin. */
    private class Endpoint(keys: KeyStore, private val status: Int = 200) : AutoCloseable {
        private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).apply { soTimeout = 10_000 }
        val address = InetSocketAddress(InetAddress.getLoopbackAddress(), server.localPort)
        private val context = SSLContext.getInstance("TLS").apply {
            val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, "test-only-password".toCharArray()) }
            init(managers.keyManagers, null, null)
        }
        @Volatile var connect = ""
        @Volatile var origin = ""
        @Volatile var originBytes = 0
        @Volatile var failure: Throwable? = null
        private val thread = Thread({
            try {
                server.accept().use { socket ->
                    socket.soTimeout = 10_000
                    connect = readHeaders(socket.getInputStream(), false)
                    check(connect.startsWith("CONNECT tilawatalharamain.com:443 HTTP/1.1\r\n"))
                    check(!connect.contains("Cookie:", true) && !connect.contains("X-CSRF-TOKEN:", true))
                    socket.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray())
                    socket.getOutputStream().flush()
                    (context.socketFactory.createSocket(socket, "localhost", socket.port, true) as SSLSocket).use { tls ->
                        tls.useClientMode = false
                        tls.soTimeout = 10_000
                        tls.startHandshake()
                        origin = readHeaders(tls.inputStream, true)
                        val response = "HTTP/1.1 $status Test\r\nContent-Length: 2\r\nConnection: close\r\n" +
                            (if (status in 300..399) "Location: https://foreign.invalid/\r\n" else "") + "\r\nOK"
                        tls.outputStream.write(response.toByteArray())
                        tls.outputStream.flush()
                    }
                }
            } catch (error: Throwable) { failure = error }
            finally { server.close() }
        }, "tilawat-loopback-tls").apply { isDaemon = true; start() }
        private fun readHeaders(input: InputStream, originRequest: Boolean): String {
            val bytes = ByteArrayOutputStream()
            while (bytes.size() < 16_384) {
                val byte = input.read()
                if (byte == -1) throw IOException("Test endpoint closed before headers")
                bytes.write(byte)
                if (originRequest) originBytes++
                if (bytes.size() >= 4 && bytes.toString("US-ASCII").endsWith("\r\n\r\n")) return bytes.toString("US-ASCII")
            }
            throw IOException("Test headers too large")
        }
        fun await() { thread.join(12_000); check(!thread.isAlive) { "Test TLS endpoint did not finish" } }
        override fun close() { server.close(); thread.join(12_000); check(!thread.isAlive) { "Leaked test TLS thread" } }
    }
    private fun route(endpoint: Endpoint): () -> Int {
        var selected = 0
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI): List<Proxy> {
                check(uri.scheme == "https" && uri.host == TilawatTls.HOST && uri.port == 443) { "Unexpected test proxy destination" }
                selected++
                return listOf(Proxy(Proxy.Type.HTTP, endpoint.address))
            }
            override fun connectFailed(uri: URI, address: SocketAddress, error: IOException) { throw AssertionError("Test proxy must not fall back", error) }
        })
        return { selected }
    }
    @Test fun `actual private transport enforces chain AND exact SAN during handshake after NewPipe corrupts globals`() {
        RuntimeGlobals().use {
            CookieHandler.setDefault(null)
            NewPipe.init(FixtureDownloader())
            val exact = certificate("dns:tilawatalharamain.com,dns:other.invalid", "exact")
            val wrong = certificate("dns:wrong.invalid", "wrong-san-matching-cn")
            val cnOnly = certificate(null, "matching-cn-no-san")
            for ((keys, trusted, succeeds) in listOf(Triple(exact, true, true), Triple(exact, false, false), Triple(wrong, true, false), Triple(cnOnly, true, false))) {
                Endpoint(keys).use { endpoint ->
                    val selected = route(endpoint)
                    val trust = if (trusted) TilawatTls.trustManager(anchors(keys)) else TilawatTls.platformTrust()
                    val transport = TilawatHttpsTransport(trust)
                    val input = Request.newBuilder().get("${TilawatUrls.BASE}/quran")
                        .setHeader("Cookie", "lase=test-only").setHeader("X-CSRF-TOKEN", "test-only").build()
                    if (succeeds) assertEquals("OK", transport.execute(input).responseBody())
                    else {
                        val failure = assertThrows(javax.net.ssl.SSLHandshakeException::class.java) { transport.execute(input) }
                        assertTrue(generateSequence<Throwable>(failure) { it.cause }.any { it is java.security.cert.CertificateException })
                    }
                    endpoint.await()
                    assertTrue("Installed default selector must be used", selected() > 0)
                    assertTrue(endpoint.connect.startsWith("CONNECT tilawatalharamain.com:443"))
                    if (succeeds) {
                        assertNull(endpoint.failure)
                        assertTrue(endpoint.origin.contains("Cookie: lase=test-only", true))
                        assertTrue(endpoint.origin.contains("X-CSRF-TOKEN: test-only", true))
                    } else assertEquals("Rejected TLS must transmit ZERO origin HTTP bytes", 0, endpoint.originBytes)
                }
            }
        }
    }
    @Test fun `actual connection rejects redirect without making a second origin request`() {
        RuntimeGlobals().use {
            CookieHandler.setDefault(null)
            NewPipe.init(FixtureDownloader())
            val keys = certificate("dns:tilawatalharamain.com", "redirect")
            Endpoint(keys, 302).use { endpoint ->
                val selected = route(endpoint)
                val client = TilawatHttpsTransport(TilawatTls.trustManager(anchors(keys)))
                assertThrows(IOException::class.java) { client.execute(get()) }
                endpoint.await()
                assertNull(endpoint.failure)
                assertEquals(1, selected())
                assertTrue(endpoint.origin.startsWith("GET /quran HTTP/1.1"))
            }
        }
    }
    @Test fun `exact identity policy rejects malformed missing wildcard foreign nonASCII and CN substitutes`() {
        assertTrue(TilawatTls.exactApexSan(listOf(listOf(2, "TILAWATALHARAMAIN.COM"), listOf(2, "other.invalid"))))
        for (names in listOf(null, emptyList(), listOf(emptyList()), listOf(listOf(2)), listOf(listOf(2, 1)), listOf(listOf(7, "tilawatalharamain.com")),
            listOf(listOf(2, "*.tilawatalharamain.com")), listOf(listOf(2, "tilawatalharamain.com.")), listOf(listOf(2, "tilawatalharamain.com\u0000")),
            listOf(listOf(2, "tılawatalharamain.com")), listOf(listOf(2, " tilawatalharamain.com")), listOf(listOf(2, "foreign.invalid")))) {
            assertFalse(TilawatTls.exactApexSan(names))
        }
    }
    @Test fun `platform certificate policy stays authoritative even when the certificate has an exact SAN and trusted issuer`() {
        assertEquals(TilawatTls.trustManager(null).acceptedIssuers.toSet(), TilawatTls.platformTrust().acceptedIssuers.toSet())
        assertNull(javaClass.getResource("/isrg-root-x1.crt"))
        assertNull(javaClass.getResource("/TILAWAT_TLS_NOTICE.txt"))
        RuntimeGlobals().use {
            CookieHandler.setDefault(null)
            NewPipe.init(FixtureDownloader())
            val keys = certificate("dns:tilawatalharamain.com", "rejected-platform-policy")
            val base = TilawatTls.trustManager(anchors(keys))
            var checked = false
            val policy = object : X509TrustManager {
                override fun getAcceptedIssuers() = base.acceptedIssuers
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = base.checkClientTrusted(chain, authType)
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                    checked = true
                    base.checkServerTrusted(chain, authType)
                    throw CertificateException("Platform policy rejected this otherwise trusted certificate")
                }
            }
            Endpoint(keys).use { endpoint ->
                route(endpoint)
                assertThrows(javax.net.ssl.SSLHandshakeException::class.java) { TilawatHttpsTransport(policy).execute(get()) }
                endpoint.await()
                assertTrue(checked)
                assertEquals(0, endpoint.originBytes)
            }
        }
    }
    class DomainTrustManager(private val delegate: X509TrustManager) : X509TrustManager {
        var hostname: String? = null
        var rejected: CertificateException? = null
        var plainCalls = 0
        override fun getAcceptedIssuers() = delegate.acceptedIssuers
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = delegate.checkClientTrusted(chain, authType)
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            plainCalls++
            throw CertificateException("Domain specific configurations require hostname aware checkServerTrusted")
        }
        fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, host: String): List<X509Certificate> {
            hostname = host
            rejected?.let { throw it }
            delegate.checkServerTrusted(chain, authType)
            return chain.toList()
        }
    }
    /** Public Android API signature; no Android runtime or permissive trust replacement. */
    class AndroidExtensionsFixture(private val manager: X509TrustManager) {
        fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, host: String): List<X509Certificate> =
            (manager as DomainTrustManager).checkServerTrusted(chain, authType, host)
    }
    @Test fun `Android domain trust uses fixed hostname and never falls back after rejection`() {
        val keys = certificate("dns:tilawatalharamain.com", "android-domain-policy")
        val chain = arrayOf(keys.getCertificate("server") as X509Certificate)
        val platform = DomainTrustManager(TilawatTls.trustManager(anchors(keys)))
        val trust = TilawatTls.serverTrust(platform, AndroidExtensionsFixture::class.java)
        trust.checkServerTrusted(chain, "RSA")
        assertEquals(TilawatTls.HOST, platform.hostname)
        assertEquals(0, platform.plainCalls)
        assertArrayEquals(platform.acceptedIssuers, trust.acceptedIssuers)
        val rejection = CertificateException("Domain-specific policy rejected this chain")
        platform.rejected = rejection
        assertSame(rejection, assertThrows(CertificateException::class.java) { trust.checkServerTrusted(chain, "RSA") })
        assertEquals(0, platform.plainCalls)
        assertThrows(ReflectiveOperationException::class.java) { TilawatTls.serverTrust(platform, Any::class.java) }
        assertEquals(0, platform.plainCalls)
    }
    @Test fun `Android hostname-aware path still enforces mandatory leaf SAN`() {
        val keys = certificate(null, "android-cn-only")
        val platform = DomainTrustManager(TilawatTls.trustManager(anchors(keys)))
        val trust = TilawatTls.serverTrust(platform, AndroidExtensionsFixture::class.java)
        assertThrows(CertificateException::class.java) { trust.checkServerTrusted(arrayOf(keys.getCertificate("server") as X509Certificate), "RSA") }
        assertEquals(TilawatTls.HOST, platform.hostname)
        assertEquals(0, platform.plainCalls)
    }
    private class OwnedConnection(url: URL, private val input: InputStream, private val code: Int = 200, private val length: Long = -1) : HttpsURLConnection(url) {
        var disconnected = false
        override fun connect() = Unit
        override fun disconnect() { disconnected = true }
        override fun usingProxy() = false
        override fun getCipherSuite() = "owned-fixture"
        override fun getLocalCertificates(): Array<java.security.cert.Certificate>? = null
        override fun getServerCertificates(): Array<java.security.cert.Certificate> = emptyArray()
        override fun getResponseCode() = code
        override fun getContentLengthLong() = length
        override fun getHeaderFields(): Map<String, List<String>> = emptyMap()
        override fun getInputStream() = input
    }
    @Test fun `origin whitelist limits streaming size and closes owned connections without inherited cookies`() {
        RuntimeGlobals().use {
            CookieHandler.setDefault(null)
            var opened = 0
            var read = 0
            var closed = false
            lateinit var connection: OwnedConnection
            val client = TilawatHttpsTransport(open = { url ->
                opened++
                assertEquals("https://tilawatalharamain.com:443/quran", url.toString())
                OwnedConnection(url, object : InputStream() {
                    override fun read(): Int { read++; return 65 }
                    override fun read(bytes: ByteArray, offset: Int, size: Int): Int { read += size; return size }
                    override fun close() { closed = true }
                }).also { connection = it }
            })
            for (url in listOf("http://tilawatalharamain.com/quran", "https:opaque", "mailto:a@b", "https://evil.invalid/quran", "${TilawatUrls.BASE}:8080/quran",
                "https://user@tilawatalharamain.com/quran", "${TilawatUrls.BASE}/quran#fragment", "${TilawatUrls.BASE}/quran?x=1", "${TilawatUrls.BASE}/../search", "${TilawatUrls.BASE}/%71uran")) {
                assertThrows(IOException::class.java) { client.execute(get(url)) }
            }
            assertEquals(0, opened)
            CookieHandler.setDefault(CookieManager())
            assertThrows(IOException::class.java) { client.execute(get()) }
            assertEquals(0, opened)
            CookieHandler.setDefault(null)
            assertThrows(IOException::class.java) { client.execute(get()) }
            assertTrue(closed)
            assertTrue(connection.disconnected)
            assertFalse(connection.instanceFollowRedirects)
            assertEquals(15_000, connection.connectTimeout)
            assertEquals(20_000, connection.readTimeout)
            assertTrue(read <= TilawatHttpsTransport.MAX_BODY + 8192)
            for (status in 300..399) {
                val fixture = OwnedConnection(URI("${TilawatUrls.BASE}:443/quran").toURL(), ByteArrayInputStream(byteArrayOf()), status)
                assertThrows(IOException::class.java) { TilawatHttpsTransport(open = { fixture }).execute(get()) }
                assertTrue(fixture.disconnected)
            }
            val oversized = OwnedConnection(URI("${TilawatUrls.BASE}:443/quran").toURL(), ByteArrayInputStream(byteArrayOf()), length = TilawatHttpsTransport.MAX_BODY + 1L)
            assertThrows(IOException::class.java) { TilawatHttpsTransport(open = { oversized }).execute(get()) }
            assertTrue(oversized.disconnected)
        }
    }
}
