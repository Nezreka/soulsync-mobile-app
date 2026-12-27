package net.ssync.player.together

/** the player of whoever is in a room */
interface RoomPlayer {
    /** the room's song it's on, null for anything else, and how it's doing there */
    data class Now(val song: Int?, val state: RoomState, val seconds: Double, val length: Double)

    fun now(): Now

    /** the room's queue. [on]: its song, which plays on without a break when it's what plays here already */
    fun queue(songs: List<PartySong>, on: PartySong?)
    fun go(song: PartySong, seconds: Double, play: Boolean)
    fun pause()
    fun play()
    fun seek(seconds: Double)
    fun rate(rate: Float)

    /** out of the room: the queue stays, and it's this player's own again */
    fun released()
}

/** the room this player is in */
data class ListeningRoom(
    val party: ListeningParty,
    val songs: List<PartySong> = emptyList(),
    val suggestions: List<PartySong> = emptyList(),
    /** paused here while the room plays on */
    val away: Boolean = false,
    /** a song that can't be heard here (not this profile's, its file is gone): silence until the next one */
    val quiet: Int? = null,
)

/**
 * keeps a player where the room is. everyone hears the same song at the same
 * place: a song loads where the room is, a second off is a seek, less than
 * that is made up by playing a touch faster.
 *
 * what someone does with the player goes to the room first. who doesn't steer
 * pauses for themselves only, and catches up when they play on.
 *
 * a jukebox that plays on another device leaves the player here alone: this
 * one only picks songs, and steers when it may.
 *
 * not thread safe: everything on the thread the player is used on.
 */
