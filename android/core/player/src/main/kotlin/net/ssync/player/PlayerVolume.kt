package net.ssync.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** how loud the player is, in percent of a file's own sound: 0 is muted, 150 the most, as on the web */
object VolumeRules {
    const val FULL = 100
    const val MAX = 150
    const val STEP = 5

    /** how long after the last press a stream is opened again for it (only for sound that's sent on as it is) */
    const val SETTLE_MS = 800L

    fun clean(percent: Int): Int = percent.coerceIn(0, MAX)

    /** one press further. a key that's [held] stops at 100, so nobody runs past the original without meaning to */
    fun next(now: Int, up: Boolean, held: Boolean = false): Int {
        val to = clean(if (up) (now / STEP) * STEP + STEP else ((now + STEP - 1) / STEP) * STEP - STEP)
        return when {
            !held -> to
            now == FULL -> FULL
            up && now < FULL -> to.coerceAtMost(FULL)
            !up && now > FULL -> to.coerceAtLeast(FULL)
            else -> to
        }
    }

    /** where a finger lets go of the slider: whole steps, and close to 100 is 100 */
    fun snap(percent: Float): Int {
        if (kotlin.math.abs(percent - FULL) <= 3f) return FULL
        return clean(Math.round(percent / STEP) * STEP)
    }

    fun label(percent: Int): String = if (percent <= 0) "Muted" else "$percent%"

    /** what the player says of it outside the sound window: nothing at 100 */
    fun chip(percent: Int): String? = when (percent) {
        FULL -> null
        0 -> "Muted"
        else -> "Volume $percent%"
    }

    /** the line under the control. [untouched]: sound that goes to the receiver as it is, and nobody can change it here */
    fun note(percent: Int, untouched: Boolean, tv: Boolean): String = when {
        percent == 0 -> if (tv) "Muted. OK brings the sound back." else "Muted. Tap the speaker for the sound."
        untouched && percent != FULL -> "This sound goes to your receiver as it is: set the volume there."
        percent < FULL -> "Quieter than the original." + if (tv) " OK mutes." else ""
        percent > FULL -> "Louder than the original." + if (tv) " OK mutes." else ""
        else -> "100% is the original sound." + if (tv) " OK mutes." else ""
    }
}

/**
 * The volume of one player, video or music. It's kept on this device; a mute
 * isn't: it lasts while things play on by themselves, and what somebody picks
 * next has its sound again.
 */
class PlayerVolume(private val read: () -> Int?, private val write: (Int) -> Unit) {
    private val now = MutableStateFlow(kept())
    /** 0 to 150, what the control shows and what's heard */
    val percent: StateFlow<Int> = now

    /** the volume the sound comes back at */
    @Volatile var kept: Int = now.value
        private set

    private val sent = MutableStateFlow<String?>(null)
    /** what the sound leaves as ("audio/eac3") when a receiver decodes it: nothing here makes it louder or quieter. null: ours */
    val encoded: StateFlow<String?> = sent

    /** what plays can be had from the server with other sound: then Dolby isn't sent on as it is, except at 100 */
    @Volatile var serverHelps = false

    private fun kept(): Int = VolumeRules.clean(read() ?: VolumeRules.FULL).takeIf { it > 0 } ?: VolumeRules.FULL

    private val filmed = MutableStateFlow(false)
    /** more is done to the sound than its volume (FilmSound) */
    val shaped: StateFlow<Boolean> = filmed

    internal fun shaped(on: Boolean) {
        filmed.value = on
    }

    /** a film evened out without anybody asking (FilmSound): Dolby this device can decode isn't sent on then. that
     *  never brings in the server's converter */
    @Volatile var evenedByItself = false
        internal set

    /** nothing here changes the sound: a receiver may have it as it is */
    val asItIs: Boolean get() = made == VolumeRules.FULL && !filmed.value

    /** the volume the sound has to be made for. muted, it's the one it comes back at, so it's there at once */
    val made: Int get() = now.value.takeIf { it > 0 } ?: kept

    fun set(percent: Int) {
        val v = VolumeRules.clean(percent)
        if (v > 0 && v != kept) {
            kept = v
            write(v)
        }
        now.value = v
    }

    fun step(up: Boolean, held: Boolean = false) = set(VolumeRules.next(now.value, up, held))

