package net.ssync.app

import net.ssync.pairing.fireTvName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FireTvNameTest {
    @Test
    fun theNameItsOwnerGaveIt() {
        assertEquals("Living Room Fire TV", fireTvName(true, " Living Room Fire TV ", "AFTKA"))
    }

    @Test
    fun aModelNumberIsNotAName() {
        assertEquals("Fire TV (AFTKA)", fireTvName(true, "AFTKA", "AFTKA"))
        assertEquals("Fire TV (AFTKA)", fireTvName(true, null, "AFTKA"))
        assertEquals("Fire TV", fireTvName(true, "  ", ""))
    }

    @Test
    fun everythingElseKeepsItsName() {
        assertNull(fireTvName(false, "Boulder's Shield", "SHIELD Android TV"))
    }
}
