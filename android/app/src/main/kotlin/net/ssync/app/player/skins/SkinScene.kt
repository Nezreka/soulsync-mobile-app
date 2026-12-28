package net.ssync.app.player.skins

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import net.ssync.player.AudioSpectrumBus
import net.ssync.player.skins.VuNeedle

/** what a stage gets: the song, where it is, and what a finger on it does */
@Stable
internal class SkinScene(
    val look: SkinLook,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val itemType: String,
    val playing: Boolean,
    /** 0 to 1, read while drawing */
    val progress: () -> Float,
    val durationMs: Long,
    /** how loud the song is along its length, 0 to 1. empty: not known */
    val wave: List<Float>,
    /** false for the small pictures in the skin list: nothing moves, nothing can be touched */
    val live: Boolean = true,
    val onSeek: (Float) -> Unit = {},
    val onPlay: (Boolean) -> Unit = {},
    /** a tap on a stage that has nothing of its own to touch */
    val onTap: () -> Unit = {},
    /** false on a tv's page: it plays along, but the remote has its own keys and never stands on it */
    val touch: Boolean = live,
)

/**
 * the time a stage turns by. it runs up when the music starts and down when it
 * stops, like a real motor, then stands still and costs nothing.
 */
@Stable
internal class SkinClock {
    /** seconds of turning so far: read it only while drawing */
    var turned by mutableFloatStateOf(0f)
        private set

    /** 0 stands, 1 runs */
    var pace = 0f
        private set
    val left = VuNeedle()
    val right = VuNeedle()

    /** goes up once a frame, so a needle is drawn again */
    var frame by mutableFloatStateOf(0f)
        private set

    fun step(playing: Boolean, dt: Float) {
        val to = if (playing) 1f else 0f
        pace += (to - pace) * (dt * if (playing) 3.2f else 2.4f).coerceAtMost(1f)
        if (kotlin.math.abs(to - pace) < 0.004f) pace = to
        turned += dt * pace
        val now = AudioSpectrumBus.loudness(playing)
        left.step(VuNeedle.place(now?.first?.toDouble() ?: 0.0), dt.toDouble())
        right.step(VuNeedle.place(now?.second?.toDouble() ?: 0.0), dt.toDouble())
        frame = (frame + 1f) % 10_000f
    }

    val atRest: Boolean get() = pace == 0f && left.at < 0.002 && right.at < 0.002
}

@Composable
internal fun rememberSkinClock(playing: Boolean, still: Boolean): SkinClock {
    val clock = remember { SkinClock() }
    LaunchedEffect(playing, still) {
        // "remove animations" is on: a still picture, as asked
        if (still) return@LaunchedEffect
        var last = 0L
        while (playing || !clock.atRest) {
            withFrameNanos { now ->
                if (last != 0L) clock.step(playing, ((now - last) / 1e9f).coerceIn(0.001f, 0.1f))
                last = now
            }
        }
    }
    return clock
}

/** the place in the song a finger holds, until it lets go. null: no finger */
@Stable
internal class Held {
    var at by mutableStateOf<Float?>(null)
}

/** how far something has turned. its speed changes as a reel fills, so it's added up, not worked out from the time */
internal class Turning(var angle: Float = 0f) {
    private var last = 0f

    fun to(turned: Float, perSecond: Float): Float {
        angle += (turned - last).coerceIn(0f, 0.25f) * perSecond
        last = turned
        return angle
    }
}

/** the little knocks you feel on a deck */
@Stable
internal class Feel(private val on: androidx.compose.ui.hapticfeedback.HapticFeedback) {
    fun grab() = on.performHapticFeedback(HapticFeedbackType.LongPress)
    fun tick() = on.performHapticFeedback(HapticFeedbackType.TextHandleMove)
}

@Composable
internal fun rememberFeel(): Feel {
    val on = LocalHapticFeedback.current
    return remember(on) { Feel(on) }
}

/** the middle of the player. [Skin.stage] says which */
@Composable
internal fun SkinStage(scene: SkinScene, clock: SkinClock, modifier: Modifier = Modifier) {
    when (scene.look.skin.stage) {
        "poster" -> PosterStage(scene, modifier)
        "polaroid" -> PolaroidStage(scene, modifier)
        "vinyl" -> VinylStage(scene, clock, modifier)
        "cassette" -> CassetteStage(scene, clock, modifier)
        "reel" -> ReelStage(scene, clock, modifier)
        "disc" -> DiscStage(scene, clock, modifier)
        "meters" -> MetersStage(scene, clock, modifier)
        "tuner" -> TunerStage(scene, clock, modifier)
        "orbit" -> OrbitStage(scene, clock, modifier)
        "type" -> TypeStage(scene, modifier)
        "globe" -> GlobeStage(scene, clock, modifier)
        "desktop" -> net.ssync.app.player.desktop.DesktopStage(scene, modifier)
        "rack" -> net.ssync.app.player.rack.RackStage(scene, modifier)
        "pocket" -> net.ssync.app.player.pocket.PocketStage(scene, modifier)
        else -> CoverStage(scene, modifier)
    }
}
