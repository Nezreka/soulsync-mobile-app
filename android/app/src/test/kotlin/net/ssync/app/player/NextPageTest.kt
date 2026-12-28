package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

class NextPageTest {

    @Test
    fun aListThatWasNeverDrawnAsksForNothing() {
        assertEquals(Int.MAX_VALUE, stillBelow(null, 0))
        assertEquals(Int.MAX_VALUE, stillBelow(null, 41))
        assertEquals(32, stillBelow(8, 41))
        assertEquals(0, stillBelow(40, 41))
    }

    @Test
    fun theCountIsTheRealOneWhereTheServerSaysIt() {
        assertEquals("1,234 albums", howMany(80, true, 1234, "album"))
        assertEquals("80+ albums", howMany(80, true, null, "album"))
        // nothing more to come: what's here is all there is, whatever the total says
        assertEquals("80 albums", howMany(80, false, 81, "album"))
        assertEquals("1 album", howMany(1, false, null, "album"))
    }
}
