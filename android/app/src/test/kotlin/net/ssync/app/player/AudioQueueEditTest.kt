package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** a playlist's play next and add to queue, like the web playlist page */
class AudioQueueEditTest {

    private fun song(id: String) = ActivePlayable(itemType = "track", itemId = id, title = id, streamUrl = "s/$id")
    private fun row(id: String, row: String) = song(id).copy(row = row)

    @Test
    fun playNextGoesRightAfterTheOnePlayingInOrder() {
        val q = listOf("a", "b", "c")
        assertEquals(listOf("a", "x", "y", "b", "c"), AudioQueueEdit.insertAfter(q, 0, listOf("x", "y")))
        assertEquals(listOf("a", "b", "c", "x"), AudioQueueEdit.insertAfter(q, 2, listOf("x")))
        // not in the queue: on the end
        assertEquals(listOf("a", "b", "c", "x"), AudioQueueEdit.insertAfter(q, -1, listOf("x")))
    }

    @Test
    fun aRadioReplacesEverythingAfterTheOnePlaying() {
        val q = listOf("a", "b", "c", "d")
        assertEquals(listOf("a", "b", "x", "y"), AudioQueueEdit.replaceAfter(q, 1, listOf("x", "y")))
        assertEquals(listOf("a", "b", "c", "d", "x"), AudioQueueEdit.replaceAfter(q, 3, listOf("x")))
        // the song playing isn't in the queue: the radio is the queue
        assertEquals(listOf("x", "y"), AudioQueueEdit.replaceAfter(q, -1, listOf("x", "y")))
    }

    @Test
    fun theRadioSaysWhatKindItIs() {
        fun radio(kind: String) = net.ssync.player.TrackRadio(kind, null, emptyList())
        assertEquals("Sonic radio from \u201CGeyser\u201D", TrackRadioStarter.message(radio("sonic"), "Geyser"))
        assertEquals("Artist radio from \u201CGeyser\u201D", TrackRadioStarter.message(radio("artist"), "Geyser"))
        assertEquals("No songs to make a radio from this song", TrackRadioStarter.message(radio("none"), null))
    }

    @Test
    fun theQueueFollowsThePlayersOwnList() {
        val made = mutableListOf<Int>()
        val make = { i: Int -> made += i; song("new$i") }
        val q = listOf(row("a", "1").copy(subtitle = "Mitski"), row("b", "2"), row("c", "3"))
        // the same songs: nothing to do
        assertEquals(null, AudioQueueEdit.mirror(q, listOf("1", "2", "3"), make = make))
        assertEquals(null, AudioQueueEdit.mirror(q, emptyList(), make = make))
        // the service added two and let the first go: what is known of the others is kept
        val got = AudioQueueEdit.mirror(listOf(row("z", "0")) + q, listOf("1", "2", "3", "4", "5"), make = make)!!
        assertEquals(listOf("a", "b", "c", "new3", "new4"), got.map { it.itemId })
        assertEquals("Mitski", got[0].subtitle)
        assertEquals(listOf(3, 4), made)
    }

    @Test
    fun aSongQueuedTwiceKeepsBothRowsWhenTheyMove() {
        val q = listOf(row("a", "1"), row("b", "2"), row("a", "3").copy(added = "similar"))
        val got = AudioQueueEdit.mirror(q, listOf("3", "2", "1")) { error("all are known") }!!
        assertEquals(listOf("3", "2", "1"), got.map { it.row })
        assertEquals("similar", got[0].added)
    }

    @Test
    fun anOrderThatIsntCertainYetChangesNothing() {
        val q = listOf(row("a", "1"), row("b", "2"))
        assertEquals(null, AudioQueueEdit.mirror(q, listOf("2", "1"), ordered = false) { error("known") })
        assertEquals(listOf("2", "1"), AudioQueueEdit.mirror(q, listOf("2", "1")) { error("known") }!!.map { it.row })
        // a row more is certain
        assertEquals(3, AudioQueueEdit.mirror(q, listOf("2", "1", "3"), ordered = false) { song("c") }!!.size)
    }

    @Test
    fun theOnePlayingIsFoundByItsRow() {
        val q = listOf(row("a", "1"), row("b", "2"), row("a", "3"))
        assertEquals(2, AudioQueueEdit.currentIndex(q, q[2]))
        // its row isn't there: the first of the same song
        assertEquals(0, AudioQueueEdit.currentIndex(q, row("a", "9")))
        assertEquals(0, AudioQueueEdit.currentIndex(q, song("a")))
        assertEquals(-1, AudioQueueEdit.currentIndex(q, row("z", "9")))
    }

    @Test
    fun theButtonsShowOnlyWhileMusicPlaysAndThereAreSongs() {
        assertTrue(AudioQueueEdit.showsPlaylistQueueActions(3, song("a")))
        assertFalse(AudioQueueEdit.showsPlaylistQueueActions(0, song("a")))
        assertFalse(AudioQueueEdit.showsPlaylistQueueActions(3, null))
        assertFalse(AudioQueueEdit.showsPlaylistQueueActions(3, song("a").copy(isVideo = true)))
        assertEquals("1 song", AudioQueueEdit.songCount(1))
        assertEquals("12 songs", AudioQueueEdit.songCount(12))
    }

    @Test
    fun thePlaylistPageWiresBothButtonsToTheLibrarySongs() {
        val src = File("src/main/kotlin/net/ssync/app/player/PlaylistPages.kt").readText().replace("\r\n", "\n")
        val row = src.substringAfter("private fun PlaylistQueueRow(").substringBefore("\n}\n")
        assertTrue(row.contains("AudioQueueEdit.showsPlaylistQueueActions(songs.size, coordinator.activeItem) || focused"))
        assertTrue(row.contains("coordinator.playAudioNext(songs)"))
        assertTrue(row.contains("coordinator.enqueueAudio(songs)"))
        // it says so only when they went in (on a cast device they don't)
        assertTrue(row.contains("if (coordinator.playAudioNext(songs)) "))
        assertTrue(row.contains("if (coordinator.enqueueAudio(songs)) "))
        // the row stays while it holds the tv focus
        assertTrue(row.contains("Modifier.onFocusChanged { focused = it.hasFocus }"))
    }

    @Test
    fun theCoordinatorKeepsItsQueueAndThePlayerInStep() {
        val src = File("src/main/kotlin/net/ssync/app/player/PlaybackCoordinator.kt").readText().replace("\r\n", "\n")
        val next = src.substringAfter("fun playAudioNext(items: List<ActivePlayable>): Boolean {").substringBefore("\n    }\n")
        assertTrue(next.contains("queue = AudioQueueEdit.insertAfter(queue, at, resolved)"))
        // right behind the one playing, and marked: shuffled or not, it plays next
        assertTrue(next.contains("val slot = (c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount)"))
        assertTrue(next.contains("c.addMediaItems(slot, resolved.map { toMediaItem(it, next = true) })"))
        val add = src.substringAfter("fun enqueueAudio(items: List<ActivePlayable>): Boolean {").substringBefore("\n    }\n")
        assertTrue(add.contains("queue = queue + resolved"))
        assertTrue(add.contains("controllerProvider()?.addMediaItems(resolved.map { toMediaItem(it) })"))
    }
}