class RoomKeeper(
    private val server: () -> RoomServer,
    private val player: RoomPlayer,
    private val now: () -> Long,
    /** a line to show. [open]: with a way into the room */
    private val say: (text: String, open: Boolean) -> Unit,
    private val changed: (ListeningRoom?) -> Unit,
) {
    var room: ListeningRoom? = null
        private set(value) {
            val was = field
            field = value
            if (was != value) changed(value)
        }

    private var ahead = 0.0
    private var trip = Long.MAX_VALUE
    private var clockAt = 0L

    /** an answer asked for before the last thing done here is old news */
    private var done = 0
    private var polling = false
    private var seekedAt = 0L
    private var tries = 0

    /** it played since the room last told it to: a pause after that is someone's */
    private var played = false

    /** how often the player was sent to a song it didn't stay on */
    private var sent = 0 to 0

    /** it stopped on the room's song (no connection, say): when it may try again, and how long after that */
    private var againAt = 0L
    private var againIn = AGAIN_MS

    /** seconds on the server's clock */
    private fun clock() = now() / 1000.0 + ahead

    /** what the room plays now, and where it is in it */
    fun place(): RoomPlace? = room?.let { RoomClock.place(it.party, it.songs, clock()) }

    fun song(): PartySong? = room?.let { r -> place()?.let { r.songs.getOrNull(it.index) } }

    // ── going in and out ──────────────────────────────────────────────

    suspend fun join(id: String): Boolean {
        if (room?.party?.id == id) return true
        if (room != null) leave()
        val asked = now()
        return when (val answer = server().join(id)) {
            is RoomReply.Ok -> { enter(answer.data, asked); room != null }
            is RoomReply.No -> { say(answer.why.ifBlank { "Couldn't join" }, false); false }
            RoomReply.Unreachable -> { say("The server didn't answer", false); false }
        }
    }

    /** null: it plays. else why not */
    suspend fun start(what: RoomStart): String? {
        if (room != null) leave()
        val asked = now()
        return when (val answer = server().start(what)) {
            is RoomReply.Ok -> if (what.jukebox && !answer.data.jukebox) {
                // an older server plays it for everyone. that's not what was asked for
                server().end(answer.data.id)
                OLD_SERVER
            } else {
                enter(answer.data, asked)
                null
            }
            is RoomReply.No -> answer.why.ifBlank { "Couldn't start it" }
            RoomReply.Unreachable -> "The server didn't answer"
        }
    }

    suspend fun leave() {
        val id = room?.party?.id ?: return
        out()
        server().leave(id)
    }

    /** the host is done: over for everyone */
    suspend fun end() {
        val id = room?.party?.id ?: return
        out()
        server().end(id)
    }

    private fun enter(party: ListeningParty, asked: Long) {
        ahead = 0.0
        trip = Long.MAX_VALUE
        clockAt = 0
        done++
        seekedAt = 0
        tries = 0
        sent = 0 to 0
        againAt = 0
        againIn = AGAIN_MS
        played = player.now().state == RoomState.PLAYING
        room = ListeningRoom(party, suggestions = party.music?.suggestions.orEmpty())
        take(party, asked)
    }

    private fun out() {
        val was = room ?: return
        room = null
        if (!was.party.elsewhere) handBack()
    }

    /** the player is its owner's own again */
    private fun handBack() {
        player.rate(1f)
        player.released()
    }

    // ── following ─────────────────────────────────────────────────────

    /** the player to where the room is. the answer: look again in this many milliseconds */
    fun follow(): Long {
        val r = room ?: return FOLLOW_MS
        if (r.party.elsewhere) return POLL_MS
        val there = RoomClock.place(r.party, r.songs, clock())
        val again = if (there.startsIn > 0) (there.startsIn * 1000).toLong().coerceIn(20, FOLLOW_MS) else FOLLOW_MS
        val at = player.now()
        if (r.away) {
            // play was pressed somewhere else (a headset, the lock screen): that joins the others too
            if (at.state != RoomState.PLAYING || !there.playing) return again
            tries = 0
            room = r.copy(away = false)
            return follow()
        }
        val song = r.songs.getOrNull(there.index) ?: return again
        if (at.state == RoomState.PLAYING) {
            played = true
            tries = 0
        }
        // paused for everyone: starting again is the room's doing too
        if (!there.playing) played = false
        if (!song.mayPlay || r.quiet == song.id) {
            if (r.quiet != song.id || at.state == RoomState.PLAYING) player.pause()
            played = false
            room = r.copy(quiet = song.id)
            return again
        }
        if (r.quiet != null) room = r.copy(quiet = null)
        if (at.state == RoomState.PLAYING) againIn = AGAIN_MS
        if (at.state == RoomState.IDLE && at.song == song.id && there.playing) {
            if (now() < againAt) return again
            againAt = now() + againIn
            againIn = (againIn * 2).coerceAtMost(AGAIN_MOST_MS)
            player.go(song, there.seconds, true)
            return again
        }
        val here = RoomHere(r.songs.indexOfFirst { it.id == at.song }, at.state, at.seconds, at.length)
        when (val step = RoomClock.step(here, there, song.seconds, seeked = now() - seekedAt < SEEK_REST_MS)) {
            RoomStep.Nothing -> Unit
            RoomStep.Song -> {
                played = false
                // a file that's gone: the player goes on by itself, over and over
                sent = song.id to (if (sent.first == song.id) sent.second + 1 else 1)
                if (sent.second > SONG_TRIES) {
                    player.pause()
                    room = room?.copy(quiet = song.id)
                } else {
                    player.go(song, there.seconds, there.playing)
                }
            }
            is RoomStep.Pause -> {
                played = false
                if (at.state != RoomState.PAUSED) player.pause()
                step.at?.let(player::seek)
            }
            // it played and something here paused it (a headset, a call), or it won't start: it waits for its play button
            is RoomStep.Play -> if (played || ++tries > PLAY_TRIES) {
                room = room?.copy(away = true)
            } else {
                step.at?.let(player::seek)
                player.play()
            }
            RoomStep.Seek -> {
                seekedAt = now()
                player.rate(1f)
                player.seek(there.seconds)
            }
            is RoomStep.Rate -> player.rate(step.rate)
        }
        return again
    }

    suspend fun poll() {
        val r = room ?: return
        if (polling) return
        polling = true
        try {
            val asked = now()
            val before = done
            val answer = server().get(r.party.id, r.party.music?.rev?.takeIf { r.songs.isNotEmpty() })
            if (room?.party?.id != r.party.id || before != done) return
            when (answer) {
                is RoomReply.Ok -> take(answer.data, asked)
                // no answer: the clock knows the way. a room that's gone is another matter
                is RoomReply.No -> if (answer.code == 404) over()
                RoomReply.Unreachable -> Unit
            }
        } finally {
            polling = false
        }
    }

    private fun over() {
        out()
        say("The listening party is over", false)
    }

    /** the room as the server has it, from a call that began at [asked] */
    private fun take(party: ListeningParty, asked: Long) {
        val got = now()
        val took = got - asked
        // the quickest answer tells the time best
        if (trip == Long.MAX_VALUE || took <= trip + 30 || got - clockAt > 60_000) {
            ahead = party.serverNow - (asked + got) / 2000.0
            trip = took
            clockAt = got
        }
        val music = party.music
        if (party.status == "ended" || music == null) return over()
        val was = room ?: return
        if (party.isHost && was.songs.isNotEmpty()) {
            val fresh = music.suggestions.orEmpty().filter { s -> was.suggestions.none { it.id == s.id } }
            fresh.firstOrNull()?.let {
                val what = if (fresh.size > 1) "${fresh.size} songs" else it.title ?: "a song"
                say("${it.profile.name} suggested $what", true)
            }
            if (!was.party.isHost) say("You're hosting now. The music is yours to control", false)
        }
        val songs = music.songs ?: was.songs
        val turned = party.elsewhere != was.party.elsewhere
        room = was.copy(
            party = party,
            songs = songs,
            suggestions = music.suggestions ?: was.suggestions,
            away = was.away && !turned,
            quiet = was.quiet.takeIf { !turned },
        )
        if (party.elsewhere) {
            // the host made a jukebox of it, or took it to another device
            if (turned) {
                player.pause()
                handBack()
            }
            return
        }
        if (turned) {
            played = false
            tries = 0
            sent = 0 to 0
        }
        if (music.songs != null || turned) queue(songs, songs.getOrNull(RoomClock.place(party, songs, clock()).index))
        follow()
    }

    private fun queue(songs: List<PartySong>, on: PartySong?) {
        val ran = player.now().state == RoomState.PLAYING
        player.queue(songs, on)
        // it played something else and stopped for the room's songs: that's no pause of anyone's
        if (ran && player.now().state != RoomState.PLAYING) played = false
    }

    // ── what someone does here ────────────────────────────────────────

    /** ask the room for something, and go where it says. null: it didn't */
    private suspend fun <T> ask(call: suspend (String) -> RoomReply<T>, party: (T) -> ListeningParty): T? {
        val id = room?.party?.id ?: return null
        val mine = ++done
        val asked = now()
        val answer = call(id)
        val current = room?.party?.id == id && mine == done
        if (answer is RoomReply.Ok) {
            if (current) take(party(answer.data), asked)
            return answer.data
        }
        say((answer as? RoomReply.No)?.why?.ifBlank { null } ?: "The room didn't answer", false)
        // what was shown ahead of the answer goes back to how it is
        if (current) done++
        poll()
        return null
    }

    private suspend fun steer(action: String, seconds: Double? = null, song: Int? = null) =
        ask({ server().steer(it, action, seconds, song) }) { it }

    private fun mine(): Boolean {
        if (room?.party?.steers == true) return true
        say("Only the host can control the music here", false)
        return false
    }

    suspend fun pause() {
        val r = room ?: return
        if (r.party.elsewhere) {
            if (mine()) stopAt(r, place()?.seconds ?: 0.0)
            return
        }
        val seconds = player.now().seconds
        player.pause()
        if (!r.party.steers) {
            room = r.copy(away = true)
            return
        }
        stopAt(r, seconds)
    }

    private suspend fun stopAt(r: ListeningRoom, seconds: Double) {
        done++
        // the song it's on now may not be the one it had at the last answer
        val on = song()?.id ?: r.party.music?.songId
        room = r.copy(party = r.party.copy(status = "paused", position = seconds, positionAt = clock(), music = r.party.music?.copy(songId = on)))
        steer("pause", seconds)
    }

    /** the sleep timer: quiet here, and the others don't notice */
    fun rest() {
        val r = room ?: return
        player.pause()
        room = r.copy(away = true)
    }

    suspend fun resume() {
        val r = room ?: return
        if (r.away) {
            played = false
            tries = 0
            room = r.copy(away = false)
        }
        when {
            place()?.playing == true -> follow()
            r.party.steers -> steer("resume")
            else -> say("The music is paused for everyone", false)
        }
    }

    suspend fun seek(seconds: Double) {
        val r = room ?: return
        if (!mine()) return
        done++
        val on = song()?.id ?: r.party.music?.songId
        room = r.copy(party = r.party.copy(position = seconds, positionAt = clock(), music = r.party.music?.copy(songId = on)))
        if (!r.party.elsewhere) player.seek(seconds)
        steer("seek", seconds)
    }

    suspend fun next() { if (room != null && mine()) steer("next", song = song()?.id) }

    suspend fun previous() { if (room != null && mine()) steer("previous", song = song()?.id) }

    suspend fun jump(song: Int) { if (room != null && mine()) steer("song", song = song) }

    suspend fun remove(song: Int) = ask({ server().change(it, song, SongAct.REMOVE) }) { it } != null

    /** [before] null: to the end */
    suspend fun move(song: Int, before: Int?) = ask({ server().change(it, song, SongAct.MOVE, before) }) { it } != null

    suspend fun accept(song: Int) = ask({ server().change(it, song, SongAct.ACCEPT) }) { it } != null

    suspend fun dismiss(song: Int) = ask({ server().change(it, song, SongAct.DISMISS) }) { it } != null

    /** [jukebox] true: only this device plays from now on */
    suspend fun rules(adds: PartyAdds? = null, everyoneSteers: Boolean? = null, jukebox: Boolean? = null) =
        ask({ server().rules(it, adds, everyoneSteers, jukebox) }) { it } != null

    /** the host's jukebox, from another device of theirs to this one */
    suspend fun playHere() = ask({ server().playHere(it) }) { it } != null

    /** [what]: how to call them, "Blue" or "12 songs" */
    suspend fun add(tracks: List<Int>, where: RoomWhere, what: String): Boolean {
        val r = room ?: return false
        if (r.party.music?.canAdd == "no") {
            say("Only the host adds songs here", false)
            return false
        }
        if (tracks.isEmpty()) {
            say("Only songs in the library can play here", false)
            return false
        }
        val answer = ask({ server().add(it, tracks, where) }) { it.party } ?: return false
        if (answer.suggested) say("Suggested $what to the host", false)
        else if (where != RoomWhere.NOW) say("Added $what ${if (answer.party.jukebox) "to the jukebox" else "for everyone"}", false)
        return true
    }

    suspend fun chat(text: String): Boolean {
        val id = room?.party?.id ?: return false
        val answer = server().say(id, text)
        if (answer is RoomReply.Ok) poll() else say((answer as? RoomReply.No)?.why?.ifBlank { null } ?: "That didn't send", false)
        return answer is RoomReply.Ok
    }

    suspend fun invite(person: Int): Boolean {
        val id = room?.party?.id ?: return false
        val answer = server().invite(id, listOf(person))
        // a server that knows this says so when the room is gone. one that doesn't has only its 404
        val no = answer as? RoomReply.No
        if (no != null) say(if (no.code in 404..405 && "party" !in no.why) OLD_SERVER else no.why.ifBlank { "That didn't send" }, false)
        else if (answer !is RoomReply.Ok) say("That didn't send", false)
        return answer is RoomReply.Ok
    }

    suspend fun putOut(guest: Int, name: String): Boolean {
        ask({ server().putOut(it, guest) }) { it } ?: return false
        say("$name is out. The link still works until you turn it off", false)
        return true
    }

    /** shuffle, repeat, a faster speed: not for one player to pick */
    fun sameForEveryone() = say(SAME_ORDER, false)

    companion object {
        const val OLD_SERVER = "Your server needs an update for this"
        const val SAME_ORDER = "Everyone hears the same order here"
        const val POLL_MS = 1_800L
        const val FOLLOW_MS = 500L

        /** a seek needs a moment before it can be told whether it helped */
        private const val SEEK_REST_MS = 3_000L
        private const val PLAY_TRIES = 3
        private const val SONG_TRIES = 4
        private const val AGAIN_MS = 2_000L
        private const val AGAIN_MOST_MS = 16_000L
    }
}
