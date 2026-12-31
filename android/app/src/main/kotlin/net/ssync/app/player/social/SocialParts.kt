package net.ssync.app.player.social

import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.ssync.app.player.isReducedMotion
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.social.Person
import net.ssync.player.social.Presence

/** the time, again every [every] ms: what somebody plays gets old while you look */
@Composable
internal fun rememberNow(every: Long = 15_000): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(every) {
        while (true) {
            delay(every)
            now = System.currentTimeMillis()
        }
    }
    return now
}

/** the pictures people come with, read once */
private object Faces {
    private const val HEAD = "data:image/webp;base64,"
    private val seen = LruCache<String, ImageBitmap>(80)

    fun at(url: String): ImageBitmap? = seen[url]

    fun read(url: String): ImageBitmap? = at(url) ?: runCatching {
        if (!url.startsWith(HEAD)) return null
        val bytes = Base64.decode(url.substring(HEAD.length), Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()?.also { seen.put(url, it) }
    }.getOrNull()
}

internal val GREY = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

internal fun colourOf(hex: String): Color? = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull()

/** somebody's picture, or the first letter of their name on their colour */
@Composable
internal fun Face(person: Person, size: Dp, modifier: Modifier = Modifier, grey: Boolean = false) {
    val url = person.avatar
    val picture by produceState(Faces.at(url), url) {
        if (value == null && url.isNotEmpty()) value = withContext(Dispatchers.Default) { Faces.read(url) }
    }
    Box(
        modifier.size(size).clip(CircleShape).background(colourOf(person.color) ?: Color(0xFF3A3F55)),
        contentAlignment = Alignment.Center,
    ) {
        val shown = picture
        if (shown != null) {
            Image(shown, contentDescription = null, contentScale = ContentScale.Crop, colorFilter = if (grey) GREY else null, modifier = Modifier.fillMaxSize())
        } else {
            Text(
                person.displayName.ifBlank { person.handle }.take(1).uppercase(), color = Color.White, fontSize = (size.value * 0.42f).sp,
                lineHeight = (size.value * 0.5f).sp, fontWeight = FontWeight.Bold, maxLines = 1,
            )
        }
    }
}

/** their picture in a ring of their page's colours */
@Composable
internal fun RingedFace(person: Person, size: Dp, dress: ProfileDress, modifier: Modifier = Modifier, gap: Dp = 2.5.dp, behind: Color = SoulSyncColors.BgPrimary) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(dress.accent, dress.accentTo)))
            .padding(2.5.dp)
            .clip(CircleShape)
            .background(behind)
            .padding(gap),
        contentAlignment = Alignment.Center,
    ) { Face(person, size - 5.dp - gap * 2, grey = dress.look.grey) }
}

/** three small bars that go up and down while something plays */
@Composable
internal fun PlayingBars(color: Color, paused: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val still = paused || remember(context) { isReducedMotion(context) }
    val at = if (still) null else rememberInfiniteTransition(label = "bars").animateFloat(
        0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "bars",
    )
    Canvas(modifier.size(12.dp)) {
        val wide = size.width / 4.4f
        for (i in 0..2) {
            val t = at?.value ?: 0f
            val part = if (still) 0.38f else 0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin(Math.PI * (t + i * 0.31f)).toFloat())
            val high = size.height * part
            drawRoundRect(color, Offset(i * wide * 1.7f, size.height - high), Size(wide, high), CornerRadius(wide / 2))
        }
    }
}

