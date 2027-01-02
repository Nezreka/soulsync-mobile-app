package net.ssync.app.player

import net.ssync.player.BarButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PlayerBarWiringTest {
    private fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    private fun more(): List<TvPlayerAction> = tvMusicMoreActions(
        isTrack = true, showVisualizer = false, visualizerThemeLabel = "", sleepLabel = "Off", speedLabel = "1x", volume = 100, eqNow = "Flat",
        onAddToPlaylist = {}, onRadio = {}, onAdventure = {}, onDj = {}, ways = SongWays(album = {}, artist = {}, rate = null), together = null, onTogether = {},
        onVolume = null, onEq = {}, onToggleVisualizer = {}, onCycleTheme = {}, onSleep = {}, onSpeed = {}, onStartOver = {}, onInfo = {}, onReport = {}, onStop = {},
    )

    @Test
    fun `every button somebody can pick does something`() {
        val own = src("PhoneNowPlaying.kt").substringAfter("val does: (() -> Unit)? = when (button) {").substringBefore("else -> action?.onClick")
        val fromMore = more().mapNotNull { it.button }
        assertEquals("no two rows for one button", fromMore.size, fromMore.toSet().size)
        for (button in BarButton.entries) {
            assertTrue(button.name, own.contains("BarButton.${button.name} -> ") != (button in fromMore))
        }
    }

    @Test
    fun `what isn't in the row is in More`() {
        val left = src("PhoneNowPlaying.kt").substringAfter("fun notInTheRow(").substringBefore("\n}\n")
        for (button in BarButton.entries - more().mapNotNull { it.button }.toSet() - BarButton.VISUALS) {
            assertTrue(button.name, left.contains("BarButton.${button.name} -> "))
        }
        assertTrue("the visuals have a row of their own there", more().any { it.label == "Show the visualizer" })
    }

    @Test
    fun `the choice is kept`() {
        val prefs = src("PlayerDevicePrefs.kt")
        for (line in listOf("playerBar = sp.getString(KEY_PLAYER_BAR, null)", "putString(KEY_PLAYER_BAR, next.playerBar)", "soundLine = sp.getBoolean(KEY_SOUND_LINE, true)", "putBoolean(KEY_SOUND_LINE, next.soundLine)"))
            assertTrue(line, prefs.contains(line))
    }
}
