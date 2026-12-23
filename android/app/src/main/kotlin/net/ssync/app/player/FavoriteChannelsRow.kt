package net.ssync.app.player

import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.runtime.Composable
import kotlinx.coroutines.delay
import net.ssync.player.GuideScheduleAnswer
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/**
 * Home's Favorite channels row (layout id "favorite-channels", right under
 * On Live TV right now): what's on the profile's favorite guide channels,
 * in its order, from GET /api/player/guide/favorites/now. The server
 * windows its own guide over the favorites, so this never builds a
 * channel; no favorites (or video off) is no channels, and no row.
 * A card tunes its channel the way the live row's cards do.
 */
internal object HomeFavoriteChannels {
    const val ROW = "favorite-channels"
    private const val HOURS = 6
    private const val BUILD_WAITS = 15

    /** the last answer, for the tune's channel surfing and its queue refill */
    @Volatile var latest: List<EpgChannel> = emptyList()
        private set

    /** the favorites as the guide draws them; [answer] is the server's (a
     *  building one has none yet) */
    fun channels(answer: GuideScheduleAnswer, resolveArt: (String) -> String?): List<EpgChannel> {
        if (answer.building) return emptyList()
        val baseS = answer.baseS?.toLongOrNull() ?: return emptyList()
        return answer.channels.map { ServerGuide.toEpg(it, baseS, resolveArt) }
    }

    /** a card a favorite airing something at [nowSec], in their order:
     *  none for the rest, so no favorites is no row */
    fun highlights(
        channels: List<EpgChannel>,
        nowSec: Long,
        tune: (EpgChannel) -> (PlaybackCoordinator) -> Unit,
    ): List<HomeLiveHighlight> = channels.mapNotNull { ch ->
        val airing = ch.programs.firstOrNull { nowSec in it.startEpochSec until it.endEpochSec }
            ?: return@mapNotNull null
        val total = (airing.endEpochSec - airing.startEpochSec).coerceAtLeast(1L)
        val elapsed = (nowSec - airing.startEpochSec).coerceIn(0L, total)
        HomeLiveHighlight(
            channelId = ch.id,
            channelNumber = ch.number,
            channelName = ch.name,
            programTitle = airing.title.ifBlank { ch.name },
            programSubtitle = "CH ${ch.number} · ${ch.name}",
            artworkUrl = airing.artworkUrl ?: ch.mosaicArt.firstOrNull(),
            progressFraction = (elapsed.toFloat() / total.toFloat()).coerceIn(0.03f, 0.99f),
            tune = tune(ch),
        )
    }

    /** this profile's favorites airing now; empty when it has none, or the
     *  server can't say (an older one has no such route) */
    suspend fun load(api: PlayerApiClient): List<HomeLiveHighlight> {
        var waits = 0
        while (true) {
            val answer = when (val r = api.fetchGuideFavoritesNow(HOURS)) {
                is MusicApiResult.Success -> r.data
                else -> return emptyList()
            }
            if (answer.building && ++waits <= BUILD_WAITS) {
                delay(2_000L)
                continue
            }
            val chans = channels(answer) { api.artwork.resolve(it) }
            latest = chans
            return highlights(chans, System.currentTimeMillis() / 1000L) { ch ->
                { coord -> tuneRowChannel(ch, api, coord) { latest } }
            }
        }
    }
}

private fun favoritePlayable(ch: EpgChannel, p: EpgProgram, api: PlayerApiClient, offsetMs: Long): ActivePlayable =
    ActivePlayable(
        itemType = p.itemType,
        itemId = p.itemId,
        title = p.title,
        subtitle = if (p.itemType == "commercial") "Commercial Break · CH ${ch.number} ${ch.name}" else "CH ${ch.number} · ${ch.name}",
        artworkUrl = p.artworkUrl,
        streamUrl = api.streamUrl(p.itemType, p.itemId),
        isVideo = !ch.isMusic,
        resumePositionMs = offsetMs,
        durationMs = ((p.endEpochSec - p.startEpochSec).coerceAtLeast(0L)) * 1000L,
        isLiveGuide = true,
        channelId = ch.id,
        channelName = ch.name,
        channelNumber = ch.number,
    )

