package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** a video never fills the memory the app has (Dec 22: a shield froze and closed 15 seconds into an episode) */
class PlayerMemoryTest {
    private val mb = 1024L * 1024L

    @Test
    fun aVideoHoldsAQuarterOfTheHeapAheadAtMost() {
        // a shield without and with the large heap
        assertEquals(48 * mb, PlayerMemory.videoAheadBytes(192 * mb).toLong())
        assertEquals(128 * mb, PlayerMemory.videoAheadBytes(512 * mb).toLong())
        // never past media3's own, never too little to play on
        assertEquals(137 * mb, PlayerMemory.videoAheadBytes(2_048 * mb).toLong())
        assertEquals(24 * mb, PlayerMemory.videoAheadBytes(64 * mb).toLong())
        assertEquals(137 * mb, PlayerMemory.videoAheadBytes(Long.MAX_VALUE).toLong())
    }

    @Test
    fun picturesKeepTheShareTheyHad() {
        assertEquals((192 * 0.28 * mb).toInt(), PlayerMemory.pictureBytes(192))
        val loader = File("src/main/kotlin/net/ssync/app/player/PlayerImageLoader.kt").readText()
        assertTrue(loader.contains(".maxSizeBytes(PlayerMemory.pictureBytes(context))"))
        assertFalse("a percent is of the large heap", loader.contains("maxSizePercent"))
        assertTrue(File("src/main/AndroidManifest.xml").readText().contains("android:largeHeap=\"true\""))
    }

    @Test
    fun everyVideoPlayerSaysHowMuchItHolds() {
        val players = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.flatMap { f ->
            val text = f.readText()
            Regex("ExoPlayer\\.Builder\\(").findAll(text).map { m ->
                f.name to text.substring(m.range.first).substringBefore(".build()")
            }
        }.toList()
        assertTrue(players.size >= 4)
        for ((file, made) in players) assertTrue(file, made.contains(".setLoadControl("))
    }
}
