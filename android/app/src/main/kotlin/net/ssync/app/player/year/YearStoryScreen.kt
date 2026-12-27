package net.ssync.app.player.year

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.app.player.FullScreenDialog
import net.ssync.app.player.PlaybackCoordinator
import net.ssync.app.player.rememberReducedMotion
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.PlayerApiClient
import net.ssync.player.PlayerArtwork
import net.ssync.player.Reply
import net.ssync.player.year.SavedYear
import net.ssync.player.year.YearAnswer
import net.ssync.player.year.YearClient
import net.ssync.player.year.YearPage
import net.ssync.player.year.YearPages
import net.ssync.player.year.YearTunes
import kotlin.math.abs
import kotlin.math.min

private val NIGHT = Color(0xFF0B0B12)

/** your year in listening, the whole screen. [startAt]: a page to open on (the sandbox) */
@Composable
internal fun YearStoryScreen(api: PlayerApiClient, coordinator: PlaybackCoordinator, startAt: Int = 0, onDismiss: () -> Unit) {
    val client = remember(api) { YearClient(api.baseUrl, api.pinnedAuthenticatedClient) }
    var got by remember { mutableStateOf<Reply<YearAnswer>?>(null) }
    var asked by remember { mutableIntStateOf(0) }
    LaunchedEffect(client, asked) {
        got = null
        got = client.year()
    }
    // nobody touches it for two minutes: the screen stays on
    FullScreenDialog(onDismiss, keepOn = true) {
        Box(Modifier.fillMaxSize().background(NIGHT)) {
            val answer = (got as? Reply.Ok)?.data
            val pages = remember(answer) { answer?.let(YearPages::of).orEmpty() }
            when {
                got == null -> Notice("Adding up your year\u2026", busy = true)
                answer == null -> Notice("Couldn't read your year.", "Try again", { asked++ }, onDismiss)
                pages.isEmpty() -> Notice("Nothing to look back on yet. Play some music, and it'll be here.", "Close", onDismiss, onDismiss)
                else -> Story(api, coordinator, client, answer, pages, startAt.coerceIn(pages.indices), onDismiss)
            }
        }
    }
}

@Composable
private fun Notice(text: String, label: String? = null, onClick: () -> Unit = {}, onClose: () -> Unit = {}, busy: Boolean = false) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
) {
    if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.padding(bottom = 20.dp).size(34.dp))
    Text(text, color = Color.White, fontSize = 18.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp))
    if (label != null) {
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        Spacer(Modifier.height(20.dp))
        StoryButton(label, true, Modifier.focusRequester(first), onClick)
        if (label != "Close") StoryButton("Close", false, Modifier.padding(top = 8.dp), onClose)
    }
}

@Composable
internal fun StoryButton(label: String, main: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.widthIn(min = 120.dp).heightIn(min = 46.dp).clip(CircleShape).background(if (main) Color.White else Color.White.copy(alpha = 0.14f))
        .dpadFocusable(CircleShape, onLightSurface = main).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 22.dp, vertical = 6.dp),
    contentAlignment = Alignment.Center,
) { Text(label, color = if (main) Color(0xFF101014) else Color.White, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2) }

@Composable
private fun Story(api: PlayerApiClient, coordinator: PlaybackCoordinator, client: YearClient, answer: YearAnswer, pages: List<YearPage>, startAt: Int, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tv = LocalIsTv.current
    // a screen reader needs its own time, and "remove animations" means these too
    val reader = remember { (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled == true }
    val still = rememberReducedMotion() || reader
    var at by rememberSaveable { mutableIntStateOf(startAt) }
    var held by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<Reply<SavedYear>?>(null) }
    val front = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    val dismiss by rememberUpdatedState(onDismiss)
    fun next() { if (at < pages.lastIndex) at++ }
    fun back() { if (at > 0) at-- }

    val clock = remember(at) { YearClock(still) }
    LaunchedEffect(clock, held, front) { if (!held && front) clock.run(pages[at].lasts()) { next() } }
    val muted = yearSound(api, coordinator, answer, pages, at, held || !front)

    // the page that's open, as a picture. two pages fading into each other each have their own
    val pictures = remember { HashMap<Int, GraphicsLayer>() }
    val keys = remember { FocusRequester() }
    val button = remember { FocusRequester() }
    LaunchedEffect(at) {
        // the page's own button when it has one, the page itself when not
        if (!tv) return@LaunchedEffect
        delay(60L)
        runCatching { (if (pages[at] is YearPage.Guess || pages[at] is YearPage.Card) button else keys).requestFocus() }
    }
    val share = { scope.launch { pictures[at]?.let { sharePage(context, it.toImageBitmap(), "${pages.first().title} ${pages[at].title}") } }; Unit }

    Box(
        Modifier.fillMaxSize()
            .onKeyEvent { ev -> remote(ev.key, ev.type == KeyEventType.KeyDown, ::next, ::back) }
            .focusRequester(keys).focusable()
            .pointerInput(Unit) { touches(onHold = { held = it }, onNext = ::next, onBack = ::back, onClose = { dismiss() }) },
    ) {
        AnimatedContent(at, transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(200)) }, label = "page") { i ->
            val own = remember { clock }
            val page = pages[i]
            val picture = rememberGraphicsLayer()
            DisposableEffect(picture) {
                pictures[i] = picture
                onDispose { if (pictures[i] === picture) pictures.remove(i) }
            }
            val whole = if (page is YearPage.Card) Modifier else Modifier.into(picture)
            Page(page, own, answer, api, whole, Modifier.into(picture, on = lookOf(page).ground), button.takeIf { tv }, goesOn = !still, onNext = ::next) {
                CardButtons(tv, button, saved, onShare = share, onAgain = { at = 0 }) {
                    scope.launch { saved = client.save() }
                }
            }
        }
        Chrome(pages, at, { clock.gone }, tv, muted.value, onMute = { muted.value = !muted.value }, onShare = share, onClose = onDismiss)
        if (reader) Row(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (at > 0) StoryButton("Back", false) { back() }
            if (at < pages.lastIndex) StoryButton("Next", true) { next() }
        }
    }
}

