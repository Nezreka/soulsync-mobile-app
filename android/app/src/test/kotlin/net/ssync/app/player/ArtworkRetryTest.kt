package net.ssync.app.player

import coil.network.HttpException
import java.io.IOException
import java.net.SocketTimeoutException
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtworkRetryTest {
    private fun http(code: Int) = HttpException(
        Response.Builder().request(Request.Builder().url("https://a.test/p").build())
            .protocol(Protocol.HTTP_1_1).code(code).message("m").build(),
    )

    @Test
    fun `a slow or busy server is asked again`() {
        assertTrue(artworkWorthAnother(SocketTimeoutException()))
        assertTrue(artworkWorthAnother(IOException("reset")))
        assertEquals(listOf(true, true, true), listOf(500, 503, 429).map { artworkWorthAnother(http(it)) })
    }

    @Test
    fun `a picture that is not there is not`() {
        assertEquals(listOf(false, false, false), listOf(401, 403, 404).map { artworkWorthAnother(http(it)) })
        assertFalse(artworkWorthAnother(IllegalStateException("not a picture")))
    }
}
