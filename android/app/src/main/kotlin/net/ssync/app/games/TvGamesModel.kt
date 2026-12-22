package net.ssync.app.games

import androidx.compose.ui.graphics.Color
import net.ssync.player.GameNames
import net.ssync.player.GameSession
import net.ssync.player.GamesCatalog
import net.ssync.player.PlayerGame

/** a console family's own color, behind its name and its tiles */
internal fun systemTint(system: String): Color {
    val s = system.lowercase()
    return when {
        s.startsWith("ps") || s in setOf("vita", "pc") -> if (s == "pc") Color(0xFF22A559) else Color(0xFF1C6FE0)
        s.startsWith("xbox") || s == "x360" -> Color(0xFF2E9E3E)
        s in setOf("genesis", "megadrive", "md", "saturn", "dreamcast", "dc", "segacd", "sega32x", "32x", "mastersystem", "sms", "gamegear", "gg") -> Color(0xFF1786D8)
        s in setOf("gc", "gamecube", "ngc") -> Color(0xFF6A5ACD)
        s in setOf("nes", "snes", "n64", "wii", "wiiu", "switch", "gb", "gbc", "gba", "nds", "ds", "3ds", "n3ds", "fds", "virtualboy") -> Color(0xFFD9323E)
        else -> Color(0xFF7C5CFF)
    }
}

/** what the top of the page says about the one you're on */
internal data class GamesHero(
    val key: String,
    val eyebrow: String,
    val title: String,
    val tint: Color,
    val meta: List<String> = emptyList(),
    val chips: List<String> = emptyList(),
    val text: String? = null,
    /** a wide picture for the whole top of the page */
    val backdrop: String? = null,
    /** its box, shown standing when there's no wide picture */
    val cover: String? = null,
)

internal fun PlayerGame.hero(): GamesHero = GamesHero(
    key = "game-$id",
    eyebrow = systemName.ifBlank { system.uppercase() },
    title = GameNames.shown(name),
    tint = systemTint(system),
    meta = listOfNotNull(
        year?.toString(),
        developer?.takeIf { it.isNotBlank() },
        genres.take(2).joinToString(", ").takeIf { it.isNotBlank() },
        maxPlayers?.takeIf { it > 1 }?.let { if (coop) "1-$it players, co-op" else "1-$it players" },
        playedText(playSeconds),
    ),
    chips = listOfNotNull(
        "Instant Resume".takeIf { hasInstantResume },
        "★ Favorite".takeIf { favorite },
        ageRating?.takeIf { it.isNotBlank() },
        "$discCount discs".takeIf { discCount > 1 },
    ),
    // one paragraph: a blank line in it cost a line of the few there are
    text = summary?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotBlank() },
    backdrop = backdropUrl,
    cover = boxartUrl,
)

/** a row of the Games page */
internal data class GamesShelf(val id: String, val title: String, val wide: Boolean, val tiles: List<GamesTile>)

internal sealed interface GamesTile {
    val key: String

    data class Game(override val key: String, val game: PlayerGame) : GamesTile
    data class Live(override val key: String, val session: GameSession) : GamesTile
    data class System(override val key: String, val code: String, val name: String, val count: Int, val covers: List<String>) : GamesTile
    /** the end of a console's row: the rest of them */
    data class All(override val key: String, val code: String, val name: String, val count: Int) : GamesTile
}

/** more than this in a row is a page of its own */
internal const val SHELF_GAMES = 24

/** what a console's games are listed by on its own page */
internal enum class GameOrder(val label: String) { NAME("A to Z"), RECENT("Recently played"), MOST("Most played"), NEW("Not played yet") }

internal object TvGames {
    fun shelves(cat: GamesCatalog, live: List<GameSession>): List<GamesShelf> {
        val byId = cat.games.associateBy { it.id }
        val bySystem = cat.games.groupBy { it.system }
        val out = mutableListOf<GamesShelf>()
        fun row(id: String, title: String, wide: Boolean, tiles: List<GamesTile>) {
            if (tiles.isNotEmpty()) out += GamesShelf(id, title, wide, tiles)
        }
        row("continue", "Continue playing", true, cat.continuePlaying.mapNotNull { byId[it.gameId] }.distinctBy { it.id }.map { GamesTile.Game("continue-${it.id}", it) })
        row("live", "Live now", true, live.map { GamesTile.Live("live-${it.id}", it) })
        row("favorites", "Favorites", false, cat.favorites.mapNotNull { byId[it] }.map { GamesTile.Game("fav-${it.id}", it) })
        val systems = cat.systems.mapNotNull { s -> bySystem[s.code]?.let { s to it } }
        // with a couple of consoles their rows are right there
        if (systems.size > 2) {
            row(
                "systems", "Your consoles", true,
                systems.map { (s, list) ->
                    GamesTile.System("sys-${s.code}", s.code, s.name, list.size, list.mapNotNull { it.boxartUrl }.take(3))
                },
            )
        }
        for ((s, list) in systems) {
            val shown = list.take(SHELF_GAMES).map { GamesTile.Game("${s.code}-${it.id}", it) }
            row("row-${s.code}", s.name, false, if (list.size > SHELF_GAMES) shown + GamesTile.All("all-${s.code}", s.code, s.name, list.size) else shown)
        }
        return out
    }

    fun ordered(games: List<PlayerGame>, by: GameOrder): List<PlayerGame> {
        val named = games.sortedBy { sortName(it.name) }
        return when (by) {
            GameOrder.NAME -> named
            GameOrder.RECENT -> named.filter { it.lastPlayedAt != null }.sortedByDescending { it.lastPlayedAt }
            GameOrder.MOST -> named.filter { it.playSeconds > 0 }.sortedByDescending { it.playSeconds }
            GameOrder.NEW -> named.filter { it.playSeconds == 0L && it.lastPlayedAt == null }
        }
    }

    /** the same console's games most like this one: sharing its genres, then the ones you've played */
    fun alike(games: List<PlayerGame>, game: PlayerGame, most: Int = 18): List<PlayerGame> =
        games.filter { it.system == game.system && it.id != game.id }
            .sortedWith(
                compareByDescending<PlayerGame> { g -> g.genres.count { it in game.genres } }
                    .thenByDescending { it.playSeconds }.thenBy { sortName(it.name) },
            )
            .take(most)

    /** the orders with something in them: a console nobody played has one */
    fun orders(games: List<PlayerGame>): List<GameOrder> =
        GameOrder.entries.filter { it == GameOrder.NAME || ordered(games, it).let { l -> l.isNotEmpty() && (it != GameOrder.NEW || l.size < games.size) } }

    private fun sortName(name: String) = GameNames.shown(name).lowercase().removePrefix("the ").removePrefix("a ")
}
