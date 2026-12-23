package net.ssync.app.player

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable

/** a pill's colours. the picked one is white on a phone; on a tv only the focus is */
internal data class ChoicePillLook(val fill: Color, val line: Color, val words: Color) {
    companion object {
        fun of(on: Boolean, tv: Boolean): ChoicePillLook = when {
            !on -> ChoicePillLook(Color.White.copy(alpha = 0.07f), Color.White.copy(alpha = 0.14f), SoulSyncColors.TextSoft)
            tv -> ChoicePillLook(SoulSyncColors.Accent.copy(alpha = 0.28f), SoulSyncColors.Accent.copy(alpha = 0.7f), Color.White)
            else -> ChoicePillLook(Color.White, Color.White, Color.Black)
        }
    }
}

/** one of a few to pick from: a filter, a length */
@Composable
internal fun ChoicePill(label: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tv = LocalIsTv.current
    val look = ChoicePillLook.of(on, tv)
    Text(
        text = label,
        color = look.words,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .clip(CircleShape)
            .background(look.fill)
            .border(1.dp, look.line, CircleShape)
            .dpadFocusable(CircleShape, onLightSurface = on && !tv)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** a click on a card with a ring: the ring is the tv's mark, a grey wash over the card isn't wanted there */
@Composable
internal fun Modifier.ringClick(onClick: () -> Unit): Modifier = clickable(
    interactionSource = remember { MutableInteractionSource() },
    indication = if (LocalIsTv.current) null else LocalIndication.current,
    onClick = onClick,
)
