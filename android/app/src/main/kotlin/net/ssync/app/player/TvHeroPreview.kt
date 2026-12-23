package net.ssync.app.player

import android.content.Context
import android.net.ConnectivityManager
import android.os.SystemClock
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.delay
import net.ssync.player.HeroPreviewGate
import net.ssync.player.HeroPreviewPlan
import net.ssync.player.HeroPreviewRules
import net.ssync.player.HeroSource
import net.ssync.player.MediaKeys
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.StartIntent
import net.ssync.pairing.theme.SoulSyncColors
import okhttp3.OkHttpClient

/**
 * the tv home's hero preview (approved Dec 16): rest on a movie, show or
 * episode for a second and a half and a muted clip plays in the spotlight's
 * art, the 30 s before where you are, "Previously" (the end of the last
 * episode) or the trailer, as GET /api/player/preview says
 * (net.ssync.player.HeroPreview). Play carries on from the moment shown.
 *
 * kept out of TvSpotlightHome (the ART compile limit on the Shield): home
 * calls [rememberTvHeroPreview], tells it which card took focus
 * ([TvHeroPreviewState.onFocus]), draws [TvHeroPreviewLayer] over the
 * backdrop and hangs [tvHeroPreviewHost] on its shelves.
 *
 * a clip plays as the file is: one the playable answer would convert is
 * skipped (the art stays). the exception is a card in Continue Watching (a
 * 4K AV1 youtube download the Shield can't decode): just its clip, converted
 * at 720p (HeroPreviewRules.mayConvert). the server refuses that while a
 * game streams or the converter is full, and gives its slot to anyone who
 * presses Play; letting the player go closes the stream, which ends ffmpeg.
 */
@Stable
internal class TvHeroPreviewState {
    val gate = HeroPreviewGate()

    /** bumps on every gate change: the rest restarts */
    var epoch by mutableIntStateOf(0)
        private set

    var card: TvSpotlightCard? = null
        private set

    /** the home row the focused card is in (TvSpotlightShelf.id) */
    var rowId: String? = null
        private set

    /** this tv's preview screen (ps=): the server stops its last converted clip when the next starts */
    val screenId: String = "hero-" + java.util.UUID.randomUUID().toString().replace("-", "").take(12)

    /** the plan of the clip on screen */
    var plan by mutableStateOf<HeroPreviewPlan?>(null)

    /** non-null while a player is up (loading, playing or fading out) */
    var source by mutableStateOf<HeroSource?>(null)

    /** its first frame is up */
    var shown by mutableStateOf(false)

    /** fading back to the art; the player goes once the fade is done */
    var fading by mutableStateOf(false)

    internal var player: ExoPlayer? = null

    /** Play's down started the title: its up is taken too */
    internal var swallowUp = false
    private val plans = HashMap<String, HeroPreviewPlan>()

    private fun now() = SystemClock.elapsedRealtime()

    private fun stop() {
        if (source != null) fading = true
        epoch++
    }

    /** a card took focus (immediately, before the spotlight settles), in row [rowId] */
    fun onFocus(card: TvSpotlightCard, rowId: String? = null) {
        this.card = card
        this.rowId = rowId
        val target = targetOf(card)
        gate.focus(target?.let { "${it.first}:${it.second}" }, now())
        stop()
    }

    fun leave() {
        gate.leave()
        stop()
    }

    fun back() {
        gate.back(now())
        epoch++
    }

    fun moved() {
        gate.moved(now())
        stop()
    }

    fun ended() {
        gate.ended()
        stop()
    }

    /** drop the player at once (Play: the Shield's decoder must be free before the real player's) */
    fun releaseNow() {
        gate.leave()
        player?.let { p ->
            runCatching { p.stop() }
            runCatching { p.release() }
        }
        player = null
        source = null
        shown = false
        fading = false
        epoch++
    }

    /** the moment on screen, on the clip's item's own clock; null when none shows */
    fun shownMs(): Long? {
        val p = player ?: return null
        val src = source ?: return null
        if (!shown || src.isTrailer) return null
        return src.startMs + p.currentPosition.coerceAtLeast(0L)
    }

    fun canPlay(): Boolean = source != null && shown && !fading && plan?.play != null

    internal suspend fun planFor(key: String, fetch: suspend () -> HeroPreviewPlan?): HeroPreviewPlan? {
        plans[key]?.let { return it }
        val got = fetch() ?: return null
        // a resume point moves as people watch: keep the answer for this visit to home only
        if (plans.size > 60) plans.clear()
        plans[key] = got
        return got
    }

    fun forget(key: String) {
        plans.remove(key)
    }

    companion object {
        fun targetOf(card: TvSpotlightCard): Pair<String, String>? =
            HeroPreviewRules.target(card.detailKind, card.detailId, card.previewEpisodeId, card.previewYoutubeId)
    }
}

@Composable
internal fun rememberTvHeroPreview(): TvHeroPreviewState = remember { TvHeroPreviewState() }

