package net.ssync.player.car

import java.io.File
import net.ssync.player.DownloadTask
import net.ssync.player.OfflineCodec
import net.ssync.player.OfflineGroup
import net.ssync.player.OfflineGrouping
import net.ssync.player.OfflineShelf
import net.ssync.player.SpokenPlaces
import net.ssync.player.TaskState

/**
 * the songs downloaded to this phone, read from the app's own list. a car
 * starts the player without the app, and that's when they're needed most:
 * nothing to stream over
 */
internal class KeptSongs(private val dir: File) {
    private val list = File(dir, "downloads.json")
    private var read: Pair<Pair<Long, Long>, List<DownloadTask>>? = null

    fun songs(): List<DownloadTask> = tasks().filter { it.itemType == "track" && it.itemId.toIntOrNull() != null }

    /** books and episodes, the newest first */
    fun spoken(): List<DownloadTask> =
        tasks().filter { it.itemType in SpokenPlaces.TYPES && it.itemId.isNotBlank() }.sortedByDescending { it.completedAtMs }

    /** the file of a book or an episode, when it's here */
    fun spokenFile(type: String, id: String): File? =
        spoken().firstOrNull { it.itemType == type && it.carSpoken().id == id }?.let { File(it.localPath) }?.takeIf { it.isFile }

    @Synchronized
    private fun tasks(): List<DownloadTask> {
        val now = list.lastModified() to list.length()
        read?.takeIf { it.first == now }?.let { return it.second }
        val all = if (now.second > 0) OfflineCodec.decodeTasks(runCatching { list.readText() }.getOrDefault("")) else emptyList()
        return all.filter { it.state == TaskState.DOWNLOADED && it.localPath.isNotBlank() }
            .also { read = now to it }
    }

    fun file(songId: String): File? = songs().firstOrNull { it.itemId == songId }?.let { File(it.localPath) }?.takeIf { it.isFile }

    /** the albums and playlists they came as, the newest first */
    fun groups(): List<OfflineGroup> = OfflineGrouping.sections(songs()).firstOrNull { it.shelf == OfflineShelf.MUSIC }?.groups.orEmpty()
}

/** an episode is kept as "<show>:<key>", and its place is saved under the key alone */
internal fun DownloadTask.carSpoken() = CarSpoken(
    itemType, if (itemType == "podcast_episode") itemId.replace(Regex("^\\d+:"), "") else itemId, title,
    artist.ifBlank { subtitle }.ifBlank { groupTitle }, localArtwork.takeIf { it.isNotBlank() }, localPath,
    CarPlace((positionS * 1000).toLong(), watched).startMs, durationS.takeIf { it > 0 }?.let { (it * 1000).toLong() },
)

internal fun DownloadTask.carSong(): CarSong =
    CarSong(itemId.toInt(), title, artist.ifBlank { subtitle }, albumId.toIntOrNull(), localArtwork.takeIf { it.isNotBlank() })
