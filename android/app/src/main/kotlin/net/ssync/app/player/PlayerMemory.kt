package net.ssync.app.player

import android.app.ActivityManager
import android.content.Context
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl

/**
 * What the player keeps in memory, sized to what this device gives the app.
 *
 * media3 holds up to about 140 MB of a video ahead of what's playing, in the
 * app's own heap, whatever that heap is: 192 MB on a Shield (512 with the
 * manifest's largeHeap), with the library in it too. A 4K film alone could
 * fill it.
 */
internal object PlayerMemory {
    private const val MB = 1024 * 1024
    /** media3's own for a video with sound: never more than it takes by itself */
    private const val MOST_MB = 137
    private const val LEAST_MB = 24

    /** a video holds at most a quarter of the heap ahead */
    fun videoAheadBytes(maxHeapBytes: Long): Int =
        ((maxHeapBytes / 4L) / MB).coerceIn(LEAST_MB.toLong(), MOST_MB.toLong()).toInt() * MB

    /** a muted clip behind a card: a few seconds is plenty */
    const val PREVIEW_AHEAD_BYTES = 24 * MB
    private const val PREVIEW_AHEAD_MS = 15_000

    fun videoLoad(): LoadControl = DefaultLoadControl.Builder()
        .setTargetBufferBytes(videoAheadBytes(Runtime.getRuntime().maxMemory()))
        .build()

    fun previewLoad(): LoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            PREVIEW_AHEAD_MS,
            PREVIEW_AHEAD_MS,
            DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
            DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
        )
        .setTargetBufferBytes(PREVIEW_AHEAD_BYTES)
        .build()

    /**
     * the pictures' share: 28% of the device's normal app size, as it was. a
     * percent would be of the large heap now, and pictures don't live in the
     * heap: it would only take the memory from the rest of the tv
     */
    fun pictureBytes(memoryClassMb: Int): Int = (memoryClassMb * 0.28 * MB).toInt()

    fun pictureBytes(context: Context): Int =
        pictureBytes((context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.memoryClass ?: 192)
}