/** the songs under the story. what was playing before stops for it, and goes on after */
@Composable
private fun yearSound(api: PlayerApiClient, coordinator: PlaybackCoordinator, answer: YearAnswer, pages: List<YearPage>, at: Int, held: Boolean): androidx.compose.runtime.MutableState<Boolean> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // music on a speaker in the room: the phone stays quiet
    val muted = rememberSaveable { mutableStateOf(coordinator.castConnected) }
    if (answer.soundtrack.isEmpty()) return muted
    val tunes = remember(pages, answer) { YearTunes.of(pages, answer.soundtrack) }
    val sound = remember { YearSound(context, api, scope) }
    DisposableEffect(sound) {
        val was = coordinator.isPlaying && !coordinator.castConnected
        if (was) coordinator.togglePlayPause()
        onDispose {
            sound.release()
            if (was && !coordinator.isPlaying) coordinator.togglePlayPause()
        }
    }
    LaunchedEffect(at, muted.value) { if (muted.value) sound.mute() else sound.play(tunes[at]?.let(answer.soundtrack::getOrNull)) }
    LaunchedEffect(held) { sound.hold(held) }
    return muted
}

/** [on]: what the picture lies on once it's sent. on the page itself the page is behind it */
private fun Modifier.into(picture: GraphicsLayer, on: Color? = null) = drawWithContent {
    picture.record {
        if (on != null) drawRect(on)
        this@drawWithContent.drawContent()
    }
    if (on == null) drawLayer(picture) else drawContent()
}

@Composable
private fun Page(page: YearPage, clock: YearClock, answer: YearAnswer, api: PlayerApiClient, whole: Modifier, card: Modifier, button: FocusRequester?, goesOn: Boolean, onNext: () -> Unit, buttons: @Composable () -> Unit) {
    val look = remember(page) { lookOf(page) }
    val seconds by produceState(0f) { if (goesOn) { val from = withFrameNanos { it }; while (true) value = withFrameNanos { it - from } / 1e9f } }
    Box(Modifier.fillMaxSize().then(whole)) {
        YearLights(look) { seconds }
        val edge = if (LocalIsTv.current) Modifier.padding(horizontal = 48.dp, vertical = 27.dp) else Modifier.safeDrawingPadding()
        // a picture runs to the edges, the words on it don't
        val pictured = page is YearPage.Opening || page is YearPage.TopArtist || page is YearPage.TopSong
        BoxWithConstraints(Modifier.fillMaxSize().then(if (pictured) Modifier else edge.padding(top = 44.dp)), contentAlignment = Alignment.Center) {
            val wide = maxWidth > maxHeight * 1.1f
            val u = if (wide) min(maxWidth.value / 720f, maxHeight.value / 380f) else min(maxWidth.value / 360f, maxHeight.value / 600f)
            val stage = remember(look, wide, u, clock) { YearStage(u, wide, look, clock) { PlayerArtwork.full(api.artwork.resolve(it)) } }
            // a tablet standing: the page stays a page
            Box(if (pictured) Modifier.fillMaxSize() else Modifier.size(stage.dp(if (wide) 720 else 360).coerceAtLeast(if (wide) maxWidth else 0.dp), maxHeight)) {
                stage.Draw(page, answer, card, button, goesOn, onNext, buttons)
            }
        }
    }
}

