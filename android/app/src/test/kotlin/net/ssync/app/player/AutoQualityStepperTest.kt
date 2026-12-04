package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoQualityStepperTest {
    @Test
    fun startup_and_seek_buffering_never_count() {
        val s = AutoQualityStepper()
        s.settle(0)
        assertNull(s.onStall(500, "direct"))      // filling up after the start
        s.ready(1_000)
        assertNull(s.onStall(5_000, "direct"))    // inside the settle window
        s.settle(20_000)                          // a seek
        assertNull(s.onStall(20_500, "direct"))
    }

    @Test
    fun two_real_stalls_in_a_minute_step_down_one_rung() {
        val s = AutoQualityStepper()
        s.settle(0); s.ready(1_000)
        assertNull(s.onStall(20_000, "direct"))
        s.ready(22_000)
        assertEquals("1080p", s.onStall(40_000, "direct"))
        // the switch settles: its own buffering doesn't count
        assertNull(s.onStall(40_500, "1080p"))
        s.ready(43_000)
        assertNull(s.onStall(60_000, "1080p"))
        s.ready(61_000)
        assertEquals("720p", s.onStall(70_000, "1080p"))
    }

    @Test
    fun stalls_far_apart_never_step_and_480p_is_the_floor() {
        val s = AutoQualityStepper()
        s.settle(0); s.ready(1_000)
        assertNull(s.onStall(20_000, "direct"))
        s.ready(21_000)
        assertNull(s.onStall(200_000, "direct"))  // over a minute later: starts over
        assertNull(AutoQualityStepper.nextRung("480p"))
    }
}
