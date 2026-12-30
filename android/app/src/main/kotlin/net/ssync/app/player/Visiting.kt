package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.FriendPlace
import net.ssync.player.HomeLibraries
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.SharedHere

/**
 * a friend's place you're in (soulsync core/friends/place.py). it lasts as
 * long as the app does: a fresh start is always your own server.
 */
internal object Visiting {
    var place by mutableStateOf<FriendPlace?>(null)
        private set

    /** what the friend shares with this profile; null until they answer */
    var shared by mutableStateOf<SharedHere?>(null)
    var problem by mutableStateOf<String?>(null)

    /** the friends this profile may visit */
    var friends by mutableStateOf<List<FriendPlace>>(emptyList())

    fun go(to: FriendPlace?) {
        place = to
        shared = null
        problem = null
    }
}

/** at a friend's place: nothing of theirs can be kept, rated, sent or asked for */
internal val LocalVisiting = compositionLocalOf { false }

/** open a friend's title at their place, from your own server's home */
internal val LocalOpenFriendTitle = compositionLocalOf<(FriendPlace, PlayerDestination?) -> Unit> { { _, _ -> } }

/** the page a friend's continue card opens: its link is /player?visit=3&to=<their page> */
internal fun friendPage(href: String?): PlayerDestination? {
    val to = href?.substringAfter('?', "")?.split('&')?.firstOrNull { it.startsWith("to=") }?.removePrefix("to=") ?: return null
    return NotificationRoutes.destinationFor(java.net.URLDecoder.decode(to, "UTF-8"))
}

/** which sidebar places a friend's server has for you */
internal object VisitNav {
    private val PLACES = listOf(
        "/player/guide", "/player/calendar", "/player/watchlist", "/player/watching", "/player/movies", "/player/tv",
        "/player/youtube", "/player/video-playlists", "/player/music", "/player/music/playlists", "/player/podcasts",
        "/player/audiobooks", "/player/games", "/player/ratings",
    )

    /** [mine]: what your own profile leaves out of the sidebar stays out there too */
    fun hidden(mine: Set<String>, shared: SharedHere?): Set<String> {
        val open = buildSet {
            if (shared?.movies == true) add("/player/movies")
            if (shared?.tv == true) add("/player/tv")
            if (shared?.music == true) add("/player/music")
        }
        return mine + (PLACES - open)
    }

    // rows made of what isn't shared: live tv and its channels, playlists, home videos,
    // what you want or listen to. their own catalogue would fill some of these in here
    private val HIDDEN_ROWS = setOf(
        "live-guide", HomeFavoriteChannels.ROW, "premieres", "discovery-playlists", "watchlist", "youtube",
        "podcasts", "audiobooks", HomeLibraries.MEMORIES,
    )

    /** a home row that has nothing to do at a friend's */
    fun hidesRow(id: String): Boolean = id in HIDDEN_ROWS

    /** a page that exists at a friend's; anything else is your own server's */
    fun hasPage(dest: PlayerDestination): Boolean = when (dest) {
        PlayerDestination.Home, PlayerDestination.Movies, PlayerDestination.Tv, PlayerDestination.Music,
        PlayerDestination.AllCollections, PlayerDestination.Search,
        is PlayerDestination.Library, is PlayerDestination.MovieDetail, is PlayerDestination.ShowDetail,
        is PlayerDestination.EpisodeDetail, is PlayerDestination.CollectionDetail,
        is PlayerDestination.ArtistDetail, is PlayerDestination.AlbumDetail, is PlayerDestination.SearchQuery,
        is PlayerDestination.MusicGenre, is PlayerDestination.MusicLabel,
        // yours, reached from anywhere. hear too: it listens for your own
        // server wherever you are standing, a friend's included
        PlayerDestination.Settings, PlayerDestination.Notifications, PlayerDestination.Hear,
        -> true
        else -> false
    }
}

/** keeps the list of friends and, on a visit, what they share. a friend you may no longer visit ends it */
@Composable
internal fun VisitKeeper(home: PlayerApiClient, there: PlayerApiClient?, onEnd: () -> Unit) {
    LaunchedEffect(home) {
        (home.fetchFriends() as? MusicApiResult.Success)?.let { Visiting.friends = it.data }
    }
    val place = Visiting.place ?: return
    LaunchedEffect(there) {
        val list = (home.fetchFriends() as? MusicApiResult.Success)?.data
        if (list != null) {
            Visiting.friends = list
            if (list.none { it.id == place.id }) {
                onEnd()
                return@LaunchedEffect
            }
        }
        askShared(there ?: return@LaunchedEffect)
    }
}

internal suspend fun askShared(there: PlayerApiClient) {
    when (val r = there.fetchSharedHere()) {
        is MusicApiResult.Success -> {
            Visiting.shared = r.data
            Visiting.problem = null
        }
        is MusicApiResult.Error -> Visiting.problem = r.message
        MusicApiResult.DeviceRevoked -> Unit
    }
}

/** the friend didn't answer, or shares nothing with you now: said on the page, with a way on */
@Composable
internal fun VisitProblem(name: String, message: String, homeName: String, onRetry: () -> Unit, onHome: () -> Unit) {
    val first = remember { FocusRequester() }
    val isTv = LocalIsTv.current
    LaunchedEffect(Unit) { if (isTv) runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text(message, color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                TvAwareButton(onClick = onRetry, modifier = Modifier.focusRequester(first).dpadFocusable(CircleShape)) { Text("Try again") }
                TvAwareButton(onClick = onHome, modifier = Modifier.dpadFocusable(CircleShape)) { Text("Back to $homeName") }
            }
        }
    }
}

/** online or not, as a small dot */
@Composable
internal fun OnlineDot(online: Boolean) {
    Box(
        Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(if (online) Color(0xFF34D399) else Color.White.copy(alpha = 0.3f)),
    )
}
