package net.ssync.app.player

import net.ssync.player.CatalogMovie
import net.ssync.player.CatalogShow
import net.ssync.player.ExtraRail
import net.ssync.player.HomeLibraries
import net.ssync.player.LibraryRow
import net.ssync.player.PlayerApiClient
import net.ssync.player.ProgressRow
import net.ssync.player.TitleCopies
import net.ssync.player.VideoCatalog

/**
 * the phone Home's rows that come out of the whole catalogue. plain functions,
 * not written inside the page: Android never compiles a function over 10,000
 * instructions, and with these inside it the page ran interpreted, the tv's too.
 */
internal object HomePhoneRows {
    fun billboard(catalog: VideoCatalog, copies: TitleCopies, api: PlayerApiClient): List<BillboardSlide> {
        val movies = newestMovies(catalog, copies).take(4).map { m ->
            BillboardSlide(
                kind = "movie",
                id = m.id,
                tmdbId = m.tmdbId,
                title = m.title,
                eyebrow = "New Release",
                subtitle = facts(m.year, m.contentRating, m.rating, m.genres),
                backdropUrl = api.artwork.movieBackdrop(m.id),
                posterUrl = api.artwork.moviePoster(m.id),
                addedAt = m.addedAt.orEmpty(),
                previewStreamUrl = api.streamUrl("movie", m.id.toString()),
            )
        }
        val shows = newestShows(catalog, copies).take(3).map { s ->
            val firstEpId = s.episodes.firstOrNull()?.firstOrNull()?.toString()?.trim('"')
            BillboardSlide(
                kind = "show",
                id = s.id,
                tmdbId = s.tmdbId,
                title = s.title,
                eyebrow = "New Series",
                subtitle = facts(s.year, s.contentRating, s.rating, s.genres),
                backdropUrl = api.artwork.showBackdrop(s.id),
                posterUrl = api.artwork.showPoster(s.id),
                addedAt = s.addedAt.orEmpty(),
                previewStreamUrl = firstEpId?.let { api.streamUrl("episode", it) },
            )
        }
        return (movies + shows).sortedByDescending { it.addedAt }.take(6)
    }

    private fun facts(year: Int?, contentRating: String?, rating: Double?, genres: List<String>): String =
        listOfNotNull(year?.toString(), contentRating, rating?.let { "★ %.1f".format(it) }, genres.firstOrNull()).joinToString(" • ")

    fun newestMovies(catalog: VideoCatalog, copies: TitleCopies): List<CatalogMovie> =
        copies.movies(catalog.movies.sortedByDescending { it.addedAt.orEmpty() })

    fun newestShows(catalog: VideoCatalog, copies: TitleCopies): List<CatalogShow> =
        copies.shows(catalog.shows.sortedByDescending { it.addedAt.orEmpty() })

    fun topMovies(catalog: VideoCatalog, copies: TitleCopies): List<CatalogMovie> =
        copies.movies(catalog.movies.sortedByDescending { it.rating ?: 0.0 }).take(10)

    fun topShows(catalog: VideoCatalog, copies: TitleCopies): List<CatalogShow> =
        copies.shows(catalog.shows.sortedByDescending { it.rating ?: 0.0 }).take(10)

    /** the "more like" rails narrowed to what is owned: (title, (kind, id) cards) */
    fun because(rails: List<ExtraRail>, catalog: VideoCatalog, copies: TitleCopies): List<Pair<String, List<Pair<String, Int>>>> {
        if (rails.isEmpty()) return emptyList()
        val movieByTmdb = catalog.movies.mapNotNull { m -> m.tmdbId?.let { it to m.id } }.toMap()
        val showByTmdb = catalog.shows.mapNotNull { sh -> sh.tmdbId?.let { it to sh.id } }.toMap()
        return rails.map { rail ->
            val cards = rail.items.mapNotNull { t ->
                when (t.kind) {
                    "movie" -> movieByTmdb[t.tmdbId]?.let { "movie" to it }
                    "show" -> showByTmdb[t.tmdbId]?.let { "show" to it }
                    else -> null
                }
            }.let { copies.cards(it) }
            rail.title.replaceFirst(Regex("^More like "), "Because you have ") to cards
        }.filter { it.second.size >= 4 }.take(2)
    }

    fun libraryMovies(rowIds: List<String>, catalog: VideoCatalog): Map<String, List<CatalogMovie>> = rowIds.mapNotNull { id ->
        val lib = (HomeLibraries.parse(id) as? LibraryRow.Recent)?.let { HomeLibraries.library(it, catalog.libraries) }
        if (lib?.kind == "movie") id to HomeLibraries.recentMovies(lib.id, catalog.movies, catalog.libraries).take(20) else null
    }.toMap()

    fun libraryShows(rowIds: List<String>, catalog: VideoCatalog): Map<String, List<CatalogShow>> = rowIds.mapNotNull { id ->
        val lib = (HomeLibraries.parse(id) as? LibraryRow.Recent)?.let { HomeLibraries.library(it, catalog.libraries) }
        if (lib?.kind == "show") id to HomeLibraries.recentShows(lib.id, catalog.shows, catalog.libraries).take(20) else null
    }.toMap()

