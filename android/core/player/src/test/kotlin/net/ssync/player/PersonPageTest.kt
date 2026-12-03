package net.ssync.player

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonPageTest {
    private fun c(
        id: Int,
        title: String,
        date: String? = null,
        dept: String = "Acting",
        role: String? = null,
        jobs: List<PersonJob> = emptyList(),
        rating: Double? = null,
        votes: Int = 0,
        popularity: Double = 0.0,
        kind: String = "movie",
        libraryId: Int? = null,
        upcoming: Boolean = false,
    ) = PersonCredit(
        kind = kind, tmdbId = id, title = title, role = role, department = dept, jobs = jobs,
        year = date?.take(4)?.let { JsonPrimitive(it) }, date = date, popularity = popularity,
        rating = rating, votes = votes, upcoming = upcoming, libraryId = libraryId,
    )

    private val fight = c(
        550, "Fight Club", "1999-10-15", role = "Tyler",
        jobs = listOf(PersonJob("Acting", "Tyler"), PersonJob("Production", "Producer")),
        rating = 8.4, votes = 30000, popularity = 50.0, libraryId = 7,
    )
    private val moneyball = c(
        60308, "Moneyball", "2011-09-22", dept = "Production", role = "Producer",
        jobs = listOf(PersonJob("Production", "Producer")), rating = 7.2, votes = 5000, popularity = 90.0,
    )
    private val friends = c(1668, "Friends", "1994-09-22", role = "Will", rating = 9.9, votes = 3, kind = "show")
    private val later = c(9, "Later", "2099-03-01", upcoming = true)
    private val all = listOf(fight, moneyball, friends, later)

    @Test
    fun tabsCountEveryJobActingFirst() {
        assertEquals(
            listOf(PersonPage.Tab("Acting", 3), PersonPage.Tab("Production", 2)),
            PersonPage.tabs(all),
        )
    }

    @Test
    fun filtersByDepartmentAndOwnership() {
        assertEquals(listOf("Fight Club", "Moneyball"), PersonPage.filter(all, "Production", PersonPage.Show.ALL).map { it.title })
        assertEquals(listOf("Fight Club"), PersonPage.filter(all, null, PersonPage.Show.OWNED).map { it.title })
        assertEquals(3, PersonPage.filter(all, null, PersonPage.Show.MISSING).size)
        assertEquals(listOf("Friends"), PersonPage.filter(all, null, PersonPage.Show.SHOW).map { it.title })
    }

    @Test
    fun sortsNewestAndRatedOnRealVotes() {
        assertEquals(
            listOf("Later", "Moneyball", "Fight Club", "Friends"),
            PersonPage.sort(all, PersonPage.Sort.NEWEST).map { it.title },
        )
        assertEquals("Friends", PersonPage.sort(all, PersonPage.Sort.OLDEST).first().title)
        assertEquals("Moneyball", PersonPage.sort(all, PersonPage.Sort.POPULAR).first().title)
        // friends' 9.9 is three votes
        assertEquals(listOf("Fight Club", "Moneyball"), PersonPage.sort(all, PersonPage.Sort.RATED).take(2).map { it.title })
    }

    @Test
    fun careerAtAGlance() {
        val k = PersonPage.career(all)
        assertEquals(listOf(1994, 2011, 3, 1, 1), listOf(k.first, k.last, k.movies, k.shows, k.upcoming))
        assertEquals("Fight Club", k.best?.title)
    }

    @Test
    fun subtitleNamesTheJobInItsTab() {
        assertEquals("1999 · Producer", PersonPage.subtitle(fight, "Production"))
        assertEquals("1999 · Tyler", PersonPage.subtitle(fight, null))
        assertEquals("Coming Mar 2099", PersonPage.subtitle(later, null))
        assertEquals("Date to come", PersonPage.subtitle(c(1, "X"), null))
    }

    @Test
    fun ageTurnsOverOnTheBirthday() {
        val today = Triple(2026, 12, 2)
        assertEquals(62, PersonPage.age("1963-12-18", null, today))
        assertEquals(63, PersonPage.age("1963-12-02", null, today))
        assertEquals(56, PersonPage.age("1955-02-24", "2011-10-05", today))
        assertNull(PersonPage.age(null, null, today))
    }

    @Test
    fun yearsActiveSaysNowForSomeoneWorking() {
        assertEquals("1987–now", PersonPage.yearsActive(1987, 2026, true, 2026))
        assertEquals("1987–2011", PersonPage.yearsActive(1987, 2011, false, 2026))
        assertEquals("2001", PersonPage.yearsActive(2001, 2001, true, 2026))
    }

    @Test
    fun upNextLineSaysWhereYouAre() {
        val show = PersonTitle(kind = "show", libraryId = 3, title = "Show", year = JsonPrimitive(2020),
            watch = PersonWatch(state = "started", progress = 0.3f, playable = true, episodes = 10, episodesWatched = 3))
        assertEquals("2020 · 3 of 10 episodes", PersonPage.upNextLine(show))
        val movie = PersonTitle(kind = "movie", libraryId = 4, title = "Movie", watch = PersonWatch(state = "new"))
        assertEquals("Not watched yet", PersonPage.upNextLine(movie))
    }

    @Test
    fun decodesTheServersPersonShapes() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }
        val p = json.decodeFromString<PersonDetail>(
            """{"name":"Brad","known_for":"Acting","photos":[{"thumb":"a","full":"b"}],
               "stills":[{"thumb":"s","full":"t","title":"Fight Club","kind":"movie","tmdb_id":550}],
               "links":[{"site":"imdb","label":"IMDb","url":"https://www.imdb.com/name/nm1"}],
               "credits":[{"kind":"movie","tmdb_id":550,"title":"Fight Club","year":"1999","jobs":[{"department":"Acting","role":"Tyler"}],
                 "rating":8.4,"votes":30000,"upcoming":false,"library_id":7,"watch":{"state":"started","progress":0.5,"at":1,"playable":true}}],
               "up_next":[{"kind":"movie","library_id":7,"title":"Fight Club","year":1999,"watch":{"state":"started","progress":0.5}}]}""",
        )
        assertEquals("Acting", p.knownFor)
        assertEquals("Fight Club", p.stills.single().title)
        assertEquals("started", p.credits.single().watch?.state)
        assertEquals(7, p.upNext.single().libraryId)
        val lib = json.decodeFromString<PersonLibrary>(
            """{"name":"Brad","titles":[],"up_next":[],"collaborators":[{"tmdb_id":7467,"name":"David Fincher","shared":3,"job":"Director"}],
               "following":true,"can_follow":true}""",
        )
        assertTrue(lib.following && lib.canFollow)
        assertEquals(3, lib.collaborators.single().shared)
    }
}
