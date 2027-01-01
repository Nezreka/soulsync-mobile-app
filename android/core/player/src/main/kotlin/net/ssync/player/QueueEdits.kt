package net.ssync.player

import java.util.concurrent.atomic.AtomicLong

/** a queued song is a row with a name of its own: queued twice it is two rows, and an edit means one of them */
object QueueRows {
    private val run = System.nanoTime().toString(36)
    private val count = AtomicLong()

    fun next(): String = "$run-${count.incrementAndGet()}"

    /** later rows have bigger numbers */
    fun number(row: String): Long = row.substringAfterLast('-').toLongOrNull() ?: 0L
}

/** a queue by its rows */
data class PlayQueue(
    /** as the player lists them */
    val list: List<String>,
    /** as they play: the same, unless it's shuffled */
    val order: List<String> = list,
    /** the row playing */
    val now: String,
    val shuffled: Boolean = false,
) {
    val at: Int get() = order.indexOf(now)
    val ahead: List<String> get() = order.subList(at + 1, order.size)
}

/** what "Order by sound" was asked about: the rows still to come then, and the songs sent */
data class SoundAsk(val now: Int?, val rows: Set<String>, val songs: List<Int>)

/**
 * every change a person can make to the queue. each gives the whole queue as it
 * should be, or null when there is nothing to change. none of them loses or
 * doubles a row, or touches the one playing. shuffled, a move changes what
 * plays when and leaves the queue's own order alone.
 */
object QueueEdits {
    /** the server orders this many songs at a time */
    const val MOST_ORDERED = 200

    /** [row] right after [anchor]. the one playing, one already played, or none: right after the one playing */
    fun after(q: PlayQueue, row: String, anchor: String?): PlayQueue? {
        if (row == q.now || row == anchor || row !in q.order) return null
        val order = q.order.toMutableList().apply { remove(row) }
        val playing = order.indexOf(q.now)
        order.add(maxOf(anchor?.let(order::indexOf) ?: -1, playing) + 1, row)
        return arranged(q, order)
    }

    fun next(q: PlayQueue, row: String): PlayQueue? = after(q, row, q.now)

    /** one earlier, never above the one playing */
    fun up(q: PlayQueue, row: String): PlayQueue? {
        val at = q.ahead.indexOf(row)
        if (at < 1) return null
        return after(q, row, q.ahead.getOrNull(at - 2))
    }

    fun down(q: PlayQueue, row: String): PlayQueue? {
        val at = q.ahead.indexOf(row)
        if (at < 0) return null
        return after(q, row, q.ahead.getOrNull(at + 1) ?: return null)
    }

    fun remove(q: PlayQueue, row: String): PlayQueue? =
        if (row == q.now || row !in q.order) null else without(q, setOf(row))

    /** everything after the one playing goes */
    fun clear(q: PlayQueue): PlayQueue? = if (q.ahead.isEmpty()) null else without(q, q.ahead.toSet())

    /** the DJ's songs: [out] go, and the second of each pair comes right after the first. none goes above the one playing */
    fun picks(q: PlayQueue, out: Set<String>, put: List<Pair<String, String>>): PlayQueue? {
        fun of(rows: List<String>): List<String> {
            val to = rows.filterTo(ArrayList()) { it == q.now || it !in out }
            for ((after, row) in put) if (row !in to) to.indexOf(after).takeIf { it >= 0 }?.let { to.add(it + 1, row) }
            return to
        }
        val list = of(q.list)
        return q.copy(list = list, order = if (q.shuffled) of(q.order) else list).takeIf { it != q }
    }

    /** [rows] are to play next, in their order */
    fun lead(q: PlayQueue, rows: List<String>): PlayQueue? {
        val first = rows.filter { it != q.now && it in q.order }
        val rest = q.order.filter { it !in first }
        val at = rest.indexOf(q.now) + 1
        return arranged(q, rest.subList(0, at) + first + rest.subList(at, rest.size))
    }

    fun soundAsk(q: PlayQueue, song: (String) -> Int?): SoundAsk? {
        val now = song(q.now)
        val songs = q.ahead.mapNotNull(song)
        if (songs.size < 2) return null
        return SoundAsk(now, q.ahead.toSet(), (listOfNotNull(now) + songs).take(MOST_ORDERED))
    }

