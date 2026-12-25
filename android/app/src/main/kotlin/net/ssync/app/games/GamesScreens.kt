package net.ssync.app.games

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.LocalSoulSyncImageLoader
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.GameSession
import net.ssync.player.GamesApiClient
import net.ssync.player.GamesCatalog
import net.ssync.player.GamesResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerGame
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

/** what's on screen over everything: a game being played, joined as co-op, or watched */
sealed interface GameRequest {
    data class Play(val game: PlayerGame, val resume: Boolean = true) : GameRequest
    data class Coop(val session: GameSession, val slot: Int) : GameRequest
    data class Watch(val session: GameSession) : GameRequest
    /** a paired PS5 or PC; [app] what to start on a PC (null: whatever it's on) */
    data class Remote(val host: net.ssync.player.RemoteHost, val app: net.ssync.player.RemoteApp? = null, val takeOver: Boolean = false) : GameRequest
}

/** the app's one game overlay, and whether this profile has Games at all */
object GameHost {
    var request by mutableStateOf<GameRequest?>(null)
    /** null until asked: the catalog answered (true), or Games is off / not set up (false) */
    var available by mutableStateOf<Boolean?>(null)
    var catalog by mutableStateOf<GamesCatalog?>(null)
    /** the server the catalog came from, for its art (it sends /api/games/art/... paths) */
    private var base = ""

    fun client(api: PlayerApiClient) = GamesApiClient(api.baseUrl, api.pinnedAuthenticatedClient).also { base = api.baseUrl.trimEnd('/') }

    /** a server path as a full url: the image loader doesn't resolve relative ones */
    fun art(url: String?): String? = when {
        url.isNullOrBlank() -> null
        url.startsWith("http") -> url
        else -> base + (if (url.startsWith("/")) url else "/$url")
    }

    /** another profile on this device: nothing of the last one's games stays */
    fun forget() {
        catalog = null
        available = null
        request = null
        TvGamesKept.forget()
        RemoteHosts.last = net.ssync.player.RemoteHostList()
        RemoteHosts.states = emptyMap()
    }

    /** until the server says whether this profile has Games: one call lost at start-up hid them until a restart */
    suspend fun findOut(api: PlayerApiClient) {
        var wait = 5_000L
        while (refresh(api) == null && available == null) {
            delay(wait)
            wait = (wait * 2).coerceAtMost(120_000L)
        }
    }

    /** fetch the catalog: it says whether this profile has Games, and fills the pages */
    suspend fun refresh(api: PlayerApiClient): GamesCatalog? {
        return when (val r = client(api).catalog()) {
            is GamesResult.Ok -> r.data.also { catalog = it; available = true }
            is GamesResult.Failed -> {
                // 403: Games is off for this profile; 409: the server hasn't set Games up
                if (r.code == 403 || r.code == 409 || r.code == 404) available = false
                null
            }
            GamesResult.Revoked -> null
        }
    }
}

/**
 * for the calls that must outlive the screen making them: leaving a game
 * (end, park, leave co-op) and leaving a watch. a composable's scope is
 * cancelled as the overlay closes, before such a call ever went out
 */
internal val outliving = kotlinx.coroutines.CoroutineScope(
    kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
)

/** live games are asked for while the server has games on */
internal fun gamesPollOn(): Boolean =
    net.ssync.player.ServerSides.pollsGames(net.ssync.app.player.ServerSidesHub.off.value)

internal fun playedText(seconds: Long): String? = when {
    seconds < 60 -> null
    seconds < 3600 -> "${seconds / 60} min played"
    else -> "${seconds / 3600} h ${(seconds % 3600) / 60} min played"
}

// ── the Games page ─────────────────────────────────────────────────────
@Composable
fun GamesHomeScreen(
    api: PlayerApiClient,
    coordinator: net.ssync.app.player.PlaybackCoordinator,
    onOpenSystem: (String) -> Unit,
    onOpenGame: (PlayerGame) -> Unit,
) {
    val isTv = LocalIsTv.current
    var catalog by remember { mutableStateOf(GameHost.catalog) }
    var error by remember { mutableStateOf<String?>(null) }
    val games = remember { GameHost.client(api) }
    var live by remember { mutableStateOf<List<GameSession>>(emptyList()) }
    // under a running game the page asks for nothing, and it's fresh when you're back
    val covered = GameHost.request != null
    LaunchedEffect(covered) {
        if (covered) return@LaunchedEffect
        val c = GameHost.refresh(api)
        if (c != null) catalog = c else if (catalog == null) error = "Couldn't load your games."
        // games turned off for the server: no more asking (soulsync #2783)
        while (gamesPollOn()) {
            (games.liveSessions() as? GamesResult.Ok)?.let { live = it.data }
            delay(15_000)
        }
    }
    val cat = catalog
    if (cat == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (error != null) Text(error!!, color = SoulSyncColors.TextSecondary) else CircularProgressIndicator(color = SoulSyncColors.Accent)
        }
        return
    }
    if (isTv) {
        TvGamesHome(games, cat, live, coordinator, onOpenGame, onOpenSystem)
        return
    }
    val byId = cat.games.associateBy { it.id }
    val continueGames = cat.continuePlaying.mapNotNull { byId[it.gameId] }
    val favorites = cat.favorites.mapNotNull { byId[it] }
    val pad = 16.dp
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 16.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Row(Modifier.padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically) {
                Text("Games", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.weight(1f))
                if (cat.games.isNotEmpty()) {
                    // a game not played yet (else the least played), picked fresh each time
                    PillButton("Surprise me") {
                        val pool = cat.games.filter { it.playSeconds == 0L }.ifEmpty { cat.games.sortedBy { it.playSeconds }.take(12) }
                        onOpenGame(pool.random())
                    }
                }
            }
        }
        item(key = "remote-play") { RemotePlayRow(games, pad) }
        if (cat.games.isEmpty()) {
            item {
                Text(
                    "No games in your library yet. Add some from SoulSync's Games side on the web.",
                    color = SoulSyncColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = pad),
                )
            }
        }
        if (continueGames.isNotEmpty()) item { GameRow("Continue playing", continueGames, pad, wide = true, onOpenGame) }
        if (live.isNotEmpty()) item { LiveRow(live, pad) }
        if (favorites.isNotEmpty()) item { GameRow("Favorites", favorites, pad, wide = false, onOpenGame) }
        for (sys in cat.systems) {
            val list = cat.games.filter { it.system == sys.code }
            if (list.isNotEmpty()) item(key = "sys-${sys.code}") { GameRow(sys.name, list, pad, wide = false, onOpenGame) }
        }
    }
}

@Composable
private fun RowTitle(text: String, pad: androidx.compose.ui.unit.Dp) {
    Text(
        text,
        color = Color.White,
        fontSize = if (LocalIsTv.current) 20.sp else 17.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = pad, bottom = 10.dp),
    )
}

@Composable
private fun GameRow(title: String, games: List<PlayerGame>, pad: androidx.compose.ui.unit.Dp, wide: Boolean, onOpen: (PlayerGame) -> Unit) {
    Column {
        RowTitle(title, pad)
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(games, key = { "$title-${it.id}" }) { g ->
                GameCard(
                    title = net.ssync.player.GameNames.shown(g.name),
                    subtitle = if (wide) listOfNotNull(g.systemName, if (g.hasInstantResume) "Instant Resume" else null).joinToString(" · ") else g.systemName,
                    art = GameHost.art(if (wide) g.backdropUrl ?: g.boxartUrl else g.boxartUrl),
                    wide = wide,
                    onClick = { onOpen(g) },
                )
            }
        }
    }
}

@Composable
private fun LiveRow(live: List<GameSession>, pad: androidx.compose.ui.unit.Dp) {
    Column {
        RowTitle("Live now", pad)
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(live, key = { it.id }) { s ->
                GameCard(
                    title = net.ssync.player.GameNames.shown(s.gameName),
                    subtitle = "Watch live · ${s.viewerCount} watching",
                    art = GameHost.art(s.boxartUrl),
                    wide = true,
                    live = true,
                    onClick = { GameHost.request = GameRequest.Watch(s) },
                )
            }
        }
    }
}