/** tune a card of home's Favorite channels or On Live TV right now in at the
 *  minute it's on: what's airing from where it is, the rest of the window
 *  after it; channel up and down go through [row], the row it's in, and the
 *  queue refills from the guide */
internal fun tuneRowChannel(
    ch: EpgChannel,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    row: () -> List<EpgChannel>,
) {
    val nowSec = System.currentTimeMillis() / 1000L
    val active = ch.programs.firstOrNull { nowSec in it.startEpochSec until it.endEpochSec }
        ?: ch.programs.firstOrNull() ?: return
    val offsetMs = if (nowSec in active.startEpochSec until active.endEpochSec) (nowSec - active.startEpochSec) * 1000L else 0L
    val upcoming = ch.programs.filter { it.startEpochSec >= active.endEpochSec }.take(18)
        .map { favoritePlayable(ch, it, api, 0L) }
    val primary = favoritePlayable(ch, active, api, offsetMs)
    if (ch.isMusic) {
        coordinator.playAudio(primary, upcoming)
        return
    }
    coordinator.liveChannelSurfer = { curId, delta ->
        val video = row().filter { !it.isMusic && it.programs.isNotEmpty() }
        val idx = video.indexOfFirst { it.id == curId }
        if (idx >= 0 && video.size > 1) tuneRowChannel(video[(idx + delta + video.size) % video.size], api, coordinator, row)
    }
    coordinator.liveChannelRefiller = { chId ->
        val now = System.currentTimeMillis() / 1000L
        val fresh = ServerGuide.channelsFor(api.baseUrl, now, now + 8L * 3600L)?.firstOrNull { it.id == chId }
            ?: row().firstOrNull { it.id == chId }
        if (fresh == null || fresh.isMusic) {
            emptyList()
        } else {
            fresh.programs.filter { it.endEpochSec > now + 5L }.take(12).map { favoritePlayable(fresh, it, api, 0L) }
        }
    }
    coordinator.playVideo(primary, upcoming = upcoming)
}

/** the phone and tablet home's row: wide cards, as On Live TV Right Now's */
@Composable
internal fun FavoriteChannelsRail(
    highlights: List<HomeLiveHighlight>,
    coordinator: PlaybackCoordinator,
    onGuide: () -> Unit,
) {
    MediaRail(title = "Favorite Channels", actionLabel = "Guide", onAction = onGuide) {
        items(highlights, key = { "fav-${it.channelId}" }) { ch ->
            WideMediaCard(
                title = ch.programTitle,
                subtitle = "LIVE · ${ch.programSubtitle}",
                artworkUrl = ch.artworkUrl,
                fallbackArtworkUrl = ch.artworkUrl?.replace("/backdrop/", "/poster/"),
                progress = ch.progressFraction,
                onClick = { ch.tune(coordinator) },
            )
        }
    }
}

/** the TV home's shelf: wide live cards, as On Live TV Right Now's */
internal fun favoriteChannelsShelf(
    highlights: List<HomeLiveHighlight>,
    coordinator: PlaybackCoordinator,
): TvSpotlightShelf = TvSpotlightShelf(
    HomeFavoriteChannels.ROW,
    "Favorite Channels",
    cardStyle = TvCardStyle.WIDESCREEN,
    items = highlights.take(16).map { ch ->
        TvSpotlightCard(
            key = "fav-${ch.channelId}",
            title = ch.programTitle,
            subtitle = ch.programSubtitle,
            metaChips = listOf("LIVE NOW"),
            posterUrl = ch.artworkUrl,
            backdropUrl = ch.artworkUrl,
            fallbackIcon = Icons.Default.LiveTv,
            progress = ch.progressFraction,
            isLive = true,
            onClick = { ch.tune(coordinator) },
        )
    },
)
