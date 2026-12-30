package net.ssync.app.player

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.HearResult
import net.ssync.player.skins.CoverColors
import net.ssync.player.skins.SkinColor

/** a found song's own colours, eased in */
internal class HearColors(val main: Color, val accent: Color) {
    /** for words and signs on the dark page */
    val lit: Color = Color(SkinColor.readable(main.toArgb(), DARK, 6.0))

    private companion object {
        val DARK = 0xFF101016.toInt()
    }
}

@Composable
internal fun rememberHearColors(cover: CoverColors): HearColors {
    val main by animateColorAsState(Color(cover.main), tween(900), label = "hearMain")
    val accent by animateColorAsState(Color(cover.accent), tween(900), label = "hearAccent")
    return remember(main, accent) { HearColors(main, accent) }
}

/**
 * behind a found song: its cover, out of focus and dimmed, and its colours.
 * before android 12 nothing can be blurred, there it's the colours alone. it
 * runs out at the top and the bottom, so it has no edge on any page
 */
@Composable
internal fun HearBackdrop(colors: HearColors, modifier: Modifier = Modifier, cover: (@Composable (Modifier) -> Unit)?) {
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(0f to Color.Transparent, 0.13f to Color.Black, 0.60f to Color.Black, 1f to Color.Transparent),
                    blendMode = BlendMode.DstIn,
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.maxDimension * 0.62f
            fun light(c: Color, at: Offset, strength: Float) =
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = strength), Color.Transparent), at, r), r, at)
            light(colors.main, Offset(size.width * 0.12f, size.height * 0.16f), 0.62f)
            light(colors.accent, Offset(size.width * 0.96f, size.height * 0.46f), 0.40f)
        }
        if (cover != null && Build.VERSION.SDK_INT >= 31) {
            cover(Modifier.fillMaxSize().graphicsLayer { scaleX = 1.35f; scaleY = 1.35f; alpha = 0.62f }.blur(70.dp))
        }
        Box(Modifier.fillMaxSize().background(Color(0xFF07070A).copy(alpha = 0.42f)))
    }
}

/** one round button under a found song */
internal class HearDeed(val icon: ImageVector, val label: String, val on: Boolean = false, val busy: Boolean = false, val run: () -> Unit)

/** the big button */
internal class HearMain(
    val icon: ImageVector,
    val label: String,
    /** done, or nothing to tap any more */
    val rests: Boolean = false,
    val busy: Boolean = false,
    val run: () -> Unit,
)

/**
 * the song that was found. the same over the lock screen and on the Hear page;
 * what its buttons do is the page's own business.
 */
@Composable
internal fun HearFoundView(
    result: HearResult,
    colors: HearColors,
    main: HearMain,
    second: HearMain? = null,
    deeds: List<HearDeed>,
    note: String?,
    onAgain: () -> Unit,
    /** the words sung right now */
    sung: (@Composable () -> Unit)? = null,
    menu: (@Composable () -> Unit)? = null,
    onArtist: (() -> Unit)? = null,
    onAlbum: (() -> Unit)? = null,
    cover: @Composable (Modifier) -> Unit,
) {
    val still = isReducedMotion(LocalContext.current)
    val side = hearCoverSide(LocalConfiguration.current.screenWidthDp, LocalConfiguration.current.screenHeightDp).dp
    // the cover jumps up out of the button, the words follow
    val pop = remember(result) { Animatable(if (still) 1f else 0f) }
    val words = remember(result) { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(result) { pop.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessLow)) }
    LaunchedEffect(result) { words.animateTo(1f, tween(620, delayMillis = 180, easing = FastOutSlowInEasing)) }
    fun Modifier.follows(place: Int): Modifier = graphicsLayer {
        val p = ((words.value * 1.6f) - place * 0.2f).coerceIn(0f, 1f)
        alpha = p
        translationY = (1 - p) * 26.dp.toPx()
    }
    Column(
        Modifier.fillMaxWidth().widthIn(max = 460.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Burst(result, colors.lit, side, still)
            cover(
                Modifier
                    .size(side)
                    .graphicsLayer {
                        val p = pop.value
                        scaleX = 0.42f + 0.58f * p
                        scaleY = scaleX
                        alpha = (p * 2.2f).coerceIn(0f, 1f)
                    }
                    .shadow(34.dp, COVER, ambientColor = colors.main, spotColor = colors.main)
                    .clip(COVER)
                    .border(1.dp, Color.White.copy(alpha = 0.10f), COVER),
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.follows(0)) {
            HearKnown(result, colors)
            Text(
                result.recording?.title.orEmpty(), color = Color.White, fontSize = 28.sp, lineHeight = 33.sp, fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-0.4).sp, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            Text(
                result.recording?.artist.orEmpty(), color = Color.White.copy(alpha = 0.82f), fontSize = 18.sp, fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = if (onArtist != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onArtist).padding(horizontal = 8.dp, vertical = 2.dp) else Modifier,
            )
            result.recording?.album?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it, color = Color.White.copy(alpha = 0.58f), fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = if (onAlbum != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAlbum).padding(horizontal = 8.dp, vertical = 2.dp) else Modifier,
                )
            }
        }
        if (sung != null) Box(Modifier.follows(1)) { sung() }
        Column(
            Modifier.fillMaxWidth().follows(2),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(Modifier.widthIn(max = 380.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MainButton(main, full = true, Modifier.weight(1f))
                if (second != null) MainButton(second, full = false, Modifier.weight(1f))
            }
            if (deeds.isNotEmpty() || menu != null) Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                deeds.forEach { DeedButton(it, colors) }
                menu?.invoke()
            }
            AnimatedVisibility(note != null, enter = fadeIn()) {
                Text(note.orEmpty(), color = Color.White.copy(alpha = 0.78f), fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
            }
            AgainButton(onAgain)
        }
    }
}

