package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeardSongsTest {
    private fun song(title: String, artist: String = "Somebody", mbid: String? = null, liked: Boolean? = false) =
        HearResult(recording = HearRecording(title = title, artist = artist, recordingMbid = mbid), liked = liked, micAt = 5_000, songAtS = 12.0)

    @Test
    fun `the newest is on top and a song is there once`() {
        var songs = HeardSongs.with(emptyList(), song("One"), 1)
        songs = HeardSongs.with(songs, song("Two"), 2)
        songs = HeardSongs.with(songs, song(" one", "SOMEBODY"), 3)
        assertEquals(listOf(" one", "Two"), songs.map { it.song.recording?.title })
        assertEquals(listOf(3L, 2L), songs.map { it.at })
        repeat(100) { songs = HeardSongs.with(songs, song("Song $it"), 10L + it) }
        assertEquals(HeardSongs.MOST, songs.size)
    }

    @Test
    fun `the same recording under two titles is one song, two songs of one name aren't`() {
        assertTrue(HeardSongs.same(song("Song", mbid = "a"), song("Song (Live)", mbid = "a")))
        assertFalse(HeardSongs.same(song("Intro", "One band"), song("Intro", "Another band")))
        assertFalse(HeardSongs.same(HearResult(), HearResult()))
    }

    @Test
    fun `a like is written down where the song is`() {
        val songs = HeardSongs.with(HeardSongs.with(emptyList(), song("One"), 1), song("Two"), 2)
        val then = HeardSongs.learned(songs, song("One", liked = true))
        assertEquals(listOf("Two" to false, "One" to true), then.map { it.song.recording?.title to it.song.liked })
        assertEquals(1L, then.last().at)
        assertEquals(songs, HeardSongs.learned(songs, song("Three")))
    }

    @Test
    fun `written and read again, without where the song was`() {
        val songs = HeardSongs.with(emptyList(), song("One"), 7)
        val again = HeardSongs.read(HeardSongs.write(songs))
        assertEquals(songs, again)
        assertNull("it isn't on any more", again.single().song.placeNow(6_000))
        listOf(null, "", "{", "[{}]").forEach { assertEquals(emptyList<HeardSong>(), HeardSongs.read(it)) }
    }

    @Test
    fun `how long ago`() {
        val now = 1_700_000_000_000L
        fun ago(minutes: Long) = HeardSongs.ago(now - minutes * 60_000, now)
        assertEquals(listOf("Just now", "5 min ago", "3 h ago", "Yesterday", "4 days ago"), listOf(ago(0), ago(5), ago(200), ago(1_500), ago(4 * 1_440 + 5)))
        assertEquals("a clock set back", "Just now", HeardSongs.ago(now + 60_000, now))
        assertTrue(ago(60 * 1_440).any { it.isDigit() } && "ago" !in ago(60 * 1_440))
    }

    @Test
    fun `where the song in the room is by now`() {
        val on = HearResult(songAtS = 60.5, durationMs = 200_000, micAt = 10_000)
        assertEquals(60_500L, on.placeNow(10_000))
        assertEquals(68_500L, on.placeNow(18_000))
        assertNull("nearly over", on.placeNow(10_000 + 136_000))
        assertNull("nobody said where", on.copy(songAtS = null).placeNow(18_000))
        assertNull("from before", on.copy(micAt = 0).placeNow(18_000))
        assertNull("the phone was started again", on.placeNow(9_000))
        assertNull("too long ago", on.copy(durationMs = null).placeNow(10_000 + 13 * 60_000))
        assertNull("it hadn't begun", on.copy(songAtS = -3.0).placeNow(11_000))
    }
}