    /**
     * the queue in the order the server gave for [ask], by the web player's
     * rules (engine.ts flowQueue). the queue went on while it was asked: songs
     * put next since stay next, a song queued twice is placed once and its
     * other row goes after, as do the ones without a place. another queue
     * altogether is left alone.
     */
    fun arrange(q: PlayQueue, ask: SoundAsk, answer: List<Int>, song: (String) -> Int?): PlayQueue? {
        if (answer.size < 2) return null
        val ahead = q.ahead
        val from = ahead.indexOfFirst { it in ask.rows }
        if (from < 0) return null
        val open = ahead.subList(from, ahead.size)
        val waiting = HashMap<Int, ArrayDeque<String>>()
        open.forEach { row -> song(row)?.let { waiting.getOrPut(it) { ArrayDeque() }.addLast(row) } }
        val placed = answer.mapNotNullTo(LinkedHashSet()) { id -> if (id == ask.now) null else waiting[id]?.removeFirstOrNull() }
        return arranged(q, q.order.subList(0, q.at + 1) + ahead.subList(0, from) + placed + open.filter { it !in placed })
    }

    /**
     * takes the edit that made [before] into [after] back. the queue may have
     * moved on since: what was heard stays heard, songs added since stay, and
     * so does what the service let go by itself ([ownPick]: a row it added on
     * its own, those stay last). null: it's another queue, or shuffle changed
     */
    fun undo(q: PlayQueue, before: PlayQueue, after: PlayQueue, ownPick: (String) -> Boolean = { false }): PlayQueue? {
        if (q.shuffled != before.shuffled) return null
        val here = q.order.toHashSet()
        val left = after.order.toHashSet()
        if (left.none { it in here }) return null
        val back = before.order.filter { it !in left && it !in here }
        val known = before.order.filter { it in here || it in back }

        val heard = q.order.subList(0, q.at + 1)
        val passed = known.indexOf(q.now).takeIf { it >= 0 } ?: known.size
        val was = before.order.subList(0, before.at).toHashSet()
        val again = known.filterIndexed { i, row -> i < passed && row in was && row !in heard }
        val played = woven(heard.dropLast(1), again, known) + q.now

        val done = played.toHashSet()
        val ahead = known.filterTo(ArrayList()) { it !in done }
        val old = known.toHashSet()
        val since = q.ahead
        val lastOld = since.indexOfLast { it in old }
        val end = ArrayList<String>()
        var prior: String? = null
        since.forEachIndexed { i, row ->
            if (row !in old && (ownPick(row) || (lastOld >= 0 && i > lastOld))) {
                end += row
            } else {
                if (row !in old) ahead.add(prior?.let(ahead::indexOf)?.plus(1) ?: 0, row)
                prior = row
            }
        }
        val order = played + ahead + end
        if (!q.shuffled) return arranged(q, order)
        val list = woven(q.list, back, before.list)
        return q.copy(list = list, order = order).takeIf { it != q }
    }

    /** [rows] put into [into] where [guide] has them: each after the nearest one before it that's there */
    private fun woven(into: List<String>, rows: List<String>, guide: List<String>): List<String> {
        if (rows.isEmpty()) return into
        val out = into.toMutableList()
        val add = rows.toHashSet()
        val there = into.toHashSet()
        var prior: String? = null
        for (row in guide) {
            if (row in add) {
                out.add(prior?.let(out::indexOf)?.plus(1) ?: 0, row)
                prior = row
            } else if (row in there) {
                prior = row
            }
        }
        return out
    }

    private fun arranged(q: PlayQueue, order: List<String>): PlayQueue? = when {
        order == q.order -> null
        q.shuffled -> q.copy(order = order)
        else -> q.copy(list = order, order = order)
    }

    private fun without(q: PlayQueue, rows: Set<String>) =
        q.copy(list = q.list.filter { it !in rows }, order = q.order.filter { it !in rows })
}

