package net.ssync.player.pocket

import net.ssync.player.pocket.PocketRemote.Arrow
import net.ssync.player.pocket.PocketRemote.Place
import org.junit.Assert.assertEquals
import org.junit.Test

class PocketRemoteTest {
    @Test
    fun onTheSongTheArrowsAreTheKeysOfTheWheel() {
        val keys = Arrow.entries.associateWith { PocketRemote.does(it, Place.SONG) }
        assertEquals(Wheel.Key.MENU, keys[Arrow.UP]!!.key)
        assertEquals(Wheel.Key.PLAY, keys[Arrow.DOWN]!!.key)
        assertEquals(Wheel.Key.PREVIOUS, keys[Arrow.LEFT]!!.key)
        assertEquals(Wheel.Key.NEXT, keys[Arrow.RIGHT]!!.key)
        assertEquals(Wheel.Key.PICK, keys[Arrow.OK]!!.key)
        assertEquals(listOf(0, 0, 0, 0, 0), keys.values.map { it.steps })
    }

    @Test
    fun inAListUpAndDownTurnItAndNothingSkipsASong() {
        assertEquals(-1, PocketRemote.does(Arrow.UP, Place.LIST).steps)
        assertEquals(1, PocketRemote.does(Arrow.DOWN, Place.LIST).steps)
        assertEquals(Wheel.Key.MENU, PocketRemote.does(Arrow.LEFT, Place.LIST).key)
        assertEquals(Wheel.Key.PICK, PocketRemote.does(Arrow.RIGHT, Place.LIST).key)
        val skips = setOf(Wheel.Key.NEXT, Wheel.Key.PREVIOUS)
        assertEquals(emptyList<Arrow>(), Arrow.entries.filter { PocketRemote.does(it, Place.LIST).key in skips })
    }

    @Test
    fun leftAndRightWindTheSongAndMoveTheBat() {
        for (place in listOf(Place.SEEK, Place.GAME)) {
            assertEquals(-1, PocketRemote.does(Arrow.LEFT, place).steps)
            assertEquals(1, PocketRemote.does(Arrow.RIGHT, place).steps)
            // up is still the way out
            assertEquals(Wheel.Key.MENU, PocketRemote.does(Arrow.UP, place).key)
        }
    }

    @Test
    fun aHeldArrowGetsFasterOnlyInALongList() {
        assertEquals(listOf(1, 1, 1, 1), listOf(0, 12, 30, 80).map { PocketRemote.gear(it, 12) })
        assertEquals(listOf(1, 2, 4, 8), listOf(0, 12, 30, 80).map { PocketRemote.gear(it, 1000) })
        assertEquals(2, PocketRemote.gear(80, 50))
    }
}
