package net.ssync.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AudioDelayTest {
    @Test
    fun clampsToTenSecondsEachWay() {
        assertEquals(10_000, AudioDelay.clamp(25_000))
        assertEquals(-10_000, AudioDelay.clamp(-25_000))
        assertEquals(150, AudioDelay.clamp(150))
    }

    @Test
    fun paramIsLeftOffWhenInSync() {
        assertEquals("", AudioDelay.param(0))
        assertEquals("&delay=250", AudioDelay.param(250))
        assertEquals("&delay=-100", AudioDelay.param(-100))
        assertEquals("&delay=10000", AudioDelay.param(99_999))
    }

    @Test
    fun describesLikeTheWebPlayer() {
        assertEquals("In sync", AudioDelay.describe(0))
        assertEquals("Sound 150 ms later", AudioDelay.describe(150))
        assertEquals("Sound 50 ms earlier", AudioDelay.describe(-50))
    }

    @Test
    fun keyIsTheFileThenTheItem() {
        assertEquals("delay:file:42", AudioDelay.key("42", "movie", "7"))
        assertEquals("delay:movie:7", AudioDelay.key(null, "movie", "7"))
        assertEquals("delay:episode:9", AudioDelay.key(" ", "episode", "9"))
    }

    @Test
    fun eachFileKeepsItsOwnDelay() {
        val saved = mutableMapOf<String, String>()
        val store = AudioDelayStore({ saved[it] }) { k, v -> if (v == null) saved.remove(k) else saved[k] = v }
        val fileA = AudioDelay.key("11", "movie", "7") // the 1080p copy
        val fileB = AudioDelay.key("12", "movie", "7") // the 4k copy of the same movie
        val other = AudioDelay.key("30", "movie", "8")

        store.save(fileA, 200)
        assertEquals(0, store.load(fileB))
        assertEquals(0, store.load(other))
        assertEquals(200, store.load(fileA))

        store.save(fileB, -50)
        assertEquals(200, store.load(fileA))
        assertEquals(-50, store.load(fileB))

        // back in sync isn't kept
        store.save(fileA, 0)
        assertFalse(saved.containsKey(fileA))
        assertEquals(0, store.load(fileA))
    }

    @Test
    fun storeIgnoresJunkAndClampsOldValues() {
        val saved = mutableMapOf("delay:file:1" to "abc", "delay:file:2" to "50000")
        val store = AudioDelayStore({ saved[it] }) { _, _ -> }
        assertEquals(0, store.load("delay:file:1"))
        assertEquals(10_000, store.load("delay:file:2"))
    }

    @Test
    fun aDelayAlwaysPlaysThroughTheConverter() {
        assertEquals(AudioDelay.Route.Converted("original"), AudioDelay.route(100, "direct", fileNeedsServer = false))
        assertEquals(AudioDelay.Route.Converted("720p"), AudioDelay.route(-100, "720p", fileNeedsServer = false))
        // back in sync: what played before
        assertEquals(AudioDelay.Route.Direct, AudioDelay.route(0, "direct", fileNeedsServer = false))
        assertEquals(AudioDelay.Route.Converted("original"), AudioDelay.route(0, "direct", fileNeedsServer = true))
        assertEquals(AudioDelay.Route.Hls("1080p"), AudioDelay.route(0, "1080p", fileNeedsServer = false))
    }

    @Test
    fun stepsApplyOnceThePressingStops() = runTest {
        val applied = mutableListOf<Int>()
        val steps = AudioDelaySteps(this, waitMs = 800L) { applied.add(it) }
        steps.step(applied = 0, by = 50)
        advanceTimeBy(500)
        steps.step(applied = 0, by = 50)
        advanceTimeBy(500)
        steps.step(applied = 0, by = 50)
        assertEquals(150, steps.shown(0))
        advanceTimeBy(799)
        runCurrent()
        assertTrue(applied.isEmpty())
        advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf(150), applied)
        assertNull(steps.pending.value)
        assertEquals(150, steps.shown(150))

        // steps past the edge stop at it
        steps.set(9_990)
        steps.step(applied = 150, by = 50)
        assertEquals(10_000, steps.shown(150))

        // closing drops what's waiting
        steps.cancel()
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(listOf(150), applied)
    }

    @Test
    fun delayRidesTheStreamAndItsStart() {
        val client = PlayerApiClient("https://box", OkHttpClient())
        val url = client.transcodeUrl("movie", "7", startSec = 60.0, delayMs = 250)
        assertTrue(url, url.contains("&delay=250"))
        assertFalse(client.transcodeUrl("movie", "7", delayMs = 0).contains("delay"))
    }

    @Test
    fun theBadgeReadsLikeTheWeb() {
        assertEquals("+150", AudioDelay.badge(150))
        assertEquals("-50", AudioDelay.badge(-50))
        assertNull(AudioDelay.badge(0))
    }

    @Test
    fun thePickedAudioTrackRidesTheConverter() {
        val client = PlayerApiClient("https://box", OkHttpClient())
        val url = client.transcodeUrl("movie", "7", delayMs = 200, audioIndex = 2)
        assertTrue(url, url.contains("&audio=2"))
        assertTrue(url, url.contains("&delay=200"))
        // the first track is the converter's default: left off, like the web
        assertFalse(client.transcodeUrl("movie", "7", audioIndex = 0).contains("audio="))
        // a pick sticks with the delay back at 0 too
        assertTrue(client.transcodeUrl("movie", "7", audioIndex = 1).contains("&audio=1"))
    }

    @Test
    fun readsTheFilesAudioTracksInOrder() {
        val body = """{"success":true,"audio":[
            {"index":0,"language":"eng","title":null,"codec":"truehd","channels":8,"default":true},
            {"index":1,"language":"jpn","title":"Commentary","codec":"aac","channels":2},
            {"index":2,"language":"und","codec":"ac3","channels":6}
        ],"subtitles":[]}"""
        val audio = ServerSubtitleParser.audio(body)
        assertEquals(listOf(0, 1, 2), audio.map { it.index })
        assertEquals("7.1 · TRUEHD", audio[0].detail)
        assertTrue(audio[0].isDefault)
        assertTrue(audio[1].label, audio[1].label.endsWith("· Commentary"))
        assertEquals("Stereo · AAC", audio[1].detail)
        assertEquals("Audio 3", audio[2].label)
        assertTrue(ServerSubtitleParser.audio("""{"success":true,"subtitles":[]}""").isEmpty())
    }

    @Test
    fun syncPillSaysSyncOrTheOffset() {
        assertEquals("Sync", AudioDelay.pillLabel(0))
        assertEquals("+150", AudioDelay.pillLabel(150))
        assertEquals("-50", AudioDelay.pillLabel(-50))
    }
}
