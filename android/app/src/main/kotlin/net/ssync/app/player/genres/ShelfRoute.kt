package net.ssync.app.player.genres

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import net.ssync.app.player.EmptyBox
import net.ssync.app.player.HomeWarmCache
import net.ssync.app.player.LoadingBox
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.PlaylistBody
import net.ssync.app.player.PlaylistPage
import net.ssync.app.player.folders.FolderScreen
import net.ssync.app.player.rememberKept
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicChannel
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlaylistTrackItem

@Composable
internal fun ShelfRoute(
    to: PlayerDestination,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    when (to) {
        is PlayerDestination.MusicGenre -> ShelfScreen(ShelfKind.GENRE, to.name, api, coordinator, onNavigate, onDeviceRevoked)
        is PlayerDestination.MusicLabel -> ShelfScreen(ShelfKind.LABEL, to.name, api, coordinator, onNavigate, onDeviceRevoked)
        is PlayerDestination.MusicMood -> MoodScreen(to.id, api, coordinator, onDeviceRevoked)
        is PlayerDestination.MusicFolder -> FolderScreen(to, api, coordinator, onNavigate)
        else -> Unit
    }
}

/** a mood is a list of songs, so its page is a playlist's */
@Composable
private fun MoodScreen(id: String, api: PlayerApiClient, coordinator: PlaybackCoordinator, onDeviceRevoked: () -> Unit) {
    var mood by rememberKept("mood", id) {
        mutableStateOf(HomeWarmCache.musicStations.takeIf { HomeWarmCache.baseUrl == api.baseUrl }?.firstOrNull { it.id == id })
    }
    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(id, api) {
        if (mood == null) when (val r = api.fetchMusicChannels()) {
            is MusicApiResult.Success -> mood = r.data.firstOrNull { it.id == id }
            MusicApiResult.DeviceRevoked -> onDeviceRevoked()
            is MusicApiResult.Error -> Unit
        }
        asked = true
    }
    val of = mood ?: return if (asked) EmptyBox("Couldn't read this mood. Try again in a moment.") else LoadingBox()
    PlaylistBody(remember(of) { moodPage(of) }, "mood:$id", api, coordinator)
}

internal fun moodPage(of: MusicChannel) = PlaylistPage(
    name = of.name,
    about = of.description,
    songs = of.trackItems.map {
        PlaylistTrackItem(title = it.title, artist = it.artist, trackId = it.id, albumId = it.albumId, durationMs = it.seconds * 1000L)
    },
    // its songs change with the library, there is no list to keep on the phone
    download = null,
    kind = "Mood",
)
