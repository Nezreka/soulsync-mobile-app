package net.ssync.player

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaKeysTest {
    // what the shield logged for boulder's tv remote: deviceId -1, source 0x2000001
    private val cec = 0x02000001
    private val btRemote = 0x00000101 // SOURCE_KEYBOARD, the shield remote and headsets
    private val keyboard = 0x00000101

    @Test
    fun `the tv remote's cec pause pauses, then plays again on the next press`() {
        assertEquals(MediaKeyAction.PAUSE, MediaKeys.actionFor(KeyEvent.KEYCODE_MEDIA_PAUSE, cec, playing = true))
        assertEquals(MediaKeyAction.PLAY, MediaKeys.actionFor(KeyEvent.KEYCODE_MEDIA_PAUSE, cec, playing = false))
    }

    @Test
    fun `a headset or keyboard pause never starts playback`() {
        assertEquals(MediaKeyAction.PAUSE, MediaKeys.actionFor(KeyEvent.KEYCODE_MEDIA_PAUSE, btRemote, playing = false))
        assertEquals(MediaKeyAction.PAUSE, MediaKeys.actionFor(KeyEvent.KEYCODE_MEDIA_PAUSE, keyboard, playing = true))
    }

    @Test
    fun `play pause toggles every time from any source`() {
        for (src in listOf(cec, btRemote, keyboard)) {
            assertEquals(MediaKeyAction.PAUSE, MediaKeys.actionFor(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, src, playing = true))
            assertEquals(MediaKeyAction.PLAY, MediaKeys.actionFor(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, src, playing = false))
        }
    }

    @Test
    fun `play always plays`() {
        assertEquals(MediaKeyAction.PLAY, MediaKeys.actionFor(KeyEvent.KEYCODE_MEDIA_PLAY, cec, playing = true))
        assertEquals(MediaKeyAction.PLAY, MediaKeys.actionFor(KeyEvent.KEYCODE_MEDIA_PLAY, btRemote, playing = false))
    }

    @Test
    fun `other keys are left alone`() {
        assertNull(MediaKeys.actionFor(KeyEvent.KEYCODE_DPAD_CENTER, cec, playing = true))
        assertNull(MediaKeys.actionFor(KeyEvent.KEYCODE_MEDIA_NEXT, btRemote, playing = false))
        assertFalse(MediaKeys.isPlayPauseKey(KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(MediaKeys.isPlayPauseKey(KeyEvent.KEYCODE_ENTER))
        assertTrue(MediaKeys.isPlayPauseKey(KeyEvent.KEYCODE_MEDIA_PAUSE))
    }

    @Test
    fun `pause and the volume are about the sound, the arrows are not`() {
        for (key in listOf(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_VOLUME_DOWN)) assertTrue(MediaKeys.isSoundKey(key))
        for (key in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BACK)) assertFalse(MediaKeys.isSoundKey(key))
    }

    @Test
    fun `the session only steps in for the cec pause while paused, on the key down`() {
        assertTrue(MediaKeys.sessionShouldResume(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.ACTION_DOWN, cec, playing = false))
        assertFalse(MediaKeys.sessionShouldResume(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.ACTION_UP, cec, playing = false))
        assertFalse(MediaKeys.sessionShouldResume(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.ACTION_DOWN, cec, playing = true))
        assertFalse(MediaKeys.sessionShouldResume(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.ACTION_DOWN, btRemote, playing = false))
        // media3 already toggles these itself
        assertFalse(MediaKeys.sessionShouldResume(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.ACTION_DOWN, cec, playing = false))
    }
}
