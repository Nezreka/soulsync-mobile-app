package net.ssync.app.player

import net.ssync.pairing.ui.dpadFocusable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.RemoteCommand
import net.ssync.player.RemoteNow
import net.ssync.player.RemoteTarget

/**
 * "play on": a phone drives a SoulSync TV through the server.
 *
 * the TV side ([RemoteInbox]) waits on its inbox while the app is open and
 * does what arrives: play a title, pause, seek, skip, stop. music goes
 * through the coordinator; a video through [RemoteVideoBus], which the video
 * player listens on. the phone side lists its other screens in the cast
 * sheet ([RemoteTargetsSection]) and drives one from [RemoteControlSheet].
 */
internal object RemoteVideoBus {
    /** "play", "pause", "toggle", "seek" (args.ms), "seek_by" (args.ms), "stop" */
    val commands = MutableSharedFlow<Pair<String, Long>>(extraBufferCapacity = 8)
}

private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
private fun JsonObject.long(key: String): Long? = this[key]?.jsonPrimitive?.longOrNull

/** the TV: wait for commands while the app is open, and do them */
@Composable
internal fun RemoteInbox(api: PlayerApiClient, coordinator: PlaybackCoordinator) {
    LaunchedEffect(api) {
        while (isActive) {
            val asked = System.currentTimeMillis()
            when (val r = api.pollRemoteInbox(waitSeconds = 25)) {
                is MusicApiResult.Success -> {
                    r.data.forEach { runCatching { handle(api, coordinator, it) } }
                    // nothing, and at once (the server holds only so many
                    // waits): a short rest instead of a tight loop
                    if (r.data.isEmpty() && System.currentTimeMillis() - asked < 2_000L) delay(4_000L)
                }
                // an older server has no inbox: ask again much later
                is MusicApiResult.Error -> delay(if (r.message.contains("404")) 300_000L else 5_000L)
                MusicApiResult.DeviceRevoked -> return@LaunchedEffect
            }
        }
    }
}

private fun handle(api: PlayerApiClient, coordinator: PlaybackCoordinator, cmd: RemoteCommand) {
    val a = cmd.args
    val video = coordinator.activeItem?.isVideo == true
    when (cmd.action) {
        "play_item" -> {
            val type = a.str("item_type") ?: return
            val id = a.str("item_id") ?: return
            val part = a.str("part")
            val isVideo = type != "track" && type != "podcast" && type != "audiobook"
            val item = ActivePlayable(
                itemType = type,
                itemId = id,
                title = a.str("title").orEmpty(),
                subtitle = a.str("subtitle").orEmpty(),
                artworkUrl = api.artwork.resolve(a.str("artwork")) ?: api.artwork.forItem(type, id, preferBackdrop = isVideo),
                streamUrl = if (part != null) api.streamUrl(type, id, part) else api.streamUrl(type, id),
                isVideo = isVideo,
                resumePositionMs = a.long("position_ms") ?: 0L,
                parentId = a.str("parent_id"),
                part = part,
            )
            if (isVideo) coordinator.playVideo(item) else coordinator.playAudio(item)
        }
        "enqueue" -> {
            val type = a.str("item_type") ?: return
            val id = a.str("item_id") ?: return
            val part = a.str("part")
            val isVideo = type != "track" && type != "podcast" && type != "audiobook"
            val item = ActivePlayable(
                itemType = type,
                itemId = id,
                title = a.str("title").orEmpty(),
                subtitle = a.str("subtitle").orEmpty(),
                artworkUrl = api.artwork.resolve(a.str("artwork")) ?: api.artwork.forItem(type, id, preferBackdrop = isVideo),
                streamUrl = if (part != null) api.streamUrl(type, id, part) else api.streamUrl(type, id),
                isVideo = isVideo,
                parentId = a.str("parent_id"),
                part = part,
            )
            if (isVideo) coordinator.queueVideoNext(item) else coordinator.enqueueAudio(item)
        }
        "play", "pause", "toggle" -> if (video) {
            RemoteVideoBus.commands.tryEmit(cmd.action to 0L)
        } else {
            val playing = coordinator.isPlaying
            if (cmd.action == "toggle" || (cmd.action == "play") != playing) coordinator.togglePlayPause()
        }
        "seek" -> {
            val ms = a.long("ms") ?: return
            if (video) RemoteVideoBus.commands.tryEmit("seek" to ms) else coordinator.seekTo(ms)
        }
        "seek_by" -> {
            val ms = a.long("ms") ?: return
            if (video) RemoteVideoBus.commands.tryEmit("seek_by" to ms) else coordinator.seekTo(coordinator.positionMs + ms)
        }
        "next" -> if (video) coordinator.playNextVideo(autoplay = false) else coordinator.skipNext()
        "prev" -> if (video) RemoteVideoBus.commands.tryEmit("seek" to 0L) else coordinator.skipPrevious()
        "stop" -> if (video) RemoteVideoBus.commands.tryEmit("stop" to 0L) else coordinator.stopPlayback()
    }
}

