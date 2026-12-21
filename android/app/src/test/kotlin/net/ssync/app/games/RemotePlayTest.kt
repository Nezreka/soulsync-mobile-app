package net.ssync.app.games

import net.ssync.player.RemoteHost
import net.ssync.player.RemotePlaying
import net.ssync.player.RemoteState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemotePlayTest {
    /** byte for byte what the web player's encodeBinaryInputPacketV2 sends, which the bridge reads */
    @Test fun theInputPacketIsTheBridges() {
        val b = RemoteInput.packet(1, (1 shl GameInput.PAD_HOME) or 1, intArrayOf(32767, -32767, 0, 256), 258, 1, intArrayOf(128, 255))
        val bytes = ByteArray(b.remaining()).also { b.get(it) }
        assertArrayEquals(
            intArrayOf(0x53, 2, 1, 0, 1, 0, 1, 0, 0xFF, 0x7F, 0x01, 0x80, 0, 0, 0, 1, 2, 1, 0, 0, 1, 0, 0, 0, 128, 255),
            bytes.map { it.toInt() and 0xFF }.toIntArray(),
        )
    }

    @Test fun aTriggerIsItsWholePullElseAllOrNothing() {
        assertEquals(0, GameInput.pullOf(0.01f))
        assertEquals(128, GameInput.pullOf(0.5f))
        assertEquals(255, GameInput.pullOf(1.2f))
        val input = GameInput()
        input.touchMask.set(1 shl GameInput.RETRO_R2)
        assertArrayEquals(intArrayOf(0, 255), input.triggers())
    }

    @Test fun selectPressesTheTouchpadAndTheMenuStillReachesCreate() {
        val input = GameInput()
        input.touchMask.set((1 shl GameInput.RETRO_SELECT) or 1)
        assertEquals((1 shl GameInput.RETRO_SELECT) or 1, input.mask()) // a retro game's Select is Select
        input.selectSends = GameInput.PAD_TOUCHPAD
        assertEquals((1 shl GameInput.PAD_TOUCHPAD) or 1, input.mask())
        input.touchMask.set(0)
        input.hold(GameInput.RETRO_SELECT, true)
        assertEquals(1 shl GameInput.RETRO_SELECT, input.mask())
        input.hold(GameInput.RETRO_SELECT, false)
        assertEquals(0, input.mask())
    }

    @Test fun nothingStaysHeldWhenTheMenuTakesOver() {
        val input = GameInput()
        input.hold(GameInput.PAD_HOME, true)
        input.clear()
        assertEquals(0, input.mask())
    }

    @Test fun theSoundIsAStreamOfItsOwnAndTheRestIsUntouched() {
        val sdp = "v=0\r\nm=video 9 X\r\na=msid:soulsync video\r\na=ssrc:1 cname:c\r\na=ssrc:1 msid:soulsync video\r\n" +
            "m=audio 9 X\r\na=msid:soulsync audio\r\na=ssrc:2 cname:c\r\na=ssrc:2 msid:soulsync audio\r\nm=application 9 X\r\na=mid:2\r\n"
        val out = RemoteInput.soundApart(sdp)
        assertEquals(sdp.replace("a=msid:soulsync audio", "a=msid:soulsync-audio audio").replace("a=ssrc:2 msid:soulsync audio", "a=ssrc:2 msid:soulsync-audio audio"), out)
        assertTrue("a=msid:soulsync video" in out)
    }

    @Test fun aPasscodeIsFourToEightDigits() {
        assertFalse(passcodeReady("123"))
        assertTrue(passcodeReady("1234"))
        assertTrue(passcodeReady("12345678"))
        assertFalse(passcodeReady("123456789"))
    }

    @Test fun aCardSaysWhatItsDoing() {
        val ps5 = RemoteHost("a", "chiaki", "PS5", "PS5", canPlay = true)
        assertTrue("bridge" in remoteLine(ps5.copy(canPlay = false), null))
        assertEquals("", remoteLine(ps5, null)) // not asked yet: nothing is claimed
        assertEquals("On · Astro", remoteLine(ps5, RemoteState("awake", "Astro")))
        assertTrue("wakes" in remoteLine(ps5, RemoteState("standby")))
        assertEquals("Ada is playing", remoteLine(ps5.copy(playing = RemotePlaying("Ada")), RemoteState("awake")))
    }
}
