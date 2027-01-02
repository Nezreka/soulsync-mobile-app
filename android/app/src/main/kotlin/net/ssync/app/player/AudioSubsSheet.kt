package net.ssync.app.player

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.AudioDelay
import net.ssync.player.HlsQualityOption
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerVolumes
import net.ssync.player.SubtitleCandidate
import kotlin.math.roundToInt

private val SUB_LANGS = listOf("en", "es", "fr", "de", "it", "pt", "ja", "ko", "zh", "nl", "pl", "ru")

/** what the player does for the panel. made once, outside the hud's big lambda */
class AudioSubsActions(
    /** "direct" or an hls quality id */
    val pickQuality: (String) -> Unit,
    /** one of the file's audio tracks in direct play: its number and exoplayer's group */
    val pickPlayerAudio: (Int, Tracks.Group) -> Unit,
    /** one of the file's audio tracks on a converted stream */
    val pickServerAudio: (Int) -> Unit,
    /** a downloaded subtitle the server can't show in place: reopen the stream at the same spot */
    val reloadStream: () -> Unit,
    /** the audio sync control; null when this stream can't be synced */
    val openSync: (() -> Unit)?,
    val dismiss: () -> Unit,
)

/**
 * the Audio & Subtitles panel. its own function so it skips when the player
 * recomposes, and a lazy list so opening it only builds the rows on screen
 * (with every subtitle of a big file it used to build them all in one frame,
 * the shield took a second or more to show it)
 */
@OptIn(UnstableApi::class)
@Composable
fun AudioSubsSheet(
    player: Player,
    api: PlayerApiClient,
    serverSubs: ServerSubtitleState,
    itemType: String,
    itemId: String,
    qualities: List<HlsQualityOption>,
    selectedQuality: String,
    usingTranscode: Boolean,
    audioIndex: Int,
    syncMs: Int,
    actions: AudioSubsActions,
    /** "audio": tracks, subtitles and sync. "video": quality and brightness */
    mode: String = "audio",
) {
    val isTv = LocalIsTv.current
    val canSearchSubs = mode == "audio" && (itemType == "movie" || itemType == "episode") && itemId.toIntOrNull() != null
    var sheetTab by remember { mutableStateOf("tracks") } // "tracks" | "search"
    AdaptiveTvSheet(
        onDismissRequest = actions.dismiss,
        containerColor = SoulSyncColors.Surface,
        contentColor = Color.White,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (isTv) Modifier else Modifier.heightIn(max = 620.dp)),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "head") {
                SheetHeader(if (mode == "video") "Video" else "Audio & Subtitles", canSearchSubs, sheetTab) { sheetTab = it }
            }
            if (mode == "video") {
                videoItems(qualities, selectedQuality, usingTranscode, actions)
            } else if (sheetTab == "tracks") {
                tracksItems(player, serverSubs, qualities, selectedQuality, usingTranscode, audioIndex, syncMs, actions)
            } else {
                item(key = "search") {
                    SubtitleSearch(api, serverSubs, itemType, itemId, usingTranscode, actions)
                }
            }
        }
    }
}

