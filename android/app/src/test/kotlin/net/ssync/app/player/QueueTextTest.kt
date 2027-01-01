package net.ssync.app.player

import java.io.File
import net.ssync.player.QueueMarks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** the queue tells the songs you picked from those the music went on with */
class QueueTextTest {
    private fun song(id: String, added: String? = null) =
        ActivePlayable(itemType = "track", itemId = id, title = id, streamUrl = "s/$id", added = added)
    private val more = listOf(song("x", QueueMarks.SIMILAR), song("y", QueueMarks.SIMILAR))

    @Test
    fun onlyTheSongsYouPickedAreCounted() {
        val q = listOf(song("a"), song("b"), song("c")) + more
        assertEquals("Up next · 2", QueueText.upNext(QueueText.after(q, q[0])))
        assertEquals("More like this", QueueText.upNext(QueueText.after(q, q[2])))
        assertEquals("Up next", QueueText.upNext(QueueText.after(q, q[4])))
        assertEquals(3, QueueText.moreFrom(q))
        assertEquals(-1, QueueText.moreFrom(q.take(3)))
        // a radio was asked for: its songs count as picked
        assertEquals("Up next · 1", QueueText.upNext(listOf(song("r", QueueMarks.RADIO))))
    }

    @Test
    fun aSongPickedBehindTheAddedOnesIsNoMoreLikeThis() {
        // "Add to queue" after the music went on by itself: the words go above the last run only
        val q = listOf(song("a")) + more + song("b")
        assertEquals(-1, QueueText.moreFrom(q))
        assertEquals(4, QueueText.moreFrom(q + more))
        assertEquals("Up next · 3", QueueText.upNext(QueueText.after(q + more, q[0])))
    }

    @Test
    fun theDjsSongsAreNoReasonForTheWordsToMove() {
        val dj = song("d", QueueMarks.DJ)
        // above the first of the added ones, wherever the DJ put its own
        assertEquals(3, QueueText.moreFrom(listOf(song("a"), song("b"), dj) + more))
        assertEquals(1, QueueText.moreFrom(listOf(song("a"), more[0], dj, more[1], dj)))
        assertEquals("a queue of yours with its songs at the end", -1, QueueText.moreFrom(listOf(song("a"), dj, dj)))
        assertEquals("Up next · 2", QueueText.upNext(listOf(song("b"), dj) + more))
    }

    @Test
    fun bothQueueListsShowIt() {
        fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText()
        // one list draws the words for both screens
        assertTrue(src("QueueList.kt").contains("?: MoreLikeThisLabel()"))
        assertTrue(src("QueueList.kt").contains("queueRows(shown) { item ->"))
        assertTrue(src("TvQueue.kt").contains("queueRows(rows) { item ->"))
        assertTrue(src("TvMusicNowPlaying.kt").contains("Segment(QueueText.upNext(upcoming), "))
    }
}
