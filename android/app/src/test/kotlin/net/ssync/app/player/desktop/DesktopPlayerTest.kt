package net.ssync.app.player.desktop

import java.io.File
import net.ssync.player.skins.Skin
import net.ssync.player.skins.SkinShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopPlayerTest {
    private fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun `it has every key the usual player has`() {
        val desk = src("desktop/DesktopPlayer.kt")
        for (action in listOf("c.toggleShuffle()", "c.skipPrevious()", "c.togglePlayPause()", "c.skipNext()", "c.cycleRepeatMode()", "c.startOverAudio()", "c.cycleSpeed()", "p.onDismiss", "p.onLike", "p.onCast", "p.onSleep", "ways.onSkins", "ways.onVisuals", "ways.onLeave", "BackHandler("))
            assertTrue(action, desk.contains(action))
        // whatever comes under More some day lands in one of its menus: two lists, and the rest
        assertTrue(desk.contains("p.more.filter { it.icon !in sound && it.icon !in view }"))
        assertTrue(desk.contains("p.more.filter { it.icon in sound }"))
    }

    @Test
    fun `the player steps aside for a skin that is all of it`() {
        val phone = src("PhoneNowPlaying.kt")
        assertTrue(phone.contains("skin.stage in Skin.WHOLE -> Whole("))
        assertTrue("the classic one still comes first lying down", phone.indexOf("classic -> ClassicPlayer(") < phone.indexOf("skin.stage in Skin.WHOLE ->"))
        // one that isn't named there would come up as the desktop
        for (stage in Skin.WHOLE - "desktop") assertTrue(stage, phone.contains("skin.stage == \"$stage\""))
        assertFalse(SkinShelf.DEFAULT.stage in Skin.WHOLE)
    }

    @Test
    fun `its letters ship with their licence`() {
        val fonts = File("src/main/assets/fonts")
        for (f in listOf("pixel.ttf", "pixel-bold.ttf", "LICENSE.txt")) assertTrue(f, File(fonts, f).length() > 100)
    }

    @Test
    fun `an icon is as wide in every row`() {
        // one row a dot short is a crash the first time it's drawn
        val rows = Regex("OldIcon\\(([^)]*)\\)").findAll(src("desktop/OldIcons.kt")).map { m -> Regex("\"([^\"]*)\"").findAll(m.groupValues[1]).map { it.groupValues[1] }.toList() }.toList()
        assertTrue("${rows.size}", rows.size > 25)
        for (r in rows) assertEquals(r.first(), 1, r.map { it.length }.toSet().size)
    }
}
