package net.ssync.app.games

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import net.ssync.app.player.LocalSoulSyncImageLoader
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.TvCinemaPillTab
import net.ssync.app.player.TvFocusMemory
import net.ssync.app.player.TvRowScroll
import net.ssync.app.player.TvTopRightMiniPlayer
import net.ssync.app.player.rememberCinemaViewportSpec
import net.ssync.app.player.rememberMusicAmbientColor
import net.ssync.app.player.tvReturnSpotIn
import net.ssync.app.player.tvReturnTarget
import net.ssync.app.player.tvRowStart
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.GameNames
import net.ssync.player.GameSession
import net.ssync.player.GamesApiClient
import net.ssync.player.GamesCatalog
import net.ssync.player.PlayerGame
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val SCREEN = "games"

/** clear of the side menu, where every tv page starts */
private val START = 78.dp
private val COVER_H = 176.dp

/** where the page was left, for the way back from a game */
internal object TvGamesKept {
    var scroll: Pair<Int, Int>? = null
    val rows = HashMap<String, TvRowScroll>()
    /** a console's page: its order, and the game last on */
    var order = GameOrder.NAME
    val game = HashMap<String, Int>()

    /** another profile, or another server */
    fun forget() {
        scroll = null
        rows.clear()
        order = GameOrder.NAME
        game.clear()
    }
}

/** the game the page is about, a moment after the focus rests: a held arrow doesn't load thirty pictures */
@Composable
private fun rememberHero(): Pair<() -> GamesHero?, (GamesHero) -> Unit> {
    val shown = remember { mutableStateOf<GamesHero?>(null) }
    val asked = remember { MutableStateFlow<GamesHero?>(null) }
    LaunchedEffect(Unit) {
        asked.collectLatest {
            if (it == null) return@collectLatest
            if (shown.value != null) delay(140)
            shown.value = it
        }
    }
    return remember { Pair({ shown.value }, { h: GamesHero -> asked.value = h }) }
}

/**
 * the tv's Games page: the game you're on fills the top, its picture, its story
 * and how far you are in it, over shelves of boxes in their own shapes. a
 * console opens on a page of its own.
 */
@Composable
internal fun TvGamesHome(
    games: GamesApiClient,
    cat: GamesCatalog,
    live: List<GameSession>,
    coordinator: PlaybackCoordinator,
    onOpenGame: (PlayerGame) -> Unit,
    onOpenSystem: (String) -> Unit,
) {
    val shelves = remember(cat, live) { TvGames.shelves(cat, live) }
    val (hero, onHero) = rememberHero()
    Box(Modifier.fillMaxSize()) {
        GamesBackdrop(hero)
        GamesShelves(games, cat, shelves, hero, onHero, onOpenSystem, onOpenGame)
        GamesClock(coordinator)
    }
}

/** one console's games, all of them */
@Composable
internal fun TvGameSystem(cat: GamesCatalog, code: String, coordinator: PlaybackCoordinator, onOpenGame: (PlayerGame) -> Unit) {
    val list = remember(cat, code) { cat.games.filter { it.system == code } }
    val (hero, onHero) = rememberHero()
    Box(Modifier.fillMaxSize()) {
        GamesBackdrop(hero, picture = false)
        SystemPage(code, cat.systems.firstOrNull { it.code == code }?.name ?: list.firstOrNull()?.systemName.orEmpty(), list, onHero, onOpenGame)
        GamesClock(coordinator)
    }
}

