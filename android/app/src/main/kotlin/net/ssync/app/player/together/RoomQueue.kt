package net.ssync.app.player.together

import net.ssync.app.player.ActivePlayable
import net.ssync.player.MusicQueue
import net.ssync.player.together.ListeningRooms
import net.ssync.player.together.PartySong
import net.ssync.player.together.roomSong

/** the queue page's changes while listening together: made in the room, so everyone's queue changes */
internal object RoomQueue {
    /** null: not in a room */
    private fun songOf(row: String?): Int? =
        if (!ListeningRooms.on || row == null) null else MusicQueue.shot.value?.items?.firstOrNull { MusicQueue.rowOf(it) == row }?.roomSong()

    /** a jukebox: who picked it. null for the ones it began with, and in any other queue */
    fun picker(item: ActivePlayable): String? {
        val room = ListeningRooms.room.value?.takeIf { ListeningRooms.jukebox } ?: return null
        val song = songOf(item.row) ?: return null
        return room.songs.firstOrNull { it.id == song }?.let { RoomText.picker(it, room.party) }
    }

    fun remove(item: ActivePlayable): Boolean {
        val song = songOf(item.row) ?: return false
        ListeningRooms.tell { remove(song) }
        return true
    }

    /** right after the song playing */
    fun next(item: ActivePlayable): Boolean = put(item, ListeningRooms.playing()?.id)

    /** behind the row [above], null is the front */
    fun after(item: ActivePlayable, above: String?): Boolean = put(item, songOf(above))

    fun by(item: ActivePlayable, steps: Int): Boolean {
        val song = songOf(item.row) ?: return false
        val songs = ListeningRooms.room.value?.songs.orEmpty()
        val at = songs.indexOfFirst { it.id == song }
        val before = if (steps < 0) songs.getOrNull(at + steps) else songs.getOrNull(at + steps + 1)
        if (at < 0 || (steps < 0 && before == null) || (steps > 0 && at + steps >= songs.size)) return false
        ListeningRooms.tell { move(song, before?.id) }
        return true
    }

    private fun put(item: ActivePlayable, above: Int?): Boolean {
        val song = songOf(item.row) ?: return false
        val before = behind(ListeningRooms.room.value?.songs.orEmpty(), song, above)
        ListeningRooms.tell { move(song, before) }
        return true
    }

    /** the song [song] goes before to come right after [above]; null is the end */
    fun behind(songs: List<PartySong>, song: Int, above: Int?): Int? {
        val others = songs.filter { it.id != song }
        return others.getOrNull(others.indexOfFirst { it.id == above } + 1)?.id
    }
}
