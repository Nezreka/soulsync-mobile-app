package net.ssync.app.player

import android.os.Bundle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import kotlinx.coroutines.MainScope
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.PlayerApiClient
import net.ssync.player.ReviewsPage
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * debug only: the ratings and reviews parts against canned answers (no
 * server, nothing paired), for screenshots.
 * `adb shell am start -n net.ssync.app/.player.RatingsSandboxActivity
 * --es mode page|compose|prompt|mine|home|rate|end [--ez tv true]`
 * end: the player's "how was it?" (--es at credits|end, --ez hud, --ez focus, --ez rated)
 */
class RatingsSandboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra("mode") ?: "page"
        SLOW_MS = intent.getLongExtra("slow", 0L)
        NO_RATINGS = intent.getBooleanExtra("old_server", false)
        RATED = intent.getBooleanExtra("rated", false)
        val tv = intent.getBooleanExtra("tv", false)
        val http = OkHttpClient.Builder().addInterceptor(CannedRatings).build()
        val api = PlayerApiClient("http://sandbox.local", http)
        val loader = ImageLoader.Builder(this).okHttpClient(OkHttpClient()).build()
        RatingsHub.bind(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CompositionLocalProvider(LocalSoulSyncImageLoader provides loader, LocalIsTv provides tv) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF07070A))) {
                        when (mode) {
                            "compose" -> ReviewComposerSheet(api, RateTarget("movie", "7"), "Heat", CannedRatings.page(), onDone = {})
                            "prompt" -> Prompt(api)
                            "mine" -> YourRatingsScreen(api, onNavigate = {}, onDeviceRevoked = {})
                            "home" -> Column(Modifier.padding(top = 60.dp)) { ReviewedOnServerRow(api, onNavigate = {}) }
                            "menu" -> Menu(api, intent.getBooleanExtra("preload", true))
                            "end" -> EndOfPlayback(
                                api,
                                intent.getStringExtra("at") ?: "credits",
                                intent.getBooleanExtra("hud", false),
                                intent.getBooleanExtra("focus", false),
                            )
                            "rate" -> RateSheet(api, RateTarget("track", "5"), "Glory Box", "Portishead · Dummy", null, onDismiss = {})
                            else -> Page(api, tv)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Page(api: PlayerApiClient, tv: Boolean) {
    val t = RateTarget("movie", "7")
    val list = rememberLazyListState()
    LazyColumn(
        state = list,
        contentPadding = PaddingValues(top = if (tv) 40.dp else 50.dp, bottom = 80.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(Modifier.padding(start = if (tv) TvDetailGutter else 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Heat", color = Color.White, fontSize = if (tv) 44.sp else 34.sp, fontWeight = FontWeight.ExtraBold)
                Text("1995  ·  2h 50m  ·  Crime, Drama", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
                if (tv) TvTitleStars(api, t, imdb = 8.3, rt = 83, metacritic = 76, tmdb = 8.0)
                // the hero's buttons as the page has them: Play, Watchlist, then Rate beside it
                if (tv) androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvHeroButton("Play", androidx.compose.material.icons.Icons.Default.PlayArrow, primary = true, onClick = {})
                    TvHeroButton("Watchlist", androidx.compose.material.icons.Icons.Default.BookmarkAdd, onClick = {})
                    TvRateButton(api, t, "Heat", "1995", null)
                }
            }
            if (!tv) PhoneDetailFacts(8.3, 83, 76, 8.0, listOf("4K · HDR10", "Dolby Atmos 7.1"), api = api, rate = t)
        }
        item {
            if (tv) TvServerReviewsItem(api, t, "Heat", list, 1) else ServerReviewsSection(api, t, "Heat")
        }
    }
}

/** the title page's ⋯: Rate… from the real menu, with the title's numbers already loaded (as on its page) */
@Composable
private fun Menu(api: PlayerApiClient, preload: Boolean) {
    val coordinator = androidx.compose.runtime.remember { PlaybackCoordinator(api, MainScope(), { null }) }
    var ready by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // preload=false: the sheet opens before the title's numbers are here
        if (preload) RatingsHub.load(api, RateTarget("movie", "7"))
        ready = true
    }
    if (ready) {
        MediaContextMenuSheet(
            item = MediaContextItem(itemType = "movie", itemId = "7", title = "Heat", subtitle = "1995", isVideo = true, actionsOnly = true),
            api = api,
            coordinator = coordinator,
            onNavigate = {},
            onDismiss = {},
        )
    }
}

@Composable
private fun Prompt(api: PlayerApiClient) {
    val coordinator = androidx.compose.runtime.remember {
        PlaybackCoordinator(api, MainScope(), { null })
    }
    LaunchedEffect(Unit) {
        RatePrompts.finished(api, ActivePlayable("movie", "7", "Heat", "1995", streamUrl = ""))
    }
    Box(Modifier.fillMaxSize()) {
        Text("Movies", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 24.dp, top = 140.dp))
        RatePromptHost(api, coordinator, onNavigate = {})
    }
}

/**
 * the player at the credits (or the end) of Heat: a still of the credits, the
 * skip button where the player has it, and the real strip. hud: a stand-in for
 * the controls' deck so the strip sits where it would over them. focus: Up
 * pressed from the picture, as the remote would
 */
@Composable
private fun EndOfPlayback(api: PlayerApiClient, at: String, hud: Boolean, focus: Boolean) {
    val isTv = LocalIsTv.current
    val f = androidx.compose.runtime.remember { RateAtEndFocus() }
    val credits = net.ssync.player.VideoMarker(kind = "credits", start = 5400.0, end = 5900.0)
    val ended = at == "end"
    LaunchedEffect(focus) {
        if (focus) {
            kotlinx.coroutines.delay(2_500L)
            f.up()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(
            Modifier.fillMaxSize().padding(top = if (isTv) 90.dp else 40.dp),
            verticalArrangement = Arrangement.spacedBy(if (isTv) 22.dp else 14.dp),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        ) {
            for ((role, who) in listOf(
                "Directed by" to "MICHAEL MANN", "Director of Photography" to "DANTE SPINOTTI",
                "Edited by" to "DOV HOENIG", "Music by" to "ELLIOT GOLDENTHAL", "Production Designer" to "NEIL SPISAK",
            )) {
                Text("$role   $who", color = Color.White.copy(alpha = 0.85f), fontSize = if (isTv) 18.sp else 13.sp)
            }
        }
        if (hud) {
            Box(
                Modifier.fillMaxWidth().height(if (isTv) 200.dp else 170.dp).align(androidx.compose.ui.Alignment.BottomCenter)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f)))),
            ) {
                Text("Heat", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 40.dp, top = 40.dp))
                Box(Modifier.padding(start = 40.dp, end = 40.dp, top = 90.dp).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.3f)))
            }
        }
        if (!ended) {
            Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomEnd) {
                VideoSkipButton(
                    skip = net.ssync.player.VideoSkip("credits", "Skip credits", 5900.0, 5400.0),
                    mode = "ask",
                    hudVisible = hud,
                    onSkip = {},
                    onWatchIt = {},
                    onReleaseFocus = {},
                    modifier = Modifier.padding(end = if (isTv) 56.dp else 20.dp, bottom = if (hud) (if (isTv) 230.dp else 190.dp) else (if (isTv) 72.dp else 40.dp)),
                )
            }
        }
        RateAtEndLayer(
            api = api,
            item = ActivePlayable("movie", "7", "Heat", "1995", streamUrl = ""),
            markers = listOf(credits),
            positionMs = if (ended) 5_900_000L else 5_404_000L,
            durationMs = 5_900_000L,
            isPlaying = !ended,
            hudVisible = hud,
            focus = f,
            onReleaseFocus = {},
            onWriteReview = {},
        )
    }
}