@Composable
private fun YearStage.Draw(page: YearPage, answer: YearAnswer, card: Modifier, button: FocusRequester?, goesOn: Boolean, onNext: () -> Unit, buttons: @Composable () -> Unit) = when (page) {
    is YearPage.Opening -> OpeningPage(page)
    is YearPage.Minutes -> MinutesPage(page)
    is YearPage.Months -> MonthsPage(page)
    is YearPage.TopArtist -> TopArtistPage(page)
    is YearPage.Artists -> RankPage(page.title, page.rows, people = true)
    is YearPage.Race -> RacePage(page)
    is YearPage.Albums -> AlbumsPage(page)
    is YearPage.Guess -> GuessPage(page, button, goesOn, onNext)
    is YearPage.TopSong -> TopSongPage(page)
    is YearPage.Songs -> RankPage(page.title, page.rows, people = false)
    is YearPage.Genres -> GenresPage(page)
    is YearPage.Decades -> DecadesPage(page)
    is YearPage.Found -> FoundPage(page)
    is YearPage.Calendar -> CalendarPage(page)
    is YearPage.Clock -> ClockPage(page)
    is YearPage.You -> YouPage(page, answer.story.hours)
    is YearPage.Card -> CardPage(page, card, buttons)
}

/** what can be done with a finished year. a tv has nobody to send it to */
@Composable
private fun CardButtons(tv: Boolean, first: FocusRequester, saved: Reply<SavedYear>?, onShare: () -> Unit, onAgain: () -> Unit, onSave: () -> Unit) {
    if (!tv) StoryButton("Share", true, Modifier.fillMaxWidth(), onShare)
    val done = (saved as? Reply.Ok)?.data
    val label = when {
        done != null -> "Saved as \u201C${done.name}\u201D"
        saved != null -> "Couldn't save it. Try again"
        else -> "Save as a playlist"
    }
    StoryButton(label, tv, (if (tv) Modifier.focusRequester(first) else Modifier).fillMaxWidth()) { if (done == null) onSave() }
    StoryButton("Watch again", false, Modifier.fillMaxWidth(), onAgain)
}

/** how far along it is, and the few buttons over the page */
@Composable
private fun Chrome(pages: List<YearPage>, at: Int, gone: () -> Float, tv: Boolean, muted: Boolean, onMute: () -> Unit, onShare: () -> Unit, onClose: () -> Unit) = Column(
    Modifier.fillMaxWidth().then(if (tv) Modifier.padding(horizontal = 48.dp, vertical = 27.dp) else Modifier.safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp)),
) {
    Canvas(Modifier.fillMaxWidth().height(3.dp).semantics { contentDescription = "Page ${at + 1} of ${pages.size}" }) {
        val gap = 3.dp.toPx()
        val w = (size.width - gap * (pages.size - 1)) / pages.size
        val round = CornerRadius(size.height / 2)
        for (i in pages.indices) {
            val x = i * (w + gap)
            drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(x, 0f), Size(w, size.height), round)
            val k = if (i < at) 1f else if (i == at) gone() else 0f
            if (k > 0f) drawRoundRect(Color.White, Offset(x, 0f), Size(w * k, size.height), round)
        }
    }
    if (!tv) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
        Text(pages.first().title, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 4.dp))
        Knob(if (muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp, if (muted) "Turn the sound on" else "Turn the sound off", onMute)
        if (pages[at] !is YearPage.Card) Knob(Icons.Default.IosShare, "Share this page", onShare)
        Knob(Icons.Default.Close, "Close", onClose)
    }
}

@Composable
private fun Knob(icon: ImageVector, label: String, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = label, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center,
) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(21.dp)) }

/** left and right turn the page, and ok on a page without buttons too */
private fun remote(key: Key, down: Boolean, onNext: () -> Unit, onBack: () -> Unit): Boolean {
    val act = when (key) {
        Key.DirectionRight, Key.DirectionCenter, Key.Enter, Key.MediaNext -> onNext
        Key.DirectionLeft, Key.MediaPrevious -> onBack
        else -> return false
    }
    if (down) act()
    return true
}

/** a tap on the right goes on, on the left goes back, a finger that stays holds the page, down closes it */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.touches(onHold: (Boolean) -> Unit, onNext: () -> Unit, onBack: () -> Unit, onClose: () -> Unit) = awaitEachGesture {
    // a button's own press isn't for the page
    val down = awaitFirstDown()
    onHold(true)
    var up: PointerInputChange? = null
    try {
        while (up == null) {
            val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if (c.isConsumed) break
            if (!c.pressed) up = c
        }
    } finally {
        onHold(false)
    }
    val end = up ?: return@awaitEachGesture
    val way = end.position - down.position
    val far = 56.dp.toPx()
    when {
        way.y > far * 1.6f && way.y > abs(way.x) * 1.4f -> onClose()
        abs(way.x) > far && abs(way.x) > abs(way.y) -> if (way.x < 0) onNext() else onBack()
        way.getDistance() < viewConfiguration.touchSlop && end.uptimeMillis - down.uptimeMillis < 260 -> if (down.position.x < size.width * 0.3f) onBack() else onNext()
    }
}
