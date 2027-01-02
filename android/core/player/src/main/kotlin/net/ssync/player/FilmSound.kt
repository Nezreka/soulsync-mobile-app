package net.ssync.player

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** how hard loud scenes are held down. [from] dB under full scale they begin to be, [up]: what everything goes up by after */
enum class Even(
    val key: String,
    val label: String,
    val from: Double,
    val ratio: Double,
    val attackMs: Double,
    val releaseMs: Double,
    val up: Double,
) {
    OFF("", "Off", 0.0, 1.0, 0.0, 0.0, 0.0),
    ON("on", "On", -34.0, 3.0, 20.0, 400.0, 10.0),
    NIGHT("night", "Night", -40.0, 5.0, 10.0, 500.0, 12.0);

    companion object {
        fun read(key: String?): Even = entries.firstOrNull { it.key == key } ?: OFF
    }
}

/** how loud a film's file is, as the server measured it */
@Serializable
data class FilmLoudness(
    @SerialName("integrated_lufs") val lufs: Float? = null,
    /** dB, 0 is full scale */
    @SerialName("true_peak_db") val peak: Float? = null,
    /** which of the file's audio tracks was measured */
    @SerialName("audio_stream") val track: Int? = null,
)

/** what's behind this device's sound output, as far as it says. only a receiver takes [trueHd] */
data class SoundOut(val trueHd: Boolean = false, val atmos: Boolean = false)

/** how the screen that casts has its films, for the tv. [even] is the server's word for it */
data class CastSound(val even: String, val voices: Boolean, val level: Boolean)

/** what's done to the sound of a film. [level]: dB before the rest */
data class FilmShape(val even: Even = Even.OFF, val voices: Boolean = false, val level: Float = 0f) {
    val any: Boolean get() = even != Even.OFF || voices || level != 0f
}

/**
 * a film's sound for a living room: voices you can follow and explosions that
 * don't wake anybody. the numbers are the server's (core/player/film_sound.py)
 * and the web player's (filmsound.ts): keep them equal.
 */
object FilmRules {
    /** what the rules expect a film to measure (LUFS) */
    const val HOME = -24f
    /** a quiet film is brought up at most this much: past it, it's the mix */
    const val MOST_UP = 10f
    private const val MOST = 24f
    /** films sit this far under music */
    private const val UNDER_MUSIC = 5f

    /** the centre speaker and the others with clearer voices (+2 and -4 dB) */
    const val VOICE = 1.26
    const val REST = 0.63
    /** stereo: how much of the other side each side takes, and two bands */
    const val SHARE = 0.3
    const val SPEECH_HZ = 2200.0
    const val SPEECH_DB = 4.0
    const val SPEECH_Q = 2.0 / 3
    const val DEEP_HZ = 180.0
    const val DEEP_DB = -6.0
    /** the corner where loud begins is soft this far to each side: 20 * log10(sqrt(8)) */
    const val KNEE_DB = 9.03

    /** the dB a film is moved by. evened out it goes to [HOME]; without that to the loudness of the others, when [levels] says so */
    fun level(film: FilmLoudness?, even: Even, levels: Boolean, rules: LevelRules, track: Int): Float {
        val lufs = film?.lufs ?: return 0f
        // another audio track (a dub, a commentary) wasn't measured
        if ((film.track ?: 0) != track) return 0f
        val db = when {
            even != Even.OFF -> min(HOME - lufs, MOST_UP)
            !levels -> return 0f
            else -> min(rules.target - UNDER_MUSIC - lufs + rules.preamp, MOST_UP)
                .let { if (rules.preventClipping) min(it, -(film.peak ?: 0f)) else it }
        }
        return (max(-MOST, min(MOST, db)) * 100f).roundToInt() / 100f
    }

    /** what it does, in a line. [untouched]: the sound goes to the receiver as it is, and there's no other way to have it */
    fun note(even: Even, untouched: Boolean): String = when {
        untouched && even != Even.OFF -> "This sound goes to your receiver as it is, so nothing here can change it."
        even == Even.ON -> "Loud scenes come down, quiet ones come up."
        even == Even.NIGHT -> "Loud scenes are held down hard, for when people sleep."
        else -> "Films as loud and as quiet as they were mixed."
    }

