package net.ssync.network

import kotlinx.coroutines.test.runTest
import net.ssync.connect.CandidateAddress
import net.ssync.connect.CandidateScope
import net.ssync.connect.CryptoUtils
import net.ssync.connect.PublicUrlCheck
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * a tunnel address: a normal CA certificate, not the pinned one. it is only
 * used once it proved with the server's key that it leads to this server.
 */
class PublicUrlTrustTest {
    private lateinit var server: MockWebServer
    private lateinit var root: HeldCertificate
    private lateinit var clientCerts: HandshakeCertificates
    private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val pub = CryptoUtils.base64UrlEncodeNoPadding(keys.public.encoded.takeLast(32).toByteArray())
    private val stranger = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val pinnedServerPin = "ab".repeat(32) // the server's own cert: not this one

    @Before
    fun setUp() {
        TrustedPublicHosts.clear()
        root = HeldCertificate.Builder().certificateAuthority(0).build()
        val leaf = HeldCertificate.Builder().addSubjectAlternativeName("localhost").signedBy(root).build()
        server = MockWebServer()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(leaf, root.certificate).build().sslSocketFactory(), false)
        clientCerts = HandshakeCertificates.Builder().addTrustedCertificate(root.certificate).build()
        server.start(java.net.InetAddress.getByName("localhost"), 0)
    }

    @After
    fun tearDown() {
        server.shutdown()
        TrustedPublicHosts.clear()
    }

    private fun base() = "https://localhost:${server.port}"

    private fun answering(signer: PrivateKey, signedUrl: () -> String) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path?.startsWith(PublicUrlCheck.PATH) != true) return MockResponse().setBody("ok")
                val c = request.requestUrl!!.queryParameter("c")!!
                val sig = Signature.getInstance("Ed25519").run {
                    initSign(signer)
                    update(PublicUrlCheck.message(c, signedUrl()))
                    sign()
                }
                val body = """{"soulsync_whoami":1,"c":"$c","public_url":"${signedUrl()}","sig":"${CryptoUtils.base64UrlEncodeNoPadding(sig)}"}"""
                return MockResponse().setBody(body)
            }
        }
    }

    private fun plain() = OkHttpClient.Builder()
        .sslSocketFactory(clientCerts.sslSocketFactory(), clientCerts.trustManager).build()

    private fun pinned() = CertPinningOkHttp.createPinnedClient(pinnedServerPin, publicTrust = { clientCerts.trustManager })

    private fun get(client: OkHttpClient) =
        client.newCall(Request.Builder().url("${base()}/api/devices/me").build()).execute().use { it.code }

    @Test
    fun `a ca certificate is refused until the address proves itself`() = runTest {
        try {
            get(pinned())
            fail("an unproved public address must not get a request")
        } catch (_: SSLPeerUnverifiedException) {
        }
        answering(keys.private) { base() }
        assertTrue(PublicUrlVerifier.verify(base(), pub, plain()))
        assertEquals(200, get(pinned()))
    }

    @Test
    fun `a lookalike signed by another key never gets trusted`() = runTest {
        answering(stranger.private) { base() }
        assertFalse(PublicUrlVerifier.verify(base(), pub, plain()))
        assertFalse(TrustedPublicHosts.contains("localhost"))
    }

    @Test
    fun `a relay signing for another name never gets trusted`() = runTest {
        answering(keys.private) { "https://music.example.com" }
        assertFalse(PublicUrlVerifier.verify(base(), pub, plain()))
    }

    @Test
    fun `away from home direct goes first then tailscale then the tunnel`() {
        val dns = "0123456789abcdef0123456789abcdef"
        val list = candidateList(
            listOf(
                "https://192-168-1-20.$dns.connect.ssync.net:8443",
                "https://100-101-102-103.$dns.connect.ssync.net:8443",
                "https://81-2-69-160.$dns.connect.ssync.net:8443",
            ),
            "https://music.example.com/",
        )
        assertEquals(CandidateScope.LAN, list[0].scope)
        assertEquals(CandidateAddress("https://music.example.com", CandidateScope.CUSTOM), list.last())
        val away = awayOrder(list.filter { it.scope != CandidateScope.LAN }).map { it.url }
        assertEquals(
            listOf(
                "https://81-2-69-160.$dns.connect.ssync.net:8443",
                "https://100-101-102-103.$dns.connect.ssync.net:8443",
                "https://music.example.com",
            ),
            away,
        )
        assertEquals(3, candidateList(list.map { it.url }.dropLast(1), null).size)
    }

    @Test
    fun `the racer puts a tunnel after a direct address that also answers`() = runTest {
        val direct = MockWebServer().apply { start() }
        val tunnel = MockWebServer().apply { start() }
        try {
            direct.enqueue(MockResponse().setResponseCode(200))
            tunnel.enqueue(MockResponse().setResponseCode(200))
            val winner = CandidateAddressRacer(OkHttpClient()).selectBestBaseUrl(
                listOf(
                    CandidateAddress(tunnel.url("/").toString().trimEnd('/'), CandidateScope.CUSTOM),
                    CandidateAddress(direct.url("/").toString().trimEnd('/'), CandidateScope.WAN),
                ),
            )
            assertEquals(direct.url("/").toString().trimEnd('/'), winner)
        } finally {
            direct.shutdown()
            tunnel.shutdown()
        }
    }
}
