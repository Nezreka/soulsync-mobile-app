package net.ssync.player

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** a tv shows ABC-123, a paired phone types it and lets the tv in */
class LinkClientTest {
    private lateinit var server: MockWebServer
    private lateinit var link: LinkClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start(java.net.InetAddress.getByName("127.0.0.1"), 0) }
        link = LinkClient(server.url("/").toString(), OkHttpClient())
    }

    @After
    fun tearDown() = server.shutdown()

    private fun answer(body: String, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    private fun asked(): String = server.takeRequest().run { "$method $path ${body.readUtf8()}".trim() }

    @Test
    fun `the code reads as it's shown, however it was typed`() {
        assertEquals("AB", LinkClient.shortCode("ab"))
        assertEquals("ABC-1", LinkClient.shortCode("abc1"))
        assertEquals("ABC-123", LinkClient.shortCode(" abc-123 99"))
        assertEquals("ABC123", LinkClient.letters("abc 123"))
        assertEquals("", LinkClient.letters("é-ß"))
    }

    @Test
    fun `what the server says about this phone`() = runTest {
        answer("""{"success":true,"available":true,"allowed":true,"words":null,"proof":"pin","binds_profile":false,"profile_name":"Mara","fingerprint":"ae0396a668c3","own_devices":false,"is_admin":true}""")
        val said = (link.standing() as Reply.Ok).data
        assertEquals("GET /api/devices/link", asked())
        assertTrue(said.available && said.allowed)
        assertEquals("pin", said.proof)
        assertEquals("AE03-96A6-68C3", said.print)
        assertEquals("", LinkStanding().print)
    }

    @Test
    fun `a tv is found by its code and let in with the pin`() = runTest {
        answer("""{"success":true,"claim":{"claim_id":"c 1","code":"ABC-123","device_name":"Living room TV","app":"SoulSync Player","app_version":"1.0.34","binds_profile":true},"profile_name":"Mara"}""")
        answer("""{"success":true}""")
        val tv = (link.find("abc123") as Reply.Ok).data
        assertEquals("""POST /api/devices/link/claim {"code":"ABC-123"}""", asked())
        assertEquals("Living room TV", tv.name)
        assertTrue(tv.joinsAsYou)
        assertTrue(link.letIn(tv.id, "pin", "4711") is Reply.Ok)
        assertEquals("""POST /api/devices/link/c%201/approve {"pin":"4711"}""", asked())
    }

    @Test
    fun `nothing is sent along when there's nothing to ask`() = runTest {
        repeat(2) { answer("""{"success":true}""") }
        link.letIn("c1", null, "typed and forgotten")
        assertEquals("POST /api/devices/link/c1/approve {}", asked())
        link.turnAway("c1")
        assertEquals("POST /api/devices/link/c1/deny {}", asked())
    }

    @Test
    fun `a wrong pin leaves the tv waiting, a code that ran out doesn't`() = runTest {
        answer("""{"success":false,"error":"proof_wrong","message":"That isn't right. Try again."}""", 403)
        answer("""{"success":false,"error":"claim_failed","message":"That code didn't work."}""", 404)
        val wrong = link.letIn("c1", "pin", "1") as Reply.Refused
        assertEquals("That isn't right. Try again.", wrong.error)
        assertTrue(LinkClient.stillWaits(wrong.code) && LinkClient.stillWaits(429))
        val gone = link.find("ZZZ999") as Reply.Refused
        assertEquals("That code didn't work.", gone.error)
        assertFalse(LinkClient.stillWaits(gone.code) || LinkClient.stillWaits(503) || LinkClient.stillWaits(410))
    }

    @Test
    fun `no server is not a refusal, and a page of html says nothing`() = runTest {
        answer("<html>bad gateway</html>", 502)
        assertEquals("", (link.standing() as Reply.Refused).error)
        server.shutdown()
        assertTrue(link.standing() is Reply.Unreachable)
    }
}
