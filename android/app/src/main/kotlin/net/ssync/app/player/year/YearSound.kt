package net.ssync.app.player.year

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.PlayerMemory
import net.ssync.player.PlayerApiClient
import net.ssync.player.year.YearSong

/** the year's own songs, softly under its story. a player of its own: the queue stays as it was */
@OptIn(UnstableApi::class)
internal class YearSound(context: Context, private val api: PlayerApiClient, private val scope: CoroutineScope) {
    private val player = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(api.pinnedAuthenticatedClient)))
        .setLoadControl(PlayerMemory.previewLoad())
        // a call, or another app that starts to play, stops it
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .build()
    private var song: YearSong? = null
    private var change: Job? = null
    private var held = false

    /** [next] fades in over what was playing. nothing: silence */
    fun play(next: YearSong?) {
        if (next == song) return
        song = next
        change?.cancel()
        change = scope.launch {
            fade(0f, 350)
            player.stop()
            if (next == null) return@launch
            player.setMediaItem(MediaItem.fromUri(api.streamUrl("track", next.id.toString())), next.startMs)
            player.prepare()
            player.playWhenReady = !held
            fade(LOUD, 1_200)
        }
    }

    /** the page is held, or the app isn't in front */
    fun hold(on: Boolean) {
        held = on
        if (on) player.pause() else if (song != null) player.play()
    }

    fun mute() {
        song = null
        change?.cancel()
        change = scope.launch {
            fade(0f, 200)
            player.stop()
        }
    }

    fun release() {
        change?.cancel()
        player.release()
    }

    private suspend fun fade(to: Float, ms: Int) {
        val from = player.volume
        if (!player.isPlaying && to == 0f) {
            player.volume = 0f
            return
        }
        val steps = ms / 25
        for (i in 1..steps) {
            player.volume = from + (to - from) * i / steps
            delay(25L)
        }
    }

    private companion object { const val LOUD = 0.85f }
}
