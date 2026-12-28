package net.ssync.player

import android.view.KeyEvent

/** what a remote, headset or keyboard media key should do to the player */
enum class MediaKeyAction { PLAY, PAUSE }

/**
 * one answer for every player (video, live tv, youtube, music) and both media sessions.
 *
 * the trap: a tv remote going through hdmi-cec (a samsung tv on the shield) sends cec
 * "pause" for its single play/pause button, every press. android turns that into
 * KEYCODE_MEDIA_PAUSE, so the second press used to do nothing and you had to click the
 * on-screen play button. a pause from hdmi while already paused means play again.
 * headsets and keyboards keep a plain pause, earbuds coming out shouldn't start playback.
 */
object MediaKeys {
    // InputDevice.SOURCE_HDMI, kept here so the jvm tests don't need android
    const val SOURCE_HDMI = 0x02000001

    /** true for the keys this decides, so a handler knows to eat the key up too */
    fun isPlayPauseKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            keyCode == KeyEvent.KEYCODE_MEDIA_PLAY ||
            keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE

    /** play, pause, next, the volume: they are about the sound, whatever the screen shows */
    fun isSoundKey(keyCode: Int): Boolean = isPlayPauseKey(keyCode) || keyCode in SOUND

    private val SOUND = setOf(
        KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND,
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_MUTE,
    )

    fun isFromHdmi(source: Int): Boolean = (source and SOURCE_HDMI) == SOURCE_HDMI

    /**
     * [playing] is "wants to play" (playWhenReady), not isPlaying: while it buffers a
     * toggle has to pause, not call play() again. null = not a play/pause key.
     */
    fun actionFor(keyCode: Int, source: Int, playing: Boolean): MediaKeyAction? = when (keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (playing) MediaKeyAction.PAUSE else MediaKeyAction.PLAY
        KeyEvent.KEYCODE_MEDIA_PLAY -> MediaKeyAction.PLAY
        KeyEvent.KEYCODE_MEDIA_PAUSE ->
            if (!playing && isFromHdmi(source)) MediaKeyAction.PLAY else MediaKeyAction.PAUSE
        else -> null
    }

    /**
     * for a media session's onMediaButtonEvent: true only where we differ from media3's
     * own handling (the cec pause that should resume). everything else stays media3's.
     */
    fun sessionShouldResume(keyCode: Int, action: Int, source: Int, playing: Boolean): Boolean =
        action == KeyEvent.ACTION_DOWN &&
            keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE &&
            actionFor(keyCode, source, playing) == MediaKeyAction.PLAY
}