/** rated already: the strip says what you gave */
internal var RATED = false

/** the answers a server with four people on it would give */
internal var SLOW_MS = 0L

/** a server without the ratings routes (older than player-reviews): every one is a 404 */
internal var NO_RATINGS = false

private object CannedRatings : Interceptor {
    private val now = System.currentTimeMillis() / 1000

    private const val DIST = """{"average":4.25,"count":4,"distribution":{"3.5":1,"4":1,"4.5":1,"5":1}}"""
    private const val CAN = """{"rate":true,"review":true,"words":true,"moderate":true}"""

    private fun reviews() = """[
      {"id":2,"note_id":20,"profile_id":2,"profile":{"name":"Ada","avatar_color":"#e5484d"},"body":"One of the best crime films ever made. The diner scene is two actors at the top of their game and the street shootout still has no equal.\n\nWatch it on the biggest screen you have.","spoiler":false,"shared":true,"mine":false,"created_at":${now - 5 * 3600},"rating":5,"helpful":3,"my_helpful":false,"friend":true,"reactions":{"fire":2,"clap":1},"my_reactions":["fire"],
       "replies":[{"id":40,"body":"That diner scene. Every time.","profile":{"name":"Cam","avatar_color":"#f59e0b"},"profile_id":3,"created_at":${now - 2 * 3600},"mine":false,"reactions":{},"my_reactions":[]}]},
      {"id":3,"note_id":21,"profile_id":4,"profile":{"name":"Bo","avatar_color":"#3b82f6"},"body":"The ending at the airport, with the lights, is the whole film in one shot. Neil goes back for Waingro and that's it.","spoiler":true,"shared":true,"mine":false,"created_at":${now - 86400},"rating":4.5,"helpful":0,"my_helpful":false,"reactions":{},"my_reactions":[],"replies":[]},
      {"id":4,"note_id":22,"profile_id":3,"profile":{"name":"Cam","avatar_color":"#f59e0b"},"body":"Long, and the family stuff drags. The heists are incredible though.","spoiler":false,"shared":true,"mine":false,"created_at":${now - 3 * 86400},"edited_at":${now - 2 * 86400},"rating":3.5,"helpful":1,"my_helpful":true,"reactions":{},"my_reactions":[],"replies":[]}
    ]"""

