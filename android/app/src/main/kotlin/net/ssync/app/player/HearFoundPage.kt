package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.ssync.app.player.skins.rememberCoverColors
import net.ssync.player.HearResult
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicTrackRequestResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.SongRefPayload
import net.ssync.player.StartIntent

internal const val LIKELY_MEANS = "One library said so and nothing backed it up yet. If it looks right, say so and the rest opens up."

/** "Get this song", for a server from before the wishlist button. the server says what it did with it */
private class HearRequest(
    private val scope: CoroutineScope, private val song: HearResult, private val api: PlayerApiClient, private val onDeviceRevoked: () -> Unit,
) {
    var busy by mutableStateOf(false)
        private set
    var note by mutableStateOf<String?>(null)
        private set

    fun ask() {
        if (busy) return
        busy = true
        scope.launch {
            val r = song.recording
            val said = api.requestMusicTrack(
                title = r?.title.orEmpty(), artist = r?.artist.orEmpty(), album = r?.album,
                albumId = song.openAlbumId, artistId = song.openArtistId, imageUrl = r?.imageUrl,
            )
            busy = false
            note = when (said) {
                is MusicApiResult.Success -> when (val did = said.data) {
                    MusicTrackRequestResult.Wishlist -> "On the wishlist: your server looks for it now"
                    MusicTrackRequestResult.Requested -> "Requested: it comes once an admin says yes"
                    MusicTrackRequestResult.Owned -> "Already in your library"
                    is MusicTrackRequestResult.Error -> did.message
                }
                is MusicApiResult.Error -> said.message
                MusicApiResult.DeviceRevoked -> {
                    onDeviceRevoked()
                    "Signed out"
                }
            }
        }
    }
}

/** a found song on the Hear page */
@Composable
internal fun HearFoundPage(
    result: HearResult,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    heard: HearHeard?,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
    onBack: () -> Unit,
    onAgain: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val recording = result.recording
    val art = result.hearCover(api)
    val hearts = LocalSharedLikedTracks.current
    // a guest and a visitor have nothing of their own to keep it in
    val guest = LocalIsGuest.current
    val visiting = LocalVisiting.current
    val kept = remember(result, api) {
        HearKeeping(scope, result, api, onDeviceRevoked) { on -> hearts?.learned(result.trackId, recording?.artist.orEmpty(), recording?.title.orEmpty(), on) }
    }
    val request = remember(result, api) { HearRequest(scope, result, api, onDeviceRevoked) }
    LaunchedEffect(kept.liked, kept.wanted) { heard?.learned(kept.now) }
    // a likely one is somebody's guess: say it's right first
    var sure by remember(result) { mutableStateOf(!result.isLikely) }
    val playable = remember(result, api) { result.playable(api, art) }
    val colors = rememberHearColors(rememberCoverColors(art))
    val at = rememberPlaceNow(result)

    val main = when {
        !sure -> HearMain(Icons.Default.Check, "That's the song") { sure = true }
        playable != null -> HearMain(Icons.Default.PlayArrow, "Play") { coordinator.playAudio(playable) }
        kept.wanted != null && !guest -> kept.wishButton()!!
        result.inLibrary -> HearMain(Icons.Default.Check, "In your library", rests = true) {}
        else -> HearMain(Icons.Default.Download, if (request.busy) "Asking..." else "Get this song", busy = request.busy, run = request::ask)
    }
    // the room is somewhere in the middle of it: go on from right there
    val second = if (!sure || playable == null || at == null) null
    else HearMain(Icons.Default.GraphicEq, "From ${SungNow.clock(at)}") {
        coordinator.playAudio(playable.copy(startIntent = StartIntent.RESUME, resumePositionMs = at.coerceAtLeast(1L)))
    }
    // at a friend's place those pages would show the friend's albums under
    // your own numbers. they wait until you're home
    val album = result.openAlbumId?.takeIf { sure && result.inLibrary && !visiting }?.let { { onNavigate(PlayerDestination.AlbumDetail(it)) } }
    val artist = result.openArtistId?.takeIf { sure && result.inLibrary && !visiting }?.let { { onNavigate(PlayerDestination.ArtistDetail(it)) } }

    Box(Modifier.fillMaxSize()) {
        HearBackdrop(colors) { SoulSyncArtwork(url = art, contentDescription = null, fallbackIcon = Icons.Default.MusicNote, maxPx = 240, modifier = it) }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            HearTitle { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to listening", tint = Color.White) } }
            HearFoundView(
                result, colors, main, second,
                deeds = listOfNotNull(
                    if (sure && !guest) kept.heart() else null,
                    album?.let { HearDeed(Icons.Default.Album, "Album", run = it) },
                    artist?.let { HearDeed(Icons.Default.Person, "Artist", run = it) },
                ),
                note = if (!sure) LIKELY_MEANS else kept.note ?: request.note,
                onAgain = onAgain,
                sung = if (sure && playable != null) ({ HearSung(result, api) }) else null,
                menu = if (sure && playable != null) ({ HearMore(playable, result) }) else null,
                onArtist = artist, onAlbum = album,
            ) { SoulSyncArtwork(url = art, contentDescription = null, fallbackIcon = Icons.Default.MusicNote, modifier = it) }
        }
    }
}

/** radio, playlists, the queue: the menu every song of yours has */
@Composable
private fun HearMore(song: ActivePlayable, result: HearResult) = Column(
    Modifier.widthIn(min = 72.dp).padding(vertical = 4.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    MoreActionsButton(
        song.toContextItem(SongRefPayload(song.title, result.recording?.artist.orEmpty(), result.recording?.album, lib2TrackId = result.trackId)),
        label = "More for ${song.title}", size = 52.dp, iconSize = 24.dp, tint = Color.White,
        modifier = Modifier.size(52.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.09f)),
    )
    Text("More", color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
}

private fun HearResult.playable(api: PlayerApiClient, art: String?): ActivePlayable? = trackId?.takeIf { inLibrary }?.let { id ->
    ActivePlayable(
        itemType = "track", itemId = id.toString(), title = recording?.title.orEmpty(), subtitle = recording?.artist.orEmpty(),
        artworkUrl = art, streamUrl = api.streamUrl("track", id.toString()), parentId = openAlbumId?.toString(),
    )
}
