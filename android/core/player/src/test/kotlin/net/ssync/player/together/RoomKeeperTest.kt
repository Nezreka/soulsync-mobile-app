package net.ssync.player.together

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.runBlocking
import net.ssync.player.SocialProfileRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** a phone in a room, on a clock of its own. the cases are the web player's (listening.test.ts) */
class RoomKeeperTest {
    private var wall = 1_700_000_000_000L
    private val said = mutableListOf<String>()

    /** the server's half, as core/player/listening.py answers */
    private inner class Server(var songs: List<PartySong>, host: Boolean, position: Double = 0.0) : RoomServer {
        val asked = mutableListOf<String>()
        var rev = 1
        var gone = false
        var offline = false
        var refuses: String? = null
        var suggestions = emptyList<PartySong>()

        /** its clock runs this far ahead of the phone's */
        private fun clock() = wall / 1000.0 + 40
        var party = ListeningParty(
            id = "room", itemType = "track", title = "Friday", status = "playing", position = position, positionAt = clock(),
            isHost = host, music = PartyMusic(songId = songs.first().id, canAdd = if (host) "yes" else "suggest"),
        )

        fun on(id: Int, position: Double = 0.0, status: String = "playing", wait: Double = 0.0) {
            party = party.copy(status = status, position = position, positionAt = clock() + wait, music = party.music!!.copy(songId = id))
        }

        private fun answer(known: Int? = null): RoomReply<ListeningParty> = when {
            offline -> RoomReply.Unreachable
            gone -> RoomReply.No(404, "Watch party not found.")
            else -> RoomReply.Ok(
                party.copy(
                    serverNow = clock(),
                    music = party.music!!.copy(rev = rev, songs = songs.takeIf { known != rev }, suggestions = suggestions.takeIf { known != rev }),
                ),
            )
        }

        private fun did(what: String): RoomReply<ListeningParty> {
            asked += what
            return refuses?.let { RoomReply.No(400, it) } ?: answer()
        }

        override suspend fun list() = RoomReply.Ok(listOf(party))
        override suspend fun get(id: String, rev: Int?) = answer(rev)
        override suspend fun start(what: RoomStart) = did("start ${what.tracks} ${what.index} ${what.seconds.toInt()}")
        override suspend fun join(id: String) = did("join")
        override suspend fun leave(id: String): RoomReply<Unit> { asked += "leave"; return RoomReply.Ok(Unit) }
        override suspend fun end(id: String): RoomReply<Unit> { asked += "end"; return RoomReply.Ok(Unit) }
        override suspend fun steer(id: String, action: String, seconds: Double?, song: Int?): RoomReply<ListeningParty> {
            if (refuses == null) {
                val on = party.music!!.songId!!
                when (action) {
                    "pause" -> on(on, seconds ?: 0.0, "paused")
                    "resume" -> on(on, party.position, wait = 2.0)
                    "seek" -> on(on, seconds ?: 0.0, party.status)
                    "next" -> on(songs[songs.indexOfFirst { it.id == on } + 1].id)
                    "song" -> on(song!!)
                }
            }
            return did(listOfNotNull(action, seconds?.roundToInt(), song).joinToString(" "))
        }
        override suspend fun rules(id: String, adds: PartyAdds?, everyoneSteers: Boolean?, jukebox: Boolean?): RoomReply<ListeningParty> {
            if (jukebox != null) hear(if (jukebox) "host" else "all", true)
            return did("rules ${adds?.key} $everyoneSteers $jukebox")
        }
        override suspend fun playHere(id: String): RoomReply<ListeningParty> {
            hear("host", true)
            return did("here")
        }

        /** a jukebox, playing on this device or on another */
        fun hear(sound: String?, here: Boolean) {
            party = party.copy(music = party.music!!.copy(sound = sound, plays = here))
        }
        override suspend fun add(id: String, tracks: List<Int>, where: RoomWhere): RoomReply<RoomAdded> = when (val a = did("add $tracks ${where.key}")) {
            is RoomReply.Ok -> RoomReply.Ok(RoomAdded(a.data, suggested = party.music!!.canAdd == "suggest"))
            is RoomReply.No -> a
            RoomReply.Unreachable -> RoomReply.Unreachable
        }
        override suspend fun change(id: String, song: Int, act: SongAct, before: Int?) = did(listOfNotNull(act.key, song, before).joinToString(" "))
        override suspend fun say(id: String, text: String): RoomReply<Unit> { asked += "say $text"; return RoomReply.Ok(Unit) }
        override suspend fun putOut(id: String, guest: Int) = did("put out $guest")
        override suspend fun invite(id: String, people: List<Int>): RoomReply<Unit> { asked += "invite $people"; return if (gone) RoomReply.No(404, "") else RoomReply.Ok(Unit) }
    }

