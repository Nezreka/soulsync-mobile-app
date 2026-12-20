package net.ssync.connect

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * DESIGN-CONNECT 11 on the device: start a session, poll with the token in
 * the body, open the answer with the session hash. The sealed answer below
 * was made by SoulSync's own answer.build_sealed_answer (session hash
 * cd..cd, device key 07..07, grant K7M9P2X4Q8RTW3ZA, server key 05..05).
 */
class DeviceCodeClientTest {

    private lateinit var server: MockWebServer

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @AfterEach
    fun tearDown() = server.shutdown()

    private fun fixedKeys() = EphemeralX25519KeyPair(
        privateKey = ByteArray(32) { 7 },
        publicKey = CryptoUtils.base64UrlDecodeNoPadding(DEVICE_PUBLIC),
    )

    private fun client() = DeviceCodeClient(
        baseUrl = server.url("/").toString(),
        keyPairFactory = { fixedKeys() },
    )

    private fun created(code: String = "ABC123", session: String = SESSION) = MockResponse().setBody(
        """{"short_code":"$code","poll_token":"secret-poll-token","session_hash":"$session","expires_in":600,"interval":2}""",
    )

    private suspend fun started(session: String = SESSION): DeviceCodeSession {
        server.enqueue(created(session = session))
        val start = client().start("Living room TV", "SoulSync Player", "1.0.8")
        assertTrue(start is DeviceCodeStart.Started, "got $start")
        return (start as DeviceCodeStart.Started).session
    }

    @Test
    fun `offered only when the service lists device_codes`() = runTest {
        server.enqueue(MockResponse().setBody("""{"ok":true,"version":"0.1.0","time":"t"}"""))
        assertFalse(client().available())
        server.enqueue(MockResponse().setBody("""{"ok":true,"version":"0.2.0","time":"t","features":["device_codes"]}"""))
        assertTrue(client().available())
        server.enqueue(MockResponse().setResponseCode(503))
        assertFalse(client().available())
    }

    @Test
    fun `start sends the device's key, name and app, honestly`() = runTest {
        val session = started()
        val req = server.takeRequest()
        assertEquals("/v1/device-codes", req.path)
        assertEquals("POST", req.method)
        val body = req.body.readUtf8()
        assertTrue(body.contains("\"device_pubkey\":\"$DEVICE_PUBLIC\""), body)
        assertTrue(body.contains("\"device_name\":\"Living room TV\""))
        assertTrue(body.contains("\"app\":\"SoulSync Player\""))
        assertTrue(body.contains("\"app_version\":\"1.0.8\""))
        assertEquals("ABC-123", session.displayCode)
        assertEquals(2, session.intervalSeconds)
        assertEquals(600, session.expiresInSeconds)
    }

    @Test
    fun `polling puts the token in the body, never the url`() = runTest {
        val session = started()
        server.takeRequest()
        server.enqueue(MockResponse().setBody("""{"state":"waiting"}"""))
        assertEquals(DeviceCodePoll.Waiting, client().poll(session))
        val req = server.takeRequest()
        assertEquals("/v1/device-codes/poll", req.path)
        assertFalse(req.path!!.contains("secret-poll-token"))
        assertTrue(req.body.readUtf8().contains("\"poll_token\":\"secret-poll-token\""))
    }

    @Test
    fun `an approved answer opens with the session hash and carries the grant`() = runTest {
        val session = started()
        server.enqueue(MockResponse().setBody("""{"state":"approved","sealed_answer":"$SEALED"}"""))
        val poll = client().poll(session)
        assertTrue(poll is DeviceCodePoll.Approved, "got $poll")
        poll as DeviceCodePoll.Approved
        assertEquals("K7M9P2X4Q8RTW3ZA", poll.grant.rawForDirectRedemption())
        assertEquals("7ec6b624de80", poll.answer.fingerprint)
        assertEquals("https://192.168.1.50:8443", poll.answer.candidateAddresses.single().url)
        // the key is wiped once the answer is open
        assertTrue(session.privateKeyForTest().all { it == 0.toByte() })
    }

