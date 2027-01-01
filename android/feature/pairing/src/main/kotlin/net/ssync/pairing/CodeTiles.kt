package net.ssync.pairing

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv

private const val DASH = 14f

/**
 * how wide one letter of ABC-123 may be so the whole code fits [room] (dp).
 * they had a fixed width: an upright phone showed five of the six
 */
fun codeTileWidth(room: Float, letters: Int, gap: Float, most: Float): Float =
    if (letters == 0) most else ((room - DASH - gap * letters) / letters).coerceIn(0f, most)

/** the short code, a tile a letter. the letters go by the tile, not by the phone's text size */
@Composable
internal fun CodeTiles(code: String, compact: Boolean, tv: Boolean = LocalIsTv.current) = BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    val gap = if (maxWidth < 360.dp) 5f else if (compact) 6f else 8f
    // read from the sofa on a tv
    val most = if (tv) 58f else if (compact) 40f else 50f
    val wide = codeTileWidth(maxWidth.value, code.count { it != '-' }, gap, most)
    val high = wide * 1.28f
    val shape = RoundedCornerShape((wide * 0.28f).dp)
    val letter = with(LocalDensity.current) { (wide * 0.64f).dp.toSp() }
    Row(
        horizontalArrangement = Arrangement.spacedBy(gap.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics { contentDescription = "Code ${code.toList().joinToString(" ")}" },
    ) {
        code.forEach { ch ->
            if (ch == '-') {
                Text("–", color = Color.White.copy(alpha = 0.4f), fontSize = letter, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, textAlign = TextAlign.Center, modifier = Modifier.width(DASH.dp))
            } else {
                Box(
                    Modifier.size(wide.dp, high.dp).clip(shape)
                        .background(SoulSyncColors.Accent.copy(alpha = 0.18f))
                        .border(1.dp, SoulSyncColors.Accent.copy(alpha = 0.55f), shape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(ch.toString(), color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.ExtraBold, fontSize = letter, maxLines = 1)
                }
            }
        }
    }
}
