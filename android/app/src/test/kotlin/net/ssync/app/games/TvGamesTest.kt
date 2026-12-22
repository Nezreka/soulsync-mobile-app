package net.ssync.app.games

import net.ssync.player.ContinueGame
import net.ssync.player.GameSystemCount
import net.ssync.player.GamesCatalog
import net.ssync.player.PlayerGame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** what the tv's Games page is made of */
class TvGamesTest {
    private fun game(id: Int, system: String, name: String = "Game $id", played: Long = 0, last: String? = null, genres: List<String> = emptyList()) =
        PlayerGame(id = id, name = name, system = system, systemName = system.uppercase(), playSeconds = played, lastPlayedAt = last, genres = genres)

    private fun catalog(games: List<PlayerGame>, continuing: List<Int> = emptyList(), favorites: List<Int> = emptyList()) = GamesCatalog(
        ready = true, games = games, favorites = favorites,
        systems = games.groupBy { it.system }.map { (s, l) -> GameSystemCount(s, s.uppercase(), l.size) },
        continuePlaying = continuing.map { ContinueGame(gameId = it) },
    )

    @Test
    fun `what you were playing comes first, a gone game is left out`() {
        val rows = TvGames.shelves(catalog(listOf(game(1, "ps2"), game(2, "ps2")), continuing = listOf(2, 99)), emptyList())
        assertEquals(listOf("continue", "row-ps2"), rows.map { it.id })
        assertEquals(listOf("continue-2"), rows[0].tiles.map { it.key })
    }

    @Test
    fun `the consoles get a row of their own past two`() {
        val two = listOf(game(1, "ps1"), game(2, "ps2"))
        assertTrue(TvGames.shelves(catalog(two), emptyList()).none { it.id == "systems" })
        assertTrue(TvGames.shelves(catalog(two + game(3, "gc")), emptyList()).any { it.id == "systems" })
    }

    @Test
    fun `a long console ends in all of them`() {
        val many = (1..SHELF_GAMES + 1).map { game(it, "ps2") }
        val row = TvGames.shelves(catalog(many), emptyList()).single()
        assertEquals(SHELF_GAMES + 1, row.tiles.size)
        assertEquals(many.size, (row.tiles.last() as GamesTile.All).count)
        val fits = TvGames.shelves(catalog(many.dropLast(1)), emptyList()).single()
        assertTrue(fits.tiles.none { it is GamesTile.All })
    }

    @Test
    fun `no two tiles on the page share a key`() {
        val rows = TvGames.shelves(catalog((1..5).map { game(it, "s$it") }, continuing = listOf(1), favorites = listOf(1)), emptyList())
        val keys = rows.flatMap { r -> r.tiles.map { it.key } }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun `the orders, and only the ones with something to say`() {
        val games = listOf(
            game(1, "ps2", "Zone, The", played = 50, last = "2026-12-01"),
            game(2, "ps2", "Alpha", played = 900, last = "2026-11-01"),
            game(3, "ps2", "The Middle"),
        )
        assertEquals(listOf(2, 3, 1), TvGames.ordered(games, GameOrder.NAME).map { it.id })
        assertEquals(listOf(1, 2), TvGames.ordered(games, GameOrder.RECENT).map { it.id })
        assertEquals(listOf(2, 1), TvGames.ordered(games, GameOrder.MOST).map { it.id })
        assertEquals(listOf(3), TvGames.ordered(games, GameOrder.NEW).map { it.id })
        assertEquals(GameOrder.entries, TvGames.orders(games))
        assertEquals(listOf(GameOrder.NAME), TvGames.orders(listOf(game(4, "ps2"))))
    }

    @Test
    fun `more like this shares a genre first and never offers itself`() {
        val me = game(1, "ps2", genres = listOf("Racing"))
        val got = TvGames.alike(listOf(me, game(2, "ps2", played = 500), game(3, "ps2", genres = listOf("Racing")), game(4, "gc", genres = listOf("Racing"))), me)
        assertEquals(listOf(3, 2), got.map { it.id })
    }
}
