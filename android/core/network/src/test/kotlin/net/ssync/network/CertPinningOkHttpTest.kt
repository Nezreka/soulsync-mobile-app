package net.ssync.network

import net.ssync.connect.CryptoUtils
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import javax.net.ssl.SSLHandshakeException

class CertPinningOkHttpTest {

    private lateinit var server: MockWebServer
    private lateinit var serverCert: HeldCertificate

    @Before
    fun setUp() {
        serverCert = HeldCertificate.Builder()
            .addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .build()
        val handshakeCerts = HandshakeCertificates.Builder()
            .heldCertificate(serverCert)
            .build()

        server = MockWebServer()
        server.useHttps(handshakeCerts.sslSocketFactory(), false)
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun acceptsMatchingLeafCertFingerprint() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val expectedPin = CryptoUtils.sha256Hex(serverCert.certificate.encoded)
        val client = CertPinningOkHttp.createPinnedClient(expectedCertFingerprintSha256 = expectedPin)

        client.newCall(Request.Builder().url(server.url("/api/health")).build()).execute().use { resp ->
            assertEquals(200, resp.code)
            assertEquals("ok", resp.body?.string())
        }
    }

    /** a signed address is its own credential: the server refuses one that names the device too */
    @Test
    fun aSignedStreamGoesWithoutTheDeviceToken() {
        val client = CertPinningOkHttp.createPinnedClient(
            expectedCertFingerprintSha256 = CryptoUtils.sha256Hex(serverCert.certificate.encoded),
            deviceTokenProvider = { "ssdt_x" },
        )
        fun sent(path: String): String? {
            server.enqueue(MockResponse().setBody("ok"))
            client.newCall(Request.Builder().url(server.url(path)).build()).execute().close()
            return server.takeRequest().getHeader("Authorization")
        }
        assertEquals(null, sent("/api/player/token-transcode/movie/5/seg/3.ts?q=720p&ct=a.b"))
        assertEquals(null, sent("/api/player/token-stream/movie/5?ct=a.b"))
        assertEquals("Bearer ssdt_x", sent("/api/player/playable/movie/5?x=/api/player/token-stream/"))
    }

    @Test
    fun rejectsMismatchedLeafCertFingerprint() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("mitm"))
        val wrongPin = "ff".repeat(32)
        val client = CertPinningOkHttp.createPinnedClient(expectedCertFingerprintSha256 = wrongPin)

        try {
            client.newCall(Request.Builder().url(server.url("/api/health")).build()).execute().close()
            fail("Expected SSLHandshakeException on mismatched leaf certificate pin")
        } catch (_: SSLHandshakeException) {
            // Expected: MITM rejected
        }
    }
}
