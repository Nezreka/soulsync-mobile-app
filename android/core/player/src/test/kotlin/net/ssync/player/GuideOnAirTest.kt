package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuideOnAirTest {
    private val slots = listOf(
        GuideOnAir.Slot(1000, 2800, "episode", "a"),
        GuideOnAir.Slot(2800, 4600, "episode", "b"),
        GuideOnAir.Slot(4600, 4630, "commercial", "c"),
        GuideOnAir.Slot(4630, 7000, "movie", "d"),
    )

    @Test fun `behind the clock joins what is on at its minute`() {
        // a finished, the clock is 400 s into b: the channel fell behind
        assertEquals(GuideOnAir.Pick(1, 400), GuideOnAir.next(slots, 3200, "episode", "a"))
    }

    @Test fun `on time starts the next one from its top`() {
        assertEquals(GuideOnAir.Pick(1, 0), GuideOnAir.next(slots, 2803, "episode", "a"))
    }

    @Test fun `a file a little short of its slot plays the next one, not itself again`() {
        assertEquals(GuideOnAir.Pick(1, 0), GuideOnAir.next(slots, 2700, "episode", "a"))
    }

    @Test fun `the last seconds of a program are skipped for the next one`() {
        assertEquals(GuideOnAir.Pick(2, 0), GuideOnAir.next(slots, 4590, "episode", "a"))
    }

    @Test fun `a gap starts the next thing on`() {
        val gap = listOf(GuideOnAir.Slot(100, 200, "episode", "x"), GuideOnAir.Slot(300, 400, "episode", "y"))
        assertEquals(GuideOnAir.Pick(1, 0), GuideOnAir.next(gap, 250, null, null))
    }

    @Test fun `nothing after the schedule says nothing`() {
        assertNull(GuideOnAir.next(slots, 9000, "movie", "d"))
        assertNull(GuideOnAir.next(slots, 6990, "movie", "d"))
        assertNull(GuideOnAir.next(emptyList(), 10, null, null))
    }
}
