package net.ssync.app.player

import android.app.Activity
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.ssync.app.MainActivity
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * a tap on Identify outside the app (a notification, quick settings, the
 * widget, a long press on the icon): Hear opens and listens without another
 * tap. on a locked phone that's HearLockActivity's, which stays up there.
 *
 * that tap is what opens the microphone, so it has to be a real one. MainActivity
 * is open to every app, and an intent is easily copied: ours carry a key only
 * this install knows. without it the link just opens the page. and should the
 * phone be locked after all, this page's microphone waits for the unlock.
 */
internal object HearArrival {
    const val LINK = "/player/hear"
    const val EXTRA_KEY = "hear_key"
    private const val PREF_KEY = "hear_door_key"
    /** somebody who had to pick a profile first still meant it, somebody who paired first didn't */
    const val GOOD_FOR_MS = 120_000L
    /** a pause this soon after the listening began isn't somebody leaving */
    const val SETTLES_IN_MS = 3_000L
    private const val BACK_WITHIN_MS = 5_000L
    private const val MOST_STARTS = 3
    /** the lock screen's "no" this fast isn't a person's */
    private const val NOT_A_PERSON_MS = 700L
    private const val ASK_AGAIN_MS = 400L
    private const val MOST_ASKS = 4

    enum class State { NONE, LOCKED, READY }

    private val _state = MutableStateFlow(State.NONE)
    val state = _state.asStateFlow()
    private var until = 0L
    private var began = 0L
    private var starts = 0
    private var asked = false
    private var asks = 0
    private val hands by lazy { Handler(Looper.getMainLooper()) }

    /** what every surface sends */
    fun intent(context: Context): Intent = Intent(context, MainActivity::class.java).apply {
        action = NotificationCenter.ACTION_OPEN
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(NotificationCenter.EXTRA_LINK, LINK)
        putExtra(EXTRA_KEY, key(context))
    }

    /** only the page, nobody listens */
    fun page(context: Context): Intent = intent(context).apply { removeExtra(EXTRA_KEY) }

    fun pending(context: Context): PendingIntent = PendingIntent.getActivity(
        context, REQUEST, intent(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** an intent came in. the link in it is NotificationCenter's, this is only about listening */
    fun take(activity: Activity, intent: Intent?) {
        if (intent?.action != NotificationCenter.ACTION_OPEN) return
        val given = intent.getStringExtra(EXTRA_KEY) ?: return
        // used up: a rotation or a new launch doesn't listen again
        intent.removeExtra(EXTRA_KEY)
        if (!counts(given, key(activity), intent.getStringExtra(NotificationCenter.EXTRA_LINK), intent.flags)) return
        arm(SystemClock.elapsedRealtime())
        asked = false
        unlock(activity)
    }

    internal fun arm(now: Long) {
        until = now + GOOD_FOR_MS
        starts = 0
        asks = 0
        _state.value = State.LOCKED
    }

    /** a tap of ours, and not the same one again out of the recent apps */
    internal fun counts(given: String, ours: String, link: String?, flags: Int): Boolean =
        link == LINK && flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 &&
            MessageDigest.isEqual(given.toByteArray(), ours.toByteArray())

    /** the phone asks for its pin or finger now, as part of the arrival */
    fun unlock(activity: Activity) {
        if (_state.value != State.LOCKED) return
        val guard = activity.getSystemService(KeyguardManager::class.java)
        if (guard == null || !guard.isKeyguardLocked) {
            _state.value = State.READY
            return
        }
        if (asked) return
        asked = true
        asks++
        val at = SystemClock.elapsedRealtime()
        if (Build.VERSION.SDK_INT >= 27) activity.setTurnScreenOn(true)
        guard.requestDismissKeyguard(activity, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = unlocked()

            // newer androids ask for the pin before they open us from the tile,
            // and the lock screen, on its way out by then, says no by itself
            override fun onDismissCancelled() {
                if (!byItself(at, SystemClock.elapsedRealtime()) || asks >= MOST_ASKS) return drop()
                again(activity)
            }

            // some phones say this while the screen is still coming up. the
            // next time the app is in front it looks again too
            override fun onDismissError() = again(activity)
        })
    }

    internal fun byItself(askedAt: Long, now: Long): Boolean = now - askedAt < NOT_A_PERSON_MS

    private fun again(activity: Activity) {
        asked = false
        if (asks < MOST_ASKS) hands.postDelayed({ if (!activity.isDestroyed) unlock(activity) }, ASK_AGAIN_MS)
    }

    internal fun unlocked() {
        if (_state.value == State.LOCKED) _state.value = State.READY
    }

    /** the page is there and in front: listen? once per tap */
    fun consume(now: Long = SystemClock.elapsedRealtime()): Boolean {
        if (_state.value != State.READY) return false
        _state.value = State.NONE
        if (now > until) return false
        began = now
        starts++
        return true
    }

    /**
     * the page was paused while it listened. right after an arrival that's the
     * phone, not a person: the panel with the tile closes, the lock screen
     * goes. the tap still counts then, if the page is back in a moment
     */
    fun interrupted(now: Long = SystemClock.elapsedRealtime()): Boolean {
        if (starts == 0 || starts >= MOST_STARTS || now - began > SETTLES_IN_MS) return false
        until = now + BACK_WITHIN_MS
        _state.value = State.READY
        return true
    }

    fun drop() {
        _state.value = State.NONE
        starts = 0
    }

    private const val REQUEST = 0x4ea2

    private fun key(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(HearSurfaces.PREFS, Context.MODE_PRIVATE)
        prefs.getString(PREF_KEY, null)?.let { return it }
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        val made = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(PREF_KEY, made).apply()
        return made
    }
}
