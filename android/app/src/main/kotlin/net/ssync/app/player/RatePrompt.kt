package net.ssync.app.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.AlbumListen
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.PROMPT_KINDS
import net.ssync.player.RateLinks
import net.ssync.player.RateMeta
import net.ssync.player.RatePromptAnswer
import net.ssync.player.StarMath

/*
 * "rate it?": a small card after a film, an episode, a book, a podcast
 * episode, a youtube video or a whole album was played through. never a
 * modal and never over the player: it waits until the player is closed,
 * fades by itself after 30 seconds nobody's using it, "Not now" closes it, "Don't ask me" turns it off (the
 * switch in Settings puts it back). the server decides whether to ask
 * (played through, not rated, once per title, never the guest), the same
 * way on every screen.
 */

/** a card nobody's using goes after this long (PromptLife holds it while they are) */
const val RATE_PROMPT_MS = net.ssync.player.PROMPT_LIFE_MS

object RatePrompts {
    var asked by mutableStateOf<RatePromptAnswer?>(null)
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val heardTracks = LinkedHashSet<String>()

    /** something finished and the server has it saved as played through */
    fun finished(api: PlayerApiClient, item: ActivePlayable) {
        if (item.itemType !in PROMPT_KINDS || item.itemType == "album") return
        if (item.isLiveGuide) return
        // the player asked already, at the credits or the end (RateAtEnd.kt)
        if (net.ssync.player.EndRating.askedAtEnd(item.itemType, item.itemId)) return
        ask(api, item.itemType, item.itemId, RateLinks.meta(item.itemType, item.itemId, item.title, item.subtitle, null, item.parentId))
    }

    /** its album, unless it plays as part of a playlist, a mix, a radio or a shuffle */
    internal fun playedAlbum(item: ActivePlayable): String? = item.parentId?.takeIf {
        item.playlistId == null && item.mixKey == null && item.added == null && item.shuffle == null
    }

    /** a song played to its end: its album may just have been listened through */
    fun trackEnded(api: PlayerApiClient, item: ActivePlayable, queue: List<ActivePlayable>) {
        if (item.itemType != "track") return
        heardTracks.add(item.itemId)
        while (heardTracks.size > 400) heardTracks.remove(heardTracks.first())
        val songs = queue.filter { it.itemType == "track" }.map { AlbumListen.Song(it.itemId, playedAlbum(it)) }
        val album = AlbumListen.finished(heardTracks, AlbumListen.Song(item.itemId, playedAlbum(item)), songs) ?: return
        ask(api, "album", album, RateMeta(href = "/player/music/album/$album"))
    }

    // a book's position saves every 15s once it's past the end: one ask a minute is plenty
    private val askedAt = LinkedHashMap<String, Long>()

    private fun ask(api: PlayerApiClient, kind: String, id: String, meta: RateMeta) {
        val key = "$kind:$id"
        val now = System.currentTimeMillis()
        if (now - (askedAt[key] ?: 0L) < 60_000L) return
        askedAt[key] = now
        while (askedAt.size > 300) askedAt.remove(askedAt.keys.first())
        scope.launch {
            val got = api.ratings.prompt(kind, id, meta)
            if (got.ask) asked = got
        }
    }

    fun dismiss() {
        asked = null
    }

    /** "Don't ask me": off for good, on every screen */
    fun neverAsk(api: PlayerApiClient) {
        asked = null
        scope.launch {
            if (api.saveSocialPrefs(ratePrompt = false) is MusicApiResult.Success) SocialHub.setRatePrompt(false)
            else RatingsHub.say("Couldn't save that.")
        }
    }
}

/**
 * drawn once by the shell, over the pages and under nothing that plays: it
 * stays out while a video is open or the now playing sheet is up
 */
@Composable
fun RatePromptHost(api: PlayerApiClient, coordinator: PlaybackCoordinator, onNavigate: (PlayerDestination) -> Unit) {
    val asked = RatePrompts.asked
    val playerUp = (coordinator.showVideoOverlay && !coordinator.isVideoMinimized) || coordinator.showAudioSheet
    val isTv = LocalIsTv.current
    AnimatedVisibility(
        visible = asked != null && !playerUp,
        enter = fadeIn() + slideInVertically { -it / 2 },
        exit = fadeOut() + slideOutVertically { -it / 2 },
    ) {
        val a = asked ?: return@AnimatedVisibility
        Box(
            Modifier.fillMaxWidth().statusBarsPadding().padding(top = if (isTv) 20.dp else 8.dp, end = if (isTv) 28.dp else 12.dp, start = 12.dp),
            contentAlignment = if (isTv) Alignment.TopEnd else Alignment.TopCenter,
        ) {
            RatePromptCard(api, a, onNavigate)
        }
    }
}