    fun page(): ReviewsPage = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        .decodeFromString(ReviewsPage.serializer(), body("/api/player/reviews/movie/7", "GET"))

    /** the rating a PUT sent, echoed back like the server does */
    private var sent: String? = null

    private fun body(path: String, method: String): String = when {
        path.startsWith("/api/player/ratings/prompt") ->
            """{"ask":true,"item_type":"movie","item_id":"7","title":"Heat","subtitle":"1995","href":"/player/movies/7"}"""
        path == "/api/player/ratings" ->
            """{"total":4,"counts":{"movie":2,"album":1,"track":1},"ratings":[
              {"item_type":"movie","item_id":"7","rating":4.5,"rated_at":${now - 3600},"title":"Heat","subtitle":"1995","href":"/player/movies/7","review":{"id":9,"body":"The best heist film there is.","spoiler":false,"shared":true}},
              {"item_type":"album","item_id":"3","rating":5,"rated_at":${now - 86400},"title":"Dummy","subtitle":"Portishead","href":"/player/music/album/3"},
              {"item_type":"track","item_id":"5","rating":4,"rated_at":${now - 4 * 86400},"title":"Glory Box","subtitle":"Portishead · Dummy","href":"/player/music/album/3?track=5"},
              {"item_type":"movie","item_id":"8","rating":2.5,"rated_at":${now - 9 * 86400},"title":"Tenet","subtitle":"2020","href":"/player/movies/8"}]}"""
        path.startsWith("/api/player/ratings/") && method == "GET" ->
            """{"rating":${sent ?: if (RATED) "4" else "null"},"server":$DIST,"reviews":3,"can":$CAN}"""
        path.startsWith("/api/player/ratings/") ->
            """{"rating":${sent ?: "null"},"server":$DIST}"""
        path.startsWith("/api/player/reviews/recent") ->
            """{"reviews":[
              {"id":2,"profile":{"name":"Ada"},"item_type":"movie","item_id":"7","body":"One of the best crime films ever made.","spoiler":false,"rating":5,"created_at":${now - 5 * 3600},"title":{"title":"Heat","subtitle":"1995","href":"/player/movies/7"}},
              {"id":5,"profile":{"name":"Bo"},"item_type":"episode","item_id":"55","body":"","spoiler":true,"rating":4.5,"created_at":${now - 86400},"title":{"title":"Ozymandias","subtitle":"Breaking Bad · S5E14","href":"/player/tv/2/episode/55"}},
              {"id":6,"profile":{"name":"Cam"},"item_type":"album","item_id":"3","body":"Still sounds like nothing else.","spoiler":false,"rating":4,"created_at":${now - 2 * 86400},"title":{"title":"Dummy","subtitle":"Portishead","href":"/player/music/album/3"}}]}"""
        path.startsWith("/api/player/reviews/") ->
            """{"mine":null,"reviews":${reviews()},"total":3,"rating":null,"server":$DIST,"can":$CAN,"sort":"newest"}"""
        path.startsWith("/api/player/social") ->
            """{"reactions":[],"quick":[],"enabled":true,"capped":false,"prefs":{"see":"everyone","tell_sender":true,"rate_prompt":true},"unseen":0}"""
        else -> "{}"
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (req.method == "PUT") {
            val buf = okio.Buffer()
            req.body?.writeTo(buf)
            sent = Regex("\"rating\":([0-9.]+)").find(buf.readUtf8())?.groupValues?.get(1)?.takeIf { it != "0.0" }
        }
        // a real server takes a moment; the sheets must work while it answers
        if (req.method == "GET" && req.url.encodedPath.startsWith("/api/player/ratings/")) Thread.sleep(SLOW_MS)
        val path = req.url.encodedPath
        if (NO_RATINGS && (path.startsWith("/api/player/ratings") || path.startsWith("/api/player/review"))) {
            return Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(404).message("Not Found")
                .body("<!doctype html><title>404</title>".toResponseBody("text/html".toMediaType())).build()
        }
        val text = body(path, req.method)
        return Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(text.toResponseBody("application/json".toMediaType()))
            .build()
    }
}