    fun toggleMute() = set(if (now.value == 0) kept else 0)

    /** somebody closed the player, or picked something else to play: a mute ends here */
    fun newPick() {
        if (now.value == 0) now.value = kept
    }

    /** it's sent on as it is, and there's no other way to have it: the receiver sets its volume */
    val untouched: Boolean get() = sent.value.let { it != null && !serverHelps && !DeviceCaps.decodesSurround(it) }

    internal fun leaves(encoded: String?) {
        sent.value = encoded
    }
}

/** this device's two volumes: a film turned down at night doesn't take the music with it */
object PlayerVolumes {
    /** the same file as the app's other device settings (PlayerDevicePrefs) */
    private const val PREFS = "soulsync_player_device_prefs"
    private var both: Pair<PlayerVolume, PlayerVolume>? = null

    fun video(context: Context): PlayerVolume = of(context).first
    fun music(context: Context): PlayerVolume = of(context).second

    /** somebody picked music to play: with its sound, also after a mute */
    fun newMusic() {
        both?.second?.newPick()
    }

    @Synchronized
    private fun of(context: Context): Pair<PlayerVolume, PlayerVolume> = both ?: run {
        val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        fun one(key: String) = PlayerVolume(
            read = { sp.getInt(key, 0).takeIf { it > 0 } },
            write = { sp.edit().putInt(key, it).apply() },
        )
        (one("volume_video") to one("volume_music")).also { both = it }
    }
}

/**
 * Dolby and DTS go to a receiver as they are, and no volume here reaches them.
 * So at 100 they stay that way, and at any other volume, or with a film's sound
 * evened out, they're decoded: on this device when it can, else the server sends
 * the sound converted.
 */
object VolumeRoute {
    enum class Do {
        Nothing,
        /** the same stream again: the player asks what it can send on, and decodes it this time */
        OpenAgain,
        /** the server's converter, at the same spot */
        FromServer,
        /** back at 100: the file's own sound again */
        Original,
    }

    /**
     * the sound settled. [asItIs]: nothing is to be done to it. [encoded]: it's sent
     * on as it is now. [decodesHere]: this device could decode it.
     * [convertedForVolume]: the server converts it for this sake alone.
     */
    fun after(asItIs: Boolean, encoded: Boolean, decodesHere: Boolean, serverHelps: Boolean, convertedForVolume: Boolean): Do = when {
        asItIs -> if (convertedForVolume) Do.Original else Do.Nothing
        !encoded -> Do.Nothing
        decodesHere -> Do.OpenAgain
        serverHelps -> Do.FromServer
        else -> Do.Nothing
    }
}

/** what a player does for its volume beside turning the sound up and down: only for sound that's sent on as it is */
class VolumeFollower(
    private val player: Player,
    private val volume: PlayerVolume,
    private val convertedForVolume: () -> Boolean = { false },
    private val openAgain: () -> Unit = {
        if (player.playbackState != Player.STATE_IDLE) {
            player.stop()
            player.prepare()
        }
    },
    private val fromServer: () -> Unit = {},
    private val original: () -> Unit = {},
) {
    suspend fun run() = coroutineScope {
        // a mute can't wait for another stream, and a receiver doesn't hear of it: it gets nothing to decode
        launch {
            combine(volume.percent, volume.encoded) { percent, sent -> percent == 0 && sent != null }
                .distinctUntilChanged()
                .collect { silent ->
                    if (silent != (C.TRACK_TYPE_AUDIO in player.trackSelectionParameters.disabledTrackTypes)) {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, silent)
                            .build()
                    }
                }
        }
        combine(volume.percent, volume.shaped, volume.encoded) { _, _, sent -> volume.asItIs to sent }
            .distinctUntilChanged()
            .collectLatest { (asItIs, sent) ->
                delay(VolumeRules.SETTLE_MS)
                when (VolumeRoute.after(asItIs, sent != null, sent != null && DeviceCaps.decodesSurround(sent), volume.serverHelps, convertedForVolume())) {
                    VolumeRoute.Do.Nothing -> Unit
                    VolumeRoute.Do.OpenAgain -> openAgain()
                    VolumeRoute.Do.FromServer -> fromServer()
                    VolumeRoute.Do.Original -> original()
                }
            }
    }
}
