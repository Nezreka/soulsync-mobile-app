package net.ssync.player

import android.content.SharedPreferences
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** how loud a song's file is, as the server measured it (player/loudness in Support/API.md). peaks: 1 is full scale */
@Serializable
data class SongLoudness(
    @SerialName("track_gain") val trackGain: Float? = null,
    @SerialName("track_peak") val trackPeak: Float? = null,
    @SerialName("album_gain") val albumGain: Float? = null,
    @SerialName("album_peak") val albumPeak: Float? = null,
    /** the loudness the gains reach (LUFS) */
    @SerialName("reference_lufs") val reference: Float? = null,
)

/** the profile's own setting, the same one as in the web player */
enum class LevelMode(val key: String, val label: String, val help: String) {
    OFF("off", "Off", "Songs play as loud as they were mastered."),
    TRACK("track", "Track", "Every song plays at the same loudness."),
    ALBUM("album", "Album", "Each album plays at the same loudness, and its quiet and loud songs stay as the artist made them."),
    SMART("smart", "Smart", "By the album while one plays in order, by the song on a shuffle, a playlist or a mix.");

    companion object {
        fun read(key: String?): LevelMode = entries.firstOrNull { it.key == key } ?: OFF
    }
}

data class LevelRules(
    val mode: LevelMode = LevelMode.OFF,
    /** what levelled music plays at (LUFS) */
    val target: Float = -18f,
    /** on top of that (dB) */
    val preamp: Float = 0f,
    val preventClipping: Boolean = true,
) {
    companion object {
        private const val MODE = "loudness_mode"
        private const val TARGET = "loudness_target"
        private const val PREAMP = "loudness_preamp"
        private const val CLIPPING = "loudness_prevent_clipping"

        /** as the app wrote them down for the playback service. an older server has none: off */
        fun read(prefs: SharedPreferences) = LevelRules(
            LevelMode.read(prefs.getString(MODE, null)),
            prefs.getFloat(TARGET, -18f),
            prefs.getFloat(PREAMP, 0f),
            prefs.getBoolean(CLIPPING, true),
        )

        fun write(to: SharedPreferences.Editor, settings: PlayerSettings) {
            to.putString(MODE, settings.loudnessMode ?: LevelMode.OFF.key)
                .putFloat(TARGET, settings.loudnessTarget ?: -18f)
                .putFloat(PREAMP, settings.loudnessPreamp ?: 0f)
                .putBoolean(CLIPPING, settings.loudnessPreventClipping ?: true)
        }

        fun isOne(key: String?) = key == MODE || key == TARGET || key == PREAMP || key == CLIPPING
    }
}

/** the same rules as core/loudness.level_db on the server and loudness.ts in the web player: keep them equal */
object SongLevels {
    /** a song nobody has measured is usually a loud modern master */
    private const val UNKNOWN = -6f
    private const val MOST = 24f

    /** the dB [song] plays at. [inAlbum]: it's part of its album where it stands in the queue */
    fun db(song: SongLoudness?, rules: LevelRules, inAlbum: Boolean): Float {
        if (rules.mode == LevelMode.OFF) return 0f
        val shift = rules.target - (song?.reference ?: -18f)
        val byAlbum = rules.mode == LevelMode.ALBUM || (rules.mode == LevelMode.SMART && inAlbum)
        val album = song?.albumGain?.let { it to song.albumPeak }
        val track = song?.trackGain?.let { it to song.trackPeak }
        val said = if (byAlbum) album ?: track else track ?: album
        var db = if (said != null) said.first + shift + rules.preamp else min(0f, UNKNOWN + shift + rules.preamp)
        // no peak known: never turned up, only down
        if (rules.preventClipping) db = min(db, said?.second?.takeIf { it > 0f }?.let { -20f * log10(it) } ?: 0f)
        return (max(-MOST, min(MOST, db)) * 100f).roundToInt() / 100f
    }

    /** a neighbour is from the same album: it plays as part of it. a shuffle never does */
    fun inAlbum(before: SameAlbum.Song?, now: SameAlbum.Song, after: SameAlbum.Song?, shuffled: Boolean): Boolean =
        !shuffled && ((before != null && SameAlbum.of(before, now)) || (after != null && SameAlbum.of(now, after)))
}
