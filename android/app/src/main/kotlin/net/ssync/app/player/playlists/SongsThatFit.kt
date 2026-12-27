package net.ssync.app.player.playlists

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.app.player.ActivePlayable
import net.ssync.app.player.MissingPlays
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.app.player.playable
import net.ssync.app.player.together.Press
import net.ssync.app.player.together.PressButton
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.MissingSong
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlaylistTrackItem
import net.ssync.player.Reply
import net.ssync.player.SongRefPayload
import net.ssync.player.SongThatFits

/** songs that would fit in a playlist of yours, asked for once you're down there. an added one stays where it is */
@Stable
internal class Fits(private val playlistId: Int, private val api: PlayerApiClient) {
    var songs by mutableStateOf<List<SongThatFits>>(emptyList())
        private set
    var more by mutableStateOf(true)
        private set
    var looking by mutableStateOf(false)
        private set

    /** a song's key, and whether it's in by now */
    var adding by mutableStateOf<Map<String, Boolean>>(emptyMap())
        private set
    private var page = 0

    suspend fun ask() {
        if (looking || !more) return
        looking = true
        try {
            // an older server, or no answer: there's nothing down here
            val got = (api.playlists.fits(playlistId, page) as? Reply.Ok)?.data
            songs = (songs + got?.tracks.orEmpty()).distinctBy { it.key }
            more = got?.more == true
            page++
        } finally {
            looking = false
        }
    }

    /** null: it's in. otherwise why it isn't */
    suspend fun add(song: SongThatFits): String? {
        adding = adding + (song.key to false)
        val ref = SongRefPayload(song.title, song.artist, song.album, song.durationMs, song.trackId)
        if (api.playlists.add(playlistId, listOf(ref)) is Reply.Ok) {
            adding = adding + (song.key to true)
            return null
        }
        adding = adding - song.key
        return "${song.title} couldn't be added. Try again in a moment."
    }

    fun playable(song: SongThatFits): ActivePlayable? {
        val item = PlaylistTrackItem(song.title, song.artist, song.album, song.trackId, durationMs = song.durationMs)
        val art = api.artwork.resolve(song.imageUrl)
        return item.playable(api)?.copy(artworkUrl = art)
            ?: MissingSong(song.title, song.artist, song.album, song.durationMs ?: 0L).takeIf { MissingPlays.here() }?.let { MissingPlays.playable(it, art, api) }
    }
}

internal fun LazyListScope.songsThatFit(fits: Fits, api: PlayerApiClient, coordinator: PlaybackCoordinator, onAdded: () -> Unit) {
    item(key = "fits") {
        LaunchedEffect(fits) { if (fits.songs.isEmpty()) fits.ask() }
        if (fits.songs.isNotEmpty()) {
            Text(
                "Songs that would fit",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 26.dp, bottom = 6.dp),
            )
        }
    }
    items(fits.songs, key = { "fits ${it.key}" }, contentType = { "fits" }) { FitRow(it, fits, api, coordinator, onAdded) }
    if (fits.songs.isNotEmpty() && fits.more) {
        item(key = "more fits") {
            val scope = rememberCoroutineScope()
            PressButton(
                if (fits.looking) "Looking…" else "More like these",
                Press.PLAIN,
                Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                enabled = !fits.looking,
                small = true,
            ) { scope.launch { fits.ask() } }
        }
    }
}

@Composable
private fun FitRow(song: SongThatFits, fits: Fits, api: PlayerApiClient, coordinator: PlaybackCoordinator, onAdded: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val plays = fits.playable(song)
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(shape)
                .dpadFocusable(shape)
                .clickable(enabled = plays != null, onClickLabel = "Play") { plays?.let { coordinator.playAudio(it, emptyList()) } }
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))) {
                SoulSyncArtwork(api.artwork.resolve(song.imageUrl), contentDescription = null, fallbackIcon = Icons.Default.MusicNote, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f)) {
                Text(song.title, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(song.artist, MissingPlays.NOT_HERE.takeIf { song.trackId == null }).joinToString(" · "),
                    color = SoulSyncColors.TextSecondary,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                song.reason?.let {
                    Text(it, color = SoulSyncColors.AccentLight, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        val state = fits.adding[song.key]
        PressButton(
            when (state) {
                null -> "Add"
                false -> "Adding…"
                true -> "Added"
            },
            Press.PLAIN,
            Modifier.height(36.dp),
            enabled = state == null,
            small = true,
        ) {
            scope.launch {
                val no = fits.add(song)
                if (no == null) onAdded() else Toast.makeText(context.applicationContext, no, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
