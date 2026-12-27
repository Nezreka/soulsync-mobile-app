package net.ssync.app.player

import java.io.File
import net.ssync.player.MissingSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** connecting a cast device in the middle of a song takes the rest of the queue along */
class MusicCastTest {
    private fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")
    private fun song(id: String, row: String = "r$id") =
        ActivePlayable(itemType = "track", itemId = id, title = "Song $id", streamUrl = "http://s/api/player/stream/track/$id", row = row)

    private val queue = listOf(song("1"), song("2"), song("3"), song("2", "again"), song("4"))

    @Test
    fun theSongsAfterTheOnePlayingGoAlong() {
        assertEquals(listOf("3", "2", "4"), MusicCast.rest(queue, queue[1]).map { it.itemId })
        // the second time a song is in the queue only what follows that one
        assertEquals(listOf("4"), MusicCast.rest(queue, queue[3]).map { it.itemId })
        assertEquals(emptyList<ActivePlayable>(), MusicCast.rest(queue, queue[4]))
    }

    @Test
    fun songsTheDeviceCantPlayAreLeftOut() {
        val friends = song("9").copy(streamUrl = "http://s/api/friends/3/api/player/stream/track/9")
        val missing = song("5").copy(itemId = MissingSong("Geyser", "Mitski", null, 0L).id)
        assertFalse(MusicCast.reaches(friends))
        assertFalse(MusicCast.reaches(missing))
        assertEquals(listOf("2"), MusicCast.rest(listOf(song("1"), friends, missing, song("2")), song("1")).map { it.itemId })
    }

    @Test
    fun moreThanAHandfulOfSongsGo() {
        // one with the song itself, the rest behind it
        assertEquals(MusicCast.MOST_SENT, 2 + MusicCast.more(isVideo = false))
        assertEquals(6, MusicCast.more(isVideo = true))
    }

    @Test
    fun theDeviceSaysWhichSongItIsOn() {
        assertEquals("r3", MusicCast.playing(queue, queue[0], "track:3")?.row)
        // queued twice: the nearer one
        assertEquals("r2", MusicCast.playing(queue, queue[0], "track:2")?.row)
        assertEquals("again", MusicCast.playing(queue, queue[2], "track:2")?.row)
        // the one it had already
        assertNull(MusicCast.playing(queue, queue[0], "track:1"))
        assertNull(MusicCast.playing(queue, queue[0], null))
        assertNull(MusicCast.playing(queue, queue[0], "track:77"))
    }

    @Test
    fun upNextIsTheSongAfterTheOneOnTheDevice() {
        assertEquals("r2", MusicCast.next(queue, queue[0], "track:1")?.row)
        assertEquals("again", MusicCast.next(queue, queue[0], "track:3")?.row)
        // it plays something else: no guess
        assertNull(MusicCast.next(queue, queue[0], "movie:7"))
        assertNull(MusicCast.next(queue, queue[0], null))
    }

    @Test
    fun theSheetSendsTheMusicQueueAndWhereTheSongIs() {
        val shell = src("PlayerShell.kt")
        val sheet = shell.substringAfter("if (showCastSheet) {").substringBefore("AnimatedVisibility(")
        assertTrue(sheet.contains("upcoming = coordinator.castUpcoming(),"))
        assertTrue(sheet.contains("currentPositionMs = coordinator.positionMs,"))
        assertFalse(sheet.contains("videoQueue"))
        val coordinator = src("PlaybackCoordinator.kt")
        val up = coordinator.substringAfter("fun castUpcoming()").substringBefore("\n    }\n")
        assertTrue(up.contains("if (item != null && !item.isVideo) MusicCast.rest(queue, item) else videoQueue.drop(1)"))
        val cast = src("CastManager.kt")
        assertTrue(cast.contains("castController.castItem(api, baseUrl, activeItem, currentPositionMs, upcoming)"))
        assertTrue(cast.contains("upcoming.drop(1).take(MusicCast.more(item.isVideo))"))
    }

    @Test
    fun theQueueSaysWhyItCantBeChangedThere() {
        val shell = src("PlayerShell.kt")
        assertTrue(shell.contains("coordinator.castMusicOn = castController.connectedDeviceName.takeIf { castController.isCastingMedia && castController.castsAudio }"))
        assertEquals("The queue can't be changed while it plays on Kitchen", QueueText.onCast("Kitchen"))
        assertTrue(src("QueueList.kt").contains("text = QueueText.onCast(coordinator.castMusicOn)"))
        assertTrue(src("TvMusicNowPlaying.kt").contains("coordinator.queueOnCast -> QueueText.onCast(coordinator.castMusicOn)"))
    }
}
