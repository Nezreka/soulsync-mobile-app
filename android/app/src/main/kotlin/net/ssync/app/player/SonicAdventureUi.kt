package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.LibSong
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.SonicAdventure

/** the words a sonic adventure answers with: pure, so they're tested */
internal object SonicAdventureText {
    fun result(adventure: SonicAdventure?, toTitle: String): String = when {
        adventure == null -> "Couldn't plan that journey"
        adventure.tracks.size >= 2 -> "A journey of ${adventure.tracks.size} songs to “$toTitle”"
        adventure.reason == "not_analysed" ->
            "The sound analysis hasn't reached one of these songs yet. Try another."
        adventure.reason == "not_playable" -> "That song isn't one this profile can play"
        else -> "No journey between these two yet"
    }

    /** started when there's somewhere to go: at least the two ends */
    fun playable(adventure: SonicAdventure?): Boolean = (adventure?.tracks?.size ?: 0) >= 2
}

/**
 * plexamp's sonic adventure: from this song to one you pick, through the
 * songs between them that sound like the way there. search for where to
 * end, pick it, and the journey plays from the first song
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SonicAdventureSheet(
    fromId: Int,
    fromTitle: String,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    var query by remember { mutableStateOf("") }
    var songs by remember { mutableStateOf<List<LibSong>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            songs = emptyList()
            return@LaunchedEffect
        }
        delay(300L)
        songs = (api.quickSearchMusic(q, artists = 0, albums = 0, songs = 15) as? MusicApiResult.Success)
            ?.data?.songs.orEmpty().filter { it.id != fromId }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = SoulSyncColors.PanelSolid,
        contentColor = SoulSyncColors.TextPrimary,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Explore, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(24.dp))
                Column {
                    Text("Sonic adventure", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text(
                        "From “$fromTitle” to a song you pick, through the songs that sound like the way there.",
                        fontSize = 12.5.sp, color = SoulSyncColors.TextSecondary,
                    )
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; note = null },
                placeholder = { Text("Where to? Search your songs", fontSize = 14.sp) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            note?.let { Text(it, fontSize = 13.sp, color = SoulSyncColors.AccentLight) }
            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text("Planning the journey…", fontSize = 13.sp, color = SoulSyncColors.TextSecondary)
                }
            }
            LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(songs, key = { it.id }) { song ->
                    val shape = RoundedCornerShape(10.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(Color.White.copy(alpha = 0.04f))
                            .dpadFocusable(shape)
                            .clickable(enabled = !busy) {
                                busy = true
                                note = null
                                scope.launch {
                                    val adv = (api.fetchSonicAdventure(fromId, song.id) as? MusicApiResult.Success)?.data
                                    val line = SonicAdventureText.result(adv, song.title)
                                    busy = false
                                    if (adv != null && SonicAdventureText.playable(adv)) {
                                        val queue = adv.tracks.map { TrackRadioStarter.playable(api, it) }
                                        coordinator.playAudio(queue.first(), queue.drop(1))
                                        android.widget.Toast.makeText(appContext, line, android.widget.Toast.LENGTH_SHORT).show()
                                        onDismiss()
                                    } else {
                                        note = line
                                    }
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(song.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = listOfNotNull(song.artistName, song.albumTitle).filter { it.isNotBlank() }.joinToString(" · ")
                        if (sub.isNotBlank()) {
                            Text(sub, fontSize = 12.5.sp, color = SoulSyncColors.TextSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** now playing's way into a sonic adventure: beside the EQ pill */
@Composable
internal fun AdventurePill(onClick: () -> Unit) {
    val shape = androidx.compose.foundation.shape.CircleShape
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .padding(start = 8.dp)
            .size(34.dp)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.10f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), shape)
            .dpadFocusable(shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.Explore, contentDescription = "Sonic adventure", tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

