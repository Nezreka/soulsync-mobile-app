package net.ssync.app.player

import net.ssync.player.CatalogMovie
import net.ssync.player.CatalogShow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** plex's smart filters on the movie and show libraries */
class SmartFiltersTest {
    private fun movie(
        id: Int, title: String, year: Int? = 2000, mins: Int? = 100, rating: Double? = 7.0, cr: String? = "PG-13",
        genres: List<String> = listOf("Drama"), studio: String? = "A24", added: String? = "2026-01-0$id",
        watched: Boolean = false, pos: Double = 0.0,
    ) = CatalogMovie(
        id = id, title = title, year = year, runtimeSeconds = mins?.let { it * 60 }, contentRating = cr,
        rating = rating, genres = genres, addedAt = added, studio = studio, watched = watched, positionSeconds = pos,
    )

    private val lib = listOf(
        movie(1, "The Matrix", 1999, 136, 8.7, "R", listOf("Action", "Sci-Fi"), "Warner Bros."),
        movie(2, "Airplane!", 1980, 88, 7.7, "PG", listOf("Comedy"), "Paramount", watched = true),
        movie(3, "Arrival", 2016, 116, 7.9, "PG-13", listOf("Sci-Fi", "Drama"), "Paramount", pos = 1200.0),
        movie(4, "Clue", 1985, 94, 7.2, "PG", listOf("Comedy", "Mystery"), "Paramount"),
        movie(5, "Untitled", null, null, null, null, emptyList(), null, added = null),
    )

    private fun run(q: SmartFilter) = SmartFilters.apply(lib, q, SmartFilters::movieFacts).map { it.title }

    @Test
    fun watchStateIsWhatThisProfileHasSeen() {
        // date added, newest first; a title with no date sinks to the end
        assertEquals(listOf("Clue", "The Matrix", "Untitled"), run(SmartFilter(watch = WatchState.UNWATCHED)))
        assertEquals(setOf("The Matrix", "Clue", "Untitled"), run(SmartFilter(watch = WatchState.UNWATCHED)).toSet())
        assertEquals(listOf("Arrival"), run(SmartFilter(watch = WatchState.IN_PROGRESS)))
        assertEquals(listOf("Airplane!"), run(SmartFilter(watch = WatchState.WATCHED)))
    }

    @Test
    fun filtersStackAndEachKindIsAnyOf() {
        val q = SmartFilter(genres = setOf("Comedy", "Mystery"), decades = setOf(1980), contentRatings = setOf("pg"))
        assertEquals(setOf("Airplane!", "Clue"), run(q).toSet())
        assertEquals(listOf("Clue"), run(q.copy(watch = WatchState.UNWATCHED)))
        assertEquals(listOf("The Matrix"), run(SmartFilter(minRating = 8.0)))
        assertEquals(setOf("Arrival", "Clue", "Airplane!"), run(SmartFilter(studios = setOf("paramount"))).toSet())
    }

    @Test
    fun lengthBandsAndAMissingRuntimeIsNoMatch() {
        assertEquals(listOf("Airplane!"), run(SmartFilter(length = LengthBand.SHORT)))
        assertEquals(setOf("Arrival", "Clue"), run(SmartFilter(length = LengthBand.FEATURE)).toSet())
        assertEquals(listOf("The Matrix"), run(SmartFilter(length = LengthBand.LONG)))
    }

    @Test
    fun sortsGoEitherWayAndMissingValuesSinkToTheEnd() {
        assertEquals(listOf("Airplane!", "Arrival", "Clue", "The Matrix", "Untitled"),
            run(SmartFilter(sort = LibrarySortKey.TITLE, descending = false)))
        assertEquals("Untitled", run(SmartFilter(sort = LibrarySortKey.YEAR, descending = true)).last())
        assertEquals("Untitled", run(SmartFilter(sort = LibrarySortKey.YEAR, descending = false)).last())
        assertEquals(listOf("Airplane!", "Clue", "The Matrix", "Arrival", "Untitled"),
            run(SmartFilter(sort = LibrarySortKey.YEAR, descending = false)))
        assertEquals(listOf("The Matrix", "Arrival", "Clue", "Airplane!", "Untitled"),
            run(SmartFilter(sort = LibrarySortKey.RUNTIME, descending = true)))
        assertEquals("The Matrix", run(SmartFilter(sort = LibrarySortKey.RATING)).first())
    }

    @Test
    fun randomIsStableForASeedAndChangesWithIt() {
        val a = run(SmartFilter(sort = LibrarySortKey.RANDOM, seed = 42))
        assertEquals(a, run(SmartFilter(sort = LibrarySortKey.RANDOM, seed = 42)))
        assertEquals(lib.size, a.size)
        val others = (1L..20L).map { run(SmartFilter(sort = LibrarySortKey.RANDOM, seed = it)) }.toSet()
        assertTrue(others.size > 1)
    }

    @Test
    fun theLeadingArticleDoesNotDecideTheOrder() {
        assertEquals("matrix", SmartFilters.sortTitle("The Matrix"))
        assertEquals("a", SmartFilters.sortTitle("A"))
    }

    @Test
    fun aShowHasNoWatchStateSoWatchFiltersLetItThrough() {
        val shows = listOf(CatalogShow(id = 1, title = "Lost", year = 2004, network = "ABC", genres = listOf("Drama")))
        assertEquals(1, SmartFilters.apply(shows, SmartFilter(watch = WatchState.UNWATCHED), SmartFilters::showFacts).size)
        assertEquals(1, SmartFilters.apply(shows, SmartFilter(studios = setOf("ABC")), SmartFilters::showFacts).size)
    }

    @Test
    fun theSummaryAndCountSayWhatIsOn() {
        val q = SmartFilter(watch = WatchState.UNWATCHED, genres = setOf("Comedy"), decades = setOf(1980), minRating = 7.0)
        assertEquals(4, q.activeCount)
        assertEquals("Unwatched · Comedy · 1980s · 7+", q.summary())
        assertTrue(SmartFilter().isDefault)
        assertFalse(SmartFilter(sort = LibrarySortKey.TITLE).isDefault)
        assertEquals("Everything", SmartFilter().summary())
    }

    @Test
    fun savedFiltersRoundTripAndANewNameReplacesTheOld() {
        val f = SmartFilter(
            watch = WatchState.IN_PROGRESS, contentRatings = setOf("R"), length = LengthBand.LONG, minRating = 7.5,
            studios = setOf("A24"), genres = setOf("Horror"), decades = setOf(1970, 1980),
            sort = LibrarySortKey.RATING, descending = false,
        )
        val list = listOf(SavedSmartFilter("Late night", f), SavedSmartFilter("Plain", SmartFilter()))
        assertEquals(list, SmartFilterStore.decode(SmartFilterStore.encode(list)))
        val replaced = SmartFilterStore.upsert(list, SavedSmartFilter("late NIGHT", SmartFilter(minRating = 9.0)))
        assertEquals(listOf("late NIGHT", "Plain"), replaced.map { it.name })
        // an unknown value from another build falls back instead of crashing
        val odd = SmartFilterStore.decode("""[{"name":"x","watch":"SOMETHING","sort":"NOPE","min_rating":null}]""")
        assertEquals(WatchState.ALL, odd.single().filter.watch)
        assertEquals(LibrarySortKey.ADDED, odd.single().filter.sort)
    }
}
