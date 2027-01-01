package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** the app only speaks https: a plain http picture comes through the server (app #68) */
class PictureWayTest {
    private val art = PlayerArtwork("https://home.test:8008/")

    private fun through(encoded: String) = "https://home.test:8008/api/image-proxy?url=$encoded"

    @Test
    fun aPlainHttpPictureComesThroughTheServer() {
        assertEquals(through("http%3A%2F%2F192.0.2.7%3A9191%2Flogos%2F3%3Fa%3D1%26b%3D2"), art.resolve("http://192.0.2.7:9191/logos/3?a=1&b=2"))
        assertEquals(through("http%3A%2F%2Fl.test%2Ffox.png"), art.resolve(" http://l.test/fox.png "))
    }

    @Test
    fun theRestGoesWhereItWent() {
        assertEquals("https://l.test/fox.png", art.resolve("https://l.test/fox.png"))
        assertEquals("https://home.test:8008/api/video/poster/show/5", art.resolve("/api/video/poster/show/5"))
        // the demo's own server, and a server asked over http
        assertEquals("http://127.0.0.1:4711/demo/a.jpg", PlayerArtwork("http://127.0.0.1:4711").resolve("http://127.0.0.1:4711/demo/a.jpg"))
        assertEquals("http://server:8008/api/video/poster/show/5", PlayerArtwork("http://server:8008").resolve("http://server:8008/api/video/poster/show/5"))
    }

    @Test
    fun soulsyncsOwnPictureIsAskedForWhereTheServerIsNow() {
        // saved with the address it had that day: through the proxy the server would have asked itself, signed out
        assertEquals("https://home.test:8008/api/video/backdrop/show/5?w=780", art.resolve("http://192.0.2.9:8008/api/video/backdrop/show/5?w=780"))
    }

    @Test
    fun aStationsLogoHasASecondWay() {
        assertEquals(listOf("https://l.test/fox.png", through("https%3A%2F%2Fl.test%2Ffox.png")), art.logo("https://l.test/fox.png"))
        assertEquals(listOf(through("http%3A%2F%2Fl.test%2Ffox.png")), art.logo("http://l.test/fox.png"))
        // an admin's own logo lies on the server
        assertEquals(listOf("https://home.test:8008/static/fox.png"), art.logo("/static/fox.png"))
        assertEquals(emptyList<String>(), art.logo(null))
        assertEquals(emptyList<String>(), art.logo("  "))
    }
}
