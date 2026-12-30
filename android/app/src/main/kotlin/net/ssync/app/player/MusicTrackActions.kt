package net.ssync.app.player

import net.ssync.app.player.playlists.NewPlaylistSheet
import net.ssync.pairing.ui.dpadFocusable

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import net.ssync.pairing.ui.LocalIsTv
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicPlaylist
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply
import net.ssync.player.SongRefPayload

internal class LikedTracksState(
    internal val api: PlayerApiClient,
) {
    val likedIds = mutableStateMapOf<Int, Boolean>()
    val likedKeys = mutableStateMapOf<String, Boolean>()

    fun keyFor(artist: String?, title: String): String =
        "${artist.orEmpty().trim().lowercase()}|${title.trim().lowercase()}"

    fun isLiked(trackId: Int?, artist: String?, title: String): Boolean {
        if (trackId != null && likedIds[trackId] != null) return likedIds[trackId] == true
        return likedKeys[keyFor(artist, title)] == true
    }

    private val loadLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var loaded = false

    /** loads the liked songs once for this state (the shell keeps one per profile) */
    suspend fun ensureLoaded() {
        if (loaded) return
        loadLock.lock()
        try {
            if (loaded) return
            loadInitial()
            loaded = true
        } finally {
            loadLock.unlock()
        }
    }

    /** a heart given somewhere that already told the server */
    fun learned(trackId: Int?, artist: String?, title: String, on: Boolean) {
        trackId?.let { likedIds[it] = on }
        likedKeys[keyFor(artist, title)] = on
    }

    /** hearts were given while nobody looked here: read them all again */
    suspend fun again() {
        if (!loaded) return
        loadLock.withLock { loadInitial(over = true) }
    }

    suspend fun loadInitial(over: Boolean = false) {
        val pls = (api.fetchPlaylists() as? MusicApiResult.Success)?.data.orEmpty()
        val likedPl = pls.firstOrNull { it.name.equals("Liked Songs", ignoreCase = true) }
        val pid = likedPl?.idString?.toIntOrNull() ?: return
        val detail = (api.fetchPlaylistDetail(pid) as? MusicApiResult.Success)?.data ?: return
        if (over) {
            likedIds.clear()
            likedKeys.clear()
        }
        detail.tracks.forEach { t ->
            t.trackId?.let { likedIds[it] = true }
            likedKeys[keyFor(t.artist, t.title)] = true
        }
    }

    suspend fun toggle(song: SongRefPayload) {
        val currentlyLiked = isLiked(song.lib2TrackId, song.artist, song.title)
        val next = !currentlyLiked
        song.lib2TrackId?.let { likedIds[it] = next }
        likedKeys[keyFor(song.artist, song.title)] = next
        val res = if (next) api.likeTrack(song) else api.unlikeTrack(song)
        if (res is MusicApiResult.Error) {
            // Roll back on failure
            song.lib2TrackId?.let { likedIds[it] = currentlyLiked }
            likedKeys[keyFor(song.artist, song.title)] = currentlyLiked
        }
    }
}

/** a heart given over the lock screen is in the open app's lists too */
@Composable
internal fun HeartsFollow(liked: LikedTracksState) {
    LaunchedEffect(liked, HearPlace.heartsMoved) { if (HearPlace.heartsMoved > 0) liked.again() }
}

/** one liked-songs state for the whole app, per profile (PlayerShell provides it) */
internal val LocalSharedLikedTracks = staticCompositionLocalOf<LikedTracksState?> { null }

/**
 * the liked songs a page's hearts read. the shell's shared one when it's for
 * this server (every page used to fetch /playlists and the whole Liked Songs
 * playlist again, search even for a video). it loads the first time a heart
 * is drawn (TrackRowActionIcons), so a page with no songs never asks.
 */
@Composable
internal fun rememberLikedTracksState(api: PlayerApiClient): LikedTracksState {
    val shared = LocalSharedLikedTracks.current
    if (shared != null && shared.api === api) return shared
    return remember(api) { LikedTracksState(api) }
}

/**
 * a track row on a tv is one stop (OK plays from it). its like and ⋯ sit
 * inside the row, so the remote's Right never reached them: focus search
 * looks for things beside the focused row, not inside it. the row hands
 * Right to its first action, the first action hands Left back, the last
 * action keeps Right, and Menu opens the same actions as ⋯ (a long press
 * already did). phones don't get any of it.
 */
internal class TvTrackRowFocus {
    val row = FocusRequester()
    val firstAction = FocusRequester()
    var hasActions = false
    var rowSelfFocused = false
}

