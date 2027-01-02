package net.ssync.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConverterHlsTest {
    private val signed =
        "http://s:8008/api/player/token-transcode/movie/5?q=original&part=9&containers=mkv,mp4&codecs=h264,hevc&acodecs=aac&ct=a.b"

    @Test
    fun aPickIsTheSamePlaylistWithItsOwnQualityAndTrack() {
        assertEquals(
            "http://s:8008/api/player/token-transcode/movie/5/index.m3u8?q=720p&audio=2&part=9&containers=mkv,mp4&codecs=h264,hevc&acodecs=aac&ct=a.b",
            ConverterHls.playlist(signed, "720p", 2),
        )
        // the first track names none, and an older pick or start never rides along
        assertEquals(
            "http://s:8008/api/player/token-transcode/movie/5/index.m3u8?q=480p&ct=a.b",
            ConverterHls.playlist("http://s:8008/api/player/token-transcode/movie/5/start?q=1080p&audio=3&t=60&ct=a.b", "480p", 0),
        )
    }

    @Test
    fun voicesAreAskedForOnceAndNeverRideAlong() {
        val asked = ConverterHls.playlist(signed, "720p", 1, voices = true)
        assertEquals("http://s:8008/api/player/token-transcode/movie/5/index.m3u8?q=720p&audio=1&voices=1&part=9&containers=mkv,mp4&codecs=h264,hevc&acodecs=aac&ct=a.b", asked)
        assertEquals(ConverterHls.playlist(signed, "720p", 1), ConverterHls.playlist("$signed&voices=1", "720p", 1))
    }

    @Test
    fun onlyAServerThatAnswersAsHlsIsUsed() {
        val rel = "/api/player/token-transcode/movie/5?q=original&ct=a.b"
        assertEquals("http://s:8008$rel", ConverterHls.from(rel, true, "http://s:8008/"))
        assertNull(ConverterHls.from(rel, false, "http://s:8008"))
        assertNull(ConverterHls.from(null, true, "http://s:8008"))
        assertNull(ConverterHls.from("/api/player/transcode/movie/5?q=original", true, "http://s:8008"))
    }
}
