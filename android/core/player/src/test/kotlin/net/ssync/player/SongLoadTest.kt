package net.ssync.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.Timeline
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** half a download, zeros to the end, froze the player at the spot where the music stops */
@OptIn(UnstableApi::class)
class SongLoadTest {
    private var now = 5_000L

    // the library's own log line wants an android to write it
    private val load = SongLoad { now }.also { Log.setLogLevel(Log.LOG_LEVEL_OFF); it.onPrepared(PlayerId.UNSET) }

    private fun asks(aheadMs: Long, plays: Boolean = true) = load.shouldContinueLoading(
        LoadControl.Parameters(PlayerId.UNSET, Timeline.EMPTY, MediaPeriodId(Any()), 149_631_000L, aheadMs * 1000, 1f, plays, false, C.TIME_UNSET),
    )

    /** more than a song may hold at once */
    private fun fill() = List(250) { load.allocator.allocate() }

    @Test
    fun fullOfNothingIsASongThatCantBeRead() {
        assertTrue(asks(0))
        fill()
        assertFalse(asks(0))
        now += 1_900
        assertFalse(asks(0))
        now += 200
        val said = assertThrows(ParserException::class.java) { asks(0) }
        // the kind of error the queue already steps over
        assertTrue(said.contentIsMalformed)
        assertTrue(SkipOnError.decide(androidx.media3.common.PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED, hasNext = true, skippedInARow = 0))
    }

    @Test
    fun aFullOneWithMusicInItAPausedOneAndAJumpAreFine() {
        val held = fill()
        for (step in 1..10) {
            assertFalse(asks(12_000))
            now += 1_000
        }
        for (step in 1..10) {
            assertFalse(asks(0, plays = false))
            now += 1_000
        }
        // jumped: what was loaded goes a moment later
        assertFalse(asks(0))
        now += 1_000
        held.forEach { load.allocator.release(it) }
        assertTrue(asks(0))
        now += 5_000
        fill()
        assertFalse(asks(0))
    }

    @Test
    fun theMusicPlayerLoadsThatWay() {
        val service = File("src/main/kotlin/net/ssync/player/SoulSyncPlaybackService.kt").readText()
        assertTrue(service.substringAfter("val player = ExoPlayer.Builder(").substringBefore(".build()").contains(".setLoadControl(SongLoad())"))
    }
}
