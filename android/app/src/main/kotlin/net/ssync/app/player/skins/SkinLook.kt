package net.ssync.app.player.skins

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.graphics.drawable.toBitmap
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ssync.app.player.LocalSoulSyncImageLoader
import net.ssync.player.skins.CoverColors
import net.ssync.player.skins.Skin
import net.ssync.player.skins.SkinColor

/** under white words on a light skin */
internal val DARK_CARD = Color(0xFF12141B)

/** the colour of what's on in a list: the skin's on the phone player, the app's own anywhere else */
internal val LocalLit = androidx.compose.runtime.staticCompositionLocalOf<Color?> { null }

/** a skin with the song's own colours filled in: what the screens draw with */
@Immutable
internal class SkinLook(val skin: Skin, private val cover: CoverColors) {
    private fun read(text: String) = SkinColor.read(text, cover)

    /** the background's colours, first to last */
    val back: List<Color> = skin.back.colors.map { Color(read(it)) }

    /** about what the title and the buttons sit on */
    private val groundArgb: Int = skin.back.colors.map(::read).let { c ->
        when (skin.back.kind) {
            "fade" -> SkinColor.mix(c.first(), c.last(), 0.7)
            "glow" -> SkinColor.mix(c.first(), c.getOrElse(1) { c.first() }, 0.25)
            else -> c.first()
        } or SkinColor.BLACK
    }
    val ground = Color(groundArgb)
    private val inkArgb = SkinColor.readable(read(skin.ink), groundArgb, 7.0)
    val ink = Color(inkArgb)
    val soft = ink.copy(alpha = 0.72f)
    val faint = ink.copy(alpha = 0.24f)
    val hair = ink.copy(alpha = 0.10f)
    val accent = Color(SkinColor.readable(read(skin.accent), groundArgb, 3.0))
    /** for a button that's on: never dimmer than the ones that are off */
    val bright = Color(SkinColor.readable(read(skin.accent), groundArgb, 6.0))

    /** on a button filled with the ink */
    val onInk = Color(SkinColor.readable(groundArgb, inkArgb))
    val light: Boolean = SkinColor.contrast(groundArgb, SkinColor.BLACK) > 10

    /** the same song's colours in another skin */
    fun of(other: Skin) = SkinLook(other, cover)

    /** what's lit on the lyrics and the queue: those lie on [DARK_CARD] when the skin is light */
    val lit: Color = if (!light) bright else Color(SkinColor.readable(read(skin.accent), DARK_CARD.toArgb(), 6.0))

    fun part(name: String, otherwise: String): Color = Color(read(skin.parts[name] ?: otherwise))

    /** words on one of the parts */
    fun on(ground: Color, ink: Color): Color = Color(SkinColor.readable(ink.toArgb(), ground.toArgb()))

    val font: FontFamily = family(skin.font)
    val weight: FontWeight = when (skin.font) {
        "hand", "script", "mono" -> FontWeight.Bold
        else -> FontWeight.ExtraBold
    }

    companion object {
        /** the phone's own fonts: nothing to load, and other alphabets work */
        fun family(name: String): FontFamily = when (name) {
            "condensed" -> system("sans-serif-condensed")
            "serif" -> FontFamily.Serif
            "mono" -> FontFamily.Monospace
            "hand" -> system("casual")
            "script" -> system("cursive")
            else -> FontFamily.SansSerif
        }

        private fun system(name: String) = FontFamily(android.graphics.Typeface.create(name, android.graphics.Typeface.NORMAL))
    }
}

/** the look for the song playing. the colours ease over when the cover changes */
@Composable
internal fun rememberSkinLook(skin: Skin, artworkUrl: String?): SkinLook {
    val cover = rememberCoverColors(artworkUrl)
    val main by animateColorAsState(Color(cover.main), tween(700), label = "skinMain")
    val accent by animateColorAsState(Color(cover.accent), tween(700), label = "skinAccent")
    return remember(skin, main, accent) { SkinLook(skin, CoverColors(main.toArgb(), accent.toArgb())) }
}

@Composable
internal fun rememberCoverColors(url: String?): CoverColors {
    val loader = LocalSoulSyncImageLoader.current
    val context = LocalContext.current
    var colors by remember { mutableStateOf(url?.let(Seen::get) ?: CoverColors.OURS) }
    LaunchedEffect(url, loader) {
        colors = url?.let { Seen[it] ?: readCover(context, loader, it)?.also { c -> Seen[url] = c } } ?: CoverColors.OURS
    }
    return colors
}

private object Seen {
    private val kept = object : LinkedHashMap<String, CoverColors>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CoverColors>?) = size > 60
    }

    @Synchronized operator fun get(url: String): CoverColors? = kept[url]

    @Synchronized operator fun set(url: String, colors: CoverColors) {
        kept[url] = colors
    }
}

private suspend fun readCover(context: android.content.Context, loader: ImageLoader, url: String): CoverColors? {
    val request = ImageRequest.Builder(context).data(url).size(CoverColors.SIDE).allowHardware(false).build()
    val drawable = (loader.execute(request) as? SuccessResult)?.drawable ?: return null
    return withContext(Dispatchers.Default) {
        val n = CoverColors.SIDE
        val small: Bitmap = drawable.toBitmap(n, n, Bitmap.Config.ARGB_8888)
        CoverColors.of(IntArray(n * n).also { small.getPixels(it, 0, n, 0, 0, n, n) })
    }
}
