package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.drawText
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable

/*
 * the watch party's tv pieces. every focus stop is one thing with words on
 * it (WatchPartyTvGuardTest): white while focused, the accent at rest for the
 * main action, quiet for the rest. nothing here is a text field the remote
 * walks into: typing opens TvPartyTextPrompt, which has its own Done.
 */

private val PartyQuiet = Color.White.copy(alpha = 0.10f)
private val PartyChosen = SoulSyncColors.Accent.copy(alpha = 0.34f)

/** a tv party button: words (and maybe an icon), one focus stop */
@Composable
internal fun PartyTvButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    danger: Boolean = false,
    focusRequester: FocusRequester? = null,
    /** drawn over the focus tint, so a focused button keeps its emoji's colours (the
     *  white-focus look draws everything inside it dark: an emoji went to a black blob) */
    emoji: String? = null,
) {
    val shape = RoundedCornerShape(999.dp)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val emojiText = remember(emoji) { emoji?.let { measurer.measure(it, androidx.compose.ui.text.TextStyle(fontSize = 17.sp)) } }
    // where the room for the emoji ended up (the row is centred), in the button's own space
    var buttonX by remember { mutableStateOf(0f) }
    var emojiX by remember { mutableStateOf(-1f) }
    val rest = when {
        primary -> TvFocusLook.PrimaryRest
        danger -> Color(0xFFF43F5E).copy(alpha = 0.18f)
        else -> PartyQuiet
    }
    Row(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(shape)
            .then(
                if (emojiText == null) {
                    Modifier
                } else {
                    Modifier
                        .onGloballyPositioned { buttonX = it.positionInWindow().x }
                        .drawWithContent {
                            drawContent()
                            // in the room the Spacer below left, outside the tinted layer
                            if (emojiX >= 0f) drawText(emojiText, topLeft = Offset(emojiX - buttonX, (size.height - emojiText.size.height) / 2f))
                        }
                },
            )
            .tvFocusFill(shape, rest, rest, if (primary) Color.White else null)
            .border(1.dp, if (danger) Color(0x77F43F5E) else Color.White.copy(alpha = 0.16f), shape)
            .dpadFocusable(shape, drawRim = false)
            // a disabled button keeps the focus (dimmed, OK does nothing): one that
            // greys out under the focus (a break starting, the reactions cooling
            // down) used to drop it, and the remote pointed at nothing
            .semantics { if (!enabled) disabled() }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { if (enabled) onClick() },
            )
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        if (emojiText != null) {
            val d = androidx.compose.ui.platform.LocalDensity.current
            Spacer(Modifier.width(with(d) { emojiText.size.width.toDp() }).onGloballyPositioned { emojiX = it.positionInWindow().x })
        }
        Text(
            text = label,
            color = if (danger) Color(0xFFFDA4AF) else Color.White,
            fontSize = 15.sp,
            fontWeight = if (primary) FontWeight.ExtraBold else FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** one choice of a few (When, Who controls, Lobby music): a check when chosen */
@Composable
internal fun PartyTvChoice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val shape = RoundedCornerShape(999.dp)
    val rest = if (selected) PartyChosen else PartyQuiet
    Row(
        modifier = modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clip(shape)
            .tvFocusFill(shape, rest, rest)
            .border(1.dp, if (selected) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.14f), shape)
            .dpadFocusable(shape, drawRim = false)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** a setting's row: its name on the left, its choices to the right */
@Composable
internal fun PartySettingRow(name: String, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            name,
            color = SoulSyncColors.TextSecondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(118.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

/** the title's backdrop behind a party screen, darkened so the words read */
@Composable
internal fun PartyBackdrop(url: String?) {
    Box(Modifier.fillMaxSize().background(SoulSyncColors.Ink)) {
        if (url != null) {
            AsyncImage(
                model = url,
                imageLoader = LocalSoulSyncImageLoader.current,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(0.42f),
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to SoulSyncColors.Ink.copy(alpha = 0.96f),
                    0.55f to SoulSyncColors.Ink.copy(alpha = 0.82f),
                    1f to SoulSyncColors.Ink.copy(alpha = 0.62f),
                ),
            ),
        )
    }
}

/** a full-screen tv layer: its own window, so the remote never reaches the page under it */
@Composable
internal fun PartyTvLayer(onBack: () -> Unit, content: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize()) { content() }
    }
}

/**
 * put the focus on [req] once the layer can take it: a dialog's window isn't
 * focused on its first frame, and a request then is lost (the picker after the
 * screensaver had the same trap). tries for up to 4 seconds (a slow box opens
 * its window late), and stops the moment the focus is there.
 */
internal suspend fun landFocus(req: FocusRequester, landed: () -> Boolean) {
    for (i in 0 until 80) {
        runCatching { req.requestFocus() }
        delay(50L)
        if (landed()) return
    }
}

/** a small circle with a member's first letter */
@Composable
internal fun PartyAvatar(name: String?, highlight: Color? = null) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(highlight ?: SoulSyncColors.Accent.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            (name?.takeIf { it.isNotBlank() } ?: "?").take(1).uppercase(),
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** a member's line in "Who's here": shown, not a focus stop (nothing to do with it) */
@Composable
internal fun PartyMemberLine(name: String, state: String, ready: Boolean, onBreak: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PartyAvatar(name, if (onBreak) Color(0xFFF59E0B) else null)
        Column(Modifier.weight(1f)) {
            Text(name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                state,
                color = if (ready) Color(0xFF86EFAC) else SoulSyncColors.TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** a chat line in the room or the panel */
@Composable
internal fun PartyChatLine(sender: String, body: String, system: Boolean) {
    if (system) {
        Text("$sender ${body.lowercase()}", color = SoulSyncColors.TextSecondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(sender, color = SoulSyncColors.AccentLight, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(body, color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** the six reactions, two rows of three (six in one row didn't fit a tv), each one focus stop with its word */
@Composable
internal fun PartyReactionRow(enabled: Boolean, onReact: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WatchPartyText.REACTIONS.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (emoji, word) ->
                    PartyTvButton(label = word, onClick = { onReact(emoji) }, enabled = enabled, emoji = emoji, modifier = Modifier.width(150.dp))
                }
            }
        }
    }
}

/**
 * typing on a tv: a card with the field (the keyboard opens with it) and Done.
 * Back or Cancel leaves it untouched.
 */
@Composable
internal fun TvPartyTextPrompt(
    title: String,
    initial: String,
    placeholder: String,
    done: String,
    onDone: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    val field = remember { FocusRequester() }
    var fieldFocused by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        landFocus(field) { fieldFocused }
        keyboard?.show()
    }
    PartyTvLayer(onBack = onCancel) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier
                    .padding(top = 48.dp)
                    .widthIn(max = 620.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(SoulSyncColors.Panel2)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(22.dp))
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(200) },
                    placeholder = { Text(placeholder, color = SoulSyncColors.TextSecondary) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onDone(text.trim()) }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = SoulSyncColors.AccentLight,
                        cursorColor = Color.White,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(field)
                        .onFocusChanged { fieldFocused = it.isFocused },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PartyTvButton(done, onClick = { onDone(text.trim()) }, primary = true)
                    PartyTvButton("Cancel", onClick = onCancel)
                }
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}

/** reactions floating up the room's sides: from the room and from you */
internal class PartyBubbles {
    private class Bubble(val uid: String, val emoji: String, val sender: String, val left: Boolean, val edge: Int)

    private val live = androidx.compose.runtime.mutableStateListOf<Bubble>()

    fun add(uid: String, emoji: String, sender: String, seed: Int, scope: kotlinx.coroutines.CoroutineScope) {
        val s = seed and 0x7FFFFFFF
        if (live.size > 14) live.removeAt(0)
        live += Bubble(uid, emoji, sender, s % 2 == 0, 24 + (s % 5) * 18)
        scope.launch {
            delay(3_000L)
            live.removeAll { it.uid == uid }
        }
    }

    @Composable
    fun Draw() {
        Box(Modifier.fillMaxSize()) {
            live.forEach { b ->
                androidx.compose.runtime.key(b.uid) {
                    PartyBubble(
                        b.emoji,
                        b.sender,
                        Modifier
                            .align(if (b.left) Alignment.BottomStart else Alignment.BottomEnd)
                            .padding(start = if (b.left) b.edge.dp else 0.dp, end = if (b.left) 0.dp else b.edge.dp, bottom = 40.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PartyBubble(emoji: String, sender: String, modifier: Modifier) {
    val rise = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, androidx.compose.animation.core.tween(2_800)) }
    Column(
        modifier.graphicsLayer {
            val p = rise.value
            translationY = -320.dp.toPx() * p
            alpha = if (p < 0.12f) p / 0.12f else if (p > 0.72f) ((1f - p) / 0.28f).coerceIn(0f, 1f) else 1f
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(emoji, fontSize = 32.sp)
        if (sender.isNotBlank()) {
            Text(
                sender,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).background(Color(0xAA0A0C14)).padding(horizontal = 7.dp, vertical = 1.dp),
            )
        }
    }
}
