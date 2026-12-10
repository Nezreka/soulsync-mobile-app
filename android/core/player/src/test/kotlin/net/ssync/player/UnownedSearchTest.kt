package net.ssync.player

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class UnownedSearchTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun onlyMoviesAndShowsTheLibraryLacks() {
        val body = """
            {"query":"alien","results":[
              {"kind":"movie","tmdb_id":348,"title":"Alien","year":"1979","poster":"p1","library_id":12},
              {"kind":"movie","tmdb_id":679,"title":"Aliens","year":"1986","poster":"p2","library_id":null},
              {"kind":"show","tmdb_id":99,"title":"Alien: Earth","year":null},
              {"kind":"person","tmdb_id":5,"title":"Sigourney Weaver"},
              {"kind":"movie","tmdb_id":679,"title":"Aliens","year":"1986"},
              {"kind":"movie","tmdb_id":0,"title":"Broken"}
            ]}
        """.trimIndent()
        val parsed = json.decodeFromString<VideoSearchResponse>(body).results
        val missing = UnownedSearch.missing(parsed)
        assertEquals(listOf("movie:679", "show:99"), missing.map { "${it.kind}:${it.tmdbId}" })
        assertEquals("1986", missing.first().yearText)
        assertEquals(null, missing[1].yearText)
    }

    @Test
    fun aTitleSearchAlreadyFoundIsNotMissing() {
        val missing = listOf(
            ExtraTitle(title = "Aliens", tmdbId = 679, kind = "movie"),
            ExtraTitle(title = "Alien: Earth", tmdbId = 99, kind = "show"),
            ExtraTitle(title = "Same id, other kind", tmdbId = 679, kind = "show"),
        )
        val left = UnownedSearch.notAlreadyFound(missing, ownedMovieTmdb = setOf(679), ownedShowTmdb = emptySet())
        assertEquals(listOf(99, 679), left.map { it.tmdbId })
        assertEquals("show", left[1].kind)
    }
}