/** is the network this tv is on metered (a phone's hotspot, mobile data) */
private fun isMetered(context: Context): Boolean = runCatching {
    (context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.isActiveNetworkMetered ?: false
}.getOrDefault(false)

/**
 * the shelves: focus leaving them (the sidebar, the bell) stops the clip and
 * coming back rests again; a row scrolling stops it; Play / Play-Pause on
 * the remote, while a clip shows, plays the title from the moment shown.
 * the key is only taken while a clip shows, so it still reaches the music
 * player the rest of the time.
 */
internal fun Modifier.tvHeroPreviewHost(state: TvHeroPreviewState, onPlay: () -> Boolean): Modifier = this
    // coming back is a card taking focus again (onFocus); leaving is here
    .onFocusChanged { f -> if (!f.hasFocus) state.leave() }
    .onPreviewKeyEvent { ev ->
        val code = ev.nativeKeyEvent.keyCode
        if (!MediaKeys.isPlayPauseKey(code) || code == android.view.KeyEvent.KEYCODE_MEDIA_PAUSE) return@onPreviewKeyEvent false
        when (ev.type) {
            KeyEventType.KeyDown -> (state.canPlay() && onPlay()).also { state.swallowUp = it }
            else -> state.swallowUp.also { state.swallowUp = false }
        }
    }

/** a row on home that isn't the hero's (Sent to you, Reviewed): focus there stops the clip */
internal fun Modifier.tvHeroPreviewElsewhere(state: TvHeroPreviewState): Modifier =
    this.onFocusChanged { f -> if (f.hasFocus) state.leave() }

/** Play from the hero: the title, from where the clip is (resume) or the top */
internal fun TvHeroPreviewState.play(api: PlayerApiClient, coordinator: PlaybackCoordinator): Boolean {
    val plan = plan ?: return false
    val play = plan.play ?: return false
    val card = card ?: return false
    val startMs = HeroPreviewRules.playStartMs(plan, shownMs())
    releaseNow()
    coordinator.playVideo(
        ActivePlayable(
            itemType = play.itemType,
            itemId = play.itemId,
            title = card.title,
            subtitle = card.subtitle.orEmpty(),
            artworkUrl = card.posterUrl,
            streamUrl = api.streamUrl(play.itemType, play.itemId),
            isVideo = true,
            resumePositionMs = startMs,
            // a position as given is a hand-off (ResumeRules): it plays there, no ask
            startIntent = if (startMs > 0L) StartIntent.AUTO else StartIntent.START_OVER,
        ),
    )
    return true
}

/**
 * the clip itself, over the spotlight's backdrop and under its feathering
 * (same box: top-right, 76% x 68%). it fades in on its first frame and back
 * to the art when it stops.
 */
@OptIn(UnstableApi::class)
@Composable
internal fun TvHeroPreviewLayer(
    state: TvHeroPreviewState,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    shelves: LazyListState,
    topRow: LazyListState,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs by PlayerDevicePrefs.state.collectAsState()
    val setting = prefs.homePreviews

    // the app in the background, a video or the screensaver over home: stop
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> state.leave()
                Lifecycle.Event.ON_RESUME -> state.back()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            state.releaseNow()
        }
    }
    val covered = coordinator.showVideoOverlay || Screensaver.open
    LaunchedEffect(covered) {
        if (covered) state.releaseNow() else state.back()
    }
    // a row moving under the card
    LaunchedEffect(shelves, topRow) {
        snapshotFlow { shelves.isScrollInProgress || topRow.isScrollInProgress }
            .collect { state.moved() }
    }

    // the rest, then the plan, then the clip
    LaunchedEffect(state.epoch, setting) {
        if (covered) return@LaunchedEffect
        val wait = state.gate.waitMs(SystemClock.elapsedRealtime()) ?: return@LaunchedEffect
        if (!HeroPreviewRules.mayStart(setting, isMetered(context))) return@LaunchedEffect
        delay(wait)
        if (!state.gate.due(SystemClock.elapsedRealtime())) return@LaunchedEffect
        val card = state.card ?: return@LaunchedEffect
        val rowId = state.rowId
        val target = TvHeroPreviewState.targetOf(card) ?: return@LaunchedEffect
        val key = "${target.first}:${target.second}"
        val plan = state.planFor(key) {
            (api.fetchHeroPreview(target.first, target.second) as? MusicApiResult.Success)?.data
        }
        val source = plan?.let { p ->
            val clip = p.clip
            if (HeroPreviewRules.isClip(p.mode)) {
                if (clip == null) return@let null
                // direct play first: the same ask the player makes, with this device's abilities
                val caps = net.ssync.player.DeviceCaps.of(context)
                val res = api.fetchPlayable(clip.itemType, clip.itemId, caps = caps)
                val d = (res as? MusicApiResult.Success)?.data
                val direct = d != null && !d.needsTranscode
                // it converts: only a Continue Watching card asks for the 720p converter
                val convertUrl = if (d != null && !direct && HeroPreviewRules.mayConvert(p, rowId)) {
                    val c = api.fetchPlayable(clip.itemType, clip.itemId, quality = HeroPreviewRules.CONVERT_QUALITY, caps = caps)
                    (c as? MusicApiResult.Success)?.data?.takeIf { it.needsTranscode }?.url
                } else {
                    null
                }
                HeroPreviewRules.source(p, api.baseUrl, d?.url, clipDirect = direct, rowId = rowId,
                    convertUrl = convertUrl, screenId = state.screenId)
            } else {
                HeroPreviewRules.source(p, api.baseUrl, null, clipDirect = false)
            }
        }
        if (plan == null || source == null) {
            state.ended()
            return@LaunchedEffect
        }
        state.gate.started()
        state.fading = false
        state.shown = false
        state.plan = plan
        state.source = source
    }

    // a stopped clip fades, then lets its player go
    LaunchedEffect(state.fading) {
        if (!state.fading) return@LaunchedEffect
        delay(HeroPreviewRules.FADE_OUT_MS)
        state.source = null
        state.shown = false
        state.fading = false
    }

    Box(modifier = modifier) {
        val src = state.source
        if (src != null) {
            HeroClipPlayer(
                source = src,
                client = api.pinnedAuthenticatedClient,
                visible = state.shown && !state.fading,
                onPlayer = { state.player = it },
                onFirstFrame = { state.shown = true },
                onEnded = { state.ended() },
            )
            val label = state.plan?.label
            if (!label.isNullOrBlank()) {
                HeroPreviewLabel(label, visible = state.shown && !state.fading)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.HeroPreviewLabel(text: String, visible: Boolean) {
    val a by animateFloatAsState(if (visible) 1f else 0f, tween(if (visible) 450 else 240), label = "heroLabel")
    Box(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(top = 64.dp, end = 28.dp)
            .alpha(a)
            .clip(RoundedCornerShape(999.dp))
            .background(Color.Black.copy(alpha = 0.38f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun HeroClipPlayer(
    source: HeroSource,
    client: OkHttpClient,
    visible: Boolean,
    onPlayer: (ExoPlayer?) -> Unit,
    onFirstFrame: () -> Unit,
    onEnded: () -> Unit,
) {
    val context = LocalContext.current
    val latestFirstFrame by rememberUpdatedState(onFirstFrame)
    val latestEnded by rememberUpdatedState(onEnded)
    val player = remember(source) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(client)))
            .setLoadControl(PlayerMemory.previewLoad())
            .build()
            .apply {
                volume = 0f
                // muted, so the sound isn't even decoded (no audio focus taken, music keeps playing)
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
                    .build()
                val item = MediaItem.Builder().setUri(source.url)
                // a converted clip starts at the clip and the server ends it there
                if (!source.isTrailer && !source.converted) {
                    item.setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(source.startMs)
                            .setEndPositionMs(source.endMs ?: C.TIME_END_OF_SOURCE)
                            .build(),
                    )
                }
                setMediaItem(item.build())
                prepare()
                playWhenReady = true
            }
    }
    // a fire tv: the fade that ends a clip isn't drawn off screen, so it stops here.
    // back home, focus starts a new one
    FreeDecoderWhenAway(player, onReturn = {})
    var texture by remember(source) { mutableStateOf<TextureView?>(null) }
    DisposableEffect(player) {
        onPlayer(player)
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                latestFirstFrame()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) latestEnded()
            }

            override fun onPlayerError(error: PlaybackException) {
                latestEnded()
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val tv = texture ?: return
                if (videoSize.width <= 0 || videoSize.height <= 0 || tv.width <= 0 || tv.height <= 0) return
                // centre crop, as the backdrop is drawn
                val viewRatio = tv.width.toFloat() / tv.height.toFloat()
                val videoRatio = videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio / videoSize.height.toFloat()
                val sx = if (videoRatio > viewRatio) videoRatio / viewRatio else 1f
                val sy = if (videoRatio > viewRatio) 1f else viewRatio / videoRatio
                val m = android.graphics.Matrix()
                m.setScale(sx, sy, tv.width / 2f, tv.height / 2f)
                tv.setTransform(m)
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            texture?.let { runCatching { player.clearVideoTextureView(it) } }
            runCatching { player.release() }
            onPlayer(null)
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(if (visible) 450 else HeroPreviewRules.FADE_OUT_MS.toInt()),
        label = "heroClip",
    )
    AndroidView(
        factory = { ctx ->
            TextureView(ctx).also { tv ->
                texture = tv
                player.setVideoTextureView(tv)
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .alpha(alpha),
    )
}

// Player settings > Home previews (TV only): off, Wi-Fi only (the
// default: a metered connection skips them) or always
@Composable
internal fun HomePreviewsSetting(selected: String, onSelect: (String) -> Unit) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Home previews",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Rest on a title on Home and a muted clip plays: where you left off, Previously, or the trailer.",
                color = SoulSyncColors.TextSecondary,
                fontSize = 12.sp,
            )
        }
        SegmentedPillRow(
            options = listOf(
                HeroPreviewRules.SETTING_OFF to "Off",
                HeroPreviewRules.SETTING_UNMETERED to "Wi-Fi only",
                HeroPreviewRules.SETTING_ALWAYS to "Always",
            ),
            selected = HeroPreviewRules.cleanSetting(selected),
            onSelect = onSelect,
        )
    }
}
