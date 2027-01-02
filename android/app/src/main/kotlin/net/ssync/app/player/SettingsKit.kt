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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable

/** what the settings are made of. a tv keeps its cards and pills; a phone gets them a size up, without the small grey print */

/** the print under things */
internal val smallPrint: TextUnit @Composable get() = if (LocalIsTv.current) 12.sp else 14.sp
internal val softInk: Color @Composable get() = if (LocalIsTv.current) SoulSyncColors.TextSecondary else SoulSyncColors.TextSoft

/** a grey that's neither light nor dark to a focused row, which leaves it out: its white shows through */
private val NEITHER = Color(0xFF424242)

/** a setting's name, and what it does now */
@Composable
internal fun SettingWords(label: String, help: String? = null, modifier: Modifier = Modifier) {
    val tv = LocalIsTv.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(if (tv) 2.dp else 4.dp)) {
        Text(label, color = Color.White, fontSize = if (tv) 15.sp else 17.sp, lineHeight = if (tv) 20.sp else 22.sp, fontWeight = FontWeight.SemiBold)
        if (!help.isNullOrBlank()) SmallPrint(help)
    }
}

@Composable
internal fun SmallPrint(words: String, modifier: Modifier = Modifier) =
    Text(words, color = softInk, fontSize = smallPrint, lineHeight = if (LocalIsTv.current) 17.sp else 20.sp, modifier = modifier)

/** which screens a card is about, in words */
internal fun scopeInWords(badge: String): String = when (badge) {
    "ALL SCREENS", "PROFILE" -> "On all your screens"
    "THIS SCREEN", "THIS PHONE", "DEVICE" -> "Only on this device"
    "SERVER-WIDE" -> "For everyone on this server"
    else -> badge.lowercase().replaceFirstChar(Char::uppercase)
}

@Composable
internal fun SettingsCard(icon: ImageVector, title: String, scopeBadge: String, subtitle: String, content: @Composable () -> Unit) {
    if (!LocalIsTv.current) return PhoneSettingsCard(title, listOf(subtitle, scopeInWords(scopeBadge)).filter(String::isNotBlank), content)
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.055f), Color.White.copy(alpha = 0.02f))))
            .border(1.dp, SoulSyncColors.Line, shape),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsTile(icon, 36, 10)
            Column(modifier = Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        text = scopeBadge,
                        color = SoulSyncColors.TextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, SoulSyncColors.Line, CircleShape)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(subtitle, color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
            }
        }
        HorizontalDivider(color = SoulSyncColors.Line)
        content()
    }
}

/** the name over the card, big enough to find while scrolling. [under]: a line each */
@Composable
internal fun PhoneSettingsCard(title: String?, under: List<String> = emptyList(), content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (title != null) Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Color.White, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            under.forEach { SmallPrint(it) }
        }
        Column(Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(alpha = 0.055f))) { content() }
    }
}

@Composable
internal fun SettingsTile(icon: ImageVector, side: Int, round: Int) = Box(
    Modifier.size(side.dp).clip(RoundedCornerShape(round.dp))
        .background(SoulSyncColors.Accent.copy(alpha = 0.14f))
        .border(1.dp, SoulSyncColors.Accent.copy(alpha = 0.3f), RoundedCornerShape(round.dp)),
    contentAlignment = Alignment.Center,
) {
    Icon(icon, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size((side / 2).dp))
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
}

@Composable
internal fun SettingsToggleRow(label: String, help: String, checked: Boolean, enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    // on a tv a focused row is white with everything light drawn dark (TvFocus): on is
    // then a dark track with a hole for the knob, off a dark line. its green came out grey
    val tv = LocalIsTv.current
    var held by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .choiceRow()
            .fillMaxWidth()
            .onFocusChanged { held = tv && it.hasFocus }
            .dpadFocusable(RoundedCornerShape(12.dp)).clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingWords(label, help, Modifier.weight(1f))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = if (held) NEITHER else Color.White,
                checkedTrackColor = if (held) Color.White else SoulSyncColors.Accent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                uncheckedBorderColor = Color.White.copy(alpha = if (held) 0.55f else 0.18f),
            ),
            modifier = Modifier.dpadFocusable(CircleShape),
        )
    }
}