    /** plays the room's queue like the real one: on to the next by itself, nothing instant */
    private inner class Player : RoomPlayer {
        var list = emptyList<PartySong>()
        var at = -1
        var seconds = 0.0
        var speed = 1f
        var plays = false
        var loads = 0
        var queues = 0
        var other = false
        /** it's another song than the room's, so that one has to stop for it */
        var another = false
        var refusesToPlay = false
        var deadFile: Int? = null
        var out = 0
        var dead = false
        val song get() = list.getOrNull(at)

        override fun now() = RoomPlayer.Now(
            song = if (other) null else song?.id,
            state = if (dead || (at < 0 && !other)) RoomState.IDLE else if (plays) RoomState.PLAYING else RoomState.PAUSED,
            seconds = seconds,
            length = song?.seconds ?: 0.0,
        )

        override fun queue(songs: List<PartySong>, on: PartySong?) {
            queues++
            if (another) {
                another = false
                plays = false
                other = false
                seconds = 0.0
                list = songs.filter { it.mayPlay }
                at = list.indexOfFirst { it.id == on?.id }.coerceAtLeast(0)
                return
            }
            val was = song?.id
            val playing = other
            list = songs.filter { it.mayPlay }
            at = list.indexOfFirst { it.id == (if (playing) on?.id else was) }
            if (playing && at >= 0) other = false
        }

        override fun go(song: PartySong, seconds: Double, play: Boolean) {
            loads++
            dead = dead && server.offline
            other = false
            at = list.indexOfFirst { it.id == song.id }
            this.seconds = seconds
            plays = play && !refusesToPlay
            if (song.id == deadFile) { at++; this.seconds = 0.0 }
        }

        override fun pause() { plays = false }
        override fun play() { plays = !refusesToPlay }
        override fun seek(seconds: Double) { this.seconds = seconds }
        override fun rate(rate: Float) { speed = rate }
        override fun released() { out++ }

        fun tick(by: Double) {
            if (!plays || dead) return
            seconds += by * speed
            val length = song?.seconds ?: return
            if (seconds < length) return
            if (at + 1 < list.size) { at++; seconds = 0.0 } else plays = false
        }
    }

    private lateinit var server: Server
    private val player = Player()
    private val keeper by lazy { RoomKeeper({ server }, player, { wall }, { text, _ -> said += text }, { }) }

    /** time goes by: the clock, the two loops, and the song */
    private var follow = 0L
    private var ticks = 0

    private fun pass(seconds: Double) = runBlocking {
        repeat((seconds * 20).toInt()) {
            wall += 50
            player.tick(0.05)
            follow -= 50
            if (follow <= 0) follow = keeper.follow()
            if (++ticks % 36 == 0) keeper.poll()
        }
    }

    private fun join(vararg songs: PartySong, host: Boolean = false, position: Double = 0.0, elsewhere: Boolean = false) = runBlocking {
        server = Server(songs.toList(), host, position)
        if (elsewhere) server.hear("host", false)
        assertTrue(keeper.join("room"))
    }

    private fun near(want: Double, off: Double = 0.6) = assertTrue("at ${player.seconds}, not $want", abs(player.seconds - want) < off)

    @Test
    fun landsInTheSongWhereEveryoneIsAndGoesAlong() {
        join(partySong(1), partySong(2), position = 60.0)
        assertEquals(1, player.song?.id)
        near(60.0, 0.1)
        pass(10.0)
        near(70.0, 0.2)
        // the song ends: the next one comes on, once, without being asked for again
        pass(35.0)
        assertEquals(2, player.song?.id)
        near(5.0, 0.3)
        assertEquals(1, player.loads)
    }