/** what they play right now, in a line. nothing once that's old */
@Composable
internal fun PresenceLine(presence: Presence?, now: Long, color: Color, dot: Color, modifier: Modifier = Modifier) {
    val on = presence?.takeIf { it.isOn(now) } ?: return
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        PlayingBars(dot, on.paused)
        Text(
            listOf(on.title, on.artist).filter { it.isNotBlank() }.joinToString(" · "), color = color, fontSize = 12.5.sp, lineHeight = 17.sp,
            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 0 to 100 already: 0.8 is less than one percent, not eighty */
internal fun matchWords(match: Double): String = "${match.coerceIn(0.0, 100.0).roundToInt()}% match"

@Composable
internal fun MatchBadge(match: Double?, dress: ProfileDress, modifier: Modifier = Modifier) {
    if (match == null || match.isNaN()) return
    Text(
        matchWords(match), color = dress.onAccent, fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = modifier.clip(CircleShape).background(Brush.horizontalGradient(listOf(dress.accent, dress.accentTo))).padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

private val CARD = RoundedCornerShape(18.dp)

/** somebody's card, with a strip of the page it opens. a remote finds [onWrite] on that page instead */
@Composable
internal fun PersonCard(person: Person, now: Long, modifier: Modifier = Modifier, onWrite: (() -> Unit)? = null, onOpen: () -> Unit) {
    val dress = remember(person.template, person.accent) { ProfileDress.of(person.template, person.accent) }
    Column(
        modifier
            .fillMaxWidth()
            .tvArtFocus(CARD)
            .clip(CARD)
            .background(SoulSyncColors.CardRaised)
            .border(1.dp, Color.White.copy(alpha = 0.08f), CARD)
            .clickable(role = Role.Button, onClickLabel = "Open their page", onClick = onOpen),
    ) {
        Box(Modifier.fillMaxWidth().height(58.dp)) {
            Image(
                painterResource(dress.look.small), contentDescription = null, contentScale = ContentScale.Crop,
                alignment = BiasAlignment(dress.look.focusX * 2 - 1, 0f), modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to SoulSyncColors.CardRaised)))
            MatchBadge(person.match, dress, Modifier.align(Alignment.TopEnd).padding(10.dp))
        }
        Row(
            Modifier.padding(horizontal = 14.dp).offset(y = (-16).dp).heightIn(min = 60.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom,
        ) {
            RingedFace(person, 60.dp, dress, behind = SoulSyncColors.CardRaised)
            Column(Modifier.weight(1f).padding(bottom = 2.dp)) {
                Text(person.name, color = Color.White, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("@${person.handle}", color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (onWrite != null && !LocalIsTv.current) Box(
                Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f)).clickable(role = Role.Button, onClickLabel = "Write to them", onClick = onWrite),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = "Message ${person.name}", tint = Color.White, modifier = Modifier.size(20.dp)) }
        }
        Column(Modifier.offset(y = (-8).dp).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (person.bio.isNotBlank()) Text(person.bio, color = SoulSyncColors.TextSoft, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            PresenceLine(person.presence, now, Color.White, SoulSyncColors.AccentLight)
        }
    }
}

/** a filled button on a page in the app's own colours, or a quiet one beside it */
@Composable
internal fun SocialButton(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    main: Boolean = false,
    enabled: Boolean = true,
    /** on somebody's page: its colours */
    dress: ProfileDress? = null,
    onClick: () -> Unit,
) {
    val tv = LocalIsTv.current
    val fill = when {
        !main -> plain((dress?.ink ?: Color.White).copy(alpha = 0.09f))
        dress != null -> Brush.horizontalGradient(listOf(dress.accent, dress.accentTo))
        else -> plain(SoulSyncColors.Accent)
    }
    val words = when {
        !main -> dress?.ink ?: Color.White
        else -> dress?.onAccent ?: SoulSyncColors.OnAccent
    }.let { if (enabled) it else it.copy(alpha = 0.45f) }
    Row(
        modifier
            .dpadFocusable(CircleShape, onLightSurface = dress?.light == true)
            .clip(CircleShape)
            .background(fill)
            .then(if (main) Modifier else Modifier.border(1.dp, (dress?.ink ?: Color.White).copy(alpha = 0.16f), CircleShape))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = if (tv) 38.dp else 42.dp)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = words, modifier = Modifier.size(18.dp))
        Text(label, color = words, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun plain(c: Color): Brush = Brush.linearGradient(listOf(c, c))

/** nothing here yet, and what would put something here */
@Composable
internal fun SocialNote(title: String, text: String, modifier: Modifier = Modifier, below: (@Composable () -> Unit)? = null) = Column(
    modifier.fillMaxWidth().clip(CARD).background(Color.White.copy(alpha = 0.05f)).padding(horizontal = 18.dp, vertical = 18.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Text(title, color = Color.White, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
    Text(text, color = SoulSyncColors.TextSoft, fontSize = 14.sp, lineHeight = 20.sp)
    if (below != null) Box(Modifier.padding(top = 8.dp)) { below() }
}