@Composable
private fun SheetHeader(title: String, canSearchSubs: Boolean, tab: String, onTab: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
        if (canSearchSubs) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.4f))
                    .border(1.dp, SoulSyncColors.Line, CircleShape)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf("tracks" to "Tracks", "search" to "Find Subtitles").forEach { (key, label) ->
                    val on = tab == key
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.25f) else Color.Transparent)
                            .clickable { onTab(key) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = label,
                            color = if (on) Color.White else SoulSyncColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

/** the Video panel: the stream's quality and the picture's brightness */
private fun LazyListScope.videoItems(
    qualities: List<HlsQualityOption>,
    selectedQuality: String,
    usingTranscode: Boolean,
    actions: AudioSubsActions,
) {
    if (qualities.isNotEmpty()) {
        item(key = "q-head") { SectionLabel("QUALITY") }
        item(key = "q-direct") {
            TrackOptionRow("Direct Play (Original)", selectedQuality == "direct" && !usingTranscode) {
                actions.pickQuality("direct")
            }
        }
        items(qualities, key = { "q-" + it.id }) { q ->
            TrackOptionRow(if (q.id == "original") "${q.label} (HLS)" else q.label, selectedQuality == q.id) {
                actions.pickQuality(q.id)
            }
        }
    }
    item(key = "b-head") { SectionLabel("BRIGHTNESS") }
    items(BRIGHTNESS_STEPS, key = { "b-$it" }) { step ->
        val now = PlayerDevicePrefs.state.collectAsState().value.brightness
        TrackOptionRow("${(step * 100).roundToInt()}%", kotlin.math.abs(now - step) < 0.08f) {
            PlayerDevicePrefs.update { it.copy(brightness = step) }
        }
    }
}

/** the picture's brightness steps, brightest first (the same steps as Settings) */
internal val BRIGHTNESS_STEPS = PlayerDevicePrefs.BRIGHTNESS_STEPS.sortedDescending()

@OptIn(UnstableApi::class)
private fun LazyListScope.tracksItems(
    player: Player,
    serverSubs: ServerSubtitleState,
    qualities: List<HlsQualityOption>,
    selectedQuality: String,
    usingTranscode: Boolean,
    audioIndex: Int,
    syncMs: Int,
    actions: AudioSubsActions,
) {
    // what the player has right now: plain reads, nothing to wait for
    val groups = player.currentTracks.groups
    val audioGroups = groups.filter { it.type == C.TRACK_TYPE_AUDIO }
    val textGroups = groups.filter { it.type == C.TRACK_TYPE_TEXT }

    item(key = "v-head") { SectionLabel("VOLUME") }
    item(key = "volume") { VolumeControl(PlayerVolumes.video(LocalContext.current), first = true) }

    item(key = "e-head") { SectionLabel("EVEN SOUND") }
    item(key = "even") { EvenSoundControl() }
    item(key = "voices") { ClearVoicesControl() }

    item(key = "a-head") { SectionLabel("AUDIO TRACKS") }
    if (usingTranscode && serverSubs.audio.size > 1) {
        // a converted stream carries one track: the file's list comes from the server
        items(serverSubs.audio, key = { "sa-" + it.index }) { t ->
            ServerAudioRow(t, t.index == audioIndex) { actions.pickServerAudio(t.index) }
        }
    } else if (audioGroups.isEmpty()) {
        item(key = "a-none") { Text("Default audio stream", color = SoulSyncColors.TextSoft, fontSize = 13.sp) }
    } else {
        audioGroups.forEachIndexed { gIdx, group ->
            item(key = "a-$gIdx") {
                TrackOptionRow(trackLabel(group, "Audio Track ${gIdx + 1}"), group.isSelected) {
                    actions.pickPlayerAudio(gIdx, group)
                }
            }
        }
    }
    actions.openSync?.let { open ->
        item(key = "sync") { AudioSyncLinkRow(syncMs, open) }
    }

    item(key = "s-head") { SectionLabel("SUBTITLES") }
    item(key = "s-off") {
        TrackOptionRow("Off", textGroups.none { it.isSelected } && serverSubs.selected == null && (!usingTranscode || serverSubs.tracks.burn == null)) {
            if (serverSubs.pick(null) && usingTranscode) actions.reloadStream()
            serverSubs.tracks.hideText(player)
            actions.dismiss()
        }
    }
    // the server's text subtitles, drawn by the app (works on a converted stream too)
    val serverText = serverSubs.textSubtitles
    items(serverText, key = { "ss-" + it.id }) { sub ->
        ServerSubtitleRow(sub = sub, selected = serverSubs.selected?.id == sub.id) {
            if (serverSubs.pick(sub) && usingTranscode) actions.reloadStream()
            actions.dismiss()
        }
    }
    // a converted film carries no subtitles: the pictures are drawn into it by the server
    if (usingTranscode) {
        items(serverSubs.pictureSubtitles, key = { "sp-" + it.id }) { sub ->
            ServerSubtitleRow(
                sub = sub,
                selected = net.ssync.player.FileTracks.numberOf(sub.id) == serverSubs.tracks.burn,
                note = serverSubs.pictureNote?.takeIf { it.first == sub.id }?.second,
            ) {
                serverSubs.pickDrawn(sub) {
                    actions.reloadStream()
                    actions.dismiss()
                }
            }
        }
    }
    // the player's own ones: all of them, or only picture ones the server can't send as text
    val ownGroups = if (serverText.isEmpty()) textGroups else textGroups.filter { FilmTracks.found(it).picture }
    ownGroups.forEachIndexed { gIdx, group ->
        item(key = "t-$gIdx") {
            TrackOptionRow(trackLabel(group, "Subtitle ${gIdx + 1}"), group.isSelected && serverSubs.selected == null) {
                serverSubs.pickOwn(serverSubs.tracks.idOf(player, group))
                serverSubs.tracks.show(player, group)
                actions.dismiss()
            }
        }
    }
    if (serverSubs.selected != null) {
        item(key = "s-delay") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    serverSubs.loadingCues -> Text("Loading subtitle…", color = SoulSyncColors.TextSoft, fontSize = 12.sp)
                    serverSubs.cueError != null -> Text(serverSubs.cueError.orEmpty(), color = SoulSyncColors.AccentLight, fontSize = 12.sp)
                }
                SubtitleDelayControl(serverSubs)
            }
        }
    }
}

