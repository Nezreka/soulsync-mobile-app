package net.ssync.app.player

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Screen-local Player display preferences, matching SoulSync web /player's
 * browser-scoped settings (video quality, picture fit, brightness, background
 * trailers, subtitle appearance, and music visual theme).
 */
data class DeviceDisplayPrefs(
    val videoQuality: String = "auto",
    val pictureFit: String = "fit",
    val brightness: Float = 1.0f,
    val backgroundTrailers: Boolean = true,
    // the tv home's hero preview (HeroPreview.kt): off, unmetered (wi-fi only, the default) or always
    val homePreviews: String = net.ssync.player.HeroPreviewRules.SETTING_UNMETERED,
    val subtitleSize: String = "medium",
    val subtitleBox: Boolean = true,
    // what Now Playing shows: the cover or a visualizer, and the visualizer used last (MusicVisual)
    val musicVisual: String = MusicVisual.COVER,
    val lastVisual: String = DesktopVisualizerTheme.BARSCOPE.id,
    // how Now Playing looks, and the skins of your own as the text SkinStore keeps
    val skin: String = net.ssync.player.skins.SkinShelf.DEFAULT.id,
    val ownSkins: String = "",
    // the buttons under the song on a phone (PlayerBar; null is the usual four), and "FLAC · 24-bit" beside the time
    val playerBar: String? = null,
    val soundLine: Boolean = true,
    // sideways the phone is the classic player, in this skin (ClassicShelf: "" is ours)
    val classic: Boolean = false,
    val classicSkin: String = "",
    // the desktop skin's open tab, what its monitor shows and the picture's colours (DesktopPlayer)
    val desktop: String = "",
    // the pocket player: whether the wheel ticks, and the best game of bricks (PocketPlayer)
    val pocket: String = "",
    val crossfadeSeconds: Int = 4,
    // how one song goes into the next (the playback service reads the key: core/player SongMix.kt)
    val autoMix: net.ssync.player.AutoMix = net.ssync.player.AutoMix.OFF,
    // the size songs are streamed in, 0 is the song as it is (the playback service reads the keys: core/player SongSizes.kt)
    val songKbpsWifi: Int = 0,
    val songKbpsMobile: Int = 0,
    val smartAlbumGapless: Boolean = true,
    val prefetchCount: Int = 10,
    // lyrics: hide the translation or romanisation under each line
    val hideLyricTranslation: Boolean = false,
    // the equalizer (the playback service reads these keys: core/player AudioEqualizer.kt)
    // the games touch pad on this phone: its size (s, m, l) and how see-through it is
    val touchPadSize: String = "m",
    val touchPadOpacity: Float = 0.55f,
    // how the touch pad feels: the haptic tick (0 off, 1 light, 2 firm), floating sticks, the dpad's diagonals
    val touchPadHaptics: Int = 1,
    val touchPadFloatingSticks: Boolean = false,
    val touchPadDiagonals: Boolean = true,
    // a game on a phone: "landscape" keeps it sideways, "auto" turns with the phone,
    // "" is this device's default (landscape on a phone, auto on a fold)
    val gameRotation: String = "",
)