@Composable
fun GameCard(title: String, subtitle: String?, art: String?, wide: Boolean, live: Boolean = false, onClick: () -> Unit) {
    val isTv = LocalIsTv.current
    var focused by remember { mutableStateOf(false) }
    val w = if (wide) (if (isTv) 300.dp else 240.dp) else (if (isTv) 150.dp else 118.dp)
    Column(
        modifier = Modifier
            .width(w)
            .scale(if (focused) 1.06f else 1f)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (wide) 16f / 9f else 3f / 4f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF16181F))
                .border(if (focused) 3.dp else 1.dp, if (focused) Color.White else SoulSyncColors.Line, RoundedCornerShape(12.dp)),
        ) {
            if (art != null) {
                AsyncImage(
                    model = art,
                    imageLoader = LocalSoulSyncImageLoader.current,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(title.take(1), color = SoulSyncColors.TextSecondary, fontSize = 32.sp, modifier = Modifier.align(Alignment.Center))
            }
            if (live) {
                Text(
                    "● LIVE",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFFE5484D))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        if (!subtitle.isNullOrBlank()) Text(subtitle, color = SoulSyncColors.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun PillButton(label: String, primary: Boolean = false, focusRequester: FocusRequester? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val fill = when {
        focused -> Color.White
        primary -> SoulSyncColors.Accent
        else -> Color.White.copy(alpha = 0.10f)
    }
    Text(
        label,
        color = if (focused) Color(0xFF0B0D14) else Color.White,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(CircleShape)
            .background(fill)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
    )
}

// ── a game's page ──────────────────────────────────────────────────────
/** one console's games, all of them */
@Composable
fun GameSystemScreen(api: PlayerApiClient, code: String, coordinator: net.ssync.app.player.PlaybackCoordinator, onOpenGame: (PlayerGame) -> Unit) {
    var catalog by remember { mutableStateOf(GameHost.catalog) }
    var asked by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(again) {
        if (catalog == null) catalog = GameHost.refresh(api)
        asked = true
    }
    val cat = catalog
    if (cat == null) return GamesNotHere(asked, "Couldn't load these games.") { asked = false; again++ }
    TvGameSystem(cat, code, coordinator, onOpenGame)
}

/** a page without its games: they're still coming, or [why] they didn't */
@Composable
private fun GamesNotHere(asked: Boolean, why: String, onAgain: (() -> Unit)?) {
    val retry = remember { FocusRequester() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (!asked) CircularProgressIndicator(color = SoulSyncColors.Accent)
        else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(why, color = SoulSyncColors.TextSecondary)
            if (onAgain != null) {
                PillButton("Try again", focusRequester = retry, onClick = onAgain)
                LaunchedEffect(Unit) { runCatching { retry.requestFocus() } }
            }
        }
    }
}

@Composable
fun GameDetailScreen(
    api: PlayerApiClient,
    gameId: Int,
    coordinator: net.ssync.app.player.PlaybackCoordinator,
    onOpenGame: (PlayerGame) -> Unit,
) {
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    var catalog by remember { mutableStateOf(GameHost.catalog) }
    // asked again after a game: it says Resume now, and how long you've played
    val covered = GameHost.request != null
    var asked by remember(gameId) { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(gameId, covered, again) {
        if (covered) return@LaunchedEffect
        GameHost.refresh(api)?.let { catalog = it }
        asked = true
    }
    val game = catalog?.games?.firstOrNull { it.id == gameId }
    if (game == null) {
        return if (catalog == null) GamesNotHere(asked, "Couldn't load this game.") { asked = false; again++ }
        else GamesNotHere(asked, "This game isn't in your library any more.", null)
    }
    var favorite by remember(game.id) { mutableStateOf(game.favorite) }
    val flipFavorite = {
        val next = !favorite
        favorite = next
        scope.launch { GameHost.client(api).setFavorite(game.id, next) }
        Unit
    }
    if (isTv) {
        TvGamePage(game, catalog!!, favorite, flipFavorite, controllerHint(true), coordinator, onOpenGame)
        return
    }
    Box(Modifier.fillMaxSize()) {
        val back = GameHost.art(game.backdropUrl ?: game.boxartUrl)
        if (back != null) {
            AsyncImage(
                model = back,
                imageLoader = LocalSoulSyncImageLoader.current,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                alpha = 0.35f,
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xF20B0D14), Color(0x990B0D14), Color.Transparent))))
        LazyColumn(contentPadding = PaddingValues(20.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    if (game.boxartUrl != null) {
                        AsyncImage(
                            model = GameHost.art(game.boxartUrl),
                            imageLoader = LocalSoulSyncImageLoader.current,
                            contentDescription = game.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.width(120.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(12.dp)),
                        )
                    }
                    Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(game.systemName, color = SoulSyncColors.AccentLight, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(net.ssync.player.GameNames.shown(game.name), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        val meta = listOfNotNull(
                            game.year?.toString(),
                            game.developer,
                            game.maxPlayers?.takeIf { it > 1 }?.let { "1-$it players" },
                            if (game.discCount > 1) "${game.discCount} discs" else null,
                            playedText(game.playSeconds),
                        )
                        if (meta.isNotEmpty()) Text(meta.joinToString(" · "), color = SoulSyncColors.TextSecondary, fontSize = 14.sp)
                        if (game.genres.isNotEmpty()) Text(game.genres.take(4).joinToString(" · "), color = SoulSyncColors.TextSoft, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
                            PillButton(if (game.hasInstantResume) "Resume" else "Play", primary = true) {
                                GameHost.request = GameRequest.Play(game, resume = true)
                            }
                            if (game.hasInstantResume) {
                                PillButton("Start fresh") { GameHost.request = GameRequest.Play(game, resume = false) }
                            }
                            PillButton(if (favorite) "★ Favorite" else "☆ Favorite") {
                                flipFavorite()
                            }
                        }
                        if (!game.summary.isNullOrBlank()) {
                            Text(game.summary!!, color = SoulSyncColors.TextSoft, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 14.dp))
                        }
                        Text(
                            controllerHint(false),
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

/** waking a PS5 takes half a minute: backing out meanwhile still ends the stream it was starting */
private suspend fun startRemote(games: GamesApiClient, request: GameRequest.Remote, passcode: String?, wants: RemoteWants): GamesResult<net.ssync.player.RemoteSession> {
    val ask = outliving.async { games.remoteStart(request.host.id, request.app, passcode, request.takeOver, wants.fps, wants.ask()) }
    try {
        return ask.await()
    } catch (e: kotlinx.coroutines.CancellationException) {
        outliving.launch { (ask.await() as? GamesResult.Ok)?.let { games.remoteEnd(it.data.id) } }
        throw e
    }
}

private fun controllerHint(isTv: Boolean): String {
    val pads = GameInput.connectedControllers()
    return when {
        pads.isNotEmpty() -> "Controller: ${pads.first().name}"
        isTv -> "Pair a Bluetooth controller or plug one in to play. The remote can open the menu (Back)."
        else -> "No controller? The on-screen controls appear when you play. A Bluetooth or USB controller works too."
    }
}

// ── playing ─────────────────────────────────────────────────────────────
/**
 * A game, full screen: the stream, the controller (or the touch pad on a
 * phone with none), and the in-game menu on Back. Leaving puts the game away,
 * Quit ends it: the server keeps its Instant Resume either way.
 */
@Composable
fun GamePlayOverlay(api: PlayerApiClient, request: GameRequest, onExit: () -> Unit) {
    val context = LocalContext.current
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val games = remember { GameHost.client(api) }
    val input = remember { GameInput(GameInputHook.lastPad) }
    var session by remember { mutableStateOf<GameSession?>((request as? GameRequest.Coop)?.session) }
    var startError by remember { mutableStateOf<String?>(null) }
    val serverAway = remember { mutableStateOf(false) }
    var stream by remember { mutableStateOf<GameStream?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    // the game stopped and says why: the controller is the buttons', and Back leaves
    var stoppedShown by remember { mutableStateOf(false) }
    val leaveStopped = remember { mutableStateOf<(() -> Unit)?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var savedState by remember(session?.id) { mutableStateOf<Int?>(null) }
    var hasPad by remember { mutableStateOf(GameInput.connectedControllers().isNotEmpty()) }
    var touchOn by remember { mutableStateOf(!isTv && !hasPad) }
    val slot = (request as? GameRequest.Coop)?.slot ?: 1
    val title = when (request) {
        is GameRequest.Play -> request.game.name
        is GameRequest.Coop -> request.session.gameName
        is GameRequest.Watch -> request.session.gameName
        is GameRequest.Remote -> request.app?.title?.takeIf { it.isNotBlank() } ?: request.host.name
    }
    val system = when (request) {
        is GameRequest.Play -> request.game.system
        is GameRequest.Coop -> request.session.systemCode
        is GameRequest.Watch -> request.session.systemCode
        is GameRequest.Remote -> if (request.host.isPlayStation) request.host.model.lowercase().ifBlank { "ps5" } else "pc"
    }
    val remoteHost = (request as? GameRequest.Remote)?.host
    // the PC's or console's own session: how its sound is packed, and whether it can be put to rest
    var remoteNow by remember { mutableStateOf<net.ssync.player.RemoteSession?>(null) }
    // a PC takes a mouse and a keyboard too. its desktop is no use without one
    val pc = remember { if (remoteHost != null && !remoteHost.isPlayStation) PcControls(input, scope) else null }
    // some emulated games can be typed in: the menu offers the keyboard once the host says this one can
    val typing = remember { pc ?: if (remoteHost == null && request !is GameRequest.Watch) PcControls(input, scope, mouse = false) else null }
    // more controllers here are more players, unless asked to share one
    val playback = remember { context.getSharedPreferences("game_stream", 0) }
    val wants = remember { remoteHost?.let { RemoteWants(context, it, playback, input) } }
    var padsApart by remember { mutableStateOf(playback.getBoolean("pads_apart", true)) }
    val others = remember { OtherPlayers(games, request, input, GameStream.clientKind(isTv), scope) { notice = it } }
    LaunchedEffect(padsApart) { others.set(padsApart) }
    LaunchedEffect(session) { session?.let(others::sees) }
    val away = remember { GameAway(games) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Back on the passcode screen leaves, it doesn't open the menu over it
    val cancelPasscode = remember { mutableStateOf({}) }
    // the PS5 user's passcode: asked for (its last try wrong or not), then sent with the next start
    var passcodeWrong by remember { mutableStateOf<Boolean?>(null) }
    var passcode by remember { mutableStateOf<String?>(null) }
    var startTry by remember { mutableIntStateOf(0) }

    // the touch pad's size and see-through, and whether a game turns with the phone (this device's prefs)
    remember { net.ssync.app.player.PlayerDevicePrefs.init(context) }
    val prefs by net.ssync.app.player.PlayerDevicePrefs.state.collectAsState()
    val fold by rememberFold(context as? Activity)
    // every phone turns with you unless asked to stay sideways: the pad lays
    // out for whichever way up it is, and a fold can sit half open either way
    val turnFree = prefs.gameRotation != "landscape"

    // the screen: awake, no system bars, turning with the phone unless kept sideways (see turnFree)
    DisposableEffect(Unit) {
        val activity = context as? Activity
        val window = activity?.window
        val oldOrientation = activity?.requestedOrientation
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val insets = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        insets?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets?.hide(WindowInsetsCompat.Type.systemBars())
        // most controllers have no touchpad to press, and few PS5 games ask for Create: the menu has that
        if (remoteHost?.isPlayStation == true) input.selectSends = GameInput.PAD_TOUCHPAD
        GameInputHook.active = input
        GameInputHook.pc = typing
        // Back closes the keyboard first
        GameInputHook.onMenu = {
            val out = leaveStopped.value
            if (out != null && !menuOpen) out() else if (passcodeWrong != null) cancelPasscode.value() else if (typing?.keyboardOpen == true && !menuOpen) typing.setKeyboard(false) else menuOpen = !menuOpen
        }
        GameInputHook.onStart = { menuOpen = false }
        onDispose {
            GameInputHook.active = null
            GameInputHook.onMenu = null
            GameInputHook.onStart = null
            GameInputHook.pc = null
            typing?.close()
            releaseMouse(window)
            insets?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (!isTv && oldOrientation != null) activity.requestedOrientation = oldOrientation
        }
    }

    LaunchedEffect(turnFree) {
        if (!isTv) {
            (context as? Activity)?.requestedOrientation =
                if (turnFree) ActivityInfo.SCREEN_ORIENTATION_FULL_USER else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    // a controller plugged in or out mid-game: the touch pad follows it
    LaunchedEffect(Unit) {
        while (true) {
            val here = GameInput.connectedControllers()
            val connected = here.isNotEmpty()
            input.likely = here.firstOrNull()?.id
            others.gone(input.dropGone())
            // gone, not just quiet: no device and nothing from it for 5 s (a pad
            // the system doesn't list as a controller still counts while it talks)
            if (!connected && input.padSeen &&
                android.os.SystemClock.uptimeMillis() - input.padAt > 5_000
            ) input.padGone()
            val now = connected || input.padSeen
            if (now != hasPad) {
                hasPad = now
                if (!isTv) touchOn = !now
            }
            delay(1500)
        }
    }

    // a PS5: what this device can't give it, said once at the start
    LaunchedEffect(remoteHost) {
        if (remoteHost?.isPlayStation != true) return@LaunchedEffect
        val usb = DualSenseUsb.attach(context) || DualSenseUsb.plugged(context) != null
        val sony = GameInput.connectedControllers().any { it.vendorId == 0x054c }
        val fast = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { GameAudio.fastPath() }
        android.util.Log.i("GameAudio", "fast sound path ${fast}, 44.1 kHz ${GameAudio.fastPath(44100)}")
        delay(12_000) // after the console's picture is up
        notice = when {
            fast == false -> "Sound may lag the picture: this device won't give games its fast sound path. On a Shield, turn off Dolby audio processing in its sound settings."
            sony && !usb -> "Plug the DualSense in with a USB cable for rumble, adaptive triggers, motion and its touchpad."
            else -> notice
        }
    }
    // a DualSense on a cable, or plugged in mid-game: open it (and the system asks once, where a game has a use for it)
    LaunchedEffect(remoteHost) {
        if (request is GameRequest.Watch) return@LaunchedEffect
        val ask = remoteHost != null || system in DualSenseUsb.RUMBLES
        DualSenseUsb.attach(context, ask) // before the start: a PC hears then what the controller can do
        while (true) {
            delay(2000)
            if (DualSenseUsb.ready) {
                // the cable is out: it plays on over Bluetooth, and its rumble goes that way too
                if (DualSenseUsb.plugged(context) == null) DualSenseUsb.close()
            } else if (DualSenseUsb.attach(context, ask)) {
                notice = if (remoteHost?.isPlayStation == true) "DualSense on the cable: rumble, adaptive triggers, motion and touchpad on" else "DualSense on the cable: rumble on"
            }
        }
    }
    DisposableEffect(Unit) { onDispose { DualSenseUsb.close() } }

    // the session: start (or Instant Resume) the game, or the co-op slot we joined
    LaunchedEffect(request, startTry) {
        if (request is GameRequest.Remote && wants != null) {
            when (val r = startRemote(games, request, passcode, wants)) {
                is GamesResult.Ok -> when {
                    r.data.passcodeWrong != null -> {
                        outliving.launch { games.remoteEnd(r.data.id) }
                        passcodeWrong = r.data.passcodeWrong
                    }
                    r.data.refusal != null -> startError = r.data.refusal
                    else -> {
                        DirectVideo.rate = r.data.fps
                        remoteNow = r.data
                        wants.padKinds = r.data.padKinds
                        if (r.data.eased) {
                            wants.eased(r.data.height)
                            notice = RemoteWords.stillEased(r.data.height)
                        }
                        session = GameSession(id = r.data.id, gameName = title, systemCode = system)
                    }
                }
                is GamesResult.Failed -> startError = r.message
                GamesResult.Revoked -> startError = "This device was signed out."
            }
        }
        if (request is GameRequest.Play) {
            // a try after the first goes on from where it was, whatever was asked for then
            when (val r = startGame(games, request.game.id, GameStream.clientKind(isTv), request.resume || startTry > 0, again = startTry > 0) { serverAway.value = it }) {
                is GamesResult.Ok -> {
                    session = r.data.session
                    r.data.toast?.let { notice = it }
                    // you left while it started: it waits, as it would have
                    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) away.leave(r.data.session.id)
                }
                is GamesResult.Failed -> startError = r.message
                GamesResult.Revoked -> startError = "This device was signed out."
            }
        }
    }

    // the picture's own shape (4:3 for most consoles). in Compose the view is
    // given the whole screen, so the renderer's aspect fit can't size it: the
    // frame was scaled to 16:9 and its edges fell off the screen
    var frameAspect by remember { mutableStateOf(0f) }
    // the stream that's starting has shown nothing yet: what's up is the last picture of the one before
    var noPicture by remember { mutableStateOf(true) }
    val mainHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    var hardwareScale by remember { mutableStateOf(!isTv || playback.getBoolean("tv_scaler", false)) }
    var shortAudio by remember { mutableStateOf(isTv && playback.getBoolean("tv_short_audio", true)) }
    var overlay by remember { mutableStateOf(playback.getBoolean("overlay", false)) }
    var syncPlayback by remember { mutableStateOf(playback.getBoolean("sync_playback", false)) }
    val renderer = remember {
        SurfaceViewRenderer(context).apply {
            init(GameStream.eglBase.eglBaseContext, object : RendererCommon.RendererEvents {
                override fun onFirstFrameRendered() {}
                override fun onFrameResolutionChanged(width: Int, height: Int, rotation: Int) {
                    val turned = rotation % 180 != 0
                    val w = if (turned) height else width
                    val h = if (turned) width else height
                    if (w > 0 && h > 0) mainHandler.post { frameAspect = w.toFloat() / h }
                }
            })
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        }
    }
    val startOver = {
        // the old session goes first: a console takes one at a time
        val old = session?.id
        scope.launch {
            session = null
            noPicture = true
            startError = null
            if (old != null && request is GameRequest.Remote) outliving.async { games.remoteEnd(old) }.await()
            startTry++
        }
        Unit
    }
    // a console's stream, and any game on a TV, draws straight onto a surface of
    // its own (DirectVideo): through WebRTC's copy a Shield shows pictures half drawn.
    // a chip that won't have it gets WebRTC's way after all
    remember { DirectVideo.rate = 60 }
    var straight by remember { mutableStateOf(remoteHost != null || isTv) }
    // HDR drawn WebRTC's way is gray and dull: it starts again without it first
    val drawFailed = rememberUpdatedState<() -> Unit> { if (wants?.withoutHdr() == true) startOver() else { straight = false } }
    var surfaceUp by remember { mutableStateOf(false) }
    val directView = remember(straight) {
        if (!straight) null else android.view.SurfaceView(context).apply {
            holder.addCallback(object : android.view.SurfaceHolder.Callback {
                override fun surfaceCreated(h: android.view.SurfaceHolder) {
                    DirectVideo.surface = h.surface
                    surfaceUp = true
                }
                override fun surfaceChanged(h: android.view.SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                override fun surfaceDestroyed(h: android.view.SurfaceHolder) {
                    DirectVideo.surface = null
                    surfaceUp = false
                }
            })
        }
    }
    DisposableEffect(straight) {
        DirectVideo.size = null
        DirectVideo.hdr = false
        if (straight) {
            DirectVideo.onSize = { w, h ->
                mainHandler.post {
                    frameAspect = w.toFloat() / h
                    noPicture = false
                }
            }
            DirectVideo.onFail = { mainHandler.post { drawFailed.value() } }
        }
        onDispose {
            DirectVideo.onSize = null
            DirectVideo.onFail = null
            DirectVideo.surface = null
            DirectVideo.size = null
        }
    }
    LaunchedEffect(hardwareScale) {
        renderer.setEnableHardwareScaler(hardwareScale)
        renderer.requestLayout()
    }
    val sess = session
    // the stream follows the app: stopped in the background, back on return, and
    // the game waits meanwhile. it's all done here: nothing is drawn while the
    // app is away, so a state it changes is only read when it's back
    var foreground by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var visit by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        fun back() {
            val id = session?.id
            if (id == null || request !is GameRequest.Play) {
                visit++
                foreground = true
                return
            }
            scope.launch {
                val goesOn = away.back(id)
                // gone again meanwhile: the next return asks afresh
                if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
                if (!goesOn) {
                    session = null
                    startError = null
                    startTry++
                }
                visit++
                foreground = true
            }
        }
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_START && !foreground) back()
            if (e == Lifecycle.Event.ON_STOP) {
                foreground = false
                // a stream that ended isn't ours to pause: the game may be on another screen
                val playing = stream?.state?.value.let { it !is StreamState.Failed && it !is StreamState.Unavailable }
                stream?.close()
                val id = session?.id
                if (id != null && playing && request is GameRequest.Play) away.leave(id)
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    DisposableEffect(sess?.id, foreground, visit, surfaceUp, straight) {
        if (sess == null || !foreground || (straight && !surfaceUp)) return@DisposableEffect onDispose { }
        val s = GameStream(context, games, sess.id, input, scope, shortAudio, syncPlayback, remoteNow?.sound).also {
            it.pc = pc != null
            it.slot = slot
            it.epoch = sess.handoffEpoch
            it.onAnswer = others::answered
            typing?.log = it.presses
            it.onEased = { was, now -> scope.launch { wants?.eased(now); notice = RemoteWords.eased(was, now) } }
            // a PS5's stream says it at the start, with all the cable brings there
            if (remoteHost?.isPlayStation != true) it.onStill = { pad ->
                it.onStill = null
                if (DualSenseUsb.isOne(pad) && DualSenseUsb.plugged(context) == null && !playback.getBoolean("cable_told", false)) {
                    playback.edit().putBoolean("cable_told", true).apply()
                    scope.launch { notice = "This game rumbles. Plug the DualSense in with a USB cable to feel it." }
                }
            }
            it.start(if (straight) org.webrtc.VideoSink { } else renderer)
        }
        stream = s
        typing?.send = s::message
        onDispose {
            typing?.letGo()
            typing?.send = null
            s.close()
            input.clear()
            if (stream === s) stream = null
        }
    }
    DisposableEffect(Unit) { onDispose { runCatching { renderer.release() } } }

    fun leave(quit: Boolean, rest: Boolean = false) {
        val id = session?.id
        outliving.launch {
            if (id != null) {
                when {
                    request is GameRequest.Remote -> games.remoteEnd(id, quitApp = quit, rest = rest)
                    request is GameRequest.Coop -> games.coopLeave(id, slot)
                    quit -> games.end(id)
                    else -> games.park(id)
                }
            }
        }
        onExit()
    }

    cancelPasscode.value = { leave(quit = false) }

    // Customize controls (PadEditor.kt) over the game; padVersion moves when a layout is saved
    var editingPad by remember { mutableStateOf(false) }
    var padVersion by remember { mutableIntStateOf(0) }
    // the menu has the controller while it's open, and nothing stays held in the game
    LaunchedEffect(menuOpen, editingPad, passcodeWrong, stoppedShown) {
        GameInputHook.menuOpen = menuOpen || passcodeWrong != null || stoppedShown
        if (menuOpen || editingPad || stoppedShown) input.clear()
        typing?.paused = menuOpen || stoppedShown
    }
    // another picture or other speakers were picked in the menu: with them from here on
    LaunchedEffect(menuOpen, session?.id) { if (!menuOpen && session != null && wants?.changed == true) startOver() }
    if (pc != null) PcSession(pc, menuOpen, isTv, hasPad, startWithMouse = (request as? GameRequest.Remote)?.app?.title.equals("Desktop", ignoreCase = true)) { notice = it }
    DisposableEffect(Unit) { onDispose { GameInputHook.menuOpen = false } }
    // a phone's back gesture isn't a key: it opens and closes the menu too
    androidx.activity.compose.BackHandler {
        val out = leaveStopped.value
        if (out != null && !menuOpen) out() else if (passcodeWrong != null) leave(quit = false) else if (editingPad) editingPad = false else if (typing?.keyboardOpen == true && !menuOpen) typing.setKeyboard(false) else menuOpen = !menuOpen
    }

    val state = stream?.state?.collectAsState()?.value ?: StreamState.Connecting
    val stats = stream?.stats?.collectAsState()?.value
    // a controller's Back is the game's Select, where it has one. it opened the menu for long, so say how it does now
    val hasSelect = request !is GameRequest.Watch && (remoteHost != null || fullPadLayout(system).select != null)
    LaunchedEffect(state) { input.hasSelect = hasSelect && state == StreamState.Live }
    DisposableEffect(Unit) {
        input.onSelect = { pad ->
            input.onSelect = null
            val told = playback.getInt("select_told", 0)
            if (!input.heldForMenu && told < 10) {
                playback.edit().putInt("select_told", told + 1).apply()
                notice = "Hold ${GameInput.selectName(android.view.InputDevice.getDevice(pad))} for the menu."
            }
        }
        onDispose { input.onSelect = null }
    }
    val typesInGame = stats?.host?.keyboard
    LaunchedEffect(typesInGame) { if (pc == null && typesInGame != null) typing?.listening = typesInGame }
    // a PS5 (and a PC's stream of one) runs at the TV's 59.94, not 60: a frame would be shown twice every 17 s
    val rate = if (remoteHost?.isPlayStation == true) 59.94f else if (remoteHost != null) DirectVideo.rate.toFloat() else StreamReport.displayRate(stats?.host?.targetFps)
    if (android.os.Build.VERSION.SDK_INT >= 30 && rate != null && foreground) {
        GameDisplayRate(directView ?: renderer, rate)
    }

    // where the picture, the pad and the menu go in the window this phone has now:
    // portrait, landscape, a fold's cover or inner screen, half open (PadPlan.kt).
    // it follows a turn or a fold live; the stream carries on underneath
    val view = LocalView.current
    val density = LocalDensity.current.density
    var frame by remember { mutableStateOf(PadFrame()) }
    val consoleName = (request as? GameRequest.Play)?.game?.systemName ?: system.uppercase()
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(if (isTv) Modifier else Modifier.onGloballyPositioned { frame = PadFrame.of(it, view) }),
    ) {
        val space = padSpace(maxWidth.value, maxHeight.value, frame, fold, density, frameAspect, PadSizes.SCALES[prefs.touchPadSize] ?: 1f)
        val setup = if (isTv) null else rememberPadSetup(space, system, touchOn, padVersion)
        val plan = setup?.plan
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // the largest box of the picture's shape that fits: bars, never a crop
            key(straight) { AndroidView(
                factory = { directView ?: renderer },
                modifier = (if (pc == null) Modifier else Modifier.onGloballyPositioned { pc.sees(it) }).then(when {
                    plan != null -> Modifier.align(Alignment.TopStart).placedAt(plan.video)
                    frameAspect > 0f -> Modifier.aspectRatio(frameAspect)
                    else -> Modifier.fillMaxSize()
                }),
            ) }
        }

        // in mouse mode a phone's screen is the trackpad, under everything else it shows
        val trackpad = pc != null && !isTv && pc.mouseMode && !menuOpen && !editingPad
        if (trackpad) pc?.let { PcTrackpad(it) }
        if (plan != null && touchOn && !trackpad && typing?.keyboardOpen != true && state == StreamState.Live && !menuOpen && !editingPad) {
            TouchPad(plan, input, feel = prefs.padFeel(), turbo = setup.custom.turbo)
        }
        if (setup != null && editingPad && !menuOpen) {
            PadEditorLayer(setup, consoleName, prefs, onSaved = { padVersion++ }, onDone = { editingPad = false })
        }
        if (plan != null && !menuOpen && !editingPad) {
            // the phone's way to the menu (a controller has Back / Home)
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .placedAt(plan.menu)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable { menuOpen = true },
                contentAlignment = Alignment.Center,
            ) { MenuButtonFace(plan.home) }
        }

        val status = stoppedWords(startError, state)
        // a console's stream is up before its first picture is: say so, not a black screen
        val waiting = straight && noPicture
        if ((state != StreamState.Live || waiting) && !menuOpen && passcodeWrong == null) {
            // over the picture's space (above the hinge, half open), else the middle
            val statusAt = plan?.let { Modifier.align(Alignment.TopStart).placedAt(it.videoArea) } ?: Modifier.fillMaxSize()
            // the last picture stays up under it, dimmed so the words read
            val dim = if (frameAspect > 0f) Modifier.background(Color.Black.copy(alpha = 0.66f)) else Modifier
            Box(statusAt.then(dim), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(14.dp))
                    if (status == null) {
                        CircularProgressIndicator(color = SoulSyncColors.Accent)
                        Spacer(Modifier.height(10.dp))
                        when {
                            state == StreamState.Reconnecting -> Text("The connection dropped. Reconnecting…", color = SoulSyncColors.TextSecondary)
                            session != null -> Text("Connecting…", color = SoulSyncColors.TextSecondary)
                            remoteHost != null -> RemoteStartingWords(games, remoteHost)
                            else -> StartingWords(serverAway.value)
                        }
                    } else {
                        GameStopped(
                            words = status,
                            onShown = { shown ->
                                stoppedShown = shown
                                leaveStopped.value = if (shown) ({ leave(quit = false) }) else null
                            },
                            onRetry = if (request is GameRequest.Coop) null else startOver,
                            onBack = { leave(quit = false) },
                        )
                    }
                }
            }
        }
        if (overlay && stats != null && state == StreamState.Live && !menuOpen) {
            PerformanceOverlay(stats, Modifier.align(Alignment.TopEnd).padding(12.dp))
        }
        if (state == StreamState.Live && isTv && !hasPad && !menuOpen && pc == null && typing?.keyboardOpen != true) {
            Text(
                "Pair a controller to play: Settings, Remotes & accessories. Back opens the menu.",
                color = Color.White,
                fontSize = 14.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(12.dp),
            )
        }
        notice?.let { n ->
            LaunchedEffect(n) { delay(if (n.length > 60) 9000 else 3500); notice = null }
            Text(
                n,
                color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 60.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }

        passcodeWrong?.let { wrong ->
            RemotePasscode(
                model = remoteHost?.model?.ifBlank { null } ?: "PS5",
                wrong = wrong,
                onPlay = { passcode = it; passcodeWrong = null; startTry++ },
                onCancel = { leave(quit = false) },
            )
        }

        if (typing != null) {
            AnimatedVisibility(
                typing.keyboardOpen && !menuOpen, enter = fadeIn(), exit = fadeOut(),
                modifier = Modifier.align(if (typing.keyboard.atTop) Alignment.TopCenter else Alignment.BottomCenter),
            ) { PcKeyboardPanel(typing, hasPad) }
        }

        // a phone's goes at once: fading, it still took the first touch meant for the game
        AnimatedVisibility(menuOpen, enter = fadeIn(), exit = if (isTv) fadeOut() else androidx.compose.animation.ExitTransition.None) {
            GameMenu(
                pc = pc,
                typing = typing?.takeIf { it.listening },
                remote = remoteHost?.let { h ->
                    RemoteMenu(
                        h.isPlayStation, h.model, wants?.settings().orEmpty(),
                        rest = if (remoteNow?.canRest == true) ({ leave(quit = false, rest = true) }) else null,
                        playStationPad = wants?.playStationPad == true,
                    ) { bit ->
                        menuOpen = false
                        // after the menu let the controller go: a press the console sees whole
                        scope.launch { delay(250); input.hold(bit, true); delay(120); input.hold(bit, false) }
                    }
                },
                title = net.ssync.player.GameNames.shown(title),
                where = remoteHost?.let { if (it.name == title) it.model.ifBlank { "PC" } else it.name } ?: consoleName,
                art = GameHost.art((request as? GameRequest.Play)?.game?.boxartUrl ?: session?.boxartUrl),
                stats = stats,
                isTv = isTv,
                overlay = overlay,
                syncPlayback = syncPlayback,
                toggleOverlay = {
                    overlay = !overlay
                    playback.edit().putBoolean("overlay", overlay).apply()
                },
                toggleSync = {
                    syncPlayback = !syncPlayback
                    playback.edit().putBoolean("sync_playback", syncPlayback).apply()
                },
                // the chip scales what it draws itself: there's nothing to pick
                hardwareScale = if (straight) null else hardwareScale,
                shortAudio = shortAudio,
                toggleScale = {
                    hardwareScale = !hardwareScale
                    playback.edit().putBoolean("tv_scaler", hardwareScale).apply()
                },
                toggleAudio = {
                    shortAudio = !shortAudio
                    playback.edit().putBoolean("tv_short_audio", shortAudio).apply()
                },
                padsApart = padsApart.takeIf { others.possible && GameInput.connectedControllers().size > 1 },
                togglePads = {
                    padsApart = !padsApart
                    playback.edit().putBoolean("pads_apart", padsApart).apply()
                },
                isCoop = request is GameRequest.Coop,
                discCount = session?.discCount ?: 0,
                discIndex = session?.activeDiscIndex ?: 0,
                touchOn = touchOn,
                pad = if (isTv) null else PadTuning(prefs.touchPadSize, prefs.touchPadOpacity, turnFree),
                onResume = { menuOpen = false },
                onSave = {
                    session?.id?.let { id ->
                        scope.launch {
                            val r = games.saveState(id)
                            if (r is GamesResult.Ok) savedState = r.data
                            notice = if (r is GamesResult.Ok) "Saved" else "Couldn't save"
                        }
                    }
                    menuOpen = false
                },
                onLoad = {
                    session?.id?.let { id -> scope.launch { notice = loadedWords(games.loadState(id, stateId = savedState)) } }
                    menuOpen = false
                },
                onNextDisc = {
                    val s = session
                    if (s != null && s.discCount > 1) {
                        val next = (s.activeDiscIndex + 1) % s.discCount
                        scope.launch {
                            if (games.swapDisc(s.id, next) is GamesResult.Ok) {
                                session = s.copy(activeDiscIndex = next)
                                notice = "Disc ${next + 1} in"
                            }
                        }
                    }
                    menuOpen = false
                },
                onToggleTouch = { touchOn = !touchOn; menuOpen = false },
                onCustomize = { editingPad = true; menuOpen = false },
                onTune = { t ->
                    net.ssync.app.player.PlayerDevicePrefs.update {
                        it.copy(
                            touchPadSize = t.size,
                            touchPadOpacity = t.opacity,
                            gameRotation = if (t.turnFree == turnFree) it.gameRotation else if (t.turnFree) "auto" else "landscape",
                        )
                    }
                },
                onLeave = { leave(quit = false) },
                onQuit = { leave(quit = true) },
            )
        }
    }
}

/** why there's no game on the screen any more, null while one is up or on its way */
internal fun stoppedWords(startError: String?, state: StreamState): String? =
    startError ?: (state as? StreamState.Unavailable)?.message ?: (state as? StreamState.Failed)?.message

/** most games are up in a second or two: what takes one longer is only said when it does */
@Composable
internal fun StartingWords(serverAway: Boolean) {
    var long by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(8000)
        long = true
    }
    Text("Starting the game…", color = SoulSyncColors.TextSecondary)
    if (long || serverAway) {
        Text(
            if (serverAway) "Waiting for SoulSync to come back…"
            else "Still on it. A zipped game is unpacked first, and a PS3 game's first start can take a few minutes.",
            color = SoulSyncColors.TextSecondary,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp).widthIn(max = 440.dp),
        )
    }
}

/**
 * The game stopped, or never started: why, and the buttons. The controller
 * leaves the game for them. Not in the first moment: whoever was mid-fight
 * is still pressing A, and would pick a button without having read a word.
 */
@Composable
internal fun GameStopped(words: String, onShown: (Boolean) -> Unit, onRetry: (() -> Unit)?, onBack: () -> Unit) {
    val first = remember { FocusRequester() }
    Text(words, color = SoulSyncColors.TextSoft, modifier = Modifier.widthIn(max = 520.dp))
    Spacer(Modifier.height(16.dp))
    Row(Modifier.keepsFocus(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (onRetry != null) PillButton("Try again", primary = true, focusRequester = first, onClick = onRetry)
        PillButton("Back", focusRequester = if (onRetry == null) first else null, onClick = onBack)
    }
    LaunchedEffect(Unit) {
        delay(700)
        onShown(true)
        runCatching { first.requestFocus() }
    }
    DisposableEffect(Unit) { onDispose { onShown(false) } }
}

@androidx.annotation.RequiresApi(30)
@Composable
private fun GameDisplayRate(renderer: android.view.SurfaceView, rate: Float) {
    DisposableEffect(renderer, rate) {
        val holder = renderer.holder
        fun hint(value: Float) {
            val surface = holder.surface
            if (surface.isValid) runCatching {
                surface.setFrameRate(value, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
            }
        }
        val callback = object : android.view.SurfaceHolder.Callback {
            override fun surfaceCreated(h: android.view.SurfaceHolder) = hint(rate)
            override fun surfaceChanged(h: android.view.SurfaceHolder, format: Int, w: Int, height: Int) = hint(rate)
            override fun surfaceDestroyed(h: android.view.SurfaceHolder) = Unit
        }
        holder.addCallback(callback)
        hint(rate)
        onDispose {
            holder.removeCallback(callback)
            hint(0f)
        }
    }
}

@Composable
private fun PerformanceOverlay(stats: StreamStats, modifier: Modifier) {
    val host = stats.host
    fun ms(n: Number?) = n?.let { "%.1f".format(it.toDouble()) } ?: "–"
    val text = listOfNotNull(
        listOfNotNull(
            stats.resolution, "HDR".takeIf { stats.hdr }, stats.codec, "${stats.fps} fps", host?.encoder,
            if (stats.channels > 2) "${stats.channels - 1}.1 sound" else null,
        ).joinToString("  "),
        "%.1f Mbps  %d ms RTT  %.1f%% loss".format(stats.bitrateKbps / 1000.0, stats.rttMs, stats.lossPct),
        host?.let { "Capture ${ms(it.captureMs)}  Encode ${ms(it.encodeMs)} ms" },
        "Decode ${ms(stats.decodeMs)} ms  Dropped ${stats.dropped ?: "–"}",
        "Buffers   Audio ${ms(stats.audioBufferMs)}  Video ${ms(stats.videoBufferMs)} ms",
        "Audio concealed ${ms(stats.concealedPct)}%  " + if (stats.synced) "A/V sync" else "Low latency",
        stats.inputMs?.let { "Input to renderer $it ms" },
    ).joinToString("\n")
    Text(text, color = Color.White, fontSize = 12.sp, lineHeight = 16.sp,
        modifier = modifier.background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(8.dp)).padding(10.dp))
}

@Composable
private fun GameMenu(
    pc: PcControls?,
    typing: PcControls?,
    remote: RemoteMenu?,
    title: String,
    where: String,
    art: String?,
    stats: StreamStats?,
    isTv: Boolean,
    overlay: Boolean,
    syncPlayback: Boolean,
    toggleOverlay: () -> Unit,
    toggleSync: () -> Unit,
    hardwareScale: Boolean?,
    shortAudio: Boolean,
    toggleScale: () -> Unit,
    toggleAudio: () -> Unit,
    /** each controller its own player, or all one; null: there's one, or the game takes one */
    padsApart: Boolean?,
    togglePads: () -> Unit,
    isCoop: Boolean,
    discCount: Int,
    discIndex: Int,
    touchOn: Boolean,
    pad: PadTuning?,
    onResume: () -> Unit,
    onSave: () -> Unit,
    onLoad: () -> Unit,
    onNextDisc: () -> Unit,
    onToggleTouch: () -> Unit,
    onCustomize: () -> Unit,
    onTune: (PadTuning) -> Unit,
    onLeave: () -> Unit,
    onQuit: () -> Unit,
) {
    if (isTv) {
        // a list each: the tv's menu is drawn from them (TvGameMenu.kt)
        val actions = listOfNotNull(
            HudAction("Resume", Icons.Default.PlayArrow, "Back to the game.", run = onResume),
            typing?.let {
                HudAction("Keyboard", Icons.Default.Keyboard, if (pc != null) "Type on the PC. It stays up until you press Back." else "Type in the game. It stays up until you press Back.") {
                    it.setKeyboard(true)
                    onResume()
                }
            },
            pc?.let {
                HudAction("Mouse", Icons.Default.Mouse, mouseHelp(GameInput.connectedControllers().isNotEmpty()), on = it.mouseMode) {
                    it.setMouse(!it.mouseMode)
                    onResume()
                }
            },
            remote?.let {
                if (it.playStation) HudAction("PS button", Icons.Default.Home, "Presses the PS button: the console's own menu.") { it.press(GameInput.PAD_HOME) }
                else if (it.playStationPad) HudAction("PS button", Icons.Default.Home, "Presses the PS button: Steam's overlay.") { it.press(GameInput.PAD_HOME) }
                else HudAction("Guide", Icons.Default.SportsEsports, "Presses the Guide button: Steam's overlay, or Xbox Game Bar.") { it.press(GameInput.PAD_HOME) }
            },
            remote?.takeIf { it.playStationPad }?.let {
                HudAction("Touchpad", Icons.Default.TouchApp, "Presses the touchpad. In many games that's the map.") { it.press(GameInput.PAD_TOUCHPAD) }
            },
            remote?.takeIf { it.playStation }?.let { HudAction("Create", Icons.Default.PhotoCamera, "Presses Create. If your controller has no touchpad, its Select presses that.") { it.press(GameInput.RETRO_SELECT) } },
            if (!isCoop && remote == null) HudAction("Save", Icons.Default.Save, "Saves this exact spot. It replaces your last save here.", run = onSave) else null,
            if (!isCoop && remote == null) HudAction("Load", Icons.Default.Restore, "Goes back to your saved spot. Anything since then is lost.", twice = "Press OK again to go back to your save.", run = onLoad) else null,
            if (!isCoop && remote == null && discCount > 1) HudAction("Next disc", Icons.Default.Album, "Disc ${discIndex + 1} of $discCount is in.", run = onNextDisc) else null,
            HudAction(
                if (remote?.playStation == true) "Disconnect" else "Leave", Icons.AutoMirrored.Filled.Logout,
                when {
                    remote?.playStation == true -> "Stops streaming. The ${remote.model} stays on."
                    remote != null -> "Stops streaming. Your game keeps running on the PC."
                    isCoop -> "Leaves co-op. The game goes on without you."
                    else -> "Instant Resume keeps your place."
                },
                run = onLeave,
            ),
            remote?.rest?.let {
                HudAction("Rest mode", Icons.Default.Bedtime, "Stops streaming and puts the ${remote.model} to sleep.", twice = "Press OK again to put it to sleep.", run = it)
            },
            if (!isCoop && remote?.playStation != true) HudAction(
                "Quit", Icons.Default.PowerSettingsNew, if (remote != null) "Closes the game on the PC." else "Ends the game. Your place is still kept.",
                twice = if (remote != null) "Press OK again to quit. Anything the game hasn't saved is lost." else "Press OK again to end the game.", run = onQuit,
            ) else null,
        )
        val settings = remote?.settings.orEmpty() + listOfNotNull(
            padsApart?.let {
                HudSetting("Controllers", if (it) "A player each" else "All player 1", "Whether a second controller is player 2, or shares player 1 with the first.", togglePads)
            },
            HudSetting("Performance numbers", if (overlay) "On" else "Off", "Frame rate, delay and decoding, in the corner while you play.", toggleOverlay),
            HudSetting("Timing", if (syncPlayback) "Sound and picture in step" else "Lowest delay", "How the picture is timed. Changes the next time you connect.", toggleSync),
            hardwareScale?.let { HudSetting("Scaling", if (it) "TV box" else "App", "What makes the picture fill your TV. Try both and keep the one that looks better.", toggleScale) },
            HudSetting("Sound", if (shortAudio) "Lowest delay" else "Buffered", "Buffered is steadier on a busy network. Changes the next time you connect.", toggleAudio),
        )
        TvGameMenu(title, where, art, stats, actions, settings)
        return
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)).clickable(onClick = onResume).padding(12.dp), contentAlignment = Alignment.Center) {
        // scrolls on a short screen (a fold's cover held sideways): nothing cut off
        Column(
            Modifier.widthIn(max = 420.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF14161E)).clickable(enabled = false) {}
                .verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (stats != null && stats.fps > 0) {
                Text(
                    listOfNotNull(
                        HudStats.picture(stats.resolution, stats.hdr), "${stats.fps} fps", "${stats.rttMs} ms", "${stats.bitrateKbps / 1000} Mbps",
                    ).joinToString(" · "),
                    color = SoulSyncColors.TextSecondary, fontSize = 12.sp,
                )
                StreamTimingLine(stats)
            }
            MenuItem("Resume", first, onResume)
            typing?.let { MenuItem("Keyboard", null) { it.setKeyboard(true); onResume() } }
            if (pc != null) PcMenuItems(pc, onResume)
            if (remote != null) RemoteMenuItems(remote)
            if (!isCoop && remote == null) {
                MenuItem("Save state", null, onSave)
                MenuItem("Load state", null, onLoad)
                if (discCount > 1) MenuItem("Next disc (disc ${discIndex + 1} of $discCount in)", null, onNextDisc)
            }
            padsApart?.let { MenuItem(if (it) "Controllers: a player each" else "Controllers: all player 1", null, togglePads) }
            MenuItem(if (overlay) "Hide performance overlay" else "Show performance overlay", null, toggleOverlay)
            MenuItem(if (syncPlayback) "Next connection: sync audio and video" else "Next connection: lowest latency", null, toggleSync)
            MenuItem(if (touchOn) "Hide touch controls" else "Show touch controls", null, onToggleTouch)
            if (pad != null && touchOn) MenuItem("Customize controls", null, onCustomize)
            if (pad != null && touchOn) TouchPadTuning(pad, onTune)
            if (pad != null) {
                MenuItem(if (pad.turnFree) "Keep the game sideways" else "Turn the game with the phone", null) { onTune(pad.copy(turnFree = !pad.turnFree)) }
            }
            MenuItem(
                when {
                    remote?.playStation == true -> "Disconnect (the ${remote.model} stays on)"
                    remote != null -> "Leave (your game keeps running on the PC)"
                    isCoop -> "Leave co-op"
                    else -> "Leave (Instant Resume keeps your place)"
                },
                null, onLeave,
            )
            remote?.rest?.let { MenuItem("Put the ${remote.model} to sleep (rest mode)", null, it) }
            if (!isCoop && remote?.playStation != true) MenuItem(if (remote != null) "Quit the game on the PC" else "Quit game", null, onQuit)
        }
    }
}

/** the menu button: the console's own home button (PS, Guide, Home) when it has one, else the menu icon */
@Composable
private fun MenuButtonFace(home: String?) {
    if (home == null) {
        Icon(Icons.Default.Menu, "Menu", tint = Color.White)
    } else {
        Text(
            home, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (home.length > 2) 11.sp else 14.sp,
            modifier = Modifier.semantics { contentDescription = "Menu ($home button)" },
        )
    }
}

/** the touch pad's settings in the menu: its size, how see-through, and whether the game turns with the phone */
internal data class PadTuning(val size: String, val opacity: Float, val turnFree: Boolean)

/** S, M, L and a see-through slider, beside a sample button drawn as the pad draws one */
@Composable
private fun TouchPadTuning(pad: PadTuning, onTune: (PadTuning) -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f)).padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Touch controls size", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            for ((key, label) in listOf("s" to "S", "m" to "M", "l" to "L")) {
                SizeChip(label, pad.size == key) { onTune(pad.copy(size = key)) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE8E8EE).copy(alpha = pad.opacity * 0.35f))
                    .border(2.dp, Color.White.copy(alpha = pad.opacity * 0.5f), CircleShape),
            )
            Slider(
                value = pad.opacity,
                onValueChange = { onTune(pad.copy(opacity = it)) },
                valueRange = 0.2f..1f,
                colors = SliderDefaults.colors(thumbColor = SoulSyncColors.Accent, activeTrackColor = SoulSyncColors.Accent),
                modifier = Modifier.weight(1f).padding(start = 12.dp).semantics { contentDescription = "Touch controls opacity" },
            )
        }
    }
}

