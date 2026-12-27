package net.ssync.app.player.pocket

import java.io.File
import net.ssync.player.pocket.PocketMenu
import net.ssync.player.skins.Skin
import net.ssync.player.skins.SkinShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PocketWiringTest {
    private fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")
    private val hands = src("pocket/PocketHands.kt")

    @Test
    fun `it can do everything the usual player can`() {
        for (action in listOf("c.toggleShuffle()", "c.skipPrevious()", "c.togglePlayPause()", "c.skipNext()", "c.cycleRepeatMode()", "c.seekTo(", "c.playFromQueue(", "p.onDismiss()", "p.onLike?.invoke()", "p.onCast?.invoke()", "ways.onSkins()", "ways.onLeave()"))
            assertTrue(action, hands.contains(action))
        // what comes under More some day is under This Song or Settings: two lists, and nothing is in neither
        assertTrue(hands.contains("p.more.filter { it.icon !in SOUND && it.icon !in VIEW }"))
        assertTrue(hands.contains("p.more.filter { it.icon in SOUND }"))
        assertTrue(src("pocket/PocketPlayer.kt").contains("BackHandler("))
    }

    @Test
    fun `every line of its menus leads somewhere`() {
        val made = Regex("PocketRow\\(\"\\\$\\{DO\\}([a-z]+)\"").findAll(hands).map { it.groupValues[1] }.toSet()
        val known = Regex("^ {12}\"([a-z]+)\" ->", RegexOption.MULTILINE).findAll(hands.substringAfter("private fun act(")).map { it.groupValues[1] }.toSet()
        assertTrue("$made", made.size >= 6)
        assertEquals(made, known)
        assertEquals("music opens lists the server knows", 5, PocketMenu.MUSIC_ROWS.size)
    }

    @Test
    fun `its files are where the downloads are`() {
        assertTrue(hands.contains("\"soulsync_offline\""))
        assertTrue(src("OfflineDownloads.kt").contains("File(app.filesDir, \"soulsync_offline\")"))
    }

    @Test
    fun `both kinds of glass are on the shelf`() {
        val pockets = SkinShelf.ALL.filter { it.stage == "pocket" }
        assertTrue(pockets.any { it.font == "mono" } && pockets.any { it.font != "mono" })
        assertTrue("pocket" in Skin.WHOLE)
    }
}
