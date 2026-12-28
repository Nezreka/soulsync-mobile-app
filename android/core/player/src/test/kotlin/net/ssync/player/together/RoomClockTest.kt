package net.ssync.player.together

import org.junit.Assert.assertEquals
import org.junit.Test

internal fun partySong(id: Int, seconds: Int = 100, mayPlay: Boolean = true, by: Int = 1) = PartySong(
    id = id,
    trackId = if (mayPlay) id * 10 else null,
    title = if (mayPlay) "Song $id" else null,
    artist = "Someone",
    durationMs = seconds * 1000L,
    addedBy = by,
    mayPlay = mayPlay,
)

/** the same cases as the web player's listening.test.ts: both have to land in the same place */
class RoomClockTest {
    private val songs = listOf(partySong(1), partySong(2, 50), partySong(3))

    private fun at(now: Double, status: String = "playing") = RoomClock.place(
        ListeningParty(id = "room", status = status, position = 10.0, positionAt = 1000.0, music = PartyMusic(songId = 1)),
        songs,
        now,
    )

    @Test
    fun goesAlongWithTheClockAndOnToTheNextSong() {
        assertEquals(RoomPlace(0, 15.0, true), at(1005.0))
        assertEquals(RoomPlace(0, 99.0, true), at(1089.0))
        assertEquals(RoomPlace(1, 2.0, true), at(1092.0))
        // two songs further, for a phone that slept
        assertEquals(RoomPlace(2, 5.0, true), at(1145.0))
        assertEquals(RoomPlace(2, 100.0, false), at(1240.0))
    }

    @Test
    fun holdsWhilePausedAndCountsDownToAStart() {
        assertEquals(RoomPlace(0, 10.0, false), at(1500.0, "paused"))
        assertEquals(RoomPlace(0, 10.0, false, startsIn = 1.5), at(998.5))
    }

    private fun here(index: Int = 1, state: RoomState = RoomState.PLAYING, seconds: Double = 30.0, length: Double = 100.0) =
        RoomHere(index, state, seconds, length)

    private val there = RoomPlace(1, 30.0, playing = true)

    private fun step(here: RoomHere, to: RoomPlace = there, seeked: Boolean = false) = RoomClock.step(here, to, 100.0, seeked)

    @Test
    fun aSecondOffIsASeekLessIsMadeUp() {
        assertEquals(RoomStep.Seek, step(here(seconds = 28.5)))
        assertEquals(RoomStep.Rate(1.05f), step(here(seconds = 29.5)))
        assertEquals(0.97f, (step(here(seconds = 30.15)) as RoomStep.Rate).rate, 0.001f)
        assertEquals(RoomStep.Rate(1f), step(here(seconds = 30.05)))
        // it just did: that one gets a moment
        assertEquals(RoomStep.Nothing, step(here(seconds = 28.5), seeked = true))
    }

    @Test
    fun nothingIsCutAtTheTurnOfASong() {
        // the player went on a moment early, or the room did
        assertEquals(RoomStep.Nothing, step(here(index = 2, seconds = 1.0), there.copy(seconds = 99.0)))
        val start = RoomPlace(2, 1.0, playing = true)
        assertEquals(RoomStep.Nothing, step(here(seconds = 99.0), start))
        // but a skip is a skip
        assertEquals(RoomStep.Song, step(here(seconds = 50.0), start))
        assertEquals(RoomStep.Song, step(here(index = 2, seconds = 1.0)))
        assertEquals(RoomStep.Song, step(here(index = -1)))
        // nothing playing here yet is no turn of a song
        assertEquals(RoomStep.Song, step(here(-1, RoomState.IDLE, 0.0, 0.0), start.copy(index = 0)))
    }

    @Test
    fun pausesWhereTheRoomPausedAndPlaysWhenItPlays() {
        val held = there.copy(playing = false)
        assertEquals(RoomStep.Pause(null), step(here(seconds = 30.1), held))
        assertEquals(RoomStep.Pause(30.0), step(here(seconds = 33.0), held))
        assertEquals(RoomStep.Pause(30.0), step(here(state = RoomState.PAUSED, seconds = 33.0), held))
        assertEquals(RoomStep.Nothing, step(here(state = RoomState.PAUSED), held))
        assertEquals(RoomStep.Play(null), step(here(state = RoomState.PAUSED)))
        assertEquals(RoomStep.Play(30.0), step(here(state = RoomState.PAUSED, seconds = 12.0)))
        assertEquals(RoomStep.Nothing, step(here(state = RoomState.BUFFERING, seconds = 0.0)))
    }
}