object PlayerDevicePrefs {
    private const val PREFS_NAME = "soulsync_player_device_prefs"
    private const val KEY_QUALITY = "video_quality"
    private const val KEY_FIT = "picture_fit"
    private const val KEY_BRIGHTNESS = "brightness"
    private const val KEY_TRAILERS = "background_trailers"
    private const val KEY_HOME_PREVIEWS = "home_previews"
    private const val KEY_SUB_SIZE = "subtitle_size"
    private const val KEY_SUB_BOX = "subtitle_box"
    // the old key was written for everybody, picked or not, and nothing read it
    private const val KEY_OLD_VISUAL = "music_visual"
    private const val KEY_VISUAL = "now_playing_visual"
    private const val KEY_LAST_VISUAL = "now_playing_visual_last"
    private const val KEY_SKIN = "now_playing_skin"
    private const val KEY_OWN_SKINS = "now_playing_own_skins"
    private const val KEY_PLAYER_BAR = "now_playing_buttons"
    private const val KEY_SOUND_LINE = "now_playing_sound_line"
    private const val KEY_CLASSIC = "now_playing_classic"
    private const val KEY_CLASSIC_SKIN = "now_playing_classic_skin"
    private const val KEY_DESKTOP = "now_playing_desktop"
    private const val KEY_POCKET = "now_playing_pocket"
    private const val KEY_CROSSFADE = "crossfade_seconds"
    private const val KEY_AUTOMIX = net.ssync.player.AutoMix.PREF
    private const val KEY_KBPS_WIFI = net.ssync.player.SongSize.PREF_FREE
    private const val KEY_KBPS_MOBILE = net.ssync.player.SongSize.PREF_METERED
    private const val KEY_SMART_GAPLESS = "smart_album_gapless"
    private const val KEY_PREFETCH = "prefetch_count"
    private const val KEY_HIDE_LYRIC_SUB = "hide_lyric_translation"
    private const val KEY_PAD_SIZE = "touch_pad_size"
    private const val KEY_PAD_OPACITY = "touch_pad_opacity"
    private const val KEY_PAD_HAPTICS = "touch_pad_haptics"
    private const val KEY_PAD_FLOATING = "touch_pad_floating_sticks"
    private const val KEY_PAD_DIAGONALS = "touch_pad_diagonals"
    private const val KEY_GAME_ROTATION = "game_rotation"

    val CROSSFADE_OPTIONS: List<Int> = listOf(0, 2, 4, 6, 8, 10, 12)
    val PREFETCH_OPTIONS: List<Int> = listOf(0, 3, 5, 10)

    val QUALITIES: List<Pair<String, Pair<String, String>>> = listOf(
        "auto" to ("Auto" to "Adapts to your connection"),
        "original" to ("Original" to "Direct play whenever possible"),
        "1080p" to ("1080p" to "Full HD · up to 10 Mbps"),
        "720p" to ("720p" to "HD · up to 4 Mbps"),
        "480p" to ("480p" to "Data saver · up to 1.5 Mbps"),
    )

    val FITS: List<Triple<String, String, String>> = listOf(
        Triple("fit", "Fit", "The whole picture, bars where it needs them"),
        Triple("fill", "Fill screen", "No bars, edges cropped to fill"),
        Triple("stretch", "Stretch", "No bars, picture stretched to fit"),
    )

    val BRIGHTNESS_STEPS: List<Float> = listOf(0.15f, 0.30f, 0.45f, 0.60f, 0.80f, 1.0f)

    val SUBTITLE_SIZES: List<Pair<String, String>> = listOf(
        "small" to "Small",
        "medium" to "Medium",
        "large" to "Large",
    )

    private fun signInPrefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Settings, "Sign in automatically", per paired server: the app opens as
     * the last profile used here. off, it opens on "Who's watching?".
     * (the switch used to belong to one profile, [pinSkippedFor]: having set
     * that one counts as on.)
     */
    fun autoSignIn(context: Context, serverKey: String): Boolean = signInPrefs(context).let {
        it.getBoolean("auto_last_$serverKey", it.getString("auto_sign_in_$serverKey", null) != null)
    }

    fun setAutoSignIn(context: Context, serverKey: String, on: Boolean) {
        val edit = signInPrefs(context).edit().putBoolean("auto_last_$serverKey", on)
        if (!on) edit.remove("auto_sign_in_$serverKey")
        edit.apply()
    }

    /** the one profile whose PIN this install doesn't ask for: turned on from inside that profile */
    fun pinSkippedFor(context: Context, serverKey: String): String? =
        signInPrefs(context).getString("auto_sign_in_$serverKey", null)

    fun setPinSkippedFor(context: Context, serverKey: String, profileId: String?) {
        val edit = signInPrefs(context).edit()
        if (profileId == null) edit.remove("auto_sign_in_$serverKey") else edit.putString("auto_sign_in_$serverKey", profileId)
        edit.apply()
    }