@OptIn(UnstableApi::class)
private fun trackLabel(group: Tracks.Group, fallback: String): String {
    val fmt = group.getTrackFormat(0)
    return listOfNotNull(fmt.label, fmt.language?.uppercase()).joinToString(" · ").ifBlank { fallback }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        color = SoulSyncColors.TextSecondary,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/** one line under the audio tracks: where the sync lives now, and what it's set to */
@Composable
private fun AudioSyncLinkRow(ms: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .border(1.dp, SoulSyncColors.Line, RoundedCornerShape(10.dp))
            .dpadFocusable(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Audio sync", color = SoulSyncColors.TextSoft, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text(
            AudioDelay.describe(ms),
            color = if (ms == 0) SoulSyncColors.TextSecondary else SoulSyncColors.AccentLight,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ServerAudioRow(t: net.ssync.player.ServerAudioTrack, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) SoulSyncColors.Accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (selected) SoulSyncColors.Accent.copy(alpha = 0.55f) else SoulSyncColors.Line, RoundedCornerShape(10.dp))
            .dpadFocusable(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = t.label,
            color = if (selected) Color.White else SoulSyncColors.TextSoft,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
        val detail = t.detail
        if (detail.isNotEmpty()) Text(detail, color = SoulSyncColors.TextSecondary, fontSize = 11.sp)
    }
}

@Composable
internal fun TrackOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) SoulSyncColors.Accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (selected) SoulSyncColors.Accent.copy(alpha = 0.55f) else SoulSyncColors.Line, RoundedCornerShape(10.dp))
            .dpadFocusable(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else SoulSyncColors.TextSoft,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

/** Find Subtitles: SoulSync's subtitle providers, asked only when this tab opens */
@Composable
private fun SubtitleSearch(
    api: PlayerApiClient,
    serverSubs: ServerSubtitleState,
    itemType: String,
    itemId: String,
    usingTranscode: Boolean,
    actions: AudioSubsActions,
) {
    val scope = rememberCoroutineScope()
    var subLang by remember { mutableStateOf("en") }
    var subCandidates by remember { mutableStateOf<List<SubtitleCandidate>>(emptyList()) }
    var searchingSubs by remember { mutableStateOf(false) }
    var subStatus by remember { mutableStateOf<String?>(null) }
    val idInt = itemId.toIntOrNull()

    LaunchedEffect(subLang) {
        if (idInt == null) return@LaunchedEffect
        searchingSubs = true
        subStatus = null
        when (val res = api.searchSubtitles(itemType, idInt, subLang)) {
            is MusicApiResult.Success -> subCandidates = res.data
            is MusicApiResult.Error -> subStatus = res.message
            MusicApiResult.DeviceRevoked -> Unit
        }
        searchingSubs = false
    }

    fun download(cand: SubtitleCandidate) {
        val id = idInt ?: return
        subStatus = "Downloading subtitle…"
        scope.launch {
            when (val r = api.downloadSubtitle(itemType, id, subLang, cand.candidateId)) {
                is MusicApiResult.Success -> {
                    // the new file sits beside the video: show it from the server, no reload
                    if (serverSubs.loaded && serverSubs.refreshTracks()) {
                        val saved = serverSubs.textSubtitles.lastOrNull {
                            it.external && !it.ai && net.ssync.player.SubtitleLanguages.same(it.language, subLang)
                        }
                        if (saved != null) {
                            subStatus = "Subtitle saved."
                            if (serverSubs.pick(saved) && usingTranscode) actions.reloadStream()
                            actions.dismiss()
                            return@launch
                        }
                    }
                    subStatus = "Subtitle saved! Reloading stream…"
                    actions.reloadStream()
                    actions.dismiss()
                }
                is MusicApiResult.Error -> subStatus = r.message
                MusicApiResult.DeviceRevoked -> Unit
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(SUB_LANGS, key = { it }) { code ->
                val on = subLang == code
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f))
                        .border(1.dp, if (on) SoulSyncColors.Accent.copy(alpha = 0.6f) else SoulSyncColors.Line, CircleShape)
                        .clickable { subLang = code }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(code.uppercase(), color = if (on) Color.White else SoulSyncColors.TextSoft, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (serverSubs.canAi) {
            AiSubtitleRow(state = serverSubs, lang = subLang) { made ->
                if (serverSubs.pick(made) && usingTranscode) actions.reloadStream()
                actions.dismiss()
            }
        }
        subStatus?.let { Text(it, color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        when {
            searchingSubs -> Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(color = SoulSyncColors.AccentLight, modifier = Modifier.size(22.dp))
                Spacer(modifier = Modifier.width(10.dp))
                Text("Searching subtitle providers…", color = SoulSyncColors.TextSoft, fontSize = 13.sp)
            }
            subCandidates.isEmpty() ->
                Text("No subtitle matches found for ${subLang.uppercase()}.", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
            else -> subCandidates.forEach { cand -> CandidateRow(cand) { download(cand) } }
        }
    }
}

@Composable
private fun CandidateRow(cand: SubtitleCandidate, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (cand.hashMatch) SoulSyncColors.Accent.copy(alpha = 0.5f) else SoulSyncColors.Line, RoundedCornerShape(10.dp))
            .dpadFocusable(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = cand.title.ifBlank { "${cand.provider} (${cand.language})" },
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(cand.provider)
                    if (cand.hashMatch) append(" · HASH MATCH")
                    if (cand.hi) append(" · HI")
                    if (cand.forced) append(" · Forced")
                    if (cand.score > 0) append(" · ${cand.score.roundToInt()}%")
                },
                color = if (cand.hashMatch) SoulSyncColors.AccentLight else SoulSyncColors.TextSecondary,
                fontSize = 11.sp,
            )
        }
        Icon(Icons.Default.Download, contentDescription = "Download subtitle", tint = SoulSyncColors.AccentLight, modifier = Modifier.size(18.dp))
    }
}
