package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** covers on imported playlists come at the size a screen can use */
class StoreCoverTest {
    private val art = PlayerArtwork("http://server:8008")

    @Test
    fun `an apple original becomes a sized copy`() {
        val at = "https://is1-ssl.mzstatic.com/image/thumb/Music124/v4/d8/e3/a5/d8e3-26/886448741190.jpg"
        assertEquals("$at/1000x1000bb.jpg", art.resolve("$at/3000x3000bb.jpg"))
        assertEquals("$at/300x300bb.jpg", art.resolve("$at/300x300bb.jpg"))
        assertEquals(at, art.resolve(at))
    }

    @Test
    fun `beatport and the cover archive too`() {
        assertEquals(
            "https://geo-media.beatport.com/image_size/1000x1000/439d.jpg",
            art.resolve("https://geo-media.beatport.com/image_size/1400x1400/439d.jpg"),
        )
        val caa = "https://coverartarchive.org/release-group/21159e3f/front"
        assertEquals("$caa-1200", art.resolve(caa))
        assertEquals("$caa-500", art.resolve("$caa-500"))
    }

    @Test
    fun `any other address is left alone`() {
        val spotify = "https://i.scdn.co/image/ab67616d0000b2739a9d7d341874e1fd225c5735"
        assertEquals(spotify, art.resolve(spotify))
        assertEquals("http://server:8008/api/library/v2/artwork/album/5?size=thumb", art.resolve("/api/library/v2/artwork/album/5"))
    }
}
