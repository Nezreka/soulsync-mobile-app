package net.ssync.player

import net.ssync.player.SongListen.Mark
import org.junit.Assert.assertEquals
import org.junit.Test

class SongListenTest {
    private fun SongListen.play(key: String, seconds: Int, durationS: Int, id: Long? = 7L): List<Mark> =
        (1..seconds).map { hear(key, 1_000L, durationS * 1_000L, id) }.filter { it != Mark.NONE }

    @Test
    fun `ten seconds logs it and half counts it, once each`() {
        assertEquals(emptyList<Mark>(), SongListen().play("a", 9, 200))
        assertEquals(listOf(Mark.LOGGED), SongListen().play("a", 99, 200))
        assertEquals(listOf(Mark.LOGGED, Mark.COUNTED), SongListen().play("a", 200, 200))
    }

    @Test
    fun `a long song counts at four minutes`() {
        assertEquals(listOf(Mark.LOGGED), SongListen().play("a", 239, 1_200))
        assertEquals(listOf(Mark.LOGGED, Mark.COUNTED), SongListen().play("a", 240, 1_200))
    }

    @Test
    fun `a play the server didn't keep is never counted`() {
        assertEquals(listOf(Mark.LOGGED), SongListen().play("a", 200, 200, id = null))
    }

    @Test
    fun `the next song and a repeat are plays of their own`() {
        val l = SongListen()
        l.play("a", 200, 200)
        assertEquals(listOf(Mark.LOGGED), l.play("b", 20, 200))
        l.again()
        assertEquals(listOf(Mark.LOGGED), l.play("b", 20, 200))
    }

    @Test
    fun `a play is logged where the song came from`() {
        assertEquals("https://h:8443", SongPlaysClient.baseOf("https://h:8443/api/player/stream/track/12"))
        assertEquals("https://h:8443/api/friends/3", SongPlaysClient.baseOf("https://h:8443/api/friends/3/api/player/stream/track/12"))
        assertEquals(null, SongPlaysClient.baseOf("file:///data/songs/12.flac"))
        assertEquals("Low", SongPlaysClient.artistOf("Low · CH 5 Slowcore"))
    }

    @Test
    fun `a jump in the clock isn't listening`() {
        assertEquals(Mark.NONE, SongListen().hear("a", 60_000L, 200_000L, null))
    }
}
