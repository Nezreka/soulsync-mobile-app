package net.ssync.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** the DJ hangs on the playback service, so it goes on with the screen off */
class MusicDjWiringTest {
    private fun src(name: String) = File("src/main/kotlin/net/ssync/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun theServiceStartsItAndWakesIt() {
        val service = src("SoulSyncPlaybackService.kt")
        assertTrue(service.contains("MusicQueue.desk = MusicDj(httpClient, serviceScope, prefs, ::homeBase).also { dj -> serviceScope.launch { dj.follow() } }"))
        assertTrue("a queue that rested goes on with it", service.contains("MusicQueue.desk?.woke()"))
        val queue = src("MusicQueue.kt")
        assertTrue("gone with the service", queue.contains("desk = null"))
        assertTrue("a cleared queue stays cleared", queue.contains("MusicQueue.desk?.cleared()"))
        assertTrue("a song moved by hand is yours", queue.contains("MusicQueue.desk?.moved(row)"))
    }

    @Test
    fun itsSongsAreNotTakenForThoseThatCameOnTheirOwn() {
        // undo puts those back at the end
        assertTrue(src("MusicQueue.kt").contains("addedItself(): Boolean = !isPick() &&"))
    }

    @Test
    fun everyRefusalSaysSomething() {
        assertEquals(3, listOf(404, 403, 500).map(MusicDj::refusal).toSet().size)
    }
}
