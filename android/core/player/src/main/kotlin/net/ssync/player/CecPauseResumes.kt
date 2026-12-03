package net.ssync.player

import android.content.Intent
import android.view.KeyEvent
import androidx.media3.session.MediaSession

/**
 * media keys that reach a media session instead of the screen (music in the background,
 * a minimized video, a sheet in its own window). media3 already does play, pause and
 * toggle; this only adds the tv remote's cec pause meaning play again when paused.
 */
object CecPauseResumes : MediaSession.Callback {
    override fun onMediaButtonEvent(
        session: MediaSession,
        controllerInfo: MediaSession.ControllerInfo,
        intent: Intent,
    ): Boolean = resumes(session, intent)

    /** for a session that already has its own callback (the music service's) */
    fun resumes(session: MediaSession, intent: Intent): Boolean {
        @Suppress("DEPRECATION")
        val ev = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
        if (!MediaKeys.sessionShouldResume(ev.keyCode, ev.action, ev.source, session.player.playWhenReady)) return false
        session.player.play()
        return true
    }
}
