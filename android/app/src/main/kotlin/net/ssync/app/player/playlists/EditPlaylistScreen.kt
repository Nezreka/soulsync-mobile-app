package net.ssync.app.player.playlists

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import net.ssync.app.player.ActivePlayable
import net.ssync.app.player.FullScreenDialog
import net.ssync.app.player.QueueDrag
import net.ssync.app.player.QueueHandle
import net.ssync.app.player.QueueRow
import net.ssync.app.player.SwipeAway
import net.ssync.app.player.stay
import net.ssync.app.player.together.Field
import net.ssync.app.player.together.Press
import net.ssync.app.player.together.PressButton
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.PlacedSong
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlaylistDetail
import net.ssync.player.PlaylistDraft
import net.ssync.player.PlaylistSongs
import net.ssync.player.Reply

/** what became of the edit page */
internal enum class Edited { NOT, SAVED, DELETED }

/** a playlist while it's changed: its name, what it's about and its songs. nothing is saved until Save */
@Stable
internal class PlaylistEdit(private val playlist: PlaylistDetail, private val api: PlayerApiClient) {
    private val was = playlist.name
    private val wasAbout = playlist.description.orEmpty()
    val mayRename = playlist.may?.playlist == true
    var name by mutableStateOf(was)
    var about by mutableStateOf(wasAbout)
    var draft by mutableStateOf(PlaylistDraft(PlaylistSongs.placed(playlist.tracks)))
    var busy by mutableStateOf(false)
        private set

    /** some of it went through before the rest didn't: the page has to be read again */
    var half = false
        private set

    // a row the server couldn't tell from another one stays
    private val fixed = playlist.tracks.withIndex().filter { it.value.key == null }.map { (i, s) -> s.position ?: (i + 1) }.toSet()
    fun mayGo(place: Int): Boolean = !busy && place !in fixed

    private val renamed: Boolean get() = mayRename && (name.trim() != was || about.trim() != wasAbout)
    val changed: Boolean get() = renamed || draft.changed

    /** null: saved. otherwise what went wrong */
    suspend fun save(): String? {
        if (renamed && name.isBlank()) return "Give the playlist a name"
        busy = true
        half = false
        try {
            val plan = draft.plan()
            val steps = buildList<suspend () -> Reply<*>> {
                if (renamed) add { api.playlists.rename(playlist.id, name.trim(), about.trim()) }
                if (plan.out.isNotEmpty()) add { api.playlists.takeOut(playlist.id, plan.out) }
                plan.order?.let { add { api.playlists.order(playlist.id, it) } }
            }
            steps.forEachIndexed { i, step ->
                val answer = step()
                if (answer !is Reply.Ok) {
                    half = i > 0
                    return (answer as? Reply.Refused)?.error?.takeIf { it.isNotBlank() } ?: "It couldn't be saved. Try again in a moment."
                }
            }
            return null
        } finally {
            busy = false
        }
    }

    /** null: it's gone */
    suspend fun delete(): String? {
        busy = true
        return try {
            if (api.playlists.delete(playlist.id) is Reply.Ok) null else "It couldn't be deleted. Try again in a moment."
        } finally {
            busy = false
        }
    }
}

/** a phone's page for changing a playlist: drag a song, swipe it out, name it, delete it */
@Composable
internal fun EditPlaylistScreen(playlist: PlaylistDetail, api: PlayerApiClient, onDone: (Edited) -> Unit) {
    val edit = remember(playlist) { PlaylistEdit(playlist, api) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val bar = remember { SnackbarHostState() }
    var asking by remember { mutableStateOf<Question?>(null) }

    fun leave() {
        if (edit.busy) return
        if (edit.changed) asking = Question.LEAVE else onDone(if (edit.half) Edited.SAVED else Edited.NOT)
    }

    fun save() {
        if (edit.busy) return
        if (!edit.changed) return onDone(Edited.NOT)
        scope.launch {
            val no = edit.save()
            if (no == null) return@launch onDone(Edited.SAVED)
            // what's left to save goes by places that aren't there any more
            if (edit.half) {
                Toast.makeText(context.applicationContext, no, Toast.LENGTH_LONG).show()
                onDone(Edited.SAVED)
            } else {
                bar.currentSnackbarData?.dismiss()
                bar.showSnackbar(no, duration = SnackbarDuration.Long)
            }
        }
    }

    FullScreenDialog(onDismiss = ::leave) {
        BackHandler(onBack = ::leave)
        Box(Modifier.fillMaxSize().background(SoulSyncColors.BgPrimary)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
                EditBar(edit, onCancel = ::leave, onSave = ::save)
                EditSongs(edit, api, bar, onDelete = { asking = Question.DELETE })
            }
            SnackbarHost(bar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding()) {
                Snackbar(it, shape = RoundedCornerShape(12.dp), containerColor = SoulSyncColors.CardRaised, contentColor = Color.White, actionColor = SoulSyncColors.AccentLight)
            }
        }
        when (asking) {
            Question.LEAVE -> Ask("Leave without saving?", "What you changed here is lost.", "Leave", onNo = { asking = null }) {
                asking = null
                onDone(Edited.NOT)
            }
            Question.DELETE -> Ask("Delete ${playlist.name}?", "The songs stay in your library.", "Delete", onNo = { asking = null }) {
                asking = null
                scope.launch {
                    val no = edit.delete()
                    if (no == null) onDone(Edited.DELETED) else bar.showSnackbar(no)
                }
            }
            null -> Unit
        }
    }
}

