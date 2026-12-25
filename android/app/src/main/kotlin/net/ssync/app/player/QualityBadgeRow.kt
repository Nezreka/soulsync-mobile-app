package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.BadgeTone
import net.ssync.player.PlayQuality
import net.ssync.player.QualityBadge
import net.ssync.player.qualityBadges

// the web player's --gold: hdr reads as hdr on every surface
private val HdrGold = Color(0xFFF5B942)
private val BadgeShadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 3f)

/**
 * the quality badges in the hud's top corner: picture, hdr, atmos, sound,
 * and direct or converted. glass over any picture; they live inside the hud,
 * so they fade with it. its own file: VideoPlayerOverlay's body must stay
 * under ART's compile limit on the shield
 */
@Composable
fun QualityBadgeRow(
    quality: PlayQuality?,
    converting: Boolean,
    rung: String?,
    tv: Boolean,
    modifier: Modifier = Modifier,
) {
    val volume = videoVolumeChip()
    val badges = remember(quality, converting, rung, volume) {
        qualityBadges(quality, converting, rung) + listOfNotNull(volume?.let { QualityBadge(it, BadgeTone.PLAIN) })
    }
    if (badges.isEmpty()) return
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(if (tv) 8.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        badges.forEach { QualityBadgePill(it, tv) }
    }
}

@Composable
private fun QualityBadgePill(badge: QualityBadge, tv: Boolean) {
    val shape = RoundedCornerShape(if (tv) 7.dp else 6.dp)
    val (text, edge, tint) = when (badge.tone) {
        BadgeTone.HDR -> Triple(HdrGold, HdrGold.copy(alpha = 0.55f), Color.Transparent)
        BadgeTone.ATMOS -> Triple(SoulSyncColors.AccentLight, SoulSyncColors.AccentLight.copy(alpha = 0.55f), Color.Transparent)
        BadgeTone.DIRECT -> Triple(Color.White.copy(alpha = 0.68f), Color.White.copy(alpha = 0.16f), Color.Transparent)
        // the tint sits on the same dark glass: it reads over a bright sky too
        BadgeTone.CONVERTED -> Triple(Color.White.copy(alpha = 0.92f), SoulSyncColors.AccentLight.copy(alpha = 0.45f), SoulSyncColors.AccentLight.copy(alpha = 0.20f))
        BadgeTone.PLAIN -> Triple(Color.White.copy(alpha = 0.92f), Color.White.copy(alpha = 0.18f), Color.Transparent)
    }
    Text(
        text = badge.text,
        color = text,
        fontSize = if (tv) 13.sp else 11.sp,
        fontWeight = if (badge.tone == BadgeTone.DIRECT) FontWeight.SemiBold else FontWeight.Bold,
        letterSpacing = 0.4.sp,
        maxLines = 1,
        style = TextStyle(shadow = BadgeShadow),
        modifier = Modifier
            .clip(shape)
            .background(if (badge.tone == BadgeTone.CONVERTED) Color.Black.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.45f))
            .background(tint)
            .border(1.dp, edge, shape)
            .padding(horizontal = if (tv) 10.dp else 8.dp, vertical = if (tv) 4.dp else 3.dp),
    )
}