/** one thing to do to the player's list. places are the list's as the steps before left it */
sealed interface QueueStep {
    data class Remove(val from: Int, val to: Int) : QueueStep
    data class Move(val from: Int, val to: Int) : QueueStep
    data class Put(val at: Int, val rows: List<String>) : QueueStep
    /** the rows from [from] until [to] become [rows], in one go */
    data class Swap(val from: Int, val to: Int, val rows: List<String>) : QueueStep
    /** a shuffled queue plays its list in this order */
    data class Order(val places: List<Int>) : QueueStep
}

/** how the player's list gets from one queue to another: never through the song playing, so it doesn't stop */
object QueuePlan {
    /** more scattered bits than this are done as whole stretches: each step makes the player go through its list */
    private const val MOST_BITS = 4

    fun steps(from: PlayQueue, to: PlayQueue): List<QueueStep> {
        val out = ArrayList<QueueStep>()
        if (from.list != to.list) listSteps(from, to, out)
        if (to.shuffled) {
            val stays = to.list.toHashSet()
            // rows only taken out leave the others in their order
            val asIs = out.all { it is QueueStep.Remove } && from.order.filter { it in stays } == to.order
            if (!asIs) {
                val place = to.list.withIndex().associate { (i, row) -> row to i }
                out += QueueStep.Order(to.order.map { place.getValue(it) })
            }
        }
        return out
    }

    private fun listSteps(from: PlayQueue, to: PlayQueue, out: MutableList<QueueStep>) {
        val stays = to.list.toHashSet()
        val had = from.list.toHashSet()
        val gone = runs(from.list) { it !in stays }
        val new = runs(to.list) { it !in had }
        if (gone.size + new.size <= MOST_BITS && from.list.filter { it in stays } == to.list.filter { it in had }) {
            gone.asReversed().forEach { out += QueueStep.Remove(it.first, it.last + 1) }
            new.forEach { out += QueueStep.Put(it.first, to.list.slice(it)) }
            return
        }
        oneMove(from.list, to.list, from.now)?.let {
            out += it
            return
        }
        val was = from.list.indexOf(from.now)
        val will = to.list.indexOf(to.now)
        stretch(from.list.subList(was + 1, from.list.size), to.list.subList(will + 1, to.list.size), was + 1, out)
        stretch(from.list.subList(0, was), to.list.subList(0, will), 0, out)
    }

    private fun oneMove(from: List<String>, to: List<String>, now: String): QueueStep.Move? {
        if (from.size != to.size) return null
        val a = from.indices.firstOrNull { from[it] != to[it] } ?: return null
        val b = from.indices.last { from[it] != to[it] }
        // the first went to the back of the stretch, or the last to its front
        if (from[a] != now && from[a] == to[b] && from.subList(a + 1, b + 1) == to.subList(a, b)) return QueueStep.Move(a, b)
        if (from[b] != now && from[b] == to[a] && from.subList(a, b) == to.subList(a + 1, b + 1)) return QueueStep.Move(b, a)
        return null
    }

    private fun stretch(from: List<String>, to: List<String>, start: Int, out: MutableList<QueueStep>) {
        if (from == to) return
        var a = 0
        while (a < from.size && a < to.size && from[a] == to[a]) a++
        var end = 0
        while (end < from.size - a && end < to.size - a && from[from.size - 1 - end] == to[to.size - 1 - end]) end++
        val old = from.size - end
        val rows = to.subList(a, to.size - end).toList()
        out += when {
            rows.isEmpty() -> QueueStep.Remove(start + a, start + old)
            old == a -> QueueStep.Put(start + a, rows)
            else -> QueueStep.Swap(start + a, start + old, rows)
        }
    }

    private fun runs(rows: List<String>, pick: (String) -> Boolean): List<IntRange> = buildList {
        var from = -1
        rows.forEachIndexed { i, row ->
            if (pick(row)) {
                if (from < 0) from = i
            } else if (from >= 0) {
                add(from until i)
                from = -1
            }
        }
        if (from >= 0) add(from until rows.size)
    }
}