    /** the last profile here, when it has no PIN or password: it opens without asking the server first */
    fun openProfile(context: Context, serverKey: String): String? =
        signInPrefs(context).getString("open_profile_$serverKey", null)

    fun setOpenProfile(context: Context, serverKey: String, profileId: String?) {
        val edit = signInPrefs(context).edit()
        if (profileId == null) edit.remove("open_profile_$serverKey") else edit.putString("open_profile_$serverKey", profileId)
        edit.apply()
    }

    private const val KEY_LAYOUT_DEVICE = "layout_device_id"
    private const val KEY_LAYOUT_LEGACY_CHECKED = "layout_legacy_checked"

    /**
     * this install's id for per-screen layouts (Home and every browse page):
     * made once and kept, so a phone and a TV of one profile can each have
     * their own. every Android device used to send the one constant
     * "android-phone", so "this screen only" was really "every Android
     * device of the profile".
     */
    fun layoutDeviceId(context: Context, isTv: Boolean): String {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.getString(KEY_LAYOUT_DEVICE, null)?.takeIf { it.length in 8..64 }?.let { return it }
        val made = (if (isTv) "android-tv-" else "android-phone-") +
            java.util.UUID.randomUUID().toString().replace("-", "").take(12)
        sp.edit().putString(KEY_LAYOUT_DEVICE, made).apply()
        return made
    }

    /** true once per install: time to look for a layout saved under the old shared id */
    fun takeLegacyLayoutCheck(context: Context): Boolean {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (sp.getBoolean(KEY_LAYOUT_LEGACY_CHECKED, false)) return false
        sp.edit().putBoolean(KEY_LAYOUT_LEGACY_CHECKED, true).apply()
        return true
    }

