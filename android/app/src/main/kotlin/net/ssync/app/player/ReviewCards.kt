package net.ssync.app.player

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.AddReaction
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.Review
import net.ssync.player.ReviewPowers
import net.ssync.player.ReviewReply

/*
 * one review: who, their stars, what they said (spoilers hidden until
 * opened, long ones folded), then a quiet row: helpful, reactions, reply,
 * delete. each part is its own small composable (the shield's verifier
 * chokes on one giant lambda).
 */

private const val LONG = 600

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ReviewCard(
    api: PlayerApiClient,
    t: RateTarget,
    review: Review,
    powers: ReviewPowers,
    social: Boolean,
    anchor: FocusRequester,
    onChanged: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    // helpful and reactions change at once, the server's answer settles them
    var rv by remember(review) { mutableStateOf(review) }
    var tray by remember { mutableStateOf(false) }
    var replying by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val readFocus = remember { FocusRequester() }
    val reactFocus = remember { FocusRequester() }
    val replyFocus = remember { FocusRequester() }
    val seen = remember { BringIntoViewRequester() }
    // a notification's ?review=<id>: this one, brought into view and lit for a moment
    var lit by remember { mutableStateOf(false) }
    // keyed on the jump too: a link to the page you're already on still lights it
    LaunchedEffect(review.id, ReviewJump.reviewId) {
        if (ReviewJump.take(review.id)) {
            lit = true
            delay(250)
            if (isTv) runCatching { readFocus.requestFocus() } else runCatching { seen.bringIntoView() }
            delay(2800)
            lit = false
        }
    }
    val rim by animateColorAsState(
        if (lit) SoulSyncColors.AccentLight else Color.Transparent,
        animationSpec = tween(600),
        label = "reviewLit",
    )

    Row(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(seen)
            .clip(RoundedCornerShape(14.dp))
            .border(1.5.dp, rim, RoundedCornerShape(14.dp))
            .then(if (rv.mine) Modifier.background(Color.White.copy(alpha = 0.035f)) else Modifier)
            .padding(horizontal = 6.dp, vertical = 8.dp),
    ) {
        PersonAvatar(rv.profile.name, rv.profile.avatarColor, rv.profile.avatarUrl, rv.profileId, if (isTv) 36.dp else 34.dp, api)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ReviewRead(rv, readFocus)
            ReviewActions(
                rv = rv,
                powers = powers,
                social = social,
                reactFocus = reactFocus,
                replyFocus = replyFocus,
                onHelpful = {
                    rv = rv.copy(myHelpful = !rv.myHelpful, helpful = rv.helpful + if (rv.myHelpful) -1 else 1)
                    scope.launch {
                        when (val got = api.ratings.toggleHelpful(rv.id)) {
                            is MusicApiResult.Success -> rv = rv.copy(helpful = got.data.helpful, myHelpful = got.data.myHelpful)
                            is MusicApiResult.Error -> { RatingsHub.say(got.message); rv = review }
                            else -> Unit
                        }
                    }
                },
                onReact = { emoji -> scope.launch { react(api, rv, emoji)?.let { rv = it } } },
                onOpenTray = { tray = !tray },
                onReply = { replying = !replying },
            )
            AnimatedVisibility(tray, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                ReactionTray(
                    onPick = { e ->
                        // focus back on the button before the tray goes, or it falls out of the page
                        runCatching { reactFocus.requestFocus() }
                        tray = false
                        scope.launch { react(api, rv, e.id)?.let { rv = it } }
                    },
                    requestFocus = isTv,
                    emojiSize = if (isTv) 34.dp else 30.dp,
                )
            }
            ReviewReplies(api, rv.replies, social, onChanged)
            AnimatedVisibility(replying, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                ReplyBox(
                    to = if (rv.mine) "yourself" else rv.profile.name,
                    onCancel = {
                        runCatching { replyFocus.requestFocus() }
                        replying = false
                    },
                    onSend = { text ->
                        runCatching { replyFocus.requestFocus() }
                        replying = false
                        scope.launch {
                            when (val got = api.ratings.reply(rv.id, text)) {
                                is MusicApiResult.Success -> onChanged()
                                is MusicApiResult.Error -> RatingsHub.say(got.message.ifBlank { "That reply didn't post." })
                                else -> Unit
                            }
                        }
                    },
                )
            }
        }
        // the rare ones (delete, an admin's take down) wait behind a ⋯ in the corner, so the card stays quiet
        if (powers.remove(rv)) ReviewMoreMenu(if (rv.mine) "Delete review" else "Take down", danger = !rv.mine) { confirm = true }
    }
    if (confirm) {
        ConfirmSheet(
            title = if (rv.mine) "Delete your review?" else "Take down ${rv.profile.name}'s review?",
            body = if (rv.mine) "Its replies and reactions go with it. Your rating stays."
            else "It comes off this server for everyone, with its replies and reactions.",
            confirm = if (rv.mine) "Delete" else "Take down",
            onCancel = { confirm = false },
            onConfirm = {
                confirm = false
                scope.launch {
                    // the card is about to go: hand focus to the section's button first
                    delay(60)
                    runCatching { anchor.requestFocus() }
                    when (val got = api.ratings.deleteReview(rv.id)) {
                        is MusicApiResult.Success -> onChanged()
                        is MusicApiResult.Error -> RatingsHub.say(got.message.ifBlank { "Couldn't delete that review." })
                        else -> Unit
                    }
                }
            },
        )
    }
}

