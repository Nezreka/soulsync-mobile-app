package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * the tv player's focus (HudFocus.kt): the controls never come up with the
 * remote pointing at nothing, and hidden controls never hold it
 */
class HudFocusTest {
    private fun decide(
        hud: Boolean,
        rootHas: Boolean,
        rootSelf: Boolean = false,
        hudHas: Boolean = false,
        layer: Boolean = false,
        tv: Boolean = true,
    ) = HudFocusRules.decide(tv, hud, rootHas, rootSelf, hudHas, layer)

    @Test
    fun `controls up with the focus off the player go to play pause`() {
        // the mini player expanded, a new video over the page, a button that left
        assertEquals(HudFocusMove.CONTROLS, decide(hud = true, rootHas = false))
    }

    @Test
    fun `controls up with the picture holding the focus go to play pause`() {
        assertEquals(HudFocusMove.CONTROLS, decide(hud = true, rootHas = true, rootSelf = true))
    }

    @Test
    fun `focus already on the controls stays`() {
        assertEquals(HudFocusMove.NONE, decide(hud = true, rootHas = true, hudHas = true))
    }

    @Test
    fun `a pop-up over the picture keeps its focus with the controls up`() {
        // skip intro, up next, the stars: in the player, not the controls, not the picture
        assertEquals(HudFocusMove.NONE, decide(hud = true, rootHas = true))
    }

    @Test
    fun `hidden controls never hold the focus`() {
        assertEquals(HudFocusMove.ROOT, decide(hud = false, rootHas = true, hudHas = true))
    }

    @Test
    fun `controls hidden with the focus off the player come back to the picture`() {
        assertEquals(HudFocusMove.ROOT, decide(hud = false, rootHas = false))
    }

    @Test
    fun `controls hidden with the picture focused is fine`() {
        assertEquals(HudFocusMove.NONE, decide(hud = false, rootHas = true, rootSelf = true))
        assertEquals(HudFocusMove.NONE, decide(hud = false, rootHas = true))
    }

    @Test
    fun `an open sheet, panel or a leaving player is left alone`() {
        assertEquals(HudFocusMove.NONE, decide(hud = true, rootHas = false, layer = true))
        assertEquals(HudFocusMove.NONE, decide(hud = false, rootHas = true, hudHas = true, layer = true))
    }

    @Test
    fun `phones and tablets are left alone`() {
        assertEquals(HudFocusMove.NONE, decide(hud = true, rootHas = false, tv = false))
    }

    private fun src(name: String): String =
        File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")

    @Test
    fun `the player is wired to the keeper`() {
        val overlay = src("VideoPlayerOverlay.kt")
        assertTrue(overlay.contains("rootHasFocus = it.hasFocus"))
        assertTrue(overlay.contains(".hudFocusWatch { hudHasFocus = it }"))
        assertTrue(overlay.contains("HudGone { hudHasFocus = false }"))
        assertTrue(overlay.contains("TvHudFocusKeeper("))
        // every layer that holds the remote keeps the keeper off it
        val keeper = overlay.substring(overlay.indexOf("TvHudFocusKeeper("))
        val layers = keeper.substring(keeper.indexOf("layerOpen ="), keeper.indexOf("controls = playPauseFocus"))
        for (flag in listOf("leaving", "stillWatching", "showTracksSheet", "showSyncSheet", "showMorePanel", "reactOpen", "tvParty.open", "showChapters", "showTvInfo", "showTvReportDialog", "shareMomentAt", "GameHost.request")) {
            assertTrue("layerOpen lost $flag", layers.contains(flag))
        }
        // the shell says when the player is fading out, so the page keeps its focus
        assertTrue(src("PlayerShell.kt").contains("leaving = transition.targetState != androidx.compose.animation.EnterExitState.Visible"))
    }
}
