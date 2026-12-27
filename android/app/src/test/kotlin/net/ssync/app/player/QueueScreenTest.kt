package net.ssync.app.player

import androidx.compose.ui.input.key.Key
import java.io.File
import kotlin.random.Random
import net.ssync.player.QueueMarks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** the queue on Now Playing: where the focus goes, what a drag does, and what each screen offers */
class QueueScreenTest {
    private fun src(name: String) = File("src/main/kotlin/net/ssync/app/player/$name").readText().replace("\r\n", "\n")
    private fun song(id: String, added: String? = null) =
        ActivePlayable(itemType = "track", itemId = id, title = id, streamUrl = "s/$id", added = added, row = id)
    private fun songs(ids: String) = ids.map { song("$it") }
    private fun List<ActivePlayable>.ids() = joinToString("") { it.itemId }

    // ── the remote ──

    @Test
    fun theFocusStaysOnASongThatMoves() {
        assertEquals("b", QueueFocus.follow(listOf("a", "b", "c"), listOf("b", "a", "c"), "b"))
    }

    @Test
    fun aSongThatGoesHandsTheFocusToTheNextOne() {
        assertEquals("c", QueueFocus.follow(listOf("a", "b", "c"), listOf("a", "c"), "b"))
        // the last one: to the one before
        assertEquals("b", QueueFocus.follow(listOf("a", "b", "c"), listOf("a", "b"), "c"))
        // several at once
        assertEquals("d", QueueFocus.follow(listOf("a", "b", "c", "d"), listOf("a", "d"), "b"))
        // a new queue altogether, and none left
        assertEquals("x", QueueFocus.follow(listOf("a"), listOf("x", "y"), "a"))
        assertNull(QueueFocus.follow(listOf("a"), emptyList(), "a"))
    }

    @Test
    fun playNextLeavesTheFocusWhereItWas() {
        // c went to the top: the focus is on the third place still, not up there with it
        assertEquals("b", QueueFocus.place(listOf("a", "b", "c", "d"), listOf("c", "a", "b", "d"), "c"))
        assertNull(QueueFocus.place(listOf("a"), emptyList(), "a"))
    }

    @Test
    fun theFocusAlwaysLandsOnASongThatIsThere() {
        val r = Random(5)
        repeat(4_000) {
            val before = (0 until r.nextInt(1, 9)).map { "s$it" }.shuffled(r)
            val after = (before.filter { r.nextInt(3) > 0 } + (0 until r.nextInt(3)).map { "n$it" }).shuffled(r)
            val row = before.random(r)
            for (to in listOf(QueueFocus.follow(before, after, row), QueueFocus.place(before, after, row))) {
                if (after.isEmpty()) assertNull(to) else assertTrue(to in after)
            }
        }
    }

    @Test
    fun aSongsOptionsAreTheSameWhereverItIs() {
        fun labels(at: Int) = tvQueueActions(at, 5, canOrder = true, {}, {}, {}, {}, {}, {}).map { it.label }
        // the row under the remote must not go when the song reaches an end of the list
        assertEquals(listOf("Play next", "Move up", "Move down", "Remove", "Order by sound", "Clear what's next"), labels(2))
        assertEquals(labels(2), labels(0))
        assertEquals(labels(2), labels(4))
        val open = tvQueueActions(2, 5, canOrder = true, {}, {}, {}, {}, {}, {}).filter { it.keepOpen }.map { it.label }
        assertEquals(listOf("Move up", "Move down"), open)
        assertFalse(tvQueueActions(0, 1, canOrder = false, {}, {}, {}, {}, {}, {}).any { it.label == "Order by sound" })
    }

    @Test
    fun theRemoteDoesntLeaveAnOpenPanel() {
        assertTrue(TvPanelKeys.stays(Key.DirectionLeft, isFirst = false, isLast = false))
        assertTrue(TvPanelKeys.stays(Key.DirectionUp, isFirst = true, isLast = false))
        assertFalse(TvPanelKeys.stays(Key.DirectionUp, isFirst = false, isLast = true))
        assertTrue(TvPanelKeys.stays(Key.DirectionDown, isFirst = false, isLast = true))
        assertFalse(TvPanelKeys.stays(Key.DirectionDown, isFirst = true, isLast = false))
        assertFalse(TvPanelKeys.stays(Key.DirectionCenter, isFirst = true, isLast = true))
    }

    @Test
    fun theFocusMovesBeforeARowIsTakenAway() {
        val tv = src("TvQueue.kt")
        val follow = tv.substringAfter("LaunchedEffect(upcoming) {").substringBefore("val rows = ")
        assertTrue(follow.indexOf("state.focusOn(to)") in 0 until follow.indexOf("state.sync(upcoming)"))
        // while the remote is in the list it draws the rows of the step before
        assertTrue(tv.contains("val rows = if (state.held) state.drawn else upcoming"))
        // the panel goes once the list has the focus
        val close = tv.substringAfter("fun close(to: String?) {").substringBefore("\n    }\n")
        assertTrue(close.indexOf("state.focusOn(to)") in 0 until close.indexOf("state.open = null"))
        // a held OK and the menu key open the same options
        assertTrue(tv.contains("onLongClick = options,"))
        assertTrue(tv.contains("ev.key != Key.Menu"))
    }

    // ── the finger ──

    private fun slots(ids: String) = ids.mapIndexed { i, c -> QueueDragRules.Slot("$c", i * 100, 100) }

