package net.ssync.app.player

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.pairing.ui.tvRowArtFocus
import net.ssync.player.ArtistTopTrack
import net.ssync.player.LibSong
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicNextClient
import net.ssync.player.PlayerApiClient
import net.ssync.player.SonicAdventure
import net.ssync.player.orNull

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
 * a sonic adventure being planned: from one song to the one picked, through
 * songs that get closer to it one by one. the way is shown before it plays
 */
internal class AdventurePlanner(private val api: PlayerApiClient, val fromId: Int, val fromTitle: String) {
    var to by mutableStateOf<LibSong?>(null)
        private set
    var way by mutableStateOf<List<ArtistTopTrack>>(emptyList())
        private set
    var songs by mutableStateOf(12)
        private set
    var note by mutableStateOf<String?>(null)
        private set
    /** the song it's asking the server about */
    var asking by mutableStateOf<Int?>(null)
        private set

    /** the songs between of the ways it already showed */
    private var tried = emptyList<Int>()

    suspend fun go(song: LibSong, length: Int = songs) = ask(song, length, avoid = emptyList())

    /** the same two ends, through other songs */
    suspend fun anotherWay() {
        to?.let { ask(it, songs, avoid = tried) }
    }

    fun anotherSong() {
        to = null
        way = emptyList()
        note = null
    }

    private suspend fun ask(song: LibSong, length: Int, avoid: List<Int>) {
        if (asking != null) return
        asking = song.id
        note = null
        val answer = api.next.adventure(fromId, song.id, length, avoid).orNull()
        asking = null
        when {
            !SonicAdventureText.playable(answer) -> note = SonicAdventureText.result(answer, song.title)
            // an older server doesn't steer round them, or there is no other
            avoid.isNotEmpty() && answer!!.tracks.map { it.id } == way.map { it.id } -> note = "No other way between these two"
            else -> {
                to = song
                songs = length
                way = answer!!.tracks
                tried = (avoid + way.drop(1).dropLast(1).map { it.id }).takeLast(MusicNextClient.MOST_AVOIDED)
            }
        }
    }

    /** plays it. from the song playing, it plays on and the rest of the way follows */
    fun play(coordinator: PlaybackCoordinator): String {
        val queue = way.map { TrackRadioStarter.playable(api, it) }
        val cur = coordinator.activeItem
        if (cur?.itemType == "track" && cur.itemId == queue.first().itemId) {
            if (!coordinator.replaceUpNext(queue.drop(1))) return QueueText.onCast(coordinator.castMusicOn)
        } else {
            coordinator.playAudio(queue.first(), queue.drop(1))
        }
        return "Sonic adventure to ${to?.title.orEmpty()}: ${queue.size} songs"
    }

    companion object {
        val LENGTHS = listOf(8, 12, 20, 30)
    }
}

/** pick where it ends, look at the way there, play it */
@Composable
internal fun SonicAdventureSheet(
    fromId: Int,
    fromTitle: String,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onDismiss: () -> Unit,
) {
    // from the song it was opened on, also when the next one starts meanwhile
    val planner = remember { AdventurePlanner(api, fromId, fromTitle) }
    AdaptiveTvSheet(onDismissRequest = onDismiss, containerColor = SoulSyncColors.PanelSolid, contentColor = SoulSyncColors.TextPrimary) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AdventureHead(planner)
            if (planner.to == null) AdventurePicker(planner, api)
            else AdventureWay(planner, api, coordinator, onDismiss)
        }
    }
}

@Composable
private fun AdventureHead(planner: AdventurePlanner) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Default.Explore, contentDescription = null, tint = SoulSyncColors.AccentLight, modifier = Modifier.size(24.dp))
        Column {
            Text("Sonic adventure", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            val to = planner.to
            Text(
                if (to == null) "From “${planner.fromTitle}” to a song you pick, through songs that get closer to it one by one."
                else "From “${planner.fromTitle}” to “${to.title}”",
                fontSize = 12.5.sp, color = SoulSyncColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun AdventurePicker(planner: AdventurePlanner, api: PlayerApiClient) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var songs by remember { mutableStateOf<List<LibSong>?>(null) }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            songs = null
            return@LaunchedEffect
        }
        delay(300L)
        songs = (api.quickSearchMusic(q, artists = 0, albums = 0, songs = 25) as? MusicApiResult.Success)
            ?.data?.songs.orEmpty().filter { it.id != planner.fromId }
    }
    // "Another song" went away with the page it was on: a tv goes on from here
    val fieldFocus = remember { FocusRequester() }
    val tv = LocalIsTv.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    if (LocalIsTv.current) LaunchedEffect(Unit) { runCatching { fieldFocus.requestFocus() } }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        placeholder = { Text("Find the song to end on", fontSize = 14.sp) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { if (tv) focusManager.moveFocus(FocusDirection.Down) else keyboard?.hide() }),
        // a text field keeps a remote's arrows to itself: the songs under it were out of reach
        modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus).onPreviewKeyEvent { e ->
            tv && e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown && focusManager.moveFocus(FocusDirection.Down)
        },
    )
    AdventureNote(planner.note ?: "No songs by that name".takeIf { songs?.isEmpty() == true })
    LazyColumn(modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(songs.orEmpty(), key = { it.id }) { song ->
            val under = if (planner.asking == song.id) "Planning the journey…"
            else listOfNotNull(song.artistName, song.albumTitle).filter { it.isNotBlank() }.joinToString(" · ")
            AdventureSong(song.title, under, api.artwork.albumArtwork(song.albumId), Modifier.clickable { scope.launch { planner.go(song) } })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdventureWay(planner: AdventurePlanner, api: PlayerApiClient, coordinator: PlaybackCoordinator, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    // the song that was picked is gone from the screen: a tv goes on from Play
    val playFocus = remember { FocusRequester() }
    if (LocalIsTv.current) LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
    val busy = planner.asking != null
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CinemaMusicActionPill(
            label = "Play",
            icon = Icons.Default.PlayArrow,
            primary = true,
            onClick = {
                Toast.makeText(context, planner.play(coordinator), Toast.LENGTH_SHORT).show()
                onDismiss()
            },
            modifier = Modifier.focusRequester(playFocus),
        )
        CinemaMusicActionPill(
            label = if (busy) "Planning…" else "Another way",
            icon = Icons.Default.Shuffle,
            onClick = { scope.launch { planner.anotherWay() } },
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AdventurePlanner.LENGTHS.forEach { n ->
            ChoicePill("$n songs", on = planner.songs == n) { planner.to?.let { scope.launch { planner.go(it, n) } } }
        }
        ChoicePill("Another song", on = false, onClick = planner::anotherSong)
    }
    AdventureNote(planner.note)
    LazyColumn(modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // a remote scrolls by focus, so the rows take it
        itemsIndexed(planner.way) { _, song ->
            AdventureSong(song.title, song.artist, api.artwork.resolve(song.imageUrl) ?: api.artwork.albumArtwork(song.albumId), Modifier.focusable())
        }
    }
}

@Composable
private fun AdventureNote(note: String?) {
    if (note != null) Text(note, fontSize = 13.sp, color = SoulSyncColors.AccentLight)
}

@Composable
private fun AdventureSong(title: String, under: String, artwork: String?, press: Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvRowArtFocus(shape)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.04f))
            .then(press)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SoulSyncArtwork(url = artwork, contentDescription = null, modifier = Modifier.size(42.dp).clip(RoundedCornerShape(8.dp)))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (under.isNotBlank()) {
                Text(under, fontSize = 12.5.sp, color = SoulSyncColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