private suspend fun react(api: PlayerApiClient, rv: Review, emoji: String): Review? =
    when (val got = api.ratings.react(rv.id, emoji)) {
        is MusicApiResult.Success -> rv.copy(reactions = got.data.reactions, myReactions = got.data.myReactions)
        is MusicApiResult.Error -> {
            RatingsHub.say(got.message.ifBlank { "That reaction didn't save." })
            null
        }
        else -> null
    }

/** name, stars, tags, when; then the words. on a tv this is one focus stop, so every review can be read */
@Composable
private fun ReviewRead(rv: Review, focus: FocusRequester) {
    val isTv = LocalIsTv.current
    var shown by remember(rv.id) { mutableStateOf(false) }
    var open by remember(rv.id) { mutableStateOf(false) }
    val hidden = rv.spoiler && !shown && !rv.mine && rv.body.isNotBlank()
    val long = rv.body.length > LONG
    val canOpen = hidden || long
    Column(
        Modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (isTv || canOpen) {
                    Modifier
                        .dpadFocusable(RoundedCornerShape(10.dp))
                        .clickable {
                            if (hidden) shown = true else if (long) open = !open
                        }
                } else Modifier,
            )
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ReviewHead(rv)
        if (rv.body.isNotBlank()) {
            if (hidden) SpoilerWords(rv.body) else ReviewWords(rv.body, folded = long && !open)
            if (long && !hidden) {
                Text(
                    if (open) "Show less" else "Read more",
                    color = SoulSyncColors.AccentLight,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewHead(rv: Review) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(if (rv.mine) "You" else rv.profile.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        rv.rating?.let { StarsDisplay(it, size = 13.dp, modifier = Modifier.padding(top = 3.dp)) }
        if (rv.friend) ReviewTag("Friend")
        if (rv.mine && !rv.shared) ReviewTag("Only you")
        if (rv.spoiler) ReviewTag("Spoilers")
        val whenText = buildString {
            if (rv.createdAt > 0) append(ageOf(rv.createdAt))
            rv.editedAt?.let { append(" · edited ").append(ageOf(it)) }
        }
        if (whenText.isNotBlank()) Text(whenText, color = SoulSyncColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 1.dp))
    }
}

@Composable
private fun ReviewTag(text: String) {
    Text(
        text,
        color = SoulSyncColors.TextSoft,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
private fun ReviewWords(body: String, folded: Boolean) {
    Text(
        body,
        color = Color(0xFFE6E7EA),
        fontSize = 15.sp,
        lineHeight = 21.sp,
        maxLines = if (folded) 8 else Int.MAX_VALUE,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * the words, blurred where the phone can blur (android 12 and up), else
 * frosted bars: either way nothing readable until it's opened
 */
@Composable
private fun SpoilerWords(body: String) {
    val isTv = LocalIsTv.current
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (Build.VERSION.SDK_INT >= 31) {
            Text(
                body.take(280),
                color = Color(0xFFE6E7EA),
                fontSize = 15.sp,
                lineHeight = 21.sp,
                maxLines = 3,
                modifier = Modifier.fillMaxWidth().blur(9.dp),
            )
        } else {
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(1f, 0.92f, 0.6f).forEach { w ->
                    Box(
                        Modifier
                            .fillMaxWidth(w)
                            .height(11.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.10f)),
                    )
                }
            }
        }
        Text(
            if (isTv) "Spoilers · press OK to read" else "Spoilers · tap to read",
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Color(0xE6202230))
                .padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewActions(
    rv: Review,
    powers: ReviewPowers,
    social: Boolean,
    reactFocus: FocusRequester,
    replyFocus: FocusRequester,
    onHelpful: () -> Unit,
    onReact: (String) -> Unit,
    onOpenTray: () -> Unit,
    onReply: () -> Unit,
) {
    val canHelp = powers.helpful(rv, social)
    val canReact = powers.react(rv, social)
    val canReply = powers.reply(rv, social)
    val anything = canHelp || canReact || canReply || rv.helpful > 0 || rv.reactions.isNotEmpty()
    if (!anything) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (canHelp) {
            HelpfulChip(rv.helpful, rv.myHelpful, onHelpful)
        } else if (rv.helpful > 0) {
            Text(
                "${rv.helpful} found this helpful",
                color = SoulSyncColors.TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        if (rv.shared) {
            rv.reactions.entries.sortedByDescending { it.value }.forEach { (emoji, n) ->
                ReactionCountChip(emoji, n, mine = emoji in rv.myReactions) { if (canReact) onReact(emoji) }
            }
        }
        if (canReact) ReviewSmallAction(Icons.Outlined.AddReaction, null, reactFocus, onOpenTray)
        if (canReply) ReviewSmallAction(Icons.AutoMirrored.Filled.Reply, "Reply", replyFocus, onReply)

    }
}

@Composable
private fun HelpfulChip(count: Int, mine: Boolean, onClick: () -> Unit) {
    Text(
        if (count > 0) "Helpful · $count" else "Helpful",
        color = if (mine) Color.White else SoulSyncColors.TextSoft,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (mine) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.Transparent)
            .border(1.dp, if (mine) SoulSyncColors.AccentLight.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun ReviewSmallAction(
    icon: ImageVector,
    label: String?,
    focus: FocusRequester?,
    onClick: () -> Unit,
    tint: Color = SoulSyncColors.TextSecondary,
    description: String? = null,
) {
    Row(
        Modifier
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .clip(RoundedCornerShape(50))
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = label ?: description ?: "React", tint = tint, modifier = Modifier.size(17.dp))
        if (label != null) {
            Spacer(Modifier.width(4.dp))
            Text(label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** replies under a review, one level, each with its reactions (they're comments) */
@Composable
private fun ReviewReplies(api: PlayerApiClient, replies: List<ReviewReply>, social: Boolean, onChanged: () -> Unit) {
    if (replies.isEmpty()) return
    Column(
        Modifier.padding(start = 4.dp, top = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        replies.forEach { r -> ReplyRow(api, r, social, onChanged) }
    }
}

@Composable
private fun ReplyRow(api: PlayerApiClient, r: ReviewReply, social: Boolean, onChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var counts by remember(r) { mutableStateOf(r.reactions to r.myReactions) }
    val name = r.profile?.name ?: "Someone"
    Row {
        Box(Modifier.width(2.dp).height(36.dp).clip(RoundedCornerShape(1.dp)).background(Color.White.copy(alpha = 0.10f)))
        Spacer(Modifier.width(12.dp))
        PersonAvatar(name, r.profile?.avatarColor, r.profile?.avatarUrl, r.profileId ?: name.hashCode(), 26.dp, api)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (r.mine) "You" else name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                r.createdAt?.let {
                    Spacer(Modifier.width(8.dp))
                    Text(ageOf(it), color = SoulSyncColors.TextSecondary, fontSize = 11.5.sp)
                }
            }
            Text(r.body, color = Color(0xFFE6E7EA), fontSize = 14.sp, lineHeight = 20.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                counts.first.entries.sortedByDescending { it.value }.forEach { (emoji, n) ->
                    ReactionCountChip(emoji, n, mine = emoji in counts.second) {
                        if (!social) return@ReactionCountChip
                        scope.launch {
                            (api.toggleNoteReaction(r.id, emoji) as? MusicApiResult.Success)?.data?.let { counts = it }
                        }
                    }
                }
                if (r.mine) {
                    ReviewSmallAction(Icons.Outlined.DeleteOutline, null, null, {
                        scope.launch {
                            if (api.deleteNote(r.id) is MusicApiResult.Success) onChanged()
                        }
                    })
                }
            }
        }
    }
}

/** a reply box under a review: the system keyboard (or voice) on a tv */
@Composable
private fun ReplyBox(to: String, onCancel: () -> Unit, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ReviewTextField(
            value = text,
            onChange = { text = it.take(1000) },
            placeholder = "Reply to $to",
            minLines = 2,
            autoFocus = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetButton("Cancel", primary = false, onClick = onCancel)
            SheetButton("Reply", primary = true, enabled = text.isNotBlank(), onClick = { onSend(text.trim()) })
        }
    }
}

@Composable
private fun ReviewMoreMenu(label: String, danger: Boolean, onPick: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ReviewSmallAction(Icons.Default.MoreHoriz, null, null, { open = true }, description = "More")
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = Color(0xFF1A1C26),
        ) {
            DropdownMenuItem(
                text = { Text(label, color = if (danger) Color(0xFFFDA4AF) else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                leadingIcon = {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = if (danger) Color(0xFFFDA4AF) else SoulSyncColors.TextSoft, modifier = Modifier.size(18.dp))
                },
                onClick = {
                    open = false
                    onPick()
                },
                modifier = Modifier.dpadFocusable(RoundedCornerShape(8.dp)),
            )
        }
    }
}
