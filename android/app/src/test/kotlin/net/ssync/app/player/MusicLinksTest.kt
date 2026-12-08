package net.ssync.app.player

import net.ssync.player.LinkLibrary
import net.ssync.player.ResolvedLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** paste a link: which text is a music link, and the card's words */
class MusicLinksTest {

    @Test
    fun findsTheMusicLinkInSharedText() {
        // the pixel's now playing share and spotify's share text
        assertEquals(
            "https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=abc",
            MusicLinks.find("Never Gonna Give You Up by Rick Astley https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=abc"),
        )
        assertEquals("https://music.apple.com/us/album/x/123", MusicLinks.find("listen: https://music.apple.com/us/album/x/123."))
        assertEquals("https://youtu.be/dQw4w9WgXcQ", MusicLinks.find("(https://youtu.be/dQw4w9WgXcQ)"))
        assertEquals("spotify:album:1DFixLWuPkv3KT3TnV35m3", MusicLinks.find("spotify:album:1DFixLWuPkv3KT3TnV35m3"))
        assertEquals("https://artist.bandcamp.com/album/y", MusicLinks.find("https://artist.bandcamp.com/album/y"))
    }

    @Test
    fun otherLinksAndPlainTextAreNotMusic() {
        assertNull(MusicLinks.find("check https://example.com/spotify.com/track/1"))
        assertNull(MusicLinks.find("https://notspotify.com/track/1"))
        assertNull(MusicLinks.find("just some words"))
        assertNull(MusicLinks.find(null))
        // the first music link wins over an earlier non-music one
        assertEquals("https://tidal.com/browse/track/1", MusicLinks.find("https://news.site/a and https://tidal.com/browse/track/1"))
    }

    @Test
    fun aSearchIsALinkOnlyWhenItIsJustTheLink() {
        assertTrue(MusicLinks.isLinkQuery("https://open.spotify.com/album/abc"))
        assertTrue(MusicLinks.isLinkQuery("  https://song.link/s/abc  "))
        assertFalse(MusicLinks.isLinkQuery("rick astley https://open.spotify.com/track/1"))
        assertFalse(MusicLinks.isLinkQuery("spotify"))
        assertFalse(MusicLinks.isLinkQuery("https://example.com/x"))
    }

    @Test
    fun ownershipWords() {
        val album = ResolvedLink(kind = "album", library = LinkLibrary(inLibrary = true, ownedTracks = 3, totalTracks = 12))
        assertEquals("3 of 12 songs here", MusicLinks.ownership(album))
        assertEquals("In your library", MusicLinks.ownership(album.copy(library = LinkLibrary(inLibrary = true, ownedTracks = 12, totalTracks = 12))))
        assertEquals("Not in your library", MusicLinks.ownership(ResolvedLink(kind = "track")))
    }

    @Test
    fun theQueuedWords() {
        assertEquals("Added the song to your wishlist", LinkCopy.queued("wishlist", 1, 0, 1))
        assertEquals("Added 3 of 10 to your wishlist", LinkCopy.queued("wishlist", 3, 7, 10))
        assertEquals("Already on your wishlist", LinkCopy.queued("wishlist", 0, 2, 2))
        assertEquals("Downloading 10 songs now", LinkCopy.queued("download", 10, 0, 10))
        assertEquals("Already on its way", LinkCopy.queued("download", 0, 0, 1))
    }

    @Test
    fun serviceNames() {
        assertEquals("Apple Music", MusicLinks.serviceName("apple"))
        assertEquals("song.link", MusicLinks.serviceName("songlink"))
        assertNull(MusicLinks.serviceName(null))
    }
}

class AlbumMoreRulesTest {
    @Test
    fun playlistLines() {
        assertEquals("4 songs from it", AlbumMoreRules.playlistLine(4, 30))
        assertEquals("1 song from it", AlbumMoreRules.playlistLine(1, 30))
        assertEquals("30 songs", AlbumMoreRules.playlistLine(0, 30))
        assertEquals("1 song", AlbumMoreRules.playlistLine(0, 1))
    }

    @Test
    fun albumLines() {
        assertEquals("Daft Punk · 2013", AlbumMoreRules.albumLine("Daft Punk", 2013, "same mood"))
        assertEquals("Daft Punk", AlbumMoreRules.albumLine("Daft Punk", 0, null))
        assertEquals("same mood", AlbumMoreRules.albumLine(" ", null, "same mood"))
        assertEquals("", AlbumMoreRules.albumLine(null, null, null))
    }

    @Test
    fun anOlderServersAnswerReadsAsNothing() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val m = json.decodeFromString<net.ssync.player.AlbumMore>("""{"success":true}""")
        assertTrue(m.featuredOn.isEmpty() && m.similarAlbums.isEmpty())
        val full = json.decodeFromString<net.ssync.player.AlbumMore>(
            """{"featured_on":[{"id":3,"name":"Gym","track_count":40,"matched_tracks":2}],
               "similar_albums":[{"id":9,"title":"RAM","artist_name":"Daft Punk","year":2013,"score":0.9,"reason":"close sound"}]}""",
        )
        assertEquals(2, full.featuredOn[0].matchedTracks)
        assertEquals("Daft Punk", full.similarAlbums[0].artistName)
    }
}
