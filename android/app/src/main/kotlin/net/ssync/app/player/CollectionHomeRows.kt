package net.ssync.app.player

import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import net.ssync.player.CatalogMovie
import net.ssync.player.CatalogShow
import net.ssync.player.PlayerApiClient

/**
 * a collection an admin put on home, as its own row on the phone: posters in
 * the collection's order, see all opens the collection. its own small
 * composable so home's big row builder doesn't grow (the shield's verifier
 * trips on huge compose lambdas).
 */
@Composable
internal fun CollectionHomeRail(
    row: CollectionHomeRow,
    moviesById: Map<Int, CatalogMovie>,
    showsById: Map<Int, CatalogShow>,
    api: PlayerApiClient,
    cardWidth: Dp,
    chipFor: (String, Int) -> String?,
    onNavigate: (PlayerDestination) -> Unit,
) {
    val c = row.collection
    val open = { onNavigate(PlayerDestination.CollectionDetail(c)) }
    MediaRail(title = row.title, actionLabel = "See all", onAction = open) {
        items(row.members.take(50), key = { "colrow-${c.id}-$it" }) { id ->
            if (c.mediaType == "movie") {
                val m = moviesById[id] ?: return@items
                PosterCard(
                    title = m.title,
                    subtitle = m.year?.toString(),
                    artworkUrl = api.artwork.moviePoster(m.id),
                    width = cardWidth,
                    chip = chipFor("movie", m.id),
                    onClick = { onNavigate(PlayerDestination.MovieDetail(m.id)) },
                )
            } else {
                val s = showsById[id] ?: return@items
                PosterCard(
                    title = s.title,
                    subtitle = "${s.episodeCount} episodes",
                    artworkUrl = api.artwork.showPoster(s.id),
                    width = cardWidth,
                    chip = chipFor("show", s.id),
                    onClick = { onNavigate(PlayerDestination.ShowDetail(s.id)) },
                )
            }
        }
    }
}

/** the tv row's last card: the whole collection */
internal fun collectionSeeAllCard(row: CollectionHomeRow, onNavigate: (PlayerDestination) -> Unit) = TvSpotlightCard(
    key = "colrow-${row.collection.id}-all",
    title = "See all",
    subtitle = row.title,
    posterUrl = null,
    backdropUrl = null,
    fallbackIcon = Icons.Default.GridView,
    onClick = { onNavigate(PlayerDestination.CollectionDetail(row.collection)) },
)
