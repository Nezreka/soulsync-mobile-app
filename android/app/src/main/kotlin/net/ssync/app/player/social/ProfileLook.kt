package net.ssync.app.player.social

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.ssync.app.R

/**
 * what a profile page can wear. the page is the same for everybody, a look only
 * dresses it: a banner, colours, the cards' edges, a heading font. the same six
 * as on the web (soulsync webui player/social/-looks.ts). what travels is a
 * name: one nobody here knows is Midnight.
 */
internal enum class ProfileLook(
    val id: String,
    val title: String,
    val about: String,
    @DrawableRes val banner: Int,
    @DrawableRes val small: Int,
    val light: Boolean,
    val page: Color,
    /** null: the page shows through (paper) */
    val card: Color?,
    val ink: Color,
    val bannerInk: Color,
    /** laid under the words on the banner */
    val scrim: Color,
    val accent: Color,
    val accentTo: Color = accent,
    /** how strong a hairline is, of the ink */
    val line: Float,
    val corner: Dp,
    /** what of the banner stays in view on a narrow screen */
    val focusX: Float,
) {
    MIDNIGHT(
        "midnight", "Midnight", "City lights, deep green", R.drawable.look_midnight, R.drawable.look_midnight_small, light = false,
        page = Color(6, 13, 11), card = Color(13, 24, 20), ink = Color(240, 248, 244), bannerInk = Color(246, 252, 249), scrim = Color(6, 13, 11),
        accent = Color(30, 215, 96), line = 0.10f, corner = 18.dp, focusX = 0.66f,
    ),
    SUNSET_VINYL(
        "sunset_vinyl", "Sunset Vinyl", "A record shop at golden hour", R.drawable.look_sunset_vinyl, R.drawable.look_sunset_vinyl_small, light = true,
        page = Color(248, 236, 214), card = Color(255, 249, 237), ink = Color(58, 27, 12), bannerInk = Color(255, 242, 219), scrim = Color(58, 20, 4),
        accent = Color(190, 62, 12), accentTo = Color(196, 78, 10), line = 0.16f, corner = 24.dp, focusX = 0.70f,
    ),
    CLEAN_LIGHT(
        "clean_light", "Clean Light", "White and soft grey", R.drawable.look_clean_light, R.drawable.look_clean_light_small, light = true,
        page = Color(243, 244, 247), card = Color.White, ink = Color(22, 26, 34), bannerInk = Color(22, 26, 34), scrim = Color(243, 244, 247),
        accent = Color(58, 88, 132), line = 0.10f, corner = 18.dp, focusX = 0.72f,
    ),
    NEON_NIGHTS(
        "neon_nights", "Neon Nights", "Purple and cyan, glowing", R.drawable.look_neon_nights, R.drawable.look_neon_nights_small, light = false,
        page = Color(9, 6, 24), card = Color(22, 16, 50), ink = Color(244, 240, 255), bannerInk = Color(250, 247, 255), scrim = Color(9, 6, 24),
        accent = Color(184, 112, 255), accentTo = Color(48, 212, 240), line = 0.16f, corner = 14.dp, focusX = 0.69f,
    ),
    PAPER(
        "paper", "Paper", "Cream, serif, hairlines", R.drawable.look_paper, R.drawable.look_paper_small, light = true,
        page = Color(247, 241, 227), card = null, ink = Color(44, 34, 24), bannerInk = Color(44, 34, 24), scrim = Color(247, 241, 227),
        accent = Color(122, 70, 38), line = 0.26f, corner = 0.dp, focusX = 0.64f,
    ),
    MONO(
        "mono", "Mono", "Black and white, nothing else", R.drawable.look_mono, R.drawable.look_mono_small, light = false,
        page = Color.Black, card = Color(10, 10, 10), ink = Color.White, bannerInk = Color.White, scrim = Color.Black,
        accent = Color.White, line = 0.24f, corner = 4.dp, focusX = 0.66f,
    ),
    ;

    /** covers and faces too: nothing on this page has a colour */
    val grey: Boolean get() = this == MONO

    val head: FontFamily
        get() = when (this) {
            SUNSET_VINYL -> ProfileFonts.retro
            PAPER -> ProfileFonts.editorial
            else -> FontFamily.Default
        }
    val headWeight: FontWeight
        get() = when (this) {
            SUNSET_VINYL -> FontWeight.Normal
            PAPER -> FontWeight.Medium
            else -> FontWeight.ExtraBold
        }

    companion object {
        fun of(id: String?): ProfileLook = entries.firstOrNull { it.id == id } ?: MIDNIGHT
    }
}

