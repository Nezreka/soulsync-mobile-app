package net.ssync.app.player.playlists

import android.widget.Toast
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlacedSong
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlaylistDetail
import net.ssync.player.PlaylistPick
import net.ssync.player.PlaylistSongs
import net.ssync.player.Reply
import net.ssync.player.SongSort

/** what can be done to a playlist from its own page */
@Stable
internal class PlaylistChanges(
    private val playlist: PlaylistDetail,
    private val view: PlaylistView,
    private val api: PlayerApiClient,
    private val scope: CoroutineScope,
    private val bar: SnackbarHostState,
    private val changed: () -> Unit,
    private val gone: () -> Unit,
) {
    private var editing by mutableStateOf(false)
    private val songs = playlist.may?.songs == true

    val edit: () -> Unit = { editing = true }

    /** the order on the page is the playlist's from now on */
    val keep: (suspend () -> Unit)? = if (!songs) null else {
        {
            val order = PlaylistSongs.sorted(PlaylistSongs.placed(playlist.tracks), view.sort, view.flow).map { it.place }
            when (val r = api.playlists.order(playlist.id, order)) {
                is Reply.Ok -> {
                    changed()
                    view.sort = SongSort.ORDER
                    view.forget()
                    say("Saved as the playlist's order")
                }
                is Reply.Refused -> say(r.error.ifBlank { FAILED })
                Reply.Unreachable -> say(FAILED)
            }
        }
    }

    val takeOut: ((PlacedSong) -> Unit)? = if (!songs) null else {
        { song ->
            scope.launch {
                when (val r = api.playlists.takeOut(playlist.id, listOf(PlaylistPick(song.place, song.song.key.orEmpty())))) {
                    is Reply.Ok -> {
                        view.forget()
                        changed()
                        offerUndo("${song.song.title} is out", r.data)
                    }
                    else -> say("${song.song.title} couldn't be taken out. Try again in a moment.")
                }
            }
        }
    }

    private suspend fun offerUndo(line: String, token: String?) {
        bar.currentSnackbarData?.dismiss()
        val answer = bar.showSnackbar(line, if (token == null) null else "Undo", duration = SnackbarDuration.Long)
        if (answer != SnackbarResult.ActionPerformed || token == null) return
        when (api.playlists.undo(token)) {
            is Reply.Ok -> changed()
            else -> say("It couldn't be put back. The playlist changed since.")
        }
    }

    private fun say(line: String) {
        bar.currentSnackbarData?.dismiss()
        scope.launch { bar.showSnackbar(line, duration = SnackbarDuration.Short) }
    }

    @Composable
    fun Dialogs(modifier: Modifier) {
        if (editing) {
            EditPlaylistScreen(playlist, api) { became ->
                editing = false
                if (became == Edited.SAVED) {
                    view.forget()
                    changed()
                }
                if (became == Edited.DELETED) gone()
            }
        }
        SnackbarHost(bar, modifier) {
            Snackbar(it, shape = RoundedCornerShape(12.dp), containerColor = SoulSyncColors.CardRaised, contentColor = Color.White, actionColor = SoulSyncColors.AccentLight)
        }
    }

    private companion object {
        const val FAILED = "That order couldn't be saved. Try again in a moment."
    }
}

/** null: this profile may change nothing in it, or it's a tv, where the remote is no way to edit */
@Composable
internal fun rememberPlaylistChanges(playlist: PlaylistDetail?, view: PlaylistView, api: PlayerApiClient, onChanged: () -> Unit): PlaylistChanges? {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    val bar = remember { SnackbarHostState() }
    val changed by rememberUpdatedState(onChanged)
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    if (playlist == null || LocalIsTv.current) return null
    return remember(playlist, view, api) {
        PlaylistChanges(playlist, view, api, scope, bar, { changed() }) {
            Toast.makeText(context, "${playlist.name} is deleted", Toast.LENGTH_SHORT).show()
            back?.onBackPressed()
        }
    }
}
