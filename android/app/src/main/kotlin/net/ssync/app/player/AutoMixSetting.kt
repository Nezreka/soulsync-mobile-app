package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.AutoMix

/** what now playing says about the way into the next song. null: straight on, no fade */
fun mixLabel(prefs: DeviceDisplayPrefs): String? = when {
    prefs.autoMix == AutoMix.DJ -> "DJ mix"
    prefs.autoMix == AutoMix.SMART -> "Smart Fades"
    prefs.crossfadeSeconds > 0 -> "Crossfade ${prefs.crossfadeSeconds}s"
    else -> null
}

private fun whatItDoes(mode: AutoMix) = when (mode) {
    AutoMix.OFF -> "Songs only use the crossfade above."
    AutoMix.SMART -> "Skips the silence and the long quiet endings, then blends for the crossfade time above."
    AutoMix.DJ -> "Your server lays the next song's beats on this one's. It picks its own length, by the beat."
}

/** Settings, "Music & home": the same three modes as the web player's AutoMix */
@Composable
fun AutoMixSetting(mode: AutoMix, onPick: (AutoMix) -> Unit) {
    val round = RoundedCornerShape(999.dp)
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("AutoMix", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                whatItDoes(mode) + if (mode == AutoMix.OFF) "" else " Songs your server hasn't listened to yet crossfade as usual, and albums play straight through.",
                color = SoulSyncColors.TextSecondary,
                fontSize = 12.sp,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AutoMix.entries.forEach { one ->
                val picked = one == mode
                Box(
                    modifier = Modifier
                        .clip(round)
                        .background(if (picked) SoulSyncColors.Accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.04f))
                        .border(1.dp, if (picked) SoulSyncColors.Accent.copy(alpha = 0.6f) else SoulSyncColors.Line, round)
                        .dpadFocusable(round)
                        .semantics { selected = picked }
                        .clickable(role = Role.RadioButton) { onPick(one) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        one.label,
                        color = if (picked) Color.White else SoulSyncColors.TextSoft,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
