package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.concurrent.thread

/** a song is one size from its first byte to its last, and never paid for twice */
class SongSizesTest {
    private var made = listOf(320, 256, 128)
    private var wanted: Int? = 0
    private val whole = HashSet<String>()
    private val sizes = SongSizes({ made }, { wanted }, { it in whole })
    private fun url(id: Int) = "https://home:8008/api/player/stream/track/$id"
    private fun plays(id: Int) = sizes.pick(url(id), "track:$id", plays = true)
    private fun ahead(id: Int) = sizes.pick(url(id), "track:$id", plays = false)

    @Test fun `each network has its size`() {
        assertEquals(0, plays(1))
        wanted = 256
        assertEquals(256, plays(2))
        assertEquals("track:2@256", SongSizes.named("track:2", 256))
        assertEquals("track:2", SongSizes.named("track:2", 0))
    }

    @Test fun `the network changes, the song that's open stays what it is`() {
        assertEquals(0, plays(1))
        wanted = 128
        assertEquals("a seek back, hours later", 0, plays(1))
        assertEquals(0, ahead(1))
        assertEquals("the next one is small", 128, plays(2))
        // it's over: another time it's asked again
        sizes.keep(setOf("track:2"))
        assertEquals(128, plays(1))
        assertEquals(128, sizes.of("track:2"))
    }

    @Test fun `a screen can say what size the open songs are`() {
        wanted = 256
        plays(1)
        ahead(2)
        assertEquals(mapOf("track:1" to 256), SongSizes.open.value)
        wanted = 0
        plays(2)
        sizes.keep(setOf("track:2"))
        assertEquals(mapOf("track:2" to 0), SongSizes.open.value)
    }

    @Test(timeout = 5_000) fun `a slow disk holds up the song that asked and nobody else`() {
        val asked = java.util.concurrent.CountDownLatch(1)
        val answer = java.util.concurrent.CountDownLatch(1)
        val slow = SongSizes({ made }, { wanted }, { asked.countDown(); answer.await(); false })
        val loader = thread { slow.pick(url(1), "track:1", plays = true) }
        asked.await()
        // the main thread's, on every song change
        slow.keep(setOf("track:2"))
        assertNull(slow.of("track:1"))
        answer.countDown()
        loader.join()
        assertEquals(0, slow.of("track:1"))
    }

    @Test fun `one that was only fetched ahead can still become another`() {
        assertEquals(0, ahead(1))
        assertNull(sizes.of("track:1"))
        wanted = 128
        assertEquals(128, plays(1))
    }

    @Test fun `what's here already is played, if it's good enough`() {
        whole += "track:1"
        whole += "track:2@256"
        wanted = 128
        assertEquals("the song itself costs nothing", 0, plays(1))
        assertEquals("nor does a better copy", 256, plays(2))
        wanted = 320
        sizes.keep(emptySet())
        assertEquals("a worse one doesn't do", 320, plays(2))
        wanted = 0
        sizes.keep(emptySet())
        assertEquals(0, plays(2))
        // no network: the best there is
        wanted = null
        sizes.keep(emptySet())
        assertEquals(256, plays(2))
        assertEquals(0, plays(3))
    }

    @Test fun `an older server, a friend's, and anything that isn't a song of the library`() {
        wanted = 128
        assertEquals(0, sizes.pick("https://home:8008/api/player/missing/stream/abc", "missing:abc", plays = true))
        assertEquals(0, sizes.pick("https://home:8008/api/player/stream/episode/3", "episode:3", plays = true))
        assertEquals(0, sizes.pick("file:///data/song.flac", "track:5", plays = true))
        assertEquals(0, sizes.pick("https://home:8008/api/friends/3/api/player/stream/track/1", "3:track:1", plays = true))
        made = emptyList()
        assertEquals(0, plays(1))
    }
}