    private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow(DeviceDisplayPrefs())
    val state: StateFlow<DeviceDisplayPrefs> = _state.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        _state.value = DeviceDisplayPrefs(
            videoQuality = sp.getString(KEY_QUALITY, "auto") ?: "auto",
            pictureFit = sp.getString(KEY_FIT, "fit") ?: "fit",
            brightness = sp.getFloat(KEY_BRIGHTNESS, 1.0f).coerceIn(0.15f, 1.0f),
            backgroundTrailers = sp.getBoolean(KEY_TRAILERS, true),
            homePreviews = net.ssync.player.HeroPreviewRules.cleanSetting(sp.getString(KEY_HOME_PREVIEWS, null)),
            subtitleSize = sp.getString(KEY_SUB_SIZE, "medium") ?: "medium",
            subtitleBox = sp.getBoolean(KEY_SUB_BOX, true),
            musicVisual = MusicVisual.read(sp.getString(KEY_VISUAL, null), sp.getString(KEY_OLD_VISUAL, null)),
            lastVisual = sp.getString(KEY_LAST_VISUAL, null) ?: DesktopVisualizerTheme.BARSCOPE.id,
            skin = sp.getString(KEY_SKIN, null) ?: net.ssync.player.skins.SkinShelf.DEFAULT.id,
            ownSkins = sp.getString(KEY_OWN_SKINS, null).orEmpty(),
            playerBar = sp.getString(KEY_PLAYER_BAR, null),
            soundLine = sp.getBoolean(KEY_SOUND_LINE, true),
            classic = sp.getBoolean(KEY_CLASSIC, false),
            classicSkin = sp.getString(KEY_CLASSIC_SKIN, null).orEmpty(),
            desktop = sp.getString(KEY_DESKTOP, null).orEmpty(),
            pocket = sp.getString(KEY_POCKET, null).orEmpty(),
            crossfadeSeconds = sp.getInt(KEY_CROSSFADE, 4).coerceIn(0, 12),
            autoMix = net.ssync.player.AutoMix.read(sp.getString(KEY_AUTOMIX, null)),
            songKbpsWifi = sp.getInt(KEY_KBPS_WIFI, 0),
            songKbpsMobile = sp.getInt(KEY_KBPS_MOBILE, 0),
            smartAlbumGapless = sp.getBoolean(KEY_SMART_GAPLESS, true),
            prefetchCount = sp.getInt(KEY_PREFETCH, 10).coerceIn(0, 10),
            hideLyricTranslation = sp.getBoolean(KEY_HIDE_LYRIC_SUB, false),
            touchPadSize = sp.getString(KEY_PAD_SIZE, "m")?.takeIf { it in listOf("s", "m", "l") } ?: "m",
            touchPadOpacity = sp.getFloat(KEY_PAD_OPACITY, 0.55f).coerceIn(0.15f, 1f),
            touchPadHaptics = sp.getInt(KEY_PAD_HAPTICS, 1).coerceIn(0, 2),
            touchPadFloatingSticks = sp.getBoolean(KEY_PAD_FLOATING, false),
            touchPadDiagonals = sp.getBoolean(KEY_PAD_DIAGONALS, true),
            gameRotation = sp.getString(KEY_GAME_ROTATION, "")?.takeIf { it in listOf("", "auto", "landscape") } ?: "",
        )
    }

    /** a saved touch pad layout (PadCustom json) under its key, or null */
    fun padLayout(key: String): String? = prefs?.getString(key, null)

    /** keep a touch pad layout; null forgets it (back to the planner's) */
    fun setPadLayout(key: String, json: String?) {
        prefs?.edit()?.apply {
            if (json == null) remove(key) else putString(key, json)
            apply()
        }
    }

    fun update(transform: (DeviceDisplayPrefs) -> DeviceDisplayPrefs) {
        val next = transform(_state.value)
        _state.value = next
        prefs?.edit()?.apply {
            putString(KEY_QUALITY, next.videoQuality)
            putString(KEY_FIT, next.pictureFit)
            putFloat(KEY_BRIGHTNESS, next.brightness)
            putBoolean(KEY_TRAILERS, next.backgroundTrailers)
            putString(KEY_HOME_PREVIEWS, next.homePreviews)
            putString(KEY_SUB_SIZE, next.subtitleSize)
            putBoolean(KEY_SUB_BOX, next.subtitleBox)
            putString(KEY_VISUAL, next.musicVisual)
            putString(KEY_LAST_VISUAL, next.lastVisual)
            putString(KEY_SKIN, next.skin)
            putString(KEY_OWN_SKINS, next.ownSkins)
            putString(KEY_PLAYER_BAR, next.playerBar)
            putBoolean(KEY_SOUND_LINE, next.soundLine)
            putBoolean(KEY_CLASSIC, next.classic)
            putString(KEY_CLASSIC_SKIN, next.classicSkin)
            putString(KEY_DESKTOP, next.desktop)
            putString(KEY_POCKET, next.pocket)
            putInt(KEY_CROSSFADE, next.crossfadeSeconds)
            putString(KEY_AUTOMIX, next.autoMix.key)
            putInt(KEY_KBPS_WIFI, next.songKbpsWifi)
            putInt(KEY_KBPS_MOBILE, next.songKbpsMobile)
            putBoolean(KEY_SMART_GAPLESS, next.smartAlbumGapless)
            putInt(KEY_PREFETCH, next.prefetchCount)
            putBoolean(KEY_HIDE_LYRIC_SUB, next.hideLyricTranslation)
            putString(KEY_PAD_SIZE, next.touchPadSize)
            putFloat(KEY_PAD_OPACITY, next.touchPadOpacity)
            putInt(KEY_PAD_HAPTICS, next.touchPadHaptics)
            putBoolean(KEY_PAD_FLOATING, next.touchPadFloatingSticks)
            putBoolean(KEY_PAD_DIAGONALS, next.touchPadDiagonals)
            putString(KEY_GAME_ROTATION, next.gameRotation)
            apply()
        }
    }
}
