package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.ReviewsPage
import net.ssync.player.StarMath

/*
 * write or change your review: stars, words (when the server lets this
 * profile write them), a spoiler switch and an only-me switch. a phone gets
 * a bottom sheet, a tv the side panel with the system keyboard or a mic.
 */

private const val MAX_WORDS = 5000

@Composable
internal fun ReviewComposerSheet(
    api: PlayerApiClient,
    t: RateTarget,
    title: String,
    page: ReviewsPage,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val mine = page.mine
    var stars by remember { mutableStateOf(mine?.rating ?: page.rating) }
    var body by remember { mutableStateOf(mine?.body.orEmpty()) }
    var spoiler by remember { mutableStateOf(mine?.spoiler ?: false) }
    var shared by remember { mutableStateOf(mine?.shared ?: true) }
    var busy by remember { mutableStateOf(false) }
    val words = page.can.words
    val save: () -> Unit = save@{
        val s = stars ?: return@save
        busy = true
        scope.launch {
            val got = api.ratings.saveReview(
                t.kind, t.id,
                rating = s,
                body = if (words) body.trim() else null,
                spoiler = spoiler,
                shared = shared,
                meta = t.meta,
            )
            busy = false
            when (got) {
                is MusicApiResult.Success -> {
                    RatingsHub.changed(api, t)
                    onDone()
                }
                is MusicApiResult.Error -> RatingsHub.say(got.message.ifBlank { "That review didn't save." })
                else -> Unit
            }
        }
    }
    AdaptiveTvSheet(onDismissRequest = onDone, containerColor = SoulSyncColors.Panel2, panelWidth = 520.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ComposerHeader(if (mine != null) "Your review" else "Rate and review", title)
            ComposerStars(stars) { stars = it }
            if (words) {
                ReviewTextField(
                    value = body,
                    onChange = { body = it.take(MAX_WORDS) },
                    placeholder = "What did you think? (optional)",
                    minLines = 4,
                )
                if (body.length > MAX_WORDS - 400) {
                    Text("${MAX_WORDS - body.length} characters left", color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
                }
                ComposerSwitch("Has spoilers", "Blurred for everyone until they open it.", spoiler) { spoiler = it }
            } else {
                Text("Reviews on this profile are stars only.", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
            }
            ComposerSwitch(
                "Only me",
                if (shared) "Everyone on this server who can see it reads your review."
                else "Only you see this review. Your stars still count in the server score.",
                !shared,
            ) { shared = !it }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SheetButton("Cancel", primary = false, onClick = onDone)
                SheetButton(
                    if (busy) "Saving…" else if (mine != null) "Save" else "Post",
                    primary = true,
                    enabled = stars != null && !busy,
                    onClick = save,
                )
            }
        }
    }
}

@Composable
private fun ComposerHeader(kicker: String, title: String) {
    Column {
        Text(kicker.uppercase(), color = SoulSyncColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ComposerStars(stars: Double?, onChange: (Double?) -> Unit) {
    val isTv = LocalIsTv.current
    val first = remember { FocusRequester() }
    // the panel opens on the stars: that's the one thing a review needs
    LaunchedEffect(Unit) { if (isTv) runCatching { first.requestFocus() } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        StarPicker(
            value = stars,
            onChange = onChange,
            size = if (isTv) 30.dp else 34.dp,
            label = "Your rating",
            modifier = Modifier.focusRequester(first),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            if (stars != null) StarMath.text(stars) else if (isTv) "◀ ▶ to rate" else "Tap a star",
            color = if (stars != null) Color.White else SoulSyncColors.TextSecondary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun ComposerSwitch(title: String, help: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .dpadFocusable(RoundedCornerShape(12.dp))
            .clickable { onChange(!on) }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(help, color = SoulSyncColors.TextSecondary, fontSize = 12.5.sp)
        }
        Spacer(Modifier.width(10.dp))
        // the row is the control (one focus stop on a tv); the switch only shows it
        Switch(
            checked = on,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(checkedTrackColor = SoulSyncColors.Accent, checkedThumbColor = Color.White),
        )
    }
}

/**
 * a text box that works on a remote: up and down leave it (they'd move a
 * cursor nobody can see), OK opens the system keyboard, and a mic where the
 * device can listen
 */
@Composable
internal fun ReviewTextField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    minLines: Int = 3,
    autoFocus: Boolean = false,
) {
    val isTv = LocalIsTv.current
    val focusManager = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    var held by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    LaunchedEffect(autoFocus) { if (autoFocus) runCatching { requester.requestFocus() } }
    Row(verticalAlignment = Alignment.Top) {
        // the whole box says it's held. the field alone was a white box inside
        // a box, with the words in its corner
        Box(
            Modifier
                .weight(1f)
                .clip(shape)
                .background(Color.White.copy(alpha = if (isTv && held) 0.12f else 0.06f))
                .border(if (isTv && held) 2.dp else 1.dp, Color.White.copy(alpha = if (isTv && held) 1f else 0.10f), shape)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            if (value.isEmpty()) Text(placeholder, color = SoulSyncColors.TextSecondary, fontSize = 15.sp)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                textStyle = TextStyle(color = Color.White, fontSize = 15.sp, lineHeight = 21.sp),
                cursorBrush = SolidColor(SoulSyncColors.AccentLight),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                minLines = minLines,
                maxLines = 10,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = (minLines * 21).dp)
                    .focusRequester(requester)
                    .onPreviewKeyEvent { e ->
                        if (!isTv || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
                            Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
                            else -> false
                        }
                    }
                    .onFocusChanged { held = it.isFocused },
            )
        }
        if (isTv) {
            Spacer(Modifier.width(8.dp))
            VoiceInputButton { said -> onChange(if (value.isBlank()) said else "${value.trimEnd()} $said") }
        }
    }
}

/** say it instead of typing, where the device has a speech recognizer */
@Composable
private fun VoiceInputButton(onHeard: (String) -> Unit) {
    val context = LocalContext.current
    val canListen = remember {
        runCatching {
            context.packageManager.queryIntentActivities(
                android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0,
            ).isNotEmpty()
        }.getOrDefault(false)
    }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let(onHeard)
    }
    if (!canListen) return
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.06f))
            .dpadFocusable(CircleShape)
            .clickable {
                runCatching {
                    launcher.launch(
                        android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say what you thought"),
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.Mic, contentDescription = "Say it", tint = SoulSyncColors.TextSoft, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun SheetButton(label: String, primary: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label,
        color = when {
            !enabled -> SoulSyncColors.TextSecondary
            primary -> SoulSyncColors.OnAccent
            else -> Color.White
        },
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    primary && enabled -> SoulSyncColors.AccentLight
                    primary -> Color.White.copy(alpha = 0.08f)
                    else -> Color.Transparent
                },
            )
            .border(1.dp, if (primary) Color.Transparent else Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    )
}

/** "are you sure": Cancel first, so a stray OK on a remote never deletes */
@Composable
internal fun ConfirmSheet(title: String, body: String, confirm: String, onCancel: () -> Unit, danger: Boolean = true, onConfirm: () -> Unit) {
    AdaptiveTvSheet(onDismissRequest = onCancel, containerColor = SoulSyncColors.Panel2, panelWidth = 440.dp) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Text(body, color = SoulSyncColors.TextSoft, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SheetButton("Cancel", primary = false, onClick = onCancel)
                if (danger) DangerButton(confirm, onConfirm) else SheetButton(confirm, primary = true, onClick = onConfirm)
            }
        }
    }
}

@Composable
private fun DangerButton(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Color.White,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0xFFB91C1C))
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    )
}
