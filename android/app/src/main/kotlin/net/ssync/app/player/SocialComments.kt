package net.ssync.app.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.AddReaction
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.Moments
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerNote

/**
 * a title's conversation: comments newest first, each with its reactions and
 * its replies under it, a reaction or a reply one tap away. your own marks
 * (moments you kept) sit below as time chips. the guest only reads.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommentThread(
    api: PlayerApiClient,
    itemType: String,
    itemId: String,
    notes: List<PlayerNote>,
    draft: String,
    onDraftChange: (String) -> Unit,
    onAdd: () -> Unit,
    onDelete: (Int) -> Unit,
    onReload: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val guest = LocalIsGuest.current
    var moments by remember(itemType, itemId) { mutableStateOf<Moments?>(null) }
    LaunchedEffect(itemType, itemId) {
        SocialHub.ensure(api)
        if (SocialHub.enabled) (api.fetchMoments(itemType, itemId) as? MusicApiResult.Success)?.data?.let { moments = it }
    }
    // reactions change here at once, the server's answer settles them
    val counts = remember(notes) { mutableStateMapOf<Int, Pair<Map<String, Int>, List<String>>>() }
    var trayFor by remember { mutableStateOf<Int?>(null) }
    var replyTo by remember { mutableStateOf<Int?>(null) }
    var replyDraft by remember { mutableStateOf("") }

    fun react(note: PlayerNote, emoji: String) {
        val (c, mine) = counts[note.id] ?: (note.reactions to note.myReactions)
        val had = emoji in mine
        val n = (c[emoji] ?: 0) + if (had) -1 else 1
        counts[note.id] = (c + (emoji to n)).filterValues { it > 0 } to (if (had) mine - emoji else mine + emoji)
        scope.launch {
            (api.toggleNoteReaction(note.id, emoji) as? MusicApiResult.Success)?.data?.let { counts[note.id] = it }
        }
    }

    val comments = notes.filter { it.at == null && it.parentId == null }
    val replies = notes.filter { it.parentId != null }.groupBy { it.parentId }
    val marks = notes.filter { it.at != null }

    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Comments", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
            if (comments.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text("${comments.size}", color = SoulSyncColors.TextSecondary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
        SocialActivityLine(moments, Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(10.dp))
        if (!guest) {
            Composer(
                value = draft,
                placeholder = if (comments.isEmpty()) "Be the first to say something" else "Add a comment",
                onChange = onDraftChange,
                onSend = onAdd,
            )
            Spacer(Modifier.height(12.dp))
        }
        comments.forEach { c ->
            CommentCard(
                api = api,
                note = c,
                counts = counts[c.id] ?: (c.reactions to c.myReactions),
                canAct = !guest && SocialHub.enabled,
                onReact = { react(c, it) },
                onOpenTray = { trayFor = if (trayFor == c.id) null else c.id },
                onReply = { replyTo = if (replyTo == c.id) null else c.id },
                onDelete = if (c.mine) ({ onDelete(c.id) }) else null,
            )
            AnimatedVisibility(trayFor == c.id, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                ReactionTray(
                    onPick = { e ->
                        react(c, e.id)
                        trayFor = null
                    },
                    requestFocus = isTv,
                    emojiSize = if (isTv) 36.dp else 30.dp,
                    modifier = Modifier.padding(start = 44.dp, top = 6.dp),
                )
            }
            // its replies, under a thread line
            replies[c.id].orEmpty().forEach { r ->
                Row(Modifier.padding(start = 20.dp, top = 6.dp)) {
                    Box(Modifier.width(2.dp).height(40.dp).clip(RoundedCornerShape(1.dp)).background(Color.White.copy(alpha = 0.10f)))
                    Spacer(Modifier.width(14.dp))
                    CommentCard(
                        api = api,
                        note = r,
                        counts = counts[r.id] ?: (r.reactions to r.myReactions),
                        canAct = !guest && SocialHub.enabled,
                        onReact = { react(r, it) },
                        onOpenTray = { trayFor = if (trayFor == r.id) null else r.id },
                        onReply = null,
                        onDelete = if (r.mine) ({ onDelete(r.id) }) else null,
                        small = true,
                    )
                }
                AnimatedVisibility(trayFor == r.id, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    ReactionTray(
                        onPick = { e ->
                            react(r, e.id)
                            trayFor = null
                        },
                        requestFocus = isTv,
                        emojiSize = if (isTv) 34.dp else 28.dp,
                        modifier = Modifier.padding(start = 76.dp, top = 6.dp),
                    )
                }
            }
            AnimatedVisibility(replyTo == c.id, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Box(Modifier.padding(start = 36.dp, top = 8.dp)) {
                    Composer(
                        value = replyDraft,
                        placeholder = "Reply to ${c.profile?.name ?: "them"}",
                        onChange = { replyDraft = it },
                        focus = true,
                        onSend = {
                            val text = replyDraft.trim()
                            if (text.isNotEmpty()) {
                                replyDraft = ""
                                replyTo = null
                                scope.launch {
                                    api.replyToNote(itemType, itemId, c.id, text)
                                    onReload()
                                }
                            }
                        },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (marks.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text("Your moments", color = SoulSyncColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                marks.forEach { m ->
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.07f))
                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(formatMoment(m.at ?: 0.0), color = SoulSyncColors.AccentLight, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        if (m.body.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            Text(m.body, color = Color.White, fontSize = 13.sp, maxLines = 1)
                        }
                        if (m.mine) {
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                Icons.Outlined.DeleteOutline, contentDescription = "Remove",
                                tint = SoulSyncColors.TextSecondary,
                                modifier = Modifier.size(16.dp).clip(CircleShape).dpadFocusable(CircleShape).clickable { onDelete(m.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentCard(
    api: PlayerApiClient,
    note: PlayerNote,
    counts: Pair<Map<String, Int>, List<String>>,
    canAct: Boolean,
    onReact: (String) -> Unit,
    onOpenTray: () -> Unit,
    onReply: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    small: Boolean = false,
) {
    val name = note.profile?.name ?: "Someone"
    Row(Modifier.fillMaxWidth()) {
        PersonAvatar(name, null, null, note.profileId ?: name.hashCode(), if (small) 28.dp else 34.dp, api)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (note.mine) "You" else name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                note.createdAt?.let {
                    Spacer(Modifier.width(8.dp))
                    Text(ageOf(it), color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
                }
            }
            Text(note.body, color = Color(0xFFE6E7EA), fontSize = if (small) 14.sp else 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                counts.first.entries.sortedByDescending { it.value }.forEach { (emoji, n) ->
                    ReactionCountChip(emoji, n, mine = emoji in counts.second) { if (canAct) onReact(emoji) }
                }
                if (canAct) {
                    SmallAction(Icons.Outlined.AddReaction, null, onOpenTray)
                    if (onReply != null) SmallAction(Icons.AutoMirrored.Filled.Reply, "Reply", onReply)
                }
                if (onDelete != null) SmallAction(Icons.Outlined.DeleteOutline, null, onDelete)
            }
        }
    }
}

@Composable
private fun SmallAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String?, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label ?: "React", tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(17.dp))
        if (label != null) {
            Spacer(Modifier.width(4.dp))
            Text(label, color = SoulSyncColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Composer(
    value: String,
    placeholder: String,
    onChange: (String) -> Unit,
    onSend: () -> Unit,
    focus: Boolean = false,
) {
    val requester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(focus) { if (focus) runCatching { requester.requestFocus() } }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, color = SoulSyncColors.TextSecondary, fontSize = 15.sp)
            BasicTextField(
                value = value,
                onValueChange = { onChange(it.take(1000)) },
                textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                cursorBrush = SolidColor(SoulSyncColors.AccentLight),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                singleLine = false,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth().focusRequester(requester).dpadFocusable(RoundedCornerShape(12.dp)),
            )
        }
        val ready = value.isNotBlank()
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (ready) SoulSyncColors.AccentLight else Color.White.copy(alpha = 0.08f))
                .dpadFocusable(CircleShape)
                .clickable(enabled = ready, onClick = onSend),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Post", tint = if (ready) SoulSyncColors.OnAccent else SoulSyncColors.TextSecondary, modifier = Modifier.size(17.dp))
        }
    }
}
