package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * the watch party on a tv is for the remote (Boulder, Dec 8: the phone's
 * sheets opened on the tv and nothing in them was usable). these guard the
 * key and focus rules in the tv party files.
 */
class WatchPartyTvGuardTest {
    private val dir = File("src/main/kotlin/net/ssync/app/player")
    private fun src(name: String) = File(dir, name).readText().replace("\r\n", "\n")
    private val tvFiles = listOf("TvPartyStart.kt", "TvPartyRoom.kt", "TvPartyPanel.kt", "TvPartyParts.kt")

    @Test
    fun theTvGetsItsOwnScreensNotThePhoneSheets() {
        val w = src("WatchPartyAndWatchingScreen.kt")
        assertTrue(w.contains("if (showCreate && isTv) {\n        TvPartyStartScreen("))
        assertTrue(w.contains("if (openId != null && isTv) {\n        TvPartyRoom("))
    }

    @Test
    fun everyScreenOpensWithFocusOnItsMainAction() {
        // the start screen on Open the lobby, the room on its primary, the picker on a poster,
        // the panel on its first button, a prompt on its field, the credits on Leave
        val start = src("TvPartyStart.kt")
        assertTrue(start.contains("landFocus(open) { openFocused }"))
        assertTrue(start.contains("focusRequester = open"))
        assertTrue(start.contains("landFocus(if (items.isEmpty()) searchFocus else first) { landed }"))
        val room = src("TvPartyRoom.kt")
        assertTrue(room.contains("LaunchedEffect(primary) {\n        landed = false\n        landFocus(first) { landed }"))
        assertTrue(room.contains("onClick = a.primary,\n                primary = true,"))
        val panel = src("TvPartyPanel.kt")
        assertTrue(panel.contains("LaunchedEffect(Unit) { landFocus(first) { landed } }"))
        assertTrue(panel.contains("LaunchedEffect(Unit) { landFocus(leave) { landed } }"))
        assertTrue(src("TvPartyParts.kt").contains("landFocus(field) { fieldFocused }"))
    }

    @Test
    fun backStepsOutThenCloses() {
        // every tv party screen is its own window: Back is its dismiss, and the
        // start screen steps out of the picker before closing
        val start = src("TvPartyStart.kt")
        assertTrue(start.contains("PartyTvLayer(onBack = { if (picking && c.picked != null) picking = false else onDismiss() })"))
        assertTrue(src("TvPartyRoom.kt").contains("PartyTvLayer(onBack = onDismiss)"))
        assertTrue(src("TvPartyPanel.kt").contains("AdaptiveTvSheet(onDismissRequest = a.close"))
        assertTrue(src("TvPartyParts.kt").contains("PartyTvLayer(onBack = onCancel)"))
    }

    @Test
    fun noTextFieldTheRemoteWalksInto() {
        // typing only in the prompt, which has its own Done and Cancel
        tvFiles.filter { it != "TvPartyParts.kt" }.forEach { f ->
            assertFalse("$f has a text field", src(f).contains("TextField("))
        }
        assertEquals(1, Regex("OutlinedTextField\\(").findAll(src("TvPartyParts.kt")).count())
    }

    @Test
    fun everyFocusStopHasWords() {
        // the buttons and choices take a label; an icon never stands alone
        tvFiles.forEach { f ->
            val s = src(f)
            assertFalse("$f has an icon-only button", s.contains("IconButton("))
            Regex("""PartyTvButton\(\s*(?:label\s*=\s*)?([^,]+),""").findAll(s).forEach { m ->
                val label = m.groupValues[1].trim()
                assertTrue("$f: blank label $label", label != "\"\"")
            }
        }
    }

    @Test
    fun theFocusLookComesBeforeTheClick() {
        // the repo's rule: focus look first, then the clickable, with no ripple on a tv
        val parts = src("TvPartyParts.kt")
        val button = parts.substringAfter("internal fun PartyTvButton(").substringBefore("@Composable")
        assertTrue(button.indexOf(".tvFocusFill(") < button.indexOf(".dpadFocusable("))
        assertTrue(button.indexOf(".dpadFocusable(") < button.indexOf(".clickable("))
        assertTrue(button.contains("indication = null"))
        // a disabled button isn't a stop the remote lands on and nothing happens
        assertTrue(button.contains("focusProperties { canFocus = enabled }"))
    }

    @Test
    fun theVideoUsesThePanelOnATv() {
        val v = src("VideoPlayerOverlay.kt")
        // the touch dock sat over the deck where no arrow reached it
        assertTrue(v.contains("visible = hudVisible && !isTv,"))
        assertTrue(v.contains("if (chatOpen && liveParty != null && !isTv) {"))
        assertTrue(v.contains("actions.openParty?.let { CinemaPill(icon = Icons.Default.Groups, label = \"Party\", onClick = it) }"))
        assertTrue(v.contains("if (isTv && tvPanelOpen) {\n            TvPartyPanel("))
        assertTrue(v.contains("CreditsLeaveTv(onLeaveParty)"))
    }

    @Test
    fun aShowOrEpisodePageStartsAPartyTheServerTakes() {
        // the server plays movies, episodes and youtube: a show resolves to its next episode
        assertEquals(setOf("movie", "episode", "youtube"), WatchPartyText.PARTY_TYPES)
        assertTrue(src("WatchPartyAndWatchingScreen.kt").contains("val sel = resolvePartySeed(api, sel0)"))
        assertTrue(src("TvShowSeasonView.kt").contains("onClick = { onStartWatchParty(ep) }"))
        assertTrue(src("MoviesAndTvScreens.kt").contains("onStartEpisodeParty = { ep, sNum ->"))
    }

    @Test
    fun startSendsTheFinishTogetherPoint() {
        assertTrue(src("TvPartyRoom.kt").contains("action = \"start\", position = PartyStartPoints.of(p.id)"))
        assertTrue(src("WatchPartyAndWatchingScreen.kt").contains("action = \"start\", position = PartyStartPoints.of(p.id)"))
    }
}
