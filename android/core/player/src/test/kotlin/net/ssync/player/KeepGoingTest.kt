package net.ssync.player

import net.ssync.player.KeepGoing.Ask
import net.ssync.player.KeepGoing.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** when the music goes on by itself, by the web player's rules */
class KeepGoingTest {
    private fun songs(vararg ids: Int) = ids.map { Song("$it", "track") }

    /** the queue with [at] playing, asked the way the service asks */
    private fun ask(queue: List<Song>, at: Int, repeating: Boolean = false, wanted: Boolean = true) =
        KeepGoing.ask(queue, queue.take(at + 1).reversed(), queue.drop(at + 1), repeating, wanted)

    @Test
    fun aQueueAboutToEndGoesOnWithSongsLikeTheLastOnes() {
        val q = songs(1, 2, 3, 4, 5, 6, 7, 8, 9)
        assertNull(ask(q, 5)) // three left: not yet
        val got = ask(q, 6) as Ask.Like
        assertEquals(7, got.from)
        assertEquals(listOf(7, 6, 5, 4, 3), got.recent)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9), got.exclude)
        assertEquals(QueueMarks.SIMILAR, got.added)
        // one song on its own: at once
        assertEquals(1, (ask(songs(1), 0) as Ask.Like).from)
    }

    @Test
    fun switchedOffOnlyARadioGoesOn() {
        assertNull(ask(songs(1, 2), 1, wanted = false))
        val radio = songs(1) + listOf(Song("2", "track", added = QueueMarks.RADIO), Song("3", "track", added = QueueMarks.RADIO))
        val got = ask(radio, 2, wanted = false) as Ask.Like
        assertEquals(QueueMarks.RADIO, got.added)
        assertEquals(listOf(3, 2, 1), got.recent)
        // the song it was started from, its few songs still to come
        assertEquals(QueueMarks.RADIO, (ask(radio, 0, wanted = false) as Ask.Like).added)
        // songs put after it and played since are not a radio any more
        assertNull(ask(radio + songs(8, 9), 4, wanted = false))
    }

    @Test
    fun repeatKeepsTheQueueItHas() {
        assertNull(ask(songs(1, 2), 1, repeating = true))
        assertNull(ask(listOf(Song("2", "track", added = QueueMarks.RADIO)), 0, repeating = true))
    }

    @Test
    fun podcastsBooksChannelsAndPartiesAreLeftAlone() {
        for (type in listOf("podcast_episode", "audiobook", "episode")) {
            assertNull(ask(listOf(Song("1", type)), 0))
            // a song with one of them after it
            assertNull(ask(songs(1) + Song("9", type), 0))
        }
        assertNull(ask(listOf(Song("1", "track", closed = true)), 0))
        assertNull(KeepGoing.ask(emptyList(), emptyList(), emptyList(), repeating = false, wanted = true))
    }

    @Test
    fun aSongThatIsntInTheLibraryLeavesTheLastOneThatIs() {
        val q = songs(4) + Song("missing:a|b", "track")
        val got = ask(q, 1) as Ask.Like
        assertEquals(4, got.from)
        assertEquals(listOf(4), got.recent)
        assertEquals(listOf(4), got.exclude)
        assertNull(ask(listOf(Song("missing:a|b", "track")), 0))
    }

    @Test
    fun aShuffleAsksForItsNextSongsAlsoOnRepeatAndSwitchedOff() {
        val first = ShuffleSpot(mapOf("artist" to "7"), "abc", "5.1")
        val last = first.copy(after = "9.2")
        val q = listOf(Song("1", "track", shuffle = first), Song("2", "track", shuffle = last), Song("3", "track"))
        assertEquals(Ask.Shuffle(last), ask(q, 1, repeating = true, wanted = false))
        // a radio started from inside it takes over
        val radio = q.take(2) + Song("8", "track", added = QueueMarks.RADIO)
        assertEquals(QueueMarks.RADIO, (ask(radio, 1) as Ask.Like).added)
    }

    @Test
    fun onlySongsTheQueueDoesntHaveAreAdded() {
        val more = (1..30).map { ArtistTopTrack(it, "t$it") }
        val got = KeepGoing.fresh(songs(2, 3), listOf(more[0]) + more)
        assertEquals(KeepGoing.MORE, got.size)
        assertEquals(listOf(1, 4, 5), got.take(3).map { it.id })
        assertTrue(KeepGoing.fresh(songs(1), listOf(more[0])).isEmpty())
    }

    @Test
    fun aNewRoundDoesntStartWithWhatJustPlayed() {
        val got = KeepGoing.apart(songs(1, 2), listOf(LibSong(2), LibSong(5), LibSong(1), LibSong(6)))
        assertEquals(listOf(5, 6, 2, 1), got.map { it.id })
    }

    @Test
    fun aLongShuffleLetsGoOfOldSongs() {
        assertEquals(0, KeepGoing.toTrim(50))
        assertEquals(3, KeepGoing.toTrim(53))
    }

    @Test
    fun aShufflesPlaceSurvivesTheExtras() {
        val spot = ShuffleSpot(mapOf("search" to "guns & roses = é", "letter" to "g"), "ab12", "5.31")
        assertEquals(spot, QueueMarks.readShuffle(QueueMarks.write(spot)))
        val done = ShuffleSpot(emptyMap(), "ab12", null)
        assertEquals(done, QueueMarks.readShuffle(QueueMarks.write(done)))
        assertNull(QueueMarks.readShuffle(null))
        assertNull(QueueMarks.readShuffle("after=3"))
    }
}
