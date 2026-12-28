package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** what the remote stands on can go away under it. then no key does anything, unless somebody takes it back */
class RemoteNeverLostTest {
    private fun src(name: String): String =
        listOf("src/main/kotlin", "app/src/main/kotlin").map { File("$it/net/ssync/app/player/$name") }.first { it.exists() }.readText()

    @Test
    fun `the full music player takes the remote back to play, whatever it looks like`() {
        val frame = src("AudioNowPlayingSheet.kt").replace("\r", "")
        // round everything in there, or it only sees a part of it
        assertTrue(Regex("""\.neverLost\(playPauseFocus, onTop\)\n\s*\.staysIn\(\)""").containsMatchIn(frame))
    }

    @Test
    fun `and lets go of it when it closes, or a film or a game lies over it`() {
        val call = src("PlayerShell.kt").substringAfter("AudioNowPlayingSheet(").substringBefore("onOpenPage")
        assertTrue(listOf("onTop = transition.targetState", "!coordinator.showVideoOverlay", "GameHost.request == null").all { it in call })
    }

    @Test
    fun `up from an episode's buttons goes back to that episode`() {
        val strip = src("TvShowSeasonView.kt").substringAfter("fun TvSeasonStrip(").substringBefore("\n}")
        assertTrue("last = ep.id" in strip && "if (ep.id == last) Modifier.focusRequester(lastFocus)" in strip && "enter = " in strip)
    }

    @Test
    fun `the words stand still while the remote picks a line`() {
        val pane = src("desktop/OldPanes.kt").substringAfter("fun LyricsPane(").substringBefore("\n}")
        assertTrue("!picking" in pane && "picking = it.hasFocus" in pane)
    }
}