/** made once, and only for a page that wears one */
private object ProfileFonts {
    val retro by lazy { FontFamily(Font(R.font.look_retro, FontWeight.Normal)) }
    val editorial by lazy { FontFamily(Font(R.font.look_editorial, FontWeight.Medium)) }
}

/** an accent, and the shade of it that can be read on a light page. white on white is nothing: there it's ink */
internal enum class ProfileAccent(val dark: Color, val light: Color) {
    GREEN(Color(30, 215, 96), Color(16, 122, 52)),
    PURPLE(Color(176, 124, 255), Color(112, 48, 200)),
    BLUE(Color(92, 156, 255), Color(28, 84, 200)),
    CYAN(Color(56, 206, 236), Color(8, 108, 132)),
    ORANGE(Color(255, 146, 48), Color(172, 72, 4)),
    PINK(Color(255, 122, 182), Color(186, 28, 104)),
    RED(Color(255, 104, 96), Color(186, 28, 28)),
    YELLOW(Color(245, 200, 60), Color(128, 88, 0)),
    WHITE(Color.White, Color(32, 36, 44)),
    ;

    /** what travels */
    val id: String get() = name.lowercase()

    fun title(onLight: Boolean): String = if (this == WHITE && onLight) "Black" else name.lowercase().replaceFirstChar { it.uppercase() }
}

/** a page's colours, look and accent together */
@Immutable
internal class ProfileDress(val look: ProfileLook, val accent: Color, val accentTo: Color, private val overBanner: Boolean = false) {
    val ink: Color = if (overBanner) look.bannerInk else look.ink

    /** what's behind the ink is light */
    val light: Boolean = if (overBanner) look.scrim.luminance() > 0.5f else look.light

    /** the same, for what stands on the picture: the record shop is dark on a light page */
    val banner: ProfileDress get() = if (overBanner) this else ProfileDress(look, accent, accentTo, overBanner = true)
    val soft: Color = look.ink.copy(alpha = if (look.light) 0.78f else 0.74f)
    val faint: Color = look.ink.copy(alpha = if (look.light) 0.68f else 0.60f)
    val line: Color = look.ink.copy(alpha = look.line)
    val card: Color = look.card ?: Color.Transparent

    /** the dot beside what they play, on the banner */
    val live: Color = if (contrast(accent, look.scrim) >= 3f) accent else look.bannerInk

    /** the words on an accent button: whichever of the two reads better on both ends */
    val onAccent: Color = listOf(NIGHT, Color.White).maxBy { minOf(contrast(it, accent), contrast(it, accentTo)) }

    companion object {
        private val NIGHT = Color(8, 10, 14)

        fun of(template: String?, accent: String?): ProfileDress {
            val look = ProfileLook.of(template)
            // mono has no colour, whatever was picked
            val picked = if (look == ProfileLook.MONO) null else ProfileAccent.entries.firstOrNull { it.name.equals(accent, ignoreCase = true) }
            val own = picked?.let { if (look.light) it.light else it.dark }
            return ProfileDress(look, own ?: look.accent, own ?: look.accentTo)
        }

        /** how far apart two colours are, the way WCAG counts */
        fun contrast(a: Color, b: Color): Float {
            val (x, y) = a.luminance() to b.luminance()
            return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
        }
    }
}

/** the page we're on. none: the app's own colours */
internal val LocalDress = staticCompositionLocalOf { ProfileDress.of(null, null) }
