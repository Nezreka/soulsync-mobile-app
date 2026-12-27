package net.ssync.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/** a folder of the music library. [path] is the server's own name for the place, not where it is on its disk */
@Serializable
data class FolderName(val name: String = "", val path: String = "", /** in it and in every folder in it */ val songs: Int = 0)

/** one folder: the folders in it (a page of them) and the songs that lie right in it */
@Serializable
data class FolderLevel(
    val name: String = "",
    val path: String = "",
    /** the way back up, the top first */
    val up: List<FolderName> = emptyList(),
    val folders: List<FolderName> = emptyList(),
    @SerialName("folder_count")
    val folderCount: Int = 0,
    val page: Int = 1,
    val pages: Int = 1,
    /** the first 500 at most */
    val songs: List<LibSong> = emptyList(),
    @SerialName("song_count")
    val songCount: Int = 0,
) {
    /** "12 folders · 1 song here". [below]: every song under it, when that's known */
    fun line(below: Int? = null): String = listOfNotNull(
        folderCount.takeIf { it > 0 }?.let { many(it, "folder") },
        below?.takeIf { it > 0 }?.let { many(it, "song") }
            ?: songCount.takeIf { it > 0 }?.let { many(it, "song") + if (folderCount > 0) " here" else "" },
    ).joinToString(" · ")

    private fun many(n: Int, one: String) = "%,d %s".format(n, if (n == 1) one else one + "s")
}

@Serializable
data class FolderSongs(val songs: List<LibSong> = emptyList(), /** where to go on, null at the end */ val next: Int? = null)

/** the library the way its files lie on the disk (core/library2/folders.py). a server older than that answers 404 */
class FolderClient(baseUrl: String, private val http: Call.Factory) {
    private val base = baseUrl.trimEnd('/')

    /** no [path] is the top: the music folder itself, or the list of them when there are more */
    suspend fun level(path: String = "", page: Int = 1, search: String = ""): Reply<FolderLevel> =
        ask("") {
            addQueryParameter("path", path)
            addQueryParameter("page", page.toString())
            if (search.isNotBlank()) addQueryParameter("search", search.trim())
        }

    /** every song in it and in the folders in it, in file order or [shuffled]. [MOST] at a time */
    suspend fun songs(path: String, shuffled: Boolean = false, after: Int = 0): Reply<FolderSongs> =
        ask("/songs") {
            addQueryParameter("path", path)
            addQueryParameter("count", MOST.toString())
            if (shuffled) addQueryParameter("shuffle", "1") else addQueryParameter("after", after.toString())
        }

    private suspend inline fun <reified T> ask(what: String, query: HttpUrl.Builder.() -> Unit): Reply<T> {
        val url = "$base/api/library/v2/folders$what".toHttpUrl().newBuilder().apply(query).build()
        return withContext(Dispatchers.IO) { http.reply(Request.Builder().url(url).build()) { lenient.decodeFromString<T>(it) } }
    }

    companion object {
        /** what the server hands out at once, and what a tap on Play queues */
        const val MOST = 500
    }
}
