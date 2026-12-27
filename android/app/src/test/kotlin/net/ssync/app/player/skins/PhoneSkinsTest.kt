package net.ssync.app.player.skins

import net.ssync.player.skins.Skin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PhoneSkinsTest {
    private fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun `everything a skin can ask for is drawn, not the usual one in its place`() {
        // the first of each is what "else" draws
        val drawn = mapOf(
            Skin.STAGES to "skins/SkinScene.kt", Skin.SEEKS to "skins/SkinSeek.kt",
            Skin.FONTS to "skins/SkinLook.kt",
        )
        for ((names, file) in drawn) for (name in names.drop(1)) assertTrue("$name in $file", src(file).contains("\"$name\" -> "))
        val back = src("skins/SkinBackdrop.kt")
        for (name in Skin.BACKS - "flat") assertTrue(name, back.contains("\"$name\" -> "))
    }

    @Test
    fun `the picker offers each of them`() {
        val picker = src("skins/SkinPicker.kt")
        for (name in Skin.BACKS + Skin.SEEKS + Skin.FONTS) assertTrue(name, picker.contains("\"$name\" to \""))
    }

    @Test
    fun `a finger further up goes finer, and never past an end`() {
        assertEquals(0.6f, SeekFine.move(0.5f, 0.1f, 0f), 1e-6f)
        assertEquals(0.55f, SeekFine.move(0.5f, 0.1f, 1f), 1e-6f)
        assertEquals(0.5125f, SeekFine.move(0.5f, 0.1f, 4f), 1e-6f)
        val rates = listOf(-2f, 0f, 0.6f, 1.6f, 2.8f, 9f).map(SeekFine::rate)
        assertEquals("only ever slower", rates.sortedDescending(), rates)
        assertEquals(1f, SeekFine.move(0.95f, 0.4f, 0f), 0f)
        assertEquals(0f, SeekFine.move(0.05f, -0.4f, 0f), 0f)
    }

    @Test
    fun `the phone keeps every rare thing the tv has, in its More sheet`() {
        val sheet = src("AudioNowPlayingSheet.kt")
        assertTrue(sheet.contains("PhoneNowPlaying(coordinator, api, prefs, whole(moreActions(null, null)))"))
        assertTrue(sheet.contains("moreActions = moreActions({ showVolume = true }, { skins = true }),"))
        val phone = src("PhoneNowPlaying.kt")
        // the player's own five, and the way out of a sheet that a remote or Back would take
        for (action in listOf("c.toggleShuffle()", "c.skipPrevious()", "c.togglePlayPause()", "c.skipNext()", "c.cycleRepeatMode()", "BackHandler("))
            assertTrue(action, phone.contains(action))
    }
}