internal val LocalTvTrackRow = staticCompositionLocalOf<TvTrackRowFocus?> { null }

internal enum class TrackRowKey { None, ToActions, ToRow, Menu, Stay, RowMoveUp, RowMoveDown }

/** the remote rules for a track row and its actions, kept pure so they're tested */
internal object TvTrackRowKeys {
    /** [repeat]: the key's repeat count (0 for a fresh press) */
    fun onRow(key: Key, selfFocused: Boolean, hasActions: Boolean, hasMenu: Boolean, repeat: Int = 0): TrackRowKey = when {
        !selfFocused -> TrackRowKey.None
        key == Key.DirectionRight && hasActions && repeat == 0 -> TrackRowKey.ToActions
        // a held Right from the row stays on the row, not off through its buttons
        key == Key.DirectionRight && hasActions -> TrackRowKey.Stay
        // a held Menu opens the sheet once
        key == Key.Menu && hasMenu -> if (repeat == 0) TrackRowKey.Menu else TrackRowKey.Stay
        // a held Left that came back from the heart parks on the row instead of
        // running on into the sidebar (a fresh Left goes on as before)
        key == Key.DirectionLeft && repeat > 0 -> TrackRowKey.Stay
        else -> TrackRowKey.None
    }

    fun onAction(key: Key, isFirst: Boolean, isLast: Boolean): TrackRowKey = when {
        key == Key.DirectionLeft && isFirst -> TrackRowKey.ToRow
        key == Key.DirectionRight && isLast -> TrackRowKey.Stay
        // Up/Down from a button move as the row would: to the next row, or from
        // the first row up to the page's Play, never heart to a far-off heart
        key == Key.DirectionUp -> TrackRowKey.RowMoveUp
        key == Key.DirectionDown -> TrackRowKey.RowMoveDown
        else -> TrackRowKey.None
    }
}

/** how a song row paints for the remote */
internal enum class TrackRowPaint { Lit, Tint, Rest }

/**
 * Lit (the row's own white) only when the row itself has the focus and can
 * take it. a button inside it focused, or a row that can't take focus at all
 * (a missing song, whose Request badge is the only stop): a tint, so the
 * button's own ring is the one white mark.
 */
internal fun trackRowPaint(selfFocused: Boolean, hasFocus: Boolean, rowFocusable: Boolean): TrackRowPaint = when {
    selfFocused && rowFocusable -> TrackRowPaint.Lit
    selfFocused || hasFocus -> TrackRowPaint.Tint
    else -> TrackRowPaint.Rest
}

/** null on a phone */
@Composable
internal fun rememberTvTrackRow(): TvTrackRowFocus? {
    val tv = LocalIsTv.current
    return if (tv) remember { TvTrackRowFocus() } else null
}

/** goes on the row BEFORE its clickable, so it reads the row's own focus */
internal fun Modifier.tvTrackRow(f: TvTrackRowFocus?, onMenu: (() -> Unit)?): Modifier =
    if (f == null) {
        this
    } else {
        this
            .focusRequester(f.row)
            .onFocusChanged { f.rowSelfFocused = it.isFocused }
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (TvTrackRowKeys.onRow(ev.key, f.rowSelfFocused, f.hasActions, onMenu != null, ev.nativeKeyEvent.repeatCount)) {
                    TrackRowKey.ToActions -> runCatching { f.firstAction.requestFocus() }.isSuccess
                    TrackRowKey.Menu -> {
                        onMenu?.invoke()
                        true
                    }
                    TrackRowKey.Stay -> true
                    else -> false
                }
            }
    }