    @Test
    fun catchesUpWithASlowStartWithoutACut() {
        join(partySong(1, 300))
        player.seconds -= 0.6
        pass(1.0)
        assertEquals(1.05f, player.speed, 0.001f)
        pass(25.0)
        assertEquals(1f, player.speed, 0.001f)
        near(26.0, 0.15)
        assertEquals(1, player.loads)
    }

    @Test
    fun goesWhereTheHostGoes() {
        join(partySong(1), partySong(2), partySong(3))
        pass(3.0)
        server.on(3)
        pass(3.0)
        assertEquals(3, player.song?.id)
        server.on(3, 12.0, "paused")
        pass(2.5)
        assertFalse(player.plays)
        assertEquals(12.0, player.seconds, 0.01)
        // play again, two seconds from now: everyone at once
        server.on(3, 12.0, wait = 2.0)
        pass(1.75)
        assertFalse(player.plays)
        pass(1.25)
        assertTrue(player.plays)
        near(13.0)
    }

    @Test
    fun aSongThatIsntForThisProfileIsQuietUntilTheNext() {
        join(partySong(1, 20), partySong(2, 30, mayPlay = false), partySong(3))
        pass(25.0)
        assertEquals(2, keeper.room?.quiet)
        assertFalse(player.plays)
        pass(28.0)
        assertNull(keeper.room?.quiet)
        assertEquals(3, player.song?.id)
        assertTrue(player.plays)
        near(3.0)
    }

    @Test
    fun aFileThatsGoneIsQuietToo() {
        player.deadFile = 1
        join(partySong(1, 60), partySong(2))
        pass(10.0)
        assertEquals(1, keeper.room?.quiet)
        assertFalse(player.plays)
        assertTrue("sent there ${player.loads} times", player.loads <= 5)
        pass(53.0)
        assertEquals(2, player.song?.id)
        near(3.0)
    }

    @Test
    fun aPauseHereIsOnlyHereAndPlayJoinsTheOthers() = runBlocking {
        join(partySong(1))
        pass(5.0)
        keeper.pause()
        pass(10.0)
        assertFalse(player.plays)
        assertEquals(listOf("join"), server.asked)
        keeper.resume()
        pass(1.0)
        assertTrue(player.plays)
        near(16.0)
    }

    @Test
    fun aHeadsetThatPausesItIsLeftAtThat() {
        join(partySong(1))
        pass(5.0)
        player.plays = false
        pass(5.0)
        assertFalse(player.plays)
        assertTrue(keeper.room!!.away)
        // and play on it joins the others
        player.plays = true
        pass(1.0)
        assertFalse(keeper.room!!.away)
        near(11.0)
    }

    @Test
    fun aPlayerThatWontStartIsntFought() {
        player.refusesToPlay = true
        join(partySong(1))
        pass(10.0)
        assertTrue(keeper.room!!.away)
    }

    @Test
    fun whoDoesntSteerIsToldSoAndNothingMoves() = runBlocking {
        join(partySong(1), partySong(2))
        pass(2.0)
        keeper.next()
        keeper.seek(80.0)
        keeper.previous()
        keeper.jump(2)
        assertEquals(listOf("join"), server.asked)
        assertEquals("Only the host can control the music here", said.first())
        assertEquals(1, player.song?.id)
        near(2.0)
    }

    @Test
    fun isOverWhenTheServerSaysSo() {
        join(partySong(1), partySong(2))
        pass(2.0)
        server.party = server.party.copy(status = "ended")
        pass(2.0)
        assertNull(keeper.room)
        assertEquals(1, player.out)
        assertTrue("it goes on playing, for you alone", player.plays)
        assertEquals("The listening party is over", said.last())
    }

    @Test
    fun noAnswerForAWhileChangesNothing() {
        join(partySong(1, 20), partySong(2))
        pass(2.0)
        server.offline = true
        pass(24.0)
        assertNotNull(keeper.room)
        assertEquals(2, player.song?.id)
        // a room that isn't there any more is another matter
        server.offline = false
        server.gone = true
        pass(3.0)
        assertNull(keeper.room)
    }