@Composable
private fun RatePromptCard(api: PlayerApiClient, a: RatePromptAnswer, onNavigate: (PlayerDestination) -> Unit) {
    val isTv = LocalIsTv.current
    val focusManager = LocalFocusManager.current
    val target = remember(a) { RateTarget(a.itemType, a.itemId, RateMeta(a.title, a.subtitle, a.artwork, a.href)) }
    var rated by remember(a) { mutableStateOf<Double?>(null) }
    var hasFocus by remember { mutableStateOf(false) }
    // 30 seconds unless someone's using it (focus inside, a finger on it): the
    // clock holds and carries on from where it was. running out is "not now",
    // the server asks once per title. once rated, a moment to see it took
    val life = remember(a) { net.ssync.player.PromptLives.of("${a.itemType}:${a.itemId}") }
    LaunchedEffect(a, rated) {
        if (rated != null) {
            delay(6_000L)
        } else {
            life.start()
            while (!life.expired()) delay(250L)
        }
        if (hasFocus) focusManager.moveFocus(FocusDirection.Down)
        RatePrompts.dismiss()
    }
    val close: () -> Unit = {
        // a focused card going away would drop focus into the page's first card
        if (hasFocus) focusManager.moveFocus(FocusDirection.Down)
        RatePrompts.dismiss()
    }
    val open: () -> Unit = {
        close()
        TitleLinks.open(a.href, onNavigate)
    }
    Row(
        Modifier
            .widthIn(max = if (isTv) 440.dp else 420.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF1C1D28), Color(0xFF0E0F16))))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(20.dp))
            .onFocusChanged {
                hasFocus = it.hasFocus
                if (it.hasFocus) life.hold("focus") else life.release("focus")
            }
            .holdWhileTouched(life)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.Back) { close(); true } else false
            }
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp, if (a.itemType in setOf("album", "track", "audiobook", "podcast_episode")) 56.dp else 80.dp).clip(RoundedCornerShape(10.dp))) {
            SoulSyncArtwork(url = api.artwork.resolve(a.artwork), contentDescription = null, fallbackIcon = Icons.Default.Star, modifier = Modifier.matchParentSize())
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // always what just finished, by name: never read as the page you're on
            Text(
                (if (rated != null) "Thanks" else "You just finished") + (a.subtitle?.let { " · $it" } ?: ""),
                color = SoulSyncColors.TextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (rated != null) "You gave ${a.title} ${StarMath.text(rated)}" else "Rate ${a.title}?",
                color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).clickable(enabled = !isTv && a.href != null, onClick = open),
            )
            StarPicker(
                value = rated,
                onChange = { v ->
                    rated = v
                    if (v != null) RatingsHub.rate(api, target, v, waitMs = if (isTv) 900L else 250L)
                },
                size = if (isTv) 24.dp else 26.dp,
                label = "Rate ${a.title}",
            )
            PromptLinks(rated != null, a.href != null, onReview = open, onNotNow = close, onNever = {
                if (hasFocus) focusManager.moveFocus(FocusDirection.Down)
                RatePrompts.neverAsk(api)
            })
        }
        Icon(
            Icons.Default.Close, contentDescription = "Close", tint = SoulSyncColors.TextSecondary,
            modifier = Modifier.size(28.dp).clip(CircleShape).dpadFocusable(CircleShape).clickable(onClick = close).padding(5.dp),
        )
    }
}

@Composable
private fun PromptLinks(rated: Boolean, hasPage: Boolean, onReview: () -> Unit, onNotNow: () -> Unit, onNever: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (rated) {
            if (hasPage) PromptLink("Write a review", onReview)
        } else {
            PromptLink("Not now", onNotNow)
            PromptLink("Don't ask me", onNever)
        }
    }
}

@Composable
private fun PromptLink(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = SoulSyncColors.TextSoft,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .dpadFocusable(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}
