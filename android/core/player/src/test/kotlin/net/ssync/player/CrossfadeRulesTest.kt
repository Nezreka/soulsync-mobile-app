package net.ssync.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** which neighbours fade into each other, and which run on as they do on the record */
class CrossfadeRulesTest {
    private val home = "https://home:8008/api/player/stream/track/"
    private val friend = "https://home:8008/api/friends/3/api/player/stream/track/"
    private fun song(album: String?, url: String = home + "1") = SameAlbum.Song("track", album, url)
    private fun lost(album: String?, artist: String = "Mitski") =
        song(null, MissingSong("t", artist, album).uri("https://home:8008"))
    private fun fades(a: SameAlbum.Song, b: SameAlbum.Song, one: Boolean = false, smart: Boolean = true) =
        CrossfadeRules.fades(a, b, repeatOne = one, smartGapless = smart)

    @Test
    fun twoSongsOfOneAlbumRunOn() {
        assertFalse(fades(song("12"), song("12")))
        assertTrue(fades(song("12"), song("13")))
        // switched off, they fade like any two
        assertTrue(fades(song("12"), song("12"), smart = false))
        // no album known: not taken for the same one
        assertTrue(fades(song(null), song(null)))
        assertTrue(fades(song(""), song("")))
    }

    @Test
    fun anAlbumsNumberIsItsServersOwn() {
        assertTrue(fades(song("12"), song("12", friend + "1")))
        assertFalse(fades(song("12", friend + "1"), song("12", friend + "2")))
        // a download is a song from here
        assertFalse(fades(song("12"), song("12", "file:///data/12.flac")))
    }

    @Test
    fun songsThatArentInTheLibraryGoByTheAlbumsName() {
        assertFalse(fades(lost("Puberty 2"), lost("puberty 2 ")))
        assertTrue(fades(lost("Greatest Hits"), lost("Greatest Hits", artist = "Queen")))
        assertTrue(fades(lost(null), lost(null)))
        assertTrue(fades(lost("Puberty 2"), song("12")))
    }

    @Test
    fun aSongOnRepeatDoesntFadeIntoTheNextOne() {
        assertFalse(fades(song("12"), song("13"), one = true))
    }

    @Test
    fun onlySongsFade() {
        val talk = SameAlbum.Song("podcast_episode", "12", home)
        assertFalse(fades(talk, song("13")))
        assertFalse(fades(song("13"), talk))
        // an older item without a type is a song
        assertTrue(fades(SameAlbum.Song(null, "1", home), song("13")))
    }
}
