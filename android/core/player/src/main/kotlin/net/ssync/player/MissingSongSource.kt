package net.ssync.player

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import java.io.FileNotFoundException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * nobody has this song, or ([sure] false) there was no answer in time: it's
 * passed over. a file not found, which the player doesn't try again
 */
class NobodyHasIt(song: MissingSong, val sure: Boolean) : FileNotFoundException("not found: ${song.id}") {
    companion object {
        fun why(error: PlaybackException): NobodyHasIt? =
            generateSequence<Throwable>(error) { it.cause }.take(8).filterIsInstance<NobodyHasIt>().firstOrNull()
    }
}

/** turns a missing song's address into the stream the server found for it, on the player's loading thread */
@OptIn(UnstableApi::class)
internal class MissingSongResolver(private val finder: MissingSongFinder) : ResolvingDataSource.Resolver {
    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val (base, song) = MissingSong.read(dataSpec.uri.toString()) ?: return dataSpec
        val reply = finder.find(base, song, again = dataSpec.position > 0)
        val found = reply.orNull() ?: throw NobodyHasIt(song, sure = reply.isNo)
        return dataSpec.buildUpon().setUri(found.url).setKey("missing:${found.key}").build()
    }
}

/**
 * looks the next song up while the one before plays, when it isn't in the
 * library. nobody has it: it leaves the queue, so the songs around it still
 * run into each other
 */
internal class MissingSongAhead(
    private val player: Player,
    private val finder: MissingSongFinder,
    private val scope: CoroutineScope,
) : Player.Listener {
    private var looking: Job? = null
    private var lookingFor: String? = null

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = look()
    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) look()
    }

    /** the queue from the last time plays again */
    fun woke() = look()

    private fun look() {
        if (MusicQueue.resting) return
        val next = player.nextMediaItemIndex.takeIf { it in 0 until player.mediaItemCount && it != player.currentMediaItemIndex }
        val id = next?.let { player.getMediaItemAt(it) }
        val uri = id?.localConfiguration?.uri?.toString()
        val (base, song) = MissingSong.read(uri) ?: return
        if (looking?.isActive == true && lookingFor == uri) return
        looking?.cancel()
        lookingFor = uri
        looking = scope.launch {
            val reply = withContext(Dispatchers.IO) { finder.find(base, song) }
            if (!reply.isNo) return@launch
            val at = player.nextMediaItemIndex
            if (at !in 0 until player.mediaItemCount || at == player.currentMediaItemIndex) return@launch
            // done with this one, so the look for the one after it isn't taken for it
            lookingFor = null
            if (player.getMediaItemAt(at).localConfiguration?.uri?.toString() == uri) player.removeMediaItem(at)
        }
    }
}
