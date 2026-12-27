package net.ssync.app.player.skins

import java.io.File
import net.ssync.player.skins.Skin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** the skins with a tv's remote: nothing they need a finger for, and never a remote that stands nowhere */
class TvSkinsTest {
    private val dir = "src/main/kotlin/net/ssync/app/player/"
    private fun src(name: String) = File("$dir$name").readText().replace("\r\n", "\n")
    private val players = mapOf("desktop" to "DesktopPlayer.kt", "pocket" to "PocketPlayer.kt", "rack" to "RackPlayer.kt")

    @Test
    fun `every skin that is the whole player has a place for the remote to start and come back to`() {
        val tv = src("skins/TvSkins.kt")
        assertEquals(Skin.WHOLE.toSet(), players.keys)
        for ((stage, file) in players) {
            assertTrue(stage, tv.contains("${file.removeSuffix(".kt")}("))
            val all = File(dir + stage).listFiles()!!.joinToString("\n") { it.readText() }
            assertTrue("$stage has a play key", all.contains(".playKey()"))
            assertTrue("$stage gives it back", src("$stage/$file").contains("PlayKeyAgain("))
        }
    }

    @Test
    fun `what a finger drags, a remote can turn`() {
        // a drag in a file with no step for a remote beside it is something a tv can't reach. the wheel has WheelRemote
        for (stage in players.keys) for (file in File(dir + stage).listFiles()!!) {
            val text = file.readText()
            val drags = Regex("drag\\(down\\.id\\)").findAll(text).count()
            val steps = Regex("\\bremote\\(grabs = ").findAll(text).count()
            assertTrue("${file.name}: $drags dragged, $steps for a remote", steps >= drags)
        }
        assertTrue(src("skins/SkinSeek.kt").contains("remote(grabs = false)"))
        assertTrue(src("pocket/PocketWheel.kt").contains("class WheelRemote"))
    }

    @Test
    fun `a dimmed page behind something open is not a place to stand`() {
        for (stage in players.keys) for (file in File(dir + stage).listFiles()!!)
            assertFalse(file.name, Regex("clickable\\([^\\n]*(\"Close\"\\)|null\\) \\{ \\})").containsMatchIn(file.readText()))
    }

    @Test
    fun `on the tv's page a skin's picture plays along and takes no keys`() {
        assertTrue(src("skins/TvSkins.kt").contains("touch = whole,"))
        for (file in File(dir + "skins").listFiles()!!.filter { it.name.startsWith("Stage") })
            assertFalse(file.name, file.readText().contains(".tap(scene.live,"))
    }

    @Test
    fun `a skin of paper still has its picture, on a sheet of its own`() {
        // the page is dark under its white words, so a light skin's background isn't drawn there: magazine had no cover at all
        assertTrue(src("TvMusicNowPlaying.kt").contains("TvPicture(stage, "))
        val sheet = src("skins/TvSkins.kt").substringAfter("internal fun TvPicture(").substringBefore("\n}\n")
        assertTrue(sheet.contains("if (!look.light) return SkinStage("))
        assertTrue(sheet.contains("SkinBackdrop(look, "))
    }

    @Test
    fun `right at the end of a line of choices stays in the line`() {
        assertTrue(src("skins/SkinPicker.kt").contains("Modifier.fillMaxWidth().ownLine().horizontalScroll("))
    }

    @Test
    fun `the remote keeps the row of skins while the page behind it changes`() {
        assertTrue(src("TvMusicNowPlaying.kt").contains("if (mine) runCatching { playPauseFocus.requestFocus() }"))
        assertTrue(src("AudioNowPlayingSheet.kt").contains("mine = !skins,"))
        assertTrue(src("skins/TvSkins.kt").contains("live = !picking"))
    }
}