    @Test
    fun aDraggedSongChangesPlacesAtTheMiddleOfTheNextOne() {
        val q = songs("abcde")
        assertTrue(QueueDragRules.moved(q, slots("abcde"), "c", middle = 340f, now = "a") === q)
        assertEquals("abdce", QueueDragRules.moved(q, slots("abcde"), "c", middle = 360f, now = "a").ids())
        assertEquals("abdec", QueueDragRules.moved(q, slots("abcde"), "c", middle = 470f, now = "a").ids())
        assertEquals("acbde", QueueDragRules.moved(q, slots("abcde"), "c", middle = 140f, now = "a").ids())
    }

    @Test
    fun itStopsUnderTheSongPlaying() {
        val q = songs("abcde")
        assertEquals("abdce", QueueDragRules.moved(q, slots("abcde"), "d", middle = 0f, now = "b").ids())
        // a song that played already isn't dragged
        assertTrue(QueueDragRules.moved(q, slots("abcde"), "a", middle = 470f, now = "b") === q)
        assertTrue(QueueDragRules.moved(q, slots("abcde"), "b", middle = 470f, now = "b") === q)
    }

    @Test
    fun noDragLosesOrDoublesASong() {
        val r = Random(9)
        repeat(3_000) {
            var q = songs("abcdefgh")
            val now = "abcdefgh".random(r).toString()
            val row = "abcdefgh".random(r).toString()
            val done = q.takeWhile { it.row != now }.ids() + now
            repeat(6) {
                val shown = q.drop(r.nextInt(4)).take(5).ids()
                q = QueueDragRules.moved(q, slots(shown), row, r.nextInt(-100, 700).toFloat(), now)
                assertEquals("abcdefgh", q.ids().toList().sorted().joinToString(""))
                assertTrue(q.ids().startsWith(done))
            }
        }
    }

    @Test
    fun aSwipeToTheLeftTakesASongOut() {
        assertTrue(QueueDragRules.gone(-400f, 1000))
        // let go early, or the other way: it stays
        assertFalse(QueueDragRules.gone(-300f, 1000))
        assertFalse(QueueDragRules.gone(400f, 1000))
        assertFalse(QueueDragRules.gone(-1f, 0))
    }

    @Test
    fun itsDroppedBehindTheSongAboveIt() {
        assertEquals("b", QueueDragRules.above(songs("abc"), "c"))
        assertNull(QueueDragRules.above(songs("abc"), "a"))
    }

    @Test
    fun theListComesAlongAtItsEdges() {
        assertEquals(0f, QueueDragRules.scroll(300f, 400f, 1000, 100f))
        assertEquals(-0.5f, QueueDragRules.scroll(50f, 150f, 1000, 100f))
        assertEquals(-1f, QueueDragRules.scroll(-300f, -200f, 1000, 100f))
        assertEquals(0.5f, QueueDragRules.scroll(850f, 950f, 1000, 100f))
        assertEquals(1f, QueueDragRules.scroll(1100f, 1200f, 1000, 100f))
    }

    // ── what the list shows ──

    @Test
    fun moreLikeThisTakesAPlaceInTheList() {
        val q = songs("abc") + song("x", QueueMarks.SIMILAR) + song("y", QueueMarks.SIMILAR)
        assertEquals(2, listPlaceOf(q, "c"))
        assertEquals(4, listPlaceOf(q, "x"))
        assertEquals(5, listPlaceOf(q, "y"))
        assertEquals(-1, listPlaceOf(q, "z"))
        assertEquals(1, listPlaceOf(songs("abc"), "b"))
    }

    @Test
    fun theOrderIsAskedOnlyForSongsOfThisLibrary() {
        assertTrue(QueueText.canOrder(songs("12")))
        assertFalse(QueueText.canOrder(songs("1")))
        assertFalse(QueueText.canOrder(listOf(song("1"), song("2").copy(itemType = "audiobook"))))
        assertFalse(QueueText.canOrder(listOf(song("1"), song("2").copy(streamUrl = "http://s/api/friends/3/api/player/stream/track/2"))))
    }

    @Test
    fun aPhoneOffersEachChangeWithAnUndo() {
        val phone = src("QueueList.kt")
        for (label in listOf("\"Play next\"", "\"Remove\"", "\"Clear what's next\"", "\"Order by sound\"", "\"Undo\"", "\"Drag to move\"")) {
            assertTrue(label, phone.contains(label))
        }
        val changes = phone.substringAfter("internal class QueueChanges(").substringBefore("\n}\n")
        // no change goes past change(), which offers the undo
        assertEquals(2, Regex("""coordinator\.editQueue""").findAll(changes).count())
        assertTrue(changes.contains("if (done) offerUndo(line)"))
        assertTrue(changes.contains("coordinator.editQueue { undo() }"))
    }

    @Test
    fun aTapPlaysTheSongWithoutANewQueue() {
        assertTrue(src("QueueList.kt").contains("onClick = { coordinator.playFromQueue(item.row) }"))
        assertTrue(src("TvMusicNowPlaying.kt").contains("onPlay = { coordinator.playFromQueue(it.row) }"))
        val play = src("PlaybackCoordinator.kt").substringAfter("fun playFromQueue(row: String) {").substringBefore("\n    }\n")
        assertTrue(play.contains("controller.seekToDefaultPosition(place)"))
    }
}
