package net.ssync.app.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.player.AlbumMore
import net.ssync.player.PlayerApiClient
import net.ssync.pairing.ui.LocalIsTv

/**
 * under an album (the server's player-polish wave): your playlists that
 * have songs from it, and albums in the library that sound like it. each
 * row only shows when it has something; an older server has neither.
 */
internal object AlbumMoreRules {
    /** "4 songs from it" / "1 song from it" under a playlist */
    fun playlistLine(matched: Int, total: Int): String = when {
        matched <= 0 -> if (total == 1) "1 song" else "$total songs"
        matched == 1 -> "1 song from it"
        else -> "$matched songs from it"
    }

    /** the artist and year, else the server's reason ("same mood") */
    fun albumLine(artist: String?, year: Int?, reason: String?): String =
        listOfNotNull(artist?.takeIf { it.isNotBlank() }, year?.takeIf { it > 0 }?.toString())
            .joinToString(" · ").ifBlank { reason.orEmpty() }
}

internal fun LazyListScope.albumMoreRows(
    more: AlbumMore?,
    api: PlayerApiClient,
    startPad: Dp,
    endPad: Dp,
    onNavigate: (PlayerDestination) -> Unit,
) {
    val m = more ?: return
    if (m.featuredOn.isNotEmpty()) {
        item(key = "album-featured-on") {
            AlbumMoreRail("On your playlists", m.featuredOn.size, startPad, endPad) {
                items(m.featuredOn, key = { "pl${it.id}" }) { p ->
                    val art = api.artwork.resolve(p.imageUrl)
                    AlbumGridTile(
                        title = p.name,
                        subtitle = AlbumMoreRules.playlistLine(p.matchedTracks, p.trackCount),
                        artworkUrl = art,
                        tracksPresent = 0,
                        trackCount = 0,
                        onClick = { onNavigate(PlayerDestination.PlaylistDetail(p.id)) },
                        modifier = Modifier.width(if (LocalIsTv.current) 162.dp else 144.dp),
                    )
                }
            }
        }
    }
    if (m.similarAlbums.isNotEmpty()) {
        item(key = "album-similar") {
            AlbumMoreRail("You might also like", m.similarAlbums.size, startPad, endPad) {
                items(m.similarAlbums, key = { "al${it.id}" }) { a ->
                    val art = api.artwork.resolve(a.imageUrl ?: a.remoteImageUrl) ?: api.artwork.albumArtwork(a.id)
                    AlbumGridTile(
                        title = a.title.ifBlank { "Untitled album" },
                        subtitle = AlbumMoreRules.albumLine(a.artistName, a.year, a.reason),
                        artworkUrl = art,
                        tracksPresent = 0,
                        trackCount = 0,
                        onClick = { onNavigate(PlayerDestination.AlbumDetail(a.id, seed = AlbumSeed(a.title, a.artistName, albumCoverUrl(api, a.id, a.imageUrl), a.year))) },
                        modifier = Modifier.width(if (LocalIsTv.current) 162.dp else 144.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumMoreRail(title: String, count: Int, startPad: Dp, endPad: Dp, content: LazyListScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(16.dp))
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.fillMaxWidth().padding(start = startPad, end = endPad),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            Text("$count", color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        LazyRow(
            contentPadding = PaddingValues(start = startPad, end = endPad),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}