    fun libraryContinue(rowIds: List<String>, catalog: VideoCatalog, started: List<ProgressRow>): Map<String, List<ProgressRow>> =
        rowIds.mapNotNull { id ->
            val lib = (HomeLibraries.parse(id) as? LibraryRow.Continue)?.let { HomeLibraries.library(it, catalog.libraries) }
                ?: return@mapNotNull null
            id to HomeLibraries.continueIn(lib, started, catalog.movies, catalog.shows, catalog.libraries)
        }.toMap()

    /** the time of year's row: its title and (kind, id, title) picks, another set each day */
    fun seasonal(catalog: VideoCatalog, copies: TitleCopies): Pair<String, List<Triple<String, Int, String>>> {
        val cal = java.util.Calendar.getInstance()
        val month = cal.get(java.util.Calendar.MONTH) // 0..11
        val daySeed = cal.get(java.util.Calendar.YEAR) * 1000 + cal.get(java.util.Calendar.DAY_OF_YEAR)
        val (label, genres) = when (month) {
            0 -> "Winter escape" to setOf("adventure", "sci-fi", "science fiction", "fantasy")
            1 -> "Date night & romance" to setOf("romance", "drama", "comedy")
            2 -> "Spring awakening" to setOf("comedy", "adventure", "family")
            3 -> "Mind-bending thrillers" to setOf("thriller", "mystery", "sci-fi", "science fiction")
            4 -> "Action blockbuster season" to setOf("action", "adventure", "sci-fi", "science fiction")
            5 -> "Summer vibes" to setOf("comedy", "adventure", "music", "family")
            6 -> "Summer blockbusters" to setOf("action", "adventure", "fantasy")
            7 -> "Late summer mysteries" to setOf("mystery", "crime", "thriller")
            8 -> "Back-to-school & drama" to setOf("drama", "documentary", "biography", "history")
            9 -> "October chills & Halloween" to setOf("horror", "thriller", "mystery")
            10 -> "Cozy autumn nights" to setOf("drama", "family", "comedy", "fantasy")
            else -> "Holiday & winter cinema" to setOf("family", "fantasy", "comedy", "animation")
        }
        val movieMatches = catalog.movies.filter { m -> m.genres.any { it.lowercase() in genres } }
            .map { Triple("movie", it.id, it.title) }
        val showMatches = catalog.shows.filter { s -> s.genres.any { it.lowercase() in genres } }
            .map { Triple("show", it.id, it.title) }
        val combined = (movieMatches + showMatches)
            .map { (k, id, t) -> Triple(k, if (k == "movie") copies.movieId(id) else copies.showId(id), t) }
            .distinctBy { it.first to it.second }
            .sortedBy { (k, id, _) -> ((id * 2654435761L) xor daySeed.toLong() xor k.hashCode().toLong()) }
            .take(18)
        return label to combined
    }

    /** today's genre and its best rated movies; null when no genre has four */
    fun genrePick(catalog: VideoCatalog, copies: TitleCopies): Pair<String, List<CatalogMovie>>? {
        val counts = mutableMapOf<String, Int>()
        catalog.movies.forEach { m -> m.genres.forEach { g -> counts[g] = (counts[g] ?: 0) + 1 } }
        val eligible = counts.entries.filter { it.value >= 4 }.map { it.key }.sorted()
        if (eligible.isEmpty()) return null
        val chosen = eligible[java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR) % eligible.size]
        return chosen to copies.movies(
            catalog.movies.filter { m -> m.genres.any { it.equals(chosen, ignoreCase = true) } }
                .sortedByDescending { it.rating ?: 0.0 },
        ).take(18)
    }

    fun genreMovies(rowIds: List<String>, catalog: VideoCatalog, copies: TitleCopies): Map<String, List<CatalogMovie>> =
        rowIds.filter { it.startsWith("genre:movie:") }.associateWith { id ->
            val genre = id.removePrefix("genre:movie:")
            copies.movies(catalog.movies.filter { m -> m.genres.any { it.equals(genre, ignoreCase = true) } })
        }

    fun genreShows(rowIds: List<String>, catalog: VideoCatalog, copies: TitleCopies): Map<String, List<CatalogShow>> =
        rowIds.filter { it.startsWith("genre:show:") }.associateWith { id ->
            val genre = id.removePrefix("genre:show:")
            copies.shows(catalog.shows.filter { s -> s.genres.any { it.equals(genre, ignoreCase = true) } })
        }

    /** what was added longest ago, another handful each day */
    fun rediscover(catalog: VideoCatalog, copies: TitleCopies): List<CatalogMovie> {
        val daySeed = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR).toLong()
        return copies.movies(catalog.movies.sortedBy { it.addedAt.orEmpty() })
            .take(40)
            .sortedBy { (it.id.toLong() * 1103515245L) xor daySeed }
            .take(18)
    }
}

/** what the live row was built from, and when: good for two minutes of the same catalogue */
internal class HomeLiveFrom(
    private val catalog: VideoCatalog,
    private val collections: List<net.ssync.player.StudioCollection>,
    private val atMs: Long,
) {
    fun keeps(catalog: VideoCatalog, collections: List<net.ssync.player.StudioCollection>, nowMs: Long): Boolean =
        this.catalog === catalog && this.collections == collections && nowMs - atMs in 0L until 120_000L
}
