package net.ssync.app.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import net.ssync.player.PlayerVolumes
import net.ssync.player.VolumeRenderers
import okhttp3.OkHttpClient

/**
 * What VideoPlayerOverlay has to know of the file on screen, in one piece: the
 * overlay is at the size where Android stops compiling a function (Part.kt),
 * and every state of its own costs it in each of its actions.
 */
@Stable
class PlayedFile(context: Context, item: ActivePlayable, remote: Boolean) {
    /**
     * the file that plays, once the server said which: its tracks, chapters and
     * markers are asked for then. what it isn't asked about is what was picked
     */
    var copy by mutableStateOf(PlayingCopy(item.itemId, item.part).takeUnless { remote && item.itemType in ASKED })

    /** the file played as it is: this item's own, or the other copy auto picked */
    var directUrl by mutableStateOf(item.streamUrl)

    val volume = VideoVolume(context.applicationContext)

    private companion object {
        val ASKED = setOf("movie", "episode", "youtube", "home")
    }
}

@Composable
internal fun rememberPlayedFile(item: ActivePlayable, remote: Boolean): PlayedFile {
    val context = LocalContext.current
    return remember(item.streamUrl) { PlayedFile(context, item, remote) }
}

/**
 * the overlay's one player, reused from video to video, with decoder fallback:
 * - Prevents Tegra/Shield TV hardware MediaCodec deadlocks & crashes when transitioning
 *   between Guide commercials and shows (never creates a 2nd decoder before releasing the 1st).
 * - Enables software decoder fallback for audio/mpeg (MP2/MP3) Guide tracks when hardware
 *   audio decoders reject mid-stream frames.
 */
internal fun videoPlayer(context: Context, client: OkHttpClient): ExoPlayer {
    val dataSourceFactory = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))
    val renderersFactory = VolumeRenderers(context, PlayerVolumes.video(context)).setEnableDecoderFallback(true)
    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()
    return ExoPlayer.Builder(context, renderersFactory)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .setLoadControl(PlayerMemory.videoLoad())
        .setAudioAttributes(audioAttributes, true)
        .setHandleAudioBecomingNoisy(true)
        .build()
}