private val COVER = RoundedCornerShape(26.dp)

/** as big as it can be with the big button still on the page, without scrolling */
internal fun hearCoverSide(width: Int, height: Int): Int = minOf(height - 470, width * 72 / 100, 296).coerceAtLeast(148)

/** where the answer is from, as a small sign over the title */
@Composable
private fun HearKnown(result: HearResult, colors: HearColors) {
    val sure = !result.isLikely
    val tint = if (sure) colors.lit else LIKELY
    Row(
        Modifier.clip(CircleShape).background(tint.copy(alpha = 0.20f)).border(1.dp, tint.copy(alpha = 0.42f), CircleShape).padding(horizontal = 11.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        // the colour says it's this cover's, the words are there to be read
        val ink = lerp(tint, Color.White, 0.55f)
        if (sure && result.inLibrary) Icon(Icons.Default.Check, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
        Text(if (sure) result.provenance() else "Likely", color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

internal val LIKELY = Color(0xFFF5C15C)

/** rings that run out once, the moment it's found */
@Composable
private fun Burst(result: HearResult, color: Color, side: Dp, still: Boolean) {
    if (still) return
    val run = remember(result) { Animatable(0f) }
    LaunchedEffect(result) { run.animateTo(1f, tween(1_100, easing = FastOutSlowInEasing)) }
    Canvas(Modifier.size(side)) {
        for (i in 0..1) {
            val p = ((run.value - i * 0.16f) / 0.84f).coerceIn(0f, 1f)
            if (p > 0f && p < 1f) drawCircle(color.copy(alpha = 0.55f * (1 - p)), size.width * (0.42f + 0.62f * p), style = Stroke((5 - 4 * p).dp.toPx()))
        }
    }
}

@Composable
internal fun MainButton(it: HearMain, full: Boolean, modifier: Modifier) {
    val solid = full && !it.rests
    val ink = if (solid) Color(0xFF0B0B0F) else Color.White
    Row(
        modifier
            .dpadFocusable(CircleShape)
            .clip(CircleShape)
            .background(if (solid) Color.White else Color.White.copy(alpha = 0.12f))
            .then(if (solid) Modifier else Modifier.border(BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), CircleShape))
            .clickable(enabled = !it.rests && !it.busy, role = Role.Button, onClick = it.run)
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (it.busy) CircularProgressIndicator(Modifier.size(20.dp), color = ink, strokeWidth = 2.dp)
        else Icon(it.icon, contentDescription = null, tint = ink, modifier = Modifier.size(22.dp))
        Text(it.label, color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DeedButton(it: HearDeed, colors: HearColors) {
    // a heart that was just given jumps
    val jump = remember { Animatable(1f) }
    LaunchedEffect(it.on) {
        if (!it.on) return@LaunchedEffect
        jump.snapTo(0.7f)
        jump.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = Spring.StiffnessMedium))
    }
    Column(
        Modifier
            .widthIn(min = 72.dp)
            .dpadFocusable(RoundedCornerShape(16.dp))
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = !it.busy, role = Role.Button, onClick = it.run)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(if (it.on) colors.lit.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.09f)),
            contentAlignment = Alignment.Center,
        ) {
            if (it.busy) CircularProgressIndicator(Modifier.size(20.dp), color = colors.lit, strokeWidth = 2.dp)
            else Icon(
                it.icon, contentDescription = null, tint = if (it.on) colors.lit else Color.White,
                modifier = Modifier.size(24.dp).graphicsLayer { scaleX = jump.value; scaleY = jump.value },
            )
        }
        Text(it.label, color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun AgainButton(onAgain: () -> Unit) = Row(
    Modifier
        .dpadFocusable(CircleShape)
        .clip(CircleShape)
        .clickable(role = Role.Button, onClick = onAgain)
        .heightIn(min = 48.dp)
        .padding(horizontal = 18.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Icon(Icons.Default.Mic, contentDescription = null, tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(18.dp))
    Text("Listen again", color = Color.White.copy(alpha = 0.86f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
}

/** the heart, when this server has one for it */
internal fun HearKeeping.heart(): HearDeed? = liked?.let { on ->
    HearDeed(
        if (on) Icons.Default.Favorite else Icons.Default.FavoriteBorder, if (on) "Liked" else "Like",
        on = on, busy = doing == HearKeeping.Doing.LIKE, run = ::like,
    )
}

/** the wish as the big button, for a song that isn't here */
internal fun HearKeeping.wishButton(): HearMain? = wanted?.let { on ->
    HearMain(
        if (on) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, if (on) "On your wishlist" else "Add to wishlist",
        rests = on, busy = doing == HearKeeping.Doing.WISH, run = ::wish,
    )
}

/** words in the middle of the page, under the button */
@Composable
internal fun HearWords(title: String, text: String?, modifier: Modifier = Modifier) = Column(
    modifier.widthIn(max = 420.dp).padding(horizontal = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text(title, color = Color.White, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, textAlign = TextAlign.Center)
    if (text != null) Text(text, color = SoulSyncColors.TextSoft, fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
}
