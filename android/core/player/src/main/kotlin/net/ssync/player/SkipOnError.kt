package net.ssync.player

import androidx.media3.common.PlaybackException

/**
 * which playback errors skip to the next song: a song the server refuses or
 * has lost, or one that can't be read, is one bad song, not the end of the
 * queue. a network that's down is not a bad song (skipping would burn the
 * whole queue), and a run of failures stops after [MAX_IN_A_ROW].
 */
object SkipOnError {
    const val MAX_IN_A_ROW = 5

    private val SKIPPABLE = setOf(
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    )

    fun decide(errorCode: Int, hasNext: Boolean, skippedInARow: Int): Boolean =
        hasNext && errorCode in SKIPPABLE && skippedInARow < MAX_IN_A_ROW
}