/** the phone: its other screens, at the top of the cast sheet */
@Composable
internal fun RemoteTargetsSection(api: PlayerApiClient, onPick: (RemoteTarget) -> Unit) {
    var targets by remember { mutableStateOf<List<RemoteTarget>>(emptyList()) }
    LaunchedEffect(api) {
        (api.fetchRemoteTargets() as? MusicApiResult.Success)?.let { targets = it.data.filter { t -> t.online } }
    }
    if (targets.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Your SoulSync screens", color = SoulSyncColors.TextSoft, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        targets.forEach { t ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                    .clickable { onPick(t) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Icon(Icons.Default.Tv, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.name.ifBlank { "SoulSync TV" }, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        t.now?.let { n -> (if (n.playing) "Playing " else "Paused: ") + n.title } ?: "Ready",
                        color = SoulSyncColors.TextSoft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** what the phone is playing, as a play_item command (the hand-off) */
private fun handOff(item: ActivePlayable, positionMs: Long): JsonObject = buildJsonObject {
    put("item_type", item.itemType)
    put("item_id", item.itemId)
    put("title", item.title)
    put("subtitle", item.subtitle)
    item.parentId?.let { put("parent_id", it) }
    item.part?.let { put("part", it) }
    put("position_ms", positionMs)
}

/**
 * the phone as a remote for one TV: what it's playing, a seek bar, and the
 * buttons. with something playing on the phone, "play on <tv>" sends it
 * there at the same spot and pauses it here
 */
@Composable
internal fun RemoteControlSheet(
    api: PlayerApiClient,
    target: RemoteTarget,
    phoneItem: ActivePlayable?,
    phonePositionMs: Long,
    onHandedOff: () -> Unit,
    onDismiss: () -> Unit,
    /** take what the TV is playing onto this phone, from where it is */
    onBringBack: ((RemoteNow) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(target) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    // what the TV is doing, every couple of seconds while this is open
    LaunchedEffect(target.deviceId) {
        while (isActive) {
            (api.fetchRemoteTargets() as? MusicApiResult.Success)?.data
                ?.firstOrNull { it.deviceId == target.deviceId }
                ?.let { state = it }
            delay(2_000L)
        }
    }
    fun send(action: String, args: JsonObject = JsonObject(emptyMap())) {
        scope.launch { api.sendRemoteCommand(target.deviceId, action, args) }
    }
    val now = state.now
    AdaptiveTvSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Tv, contentDescription = null, tint = SoulSyncColors.AccentLight)
                Text(state.name.ifBlank { "SoulSync TV" }, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            if (phoneItem != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(999.dp))
                        .background(SoulSyncColors.Accent)
                        .clickable {
                            send("play_item", handOff(phoneItem, phonePositionMs))
                            onHandedOff()
                        }
                        .padding(vertical = 13.dp),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Play \"${phoneItem.title}\" here",
                        color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (now == null) {
                Text("Nothing playing on it yet.", color = SoulSyncColors.TextSoft, fontSize = 14.sp)
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.08f)),
                ) {
                    val art = api.artwork.resolve(now.artwork) ?: api.artwork.forItem(now.itemType, now.itemId, preferBackdrop = false)
                    if (art != null) {
                        AsyncImage(
                            model = art, contentDescription = null, contentScale = ContentScale.Crop,
                            imageLoader = LocalSoulSyncImageLoader.current,
                            modifier = Modifier.size(64.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(now.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    now.subtitle?.takeIf { it.isNotBlank() }?.let {
                        Text(it, color = SoulSyncColors.TextSoft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            val dur = (now.duration ?: 0.0).toFloat()
            if (dur > 0f) {
                Column {
                    Slider(
                        value = (scrub ?: now.position.toFloat()).coerceIn(0f, dur),
                        onValueChange = { scrub = it },
                        onValueChangeFinished = {
                            scrub?.let { s -> send("seek", buildJsonObject { put("ms", (s * 1000).toLong()) }) }
                            scrub = null
                        },
                        valueRange = 0f..dur,
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = SoulSyncColors.Accent),
                    )
                    Row(Modifier.fillMaxWidth()) {
                        Text(clock((scrub ?: now.position.toFloat()).toDouble()), color = SoulSyncColors.TextSoft, fontSize = 12.sp)
                        Spacer(Modifier.weight(1f))
                        Text(clock(dur.toDouble()), color = SoulSyncColors.TextSoft, fontSize = 12.sp)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RemoteButton(Icons.Default.SkipPrevious, "Previous") { send("prev") }
                RemoteButton(Icons.Default.Replay10, "Back 10 seconds") { send("seek_by", buildJsonObject { put("ms", -10_000L) }) }
                RemoteButton(if (now.playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (now.playing) "Pause" else "Play", big = true) {
                    send("toggle")
                    state = state.copy(now = now.copy(playing = !now.playing))
                }
                RemoteButton(Icons.Default.Forward10, "Forward 10 seconds") { send("seek_by", buildJsonObject { put("ms", 10_000L) }) }
                RemoteButton(Icons.Default.SkipNext, "Next") { send("next") }
            }
            if (onBringBack != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(999.dp))
                        .background(SoulSyncColors.Accent)
                        .clickable {
                            // the tv's place right now, then the tv stops
                            val at = now.position + if (now.playing) 0.5 else 0.0
                            onBringBack(now.copy(position = at))
                            send("stop")
                            onDismiss()
                        }
                        .padding(vertical = 12.dp),
                ) {
                    Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Watch on this phone", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(999.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                    .clickable { send("stop") }
                    .padding(vertical = 11.dp),
            ) {
                Icon(Icons.Default.Stop, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Stop on the TV", color = Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun RemoteButton(icon: ImageVector, label: String, big: Boolean = false, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(if (big) 64.dp else 48.dp)
            .clip(CircleShape)
            .background(if (big) Color.White else Color.White.copy(alpha = 0.08f))
            .dpadFocusable(CircleShape).clickable(onClick = onClick),
    ) {
        Icon(icon, contentDescription = label, tint = if (big) SoulSyncColors.Ink else Color.White, modifier = Modifier.size(if (big) 32.dp else 24.dp))
    }
}

private fun clock(seconds: Double): String {
    val s = seconds.toLong().coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