    @Test
    fun aConnectionThatWasGoneIsPickedUpWhereTheRoomIs() {
        join(partySong(1, 300), host = true)
        pass(5.0)
        server.offline = true
        player.dead = true
        pass(40.0)
        assertTrue("asked ${player.loads} times", player.loads in 3..8)
        assertFalse(keeper.room!!.away)
        server.offline = false
        pass(17.0)
        near(62.0)
        assertTrue(player.plays)
    }

    @Test
    fun theSleepTimerIsOnlyForThisPhone() = runBlocking {
        join(partySong(1), host = true)
        pass(3.0)
        keeper.rest()
        pass(4.0)
        assertFalse(player.plays)
        assertEquals("playing", server.party.status)
        assertEquals(listOf("join"), server.asked)
    }

    @Test
    fun startsFromWhatPlaysWithoutABreak() = runBlocking {
        server = Server(listOf(partySong(1), partySong(2)), host = true, position = 4.0)
        player.other = true
        player.plays = true
        player.seconds = 4.0
        assertNull(keeper.start(RoomStart(listOf(10, 20), 0, 4.0, "Friday", PartyAdds.SUGGEST, false, listOf(7))))
        pass(1.0)
        assertEquals(0, player.loads)
        assertEquals(1, player.song?.id)
        assertTrue(player.plays)
        near(5.0, 0.2)
    }

    @Test
    fun theHostPausesSeeksAndSkipsForEveryone() = runBlocking {
        join(partySong(1), partySong(2), partySong(3), host = true)
        pass(4.0)
        server.asked.clear()
        keeper.pause()
        assertFalse(player.plays)
        pass(3.0)
        assertFalse(player.plays)
        assertFalse(keeper.room!!.away)
        keeper.resume()
        pass(1.0)
        assertFalse(player.plays)
        pass(2.0)
        assertTrue(player.plays)
        keeper.seek(50.0)
        near(50.0, 0.1)
        pass(1.0)
        keeper.next()
        assertEquals(listOf("pause 4", "resume", "seek 50", "next 1"), server.asked)
        assertEquals(2, player.song?.id)
    }

    @Test
    fun whatTheServerRefusesIsSaidAndTheRoomsPlaceIsTakenAgain() = runBlocking {
        join(partySong(1), host = true)
        pass(2.0)
        server.refuses = "Only the host can control the music here"
        keeper.seek(90.0)
        pass(6.0)
        assertTrue("Only the host can control the music here" in said)
        near(8.0)
    }

    /** something of their own plays here */
    private fun mine() {
        player.other = true
        player.another = true
        player.plays = true
        player.speed = 1.5f
    }

    @Test
    fun joiningWithMusicOnGoesStraightToTheRooms() {
        mine()
        join(partySong(1), partySong(2), position = 30.0)
        pass(1.0)
        assertFalse(keeper.room!!.away)
        assertTrue(player.plays)
        near(31.0)
    }

    @Test
    fun aJukeboxOnAnotherDeviceLeavesThePlayerHereAlone() = runBlocking {
        mine()
        join(partySong(1, 20), partySong(2), elsewhere = true)
        pass(25.0)
        assertTrue(player.plays && player.other)
        assertEquals(listOf(0, 0), listOf(player.queues, player.loads))
        assertEquals(1.5f, player.speed, 0f)
        // the bar for it knows where it is all the same
        assertEquals(2, keeper.song()?.id)
        assertEquals(5.0, keeper.place()!!.seconds, 0.2)
        assertTrue(keeper.add(listOf(70), RoomWhere.END, "Blue"))
        server.party = server.party.copy(music = server.party.music!!.copy(canAdd = "yes"))
        keeper.add(listOf(70), RoomWhere.END, "Blue")
        assertEquals(listOf("Suggested Blue to the host", "Added Blue to the jukebox"), said)
        keeper.leave()
        assertEquals(0, player.out)
        assertTrue(player.plays && player.speed == 1.5f)
    }

    @Test
    fun itsButtonsWorkFromHereForWhoMaySteer() = runBlocking {
        mine()
        join(partySong(1), partySong(2), elsewhere = true)
        pass(4.0)
        keeper.pause()
        assertEquals("Only the host can control the music here", said.single())
        server.party = server.party.copy(controlMode = "everyone")
        pass(2.0)
        keeper.pause()
        assertFalse(keeper.place()!!.playing)
        keeper.resume()
        pass(3.0)
        assertTrue(keeper.place()!!.playing)
        keeper.seek(50.0)
        keeper.next()
        assertEquals(listOf("join", "pause 6", "resume", "seek 50", "next 1"), server.asked)
        assertTrue("theirs goes on", player.plays && player.other)
    }