private enum class Question { LEAVE, DELETE }

@Composable
private fun Ask(title: String, about: String, yes: String, onNo: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onNo,
    containerColor = SoulSyncColors.Surface,
    title = { Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold) },
    text = { Text(about, color = SoulSyncColors.TextSecondary, fontSize = 14.5.sp) },
    confirmButton = { PressButton(yes, Press.HARD, small = true, onClick = onYes) },
    dismissButton = { PressButton("Cancel", Press.PLAIN, small = true, onClick = onNo) },
)

@Composable
private fun EditBar(edit: PlaylistEdit, onCancel: () -> Unit, onSave: () -> Unit) = Row(
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
) {
    PressButton("Cancel", Press.PLAIN, small = true, onClick = onCancel)
    Text("Edit playlist", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    PressButton(if (edit.busy) "Saving…" else "Save", Press.MAIN, enabled = edit.changed && !edit.busy, small = true, onClick = onSave)
}

@Composable
private fun EditSongs(edit: PlaylistEdit, api: PlayerApiClient, bar: SnackbarHostState, onDelete: () -> Unit) {
    val list = rememberLazyListState()
    val drag = remember(list) { QueueDrag(list) }
    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    val scope = rememberCoroutineScope()
    val rows = remember(edit.draft) { edit.draft.now.map { rowOf(it, api) } }
    val shown = if (drag.row != null) drag.queue else rows
    LaunchedEffect(drag.row) { drag.follow(edge, most = edge / 6f) { "" } }

    fun takeOut(song: ActivePlayable) {
        val before = edit.draft
        list.stay()
        edit.draft = before.without(placeOf(song.row))
        bar.currentSnackbarData?.dismiss()
        scope.launch {
            if (bar.showSnackbar("${song.title} is out", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                list.stay()
                edit.draft = before
            }
        }
    }

    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 90.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "words") { EditWords(edit) }
        items(shown, key = { it.row }, contentType = { "song" }) { song ->
            val held = drag.row == song.row
            SwipeAway(
                enabled = edit.mayGo(placeOf(song.row)),
                onGone = { takeOut(song); true },
                modifier = if (held) Modifier.zIndex(1f).graphicsLayer { translationY = drag.shift() } else Modifier.animateItem(),
            ) {
                EditRow(song, rows, edit, list, drag, onOut = { takeOut(song) })
            }
        }
        if (edit.mayRename) {
            item(key = "delete") {
                PressButton("Delete playlist", Press.HARD, Modifier.fillMaxWidth().padding(top = 20.dp), enabled = !edit.busy, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun EditWords(edit: PlaylistEdit) = Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    if (edit.mayRename) {
        Field(edit.name, "Name", 200, Modifier.fillMaxWidth()) { edit.name = it }
        Field(edit.about, "What is it about?", 300, Modifier.fillMaxWidth()) { edit.about = it }
    }
    Text(
        if (edit.draft.now.isEmpty()) "No songs in it" else "Drag a song to move it, swipe it left to take it out",
        color = SoulSyncColors.TextSecondary,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 6.dp),
    )
}

@Composable
private fun EditRow(song: ActivePlayable, rows: List<ActivePlayable>, edit: PlaylistEdit, list: LazyListState, drag: QueueDrag, onOut: () -> Unit) {
    val latest by rememberUpdatedState(rows)
    val songs = edit.draft.now
    fun by(step: Int): Boolean {
        val place = placeOf(song.row)
        val at = songs.indexOfFirst { it.place == place }
        if (at + step !in songs.indices) return false
        val above = if (step > 0) songs[at + 1].place else songs.getOrNull(at - 2)?.place
        list.stay()
        edit.draft = edit.draft.after(place, above)
        return true
    }
    QueueRow(
        item = song,
        isCurrent = false,
        clips = emptyMap(),
        onClick = {},
        // for a screen reader, which can't drag
        modifier = Modifier.semantics {
            customActions = listOf(
                CustomAccessibilityAction("Move up") { by(-1) },
                CustomAccessibilityAction("Move down") { by(1) },
            )
        },
    ) {
        if (edit.mayGo(placeOf(song.row))) {
            IconButton(onClick = onOut, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.RemoveCircleOutline, contentDescription = "Take out ${song.title}", tint = SoulSyncColors.TextSecondary, modifier = Modifier.size(20.dp))
            }
        }
        if (!edit.busy) {
            QueueHandle(
                onLift = { drag.lift(song.row, latest) },
                onDrag = { drag.drag(it, "") },
                onDrop = {
                    drag.drop()?.let { (row, above) ->
                        list.stay()
                        edit.draft = edit.draft.after(placeOf(row.row), above?.let(::placeOf))
                    }
                },
            )
        }
    }
}

/** a song as the queue's rows and their dragging know it. its row is its place in the playlist */
private fun rowOf(song: PlacedSong, api: PlayerApiClient) = ActivePlayable(
    itemType = "track",
    itemId = song.song.trackId?.toString().orEmpty(),
    title = song.song.title,
    subtitle = listOfNotNull(song.song.artist.ifBlank { null }, song.song.album?.ifBlank { null }).joinToString(" · "),
    artworkUrl = api.artwork.albumArtwork(song.song.albumId) ?: api.artwork.resolve(song.song.imageUrl),
    streamUrl = "",
    row = "song ${song.place}",
)

private fun placeOf(row: String): Int = row.removePrefix("song ").toInt()
