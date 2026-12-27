package net.ssync.player.pocket

import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ssync.player.PlayerApiClient
import net.ssync.player.ShuffleSpot
import net.ssync.player.car.CarIds
import net.ssync.player.car.CarMenu
import net.ssync.player.car.CarQueue
import net.ssync.player.car.CarRow
import net.ssync.player.car.KeptMenu
import net.ssync.player.car.KeptSongs
import net.ssync.player.car.NoAnswer

data class PocketSong(val id: Int, val title: String, val artist: String?, val albumId: Int?, val found: Boolean)

/** a book or an episode, from where it was left */
data class PocketSpoken(val type: String, val id: String, val title: String, val by: String?, val art: String?, val url: String, val startMs: Long, val lengthMs: Long?)

/** what a press plays */
data class PocketPick(
    val songs: List<PocketSong>,
    val start: Int,
    val playlist: Int?,
    val mix: String?,
    val spot: ShuffleSpot?,
    val spoken: List<PocketSpoken>,
)

/** the library as lists in lists, the ones the car has (CarMenu), for a player with a wheel */
class PocketMenu(private val api: PlayerApiClient, scope: CoroutineScope, kept: File) {
    private val menu = CarMenu(api, scope)
    private val here = KeptMenu(KeptSongs(kept))

    /** the lists of Mixes, from the one call that brings them all */
    @Volatile private var mixes: List<CarRow> = emptyList()

    suspend fun rows(id: String): List<PocketRow> = withContext(Dispatchers.IO) {
        try {
            when {
                id == MUSIC -> MUSIC_ROWS
                id == MIXES -> menu.rows(CarIds.LISTEN).let { all ->
                    mixes = all
                    all.filter { it.group == null }.map { it.row() } + all.mapNotNull { it.group }.distinct().map { PocketRow("$GROUP$it", it) }
                }
                id.startsWith(GROUP) -> mixes.filter { it.group == id.removePrefix(GROUP) }.map { it.row() }
                // which of the two you have, asked once
                id == SPOKEN -> menu.rows(CarIds.LIBRARY).filter { it.id == CarIds.BOOKS || it.id == CarIds.PODCASTS }.map { PocketRow(it.id, it.title) }
                else -> (here.rows(id) ?: menu.rows(id)).map { it.row() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e !is NoAnswer) android.util.Log.w("PocketMenu", "the list $id didn't come", e)
            listOf(PocketRow("${CarIds.AGAIN}:$id", "No answer. Try again?", "Your server is out of reach", note = true)) +
                (if (here.any()) listOf(PocketRow(DOWNLOADS, "Downloads")) else emptyList())
        }
    }

    /** null: nothing to play there. a server that doesn't answer throws */
    suspend fun play(id: String): PocketPick? = withContext(Dispatchers.IO) {
        (here.play(id) ?: try { menu.play(id) } catch (e: NoAnswer) { here.instead(id).takeIf { here.any() } ?: throw java.io.IOException("no answer") })?.pick()
    }

    private fun CarQueue.pick() = PocketPick(
        songs.mapIndexed { i, s -> PocketSong(s.id, s.title.orEmpty(), s.artist, s.albumId, found = foundFrom != null && i >= foundFrom) },
        start.coerceIn(0, (songs.size - 1).coerceAtLeast(0)), playlist, mix, spot,
        spoken.map { PocketSpoken(it.type, it.id, it.title, it.by, it.art, it.url, it.startMs, it.lengthMs) },
    )

    private fun CarRow.row() = PocketRow(id, title, about, art?.let(::address), plays, note = id.startsWith("${CarIds.AGAIN}:"))

    private fun address(art: String): String? {
        val what = art.substringAfter('/')
        return when (art.substringBefore('/')) {
            "album" -> api.artwork.albumArtwork(what.toIntOrNull())
            "artist" -> what.toIntOrNull()?.let { "${api.baseUrl.trimEnd('/')}/api/library/v2/artwork/artist/$it?size=thumb" }
            "cover" -> if (what.startsWith("/")) api.baseUrl.trimEnd('/') + what else what
            "file" -> "file://$what"
            else -> null
        }
    }

    companion object {
        const val MUSIC = "music"
        const val MIXES = "mixes"
        const val SPOKEN = "spoken"
        const val DOWNLOADS = CarIds.KEPT
        const val SHUFFLE = CarIds.SHUFFLE
        private const val GROUP = "group:"

        val MUSIC_ROWS = listOf(
            PocketRow(CarIds.PLAYLISTS, "Playlists"), PocketRow(CarIds.ARTISTS, "Artists"), PocketRow(CarIds.ALBUMS, "Albums"),
            PocketRow(CarIds.RECENT, "Recently Added"), PocketRow(MIXES, "Mixes & Radio"),
        )

        /** the list a "try again" line stands for */
        fun again(id: String): String? = id.takeIf { it.startsWith("${CarIds.AGAIN}:") }?.substringAfter(':')
    }
}