/** an action inside a track row (like, ⋯, request): the row's remote rules */
@Composable
internal fun tvRowAction(first: Boolean, last: Boolean): Modifier {
    val f = LocalTvTrackRow.current ?: return Modifier
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    if (first) {
        DisposableEffect(f) {
            f.hasActions = true
            onDispose { f.hasActions = false }
        }
    }
    return (if (first) Modifier.focusRequester(f.firstAction) else Modifier)
        .onPreviewKeyEvent { ev ->
            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (TvTrackRowKeys.onAction(ev.key, first, last)) {
                TrackRowKey.ToRow -> runCatching { f.row.requestFocus() }.isSuccess
                TrackRowKey.Stay -> true
                TrackRowKey.RowMoveUp, TrackRowKey.RowMoveDown -> {
                    val dir = if (ev.key == Key.DirectionUp) {
                        androidx.compose.ui.focus.FocusDirection.Up
                    } else {
                        androidx.compose.ui.focus.FocusDirection.Down
                    }
                    if (runCatching { f.row.requestFocus() }.isSuccess) {
                        focusManager.moveFocus(dir)
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }
}

/** a track row keeps the heart inline; everything else sits behind the ⋯ */
@Composable
internal fun TrackRowActionIcons(
    song: SongRefPayload,
    playable: ActivePlayable?,
    likedState: LikedTracksState,
) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(likedState) { likedState.ensureLoaded() }
    val liked = likedState.isLiked(song.lib2TrackId, song.artist, song.title)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        val tv = LocalIsTv.current
        // likes are kept by song number, and this one is the friend's
        val visiting = LocalVisiting.current
        if (!visiting) IconButton(
            onClick = { scope.launch { likedState.toggle(song) } },
            modifier = Modifier
                .size(if (tv) 40.dp else 34.dp)
                .then(tvRowAction(first = true, last = playable == null))
                .dpadFocusable(androidx.compose.foundation.shape.CircleShape),
        ) {
            Icon(
                imageVector = if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = if (liked) "Unlike ${song.title}" else "Like ${song.title}",
                tint = if (liked) Color(0xFFF43F5E) else SoulSyncColors.TextSecondary,
                modifier = Modifier.size(if (tv) 20.dp else 18.dp),
            )
        }
        if (playable != null) {
            MoreActionsButton(
                item = playable.toContextItem(song),
                label = "More for ${song.title}",
                modifier = tvRowAction(first = visiting, last = true),
                size = if (tv) 40.dp else 34.dp,
                iconSize = if (tv) 20.dp else 18.dp,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddToPlaylistSheet(
    song: SongRefPayload,
    api: PlayerApiClient,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<MusicPlaylist>>(emptyList()) }
    var addedIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var loading by remember { mutableStateOf(true) }
    var naming by remember { mutableStateOf(false) }
    val mayCreate by api.playlists.mayCreate.collectAsState()
    val context = LocalContext.current.applicationContext

    LaunchedEffect(api) {
        loading = true
        (api.fetchPlaylists() as? MusicApiResult.Success)?.let { r ->
            playlists = r.data.filter { it.kind == "yours" }
        }
        loading = false
    }

    if (naming) {
        return NewPlaylistSheet(api, listOf(song), onDismiss = { naming = false }) { _, name ->
            Toast.makeText(context, "${song.title} is in $name", Toast.LENGTH_SHORT).show()
            onDismiss()
        }
    }

    AdaptiveTvSheet(
        onDismissRequest = onDismiss,
        containerColor = SoulSyncColors.Surface,
        contentColor = SoulSyncColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Add to playlist",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${song.title} · ${song.artist}",
                    color = SoulSyncColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // naming one is typing, a phone's
            if (mayCreate && !LocalIsTv.current) {
                ContextMenuRow(icon = Icons.Default.Add, label = "New playlist", tint = SoulSyncColors.AccentLight) { naming = true }
            }

            if (loading) {
                Box(modifier = Modifier.fillMaxWidth().height(90.dp), contentAlignment = Alignment.Center) {
                    Text("Loading playlists…", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
                }
            } else if (playlists.isEmpty()) {
                Text(
                    text = "No personal playlists yet.",
                    color = SoulSyncColors.TextSecondary,
                    fontSize = 13.5.sp,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(playlists, key = { it.idString }) { pl ->
                        val pid = pl.idString.toIntOrNull()
                        val isAdded = pid != null && pid in addedIds
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .dpadFocusable(RoundedCornerShape(12.dp)).clickableWhile(pid != null && !isAdded) {
                                    if (pid != null) {
                                        addedIds = addedIds + pid
                                        scope.launch {
                                            if (api.playlists.add(pid, listOf(song)) !is Reply.Ok) {
                                                addedIds = addedIds - pid
                                                Toast.makeText(context, "It couldn't be added to ${pl.name}. Try again in a moment.", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isAdded) SoulSyncColors.Accent.copy(alpha = 0.16f) else SoulSyncColors.Card,
                            border = BorderStroke(
                                1.dp,
                                if (isAdded) SoulSyncColors.Accent else SoulSyncColors.Line,
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pl.name,
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = tracks(pl.trackCount),
                                        color = SoulSyncColors.TextSecondary,
                                        fontSize = 12.sp,
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(if (isAdded) SoulSyncColors.Accent else Color.White.copy(alpha = 0.08f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isAdded) Icons.Default.Check else Icons.Default.Add,
                                        contentDescription = if (isAdded) "Added" else "Add",
                                        tint = if (isAdded) Color.Black else Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
