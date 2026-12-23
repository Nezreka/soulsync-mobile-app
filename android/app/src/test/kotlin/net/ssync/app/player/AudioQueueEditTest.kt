package net.ssync.app.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** a playlist's play next and add to queue, like the web playlist page */
class AudioQueueEditTest {

    private fun song(id: String) = ActivePlayable(itemType = "track", itemId = id, title = id, streamUrl = "s/$id")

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
        val q = listOf(song("a").copy(subtitle = "Mitski"), song("b"), song("c"))
        // the same songs: nothing to do
        assertEquals(null, AudioQueueEdit.mirror(q, listOf("a", "b", "c"), make))
        assertEquals(null, AudioQueueEdit.mirror(q, emptyList(), make))
        // the service added two and let the first go: what is known of the others is kept
        val got = AudioQueueEdit.mirror(listOf(song("z")) + q, listOf("a", "b", "c", "d", "e"), make)!!
        assertEquals(listOf("a", "b", "c", "new3", "new4"), got.map { it.itemId })
        assertEquals("Mitski", got[0].subtitle)
        assertEquals(listOf(3, 4), made)
    }

    @Test
    fun theOnePlayingIsThePlayersIndexWhenTheyAgree() {
        val q = listOf(song("a"), song("b"), song("a"))
        assertEquals(2, AudioQueueEdit.currentIndex(q, "track", "a", 2))
        // the player says another song: first match
        assertEquals(0, AudioQueueEdit.currentIndex(q, "track", "a", 1))
        assertEquals(0, AudioQueueEdit.currentIndex(q, "track", "a", null))
        assertEquals(-1, AudioQueueEdit.currentIndex(q, "track", "z", 0))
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
        // the row stays while it holds the tv focus
        assertTrue(row.contains("Modifier.onFocusChanged { focused = it.hasFocus }"))
    }

    @Test
    fun theCoordinatorKeepsItsQueueAndThePlayerInStep() {
        val src = File("src/main/kotlin/net/ssync/app/player/PlaybackCoordinator.kt").readText().replace("\r\n", "\n")
        val next = src.substringAfter("fun playAudioNext(items: List<ActivePlayable>) {").substringBefore("\n    }\n")
        assertTrue(next.contains("queue = AudioQueueEdit.insertAfter(queue, at, resolved)"))
        assertTrue(next.contains("c.addMediaItems(slot, resolved.map { toMediaItem(it) })"))
        val add = src.substringAfter("fun enqueueAudio(items: List<ActivePlayable>) {").substringBefore("\n    }\n")
        assertTrue(add.contains("queue = queue + resolved"))
        assertTrue(add.contains("controllerProvider()?.addMediaItems(resolved.map { toMediaItem(it) })"))
    }
}
