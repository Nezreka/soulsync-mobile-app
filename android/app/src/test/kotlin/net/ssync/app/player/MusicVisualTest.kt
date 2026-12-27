package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings, "Music visuals": the same choice as in the player, and kept */
class MusicVisualTest {
    private fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun whoNeverChoseGetsTheCover() {
        assertEquals(MusicVisual.COVER, MusicVisual.read(null, null))
        // the old default, written for everybody
        assertEquals(MusicVisual.COVER, MusicVisual.read(null, "aurora"))
        assertEquals(MusicVisual.COVER, MusicVisual.read(null, "off"))
        assertNull(MusicVisual.of(DeviceDisplayPrefs()))
    }

    @Test
    fun anOldChoiceBecomesTheOneClosestToIt() {
        assertEquals("barscope", MusicVisual.read(null, "bars"))
        assertEquals("waves", MusicVisual.read(null, "wave"))
        assertEquals("bloom", MusicVisual.read(null, "pulse"))
        assertEquals("nebula", MusicVisual.read(null, "ambient"))
        // once chosen here, the old one says nothing. Aurora is a real choice now
        assertEquals("aurora", MusicVisual.read("aurora", "bars"))
        assertEquals("cover", MusicVisual.read("cover", "bars"))
        assertEquals("cover", MusicVisual.read("gone", "bars"))
    }

    @Test
    fun settingsListsTheCoverAndEveryVisualizerOnce() {
        val ids = MusicVisual.CHOICES.map { it.first }
        assertEquals(listOf("cover") + DesktopVisualizerTheme.entries.map { it.id }, ids)
        assertEquals(18, ids.toSet().size)
        // each one shows what it says
        MusicVisual.CHOICES.drop(1).forEach { (id, label) ->
            assertEquals(label, MusicVisual.of(MusicVisual.pick(DeviceDisplayPrefs(), id))!!.label)
        }
    }

    @Test
    fun steppingInThePlayerChangesTheChoice() {
        var p = MusicVisual.pick(DeviceDisplayPrefs(), "scope")
        val seen = DesktopVisualizerTheme.entries.map {
            p = MusicVisual.stepped(p)
            p.musicVisual
        }
        assertEquals(DesktopVisualizerTheme.entries.map { it.id }.toSet(), seen.toSet())
        assertEquals("scope", p.musicVisual)
    }

    @Test
    fun theVisualizerComesBackAfterTheCover() {
        val vinyl = MusicVisual.pick(DeviceDisplayPrefs(), "vinyl")
        val cover = MusicVisual.toggled(vinyl)
        assertEquals("cover", cover.musicVisual)
        assertEquals("vinyl", MusicVisual.toggled(cover).musicVisual)
        // never one yet: the first
        assertEquals("barscope", MusicVisual.toggled(DeviceDisplayPrefs()).musicVisual)
    }

    @Test
    fun thePlayerReadsAndWritesTheSettingItself() {
        val sheet = src("AudioNowPlayingSheet.kt")
        assertTrue(sheet.contains("val showVisualizer = MusicVisual.of(prefs) != null"))
        assertTrue(sheet.contains("PlayerDevicePrefs.update(MusicVisual::toggled)"))
        assertTrue(sheet.contains("PlayerDevicePrefs.update(MusicVisual::stepped)"))
        assertFalse(sheet.contains("mutableStateOf(DesktopVisualizerTheme"))
        val prefs = src("PlayerDevicePrefs.kt")
        assertTrue(prefs.contains("putString(KEY_VISUAL, next.musicVisual)"))
        assertTrue(prefs.contains("musicVisual = MusicVisual.read(sp.getString(KEY_VISUAL, null), sp.getString(KEY_OLD_VISUAL, null))"))
        assertTrue(src("SettingsScreen.kt").contains("updateDevice { MusicVisual.pick(it, id) }"))
    }
}
