package net.ssync.app.player.eq

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.app.player.TvAwareTextButton
import net.ssync.pairing.ui.dpadFocusable

@Composable
internal fun Heading(text: String) =
    Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))

/** something to do, next to others */
@Composable
internal fun Pill(label: String, on: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.heightIn(min = 36.dp).clip(CircleShape)
        .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.08f))
        .border(1.dp, if (on) SoulSyncColors.Accent.copy(alpha = 0.8f) else Color.Transparent, CircleShape)
        .dpadFocusable(CircleShape).semantics { if (on) stateDescription = "On" }
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center,
) { Text(label, color = Color.White.copy(alpha = if (on) 1f else 0.86f), fontSize = 13.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis) }

/** on or off, with a line about what that means */
@Composable
internal fun SwitchLine(title: String, line: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).dpadFocusable(RoundedCornerShape(12.dp))
        .toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp, horizontal = if (LocalIsTv.current) 10.dp else 0.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 14.dp)) {
        Text(title, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
        Text(line, color = SoulSyncColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
    }
    Toggle(on)
}

/** the switch itself: the row it's in is what's pressed */
@Composable
internal fun Toggle(on: Boolean) = Switch(
    checked = on, onCheckedChange = null,
    colors = SwitchDefaults.colors(checkedTrackColor = SoulSyncColors.Accent, checkedThumbColor = Color.White, uncheckedTrackColor = Color.White.copy(alpha = 0.12f), uncheckedThumbColor = Color.White.copy(alpha = 0.7f), uncheckedBorderColor = Color.Transparent),
)

/**
 * a band's number: a slider under a finger, left and right on a remote. a press
 * on the number itself lets you type it, for a curve copied from a page
 */
@Composable
internal fun NumberLine(label: String, words: String, at: Float, onSlide: (Float) -> Unit, onDone: () -> Unit, onStep: (Boolean) -> Unit, onType: (String) -> Unit) {
    var typing by remember { mutableStateOf(false) }
    val tv = LocalIsTv.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().then(
            if (!tv) Modifier else Modifier.clip(shape).background(Color.White.copy(alpha = 0.05f))
                .onPreviewKeyEvent { ev -> stepped(ev.nativeKeyEvent.keyCode, ev.type == KeyEventType.KeyDown, onStep, onDone) }
                .dpadFocusable(shape).clickable { typing = true }.padding(horizontal = 12.dp, vertical = 11.dp),
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, modifier = Modifier.width(76.dp))
        if (tv) TvNumber(words) else {
            Slider(
                value = at, onValueChange = onSlide, onValueChangeFinished = onDone, modifier = Modifier.weight(1f).semantics { contentDescription = "$label, $words" },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White.copy(alpha = 0.7f), inactiveTrackColor = Color.White.copy(alpha = 0.14f)),
            )
            Box(
                Modifier.padding(start = 10.dp).width(84.dp).heightIn(min = 36.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f)).clickable(onClickLabel = "Type it") { typing = true },
                contentAlignment = Alignment.Center,
            ) { Text(words, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
    }
    if (typing) AskFor(label, words, number = true, onDismiss = { typing = false }) {
        typing = false
        onType(it)
    }
}

@Composable
private fun RowScope.TvNumber(words: String) {
    Text("\u2039", color = Color.White.copy(alpha = 0.7f), fontSize = 18.sp)
    Text(words, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
    Text("\u203A", color = Color.White.copy(alpha = 0.7f), fontSize = 18.sp)
}

private fun stepped(key: Int, down: Boolean, onStep: (Boolean) -> Unit, onDone: () -> Unit): Boolean {
    val up = when (key) {
        KeyEvent.KEYCODE_DPAD_LEFT -> false
        KeyEvent.KEYCODE_DPAD_RIGHT -> true
        else -> return false
    }
    if (down) onStep(up) else onDone()
    return true
}

/** a word or a number, in a window of its own: a field in the page would take the remote */
@Composable
internal fun AskFor(title: String, now: String, number: Boolean = false, hint: String = "", done: String = "Done", onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(now, TextRange(0, now.length))) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { field.requestFocus() }
    }
    val finish = { if (text.text.isNotBlank()) onDone(text.text.trim()) else onDismiss() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SoulSyncColors.Surface,
        title = { Text(title, color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true, placeholder = { Text(hint, fontSize = 14.sp) },
                // the plain keyboard's numbers have a minus, a number pad's may not
                keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Ascii else KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { finish() }),
                modifier = Modifier.fillMaxWidth().focusRequester(field),
            )
        },
        confirmButton = {
            TvAwareTextButton(onClick = finish, modifier = Modifier.dpadFocusable(CircleShape)) { Text(done, color = SoulSyncColors.AccentLight, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TvAwareTextButton(onClick = onDismiss, modifier = Modifier.dpadFocusable(CircleShape)) { Text("Cancel", color = SoulSyncColors.TextSecondary) }
        },
    )
}

/** a row of its own that opens something */
@Composable
internal fun OpenLine(title: String, line: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(alpha = 0.06f)).dpadFocusable(shape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        androidx.compose.material3.Icon(icon, contentDescription = null, tint = SoulSyncColors.AccentLight)
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            Text(line, color = SoulSyncColors.TextSecondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Text("\u203A", color = SoulSyncColors.TextSecondary, fontSize = 22.sp)
    }
}
