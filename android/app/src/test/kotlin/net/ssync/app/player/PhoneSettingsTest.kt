package net.ssync.app.player

import net.ssync.pairing.codeTileWidth
import net.ssync.player.LinkStanding
import net.ssync.player.PlayerSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** the phone's settings: a list, and a page for each line of it */
class PhoneSettingsTest {
    private fun src(name: String) = listOf("src/main/kotlin/net/ssync/app/player/$name", "app/src/main/kotlin/net/ssync/app/player/$name")
        .map { java.io.File(it) }.first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun `every page is in the list, once`() {
        val shown = phoneSettings(hears = true, demo = false).flatMap { it.second }
        assertEquals(PhoneSettings.entries.toSet(), shown.toSet())
        assertEquals(shown.size, shown.toSet().size)
        PhoneSettings.entries.forEach { assertTrue(it.name, it.label.isNotBlank() && it.about.isNotBlank()) }
    }

    @Test
    fun `a page that can't work isn't offered`() {
        fun has(p: PhoneSettings, hears: Boolean, demo: Boolean) = phoneSettings(hears, demo).any { p in it.second }
        assertFalse(has(PhoneSettings.HEAR, hears = false, demo = false))
        assertFalse(has(PhoneSettings.LINK, hears = true, demo = true))
        assertTrue(has(PhoneSettings.LINK, hears = false, demo = false))
    }

    /** the two layouts are put together by hand: neither may lose a setting the other has */
    @Test
    fun `the phone and the tv have the same settings`() {
        val setting = Regex("""\b(\w+(?:Setting|Settings|Card|Rows|Section))\(""")
        fun used(file: String, from: String) = setting.findAll(src(file).substringAfter(from)).map { it.groupValues[1] }.toSet()
        val tv = used("SettingsScreen.kt", "private fun LazyListScope.settingsOf(") - setOf("SettingsCard", "PlaybackCard", "VideoCard", "MusicCard")
        val phone = used("PhoneSettings.kt", "private fun LazyListScope.settingsOf(") - setOf("PhoneSettingsCard")
        assertEquals("only a tv has a hero to preview", setOf("HomePreviewsSetting"), tv - phone)
        assertEquals("a phone's own", setOf("PlayerBarSetting", "WeatherCard", "HearOutsideRows"), phone - tv - setOf("hasMusicSettings"))
    }

    @Test
    fun `the app's own arrow goes back to the list first`() {
        val shell = src("PlayerShell.kt")
        assertTrue(shell.contains("showBack = backStack.size > 1 || PageInPage.back != null"))
        assertTrue(shell.contains("onBack = { PageInPage.back?.invoke() ?: popBack() }"))
        assertFalse("a second arrow under it", src("PhoneSettings.kt").contains("ArrowBack"))
    }

    @Test
    fun `which screens a card is about reads as words`() {
        assertEquals("On all your screens", scopeInWords("ALL SCREENS"))
        assertEquals("Only on this device", scopeInWords("THIS PHONE"))
        assertEquals("3 open", scopeInWords("3 OPEN"))
        assertEquals("", scopeInWords(""))
    }

    @Test
    fun `an older server's music card stays away`() {
        assertFalse(hasMusicSettings(PlayerSettings()))
        assertTrue(hasMusicSettings(PlayerSettings(loudnessMode = "off")))
        assertTrue(hasMusicSettings(PlayerSettings(playMissingSongs = false)))
    }

    @Test
    fun `a phone that may not link says why`() {
        val may = LinkStanding(available = true, allowed = true, proof = "pin")
        assertNull(whyNot(may))
        assertNull(whyNot(may.copy(proof = null)))
        assertEquals("Ask Theo.", whyNot(may.copy(allowed = false, words = "Ask Theo.")))
        assertTrue(whyNot(may.copy(allowed = false, words = null))!!.contains("admin"))
        assertTrue(whyNot(may.copy(available = false, words = " "))!!.contains("isn't available"))
        assertTrue(whyNot(may.copy(proof = "browser"))!!.contains("web player"))
    }

    /** an upright phone showed five of the six letters */
    @Test
    fun `the whole short code fits on an upright phone`() {
        // 320, 360, 393 and 412 dp wide, less the page's and the card's edges
        listOf(240f, 280f, 313f, 332f).forEach { room ->
            val tile = codeTileWidth(room, letters = 6, gap = 5f, most = 50f)
            assertTrue("$room: $tile", tile * 6 + 5 * 6 + 14 <= room + 0.01f)
            assertTrue("$room: big enough to read", tile >= 30f)
        }
        assertEquals("a tv keeps its size", 50f, codeTileWidth(500f, 6, 8f, 50f), 0.01f)
        assertEquals(0f, codeTileWidth(10f, 6, 8f, 50f), 0.01f)
    }
}
