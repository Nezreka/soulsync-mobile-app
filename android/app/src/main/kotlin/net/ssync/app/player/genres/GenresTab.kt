package net.ssync.app.player.genres

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.ssync.app.player.EmptyBox
import net.ssync.app.player.HomeWarmCache
import net.ssync.app.player.LoadingBox
import net.ssync.app.player.PlayerDestination
import net.ssync.app.player.SoulSyncArtwork
import net.ssync.app.player.keptCard
import net.ssync.app.player.keptGrid
import net.ssync.app.player.rememberKept
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.tvArtFocus
import net.ssync.player.GenreShelf
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicChannel
import net.ssync.player.PlayerApiClient
import kotlin.math.absoluteValue

private const val TRIES = 6
private const val BUILDING_MS = 4_000L

/** the genres and moods the library has enough songs of, each with a page */
@Composable
internal fun GenresTab(api: PlayerApiClient, onNavigate: (PlayerDestination) -> Unit, onDeviceRevoked: () -> Unit) {
    var channels by rememberKept("genres", api.baseUrl) {
        mutableStateOf(HomeWarmCache.musicStations.takeIf { it.isNotEmpty() && HomeWarmCache.baseUrl == api.baseUrl })
    }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(api) {
        if (channels != null) return@LaunchedEffect
        // a big library's first answer takes the server a while, it says so meanwhile
        repeat(TRIES) {
            when (val r = api.fetchMusicChannels()) {
                is MusicApiResult.Success -> {
                    channels = r.data
                    return@LaunchedEffect
                }
                MusicApiResult.DeviceRevoked -> return@LaunchedEffect onDeviceRevoked()
                is MusicApiResult.Error -> delay(BUILDING_MS)
            }
        }
        failed = true
    }
    val all = channels ?: return if (failed) EmptyBox("Couldn't read your genres. Try again in a moment.") else LoadingBox()
    val genres = remember(all) { GenreShelf.genres(all) }
    val moods = remember(all) { GenreShelf.moods(all) }
    if (genres.isEmpty() && moods.isEmpty()) return EmptyBox("A genre shows up here once your library has 20 songs of it.")
    val tv = LocalIsTv.current
    LazyVerticalGrid(
        state = keptGrid("genres"),
        columns = GridCells.Adaptive(minSize = if (tv) 216.dp else 160.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        genreGrid("Moods", moods, api) { onNavigate(PlayerDestination.MusicMood(it.id, it.name)) }
        genreGrid("Genres", genres, api) { onNavigate(PlayerDestination.MusicGenre(it.name)) }
    }
}

private fun LazyGridScope.genreGrid(title: String, of: List<MusicChannel>, api: PlayerApiClient, onOpen: (MusicChannel) -> Unit) {
    if (of.isEmpty()) return
    item(key = title, span = { GridItemSpan(maxLineSpan) }) {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
    }
    items(of, key = { it.id }, contentType = { "tile" }) { channel ->
        GenreTile(channel, api, Modifier.keptCard("genre-${channel.id}")) { onOpen(channel) }
    }
}

/** its own colour, always the same one, and a cover tucked into the corner */
@Composable
private fun GenreTile(channel: MusicChannel, api: PlayerApiClient, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val colours = remember(channel.name) { genreColours(channel.name) }
    val cover = remember(channel) { channel.trackItems.firstNotNullOfOrNull { api.artwork.albumArtwork(it.albumId) } }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(104.dp)
            .tvArtFocus(shape)
            .clip(shape)
            .background(Brush.linearGradient(colours))
            .border(0.75.dp, Color.White.copy(alpha = 0.10f), shape)
            .clickable(onClick = onClick),
    ) {
        if (cover != null) {
            val corner = RoundedCornerShape(10.dp)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 16.dp, y = 14.dp)
                    .size(78.dp)
                    .rotate(18f)
                    .clip(corner)
                    .border(1.dp, Color.White.copy(alpha = 0.16f), corner),
            ) {
                SoulSyncArtwork(cover, contentDescription = null, fallbackIcon = Icons.Default.MusicNote, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.padding(start = 14.dp, top = 12.dp, end = 58.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                // a long word broke in its middle ("Singer-Songw/riter"): it may break at the dash
                channel.name.replace("-", "-\u200B"),
                color = Color.White,
                fontSize = 16.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(songs(channel.count), color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp, maxLines = 1)
        }
    }
}

internal fun songs(count: Int): String = if (count == 1) "1 song" else "%,d songs".format(count)

/** the same colours for a genre on every screen and every day. dark enough for white words */
internal fun genreColours(name: String): List<Color> {
    val hue = (GenreShelf.key(name).hashCode().absoluteValue % 360).toFloat()
    return listOf(Color.hsv(hue, 0.62f, 0.56f), Color.hsv((hue + 34f) % 360f, 0.72f, 0.30f))
}
