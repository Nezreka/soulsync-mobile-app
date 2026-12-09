package net.ssync.app.player

import net.ssync.app.player.WatchPartyText.Primary as P
import net.ssync.player.DetailEpisode
import net.ssync.player.DetailSeason
import net.ssync.player.ShowDetail
import net.ssync.player.ShowNextUp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** the watch party's words and rules (WatchPartyText.kt), as the tv room and start screen use them */
class WatchPartyTextTest {
    private val T = WatchPartyText

    @Test
    fun theRoomOpensOnTheOneThingToDoNext() {
        // the host in the lobby starts it
        assertEquals(P.START, T.primary("lobby", canStart = true, meReady = true, onMyBreak = false))
        // a guest who can't start says they're ready, then can take it back
        assertEquals(P.READY, T.primary("lobby", canStart = false, meReady = false, onMyBreak = false))
        assertEquals(P.UNREADY, T.primary("scheduled", canStart = false, meReady = true, onMyBreak = false))
        // a running party: join it where it is
        assertEquals(P.JOIN, T.primary("playing", canStart = false, meReady = false, onMyBreak = false))
        assertEquals(P.JOIN, T.primary("paused", canStart = true, meReady = true, onMyBreak = false))
        // my own break: I'm back comes first
        assertEquals(P.BACK_FROM_BREAK, T.primary("paused", canStart = true, meReady = true, onMyBreak = true))
        // a scheduled party opens on its countdown, never on Start
        assertEquals(P.WAIT_SCHEDULED, T.primary("scheduled", canStart = true, meReady = true, onMyBreak = false))
        assertEquals("Starts in 20 min", T.primaryLabel(P.WAIT_SCHEDULED, null, 0.0, 1_200.0, 0.0))
        assertEquals(P.CLOSE, T.primary("ended", canStart = true, meReady = true, onMyBreak = false))
    }

    @Test
    fun startingFollowsTheServersRule() {
        assertTrue(T.canStart(isHost = true, canControl = false, memberCount = 1, readyCount = 1, majorityReady = false))
        assertTrue(T.canStart(isHost = false, canControl = true, memberCount = 3, readyCount = 0, majorityReady = false))
        // a ready majority of two or more
        assertTrue(T.canStart(false, false, 3, 2, false))
        assertFalse(T.canStart(false, false, 4, 2, false))
        // alone and not the host: no majority of one
        assertFalse(T.canStart(false, false, 1, 1, true))
    }

    @Test
    fun finishTogetherStartsWhereYouGotTo() {
        assertEquals(2530.0, T.startPoint(2530.0, finished = false)!!, 0.0)
        assertNull(T.startPoint(12.0, finished = false))
        assertNull(T.startPoint(2530.0, finished = true))
        assertNull(T.startPoint(null, finished = false))
        assertEquals("Start for everyone at 42:10", T.primaryLabel(P.START, 2530.0, 0.0))
        assertEquals("Start for everyone", T.primaryLabel(P.START, null, 0.0))
        assertEquals("Join at 1:02:03", T.primaryLabel(P.JOIN, null, 3723.0))
        assertEquals("Where you left off (42:10)", T.fromHereLabel(2530.0))
    }

    @Test
    fun theRoomSaysWhatsHappening() {
        assertEquals("Waiting for others to join", T.roomHeadline("lobby", 1, 1, null, 0.0, 0.0, null))
        assertEquals("1 of 3 ready", T.roomHeadline("lobby", 3, 1, null, 0.0, 0.0, null))
        assertEquals("Everyone's ready", T.roomHeadline("lobby", 2, 2, null, 0.0, 0.0, null))
        assertEquals("Starts in 20 min", T.roomHeadline("scheduled", 1, 1, 1_200.0, 0.0, 0.0, null))
        assertEquals("Mia is on a break", T.roomHeadline("paused", 2, 2, null, 0.0, 90.0, "Mia"))
        assertEquals("Paused at 1:30", T.roomHeadline("paused", 2, 2, null, 0.0, 90.0, null))
        assertEquals("Playing now at 1:30", T.roomHeadline("playing", 2, 2, null, 0.0, 90.0, null))
    }

    @Test
    fun scheduledPartiesSayTheyInvite() {
        // api/player._tell_party_guests: a scheduled party invites everyone who may watch it
        assertTrue(T.createNote(30).contains("invite"))
        assertFalse(T.createNote(null).contains("invite"))
        assertEquals("Open the lobby", T.createLabel(null, false))
        assertEquals("Schedule it", T.createLabel(60, false))
        assertEquals(listOf("Now", "In 30 min", "In 1 hour", "In 2 hours"), T.SCHEDULES.map(T::whenLabel))
    }

