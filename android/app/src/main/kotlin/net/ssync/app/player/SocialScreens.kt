package net.ssync.app.player

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.Share

/** play what was sent: from the moment when there is one. a show or an album opens its page */
internal fun playShare(
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    s: Share,
    fromMoment: Boolean,
    onNavigate: (PlayerDestination) -> Unit,
) {
    val page = sharePage(s)
    when (s.itemType) {
        "show", "album" -> { page?.let(onNavigate); return }
        "audiobook", "podcast_episode" -> if (page != null) { onNavigate(page); return }
    }
    val isVideo = s.itemType != "track"
    val item = ActivePlayable(
        itemType = s.itemType,
        itemId = s.itemId,
        title = s.title,
        subtitle = s.subtitle.orEmpty(),
        artworkUrl = api.artwork.resolve(s.artwork) ?: api.artwork.forItem(s.itemType, s.itemId, preferBackdrop = isVideo),
        streamUrl = api.streamUrl(s.itemType, s.itemId),
        isVideo = isVideo,
        resumePositionMs = if (fromMoment && s.at != null) (s.at!! * 1000).toLong() else 0L,
        parentId = s.parentId,
    )
    if (isVideo) coordinator.playVideo(item) else coordinator.playAudio(item)
}

/** the page a share belongs to, where the app has one */
internal fun sharePage(s: Share): PlayerDestination? {
    val id = s.itemId.toIntOrNull()
    return when (s.itemType) {
        "movie" -> id?.let { PlayerDestination.MovieDetail(it) }
        "show" -> id?.let { PlayerDestination.ShowDetail(it) }
        "episode" -> {
            val show = s.parentId?.toIntOrNull()
            if (show != null && id != null) PlayerDestination.EpisodeDetail(show, id) else null
        }
        "album" -> id?.let { PlayerDestination.AlbumDetail(it) }
        "track" -> s.parentId?.toIntOrNull()?.let { PlayerDestination.AlbumDetail(it, highlightTrackId = id) }
        "audiobook" -> PlayerDestination.Audiobooks
        "podcast_episode" -> PlayerDestination.Podcasts
        else -> null
    }
}

/**
 * what someone sent you, as a card: who, the moment, their note, play it
 * from there, and send something back. opened from a notification or Home.
 */
