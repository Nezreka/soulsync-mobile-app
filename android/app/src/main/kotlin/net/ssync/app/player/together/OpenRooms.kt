package net.ssync.app.player.together

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.network.VisitPaths
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.PlayerApiClient
import net.ssync.player.together.ListeningParty
import net.ssync.player.together.ListeningRooms
import net.ssync.player.together.RoomReply

private const val LOOK_MS = 12_000L

/** the listening parties going on now, while a page shows them. a friend's server has none for you */
@Composable
internal fun rememberOpenRooms(api: PlayerApiClient): State<List<ListeningParty>> {
    val rooms = remember(api) { mutableStateOf<List<ListeningParty>>(emptyList()) }
    val mine by ListeningRooms.room.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(api, mine?.party?.id, lifecycle) {
        if (VisitPaths.friendId(api.baseUrl) != null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                // no answer: what was there stays
                (ListeningRooms.list() as? RoomReply.Ok)?.let { rooms.value = it.data }
                delay(LOOK_MS)
            }
        }
    }
    return rooms
}

/** on top of a page: somebody plays music for everyone, come in */
internal fun LazyListScope.openRooms(rooms: List<ListeningParty>, api: PlayerApiClient) {
    rooms.forEach { p -> item(key = "room ${p.id}", contentType = "room") { OpenRoom(p, api, Modifier.padding(bottom = 10.dp)) } }
}

@Composable
internal fun OpenRoom(p: ListeningParty, api: PlayerApiClient, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val room by ListeningRooms.room.collectAsState()
    val mine = room?.party?.id == p.id
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .tvArtFocus(shape)
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(SoulSyncColors.Accent.copy(alpha = 0.28f), Color.White.copy(alpha = 0.05f))))
            .border(1.dp, Color.White.copy(alpha = 0.12f), shape)
            .clickable { if (mine) ListenTogether.open = true else scope.launch { ListenTogether.join(p.id) } }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SoulSyncArtwork(api.artwork.resolve(p.music?.song?.artwork), null, Modifier.size(58.dp).clip(RoundedCornerShape(12.dp)), fallbackIcon = Icons.Default.MusicNote)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (p.status == "playing") LiveDot()
                Text(
                    "${p.host.name} · ${RoomText.listening(p.here.size)}",
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(p.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(RoomText.playing(p), color = SoulSyncColors.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.clip(CircleShape).background(SoulSyncColors.Accent).padding(horizontal = 14.dp, vertical = 8.dp)) {
            Text(if (mine) "Open" else "Join", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun LiveDot() {
    val glow by rememberInfiniteTransition(label = "live").animateFloat(1f, 0.35f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "live")
    Box(Modifier.size(7.dp).graphicsLayer { alpha = glow }.clip(CircleShape).background(SoulSyncColors.AccentLight))
}