    @Test
    fun membersAndBreaksInWords() {
        assertEquals("Host · Ready", T.memberState(ready = true, status = "joined", isHost = true, onBreak = false))
        assertEquals("Not ready yet", T.memberState(false, "joined", false, false))
        assertEquals("Coming", T.memberState(false, "rsvp", false, false))
        assertEquals("On a break", T.memberState(true, "joined", false, true))
        assertEquals("Sam (you)", T.memberName("Sam", you = true))
        assertEquals("Take a 5-min break", T.breakLabel(0, false))
        assertEquals("Break again in 8 min", T.breakLabel(450, false))
        assertFalse(T.breakEnabled(450, false))
        assertFalse(T.breakEnabled(0, true))
        // anyone pauses; resuming is the host's, an "anyone" room's, or the breaker's (parties.update_state)
        assertEquals("Pause for everyone" to true, T.pauseButton("playing", null, onMyBreak = false, isHost = false, canControl = false))
        assertEquals("I'm back, resume" to true, T.pauseButton("paused", "Mia", onMyBreak = true, isHost = false, canControl = false))
        assertEquals("Resume for everyone" to true, T.pauseButton("paused", "Mia", onMyBreak = false, isHost = true, canControl = true))
        assertEquals("Resume for everyone" to true, T.pauseButton("paused", null, onMyBreak = false, isHost = false, canControl = true))
        // a guest in a host-controls room: no dead Resume, it says who it's waiting on
        assertEquals("Waiting for Mia" to false, T.pauseButton("paused", "Mia", onMyBreak = false, isHost = false, canControl = false))
        assertEquals("The host resumes" to false, T.pauseButton("paused", null, onMyBreak = false, isHost = false, canControl = false))
    }

    @Test
    fun everyReactionHasAWord() {
        assertEquals(6, T.REACTIONS.size)
        T.REACTIONS.forEach { (emoji, word) ->
            assertTrue(emoji.isNotBlank())
            assertTrue(word.isNotBlank())
        }
    }

    @Test
    fun aShowBecomesTheEpisodeToWatchNext() {
        val base = MobilePartySeed("show", "7", "Severance", artwork = "/p", backdrop = "/b", showId = 7)
        val s1 = DetailSeason(seasonNumber = 1, episodes = listOf(DetailEpisode(101, 1, "Good News"), DetailEpisode(102, 2, "Half Loop")))
        // next up says resume episode 2 at 12 min
        val resume = ShowDetail(id = 7, title = "Severance", seasons = listOf(s1), nextUp = ShowNextUp(102, 1, 2, resume = true, viewOffsetMs = 720_000L))
        val r = WatchPartyText.episodeSeed(resume, base)!!
        assertEquals("episode", r.itemType)
        assertEquals("102", r.itemId)
        assertEquals("Severance · S1 E2", r.title)
        assertEquals("S1 E2 · Half Loop", r.subtitle)
        assertEquals(7, r.showId)
        assertEquals(720.0, r.startAtSec!!, 0.0)
        // nothing watched: the first owned episode, from its start
        val fresh = WatchPartyText.episodeSeed(ShowDetail(id = 7, title = "Severance", seasons = listOf(s1)), base)!!
        assertEquals("101", fresh.itemId)
        assertNull(fresh.startAtSec)
        // no episodes at all: nothing to play
        assertNull(WatchPartyText.episodeSeed(ShowDetail(id = 7, title = "Severance"), base))
    }

    @Test
    fun reactionsCoolDownAfterFiveInFourSeconds() {
        val l = ReactionLimiter()
        repeat(5) { assertTrue(l.tryReact(1_000L + it)) }
        assertFalse(l.tryReact(1_010L))
        assertTrue(l.cooling(1_020L))
        // the window and the cooldown pass
        assertTrue(l.tryReact(6_000L))
    }

    @Test
    fun aStartPointIsRememberedUntilTheStart() {
        PartyStartPoints.remember("p1", 300.0)
        assertEquals(300.0, PartyStartPoints.of("p1")!!, 0.0)
        PartyStartPoints.forget("p1")
        assertNull(PartyStartPoints.of("p1"))
        PartyStartPoints.remember("p2", null)
        assertNull(PartyStartPoints.of("p2"))
    }

    @Test
    fun theRoomNeverMovesTheFocusOntoStartFromUnderSomeone() {
        // opening lands on the main button
        assertTrue(T.refocusMain(firstLanding = true, mainHadFocus = false, msSinceOwnPress = 99_999L))
        // a guest on Haha when a ready majority turns the main button into Start: stays put
        assertFalse(T.refocusMain(firstLanding = false, mainHadFocus = false, msSinceOwnPress = 60_000L))
        // the focus was on it already, or this device just pressed something
        assertTrue(T.refocusMain(false, mainHadFocus = true, msSinceOwnPress = 60_000L))
        assertTrue(T.refocusMain(false, mainHadFocus = false, msSinceOwnPress = 800L))
        assertFalse(T.refocusMain(false, mainHadFocus = false, msSinceOwnPress = -5L))
    }

    @Test
    fun startingForEveryoneAsksUnlessYoureTheHostOfAnOpenRoom() {
        assertFalse(T.startAsksFirst(isHost = true, status = "lobby"))
        assertTrue(T.startAsksFirst(isHost = false, status = "lobby"))
        assertTrue(T.startAsksFirst(isHost = true, status = "scheduled"))
        // the 15-minute auto-open turns the countdown into Start under the focus: still asks
        assertTrue(T.startAsksFirst(isHost = true, status = "lobby", wasScheduled = true))
    }

    @Test
    fun controlWordsMatchThePhone() {
        assertEquals("Host controls", T.controlLabel("host"))
        assertEquals("Anyone controls", T.controlLabel("everyone"))
    }
}
