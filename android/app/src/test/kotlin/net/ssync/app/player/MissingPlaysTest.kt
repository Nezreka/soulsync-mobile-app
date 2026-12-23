package net.ssync.app.player

import kotlinx.coroutines.runBlocking
import net.ssync.player.MissingSongs
import net.ssync.player.PlayerSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** songs that aren't in the library are only offered where the server plays them for this device */
class MissingPlaysTest {
    private val wanted = PlayerSettings(playMissingSongs = true)

    @Test
    fun theProfileWantsItAndTheServerLetsThisDevice() = runBlocking {
        MissingPlays.learn(FakeServer { null }.api, wanted)
        assertTrue(MissingPlays.on)
        // this profile gets none after all, until the settings are read again
        MissingSongs.closed = true
        assertFalse(MissingPlays.here())
        MissingPlays.learn(FakeServer { null }.api, wanted)
        assertFalse(MissingSongs.closed)
        // closed to devices: no row plays, so none looks as if it could
        MissingPlays.forget()
        assertFalse(MissingPlays.on)
        MissingPlays.learn(FakeServer { null }.api, wanted)
        MissingPlays.learn(FakeServer { 403 to """{"error": "device_not_allowed"}""" }.api, wanted)
        assertFalse(MissingPlays.on)
    }

    @Test
    fun aProfileSwitchForgetsIt() {
        val shell = java.io.File("src/main/kotlin/net/ssync/app/player/PlayerShell.kt").readText()
        assertTrue(shell.substringAfter("RatingsHub.forget()").take(120).contains("MissingPlays.forget()"))
    }

    @Test
    fun anOlderServerAndASwitchedOffProfileArentAsked() = runBlocking {
        for (settings in listOf(PlayerSettings(), PlayerSettings(playMissingSongs = false))) {
            val s = FakeServer { null }
            MissingPlays.learn(s.api, settings)
            assertFalse(MissingPlays.on)
            assertEquals(emptyList<String>(), s.asked)
        }
    }
}