    @Test
    fun `an answer sealed for another session doesn't open`() = runTest {
        val session = started(session = "ab".repeat(32))
        server.enqueue(MockResponse().setBody("""{"state":"approved","sealed_answer":"$SEALED"}"""))
        assertTrue(client().poll(session) is DeviceCodePoll.BadAnswer)
    }

    @Test
    fun `denied, expired, gone and hiccups each read as themselves`() = runTest {
        val session = started()
        server.enqueue(MockResponse().setBody("""{"state":"denied"}"""))
        assertEquals(DeviceCodePoll.Denied, client().poll(session))
        server.enqueue(MockResponse().setBody("""{"state":"expired"}"""))
        assertEquals(DeviceCodePoll.Expired, client().poll(session))
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(DeviceCodePoll.Expired, client().poll(session))
        server.enqueue(MockResponse().setResponseCode(502))
        assertEquals(DeviceCodePoll.TryAgain, client().poll(session))
        server.enqueue(
            MockResponse().setResponseCode(429)
                .setBody("""{"error":{"code":"rate_limited","message":"x","retry_after_seconds":9}}"""),
        )
        assertEquals(DeviceCodePoll.SlowDown(9), client().poll(session))
    }

    @Test
    fun `a malformed create answer or a rate limit is not a session`() = runTest {
        server.enqueue(created(code = "AB1"))
        assertTrue(client().start("TV", "a", "1") is DeviceCodeStart.Failed)
        server.enqueue(
            MockResponse().setResponseCode(429)
                .setBody("""{"error":{"code":"rate_limited","message":"x","retry_after_seconds":120}}"""),
        )
        assertEquals(DeviceCodeStart.RateLimited(120), client().start("TV", "a", "1"))
    }

    @Test
    fun `short codes read and show like the doc says`() {
        assertTrue(DeviceCodeClient.validShortCode("ABC-123"))
        assertFalse(DeviceCodeClient.validShortCode("ABU123")) // U isn't Crockford
        assertFalse(DeviceCodeClient.validShortCode("ABC12"))
        assertEquals("ABC-123", DeviceCodeClient.display("abc123"))
    }

    companion object {
        const val SESSION = "cdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcd"
        const val DEVICE_PUBLIC = "E75P6uryBMf9M1j8nAByGIHRdCeBKCJ-xnTzf3_pe20"
        const val SEALED = "V9tLNZ8jrl4Ubk4lEgVnBHIlBjSMFQwUdT0Mkz0E1CHvKDfWJM_ywmEpGZqh86VkTMyc6ueYQkZkiVNdtYoPGzWMATJSEhkGwIKPuoIO3oHVyEDWzLUzwI2Ifm63EXdsOljtCQgq3FnCr4bgj1pmklssY8E5Midg-crfGmD_a5a9M31IENSW8DWRAuayCPIcwRsLkdETClRK7uw1H17K1j3RrijQ06wCqBUF93hIW_nQ4BEFN9jdRBoDV63scO4tRk0uo7X9LPItCloBtaRb87TUxuG3Ut55tyyPFSH3QX5hviqM3ZOC96ndSR9B5TPxg2SxAVDJSmxDWhjMldlyHsJB_gIOuJ-4d7HpJ8RF-umBskVNLvKiHf4OSMjvCcrBwFJAQBh3BEL1N-XT0t2QtKVZGgL8hCYZUm9zeFVrMfhSwUSW4d6-K9QUU-_XYJxdSwQbLXxb5BpSYa1GR4DDfXO3ZcYfejC2u5K1EJkp3qD5YTLY_Y_DIXlCngIMwcOtUJ0GUVOp4yPklBdfsFA8iN4yqA4TT-VcEsyP0USNSSvJtYKXC9wTh0OyBjrkn3eb4g18HdA5wOngcqX_UhV0OkBdKTzJjnyIrUoc1xkzzd9l06_b0mq1f2hiLXSWC0F8HCIGTd3oLMkRiDnJChh6Pu7rqk3O3_vFMNROQ-qAPLwkrnhTHANkJujTp_9BcUhx0ki1vf5F7ZDrzQ_Ds-6ritmsycRlel82ovgoA39_FqBgdS0ObVi6QlHOifQ"
    }
}
