package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerBarTest {
    @Test
    fun `whoever never picked has the usual five`() {
        assertEquals(PlayerBar.USUAL, PlayerBar.read(null))
        assertEquals(PlayerBar.MOST, PlayerBar.USUAL.size)
    }

    @Test
    fun `what was picked comes back in its order`() {
        val bar = listOf(BarButton.QUEUE, BarButton.RADIO, BarButton.LYRICS)
        assertEquals(bar, PlayerBar.read(PlayerBar.write(bar)))
    }

    @Test
    fun `none at all is a choice too`() {
        assertEquals(emptyList<BarButton>(), PlayerBar.read(PlayerBar.write(emptyList())))
    }

    @Test
    fun `a name it doesn't know, one twice and one too many are left out`() {
        assertEquals(listOf(BarButton.RADIO, BarButton.DJ), PlayerBar.read("radio,moon,picks,radio"))
        assertEquals("the button somebody had before the DJ came", listOf(BarButton.MIX), PlayerBar.read("dj"))
        assertEquals(PlayerBar.MOST, PlayerBar.read(BarButton.entries.joinToString(",") { it.id }).size)
        assertEquals("nothing it knows isn't nothing picked", PlayerBar.USUAL, PlayerBar.read("moon"))
    }

    @Test
    fun `a tap takes one out or puts it last, and a full row says no`() {
        val without = PlayerBar.tapped(PlayerBar.USUAL, BarButton.SKINS)!!
        assertEquals(listOf(BarButton.LYRICS, BarButton.VISUALS, BarButton.DJ, BarButton.QUEUE), without)
        assertEquals(without + BarButton.RADIO, PlayerBar.tapped(without, BarButton.RADIO))
        assertNull(PlayerBar.tapped(PlayerBar.USUAL, BarButton.RADIO))
    }

    @Test
    fun `no two are called the same`() {
        assertEquals(BarButton.entries.size, BarButton.entries.map { it.id }.toSet().size)
        assertEquals(BarButton.entries.size, BarButton.entries.map { it.word }.toSet().size)
    }
}