@Composable
fun ShareDetailScreen(
    api: PlayerApiClient,
    shareId: Int,
    onPlay: (Share, Boolean) -> Unit,
    onNavigate: (PlayerDestination) -> Unit,
    onBack: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    var share by remember { mutableStateOf<Share?>(null) }
    var mine by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(shareId) {
        SocialHub.ensure(api)
        when (val r = api.fetchShare(shareId)) {
            is MusicApiResult.Success -> {
                share = r.data.first
                mine = r.data.second
            }
            is MusicApiResult.Error -> failed = "This isn't here any more."
            else -> failed = "Couldn't open it."
        }
        ShareInbox.refresh(api)
    }
    LaunchedEffect(share != null) {
        if (share != null && isTv) runCatching { playFocus.requestFocus() }
    }
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(share != null) { if (share != null) entrance.animateTo(1f, tween(520, easing = FastOutSlowInEasing)) }

    Box(Modifier.fillMaxSize().background(SoulSyncColors.BgPrimary)) {
        val s = share
        val art = s?.let { api.artwork.resolve(it.artwork) ?: api.artwork.forItem(it.itemType, it.itemId, preferBackdrop = true) }
        // the picture, blurred and dark, behind everything
        if (art != null) {
            AsyncImage(
                model = art, imageLoader = LocalSoulSyncImageLoader.current, contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(48.dp) else Modifier)
                    .graphicsLayer { alpha = 0.55f },
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.35f), SoulSyncColors.BgPrimary.copy(alpha = 0.92f), SoulSyncColors.BgPrimary)),
            ),
        )
        // a tv has the shell's back and the remote's: a second arrow only crowds it
        if (!isTv) {
            Box(
                Modifier
                    .statusBarsPadding()
                    .padding(12.dp)
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.4f))
                    .dpadFocusable(CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White) }
        }

        when {
            failed != null -> Text(failed!!, color = SoulSyncColors.TextSoft, fontSize = 16.sp, modifier = Modifier.align(Alignment.Center))
            s == null -> CircularProgressIndicator(color = SoulSyncColors.AccentLight, modifier = Modifier.align(Alignment.Center))
            else -> {
                val entranceMod = Modifier.graphicsLayer {
                    alpha = entrance.value
                    translationY = (1f - entrance.value) * 40.dp.toPx()
                }
                val whoBlock: @Composable () -> Unit = {
                    // who sent it
                    val who = if (mine) s.to else s.from
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PersonAvatar(who.name, who.avatarColor, who.avatarUrl, if (mine) s.toProfile else s.fromProfile, 40.dp, api)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                if (mine) "You sent ${who.name ?: "them"}" else "${who.name ?: "Someone"} sent you",
                                color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            )
                            Text(ageOf(s.createdAt), color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
                val pictureBlock: @Composable () -> Unit = {
                    // the picture, big, with the sender's reaction on its corner
                    Box {
                        Box(
                            Modifier
                                .widthIn(max = if (isTv) 520.dp else 420.dp)
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(20.dp)),
                        ) {
                            if (art != null) {
                                AsyncImage(
                                    model = art, imageLoader = LocalSoulSyncImageLoader.current, contentDescription = s.title,
                                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                                )
                            }
                            s.at?.let { at ->
                                Row(
                                    Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(12.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.Black.copy(alpha = 0.6f))
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Default.Schedule, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(formatMoment(at), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        s.emoji?.let {
                            AnimatedEmoji(it, 72.dp, play = true, modifier = Modifier.align(Alignment.TopEnd).offset(x = 18.dp, y = (-22).dp))
                        }
                    }
                }
                val infoBlock: @Composable ColumnScope.() -> Unit = {
                    Text(
                        s.title, color = Color.White, fontSize = if (isTv) 34.sp else 26.sp,
                        lineHeight = if (isTv) 40.sp else 31.sp,
                        fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    s.subtitle?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = SoulSyncColors.TextSoft, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (s.message.isNotBlank()) {
                        Spacer(Modifier.height(16.dp))
                        // their note, as a speech bubble
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 20.dp))
                                .background(Color.White.copy(alpha = 0.09f))
                                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(topStart = 4.dp, topEnd = 20.dp, bottomEnd = 20.dp, bottomStart = 20.dp))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Text("“${s.message}”", color = Color.White, fontSize = 16.sp, lineHeight = 22.sp)
                        }
                    }
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val plays = s.itemType !in setOf("show", "album")
                        BigButton(
                            label = when {
                                !plays -> "Open"
                                s.at != null -> "Play from ${formatMoment(s.at!!)}"
                                else -> "Play"
                            },
                            primary = true,
                            modifier = Modifier.focusRequester(playFocus),
                            icon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = SoulSyncColors.OnAccent) },
                        ) { onPlay(s, true) }
                        if (s.at != null) {
                            BigButton(label = "From the start", primary = false) {
                                onPlay(s, false)
                            }
                        }
                        sharePage(s)?.takeIf { s.itemType !in setOf("show", "album") }?.let { page ->
                            BigButton(label = "Details", primary = false, icon = { Icon(Icons.Outlined.Info, contentDescription = null, tint = Color.White) }) { onNavigate(page) }
                        }
                    }
                    Spacer(Modifier.height(26.dp))
                    if (mine) {
                        val state = buildList {
                            add(if (s.seen) "Seen" else "Not seen yet")
                            if (s.opened) add("Started")
                            if (s.finished) add("Watched")
                        }.joinToString(" · ")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(state, color = SoulSyncColors.TextSoft, fontSize = 14.sp)
                            s.replyEmoji?.let {
                                Spacer(Modifier.width(8.dp))
                                Text("They reacted", color = SoulSyncColors.TextSoft, fontSize = 14.sp)
                                Spacer(Modifier.width(4.dp))
                                AnimatedEmoji(it, 28.dp, play = true, loop = true)
                            }
                        }
                    } else if (SocialHub.enabled) {
                        Text("Send something back", color = SoulSyncColors.TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                        Spacer(Modifier.height(8.dp))
                        ReactionTray(
                            selected = s.replyEmoji,
                            onPick = { e ->
                                val before = share
                                share = s.copy(replyEmoji = if (s.replyEmoji == e.id) null else e.id)
                                scope.launch {
                                    when (val r = api.replyToShare(s.id, e.id)) {
                                        is MusicApiResult.Success -> share = r.data.copy(from = s.from, to = s.to)
                                        else -> share = before
                                    }
                                }
                            },
                        )
                        Spacer(Modifier.height(18.dp))
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .dpadFocusable(RoundedCornerShape(50))
                                .clickable {
                                    scope.launch {
                                        api.hideShare(s.id)
                                        ShareInbox.refresh(api)
                                        onBack()
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.VisibilityOff, contentDescription = null, tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Take it off my list", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
                        }
                    }
                }
                if (isTv) {
                    // a tv: the picture beside the words, all of it on one screen
                    Row(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth()
                            .padding(start = 96.dp, end = 64.dp, top = 40.dp, bottom = 40.dp)
                            .then(entranceMod),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(48.dp),
                    ) {
                        Box(Modifier.weight(0.46f), contentAlignment = Alignment.Center) { pictureBlock() }
                        Column(
                            modifier = Modifier.weight(0.54f).verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.Start,
                        ) {
                            whoBlock()
                            Spacer(Modifier.height(14.dp))
                            infoBlock()
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp, vertical = 64.dp)
                            .then(entranceMod),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        whoBlock()
                        Spacer(Modifier.height(18.dp))
                        pictureBlock()
                        Spacer(Modifier.height(18.dp))
                        infoBlock()
                    }
                }
            }
        }
    }
}

