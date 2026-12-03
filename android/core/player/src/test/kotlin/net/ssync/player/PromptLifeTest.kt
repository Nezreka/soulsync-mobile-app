package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptLifeTest {
    private var clock = 1_000_000L
    private fun life() = PromptLife(now = { clock })

    @Test
    fun goesAfterThirtySecondsNobodyUsedIt() {
        val l = life()
        l.start()
        clock += 29_999
        assertFalse(l.expired())
        clock += 1
        assertTrue(l.expired())
    }

    @Test
    fun holdsWhileUsedAndCarriesOnFromWhereItWas() {
        val l = life()
        l.start()
        clock += 20_000
        l.hold("focus")
        clock += 120_000
        assertFalse(l.expired())
        assertEquals(10_000L, l.leftMs())
        l.release("focus")
        // 10 seconds were left, not a fresh 30
        clock += 9_000
        assertFalse(l.expired())
        clock += 1_000
        assertTrue(l.expired())
    }

    @Test
    fun everyHoldHasToLetGo() {
        val l = life()
        l.start()
        l.hold("focus")
        l.hold("sheet")
        l.release("focus")
        clock += 60_000
        assertFalse(l.expired())
        l.release("sheet")
        clock += 30_000
        assertTrue(l.expired())
    }

    @Test
    fun aTitleKeepsItsClock() {
        PromptLives.forget()
        assertSame(PromptLives.of("movie:7"), PromptLives.of("movie:7"))
        PromptLives.forget()
    }

    @Test
    fun runningOutIsNotNowForThatTitle() {
        EndRating.forget()
        assertFalse(EndRating.hasTimedOut("movie", "7"))
        EndRating.timedOut("movie", "7")
        assertTrue(EndRating.hasTimedOut("movie", "7"))
        assertFalse(EndRating.hasTimedOut("movie", "8"))
        EndRating.forget()
    }
}