    @Test
    fun aJukeboxMovesHereAndAwayAgain() = runBlocking {
        mine()
        join(partySong(1), partySong(2), host = true, elsewhere = true, position = 10.0)
        pass(5.0)
        assertTrue(keeper.playHere())
        pass(1.0)
        assertTrue(player.plays)
        assertFalse(player.other)
        near(16.0)
        // now it's on another device of theirs: quiet here, and the player is theirs again
        server.hear("host", false)
        pass(2.0)
        assertFalse(player.plays)
        assertEquals(1, player.out)
        assertNotNull(keeper.room)
        pass(5.0)
        assertFalse(player.plays)
    }

    @Test
    fun listenersOfARoomThatBecomesAJukeboxGoQuiet() {
        join(partySong(1))
        pass(3.0)
        assertTrue(player.plays)
        server.hear("host", false)
        pass(2.0)
        assertFalse(player.plays)
        server.hear("all", true)
        pass(3.0)
        assertTrue(player.plays)
        near(8.0)
    }

    @Test
    fun aServerWithoutJukeboxesPlaysNothingForEveryone() = runBlocking {
        server = Server(listOf(partySong(1)), host = true)
        val jukebox = RoomStart(listOf(10), 0, 0.0, null, PartyAdds.EVERYONE, false, emptyList(), jukebox = true)
        assertEquals(RoomKeeper.OLD_SERVER, keeper.start(jukebox))
        assertEquals("end", server.asked.last())
        assertNull(keeper.room)
        assertEquals(0, player.queues)
        server.hear("host", true)
        assertNull(keeper.start(jukebox))
        pass(1.0)
        assertTrue(player.plays)
    }

    @Test
    fun songsGoToTheRoomNotIntoThisPhonesQueue() = runBlocking {
        join(partySong(1), partySong(2))
        assertTrue(keeper.add(listOf(70), RoomWhere.END, "Blue"))
        assertEquals("Suggested Blue to the host", said.last())
        assertFalse(keeper.add(emptyList(), RoomWhere.END, "Blue"))
        assertEquals("Only songs in the library can play here", said.last())
        server.party = server.party.copy(music = server.party.music!!.copy(canAdd = "no"))
        keeper.poll()
        assertFalse(keeper.add(listOf(70), RoomWhere.END, "Blue"))
        assertEquals("Only the host adds songs here", said.last())
        assertEquals(listOf("join", "add [70] end"), server.asked)
    }

    @Test
    fun anInviteGoesOutOrSaysWhyNot() = runBlocking {
        join(partySong(1))
        assertTrue(keeper.invite(3))
        assertEquals("invite [3]", server.asked.last())
        server.gone = true
        assertFalse(keeper.invite(4))
        assertEquals("a server from before this", RoomKeeper.OLD_SERVER, said.last())
    }

    @Test
    fun aGuestIsPutOutByName() = runBlocking {
        join(partySong(1))
        assertTrue(keeper.putOut(12, "Mia (guest)"))
        assertEquals("put out 12", server.asked.last())
        assertEquals("Mia (guest) is out. The link still works until you turn it off", said.last())
        server.refuses = "Only the host can ask someone to leave"
        assertFalse(keeper.putOut(12, "Mia (guest)"))
        assertEquals("Only the host can ask someone to leave", said.last())
    }

    @Test
    fun theHostHearsAboutSuggestionsAndAboutTheirNewJob() = runBlocking {
        join(partySong(1))
        server.party = server.party.copy(isHost = true)
        pass(2.0)
        assertEquals("You're hosting now. The music is yours to control", said.last())
        server.suggestions = listOf(partySong(9).copy(profile = SocialProfileRef("Ana")))
        server.rev++
        pass(2.0)
        assertEquals("Ana suggested Song 9", said.last())
        val lines = said.size
        pass(4.0)
        assertEquals("once is enough", lines, said.size)
    }
}