    /** nobody picked it, and it stepped aside */
    const val ASIDE = "This film's sound goes out as it is, for a receiver or Dolby Atmos. Pick On to even it out anyway."
}

/** this device's choices for films, and what follows from them for the one that plays */
class FilmSound(
    private val prefs: SharedPreferences,
    private val volume: PlayerVolume,
    private val output: () -> SoundOut = { SoundOut() },
) {
    private val pickedNow = MutableStateFlow(prefs.contains(EVEN))
    /** somebody chose even sound or its off. until then it's on, but leaves a receiver its Dolby */
    val picked: StateFlow<Boolean> = pickedNow

    private val evenNow = MutableStateFlow(if (pickedNow.value) Even.read(prefs.getString(EVEN, null)) else Even.ON)
    val even: StateFlow<Even> = evenNow

    private val voicesNow = MutableStateFlow(prefs.getBoolean(VOICES, false))
    val voices: StateFlow<Boolean> = voicesNow

    private var film: FilmLoudness? = null
    private var knows = false
    private var track = 0
    private var behind = SoundOut()
    private var atmos = false

    /** the stream comes from the server's converter */
    @Volatile var converted = false
        private set
    /** and that brought the voices up already: it makes stereo of surround, and their speaker is gone */
    private var made = false

    /** what the film's sound goes through, read by the player for every piece of it */
    @Volatile var shape = FilmShape()
        private set

    init {
        look()
    }

    /** how a film is to sound on the tv it's cast to: its server makes it, so only what somebody picked */
    fun forCast(): CastSound = CastSound((if (pickedNow.value) evenNow.value else Even.OFF).key, voicesNow.value, prefs.getBoolean(LEVELS, false))

    fun pickEven(to: Even) {
        pickedNow.value = true
        evenNow.value = to
        prefs.edit().putString(EVEN, to.key).apply()
        look()
    }

    fun pickVoices(on: Boolean) {
        voicesNow.value = on
        prefs.edit().putBoolean(VOICES, on).apply()
        look()
    }

    /** another film. nothing is known of it until the server answers */
    fun newFilm() {
        if (!pickedNow.value) behind = output()
        starts(null, false)
    }

    /** how loud it is, and [knows]: the server's converter can bring voices up itself. [atmos]: its sound is that */
    fun starts(loudness: FilmLoudness?, knows: Boolean, atmos: Boolean = false) {
        film = loudness
        this.knows = knows
        this.atmos = atmos
        converted = false
        made = false
        look()
    }

    /** the file as it is plays from here on */
    fun playsTheFile() {
        converted = false
        made = false
        look()
    }

    /** the converter is asked for a stream: does it bring the voices up? */
    fun askConverter(): Boolean {
        converted = true
        made = knows && voicesNow.value
        look()
        return made
    }

    /** the audio track that plays, by its number in the file */
    fun playsTrack(number: Int) {
        if (track == number) return
        track = number
        look()
    }

    private fun look() {
        val even = evenNow.value
        val level = FilmRules.level(film, even, prefs.getBoolean(LEVELS, false), LevelRules.read(prefs), track)
        shape = FilmShape(even, voicesNow.value && !made, level)
        // a level alone is no reason to take a receiver its Dolby
        volume.shaped((pickedNow.value && even != Even.OFF) || voicesNow.value)
        // nor is this, until somebody picks it. a tv says it takes Dolby too, with only its own speakers
        volume.evenedByItself = !pickedNow.value && !behind.trueHd && !(atmos && behind.atmos)
    }

    companion object {
        private const val EVEN = "film_even"
        private const val VOICES = "film_voices"
        private const val LEVELS = "video_loudness"
        private var one: FilmSound? = null

        @Synchronized
        fun of(context: Context): FilmSound = one ?: FilmSound(
            context.applicationContext.getSharedPreferences(MusicPrefs.FILE, Context.MODE_PRIVATE),
            PlayerVolumes.video(context),
            output = { DeviceCaps.soundOut(context.applicationContext) },
        ).also { one = it }

        /** the profile's "Level video loudness", kept for the player (MusicPrefs) */
        fun write(to: SharedPreferences.Editor, settings: PlayerSettings) {
            to.putBoolean(LEVELS, settings.videoLoudness == true)
        }
    }
}
