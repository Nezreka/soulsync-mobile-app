package net.ssync.app.player.folders

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.ssync.player.FolderLevel
import net.ssync.player.FolderName
import net.ssync.player.LibSong
import net.ssync.player.PlayerApiClient
import net.ssync.player.Reply

/** one folder as far as it's been read, and what is looked for in it */
@Stable
internal class FolderPage(private val path: String, private val api: PlayerApiClient) {
    var here by mutableStateOf<FolderLevel?>(null)
        private set
    var folders by mutableStateOf<List<FolderName>>(emptyList())
        private set
    var finding by mutableStateOf(false)
    var typed by mutableStateOf("")
    /** what the list on screen was looked up with */
    var found by mutableStateOf("")
        private set
    /** why the last ask came to nothing */
    var trouble by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    private var asked = 0

    val more: Boolean get() = here.let { it != null && it.page < it.pages }

    /** worth a find button: it doesn't fit on a screen or two */
    val long: Boolean get() = finding || (here?.let { it.folderCount + it.songCount > 25 } ?: false)

    suspend fun read(find: String = typed) = ask(1, find.trim())

    suspend fun goOn() {
        val last = here ?: return
        if (more) ask(last.page + 1, found)
    }

    private suspend fun ask(page: Int, find: String) {
        // typed on meanwhile: the late answer belongs to no list
        val mine = ++asked
        busy = true
        val r = api.folders.level(path, page, find)
        if (mine != asked) return
        busy = false
        trouble = when (r) {
            is Reply.Ok -> {
                folders = if (page == 1) r.data.folders else (folders + r.data.folders).distinctBy { it.path }
                here = if (page == 1) r.data else here?.copy(page = r.data.page, pages = r.data.pages)
                found = find
                null
            }
            is Reply.Refused -> when {
                r.code != 404 -> SILENT
                path.isEmpty() -> "Folders need a newer SoulSync server."
                else -> "This folder isn't there any more."
            }
            Reply.Unreachable -> SILENT
        }
    }

    /** its songs to play, with the ones in the folders in it. null: no answer */
    suspend fun songs(shuffled: Boolean): List<LibSong>? = here?.let { (api.folders.songs(it.path, shuffled) as? Reply.Ok)?.data?.songs }

    private companion object {
        const val SILENT = "Couldn't reach your library. Try again in a moment."
    }
}
