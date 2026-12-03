package net.ssync.app.player

import kotlinx.serialization.json.Json
import net.ssync.player.CatalogMovie
import net.ssync.player.PlayerApiClient
import net.ssync.player.StudioCollection
import net.ssync.player.VideoCatalog
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionShelvesTest {
    private fun col(id: Int, group: String?, pinned: Boolean = false, members: List<Int> = listOf(1, 2, 3)) =
        StudioCollection(id = id, name = "c$id", mediaType = "movie", pinned = pinned, members = members, group = group)

    private val movies = setOf(1, 2, 3)

    @Test
    fun homeRowShowsTheFirst30InServerOrder() {
        val cols = (1..394).map { col(it, "franchise") }
        val row = CollectionShelves.homeRow(cols, movies, emptySet())
        assertEquals(30, row.size)
        assertEquals((1..30).toList(), row.map { it.collection.id })
    }

    @Test
    fun homeRowSkipsOnesThisProfileCantSee() {
        val cols = listOf(col(1, "chart", members = listOf(99)), col(2, "chart"))
        val row = CollectionShelves.homeRow(cols, movies, emptySet())
        assertEquals(listOf(2), row.map { it.collection.id })
        assertEquals(listOf(1, 2, 3), row.single().members)
    }

    @Test
    fun sectionsFollowTheWebPage() {
        val cols = listOf(
            col(1, "people"), col(2, "franchise", pinned = true), col(3, "studio"),
            col(4, "something-new"), col(5, "franchise"), col(6, "chart"), col(7, "other"),
        )
        val sections = CollectionShelves.sections(CollectionShelves.visible(cols, movies, emptySet()))
        assertEquals(
            listOf("Pinned", "Franchises", "Charts", "Studios", "Directors and people", "More collections"),
            sections.map { it.title },
        )
        assertEquals(listOf(2), sections[0].items.map { it.collection.id })
        // pinned isn't listed twice
        assertEquals(listOf(5), sections[1].items.map { it.collection.id })
        // a group this app doesn't know lands in other, server order kept
        assertEquals(listOf(4, 7), sections.last().items.map { it.collection.id })
    }

    @Test
    fun olderServerWithNoGroupIsOneSection() {
        val cols = listOf(col(1, null, pinned = true), col(2, null), col(3, null))
        val sections = CollectionShelves.sections(CollectionShelves.visible(cols, movies, emptySet()))
        assertEquals(1, sections.size)
        assertEquals("Collections", sections[0].title)
        assertEquals(listOf(1, 2, 3), sections[0].items.map { it.collection.id })
    }

    @Test
    fun groupIsOptionalOnTheWire() {
        val json = Json { ignoreUnknownKeys = true }
        val old = json.decodeFromString<StudioCollection>("""{"id":1,"name":"a","members":[1]}""")
        assertNull(old.group)
        val new = json.decodeFromString<StudioCollection>("""{"id":1,"name":"a","members":[1],"group":"chart"}""")
        assertEquals("chart", new.group)
    }

    @Test
    fun guideBuildsChannelsForPinnedCollectionsOnly() {
        val catalog = VideoCatalog(
            movies = (1..4).map { CatalogMovie(id = it, title = "m$it", year = 2000 + it, runtimeSeconds = 6000) },
        )
        val cols = listOf(
            col(10, "franchise", members = listOf(1, 2, 3)),
            col(11, "chart", pinned = true, members = listOf(2, 3, 4)),
            col(12, "studio", members = listOf(1, 3, 4)),
            col(13, "theme", pinned = true, members = listOf(1, 2, 4)),
        )
        val api = PlayerApiClient(baseUrl = "http://test.invalid", pinnedAuthenticatedClient = OkHttpClient())
        val now = 1_800_000_000L
        val channels = buildDesktopParityChannels(
            catalog = catalog,
            musicPoolSongs = emptyList(),
            playlists = emptyList(),
            musicChannels = emptyList(),
            savedChannels = emptyList(),
            lineup = emptyList(),
            studioCollections = cols,
            api = api,
            windowStartSec = now - 1800,
            windowEndSec = now + 4 * 3600,
            premieres = emptyList(),
        )
        val studio = channels.map { it.id }.filter { it.startsWith("studio-col-") }
        assertEquals(listOf("studio-col-11", "studio-col-13"), studio)
        assertTrue(CollectionShelves.forGuide(cols).all { it.pinned })
    }

    private fun guideIds(cols: List<StudioCollection>): List<String> {
        val catalog = VideoCatalog(
            movies = (1..4).map { CatalogMovie(id = it, title = "m$it", year = 2000 + it, runtimeSeconds = 6000) },
        )
        val api = PlayerApiClient(baseUrl = "http://test.invalid", pinnedAuthenticatedClient = OkHttpClient())
        val now = 1_800_000_000L
        return buildDesktopParityChannels(
            catalog = catalog,
            musicPoolSongs = emptyList(),
            playlists = emptyList(),
            musicChannels = emptyList(),
            savedChannels = emptyList(),
            lineup = emptyList(),
            studioCollections = cols,
            api = api,
            windowStartSec = now - 1800,
            windowEndSec = now + 4 * 3600,
            premieres = emptyList(),
        ).map { it.id }.filter { it.startsWith("studio-col-") }
    }

    @Test
    fun guideFollowsTheServersSwitchLikeTheWeb() {
        // the server says which ones are channels: a franchise by default, a pinned
        // chart switched off, a people shelf switched on
        val cols = listOf(
            col(10, "franchise", members = listOf(1, 2, 3)).copy(guide = true),
            col(11, "chart", pinned = true, members = listOf(2, 3, 4)).copy(guide = false),
            col(12, "people", members = listOf(1, 3, 4)).copy(guide = true),
            col(13, "theme", members = listOf(1, 2, 4)).copy(guide = false),
        )
        assertEquals(listOf("studio-col-10", "studio-col-12"), guideIds(cols))
        // switched off later: its channel is just gone
        assertEquals(listOf("studio-col-10"), guideIds(cols.map { if (it.id == 12) it.copy(guide = false) else it }))
    }

    @Test
    fun aCollectionHomeRowNeedsTheSwitchAndAFewTitles() {
        val trending = StudioCollection(
            id = 5, name = "Trending This Week", mediaType = "movie", members = listOf(3, 1, 2, 99),
            home = true, homeTitle = "Trending movies this week",
        )
        val row = CollectionShelves.collectionRow("collection:5", listOf(trending), movies, emptySet())!!
        assertEquals("Trending movies this week", row.title)
        // the collection's own order, what this profile can't see dropped
        assertEquals(listOf(3, 1, 2), row.members)
        // two visible is too few
        assertNull(CollectionShelves.collectionRow("collection:5", listOf(trending), setOf(1, 2), emptySet()))
        // switched off home, or an older server with no switch
        assertNull(CollectionShelves.collectionRow("collection:5", listOf(trending.copy(home = false)), movies, emptySet()))
        assertNull(CollectionShelves.collectionRow("collection:5", listOf(trending.copy(home = null)), movies, emptySet()))
        // no home title: the name
        assertEquals("Trending This Week",
            CollectionShelves.collectionRow("collection:5", listOf(trending.copy(homeTitle = null)), movies, emptySet())!!.title)
        assertNull(CollectionShelves.parseRow("collections"))
        assertEquals(12, CollectionShelves.parseRow(CollectionShelves.rowId(12)))
    }

    @Test
    fun homeAndGuideAreOptionalOnTheWire() {
        val json = Json { ignoreUnknownKeys = true }
        val old = json.decodeFromString<StudioCollection>("""{"id":1,"name":"a","members":[1]}""")
        assertNull(old.home)
        assertNull(old.guide)
        val new = json.decodeFromString<StudioCollection>(
            """{"id":1,"name":"a","members":[1],"home":true,"guide":false,"home_title":"A movies"}""",
        )
        assertEquals(true, new.home)
        assertEquals(false, new.guide)
        assertEquals("A movies", new.homeTitle)
    }
}
