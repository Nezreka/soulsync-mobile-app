package net.ssync.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl

/**
 * how far ahead a song is loaded. half a download ends in zeros, and the flac
 * reader took all of them for one piece of sound: the loading was full, there
 * was nothing to play and the player stood there for good. that's a song that
 * can't be read like any other, so it says so and the queue goes on
 */
@OptIn(UnstableApi::class)
internal class SongLoad(private val now: () -> Long = SystemClock::elapsedRealtime) : DefaultLoadControl() {
    private var fullSince: Long? = null

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val goesOn = super.shouldContinueLoading(parameters)
        if (goesOn || !parameters.playWhenReady || parameters.bufferedDurationUs >= NOTHING_US) {
            fullSince = null
            return goesOn
        }
        // a jump in the song empties the loading a moment later, so not at once
        val since = fullSince ?: now().also { fullSince = it }
        if (now() - since < WAIT_MS) return false
        fullSince = null
        throw ParserException.createForMalformedContainer("loaded ${allocator.totalBytesAllocated} bytes with nothing to play in them", null)
    }

    companion object {
        const val NOTHING_US = 500_000L
        const val WAIT_MS = 2_000L
    }
}
