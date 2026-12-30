package net.ssync.app.player

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager

/**
 * the Hear tile on a locked phone, up to android 13. nothing to see: it lies
 * over the lock screen, has the phone ask for its pin or finger, and opens
 * Hear after that.
 *
 * the app itself, started there, waits behind the lock screen, and android 13
 * asks for nothing. the tile's own unlockAndRun asks and then forgets what it
 * was for, on 11, 13 and 16 alike.
 */
class HearDoorActivity : Activity() {
    private val hands = Handler(Looper.getMainLooper())
    private var waiting = false
    private var tries = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        // never left lying there: an unlock for something else isn't for Hear
        hands.postDelayed(::finish, GIVES_UP_MS)
        hands.postDelayed(::ask, NO_FOCUS_MS)
    }

    /** the panel with the tile is gone. asked before that, the lock screen says no by itself */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hands.postDelayed(::ask, SETTLED_MS)
    }

    private fun ask() {
        if (waiting || isFinishing) return
        val guard = getSystemService(KeyguardManager::class.java)
        if (guard == null || !guard.isKeyguardLocked) return through()
        waiting = true
        tries++
        val at = SystemClock.elapsedRealtime()
        guard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = through()
            // nobody says no this fast: that was the panel, still closing
            override fun onDismissCancelled() = if (SystemClock.elapsedRealtime() - at < NOT_A_PERSON_MS) again() else finish()
            override fun onDismissError() = again()
        })
    }

    private fun again() {
        waiting = false
        if (tries < MOST_TRIES) hands.postDelayed(::ask, AGAIN_MS) else finish()
    }

    private fun through() {
        if (isFinishing) return
        startActivity(HearArrival.intent(this))
        finish()
    }

    override fun onDestroy() {
        hands.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val SETTLED_MS = 300L
        private const val NO_FOCUS_MS = 1_500L
        private const val NOT_A_PERSON_MS = 700L
        private const val AGAIN_MS = 400L
        private const val MOST_TRIES = 4
        private const val GIVES_UP_MS = 60_000L

        fun intent(context: Context): Intent = Intent(context, HearDoorActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
