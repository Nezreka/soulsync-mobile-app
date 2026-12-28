package net.ssync.player.together

import kotlin.math.abs

/** where a room is at a moment */
data class RoomPlace(
    val index: Int,
    val seconds: Double,
    val playing: Boolean,
    /** everyone starts at the same moment, this many seconds from now */
    val startsIn: Double = 0.0,
)

/** what a player is doing */
enum class RoomState { IDLE, BUFFERING, PLAYING, PAUSED, ENDED }

/** where a player is: [index] is its song's place in the room's queue, -1 for something else */
data class RoomHere(val index: Int, val state: RoomState, val seconds: Double, val length: Double)

/** what brings a player to where the room is */
sealed interface RoomStep {
    data object Nothing : RoomStep
    data object Song : RoomStep
    data class Pause(val at: Double?) : RoomStep
    data class Play(val at: Double?) : RoomStep
    data object Seek : RoomStep
    data class Rate(val rate: Float) : RoomStep
}

/**
 * the server says which song a room is on and when it began. from that and
 * the songs' lengths everyone works out the same place, also while the server
 * doesn't answer. the web player has the same rules (-lib/listening.ts).
 */
object RoomClock {
    /** further off than this is a seek, closer than [IN_STEP] is together */
    private const val SEEK_OFF = 1.0
    private const val IN_STEP = 0.08

    /** a song ends a moment earlier or later here than the room's clock says */
    private const val TURN = 2.5

    fun place(party: ListeningParty, songs: List<PartySong>, now: Double): RoomPlace {
        var index = songs.indexOfFirst { it.id == party.music?.songId }.coerceAtLeast(0)
        if (party.status != "playing") return RoomPlace(index, party.position, playing = false)
        val wait = party.positionAt - now
        if (wait > 0) return RoomPlace(index, party.position, playing = false, startsIn = wait)
        var at = party.position - wait
        while (true) {
            val length = songs.getOrNull(index)?.seconds ?: 0.0
            if (length == 0.0 || at < length) return RoomPlace(index, at, playing = true)
            if (index + 1 >= songs.size) return RoomPlace(index, length, playing = false)
            at -= length
            index++
        }
    }

    /** [length]: how long the room's song is. [seeked]: it was just moved, that needs a moment before it can be told */
    fun step(here: RoomHere, there: RoomPlace, length: Double, seeked: Boolean = false): RoomStep {
        val left = here.length - here.seconds
        val runs = here.state == RoomState.PLAYING || here.state == RoomState.BUFFERING
        if (here.index != there.index) {
            // at the turn of a song the two aren't there at the same instant: the
            // player goes on by itself, and a cut there would be heard
            if (there.playing && here.index >= 0 && here.state != RoomState.PAUSED) {
                if (here.index == there.index + 1 && length > 0 && length - there.seconds < TURN) return RoomStep.Nothing
                if (here.index == there.index - 1 && there.seconds < TURN && left < TURN) return RoomStep.Nothing
            }
            return RoomStep.Song
        }
        val off = here.seconds - there.seconds
        if (!there.playing) {
            val at = there.seconds.takeIf { abs(off) > 0.3 && here.state != RoomState.ENDED }
            if (runs) {
                // the last song's last moment plays out
                if (there.startsIn == 0.0 && here.length > 0 && left < TURN && off > -TURN && at == null) return RoomStep.Nothing
                return RoomStep.Pause(at)
            }
            return if (at == null) RoomStep.Nothing else RoomStep.Pause(at)
        }
        if (here.state == RoomState.PAUSED) return RoomStep.Play(there.seconds.takeIf { abs(off) > 0.25 })
        if (here.state != RoomState.PLAYING) return RoomStep.Nothing
        if (abs(off) > SEEK_OFF) return if (seeked) RoomStep.Nothing else RoomStep.Seek
        if (abs(off) <= IN_STEP) return RoomStep.Rate(1f)
        // made up in a few seconds, and never fast enough to hear
        val by = (abs(off) / 5).coerceIn(0.02, 0.05).toFloat()
        return RoomStep.Rate(if (off < 0) 1 + by else 1 - by)
    }
}
