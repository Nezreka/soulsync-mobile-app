package net.ssync.app.player

import net.ssync.player.ArtistTopTrack
import net.ssync.player.SonicAdventure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SonicAdventureTextTest {
    private fun t(id: Int) = ArtistTopTrack(id = id, title = "s$id", artist = "a", album = null, albumId = null, durationMs = null, playCount = 0, imageUrl = null)

    @Test
    fun aJourneySaysHowManySongsAndWhere() {
        val a = SonicAdventure("adventure", null, listOf(t(1), t(2), t(3)))
        assertTrue(SonicAdventureText.playable(a))
        assertEquals("A journey of 3 songs to “ICU”", SonicAdventureText.result(a, "ICU"))
    }

    @Test
    fun noJourneySaysWhyAndDoesNotPlay() {
        val notYet = SonicAdventure("none", "not_analysed", emptyList())
        assertFalse(SonicAdventureText.playable(notYet))
        assertEquals("The sound analysis hasn't reached one of these songs yet. Try another.", SonicAdventureText.result(notYet, "x"))
        assertEquals("That song isn't one this profile can play", SonicAdventureText.result(SonicAdventure("none", "not_playable", emptyList()), "x"))
        assertEquals("Couldn't plan that journey", SonicAdventureText.result(null, "x"))
        // one song is nowhere to go
        assertFalse(SonicAdventureText.playable(SonicAdventure("adventure", null, listOf(t(1)))))
    }
}
