package net.ssync.app.player.together

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.app.player.PersonAvatar
import net.ssync.app.player.SettingChoices
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.app.player.clickableWhile
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.PlayerApiClient
import net.ssync.player.SocialPerson
import net.ssync.player.SocialProfileRef

@Composable
internal fun Heading(text: String) = Text(
    text,
    color = Color.White,
    fontSize = 15.sp,
    fontWeight = FontWeight.Bold,
    modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
)

/** a question with its answers as pills */
@Composable
internal fun <T> Ask(label: String, options: List<Pair<T, String>>, picked: T, onPick: (T) -> Unit) = Column(Modifier.padding(top = 16.dp)) {
    Text(label, color = SoulSyncColors.TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    SettingChoices(options, picked, onPick = onPick)
}

@Composable
internal fun Face(who: SocialProfileRef, seed: Int, size: Dp, api: PlayerApiClient) =
    PersonAvatar(who.name, who.avatarColor, who.avatarUrl, seed, size, api)

/** somebody to ask along: a face, with a tick once picked */
@Composable
internal fun PickPerson(p: SocialPerson, on: Boolean, api: PlayerApiClient, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .width(76.dp)
            .tvArtFocus(shape)
            .clip(shape)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .semantics { selected = on }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.BottomEnd) {
            Box(Modifier.border(2.5.dp, if (on) SoulSyncColors.AccentLight else Color.Transparent, CircleShape).padding(4.dp)) {
                PersonAvatar(p.name, p.avatarColor, p.avatarUrl, p.id, 48.dp, api)
            }
            if (on) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(20.dp).clip(CircleShape).background(SoulSyncColors.AccentLight).padding(3.dp),
                )
            }
        }
        Text(
            p.name ?: "Someone",
            color = if (on) Color.White else SoulSyncColors.TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
        )
    }
}

/** who's in it, as faces half over each other */
@Composable
internal fun Faces(people: List<SocialProfileRef>, size: Dp, api: PlayerApiClient, most: Int = 4) = Row(verticalAlignment = Alignment.CenterVertically) {
    people.take(most).forEachIndexed { i, p ->
        Box(Modifier.offset(x = -(size / 3) * i).border(1.5.dp, Color(0xFF12141F), CircleShape)) { Face(p, i, size, api) }
    }
    if (people.size > most) Text("+${people.size - most}", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
}

/** a song: its cover, two lines, and what it has on the right */
@Composable
internal fun SongLine(title: String, line: String, art: String?, cover: Dp, modifier: Modifier = Modifier, end: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SoulSyncArtwork(art, null, Modifier.size(cover).clip(RoundedCornerShape(8.dp)), fallbackIcon = Icons.Default.MusicNote)
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = if (cover > 50.dp) 17.sp else 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (line.isNotBlank()) Text(line, color = SoulSyncColors.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        end()
    }

@Composable
internal fun Field(value: String, placeholder: String, most: Int, modifier: Modifier = Modifier, send: (() -> Unit)? = null, typing: Boolean = false, lines: Int = 1, capitals: Boolean = true, onChange: (String) -> Unit) {
    // opened to be typed in: the keyboard comes with it
    val focus = remember { FocusRequester() }
    if (typing) LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (value.isEmpty()) Text(placeholder, color = SoulSyncColors.TextSecondary, fontSize = 15.sp, maxLines = 1)
        BasicTextField(
            value = value,
            onValueChange = { onChange(it.take(most)) },
            singleLine = lines == 1,
            minLines = lines,
            maxLines = if (lines == 1) 1 else lines + 4,
            textStyle = TextStyle(color = Color.White, fontSize = 15.sp, lineHeight = 21.sp),
            cursorBrush = SolidColor(SoulSyncColors.AccentLight),
            keyboardOptions = KeyboardOptions(if (capitals) KeyboardCapitalization.Sentences else KeyboardCapitalization.None, imeAction = if (send != null) ImeAction.Send else if (lines == 1) ImeAction.Done else ImeAction.Default),
            keyboardActions = if (send != null) KeyboardActions(onSend = { send() }) else KeyboardActions.Default,
            modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = placeholder },
        )
    }
}

internal enum class Press(val fill: Color, val words: Color) {
    MAIN(SoulSyncColors.Accent, Color.Black),
    PLAIN(Color.White.copy(alpha = 0.10f), Color.White),
    HARD(Color(0x33F43F5E), Color(0xFFFB7185)),
}

@Composable
internal fun PressButton(label: String, kind: Press, modifier: Modifier = Modifier, enabled: Boolean = true, small: Boolean = false, onClick: () -> Unit) = Box(
    modifier
        .height(if (small) 36.dp else 46.dp)
        .alpha(if (enabled) 1f else 0.5f)
        .clip(CircleShape)
        .background(kind.fill)
        .dpadFocusable(CircleShape, onLightSurface = kind == Press.MAIN)
        .clickableWhile(enabled, onClick = onClick)
        .padding(horizontal = if (small) 14.dp else 20.dp),
    contentAlignment = Alignment.Center,
) {
    Text(label, color = kind.words, fontSize = if (small) 13.sp else 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

/** a sheet's own margins */
internal fun Modifier.sheetPage() = padding(horizontal = 20.dp)