/** a setting that opens something. [value]: what it is now */
@Composable
internal fun SettingDoor(label: String, help: String?, value: String = "", enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .choiceRow()
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .dpadFocusable(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SettingWords(label, help, Modifier.weight(1f))
        if (value.isNotEmpty()) {
            Text(
                value,
                color = SoulSyncColors.AccentLight,
                fontSize = if (LocalIsTv.current) 14.sp else 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 132.dp),
            )
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(22.dp))
    }
}

/**
 * one of some. a tv shows them all as pills ([pills]: apart, or together in a
 * box). on a phone up to three stand side by side; more are a line that opens
 * a list, with [about] each. rows that scrolled sideways hid the rest of them
 */
@Composable
internal fun <T> SettingPick(
    label: String,
    help: String?,
    options: List<Pair<T, String>>,
    picked: T,
    enabled: Boolean = true,
    pills: Boolean = false,
    about: (T) -> String? = { null },
    onPick: (T) -> Unit,
) {
    val tv = LocalIsTv.current
    if (tv || options.size <= 3) {
        SettingBlock(label, help) {
            when {
                !tv -> SettingSides(options, picked, enabled, onPick = onPick)
                pills -> SettingChoices(options, picked, enabled, onPick)
                else -> SegmentedPillRow(options, picked, enabled, onPick)
            }
        }
        return
    }
    var open by remember { mutableStateOf(false) }
    SettingDoor(label, help, options.firstOrNull { it.first == picked }?.second.orEmpty(), enabled) { open = true }
    if (open) PickSheet(label, help, options, picked, about, { open = false }) {
        open = false
        onPick(it)
    }
}

/** two or three, as wide as the row lets them be: a thumb hits them */
@Composable
internal fun <T> SettingSides(options: List<Pair<T, String>>, picked: T, enabled: Boolean = true, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f).clip(shape).background(Color.Black.copy(alpha = 0.3f)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == picked
            Box(
                Modifier.weight(1f).heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.30f) else Color.Transparent)
                    .semantics { selected = on }
                    .clickable(enabled = enabled, role = Role.RadioButton) { onPick(value) }
                    .padding(horizontal = if (options.size > 3) 0.dp else 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (on) Color.White else SoulSyncColors.TextSoft,
                    fontSize = 15.sp,
                    lineHeight = 18.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun <T> PickSheet(title: String, help: String?, options: List<Pair<T, String>>, picked: T, about: (T) -> String?, onDismiss: () -> Unit, onPick: (T) -> Unit) {
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(max = 620.dp).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Text(title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            if (!help.isNullOrBlank()) SmallPrint(help, Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(12.dp))
            options.forEach { (value, label) ->
                val on = value == picked
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.18f) else Color.Transparent)
                        .semantics { selected = on }
                        .clickable(role = Role.RadioButton) { onPick(value) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SettingWords(label, about(value), Modifier.weight(1f))
                    if (on) Icon(Icons.Default.Check, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> SegmentedPillRow(options: List<Pair<T, String>>, selected: T, enabled: Boolean = true, onSelect: (T) -> Unit) {
    val tv = LocalIsTv.current
    // times of the day: five fit beside each other, a sixth or big letters don't
    val oneRow = options.size <= 3 || options.size <= 5 && options.all { it.second.length <= 5 } && LocalDensity.current.fontScale <= 1.3f
    if (!tv && oneRow) return SettingSides(options, selected, enabled, onPick = onSelect)
    FlowRow(
        modifier = Modifier
            .choiceRow()
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.3f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.Transparent)
                    .border(1.dp, if (on) SoulSyncColors.Accent.copy(alpha = 0.55f) else Color.Transparent, RoundedCornerShape(7.dp))
                    .dpadFocusable(RoundedCornerShape(7.dp))
                    .clickable(enabled = enabled) { onSelect(value) }
                    .padding(horizontal = if (tv) 12.dp else 14.dp, vertical = if (tv) 7.dp else 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (on) Color.White else SoulSyncColors.TextSoft,
                    fontSize = smallPrint,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                )
            }
        }
    }
}
