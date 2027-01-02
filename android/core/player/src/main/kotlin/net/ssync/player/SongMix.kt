package net.ssync.player

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * AutoMix, as the web player has it (-engine/automix.ts): the songs fade as
 * they always did, the fade starts and ends where the music does, or one goes
 * over into the next on the beat
 */
enum class AutoMix(val key: String, val label: String) {
    OFF("off", "Off"),
    SMART("smart_fades", "Smart Fades"),
    DJ("dj", "Beat mix");

    companion object {
        const val PREF = "automix_mode"
        /** the most seconds two songs overlap: dj mode counts in beats, 8 or 16 */
        const val LONGEST = 12

        fun read(key: String?): AutoMix = entries.firstOrNull { it.key == key } ?: OFF
    }
}

/** the server's word on the sound between two songs (player/music/blend in Support/API.md) */
sealed interface MixAnswer {
    /** it's being made: ask again in a moment */
    data object Making : MixAnswer

    /** nothing goes between these two */
    data class Nothing(val why: String) : MixAnswer

    data class Ready(val times: MixTimes, val url: String) : MixAnswer
}

/** seconds into the piece, but for [outS] in the first song and [inS] in the second */
data class MixTimes(
    /** here it begins in the first song */
    val outS: Double,
    /** only the first song until here, as it is in its file */
    val leadS: Double,
    /** both are heard for this long after that */
    val overS: Double,
    /** only the second from here on, as it is in its file */
    val ownS: Double,
    /** where in the second song it ends */
    val inS: Double,
    val seconds: Double,
    val onBeat: Boolean,
    val beats: Int = 0,
)

/** a piece ready to play at [rate]: two channels, 16 bit */
class SongMix(val times: MixTimes, val rate: Int, val sound: ShortArray) {
    val frames: Int get() = sound.size / 2

    /** from this frame on the second song is the one playing. not before its start: the piece runs back from [MixTimes.inS] */
    val turn: Int = max(((times.leadS + times.overS / 2) * rate).roundToInt(), frames - (times.inS * rate).toInt())
        .coerceIn(0, frames)

    /** one channel of a part, for the ear. frames outside of it are left out */
    fun mono(from: Int, to: Int): FloatArray {
        val a = from.coerceIn(0, frames)
        val b = to.coerceIn(a, frames)
        return FloatArray(b - a) { i -> (sound[(a + i) * 2] + sound[(a + i) * 2 + 1]) / 65536f }
    }
}

/**
 * Between the one who gets the pieces ([SongMixer], on the main thread) and the
 * one who puts them in ([SpliceSink], on the playback thread)
 */
class MixDesk {
    /** what goes between the song that plays and the next */
    @Volatile var ready: SongMix? = null

    /** the one being heard, from the first song's side to the second's */
    @Volatile var playing: SongMix? = null
        internal set

    /** the one whose place went by: it wasn't there in time, or the song isn't the same sound */
    @Volatile var missed: SongMix? = null
        internal set

    /** the rate of the sound that comes out: a piece has to have the same. 0: not known yet */
    @Volatile var rate: Int = 0
        internal set
}
