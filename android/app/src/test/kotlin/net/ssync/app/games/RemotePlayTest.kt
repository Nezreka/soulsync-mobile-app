package net.ssync.app.games

import net.ssync.player.RemoteHost
import net.ssync.player.RemotePlaying
import net.ssync.player.RemoteState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test fun aPcTakesAControllerForWhatItsOwnerPicked() {
        var cable = false
        val gone = mutableSetOf<Int>()
        val input = GameInput(null, here = { it !in gone }, playStation = { it == 5 || it == 6 }, motion = { cable })
        var told = 0
        input.onChange = { told++ }
        input.likely = 5
        assertEquals(PadKind.XBOX, input.kind()) // nobody asked for anything else
        input.asPlayStation = true
        assertEquals(1, told) // heard at once, not with the next press
        assertEquals(PadKind.PLAYSTATION, input.kind()) // before a button is pressed: the PC has the right one from the start
        cable = true
        assertEquals(PadKind.PLAYSTATION or PadKind.MOTION, input.kind())
        // player 1 holds an Xbox one, and it's player 2 who has the PlayStation one, without the cable
        input.press(9, GameInput.RETRO_B, true)
        assertEquals(PadKind.XBOX, input.kind())
        assertNull(input.kind(2))
        input.onAnother = { input.seat(it, 2) }
        input.press(6, GameInput.RETRO_B, true)
        assertEquals(PadKind.PLAYSTATION, input.kind(2))
        // gone: what it was isn't known any more, so whoever asks keeps to that
        gone += listOf(9, 6)
        input.likely = null
        input.dropGone()
        assertNull(input.kind())
        assertNull(input.kind(2))
        input.asPlayStation = false
        assertEquals(PadKind.XBOX, input.kind())
    }

    @Test fun whatAControllerIsGoesInTheByteAnOlderBridgeNeverLooksAt() {
        fun bytes(kind: Int) = RemoteInput.packet(2, 1, IntArray(4), 7, 1, IntArray(2), kind).array()
        assertEquals(0, bytes(PadKind.XBOX)[3].toInt())
        assertEquals(3, bytes(PadKind.PLAYSTATION or PadKind.MOTION)[3].toInt())
        assertArrayEquals(RemoteInput.packet(2, 1, IntArray(4), 7, 1, IntArray(2)).array(), bytes(PadKind.XBOX))
        assertArrayEquals(bytes(0), bytes(3).also { it[3] = 0 })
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

    /** a Shield says Select for a DualSense's Create and for its touchpad's press: only the button's number differs */
    @Test fun aDualSensesTouchpadIsPressedAndItsCreateIsCreate() {
        val select = 1 shl GameInput.RETRO_SELECT
        val touchpad = 1 shl GameInput.PAD_TOUCHPAD
        var cable = false
        val input = GameInput(5, here = { true }, playStation = { it != 9 }, motion = { cable })
        fun press(number: Int, device: Int = 5): Int {
            input.select(device, number, true)
            return input.mask().also { input.select(device, number, false); assertEquals(0, input.mask()) }
        }
        // a retro game has one Select, and so has a PC that takes it for an Xbox one: both are it, as ever
        assertEquals(select, press(GameInput.SONY_CREATE))
        assertEquals(select, press(GameInput.SONY_TOUCHPAD))
        input.asPlayStation = true
        assertEquals(select, press(GameInput.SONY_CREATE))
        assertEquals(touchpad, press(GameInput.SONY_TOUCHPAD))
        // a console
        input.asPlayStation = false
        input.selectSends = GameInput.PAD_TOUCHPAD
        assertEquals(select, press(GameInput.SONY_CREATE))
        assertEquals(touchpad, press(GameInput.SONY_TOUCHPAD))
        // whoever has no touchpad to press here still gets there with Select: another maker's, or a
        // Sony one whose system tells them apart another way and says nothing of its touchpad
        assertEquals(touchpad, press(GameInput.SONY_CREATE, device = 9))
        assertEquals(touchpad, press(314, device = 6))
        // on a cable it says so itself
        val cabled = GameInput(5, here = { true }, playStation = { true }, motion = { cable })
        cabled.selectSends = GameInput.PAD_TOUCHPAD
        cabled.select(5, 314, true)
        assertEquals(touchpad, cabled.mask())
        cable = true
        assertEquals(select, cabled.mask())
        var told = 0
        cabled.onChange = { told++ }
        cabled.touchpadPressed = true
        cabled.touchpadPressed = true // read a hundred times a second, said once
        assertEquals(1, told)
        assertEquals(select or touchpad, cabled.mask())
        cabled.touchpadPressed = false
        cabled.select(5, 314, false)
        assertEquals(0, cabled.mask())
        assertEquals(3, told)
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

    @Test fun aStartSaysWhatItWaitsFor() {
        val pc = RemoteHost("p", "moonlight", "GAMING-PC", canPlay = true)
        val ps5 = RemoteHost("a", "chiaki", "PS5", "PS5", canPlay = true)
        assertEquals("Connecting to PS5…", RemoteWords.starting(ps5, null, 0.0)) // most are through before the first question
        assertTrue("half a minute" in RemoteWords.starting(ps5, "waking", 1.0))
        assertTrue("still closing the last stream" in RemoteWords.starting(ps5, "letting_go", 1.0))
        assertTrue("busy" in RemoteWords.starting(ps5, "loading", 6.0))
        // a PC's encoder test is only mentioned when it takes one
        assertEquals("Connecting to GAMING-PC…", RemoteWords.starting(pc, "opening", 1.2))
        assertTrue("testing its graphics card" in RemoteWords.starting(pc, "opening", 4.0))
        assertTrue("half a minute" in RemoteWords.starting(pc, "old", 0.0)) // a server from before it could say
    }

    @Test fun thePictureIsPickedAmongWhatTheScreenHas() {
        // the screen's own isn't in there twice: that'd be a restart for nothing
        assertEquals(listOf(0, 1440, 1080, 720), RemoteWords.sizes(2160))
        assertEquals(listOf(0, 720), RemoteWords.sizes(1080))
        assertEquals(listOf(0), RemoteWords.sizes(720)) // nothing to choose
        assertEquals("Best (4K)", RemoteWords.size(0, 2160))
        assertEquals("Best (1080p)", RemoteWords.size(0, 1200)) // a screen in between gets the size below it
        assertEquals("1440p", RemoteWords.size(1440, 2160))
        assertEquals("1080p", RemoteWords.size(1440, 1080)) // picked on a larger TV than this one
        assertEquals("Auto (7.1)", RemoteWords.speakerWords(0, 8))
        assertEquals("Auto (Stereo)", RemoteWords.speakerWords(0, 2))
        assertEquals("5.1", RemoteWords.speakerWords(6, 2))
        assertEquals(listOf(0, 2, 6), RemoteWords.speakers(own = 8, among = 8))
        assertEquals(listOf(0, 6, 8), RemoteWords.speakers(own = 2, among = 8))
        val all = listOf(0, 1080, 720)
        assertEquals(listOf(1080, 720, 0), all.map { RemoteWords.next(it, all) })
        // kept from another TV, and not among this one's: the first again
        assertEquals(0, RemoteWords.next(2160, all))
    }

    @Test fun aPictureThatGotSmallerSaysHowMuch() {
        assertEquals("Slow network: picture lowered to 1080p", RemoteWords.eased(2160, 1080))
        assertEquals("Slow network: picture quality lowered", RemoteWords.eased(1080, 1080))
        assertEquals("Slow network: picture quality lowered", RemoteWords.eased(0, 0))
        assertEquals("Slow network last time: 1440p for now", RemoteWords.stillEased(1440))
    }

    @Test fun aPictureThatGotSmallerIsTriedInFullAgainWhenAskedTo() {
        val now = PlayingNow<String>()
        assertFalse(now.changed("best")) // nothing plays yet
        now.starts("best")
        assertFalse(now.changed("best"))
        assertTrue(now.changed("1080p"))
        now.eased(1080)
        assertEquals(1080, now.eased)
        assertFalse(now.changed("best")) // the menu opened and closed: no reason to start over
        now.full()
        assertNull(now.eased)
        assertTrue(now.changed("best"))
        now.starts("best")
        assertTrue(now.fresh)
        assertFalse(now.changed("best"))
        // too much for the network again: that isn't a change either, and asking once more is
        now.eased(1440)
        assertFalse(now.fresh)
        assertFalse(now.changed("best"))
        now.full()
        assertTrue(now.changed("best"))
    }

    @Test fun thePictureIsNamedAsATvWould() {
        assertEquals("4K HDR", HudStats.picture("3840×2160", true))
        assertEquals("1080p", HudStats.picture("1920×1080", false))
        assertEquals(null, HudStats.picture(null, false))
        assertEquals(null, HudStats.picture("?", true))
    }
}
