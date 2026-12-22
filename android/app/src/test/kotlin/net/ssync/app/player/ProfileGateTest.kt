package net.ssync.app.player

import net.ssync.app.player.ProfileGate.Launch
import org.junit.Assert.assertEquals
import org.junit.Test

/** Settings, "Sign in automatically": the last profile, and its PIN still asked for */
class ProfileGateTest {
    private fun launch(picked: Boolean = false, auto: Boolean = true, last: String = "2", noPin: String? = null, open: String? = null) =
        ProfileGate.launch(picked, auto, last, noPin, open)

    @Test fun offItAsksWhoIsWatching() {
        assertEquals(Launch.ASK, launch(auto = false))
        assertEquals(Launch.ASK, launch(auto = false, open = "2", noPin = "2"))
        // once a launch
        assertEquals(Launch.STRAIGHT_IN, launch(picked = true, auto = false))
    }

    @Test fun onItOpensAsTheLastProfile() {
        assertEquals(Launch.STRAIGHT_IN, launch(open = "2"))
        // a PIN, or not known yet: the server is asked, and the PIN pad comes first
        assertEquals(Launch.LAST_PROFILE, launch())
        assertEquals(Launch.LAST_PROFILE, launch(open = "5"))
    }

    @Test fun onlyTheProfileThatSaidSoSkipsItsPin() {
        assertEquals(Launch.STRAIGHT_IN, launch(last = "1", noPin = "1"))
        assertEquals(Launch.LAST_PROFILE, launch(last = "3", noPin = "1"))
    }
}
