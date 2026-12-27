package net.ssync.player

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlin.random.Random

/**
 * the order a shuffled queue plays in. media3's own drops new songs anywhere,
 * mostly before the one playing, where they're never heard: "Play next" and
 * "Add to queue" did nothing. here a new queue starts with its first song, a
 * song put on the end plays last, and one put in between plays right after the
 * song it was put behind.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class QueueOrder(val places: List<Int>, private val random: Random = Random(System.nanoTime())) : ShuffleOrder {
    private val turn = IntArray(places.size).also { turns -> places.forEachIndexed { i, place -> turns[place] = i } }

    override fun getLength(): Int = places.size
    override fun getNextIndex(index: Int): Int = places.getOrElse(turn[index] + 1) { C.INDEX_UNSET }
    override fun getPreviousIndex(index: Int): Int = places.getOrElse(turn[index] - 1) { C.INDEX_UNSET }
    override fun getFirstIndex(): Int = places.firstOrNull() ?: C.INDEX_UNSET
    override fun getLastIndex(): Int = places.lastOrNull() ?: C.INDEX_UNSET

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        if (places.isEmpty()) return startingWith(0, insertionCount, random)
        val new = (insertionIndex until insertionIndex + insertionCount).toList()
        val moved = places.map { if (it >= insertionIndex) it + insertionCount else it }
        val at = if (insertionIndex == places.size) moved.size else moved.indexOf(insertionIndex - 1) + 1
        return QueueOrder(moved.subList(0, at) + new + moved.subList(at, moved.size), random)
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder {
        val gone = indexToExclusive - indexFrom
        return QueueOrder(
            places.filter { it < indexFrom || it >= indexToExclusive }.map { if (it >= indexToExclusive) it - gone else it },
            random,
        )
    }

    override fun cloneAndClear(): ShuffleOrder = QueueOrder(emptyList(), random)

    companion object {
        /** [first] plays, then all the others in any order */
        fun startingWith(first: Int, count: Int, random: Random = Random(System.nanoTime())): QueueOrder =
            QueueOrder(if (count == 0) emptyList() else listOf(first) + (0 until count).filter { it != first }.shuffled(random), random)
    }
}