@Composable
private fun BigButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(50))
            .background(
                if (primary) Brush.horizontalGradient(listOf(SoulSyncColors.Accent, SoulSyncColors.AccentLight))
                else Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.08f))),
            )
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.invoke()
        if (icon != null) Spacer(Modifier.width(6.dp))
        Text(label, color = if (primary) SoulSyncColors.OnAccent else Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
    }
}

// ── Sent to you: Home's row ────────────────────────────────────────────────

/** what people sent this profile and it hasn't played through, kept for Home and the badge */
object ShareInbox {
    var shares by mutableStateOf<List<Share>>(emptyList())
        private set

    suspend fun refresh(api: PlayerApiClient) {
        if (SocialHub.ensure(api)?.enabled != true) {
            shares = emptyList()
            return
        }
        (api.fetchShareInbox() as? MusicApiResult.Success)?.data?.let { shares = it }
    }

    fun forget() {
        shares = emptyList()
    }
}

/**
 * Home's "Sent to you": each card is the title with the sender's face on it,
 * their reaction, and the start of their note. a new one glows.
 */
@Composable
fun SentToYouRow(
    api: PlayerApiClient,
    onOpen: (Share) -> Unit,
    modifier: Modifier = Modifier,
    startPadding: androidx.compose.ui.unit.Dp? = null,
) {
    LaunchedEffect(Unit) { ShareInbox.refresh(api) }
    val list = ShareInbox.shares
    if (list.isEmpty()) return
    val isTv = LocalIsTv.current
    val start = startPadding ?: if (isTv) 48.dp else 16.dp
    Column(modifier) {
        Row(Modifier.padding(start = start, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Sent to you", color = Color.White, fontSize = if (isTv) 22.sp else 19.sp, fontWeight = FontWeight.ExtraBold)
            val unseen = list.count { !it.seen }
            if (unseen > 0) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "$unseen new",
                    color = SoulSyncColors.OnAccent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(SoulSyncColors.AccentLight).padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(start = start, end = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 18.dp else 12.dp),
        ) {
            items(list, key = { it.id }) { s -> SentCard(api, s, isTv) { onOpen(s) } }
        }
    }
}

@Composable
private fun SentCard(api: PlayerApiClient, s: Share, isTv: Boolean, onClick: () -> Unit) {
    val w = if (isTv) 300.dp else 248.dp
    Column(
        Modifier
            .width(w)
            .clip(RoundedCornerShape(16.dp))
            .dpadFocusable(RoundedCornerShape(16.dp), scaleOnFocus = true)
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .then(if (!s.seen) Modifier.border(2.dp, SoulSyncColors.AccentLight, RoundedCornerShape(16.dp)) else Modifier),
        ) {
            val art = api.artwork.resolve(s.artwork) ?: api.artwork.forItem(s.itemType, s.itemId, preferBackdrop = true)
            if (art != null) {
                AsyncImage(
                    model = art, imageLoader = LocalSoulSyncImageLoader.current, contentDescription = s.title,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))))
            Row(
                Modifier.align(Alignment.BottomStart).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(30.dp).clip(CircleShape).border(2.dp, Color.White, CircleShape)) {
                    PersonAvatar(s.from.name, s.from.avatarColor, s.from.avatarUrl, s.fromProfile, 30.dp, api)
                }
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(s.from.name ?: "Someone", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    s.at?.let { Text("at ${formatMoment(it)}", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp) }
                }
            }
            s.emoji?.let { AnimatedEmoji(it, 34.dp, play = true, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)) }
        }
        Spacer(Modifier.height(8.dp))
        Text(s.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp))
        Text(
            s.message.ifBlank { s.subtitle.orEmpty() },
            color = SoulSyncColors.TextSoft, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
        )
    }
}
