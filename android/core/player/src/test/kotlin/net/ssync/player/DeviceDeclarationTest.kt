package net.ssync.player

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** the app says what it plays as it is, so the server judges it as this
 *  device and not as a browser (an mkv with ac3 sound plays direct on a shield) */
class DeviceDeclarationTest {
    private val shieldMimes = setOf(
        "video/avc", "video/hevc", "video/x-vnd.on2.vp9", "video/mpeg2",
        "audio/mp4a-latm", "audio/ac3", "audio/eac3", "audio/flac", "audio/opus",
    )

    @Test fun aShieldDeclaresItsDolbyAndMkv() {
        val (video, audio, containers) = DeviceCaps.declare(shieldMimes, listOf("h264", "hevc", "vp9"), emptySet())
        assertEquals(listOf("h264", "hevc", "vp9", "mpeg2video"), video)
        assertTrue("ac3" in audio && "eac3" in audio && "aac" in audio)
        assertFalse("dts" in audio)
        assertTrue("mkv" in containers)
    }

    @Test fun passthroughCountsWithoutADecoder() {
        val (_, audio, _) = DeviceCaps.declare(setOf("video/avc"), listOf("h264"), setOf("dts", "truehd"))
        assertTrue("dts" in audio && "truehd" in audio)
        assertFalse("ac3" in audio)
    }

    @Test fun hevcOnlyCountsInHardwareButVp9InSoftware() {
        // a phone with a software hevc decoder: auto's hardware list leaves it out
        val (video, _, _) = DeviceCaps.declare(setOf("video/avc", "video/hevc", "video/x-vnd.on2.vp9"), listOf("h264"), emptySet())
        assertEquals(listOf("h264", "vp9"), video)
    }

    @Test fun theQueryCarriesItAndAnEmptyOneSaysNothing() {
        val bare = DeviceCaps(maxHeight = 1080, decodeHeight = null, codecs = listOf("h264"), hdr = false)
        assertEquals("", bare.declaration())
        val full = bare.copy(vcodecs = listOf("h264", "vp9"), acodecs = listOf("aac", "ac3"), containers = listOf("mp4", "mkv"))
        assertEquals("&containers=mp4,mkv&vcodecs=h264,vp9&acodecs=aac,ac3", full.declaration())
        assertTrue(full.query().endsWith(full.declaration()))
    }

    @Test fun playableSendsTheDeclaration() = runTest {
        val server = MockWebServer().apply { start() }
        try {
            val client = PlayerApiClient(baseUrl = server.url("/").toString().trimEnd('/'), pinnedAuthenticatedClient = OkHttpClient())
            server.enqueue(MockResponse().setBody("""{"success":true,"mode":"stream","url":"/api/player/stream/episode/9"}"""))
            val caps = DeviceCaps(1080, null, listOf("h264"), false, listOf("h264"), listOf("aac", "ac3"), listOf("mkv"))
            val res = client.fetchPlayable("episode", "9", caps = caps) as MusicApiResult.Success
            assertFalse(res.data.needsTranscode)
            assertEquals("/api/player/playable/episode/9?q=original&containers=mkv&vcodecs=h264&acodecs=aac,ac3", server.takeRequest().path)
        } finally {
            server.shutdown()
        }
    }

    /** the converter hears the declaration too: without it a 4k av1 picture was
     *  copied to a shield with no av1 decoder (black screen, sound playing) */
    @Test fun theConverterHearsTheDeclarationToo() = runTest {
        val server = MockWebServer().apply { start() }
        try {
            val client = PlayerApiClient(baseUrl = server.url("/").toString().trimEnd('/'), pinnedAuthenticatedClient = OkHttpClient())
            val caps = DeviceCaps(1080, null, listOf("h264"), false, listOf("h264", "hevc"), listOf("aac", "opus"), listOf("mp4"))
            val url = client.transcodeUrl("youtube", "M9CR", startSec = 513.0, caps = caps)
            assertTrue(url.contains("&containers=mp4&vcodecs=h264,hevc&acodecs=aac,opus"))
            server.enqueue(MockResponse().setBody("""{"success":true,"start":512.2,"seek":512.5}"""))
            client.transcodeStart("youtube", "M9CR", 513.0, caps = caps)
            assertTrue(server.takeRequest().path!!.endsWith("&containers=mp4&vcodecs=h264,hevc&acodecs=aac,opus"))
            // no caps: the old address, unchanged
            assertFalse(client.transcodeUrl("youtube", "M9CR").contains("containers="))
        } finally {
            server.shutdown()
        }
    }
}
