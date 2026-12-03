package net.ssync.app.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import net.ssync.player.DetailEpisode
import net.ssync.player.DetailSeason
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.VideoRequestResult
import net.ssync.player.YtVideo

/*
 * a youtube channel is a show: a year is a season, a video an episode
 * (numbered oldest first within its year). a video without a file is a
 * missing episode: dimmed, tagged, and it gets its own request button
 * instead of play. no "get all" for a channel, one video at a time.
 */

/** the channel's videos as a show's seasons, newest year first */
internal fun ytChannelSeasons(
    videos: List<YtVideo>,
    intIdOf: Map<String, Int>,
    watched: (YtVideo) -> Boolean,
    wantedOf: (YtVideo) -> String?,
): List<DetailSeason> =
    videos.groupBy { it.publishedAt?.take(4)?.toIntOrNull() ?: 0 }
        .toSortedMap(compareByDescending { it })
        .map { (year, vids) -> ytSeason(year, vids, intIdOf, watched, wantedOf) }

private fun ytSeason(
    year: Int,
    vids: List<YtVideo>,
    intIdOf: Map<String, Int>,
    watched: (YtVideo) -> Boolean,
    wantedOf: (YtVideo) -> String?,
): DetailSeason = DetailSeason(
    id = year,
    seasonNumber = year,
    title = if (year == 0) "Undated" else year.toString(),
    episodeTotal = vids.size,
    episodeOwned = vids.count { it.downloaded },
    episodes = vids.sortedBy { it.publishedAt ?: "" }.mapIndexed { i, v ->
        DetailEpisode(
            id = intIdOf.getValue(v.id),
            episodeNumber = i + 1,
            title = v.title,
            airDate = v.publishedAt,
            runtimeMinutes = v.durationSeconds?.let { (it + 59) / 60 },
            hasStill = true,
            owned = v.downloaded,
            wanted = if (v.downloaded) null else wantedOf(v),
            watched = watched(v),
            // a part watched video's bar; a watched one has the check
            progress = if (watched(v)) null else v.progress,
        )
    },
)

/** what a missing video's button starts as: asked for already, or not */
internal fun ytInitialResult(wanted: String?): VideoRequestResult? = when {
    wanted == null || wanted == "failed" -> null
    wanted == "requested" -> VideoRequestResult.Asked(already = true)
    else -> VideoRequestResult.Got
}

/** how a request that went through marks the video's tag */
internal fun ytWantedAfter(result: VideoRequestResult): String? = when (result) {
    VideoRequestResult.Got -> "wanted"
    is VideoRequestResult.Asked -> "requested"
    VideoRequestResult.OnTheWay -> "downloading"
    else -> null
}

/** a profile that downloads right away gets it, the rest ask */
internal suspend fun requestYtVideo(
    api: PlayerApiClient,
    video: YtVideo,
    channelId: String,
    channelTitle: String,
    mode: String,
): MusicApiResult<VideoRequestResult> = api.requestYoutubeVideo(
    videoId = video.id,
    title = video.title,
    channelId = video.channelId ?: channelId,
    channelTitle = channelTitle,
    get = mode == "download",
)

internal fun ytRequestLabel(result: VideoRequestResult?, busy: Boolean, mode: String): String = when (result) {
    VideoRequestResult.Got -> "Added to wishlist"
    is VideoRequestResult.Asked -> if (result.already) "Already requested" else "Requested"
    VideoRequestResult.OnTheWay -> "On the way"
    VideoRequestResult.Owned -> "In library"
    is VideoRequestResult.Error -> result.message
    null -> when {
        mode != "download" && mode != "ask" -> "Not available"
        busy -> "Requesting…"
        mode == "download" -> "Get video"
        else -> "Request video"
    }
}

internal fun ytRequestDone(result: VideoRequestResult?): Boolean =
    result is VideoRequestResult.Got || result is VideoRequestResult.Asked ||
        result is VideoRequestResult.OnTheWay || result is VideoRequestResult.Owned

/** the tv season view's button for a video without a file, where play sits for one with */
@Composable
internal fun TvYoutubeRequestButton(
    video: YtVideo,
    ep: DetailEpisode,
    channelId: String,
    channelTitle: String,
    mode: String,
    api: PlayerApiClient,
    onRequested: (VideoRequestResult) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var busy by remember(video.id) { mutableStateOf(false) }
    var result by remember(video.id, ep.wanted) { mutableStateOf(ytInitialResult(ep.wanted)) }
    val canRequest = mode == "download" || mode == "ask"
    val done = ytRequestDone(result)
    val onClick: () -> Unit = {
        if (canRequest && !busy && !done) {
            busy = true
            scope.launch {
                when (val res = requestYtVideo(api, video, channelId, channelTitle, mode)) {
                    is MusicApiResult.Success -> {
                        result = res.data
                        onRequested(res.data)
                    }
                    is MusicApiResult.Error -> result = VideoRequestResult.Error(res.message)
                    MusicApiResult.DeviceRevoked -> Unit
                }
                busy = false
            }
        }
    }
    TvHeroButton(
        label = ytRequestLabel(result, busy, mode),
        icon = if (done) Icons.Default.Check else Icons.Default.Download,
        primary = canRequest && !done,
        active = done,
        alwaysLabelled = true,
        modifier = modifier,
        onClick = onClick,
    )
}
