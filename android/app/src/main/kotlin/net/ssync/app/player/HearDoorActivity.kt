package net.ssync.app.player

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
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
    private var asked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
    }

    override fun onResume() {
        super.onResume()
        if (asked) return
        asked = true
        val guard = getSystemService(KeyguardManager::class.java)
        if (guard == null || !guard.isKeyguardLocked) return through()
        guard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = through()
            override fun onDismissCancelled() = finish()
            override fun onDismissError() = finish()
        })
    }

    private fun through() {
        startActivity(HearArrival.intent(this))
        finish()
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, HearDoorActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