@Composable
private fun SizeChip(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(start = 4.dp)
            .size(48.dp)
            .clip(CircleShape)
            .selectable(selected = on, onClick = onClick)
            .padding(4.dp)
            .clip(CircleShape)
            .background(if (on) Color.White else Color.White.copy(alpha = 0.1f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (on) Color(0xFF0B0D14) else Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

/** press to renderer and the buffers, beside the stream line: its own small composable (the Shield's ART limit) */
@Composable
private fun StreamTimingLine(stats: StreamStats) {
    val parts = listOfNotNull(
        stats.inputMs?.let { "press to renderer $it ms" },
        stats.audioBufferMs?.let { "sound buffered $it ms" },
        stats.videoBufferMs?.let { "picture $it ms" },
        stats.decodeMs?.let { "decode %.1f ms".format(it) },
        stats.concealedPct?.let { "audio concealed %.1f%%".format(it) },
    )
    if (parts.isNotEmpty()) Text(parts.joinToString(" · "), color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
}

@Composable
internal fun MenuItem(label: String, focus: FocusRequester?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Text(
        label,
        color = if (focused) Color(0xFF0B0D14) else Color.White,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .focusable()
            .padding(horizontal = 14.dp, vertical = 12.dp),
    )
}

// ── watching ────────────────────────────────────────────────────────────
/**
 * A live game, watched: the session's buffered HLS stream (any profile,
 * Games or not). A profile with Games can join a free co-op slot.
 */
@Composable
fun GameWatchOverlay(
    api: PlayerApiClient,
    session: GameSession,
    pinnedClient: okhttp3.OkHttpClient,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val games = remember { GameHost.client(api) }
    var join by remember { mutableStateOf<net.ssync.player.WatchJoin?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var viewers by remember { mutableIntStateOf(session.viewerCount) }
    // a no to co-op is said, and the watching goes on
    var refused by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refused) { if (refused != null) { delay(6_000); refused = null } }
    // awake while you watch: nothing is touched for minutes
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(session.id) {
        when (val r = games.watchJoin(session.id, GameStream.clientKind(isTv))) {
            is GamesResult.Ok -> join = r.data
            // a refusal (the profile's age rating, watching turned off) is said,
            // and nothing plays: the stream would only be refused too
            is GamesResult.Failed -> { error = r.message; return@LaunchedEffect }
            GamesResult.Revoked -> { error = "This device was signed out."; return@LaunchedEffect }
        }
        var misses = 0
        while (true) {
            delay(5000)
            when (val r = games.session(session.id)) {
                is GamesResult.Ok -> { misses = 0; viewers = r.data.viewerCount }
                is GamesResult.Failed -> {
                    // gone (404), or three misses in a row; one blip isn't the end
                    if (r.code == 404 || ++misses >= 3) {
                        error = if (r.code == 404) "This game ended." else "Lost touch with the game."
                        return@LaunchedEffect
                    }
                }
                GamesResult.Revoked -> return@LaunchedEffect
            }
        }
    }
    DisposableEffect(session.id) {
        onDispose { outliving.launch { games.watchLeave(session.id) } }
    }
    val hls = join?.let { games.absolute(it.hlsUrl ?: session.hlsUrl) }
    var attempt by remember(hls) { mutableIntStateOf(0) }
    var firstFrame by remember(hls, attempt) { mutableStateOf(false) }
    var failure by remember(hls, attempt) { mutableStateOf<String?>(null) }
    val player = remember(hls, attempt) {
        if (hls == null) null else {
            val factory = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(pinnedClient)
            androidx.media3.exoplayer.ExoPlayer.Builder(context)
                .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(factory))
                .setLoadControl(net.ssync.app.player.PlayerMemory.videoLoad())
                .build().apply {
                    setMediaItem(
                        androidx.media3.common.MediaItem.Builder()
                            .setUri(hls)
                            .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
                            .setLiveConfiguration(
                                androidx.media3.common.MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(2500).build(),
                            )
                            .build(),
                    )
                    playWhenReady = true
                }
        }
    }
    DisposableEffect(player) {
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrame = true
                failure = null
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                failure = "Playback failed (${error.errorCodeName})."
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == androidx.media3.common.Player.STATE_ENDED) failure = "The stream stopped."
            }
        }
        player?.addListener(listener)
        player?.prepare()
        onDispose {
            player?.removeListener(listener)
            player?.release()
        }
    }
    LaunchedEffect(player, firstFrame, failure, error) {
        if (player == null || error != null) return@LaunchedEffect
        if (failure != null && attempt < 2) {
            delay(1000L * (attempt + 1))
            attempt++
        } else if (failure == null && !firstFrame) {
            delay(12000)
            failure = "No video received."
        }
    }
    // the app in the background: the stream pauses, and catches up live on return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(player, lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            when (e) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> player?.pause()
                androidx.lifecycle.Lifecycle.Event.ON_START -> player?.run { seekToDefaultPosition(); play() }
                else -> Unit
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    // and a fire tv gets its video decoder back meanwhile
    net.ssync.app.player.FreeDecoderWhenAway(player, onReturn = { player?.prepare() })
    DisposableEffect(Unit) {
        GameInputHook.onMenu = null
        onDispose { }
    }

    Box(Modifier.fillMaxSize().background(Color.Black).keepsFocus()) {
        if (player != null) {
            AndroidView(
                factory = { ctx ->
                    androidx.media3.ui.PlayerView(ctx).apply {
                        useController = false
                    }
                },
                update = { it.player = player },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Row(
            Modifier.align(Alignment.TopStart).padding(if (isTv) 32.dp else 14.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("● LIVE", color = Color(0xFFE5484D), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            Text(session.gameName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("$viewers watching", color = SoulSyncColors.TextSecondary, fontSize = 12.sp)
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(if (isTv) 32.dp else 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val first = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
            PillButton("Back", focusRequester = first) { onExit() }
            if (join?.canJoinCoop == true && GameHost.available == true) {
                PillButton("Join co-op", primary = true) {
                    scope.launch {
                        when (val r = games.coopJoin(session.id, GameStream.clientKind(isTv))) {
                            is GamesResult.Ok -> GameHost.request = GameRequest.Coop(r.data.session ?: session, r.data.slot)
                            is GamesResult.Failed -> refused = r.message
                            GamesResult.Revoked -> Unit
                        }
                    }
                }
            }
        }
        if (error == null && (!firstFrame || failure != null)) {
            Column(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.75f)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (failure != null && attempt >= 2) {
                    Text(failure.orEmpty(), color = Color.White)
                    PillButton("Try again", primary = true) { attempt = 0 }
                } else {
                    Text(if (attempt == 0 && failure == null) "Connecting to game…" else "Reconnecting…", color = Color.White)
                }
            }
        }
        (error ?: refused)?.let {
            Text(
                it,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.7f)).padding(14.dp),
            )
        }
    }
}