/** the player as the editor sees it. [T]: what it plays */
interface QueueDeck<T> {
    /** the queue now; null: it's empty */
    fun look(): PlayQueue?
    fun item(row: String): T?
    fun remove(from: Int, to: Int)
    fun move(from: Int, to: Int)
    fun put(at: Int, items: List<T>)
    fun swap(from: Int, to: Int, items: List<T>)
    fun order(places: List<Int>)
    /** the steps of one edit: whoever follows the queue hears of it once they're all done */
    fun together(steps: () -> Unit)
    /** the rows left once what's next was cleared */
    fun cleared(rows: Set<String>) {}
    /** a person put this row where it is now */
    fun moved(row: String) {}
}

/** makes the edits on the player, and takes the last one back. on the player's thread */
class QueueEditor<T>(
    private val deck: QueueDeck<T>,
    /** the song's number in this library, for "Order by sound" */
    private val song: (T) -> Int? = { null },
    /** put there by the service, not by a person */
    private val ownPick: (T) -> Boolean = { false },
) {
    private class Done<T>(val before: PlayQueue, val after: PlayQueue, val gone: Map<String, T>)

    private var last: Done<T>? = null

    fun next(row: String) = edit({ deck.moved(row) }) { QueueEdits.next(it, row) }
    fun up(row: String) = edit({ deck.moved(row) }) { QueueEdits.up(it, row) }
    fun down(row: String) = edit({ deck.moved(row) }) { QueueEdits.down(it, row) }
    fun after(row: String, anchor: String?) = edit({ deck.moved(row) }) { QueueEdits.after(it, row, anchor) }
    fun remove(row: String) = edit { QueueEdits.remove(it, row) }
    fun clear() = edit({ deck.cleared(it.list.toHashSet()) }) { QueueEdits.clear(it) }

    fun soundAsk(): SoundAsk? = deck.look()?.let { QueueEdits.soundAsk(it, ::number) }
    fun arrange(ask: SoundAsk, answer: List<Int>) = edit { QueueEdits.arrange(it, ask, answer, ::number) }

    /** the last edit, taken back once */
    fun undo(): Boolean {
        val done = last ?: return false
        last = null
        val q = deck.look() ?: return false
        val to = QueueEdits.undo(q, done.before, done.after) { row -> deck.item(row)?.let(ownPick) == true } ?: return false
        deck.make(q, to) { deck.item(it) ?: done.gone[it] }
        return true
    }

    /** the DJ's own change, no person's: Undo still means the last thing somebody did. [put]: after which row, its name, the song */
    fun picks(out: Set<String>, put: List<Triple<String, String, T>>): Boolean {
        val q = deck.look() ?: return false
        val to = QueueEdits.picks(q, out, put.map { it.first to it.second }) ?: return false
        val new = put.associate { it.second to it.third }
        deck.make(q, to) { deck.item(it) ?: new[it] }
        return true
    }

    private fun number(row: String): Int? = deck.item(row)?.let(song)

    /** [then]: once it's made, before anyone hears of it */
    private fun edit(then: (PlayQueue) -> Unit = {}, change: (PlayQueue) -> PlayQueue?): Boolean {
        val q = deck.look() ?: return false
        val to = change(q) ?: return false
        val stays = to.list.toHashSet()
        val gone = q.list.filter { it !in stays }.mapNotNull { row -> deck.item(row)?.let { row to it } }.toMap()
        deck.make(q, to, { then(to) }) { deck.item(it) }
        last = Done(q, to, gone)
        return true
    }
}

/** takes the player from one queue to the other; [then] before anyone hears of it */
internal fun <T> QueueDeck<T>.make(from: PlayQueue, to: PlayQueue, then: () -> Unit = {}, item: (String) -> T?) {
    val steps = QueuePlan.steps(from, to)
    // read before the first step: a stretch takes rows out to put them in again
    val items = steps.flatMap { (it as? QueueStep.Put)?.rows ?: (it as? QueueStep.Swap)?.rows.orEmpty() }.associateWith { item(it)!! }
    together {
        for (step in steps) when (step) {
            is QueueStep.Remove -> remove(step.from, step.to)
            is QueueStep.Move -> move(step.from, step.to)
            is QueueStep.Put -> put(step.at, step.rows.map(items::getValue))
            is QueueStep.Swap -> swap(step.from, step.to, step.rows.map(items::getValue))
            is QueueStep.Order -> order(step.places)
        }
        then()
    }
}
