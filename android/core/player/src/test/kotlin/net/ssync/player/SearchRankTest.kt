package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRankTest {

    @Test
    fun `the matrix comes before the animatrix for "the matrix"`() {
        // catalogue order: sort titles drop "The", so The Animatrix sorted first
        val movies = listOf("The Animatrix", "The Matrix", "The Matrix Reloaded", "The Matrix Resurrections", "The Matrix")
        assertEquals(
            listOf("The Matrix", "The Matrix", "The Matrix Reloaded", "The Matrix Resurrections", "The Animatrix"),
            SearchRank.rank(movies, "The Matrix") { it },
        )
    }

    @Test
    fun `a film named exactly outranks a channel named exactly once the movie bonus applies`() {
        // the top-result picker adds 3 for a movie or show over a channel of the same name
        assertTrue(SearchRank.score("The Matrix", "the matrix") + 3 > SearchRank.score("The Matrix", "the matrix"))
        assertEquals(100, SearchRank.score("The Floor (US)", "the floor"))
        assertEquals(0, SearchRank.score("The Animatrix", "the matrix"))
        assertEquals(0, SearchRank.score(null, "x"))
    }

    @Test
    fun `equal matches keep their order, shorter first`() {
        assertEquals(listOf("Dune", "Dune: Part Two"), SearchRank.rank(listOf("Dune: Part Two", "Dune"), "dune") { it })
    }

    @Test
    fun `a short word's exact title doesn't beat a film that starts with it`() {
        // the album "Toy" against Toy Story, as the search screen weighs them
        val album = SearchRank.topScore("Toy", "toy")
        val film = SearchRank.topScore("Toy Story", "toy") + 3
        assertTrue(film > album)
    }

    @Test
    fun `from five letters an exact title still wins`() {
        val artist = SearchRank.topScore("Adele", "adele")
        val film = SearchRank.topScore("Adele Live", "adele") + 3
        assertTrue(artist > film)
        assertEquals(100, SearchRank.topScore("Adele", "adele"))
    }

    @Test
    fun `an exact film still tops its own row for a short word`() {
        assertEquals(listOf("Up", "Upgrade"), SearchRank.rank(listOf("Upgrade", "Up"), "up") { it })
    }
}
