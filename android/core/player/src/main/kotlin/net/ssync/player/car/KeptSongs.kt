package net.ssync.player.car

import java.io.File
import net.ssync.player.DownloadTask
import net.ssync.player.OfflineCodec
import net.ssync.player.OfflineGroup
import net.ssync.player.OfflineGrouping
import net.ssync.player.OfflineShelf
import net.ssync.player.TaskState

/**
 * the songs downloaded to this phone, read from the app's own list. a car
 * starts the player without the app, and that's when they're needed most:
 * nothing to stream over
 */
internal class KeptSongs(private val dir: File) {
    private val list = File(dir, "downloads.json")
    private var read: Pair<Pair<Long, Long>, List<DownloadTask>>? = null

    @Synchronized
    fun songs(): List<DownloadTask> {
        val now = list.lastModified() to list.length()
        read?.takeIf { it.first == now }?.let { return it.second }
        val all = if (now.second > 0) OfflineCodec.decodeTasks(runCatching { list.readText() }.getOrDefault("")) else emptyList()
        return all.filter { it.itemType == "track" && it.state == TaskState.DOWNLOADED && it.itemId.toIntOrNull() != null && it.localPath.isNotBlank() }
            .also { read = now to it }
    }

    fun file(songId: String): File? = songs().firstOrNull { it.itemId == songId }?.let { File(it.localPath) }?.takeIf { it.isFile }

    /** the albums and playlists they came as, the newest first */
    fun groups(): List<OfflineGroup> = OfflineGrouping.sections(songs()).firstOrNull { it.shelf == OfflineShelf.MUSIC }?.groups.orEmpty()
}

internal fun DownloadTask.carSong(): CarSong =
    CarSong(itemId.toInt(), title, artist.ifBlank { subtitle }, albumId.toIntOrNull(), localArtwork.takeIf { it.isNotBlank() })
