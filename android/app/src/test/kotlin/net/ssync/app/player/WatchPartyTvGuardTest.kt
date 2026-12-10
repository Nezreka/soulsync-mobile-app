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
        assertTrue(room.contains("LaunchedEffect(primary) {\n        val firstLanding = !landedOnce"))
        assertTrue(room.contains("        landFocus(first) { landed }"))
        assertTrue(room.contains("onClick = a.primary,\n                primary = true,"))
        val panel = src("TvPartyPanel.kt")
        assertTrue(panel.contains("LaunchedEffect(landNonce) {"))
        assertTrue(panel.contains("            landFocus(first) { landed }"))
        assertTrue(panel.contains("LaunchedEffect(Unit) { landFocus(leave) { landed } }"))
        assertTrue(src("TvPartyParts.kt").contains("landFocus(field) { fieldFocused }"))
    }

    @Test
    fun backStepsOutThenCloses() {
        // every tv party screen is its own window: Back is its dismiss, and the
        // start screen steps out of the picker before closing
        val start = src("TvPartyStart.kt")
        assertTrue(start.contains("                picking && c.picked != null -> picking = false"))
        // a show being looked up from the picker goes back to the picker, not out
        assertTrue(start.contains("                resolving && resolvingFromPicker -> {"))
        assertTrue(start.contains("choose(seed, fromPicker = false)"))
        assertTrue(start.contains("                else -> onDismiss()"))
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
        // a disabled button keeps the focus (greying out under it used to drop it) and OK does nothing
        assertFalse(button.contains("canFocus = enabled"))
        assertTrue(button.contains("onClick = { if (enabled) onClick() }"))
    }

    @Test
    fun theVideoUsesThePanelOnATv() {
        val v = src("VideoPlayerOverlay.kt")
        // the touch dock sat over the deck where no arrow reached it
        assertTrue(v.contains("visible = hudVisible && !isTv,"))
        assertTrue(v.contains("if (chatOpen && liveParty != null && !isTv) {"))
        assertTrue(v.contains("actions.party?.let { CinemaPill(icon = Icons.Default.Groups, label = \"Party\", onClick = it::show, focusRequester = it.focus) }"))
        assertTrue(v.contains("if (tvParty?.open == true) {\n            TvPartyPanel("))
        assertTrue(v.contains("CreditsLeaveTv(onLeaveParty, onStay)"))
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

    @Test
    fun theRoomOnlyRefocusesItsMainButtonByTheRule() {
        // M2: never pulled onto Start because the room changed (WatchPartyText.refocusMain)
        val room = src("TvPartyRoom.kt")
        assertTrue(room.contains("if (!WatchPartyText.refocusMain(firstLanding, mainFocused, System.currentTimeMillis() - a.ownPressAt())) return@LaunchedEffect"))
        assertTrue(room.contains("        ownPressAt = System.currentTimeMillis()"))
        // a guest's start and a scheduled party's Start now ask first
        assertTrue(room.contains("WatchPartyText.Primary.START -> if (WatchPartyText.startAsksFirst(p.isHost, p.status, p.scheduledFor != null)) confirmStart = true else start(p)"))
        // a focused button that leaves hands the focus on: the main button, or Say something when that's Start
        assertTrue(room.contains("if (columnHad && !st.hasFocus) lostNonce++"))
        // the column is a focus group (a move between buttons never reads as lost),
        // and the rescue checks the focus is really gone before it pulls it back
        assertTrue(room.contains("columnHad = st.hasFocus\n            }\n            .focusGroup(),"))
        assertTrue(room.contains("if (columnHad) return@LaunchedEffect"))
        assertTrue(room.contains("landFocus(if (currentPrimary == WatchPartyText.Primary.START) safe else first) { columnHad }"))
        assertTrue(room.contains("PartyTvButton(\"Say something\", onClick = a.say, icon = Icons.Default.Chat, focusRequester = safe)"))
        // Shuffle doesn't come and go with a ready majority
        assertTrue(room.contains("if (p.isHost || p.controlMode == \"everyone\") PartyTvButton(\"Shuffle lobby music\""))
    }

    @Test
    fun theVideosPartyPanelStaysOutOfThePlayersFunctions() {
        val v = src("VideoPlayerOverlay.kt")
        // the pill and panel state lives in TvPartyPill; the controls stay up while it's open
        assertTrue(v.contains("val tvParty = remember(item.itemId) { TvPartyPill() }"))
        assertTrue(v.contains("!showMorePanel && !tvParty.open) {"))
        assertFalse(v.contains("tvPartyOpen"))
        // play/pause on the remote reaches the player from the panel's window
        assertTrue(v.contains("playerKeys = ::onMediaKey,"))
        assertTrue(src("TvPartyPanel.kt").contains("MediaKeys.isPlayPauseKey(ev.nativeKeyEvent.keyCode) && onMediaKey(ev.nativeKeyEvent)"))
        // a tv's credits card survives a sync seek
        assertTrue(v.contains("            if (isTv) creditsUp else videoEnded, liveParty, isTv,"))
        // one title's card never sits over the next episode, and its buttons hand the focus back first
        assertTrue(v.contains("var creditsUp by remember(partyId, playingItemId) { mutableStateOf(false) }"))
        assertTrue(v.contains("            returnFocus()\n            creditsUp = false"))
        assertTrue(v.contains("returnFocus = releaseChipFocus,"))
        // a break only moves the panel's focus once it has really started
        val panel = src("TvPartyPanel.kt")
        assertTrue(panel.contains("LaunchedEffect(onMyBreak) { if (onMyBreak) landNonce++ }"))
        assertTrue(panel.contains("takeBreak = a.takeBreak,"))
    }

    @Test
    fun chatFromTheVideoPostsOnTheLayersScope() {
        // the prompt's own scope went with it the moment Send closed it
        assertTrue(src("VideoPlayerOverlay.kt").contains("PartyChatPrompt(partyId, api, scope, onDone = { tvSaying = false }) { id -> seenIds += id }"))
        assertFalse(src("TvPartyPanel.kt").substringAfter("internal fun PartyChatPrompt(").substringBefore("@Composable").contains("rememberCoroutineScope"))
    }

    @Test
    fun systemNotesAreNotBubbles() {
        assertTrue(src("TvPartyRoom.kt").contains("m.kind == \"reaction\" || (m.kind != \"system\" && body.startsWith(\"🚽\"))"))
        assertTrue(src("VideoPlayerOverlay.kt").contains("m.kind == \"reaction\" || (m.kind != \"system\" && (body in PARTY_REACTION_EMOJIS"))
    }

    @Test
    fun theStartPointGoesToTheServer() {
        assertTrue(src("TvPartyStart.kt").contains("startAtSec = sel.startAtSec?.takeIf { c.fromHere },"))
        // the phone sends it only for the pick its choice row was shown for
        assertTrue(src("WatchPartyAndWatchingScreen.kt").contains("startAtSec = sel0.startAtSec?.takeIf { fromHere },"))
    }
}
