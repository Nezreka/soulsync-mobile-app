package net.ssync.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

class FireTvAwayTest {
    private val log = mutableListOf<String>()
    private val video = AwayVideo(stop = { log += "stop" }, back = { log += if (it) "play on" else "back, paused" })

    @Test
    fun homeStopsItAndTheReturnCarriesOn() {
        video.left(loaded = true, playing = true)
        assertEquals(listOf("stop"), log)
        video.returned()
        assertEquals(listOf("stop", "play on"), log)
    }

    @Test
    fun aPausedVideoIsStillPausedOnReturn() {
        video.left(loaded = true, playing = false)
        video.returned()
        assertEquals(listOf("stop", "back, paused"), log)
    }

    @Test
    fun nothingOpenMeansNothingToStopOrStart() {
        video.left(loaded = false, playing = true)
        video.returned()
        assertEquals(emptyList<String>(), log)
    }

    @Test
    fun oneThatStartsBehindTheLauncherIsStoppedAndWaits() {
        video.left(loaded = false, playing = false)
        video.woke()
        assertEquals(listOf("stop"), log)
        video.returned()
        assertEquals(listOf("stop", "play on"), log)
    }

    @Test
    fun buffersAndPlaysAsUsualOnScreen() {
        video.woke()
        video.returned() // the start every screen gets, never having left
        assertEquals(emptyList<String>(), log)
    }

    @Test
    fun asManyTimesAsYouLike() {
        repeat(2) {
            video.left(loaded = true, playing = true)
            video.returned()
        }
        assertEquals(listOf("stop", "play on", "stop", "play on"), log)
    }
}
