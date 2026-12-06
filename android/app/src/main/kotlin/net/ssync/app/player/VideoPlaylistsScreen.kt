package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.VideoPlaylistDetail
import net.ssync.player.VideoPlaylistEntry
import net.ssync.player.VideoPlaylistSummary

private fun entryToPlayable(api: PlayerApiClient, entry: VideoPlaylistEntry): ActivePlayable {
    val base = api.baseUrl.trimEnd('/')
    val art = entry.artwork?.let { if (it.startsWith("/")) "$base$it" else it }
    return ActivePlayable(
        itemType = entry.itemType,
        itemId = entry.itemId,
        title = entry.title.ifBlank { "Untitled" },
        subtitle = entry.subtitle,
        artworkUrl = art,
        streamUrl = api.streamUrl(entry.itemType, entry.itemId),
        isVideo = true,
        durationMs = (entry.durationS * 1000.0).toLong().coerceAtLeast(0L),
        parentId = entry.parentId,
    )
}

@Composable
fun VideoPlaylistsScreen(
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onDeviceRevoked: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val isTv = net.ssync.pairing.ui.LocalIsTv.current
    var playlists by remember { mutableStateOf<List<VideoPlaylistSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedId by remember { mutableStateOf<Int?>(null) }
    var detail by remember { mutableStateOf<VideoPlaylistDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    fun reloadLists() {
        scope.launch {
            loading = true
            when (val res = api.fetchVideoPlaylists()) {
                is MusicApiResult.Success -> {
                    playlists = res.data
                    error = null
                }
                is MusicApiResult.DeviceRevoked -> onDeviceRevoked()
                is MusicApiResult.Error -> error = res.message
            }
            loading = false
        }
    }

    fun loadDetail(id: Int) {
        selectedId = id
        scope.launch {
            detailLoading = true
            when (val res = api.fetchVideoPlaylist(id)) {
                is MusicApiResult.Success -> detail = res.data
                is MusicApiResult.DeviceRevoked -> onDeviceRevoked()
                is MusicApiResult.Error -> error = res.message
            }
            detailLoading = false
        }
    }

    LaunchedEffect(api) {
        reloadLists()
    }

    val currentDetail = detail
    if (selectedId != null && currentDetail != null && currentDetail.id == selectedId) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = if (isTv) TvPageEdge else 20.dp, end = if (isTv) 40.dp else 20.dp, top = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconButton(
                    onClick = {
                        selectedId = null
                        detail = null
                    },
                    modifier = Modifier.dpadFocusable(RoundedCornerShape(10.dp)),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentDetail.name,
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${currentDetail.items.size} ${if (currentDetail.items.size == 1) "video" else "videos"}",
                        color = SoulSyncColors.TextSecondary,
                        fontSize = 13.sp,
                    )
                }
                IconButton(
                    onClick = {
                        scope.launch {
                            api.deleteVideoPlaylist(currentDetail.id)
                            selectedId = null
                            detail = null
                            reloadLists()
                        }
                    },
                    modifier = Modifier.dpadFocusable(RoundedCornerShape(10.dp)),
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete playlist", tint = Color(0xFFFDA4AF))
                }
            }

            if (currentDetail.items.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvAwareButton(
                        onClick = {
                            val playables = currentDetail.items.map { entryToPlayable(api, it) }
                            coordinator.playVideo(playables.first(), playables.drop(1))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Accent),
                        modifier = Modifier.dpadFocusable(RoundedCornerShape(12.dp)),
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Text("Play all", modifier = Modifier.padding(start = 6.dp))
                    }
                    TvAwareOutlinedButton(
                        onClick = {
                            val playables = currentDetail.items.shuffled().map { entryToPlayable(api, it) }
                            coordinator.playVideo(playables.first(), playables.drop(1))
                        },
                        modifier = Modifier.dpadFocusable(RoundedCornerShape(12.dp)),
                    ) {
                        Icon(Icons.Default.Shuffle, contentDescription = null, tint = Color.White)
                        Text("Shuffle", color = Color.White, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            }

            if (detailLoading) {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SoulSyncColors.Accent)
                }
            } else if (currentDetail.items.isEmpty()) {
                Text(
                    text = "No videos in this playlist yet. Use the More menu on any movie, episode, YouTube video, or home video to add it.",
                    color = SoulSyncColors.TextSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(top = 12.dp),
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 84.dp),
                ) {
                    itemsIndexed(currentDetail.items) { idx, entry ->
                        val base = api.baseUrl.trimEnd('/')
                        val art = entry.artwork?.let { if (it.startsWith("/")) "$base$it" else it }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.05f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .tvArtFocus(RoundedCornerShape(12.dp))
                                .clickable {
                                    val playables = currentDetail.items.drop(idx).map { entryToPlayable(api, it) }
                                    if (playables.isNotEmpty()) {
                                        coordinator.playVideo(playables.first(), playables.drop(1))
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 72.dp, height = 44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color(0xFF1A1E2E)),
                                ) {
                                    SoulSyncArtwork(
                                        url = art,
                                        contentDescription = entry.title,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title.ifBlank { "Untitled" },
                                        color = Color.White,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val sub = listOfNotNull(
                                        entry.itemType.replaceFirstChar { it.uppercase() },
                                        entry.subtitle.takeIf { it.isNotBlank() },
                                    ).joinToString(" · ")
                                    Text(
                                        text = sub,
                                        color = SoulSyncColors.TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                entry.id?.let { entryId ->
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                api.removeVideoPlaylistItem(currentDetail.id, entryId)
                                                loadDetail(currentDetail.id)
                                                reloadLists()
                                            }
                                        },
                                        modifier = Modifier.dpadFocusable(RoundedCornerShape(8.dp)),
                                    ) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "Remove",
                                            tint = SoulSyncColors.TextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = if (isTv) TvPageEdge else 20.dp, end = if (isTv) 40.dp else 20.dp, top = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text(
                    text = "Video playlists",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Mix movies, episodes, YouTube, and home videos",
                    color = SoulSyncColors.TextSecondary,
                    fontSize = 13.sp,
                )
            }
            TvAwareButton(
                onClick = { creating = !creating },
                colors = ButtonDefaults.buttonColors(containerColor = SoulSyncColors.Accent),
                modifier = Modifier.dpadFocusable(RoundedCornerShape(12.dp)),
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Text("New playlist", modifier = Modifier.padding(start = 6.dp))
            }
        }

        if (creating) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TvAwareButton(
                    enabled = newName.trim().isNotEmpty(),
                    onClick = {
                        val clean = newName.trim()
                        if (clean.isEmpty()) return@TvAwareButton
                        scope.launch {
                            val res = api.createVideoPlaylist(clean)
                            if (res is MusicApiResult.Success) {
                                newName = ""
                                creating = false
                                reloadLists()
                                res.data?.id?.let { loadDetail(it) }
                            }
                        }
                    },
                    modifier = Modifier.dpadFocusable(RoundedCornerShape(12.dp)),
                ) {
                    Text("Create")
                }
            }
        }

        if (error != null) {
            Text(text = error!!, color = Color(0xFFFDA4AF), fontSize = 13.sp)
        }

        if (loading) {
            Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = SoulSyncColors.Accent)
            }
        } else if (playlists.isEmpty()) {
            Text(
                text = "No video playlists yet. Create one above or add any movie, episode, YouTube video, or home video from its More menu.",
                color = SoulSyncColors.TextSecondary,
                fontSize = 14.sp,
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 84.dp),
            ) {
                itemsIndexed(playlists) { _, pl ->
                    val base = api.baseUrl.trimEnd('/')
                    val art = pl.coverArtwork?.let { if (it.startsWith("/")) "$base$it" else it }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White.copy(alpha = 0.05f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvArtFocus(RoundedCornerShape(14.dp))
                            .clickable { loadDetail(pl.id) },
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(width = 80.dp, height = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF1A1E2E)),
                            ) {
                                SoulSyncArtwork(
                                    url = art,
                                    contentDescription = pl.name,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = pl.name,
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${pl.itemCount} ${if (pl.itemCount == 1) "video" else "videos"}",
                                    color = SoulSyncColors.TextSecondary,
                                    fontSize = 12.5.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AddToVideoPlaylistSheet(
    item: VideoPlaylistEntry,
    api: PlayerApiClient,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<VideoPlaylistSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var making by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(api) {
        loading = true
        val res = api.fetchVideoPlaylists()
        if (res is MusicApiResult.Success) {
            playlists = res.data
        }
        loading = false
    }

    AdaptiveTvSheet(
        onDismissRequest = onDismiss,
        containerColor = SoulSyncColors.Panel2,
        contentColor = Color.White,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Add to video playlist",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = item.title,
                color = SoulSyncColors.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            if (making) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("New playlist name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TvAwareButton(
                        enabled = newName.trim().isNotEmpty(),
                        onClick = {
                            val clean = newName.trim()
                            if (clean.isEmpty()) return@TvAwareButton
                            scope.launch {
                                val res = api.createVideoPlaylist(clean, "", listOf(item))
                                if (res is MusicApiResult.Success) {
                                    note = "Added to $clean"
                                    onDismiss()
                                } else {
                                    note = "Could not create playlist"
                                }
                            }
                        },
                        modifier = Modifier.dpadFocusable(RoundedCornerShape(10.dp)),
                    ) {
                        Text("Create")
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .dpadFocusable(RoundedCornerShape(10.dp))
                        .clickable { making = true }
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = SoulSyncColors.AccentLight)
                    Text("New video playlist", color = SoulSyncColors.AccentLight, fontWeight = FontWeight.SemiBold)
                }
            }

            if (loading) {
                CircularProgressIndicator(
                    color = SoulSyncColors.Accent,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(12.dp),
                )
            } else {
                playlists.forEach { pl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(10.dp))
                            .dpadFocusable(RoundedCornerShape(10.dp))
                            .clickable {
                                scope.launch {
                                    val res = api.addVideoPlaylistItem(pl.id, item)
                                    if (res is MusicApiResult.Success) {
                                        onDismiss()
                                    } else {
                                        note = "Could not add to ${pl.name}"
                                    }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(pl.name, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "${pl.itemCount} ${if (pl.itemCount == 1) "video" else "videos"}",
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            if (note != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(note!!, color = SoulSyncColors.AccentLight, fontSize = 12.5.sp)
            }
        }
    }
}
