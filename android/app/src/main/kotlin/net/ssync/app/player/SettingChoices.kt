package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable

/** a setting's name, what it does now, and its controls under that */
@Composable
internal fun SettingBlock(label: String, help: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(help, color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
        }
        content()
    }
}

/** one of a few, each a pill. they go on in a second line where a phone is too narrow */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> SettingChoices(options: List<Pair<T, String>>, picked: T, enabled: Boolean = true, onPick: (T) -> Unit) {
    FlowRow(
        modifier = Modifier.choiceRow().alpha(if (enabled) 1f else 0.45f),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (value, label) ->
            SettingPill(label, on = value == picked, enabled = enabled, role = Role.RadioButton) { onPick(value) }
        }
    }
}

/** a number with a button on each side of it: a remote can't drag a slider */
@Composable
internal fun SettingSteps(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    show: (Float) -> String,
    name: String,
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
) {
    Row(
        modifier = Modifier.choiceRow().alpha(if (enabled) 1f else 0.45f),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingPill("\u2212", on = false, enabled = enabled, says = "$name down") { onChange((value - step).coerceIn(range)) }
        Text(
            show(value),
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 72.dp),
        )
        SettingPill("+", on = false, enabled = enabled, says = "$name up") { onChange((value + step).coerceIn(range)) }
    }
}

@Composable
private fun SettingPill(label: String, on: Boolean, enabled: Boolean, role: Role = Role.Button, says: String? = null, onClick: () -> Unit) {
    val round = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(round)
            .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (on) SoulSyncColors.Accent.copy(alpha = 0.6f) else SoulSyncColors.Line, round)
            .dpadFocusable(round)
            .semantics {
                if (role == Role.RadioButton) selected = on
                if (says != null) contentDescription = says
            }
            .clickable(enabled = enabled, role = role, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, color = if (on) Color.White else SoulSyncColors.TextSoft, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
