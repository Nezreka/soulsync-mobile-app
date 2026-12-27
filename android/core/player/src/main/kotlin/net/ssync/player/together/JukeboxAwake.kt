package net.ssync.player.together

import android.content.Context
import android.os.PowerManager
import androidx.media3.common.Player

/**
 * a jukebox with nothing on waits for somebody to pick a song. a phone with its
 * screen off falls asleep over that, and nothing would play when they do.
 */
internal class JukeboxAwake(context: Context, private val player: Player) : Player.Listener {
    private val lock = runCatching {
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "soulsync:jukebox").apply { setReferenceCounted(false) }
    }.getOrNull()
    private var waits = false

    override fun onIsPlayingChanged(isPlaying: Boolean) = look()

    fun look() {
        val now = ListeningRooms.jukebox && !player.isPlaying
        if (now == waits) return
        waits = now
        runCatching { if (now) lock?.acquire(WAIT_MS) else lock?.takeIf { it.isHeld }?.release() }
    }

    fun end() {
        runCatching { lock?.takeIf { it.isHeld }?.release() }
    }

    private companion object {
        /** nobody picked anything for this long: the phone may sleep, and the server ends it */
        const val WAIT_MS = 30 * 60_000L
    }
}
