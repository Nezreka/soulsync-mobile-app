package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** the now playing widget is saved off the main thread, newest only: on a shield
 * with a busy disk the player froze for seconds at every song (Dec 23 2026) */
class LatestOnlyTest {
    private val jobs = ArrayDeque<Runnable>()
    private val saved = mutableListOf<WidgetSong<String>>()
    private val desk = LatestOnly<WidgetSong<String>>(jobs::addLast, { before, now -> now.after(before) }) { saved += it }

    private fun song(key: String?, playing: Boolean = true, art: String? = null) = WidgetSong(key, key, "artist", playing, art)
    private fun runAll() { while (jobs.isNotEmpty()) jobs.removeFirst().run() }

    @Test
    fun `the caller never does the work`() {
        desk.put(song("1"))
        assertEquals(emptyList<Any>(), saved)
        runAll()
        assertEquals(listOf(song("1")), saved)
    }

    @Test
    fun `forty skips while the disk is busy are saved once, the last one`() {
        (1..40).forEach { desk.put(song("$it")) }
        assertEquals(1, jobs.size)
        runAll()
        assertEquals(listOf(song("40")), saved)
    }

    @Test
    fun `what comes after a save is saved too`() {
        desk.put(song("1"))
        runAll()
        desk.put(song("2"))
        runAll()
        assertEquals(listOf("1", "2"), saved.map { it.key })
    }

    @Test
    fun `the same item keeps the cover that came before the pause`() {
        desk.put(song("1"))
        desk.put(song("1", art = "cover"))
        desk.put(song("1", playing = false))
        runAll()
        assertEquals(listOf(song("1", playing = false, art = "cover")), saved)
    }

    @Test
    fun `another item, or nothing at all, never gets the last one's cover`() {
        desk.put(song("1", art = "cover"))
        desk.put(song("2"))
        runAll()
        assertNull(saved.single().art)
        desk.put(song(null, art = "cover"))
        desk.put(song(null))
        runAll()
        assertNull(saved.last().art)
    }

    @Test
    fun `a save that fails doesn't stop the next one`() {
        val done = mutableListOf<Int>()
        val failing = LatestOnly<Int>(jobs::addLast, { _, now -> now }) { if (it == 1) error("disk full") else done += it }
        failing.put(1)
        runAll()
        failing.put(2)
        runAll()
        assertEquals(listOf(2), done)
    }
}
