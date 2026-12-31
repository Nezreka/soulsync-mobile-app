package net.ssync.app.player.social

import androidx.compose.ui.graphics.Color
import net.ssync.app.player.NotificationRoutes
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.VisitNav
import net.ssync.app.player.inLibrary
import net.ssync.app.player.shownWithSides
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.social.CatalogEntry
import net.ssync.player.social.CatalogFollow
import net.ssync.player.social.CatalogPage
import net.ssync.player.social.Followed
import net.ssync.player.social.FollowedSong
import net.ssync.player.social.Person
import net.ssync.player.social.SavedPage
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SocialPagesTest {
    private val api = PlayerApiClient("http://server.invalid", OkHttpClient())

    @Test
    fun `everything on a page can be read, in every look and accent`() {
        val accents = listOf("", "green", "purple", "blue", "cyan", "orange", "pink", "red", "yellow", "white", "nobody knows this one")
        for (look in ProfileLook.entries) for (accent in accents) {
            val d = ProfileDress.of(look.id, accent)
            val behind = look.card ?: look.page
            fun over(c: Color): Color = Color(
                c.red * c.alpha + behind.red * (1 - c.alpha), c.green * c.alpha + behind.green * (1 - c.alpha), c.blue * c.alpha + behind.blue * (1 - c.alpha),
            )
            val name = "${look.id} $accent"
            assertTrue("$name ink", ProfileDress.contrast(d.ink, behind) >= 7f)
            assertTrue("$name soft", ProfileDress.contrast(over(d.soft), behind) >= 4.5f)
            assertTrue("$name faint", ProfileDress.contrast(over(d.faint), behind) >= 4.5f)
            assertTrue("$name banner", ProfileDress.contrast(look.bannerInk, look.scrim) >= 7f)
            assertTrue("$name button", minOf(ProfileDress.contrast(d.onAccent, d.accent), ProfileDress.contrast(d.onAccent, d.accentTo)) >= 4.5f)
            assertTrue("$name buttons on the banner", ProfileDress.contrast(d.banner.ink, look.scrim) >= 7f)
            assertTrue("$name dot", ProfileDress.contrast(d.live, look.scrim) >= 3f)
        }
    }

    @Test
    fun `a look nobody here knows is midnight, and mono has no colour`() {
        assertEquals(ProfileLook.MIDNIGHT, ProfileDress.of("from_next_year", null).look)
        assertEquals(ProfileLook.MIDNIGHT, ProfileDress.of(null, null).look)
        assertEquals(Color.White, ProfileDress.of("mono", "red").accent)
    }

    @Test
    fun `what a save came to is said plainly`() {
        assertEquals("Saved.", SavedPage(sent = true).words(on = true))
        assertEquals("Saved. Nothing is shared any more.", SavedPage(sent = true).words(on = false))
        assertTrue("default one" in SavedPage(sent = true, lookWaits = true).words(on = true))
        assertTrue("for this house" in SavedPage(code = "metasync_not_configured", message = "x").words(on = true))
        assertEquals("Saved here, but not on MetaSync yet: too many saves. SoulSync tries again once a day.", SavedPage(message = "too many saves.").words(on = true))
        assertTrue("it didn't answer." in SavedPage().words(on = true))
    }

    @Test
    fun `your page is made and changed in the app`() {
        // the web player isn't the only place any more, and nothing sends you there for it
        val words = java.io.File("src/main/kotlin/net/ssync/app/player/social").listFiles()!!.filter { it.extension == "kt" }.associate { it.name to it.readText() }
        assertEquals(emptyList<String>(), words.filterValues { "web player, under Friends" in it || "web player under Friends" in it }.keys.toList())
        for (page in listOf("SocialScreen.kt", "ProfileScreen.kt", "MessagesTab.kt")) assertTrue(page, "PlayerDestination.SocialEdit" in words.getValue(page))
    }

    @Test
    fun `a friend code is known however it was typed`() {
        for (typed in listOf("SS-7KQ2-M9XD", "ss-7kq2-m9xd", " ss 7kq2 m9xd ", "SS7KQ2M9XD")) assertEquals(typed, "SS-7KQ2-M9XD", friendCode(typed))
        for (typed in listOf("mara", "ss", "sssssssss", "@juno-vale", "SS-7KQ2", "")) assertNull(typed, friendCode(typed))
    }

    @Test
    fun `where a published playlist opens once it's yours`() {
        val e = CatalogEntry(key = "k", name = "Lamplight", link = "https://b.invalid/s/1")
        assertNull(e.place())
        assertFalse(e.taken())
        assertEquals("A mirror changes when theirs does. A copy is yours to change.", what(e))
        val mirrored = e.copy(follow = CatalogFollow(4, "mirror", 12))
        assertEquals(PlayerDestination.PlaylistDetail(12), mirrored.place())
        assertTrue(mirrored.taken())
        val streamed = e.copy(mode = "stream", follow = CatalogFollow(5, "stream"))
        assertEquals(PlayerDestination.FollowedPlaylist(5, "Lamplight", null), streamed.place())
        assertEquals("You follow this one. It plays from their server.", what(streamed))
        assertEquals(PlayerDestination.PlaylistDetail(3), e.copy(playlistId = 3).place())
        assertEquals(PlayerDestination.PlaylistDetail(12), Followed(4, "x", "mirror", playlistId = 12).place())
        assertNull("a mirror that was never read has no playlist yet", Followed(4, "x", "mirror").place())
    }

    @Test
    fun `their song isn't one of ours`() {
        val song = FollowedSong("a/7", "Green Room", "Ada Fields", "", 9_000).playable(5, null, api)!!
        assertFalse(song.inLibrary)
        assertEquals("http://server.invalid/api/playlist-follows/5/songs/a%2F7/sound", song.streamUrl)
        assertNull("one their server can't play either", FollowedSong(null, "Gone").playable(5, null, api))
    }

    @Test
    fun `the shelf adds a page to what's there, and says why when there's nothing`() {
        val shelf = CatalogShelf()
        fun page(vararg keys: String, more: Boolean) = Reply.Ok(CatalogPage(results = keys.map { CatalogEntry(key = it, name = it) }, more = more))
        shelf.take(page("a", "b", more = true), fresh = true)
        shelf.take(page("b", "c", more = false), fresh = false)
        assertEquals("the same one twice would take the grid down", listOf("a", "b", "c"), shelf.found.map { it.key })
        assertFalse(shelf.more)
        shelf.changed(CatalogEntry(key = "b", name = "b", followed = true))
        assertEquals("Mirrored", shelf.shown[1].yours)
        shelf.take(Reply.Ok(CatalogPage(error = "no_catalog")), fresh = true)
        assertTrue(shelf.found.isEmpty())
        assertTrue(shelf.note!!.contains("doesn't have the catalog yet"))
        shelf.take(Reply.Unreachable, fresh = true)
        assertEquals("Your server didn't answer. Try again in a moment.", shelf.note)
        shelf.take(page("a", more = false), fresh = true)
        assertNull(shelf.note)
    }

    @Test
    fun `the closest to your library come first when you ask for it`() {
        val shelf = CatalogShelf()
        shelf.take(Reply.Ok(CatalogPage(results = listOf(CatalogEntry(key = "a", artists = 10, artistsHere = 2), CatalogEntry(key = "b"), CatalogEntry(key = "c", artists = 4, artistsHere = 4)))), fresh = true)
        assertEquals(listOf("a", "b", "c"), shelf.shown.map { it.key })
        shelf.bestFirst = true
        assertEquals(listOf("c", "a", "b"), shelf.shown.map { it.key })
    }

    @Test
    fun `more by somebody is only theirs, and their page has their name`() {
        val found = listOf(CatalogEntry(key = "a", owner = "Juno Vale"), CatalogEntry(key = "b", name = "Juno Vale live", owner = "Theo"), CatalogEntry(key = "c", owner = " juno vale "))
        assertEquals(listOf("a", "c"), found.by("Juno Vale").map { it.key })
        val people = listOf(Person(handle = "junovale", displayName = "Juno Vale"), Person(handle = "juno", displayName = "Juno"), Person(handle = "jv2", displayName = "juno vale"))
        assertEquals(listOf("junovale", "jv2"), people.named("Juno Vale").map { it.handle })
        assertFalse(VisitNav.hasPage(PlayerDestination.CatalogBy("Juno Vale")))
    }

    @Test
    fun `the words when something didn't work`() {
        assertEquals("You are friends already.", Reply.Refused(409, "you are friends already").why())
        assertEquals("a name for a machine isn't shown", "That didn't work. Try again in a moment.", Reply.Refused(400, "invalid_handle").why())
    }

    @Test
    fun `the page is music, it's your own server's, and links lead to it`() {
        assertTrue(shownWithSides(PlayerDestination.Social, emptySet()))
        assertFalse(shownWithSides(PlayerDestination.Social, setOf("music")))
        assertFalse(VisitNav.hasPage(PlayerDestination.Social))
        assertEquals(PlayerDestination.Social, NotificationRoutes.destinationFor("/player/social"))
        assertEquals(PlayerDestination.SocialProfile("mara"), NotificationRoutes.destinationFor("/player/social/mara"))
        assertEquals(PlayerDestination.SocialTalk("mara"), NotificationRoutes.destinationFor("/player/social/messages/mara"))
        assertEquals(PlayerDestination.Social, NotificationRoutes.destinationFor("/player/social?tab=messages"))
    }

    @Test
    fun `eighty seven percent is eighty seven, and never more than all`() {
        assertEquals("87% match", matchWords(87.4))
        assertEquals("1% match", matchWords(0.8))
        assertEquals("100% match", matchWords(180.0))
    }
}
