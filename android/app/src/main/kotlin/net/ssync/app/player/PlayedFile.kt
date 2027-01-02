package net.ssync.app.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import net.ssync.player.FilmSound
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

    /** even sound and clear voices, told what this film is */
    val sound = FilmSound.of(context).also { it.newFilm() }

    val converted = ConvertedStream()

    val tracks = FilmTracks(context.applicationContext)

    private companion object {
        val ASKED = setOf("movie", "episode", "youtube", "home")
    }
}

/**
 * a film the server converts while it's watched. it has no length and can't be
 * jumped into, so after a break (a long pause, the wifi, the server starting
 * again) media3 loads it from its beginning, and the film was back at 0:00. here
 * a break is an error, and the converter is asked for the spot it broke off at.
 */
class ConvertedStream {
    private var brokeOffAt: Long? = null

    /** the spot it was last asked for */
    var asked: Long? = null

    /**
     * what a skip counts from. a copied picture begins at the keyframe before the asked spot,
     * up to ten seconds early, so a second skip of ten seconds counted from there went
     * nowhere. until the film has reached the asked spot, that's where it counts from.
     */
    fun skipsFrom(now: Long): Long = asked?.takeIf { it > now && it - now <= KEYFRAME } ?: now

    /** the player stopped at [ms] with [errorCode]: ask again? not twice at the same spot, that's a server that can't */
    fun goesOnAt(ms: Long, errorCode: Int): Boolean {
        val before = brokeOffAt
        if (errorCode !in NETWORK || (before != null && kotlin.math.abs(ms - before) < 2_000L)) return false
        brokeOffAt = ms
        return true
    }

    companion object {
        /** media3's codes for what goes wrong between here and the server */
        private val NETWORK = 2000..2999

        /** keyframes further apart than this are rare */
        private const val KEYFRAME = 15_000L

        /**
         * where the film is, on its own clock: its stream begins at [from], and the
         * player counts on from there. while the next one is [asked] for, the player still
         * shows the old one's time. adding that doubled the spot: two quick skips at 20:00
         * landed at 40:20, and closing it then saved that.
         */
        fun at(from: Long, player: Long, asked: Boolean): Long = if (asked) from else from + player

        /** would loading it again start it over? nothing of it came yet: then the beginning is right */
        fun startsOver(path: String?, loaded: Long): Boolean = loaded > 0L && path.orEmpty().contains("/api/player/transcode/")
    }

    object Errors : DefaultLoadErrorHandlingPolicy() {
        override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val load = loadErrorInfo.loadEventInfo
            return if (startsOver(load.dataSpec.uri.path, load.bytesLoaded)) C.TIME_UNSET else super.getRetryDelayMsFor(loadErrorInfo)
        }
    }
}

@Composable
internal fun rememberPlayedFile(item: ActivePlayable, remote: Boolean): PlayedFile {
    val context = LocalContext.current
    val file = remember(item.streamUrl) { PlayedFile(context, item, remote) }
    LaunchedEffect(file) { snapshotFlow { file.tracks.audio }.collect(file.sound::playsTrack) }
    return file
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
    val renderersFactory = VolumeRenderers(context, PlayerVolumes.video(context), film = FilmSound.of(context)::shape).setEnableDecoderFallback(true)
    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()
    return ExoPlayer.Builder(context, renderersFactory)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory).setLoadErrorHandlingPolicy(ConvertedStream.Errors))
        .setLoadControl(PlayerMemory.videoLoad())
        .setAudioAttributes(audioAttributes, true)
        .setHandleAudioBecomingNoisy(true)
        .build()
}
