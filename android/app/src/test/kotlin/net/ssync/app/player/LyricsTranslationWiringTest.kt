package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** the now playing lyrics (phone and tv) read bilingual files and keep the translation switch per device */
class LyricsTranslationWiringTest {

    private val src = File("src/main/kotlin/net/ssync/app/player/AudioNowPlayingSheet.kt").readText().replace("\r\n", "\n")

    @Test
    fun theSheetParsesWithTheSharedRules() {
        assertTrue(src.contains("remember(coordinator.lyricsText) { LyricsLrc.parse(coordinator.lyricsText) }"))
        assertFalse(src.contains("parseSyncedLyrics"))
    }

    @Test
    fun theSwitchIsRememberedOnThisDeviceAndOnlyShowsForBilingualFiles() {
        val view = src.substringAfter("internal fun SyncedLyricsView(").substringBefore("internal fun LyricTranslationSwitch(")
        assertTrue(view.contains("val showSubs = hasSubs && !prefs.hideLyricTranslation"))
        val button = File("src/main/kotlin/net/ssync/app/player/LyricsExtras.kt").readText().replace("\r\n", "\n").substringAfter("private fun fileTranslation(")
        assertTrue(button.contains("LyricsLrc.hasSubLines(lines) }) return null"))
        assertTrue(button.contains("PlayerDevicePrefs.update { it.copy(hideLyricTranslation = !it.hideLyricTranslation) }"))
        val sw = src.substringAfter("internal fun LyricTranslationSwitch(")
        assertTrue(sw.contains("""text = if (hidden) "Show translation" else "Hide translation","""))
        assertTrue(sw.contains(".dpadFocusable(CircleShape)"))
        val prefs = File("src/main/kotlin/net/ssync/app/player/PlayerDevicePrefs.kt").readText()
        assertTrue(prefs.contains("hideLyricTranslation = sp.getBoolean(KEY_HIDE_LYRIC_SUB, false)"))
        assertTrue(prefs.contains("putBoolean(KEY_HIDE_LYRIC_SUB, next.hideLyricTranslation)"))
    }
}