/** a game's page: the same picture and words, what you can do with it, and more like it */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvGamePage(
    game: PlayerGame,
    cat: GamesCatalog,
    favorite: Boolean,
    onFavorite: () -> Unit,
    controller: String,
    coordinator: PlaybackCoordinator,
    onOpenGame: (PlayerGame) -> Unit,
) {
    val hero = remember(game, favorite) { game.copy(favorite = favorite).hero() }
    val alike = remember(cat, game.id) { TvGames.alike(cat.games, game) }
    val play = remember { FocusRequester() }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(game.id) {
        repeat(10) {
            withFrameNanos { }
            if (runCatching { play.requestFocus() }.isSuccess) return@LaunchedEffect
        }
    }
    Box(Modifier.fillMaxSize()) {
        GamesBackdrop({ hero }, tall = true)
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShelfSpec(300.dp)) {
            LazyColumn(state = list, contentPadding = PaddingValues(bottom = 40.dp), modifier = Modifier.fillMaxSize()) {
                item(key = "game") {
                    Column(
                        Modifier.fillMaxWidth().height(if (alike.isEmpty()) 500.dp else 404.dp).padding(start = START, bottom = 20.dp)
                            // up from the row below: the whole top comes back, not just the buttons
                            .onFocusChanged { if (it.hasFocus && (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0)) scope.launch { list.animateScrollToItem(0) } },
                        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.Bottom),
                    ) {
                        HeroWords(hero, Modifier.fillMaxWidth(0.56f), textLines = 5, big = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PillButton(if (game.hasInstantResume) "Resume" else "Play", primary = true, focusRequester = play) {
                                GameHost.request = GameRequest.Play(game, resume = true)
                            }
                            if (game.hasInstantResume) PillButton("Start fresh") { GameHost.request = GameRequest.Play(game, resume = false) }
                            PillButton(if (favorite) "★ Favorite" else "☆ Favorite", onClick = onFavorite)
                        }
                        Text(controller, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1)
                    }
                }
                if (alike.isNotEmpty()) {
                    item(key = "alike") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            ShelfTitle("More on ${game.systemName.ifBlank { game.system.uppercase() }}")
                            CompositionLocalProvider(LocalBringIntoViewSpec provides rememberTilesSpec()) {
                                LazyRow(contentPadding = PaddingValues(start = START, end = 36.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    itemsIndexed(alike, key = { _, g -> g.id }) { _, g -> BoxTile(g, COVER_H, Modifier, onFocused = {}, onClick = { onOpenGame(g) }) }
                                }
                            }
                        }
                    }
                }
            }
        }
        GamesClock(coordinator)
    }
}

