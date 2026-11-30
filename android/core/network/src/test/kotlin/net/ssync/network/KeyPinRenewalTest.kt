package net.ssync.network

import net.ssync.connect.CryptoUtils
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import javax.net.ssl.SSLHandshakeException

/**
 * a certificate renewed under the same key (what the server's Let's Encrypt
 * renewal does) is still the paired server; a certificate under another key
 * never is; and the key is only learned from a connection the certificate pin
 * itself verified.
 */
class KeyPinRenewalTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val servers = mutableListOf<MockWebServer>()

    @Before
    fun setUp() {
        KeyPinStore.file = File(tmp.root, "key_pins.txt")
        KeyPinStore.clearForTests()
    }

    @After
    fun tearDown() {
        servers.forEach { it.shutdown() }
        KeyPinStore.file = null
        KeyPinStore.clearForTests()
    }

    private fun keyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun cert(keys: KeyPair, serial: Long): HeldCertificate =
        HeldCertificate.Builder()
            .keyPair(keys)
            .serialNumber(serial)
            .addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .build()

    private fun serve(c: HeldCertificate): MockWebServer {
        val s = MockWebServer()
        s.useHttps(HandshakeCertificates.Builder().heldCertificate(c).build().sslSocketFactory(), false)
        s.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        s.start()
        servers += s
        return s
    }

    private fun connects(s: MockWebServer, pin: String): Boolean = try {
        CertPinningOkHttp.createPinnedClient(expectedCertFingerprintSha256 = pin)
            .newCall(Request.Builder().url(s.url("/api/health")).build()).execute().use { it.code == 200 }
    } catch (_: SSLHandshakeException) {
        false
    }

    @Test
    fun aRenewalUnderTheSameKeyStillConnects() {
        val keys = keyPair()
        val original = cert(keys, 1)
        val pin = CryptoUtils.sha256Hex(original.certificate.encoded)
        assertTrue(connects(serve(original), pin))                 // learns the key

        val renewed = cert(keys, 2)
        assertTrue(CryptoUtils.sha256Hex(renewed.certificate.encoded) != pin)
        assertTrue(connects(serve(renewed), pin))
        // and it lasts across a restart: the file holds it
        assertEquals(1, File(tmp.root, "key_pins.txt").readLines().count { it.isNotBlank() })
    }

    @Test
    fun aCertificateUnderAnotherKeyNeverConnects() {
        val original = cert(keyPair(), 1)
        val pin = CryptoUtils.sha256Hex(original.certificate.encoded)
        assertTrue(connects(serve(original), pin))
        if (connects(serve(cert(keyPair(), 2)), pin)) fail("a different key must be refused")
    }

    @Test
    fun aRenewalIsRefusedUntilTheKeyWasLearnedFromTheRealCertificate() {
        val keys = keyPair()
        val pin = CryptoUtils.sha256Hex(cert(keys, 1).certificate.encoded)
        // never connected to the original: nothing learned, the pin alone decides
        if (connects(serve(cert(keys, 2)), pin)) fail("an unlearned key must not be trusted")
    }
}
