package net.ssync.app.player

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import net.ssync.player.DeviceCaps
import net.ssync.player.FilmSound
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayQuality
import net.ssync.player.PlayableDecision
import net.ssync.player.PlayerVolumes
import net.ssync.player.VolumeFollower

/**
 * the volume of one video. sound this device decodes needs none of this: it's
 * turned up and down where it comes out (core/player VolumeSink). Dolby and DTS
 * go to a receiver as they are, so at another volume than 100, or evened out, the
 * server is asked for them converted, the picture untouched, and at 100 it's the
 * original again. a converted film has its voices brought up there (FilmSound).
 *
 * kept out of VideoPlayerOverlay on purpose, like AutoPlayback.
 */
class VideoVolume(private val context: Context) {
    private val volume = PlayerVolumes.video(context)
    /** the last converted stream was asked for without the Dolby this device's receiver takes */
    private var heldBack = false

    /** what the converter is told of this device; [quality] is what the server said of the file's sound */
    fun askedWith(quality: PlayQuality?): DeviceCaps {
        val all = DeviceCaps.of(context)
        val now = caps(context)
        heldBack = now != all && surround(quality)
        return now
    }

    /** follows the volume while the video plays. [converted]: the converter's stream is on. [open]: at this spot again, true for the file as it is */
    @Composable
    fun Follow(
        player: Player,
        serverHelps: Boolean,
        converted: () -> Boolean,
        plays: suspend () -> MusicApiResult<PlayableDecision>,
        open: State<(Boolean?) -> Unit>,
    ) {
        val isConverted = rememberUpdatedState(converted)
        val ask = rememberUpdatedState(plays)
        LaunchedEffect(this, player, serverHelps) {
            volume.serverHelps = serverHelps
            coroutineScope {
                // a converted stream has its voices from the server: ask for it again. not when
                // the follower below does that anyway, for a receiver
                launch {
                    val film = FilmSound.of(context)
                    film.voices.drop(1).collect {
                        if (film.converted && volume.encoded.value == null && !(heldBack && volume.asItIs)) open.value(null)
                    }
                }
                VolumeFollower(
                    player, volume,
                    convertedForVolume = { heldBack && isConverted.value() },
                    // the converter's stream begins where it was asked to: prepared again it would start there
                    openAgain = {
                        if (isConverted.value()) {
                            open.value(false)
                        } else if (player.playbackState != Player.STATE_IDLE) {
                            player.stop()
                            player.prepare()
                        }
                    },
                    // (the player may have gone there by itself, for a sound it wasn't allowed to send on)
                    fromServer = { if (!(heldBack && isConverted.value())) open.value(false) },
                    original = { original(ask, open) },
                ).run()
            }
        }
        // the player closes: a mute is over, and the next one asks for itself
        DisposableEffect(Unit) {
            onDispose {
                volume.newPick()
                volume.serverHelps = false
            }
        }
    }

    private var asking: Job? = null

    private fun CoroutineScope.original(ask: State<suspend () -> MusicApiResult<PlayableDecision>>, open: State<(Boolean?) -> Unit>) {
        asking?.cancel()
        asking = launch {
            val answer = (ask.value() as? MusicApiResult.Success)?.data
            if (volume.asItIs) open.value(answer != null && !answer.needsTranscode)
        }
    }

    companion object {
        /** what this device plays as it is, with its sound the way it's set now */
        fun caps(context: Context): DeviceCaps {
            val all = DeviceCaps.of(context)
            return if (PlayerVolumes.video(context).asItIs) all else all.decodedOnly()
        }

        private val SURROUND = listOf("AC3", "DOLBY", "DTS", "TRUEHD")

        /** could the volume be why it's converted? a file nobody said anything about counts */
        internal fun surround(quality: PlayQuality?): Boolean {
            if (quality?.atmos == true) return true
            val codec = quality?.audioCodec?.uppercase()?.replace("-", "") ?: return true
            return SURROUND.any { it in codec }
        }
    }
}