/** the picture and the light it throws on the rest of the page */
@Composable
private fun BoxScope.GamesBackdrop(heroOf: () -> GamesHero?, picture: Boolean = true, tall: Boolean = false) {
    val hero = heroOf()
    val backdrop = GameHost.art(hero?.backdrop)
    val cover = GameHost.art(hero?.cover)
    val ambient = rememberMusicAmbientColor(backdrop ?: cover)
    Box(Modifier.fillMaxSize().background(ambient))
    if (picture) {
        AnimatedContent(
            targetState = backdrop to cover,
            transitionSpec = { fadeIn(tween(380, easing = FastOutSlowInEasing)).togetherWith(fadeOut(tween(260))) },
            label = "gamesBackdrop",
            modifier = Modifier.align(Alignment.TopEnd).fillMaxWidth(if (tall) 0.84f else 0.76f).fillMaxHeight(if (tall) 0.88f else 0.68f),
        ) { (wide, box) ->
            when {
                wide != null -> GameArt(wide, Modifier.fillMaxSize(), 1280, ContentScale.Crop, Alignment.TopCenter)
                // no wide picture: the box itself, standing in its own light, never blown up and blurry
                box != null -> Box(Modifier.fillMaxSize()) {
                    GameArt(
                        box,
                        Modifier.align(Alignment.CenterEnd).padding(top = 40.dp, end = 96.dp).size(if (tall) 330.dp else 250.dp),
                        720, ContentScale.Fit, Alignment.Center,
                    )
                }
            }
        }
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.horizontalGradient(
                0f to ambient, (if (tall) 0.16f else 0.24f) to ambient, 0.32f to ambient.copy(alpha = 0.96f), 0.54f to ambient.copy(alpha = 0.5f), 0.76f to Color.Transparent, 1f to Color.Transparent,
            ),
        ),
    )
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.16f), (if (tall) 0.5f else 0.36f) to Color.Transparent, (if (tall) 0.74f else 0.56f) to ambient.copy(alpha = 0.84f), (if (tall) 0.88f else 0.70f) to ambient, 1f to Color.Black.copy(alpha = 0.3f),
            ),
        ),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GamesShelves(
    games: GamesApiClient,
    cat: GamesCatalog,
    shelves: List<GamesShelf>,
    hero: () -> GamesHero?,
    onFocus: (GamesHero) -> Unit,
    onSystem: (String) -> Unit,
    onOpenGame: (PlayerGame) -> Unit,
) {
    val left = remember { TvFocusMemory.get(SCREEN) }
    val spot = remember { tvReturnSpotIn(shelves.map { s -> s.tiles.map { it.key } }, left) }
    val kept = remember { TvGamesKept.scroll.takeIf { left != null } }
    val listState = rememberLazyListState(kept?.first ?: spot.first, kept?.second ?: 0)
    DisposableEffect(Unit) { onDispose { TvGamesKept.scroll = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset } }
    val target = remember { FocusRequester() }
    val surprise = remember { FocusRequester() }
    // the first card has had the focus. until then "Surprise me" can't take it:
    // it's the page's first button, so whatever asked before the rows were
    // there landed on it
    val landed = remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        repeat(40) { turn ->
            withFrameNanos { }
            runCatching { target.requestFocus() }
            if (landed.value) return@LaunchedEffect
            if (turn == 5) runCatching { listState.scrollToItem(spot.first) }
        }
        landed.value = true
    }
    // the title of the row stays above it, as on Home
    val rowsSpec = rememberShelfSpec(38.dp)
    val tilesSpec = rememberTilesSpec()

    @Composable
    fun shelf(at: Int) {
        val s = shelves[at]
        val start = remember { tvRowStart(TvGamesKept.rows[s.id], spot.second.takeIf { at == spot.first }) }
        val rowState = rememberLazyListState(start.first, start.second)
        DisposableEffect(rowState) {
            onDispose {
                TvGamesKept.rows[s.id] = TvRowScroll(
                    rowState.firstVisibleItemIndex, rowState.firstVisibleItemScrollOffset,
                    rowState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: rowState.firstVisibleItemIndex,
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ShelfTitle(s.title, if (s.id.startsWith("row-")) (cat.systems.firstOrNull { "row-${it.code}" == s.id }?.ownedGames ?: 0) else 0)
            CompositionLocalProvider(LocalBringIntoViewSpec provides tilesSpec) {
                LazyRow(state = rowState, contentPadding = PaddingValues(start = START, end = 36.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(s.tiles, key = { _, t -> t.key }) { i, tile ->
                        val here = at == spot.first && i == spot.second
                        GamesTileFace(
                            tile, wide = s.wide,
                            modifier = Modifier
                                .tvReturnTarget(SCREEN, at, tile.key)
                                .then(if (at == 0) Modifier.focusProperties { up = surprise } else Modifier)
                                .then(if (here) Modifier.focusRequester(target) else Modifier),
                            onFocused = {
                                landed.value = true
                                TvFocusMemory.save(SCREEN, at, i, tile.key)
                                onFocus(tile.hero(cat))
                            },
                            onClick = {
                                when (tile) {
                                    is GamesTile.Game -> onOpenGame(tile.game)
                                    is GamesTile.Live -> GameHost.request = GameRequest.Watch(tile.session)
                                    is GamesTile.System -> onSystem(tile.code)
                                    is GamesTile.All -> onSystem(tile.code)
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().weight(0.45f).padding(start = START, end = 28.dp, top = 24.dp, bottom = 10.dp)) {
            if (cat.games.isNotEmpty()) {
                // a game not played yet (else one of the least played), picked fresh each time
                TvCinemaPillTab(
                    "Surprise me", selected = false,
                    onClick = {
                        val pool = cat.games.filter { it.playSeconds == 0L }.ifEmpty { cat.games.sortedBy { it.playSeconds }.take(12) }
                        onOpenGame(pool.random())
                    },
                    modifier = Modifier.align(Alignment.TopStart).focusRequester(surprise).focusProperties { canFocus = landed.value },
                )
            }
            HeroNow(hero, Modifier.align(Alignment.BottomStart).fillMaxWidth(0.56f))
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides rowsSpec) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(0.55f),
                contentPadding = PaddingValues(top = 4.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // the consoles and PCs you stream from come second. they share the first
                // row's place: with none, there's no gap where they'd be
                item(key = "first") {
                    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        if (shelves.isNotEmpty()) shelf(0) else NoGames()
                        RemotePlayRow(games, START) { host, state ->
                            TvFocusMemory.save(SCREEN, -1, 0, "host-${host.id}")
                            onFocus(host.hero(state))
                        }
                    }
                }
                itemsIndexed(shelves.drop(1), key = { _, s -> s.id }) { i, _ -> shelf(i + 1) }
            }
        }
    }
}

private fun GamesTile.hero(cat: GamesCatalog): GamesHero = when (this) {
    is GamesTile.Game -> game.hero()
    is GamesTile.Live -> {
        val game = cat.games.firstOrNull { it.id == session.gameId }
        (game?.hero() ?: GamesHero(key, session.systemCode.uppercase(), GameNames.shown(session.gameName), systemTint(session.systemCode), cover = session.boxartUrl))
            .copy(key = key, chips = listOf("● Live", if (session.viewerCount == 1) "1 watching" else "${session.viewerCount} watching"))
    }
    is GamesTile.System -> consoleHero(cat, code, name, count)
    is GamesTile.All -> consoleHero(cat, code, name, count)
}

/** a console: how many games, how long you've played it, and a picture from the one played last */
private fun consoleHero(cat: GamesCatalog, code: String, name: String, count: Int): GamesHero {
    val games = cat.games.filter { it.system == code }
    val face = games.filter { it.backdropUrl != null }.maxByOrNull { it.lastPlayedAt.orEmpty() } ?: games.firstOrNull()
    return GamesHero(
        key = "sys-$code", eyebrow = "Console", title = name, tint = systemTint(code),
        meta = listOfNotNull(if (count == 1) "1 game" else "$count games", playedText(games.sumOf { it.playSeconds })),
        backdrop = face?.backdropUrl, cover = face?.boxartUrl,
    )
}

private fun net.ssync.player.RemoteHost.hero(state: net.ssync.player.RemoteState?): GamesHero = GamesHero(
    key = "host-$id", eyebrow = "Remote play", title = name,
    tint = if (isPlayStation) systemTint("ps5") else systemTint("pc"),
    meta = listOfNotNull(model.ifBlank { "PC" }, remoteLine(this, state).takeIf { it.isNotBlank() }, account?.let { "as $it" }),
)

@Composable
private fun NoGames() {
    Text(
        "No games in your library yet. Add some from SoulSync's Games side on the web.",
        color = SoulSyncColors.TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(horizontal = START, vertical = 20.dp),
    )
}

@Composable
private fun ShelfTitle(title: String, count: Int = 0) {
    Row(Modifier.padding(start = 76.dp, end = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp)
        if (count > 0) Text("$count", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

/** reads the game here, so moving along a row doesn't redo the rows */
@Composable
private fun HeroNow(hero: () -> GamesHero?, modifier: Modifier) = HeroWords(hero(), modifier)

/** the game you're on, in words */
@Composable
private fun HeroWords(hero: GamesHero?, modifier: Modifier, textLines: Int = 2, big: Boolean = false) {
    AnimatedContent(
        targetState = hero,
        transitionSpec = { fadeIn(tween(220)).togetherWith(fadeOut(tween(140))) },
        contentKey = { it?.key },
        label = "gamesHero",
        modifier = modifier,
    ) { h ->
        if (h == null) return@AnimatedContent
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    h.eyebrow.uppercase(), color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.1.sp, maxLines = 1,
                    modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(h.tint).padding(horizontal = 7.dp, vertical = 2.dp),
                )
                h.chips.forEach { HeroChip(it) }
            }
            Text(
                h.title, color = Color.White, fontSize = if (big) 38.sp else 29.sp, lineHeight = if (big) 43.sp else 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (h.meta.isNotEmpty()) {
                Text(
                    h.meta.joinToString("  ·  "), color = Color.White.copy(alpha = 0.8f), fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            h.text?.let {
                Text(it, color = Color.White.copy(alpha = 0.82f), fontSize = 13.sp, lineHeight = 18.sp, maxLines = textLines, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun HeroChip(label: String) {
    val fill = when {
        label == "Instant Resume" -> SoulSyncColors.Accent.copy(alpha = 0.32f)
        label.startsWith("●") -> Color(0xFFE5484D)
        else -> Color.White.copy(alpha = 0.12f)
    }
    Text(
        label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(fill).padding(horizontal = 9.dp, vertical = 3.dp),
    )
}

/** the white edge, the lift and the press every tile here shares */
@Composable
private fun TileFrame(width: Dp, height: Dp, modifier: Modifier, onFocused: () -> Unit, onClick: () -> Unit, content: @Composable BoxScope.(Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, tween(190, easing = FastOutSlowInEasing), label = "gameTile")
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .width(width)
            .height(height)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (focused) Modifier.shadow(16.dp, shape, ambientColor = Color.Black, spotColor = Color.Black) else Modifier)
            .clip(shape)
            .background(SoulSyncColors.Panel2)
            .onFocusChanged {
                val now = it.isFocused
                if (now != focused) {
                    focused = now
                    if (now) onFocused()
                }
            }
            .clickable(interactionSource = null, indication = null, onClick = onClick),
    ) {
        content(focused)
        Box(Modifier.fillMaxSize().border(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else Color.White.copy(alpha = 0.08f), shape))
    }
}

@Composable
private fun GamesTileFace(tile: GamesTile, wide: Boolean, modifier: Modifier, onFocused: () -> Unit, onClick: () -> Unit) {
    when (tile) {
        is GamesTile.Game -> if (wide) {
            TileFrame(224.dp, 126.dp, modifier, onFocused, onClick) { WideFace(tile.game.backdropUrl, tile.game.boxartUrl, tile.game.name, if (tile.game.hasInstantResume) "Resume" else null) }
        } else {
            BoxTile(tile.game, COVER_H, modifier, onFocused, onClick)
        }
        is GamesTile.Live -> TileFrame(224.dp, 126.dp, modifier, onFocused, onClick) { WideFace(null, tile.session.boxartUrl, tile.session.gameName, "● LIVE", live = true) }
        is GamesTile.System -> TileFrame(212.dp, 118.dp, modifier, onFocused, onClick) { SystemFace(tile) }
        is GamesTile.All -> TileFrame(131.dp, COVER_H, modifier, onFocused, onClick) {
            Column(Modifier.align(Alignment.Center).padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("All ${tile.count}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                Text(tile.name, color = SoulSyncColors.TextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2)
            }
        }
    }
}

/** a wide picture; a game with only a box shows it whole over its own color */
@Composable
private fun BoxScope.WideFace(backdrop: String?, box: String?, name: String, badge: String?, live: Boolean = false) {
    val wide = GameHost.art(backdrop)
    val cover = GameHost.art(box)
    when {
        wide != null -> GameArt(wide, Modifier.fillMaxSize(), 480, ContentScale.Crop, Alignment.Center)
        cover != null -> {
            GameArt(cover, Modifier.fillMaxSize().graphicsLayer { alpha = 0.32f }, 64, ContentScale.Crop, Alignment.Center)
            GameArt(cover, Modifier.fillMaxSize().padding(6.dp), 360, ContentScale.Fit, Alignment.Center)
        }
        else -> NameFace(name)
    }
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(46.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))))
    Text(
        GameNames.shown(name), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp, vertical = 8.dp),
    )
    if (badge != null) {
        Text(
            badge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.align(Alignment.TopStart).padding(7.dp).clip(RoundedCornerShape(5.dp))
                .background(if (live) Color(0xFFE5484D) else Color.Black.copy(alpha = 0.72f)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun BoxScope.NameFace(name: String) {
    Text(
        GameNames.shown(name), color = Color.White, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.Center).padding(10.dp),
    )
}

/** the shapes boxes came in, learned from the pictures: a cover is never cut to fit */
private object BoxShapes {
    val known = HashMap<String, Float>()

    fun of(url: String?): Float = url?.let { known[it] } ?: 0.72f

    /** very tall or very wide scans stop at what still reads as a box on a shelf */
    fun learn(url: String, w: Float, h: Float): Float = (w / h).coerceIn(0.56f, 1.42f).also { known[url] = it }
}

@Composable
private fun BoxTile(game: PlayerGame, height: Dp, modifier: Modifier, onFocused: () -> Unit, onClick: () -> Unit, widest: Dp = Dp.Infinity) {
    val url = GameHost.art(game.boxartUrl)
    var shape by remember(url) { mutableStateOf(BoxShapes.of(url)) }
    val w = minOf(height * shape, widest)
    TileFrame(w, w / shape, modifier, onFocused, onClick) {
        if (url == null) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(systemTint(game.system).copy(alpha = 0.7f), Color(0xFF14161E)))))
            NameFace(game.name)
        } else {
            GameArt(url, Modifier.fillMaxSize(), 360, ContentScale.Crop, Alignment.Center) { w, h -> shape = BoxShapes.learn(url, w, h) }
        }
    }
}

@Composable
private fun BoxScope.SystemFace(tile: GamesTile.System) {
    val tint = systemTint(tile.code)
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(tint.copy(alpha = 0.95f), tint.copy(alpha = 0.35f), Color(0xFF10131C)))))
    // its boxes fanned out at the side
    Box(Modifier.align(Alignment.CenterEnd).padding(end = 26.dp)) {
        tile.covers.withIndex().reversed().forEach { (i, art) ->
            GameArt(
                GameHost.art(art).orEmpty(),
                Modifier.offset(x = (i * -19).dp).rotate(6f - i * 7f).width(58.dp).height(80.dp).clip(RoundedCornerShape(5.dp)),
                180, ContentScale.Crop, Alignment.Center,
            )
        }
    }
    Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(0.62f).padding(12.dp)) {
        Text(tile.name, color = Color.White, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(if (tile.count == 1) "1 game" else "${tile.count} games", color = Color.White.copy(alpha = 0.8f), fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun GameArt(url: String, modifier: Modifier, px: Int, scale: ContentScale, align: Alignment, onSize: ((Float, Float) -> Unit)? = null) {
    val context = LocalContext.current
    AsyncImage(
        model = remember(url, px) { ImageRequest.Builder(context).data(url).size(px).crossfade(false).build() },
        imageLoader = LocalSoulSyncImageLoader.current,
        contentDescription = null, contentScale = scale, alignment = align, modifier = modifier,
        onSuccess = if (onSize == null) null else ({ s ->
            val w = s.result.drawable.intrinsicWidth
            val h = s.result.drawable.intrinsicHeight
            if (w > 0 && h > 0) onSize(w.toFloat(), h.toFloat())
        }),
    )
}

private const val ACROSS = 6
private val GRID_H = 168.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SystemPage(code: String, name: String, games: List<PlayerGame>, onFocus: (GamesHero) -> Unit, onOpenGame: (PlayerGame) -> Unit) {
    val orders = remember(games) { TvGames.orders(games) }
    var by by remember { mutableStateOf(TvGamesKept.order.takeIf { it in orders } ?: GameOrder.NAME) }
    val shown = remember(games, by) { TvGames.ordered(games, by) }
    val from = remember { shown.indexOfFirst { it.id == TvGamesKept.game[code] }.coerceAtLeast(0) }
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = from)
    val first = remember { FocusRequester() }
    val pill = remember { FocusRequester() }
    val on = remember { mutableStateOf<PlayerGame?>(null) }
    LaunchedEffect(Unit) {
        repeat(14) {
            withFrameNanos { }
            runCatching { first.requestFocus() }
            if (on.value != null) return@LaunchedEffect
        }
    }
    Column(Modifier.fillMaxSize().padding(top = 24.dp)) {
        Row(Modifier.padding(start = START), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(name, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp, maxLines = 1)
            Text("${games.size}", color = Color.White.copy(alpha = 0.55f), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        if (orders.size > 1) {
            Row(Modifier.padding(start = START, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                orders.forEach { o ->
                    TvCinemaPillTab(
                        o.label, selected = o == by, onClick = {
                            val top = TvGames.ordered(games, o).firstOrNull()
                            by = o
                            TvGamesKept.order = o
                            on.value = top
                            if (top != null) TvGamesKept.game[code] = top.id
                            // from the top: the grid held on to the box it was at, wherever that went
                            grid.requestScrollToItem(0)
                        },
                        modifier = if (o == by) Modifier.focusRequester(pill) else Modifier,
                    )
                }
            }
        }
        OnNow({ on.value }, Modifier.padding(start = START, top = 12.dp, bottom = 4.dp, end = 60.dp))
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberCinemaViewportSpec()) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(ACROSS),
                state = grid,
                contentPadding = PaddingValues(top = 12.dp, bottom = 40.dp, start = START, end = 36.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                itemsIndexed(shown, key = { _, g -> g.id }) { i, g ->
                    // boxes of every shape, standing on the same shelf
                    Box(Modifier.fillMaxWidth().height(GRID_H), contentAlignment = Alignment.BottomCenter) {
                        BoxTile(
                            g, GRID_H,
                            Modifier
                                .tvReturnTarget("games-$code", 0, "${g.id}")
                                .then(if (i < ACROSS && orders.size > 1) Modifier.focusProperties { up = pill } else Modifier)
                                .then(if (i == from) Modifier.focusRequester(first) else Modifier),
                            onFocused = {
                                on.value = g
                                TvGamesKept.game[code] = g.id
                                TvFocusMemory.save("games-$code", 0, i, "${g.id}")
                                onFocus(g.hero())
                            },
                            onClick = { onOpenGame(g) },
                            widest = 126.dp,
                        )
                    }
                }
            }
        }
    }
}

/** the one you're on, in a line: a grid is for seeing the boxes */
@Composable
private fun OnNow(game: () -> PlayerGame?, modifier: Modifier) {
    val line = game()?.hero()
    Text(
        line?.let { (listOf(it.title) + it.meta + it.chips.take(1)).joinToString("  ·  ") }.orEmpty(),
        color = Color.White.copy(alpha = 0.86f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier.height(20.dp),
    )
}

/** the clock, and what's playing beside it */
@Composable
private fun BoxScope.GamesClock(coordinator: PlaybackCoordinator) {
    var clock by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        while (true) {
            clock = fmt.format(Date())
            delay(15_000)
        }
    }
    Row(
        Modifier.align(Alignment.TopEnd).padding(top = 18.dp, end = 24.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val audio = coordinator.activeItem?.takeIf { !it.isVideo }
        if (audio != null) TvTopRightMiniPlayer(coordinator = coordinator, item = audio)
        Text(
            clock, color = Color.White.copy(alpha = 0.92f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.34f)).border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape)
                .padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

/** a shelf comes to the same height each time, its title above it */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberShelfSpec(titleRoom: Dp): BringIntoViewSpec {
    val density = LocalDensity.current
    return remember(density) {
        val top = with(density) { titleRoom.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                if (containerSize <= 0f || kotlin.math.abs(offset - top) < 8f) 0f else offset - top
        }
    }
}

/** along a shelf: it moves only when the tile would touch the side menu or the edge */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberTilesSpec(): BringIntoViewSpec {
    val density = LocalDensity.current
    return remember(density) {
        val start = with(density) { START.toPx() }
        val end = with(density) { 32.dp.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
                containerSize <= 0f -> 0f
                offset < start -> offset - start
                offset + size > containerSize - end -> offset + size - (containerSize - end)
                else -> 0f
            }
        }
    }
}
