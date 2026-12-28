package net.ssync.app.player

import net.ssync.app.games.gamesPollOn
import net.ssync.player.SidesRead
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** soulsync #2783: which tabs, chips and polls an off side takes away */
class ServerSidesHubTest {
    private val a = "https://a.ss.example:8443"
    private val b = "https://b.ss.example:8443"

    @Before
    @After
    fun clean() = ServerSidesHub.forget()

    @Test
    fun nothingHiddenUntilTheServerSays() {
        assertEquals(emptySet<String>(), ServerSidesHub.off.value)
        ServerSidesHub.take(a, SidesRead.Unknown)
        assertEquals(emptySet<String>(), ServerSidesHub.off.value)
        ServerSidesHub.take(a, SidesRead.Unreachable)
        assertEquals(emptySet<String>(), ServerSidesHub.off.value)
    }

    @Test
    fun aReadHidesAndAnotherBringsBack() {
        ServerSidesHub.take(a, SidesRead.Known(setOf("video", "games")))
        assertTrue(ServerSidesHub.isOff("video"))
        // a resume while the server is unreachable: the last answer holds
        ServerSidesHub.take(a, SidesRead.Unreachable)
        assertTrue(ServerSidesHub.isOff("video"))
        // the server can't say any more (downgraded): everything shows
        ServerSidesHub.take(a, SidesRead.Unknown)
        assertFalse(ServerSidesHub.isOff("video"))
    }

    @Test
    fun anotherServerStartsFromNothing() {
        ServerSidesHub.take(a, SidesRead.Known(setOf("video")))
        ServerSidesHub.take(b, SidesRead.Unreachable)
        assertEquals(emptySet<String>(), ServerSidesHub.off.value)
    }

    @Test
    fun gamesComingBackAsksForItsCatalog() {
        assertFalse(ServerSidesHub.take(a, SidesRead.Known(setOf("games"))))
        assertFalse(ServerSidesHub.take(a, SidesRead.Known(setOf("games"))))
        assertTrue(ServerSidesHub.take(a, SidesRead.Known(emptySet())))
        assertFalse(ServerSidesHub.take(a, SidesRead.Known(emptySet())))
    }

    @Test
    fun offSidesJoinTheProfilesOwnHiddenPlaces() {
        val own = setOf("/player/calendar")
        assertEquals(own, hiddenWithSides(own, emptySet()))
        val both = hiddenWithSides(own, setOf("podcasts", "games"))
        assertEquals(setOf("/player/calendar", "/player/podcasts", "/player/games"), both)
        assertTrue("/player/movies" in hiddenWithSides(emptySet(), setOf("video")))
        assertTrue("/player/tv" in hiddenWithSides(emptySet(), setOf("video")))
    }

    @Test
    fun eachPageKnowsItsSide() {
        assertEquals("video", sideOf(PlayerDestination.Movies))
        assertEquals("video", sideOf(PlayerDestination.Tv))
        assertEquals("video", sideOf(PlayerDestination.YouTube))
        assertEquals("video", sideOf(PlayerDestination.Watchlist))
        assertEquals("podcasts", sideOf(PlayerDestination.Podcasts))
        assertEquals("audiobooks", sideOf(PlayerDestination.Audiobooks))
        assertEquals("games", sideOf(PlayerDestination.Games))
        assertEquals("music", sideOf(PlayerDestination.Music))
        assertEquals("music", sideOf(PlayerDestination.Playlists))
        assertNull(sideOf(PlayerDestination.Guide))
        assertNull(sideOf(PlayerDestination.WatchingNow))
    }

    @Test
    fun homeChipsOfAnOffSideGo() {
        val off = setOf("video", "audiobooks")
        assertFalse(shownWithSides(PlayerDestination.Movies, off))
        assertFalse(shownWithSides(PlayerDestination.Tv, off))
        assertFalse(shownWithSides(PlayerDestination.Audiobooks, off))
        assertTrue(shownWithSides(PlayerDestination.Podcasts, off))
        assertTrue(shownWithSides(PlayerDestination.Music, off))
        assertTrue(shownWithSides(PlayerDestination.Guide, off))
        assertTrue(shownWithSides(PlayerDestination.Movies, emptySet()))
    }

    /** soulsync #3051 */
    @Test
    fun musicOffTakesItsPlacesAndTheGuideGoesWithVideo() {
        assertTrue(musicIsOn())
        ServerSidesHub.take(a, SidesRead.Known(setOf("music")))
        assertFalse(musicIsOn())
        assertFalse(shownWithSides(PlayerDestination.Music, ServerSidesHub.off.value))
        assertTrue(shownWithSides(PlayerDestination.Guide, ServerSidesHub.off.value))
        assertFalse(shownWithSides(PlayerDestination.Guide, setOf("music", "video")))
        assertTrue("/player/music/playlists" in hiddenWithSides(emptySet(), setOf("music")))
        // an older server that never heard of it
        ServerSidesHub.take(a, SidesRead.Unknown)
        assertTrue(musicIsOn())
    }

    @Test
    fun gamesSessionsArentPolledWhileGamesIsOff() {
        assertTrue(gamesPollOn())
        ServerSidesHub.take(a, SidesRead.Known(setOf("games")))
        assertFalse(gamesPollOn())
        ServerSidesHub.take(a, SidesRead.Known(setOf("video")))
        assertTrue(gamesPollOn())
    }

    @Test
    fun homeCatalogFreshnessFollowsTheVideoSide() {
        HomeWarmCache.forgetProfile()
        HomeWarmCache.baseUrl = a
        HomeWarmCache.catalogFetchedAtMs = System.currentTimeMillis()
        // empty catalog, video on: reload as before
        assertFalse(HomeWarmCache.isCatalogFresh(a))
        ServerSidesHub.take(a, SidesRead.Known(setOf("video")))
        assertTrue(HomeWarmCache.isCatalogFresh(a))
        HomeWarmCache.forgetProfile()
    }
}
