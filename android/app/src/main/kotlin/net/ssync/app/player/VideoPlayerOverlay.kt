package net.ssync.app.player

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.AddReaction
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.player.AudioDelay
import net.ssync.player.AudioDelaySteps
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.HlsQualityOption
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.TrickplayManifest
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ssync.player.SubtitleCandidate
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.roundToInt

private val VIDEO_SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
private val SUB_LANGS = listOf("en", "es", "fr", "de", "it", "pt", "ja", "ko", "zh", "nl", "pl", "ru")

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerOverlay(
    item: ActivePlayable,
    api: PlayerApiClient,
    pinnedHttpClient: OkHttpClient,
    minimized: Boolean = false,
    castConnected: Boolean = false,
    onOpenCast: (() -> Unit)? = null,
    onOpenChannel: ((String) -> Unit)? = null,
    onMinimize: ((positionMs: Long, durationMs: Long) -> Unit)? = null,
    onExpand: (() -> Unit)? = null,
    onLeaveParty: (() -> Unit)? = null,
    nextVideoTitle: String? = null,
    onVideoEnded: (() -> Unit)? = null,
    onSurfChannel: ((delta: Int) -> Unit)? = null,
    /** a position saved while it plays (every 30s and on pause) */
    onSaveProgress: ((positionMs: Long, durationMs: Long) -> Unit)? = null,
    /** another item from the panel under the picture (an episode of this season) */
    onPlayItem: ((ActivePlayable) -> Unit)? = null,
    /** a page opened from the panel under the picture: the video tucks away first */
    onOpenPage: ((PlayerDestination) -> Unit)? = null,
    onClose: (positionMs: Long, durationMs: Long) -> Unit,
) {
    val context = LocalContext.current
    val isTv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(context) { PlayerDevicePrefs.init(context) }
    val displayPrefs by PlayerDevicePrefs.state.collectAsState()
    val resizeMode = when (displayPrefs.pictureFit) {
        "fill" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        "stretch" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    }
    val dimAlpha = (1f - displayPrefs.brightness).coerceIn(0f, 0.85f)

    val isRemoteStream = remember(item.streamUrl) {
        item.streamUrl.startsWith("http://", ignoreCase = true) ||
            item.streamUrl.startsWith("https://", ignoreCase = true)
    }

    // Single reused ExoPlayer instance with decoder fallback enabled:
    // - Prevents Tegra/Shield TV hardware MediaCodec deadlocks & crashes when transitioning
    //   between Guide commercials and shows (never creates a 2nd decoder before releasing the 1st).
    // - Enables software decoder fallback for audio/mpeg (MP2/MP3) Guide tracks when hardware
    //   audio decoders reject mid-stream frames.
    val exoPlayer = remember {
        val dataSourceFactory = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(pinnedHttpClient))
        val renderersFactory = androidx.media3.exoplayer.DefaultRenderersFactory(context)
            .setEnableDecoderFallback(true)
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }
    val latestItem by androidx.compose.runtime.rememberUpdatedState(item)
    val latestOnVideoEnded by androidx.compose.runtime.rememberUpdatedState(onVideoEnded)
    val latestOnClose by androidx.compose.runtime.rememberUpdatedState(onClose)

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var positionMs by remember(item.streamUrl) { mutableLongStateOf(item.resumePositionMs.coerceAtLeast(0L)) }
    var durationMs by remember(item.streamUrl) { mutableLongStateOf(item.durationMs.coerceAtLeast(0L)) }

    // the social layer: reactions at moments, others' floating up as they
    // pass, the heat on the seek bar, and sending this moment to someone.
    // a watch party has its own live reactions; the guide and trailers none
    val socialPlayback = if (item.partyId.isNullOrBlank() && !item.isLiveGuide && item.itemType != "trailer") {
        rememberSocialPlayback(api, item.itemType, item.itemId, durationMs)
    } else null
    // skip intro, recap and credits, from the server's markers (Settings > Playback)
    var skipMarkers by remember(item.itemType, item.itemId) { mutableStateOf<List<net.ssync.player.VideoMarker>>(emptyList()) }
    LaunchedEffect(item.itemType, item.itemId) {
        if (item.itemType != "trailer") SkipSitting.videosStarted++
        if (item.itemType in setOf("movie", "episode") && !item.isLiveGuide) {
            skipMarkers = (api.fetchMarkers(item.itemType, item.itemId) as? MusicApiResult.Success)?.data.orEmpty()
        }
    }
    val playerSettings = LocalPlayerSettings.current
    var reactOpen by remember(item.streamUrl) { mutableStateOf(false) }
    var reactPoke by remember { mutableStateOf(0) }
    var shareMomentAt by remember { mutableStateOf<Double?>(null) }
    var resumeAfterShare by remember { mutableStateOf(false) }
    val socialHaptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    LaunchedEffect(socialPlayback) {
        val sp = socialPlayback ?: return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { positionMs to isPlaying }.collect { (p, playing) -> sp.tick(p, playing) }
    }
    // the tray tucks itself away after a few quiet seconds on a phone. on a
    // tv it holds the focus, so it stays until Back (or Up past it)
    LaunchedEffect(reactOpen, reactPoke) {
        if (reactOpen && !isTv) {
            kotlinx.coroutines.delay(5_000L)
            reactOpen = false
        }
    }
    var usingTranscode by remember(item.streamUrl) { mutableStateOf(false) }
    var transcodeOffsetMs by remember(item.streamUrl) { mutableLongStateOf(0L) }
    var selectedQuality by remember(item.streamUrl) { mutableStateOf("direct") } // "direct" | "original" | "1080p" | ...
    var activeHlsSessionId by remember(item.streamUrl) { mutableStateOf<String?>(null) }
    var hlsQualities by remember(api.baseUrl) { mutableStateOf<List<HlsQualityOption>>(emptyList()) }
    var trickplayManifest by remember(item.streamUrl, item.itemType, item.itemId) { mutableStateOf<TrickplayManifest?>(null) }
    val trickplayBitmaps = remember(item.streamUrl, item.itemType, item.itemId) {
        android.util.LruCache<Int, android.graphics.Bitmap>(4)
    }
    val transcodeScreenId = remember(item.streamUrl) {
        "and-" + java.util.UUID.randomUUID().toString().replace("-", "").take(12)
    }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }
    var showHud by remember { mutableStateOf(true) }
    var hudPoke by remember { mutableStateOf(0) }
    // picture in picture on a phone: leaving the app with a video playing
    // shrinks it to a window (MainActivity.onUserLeaveHint), just the picture
    val inPip = PipState.inPip
    DisposableEffect(isTv, minimized, isPlaying) {
        PipState.canEnter = !isTv && !minimized && isPlaying
        onDispose { PipState.canEnter = false }
    }
    LaunchedEffect(inPip) { if (inPip) showHud = false }
    // "play on": a phone driving this screen through the server (RemotePlay)
    LaunchedEffect(exoPlayer) {
        RemoteVideoBus.commands.collect { (action, ms) ->
            when (action) {
                "play" -> exoPlayer.play()
                "pause" -> exoPlayer.pause()
                "toggle" -> if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                "seek" -> exoPlayer.seekTo(ms.coerceAtLeast(0L))
                "seek_by" -> exoPlayer.seekTo((exoPlayer.currentPosition + ms).coerceAtLeast(0L))
                "stop" -> latestOnClose(exoPlayer.currentPosition, exoPlayer.duration.coerceAtLeast(0L))
            }
        }
    }
    var speedIndex by remember { mutableStateOf(1) }
    var showTracksSheet by remember { mutableStateOf(false) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var hasRenderedFirstFrame by remember(item.streamUrl) { mutableStateOf(false) }

    val canTranscode = item.itemType == "movie" || item.itemType == "episode" || item.itemType == "youtube" || item.itemType == "home"

    // audio sync: kept per file on this device, played through the server's
    // converter (exoplayer can't move the sound). the web player does the same
    val canAudioSync = isRemoteStream && canTranscode
    val audioDelays = remember { audioDelayStore(context) }
    var playingFileId by remember(item.streamUrl) { mutableStateOf<String?>(null) }
    var fileNeedsServer by remember(item.streamUrl) { mutableStateOf(false) }
    var audioDelayMs by remember(item.streamUrl) { mutableIntStateOf(0) }
    // the picked audio track by its number among the file's audio (the
    // converter's audio=, ffmpeg 0:a:N). exoplayer lists a file's audio in the
    // same order, so a pick in direct play carries over and back
    var audioIndex by remember(item.streamUrl) { mutableIntStateOf(0) }
    var directAudioPending by remember(item.streamUrl) { mutableStateOf(false) }

    fun effectivePositionMs(): Long {
        val raw = exoPlayer.currentPosition.coerceAtLeast(0L)
        return when {
            usingTranscode -> transcodeOffsetMs + raw
            raw == 0L && item.resumePositionMs > 0L && !hasRenderedFirstFrame -> item.resumePositionMs
            else -> raw
        }
    }

    fun effectiveDurationMs(): Long {
        val exoDur = exoPlayer.duration
        return when {
            !usingTranscode && exoDur > 0L -> exoDur
            durationMs > 0L -> durationMs
            exoDur > 0L -> exoDur
            else -> 0L
        }
    }

    // the last start still asking the server where it lands: a newer seek replaces it
    var transcodeStartJob by remember(item.streamUrl) { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun startTranscodeAt(targetMs: Long) {
        val clamped = targetMs.coerceAtLeast(0L).let {
            if (durationMs > 0L) it.coerceAtMost((durationMs - 1000L).coerceAtLeast(0L)) else it
        }
        usingTranscode = true
        transcodeOffsetMs = clamped
        positionMs = clamped
        playbackError = null
        isBuffering = true
        exoPlayer.stop()
        transcodeStartJob?.cancel()
        transcodeStartJob = scope.launch {
            // seek steps come in bursts (holding skip, a scrub): wait for them to
            // settle so only the last one reaches the server. each start used to
            // go out, about a dozen restarts at once, 20s apiece (Nov 28 log)
            if (clamped > 500L) kotlinx.coroutines.delay(450L)
            // a copied picture starts on the keyframe before the asked time, often
            // seconds early: the server says where, so the clock, the progress bar
            // and the subtitles match the picture (the web player does the same)
            var startSec = clamped / 1000.0
            // a delay can ride a picked quality (hls has no delay, so it comes here)
            val transcodeQuality = if (audioDelayMs != 0 && selectedQuality != "direct") selectedQuality else "original"
            if (clamped > 500L) {
                val point = api.transcodeStart(
                    item.itemType, item.itemId, startSec, quality = transcodeQuality, part = item.part,
                    delayMs = audioDelayMs, audioIndex = audioIndex,
                )
                if (point != null) {
                    startSec = point.seek
                    transcodeOffsetMs = (point.start * 1000.0).toLong()
                    positionMs = transcodeOffsetMs
                }
            }
            val url = api.transcodeUrl(
                itemType = item.itemType,
                itemId = item.itemId,
                startSec = startSec,
                screenId = transcodeScreenId,
                quality = transcodeQuality,
                part = item.part,
                delayMs = audioDelayMs,
                audioIndex = audioIndex,
            )
            exoPlayer.setMediaItem(MediaItem.fromUri(url))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    LaunchedEffect(item.streamUrl, item.itemType, item.itemId) {
        playbackError = null
        isBuffering = true
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        if (!isRemoteStream) {
            exoPlayer.setMediaItem(MediaItem.fromUri(item.streamUrl))
            if (item.resumePositionMs > 0L) {
                exoPlayer.seekTo(item.resumePositionMs)
            }
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            return@LaunchedEffect
        }
        if (canTranscode) {
            val res = api.fetchPlayable(item.itemType, item.itemId, part = item.part)
            if (res is MusicApiResult.Success) {
                val decision = res.data
                if (decision.durationMs > 0L && (durationMs <= 0L || decision.needsTranscode)) {
                    durationMs = decision.durationMs
                }
                playingFileId = decision.fileId
                fileNeedsServer = decision.needsTranscode
                audioDelayMs = audioDelays.load(AudioDelay.key(decision.fileId, item.itemType, item.itemId))
                if (decision.needsTranscode || audioDelayMs != 0) {
                    startTranscodeAt(item.resumePositionMs)
                    return@LaunchedEffect
                }
            }
        }
        val isHlsUrl = item.streamUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
        if (item.itemType == "live_tv" && isHlsUrl) {
            // Wait briefly for the server's live HLS relay to write the first stream.m3u8
            withContext(Dispatchers.IO) {
                repeat(25) {
                    val ok = runCatching {
                        val req = Request.Builder().url(item.streamUrl).head().build()
                        pinnedHttpClient.newCall(req).execute().use { it.isSuccessful }
                    }.getOrDefault(false)
                    if (ok) return@withContext
                    delay(200L)
                }
            }
        }
        val mediaItem = if (isHlsUrl) {
            MediaItem.Builder().setUri(item.streamUrl).setMimeType(MimeTypes.APPLICATION_M3U8).build()
        } else {
            MediaItem.fromUri(item.streamUrl)
        }
        exoPlayer.setMediaItem(mediaItem)
        if (item.resumePositionMs > 0L) {
            exoPlayer.seekTo(item.resumePositionMs)
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    // Load HLS VOD quality options and Trickplay seek thumbnail manifest in parallel
    LaunchedEffect(api.baseUrl, item.itemType, item.itemId, isRemoteStream) {
        if (!isRemoteStream || !canTranscode) return@LaunchedEffect
        val idInt = item.itemId.toIntOrNull()
        if (hlsQualities.isEmpty()) {
            (api.fetchHlsCapabilities() as? MusicApiResult.Success)?.let {
                hlsQualities = it.data.qualities
            }
        }
        if (idInt != null && (item.itemType == "movie" || item.itemType == "episode")) {
            (api.fetchTrickplay(item.itemType, idInt) as? MusicApiResult.Success)?.let {
                trickplayManifest = it.data
            }
        }
    }

    // Real Live TV session heartbeat + clean leave on close
    LaunchedEffect(item.itemType, item.itemId) {
        if (item.itemType != "live_tv" || item.itemId.isBlank()) return@LaunchedEffect
        while (true) {
            delay(15_000L)
            api.heartbeatLiveTvChannel(item.itemId)
        }
    }
    DisposableEffect(item.streamUrl, item.itemType, item.itemId) {
        onDispose {
            val sid = activeHlsSessionId
            if (sid != null) {
                activeHlsSessionId = null
                kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                    api.stopHlsVod(sid)
                }
            }
            if (item.itemType == "live_tv" && item.itemId.isNotBlank()) {
                val cid = item.itemId
                kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                    api.leaveLiveTvChannel(cid)
                }
            }
        }
    }

    /** leaving direct play: the track exoplayer plays now is the one to keep */
    fun keepDirectAudioTrack() {
        if (usingTranscode) return
        val groups = exoPlayer.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val playing = groups.indexOfFirst { it.isSelected }
        if (playing >= 0) audioIndex = playing
    }

    fun startHlsQualityAt(quality: String, targetMs: Long) {
        val idInt = item.itemId.toIntOrNull()
        keepDirectAudioTrack()
        if (audioDelayMs != 0) {
            // hls and direct play can't move the sound: the converter at this quality can
            val prevSid = activeHlsSessionId
            activeHlsSessionId = null
            if (prevSid != null) scope.launch { api.stopHlsVod(prevSid) }
            selectedQuality = quality
            startTranscodeAt(targetMs)
            return
        }
        if (quality == "direct" || idInt == null) {
            val prevSid = activeHlsSessionId
            activeHlsSessionId = null
            if (prevSid != null) scope.launch { api.stopHlsVod(prevSid) }
            selectedQuality = "direct"
            usingTranscode = false
            directAudioPending = audioIndex > 0
            transcodeOffsetMs = 0L
            playbackError = null
            isBuffering = true
            exoPlayer.stop()
            exoPlayer.setMediaItem(MediaItem.fromUri(item.streamUrl))
            if (targetMs > 0L) exoPlayer.seekTo(targetMs)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            return
        }
        val clamped = targetMs.coerceAtLeast(0L).let {
            if (durationMs > 0L) it.coerceAtMost((durationMs - 1000L).coerceAtLeast(0L)) else it
        }
        selectedQuality = quality
        usingTranscode = true
        transcodeOffsetMs = clamped
        positionMs = clamped
        playbackError = null
        isBuffering = true
        exoPlayer.stop()
        transcodeStartJob?.cancel()
        transcodeStartJob = scope.launch {
            // same burst rule as startTranscodeAt: only the settled seek starts ffmpeg
            if (clamped > 500L && activeHlsSessionId != null) kotlinx.coroutines.delay(450L)
            val res = api.startHlsVod(
                kind = item.itemType,
                itemId = idInt,
                quality = quality,
                startS = clamped / 1000.0,
                audioIndex = audioIndex,
                replaceSessionId = activeHlsSessionId,
            )
            when (res) {
                is MusicApiResult.Success -> {
                    val sess = res.data
                    activeHlsSessionId = sess.sessionId
                    transcodeOffsetMs = (sess.startS * 1000.0).toLong()
                    positionMs = transcodeOffsetMs
                    val playlistUrl = api.resolveServerPath(sess.playlistUrl)
                    // Wait briefly until ffmpeg writes index.m3u8 (up to 4s) so ExoPlayer starts cleanly
                    withContext(Dispatchers.IO) {
                        repeat(20) {
                            val ok = runCatching {
                                val req = Request.Builder().url(playlistUrl).head().build()
                                pinnedHttpClient.newCall(req).execute().use { it.isSuccessful }
                            }.getOrDefault(false)
                            if (ok) return@withContext
                            delay(200L)
                        }
                    }
                    exoPlayer.setMediaItem(
                        MediaItem.Builder()
                            .setUri(playlistUrl)
                            .setMimeType(MimeTypes.APPLICATION_M3U8)
                            .build(),
                    )
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                }
                is MusicApiResult.Error -> {
                    playbackError = res.message
                    isBuffering = false
                }
                MusicApiResult.DeviceRevoked -> Unit
            }
        }
    }

    fun seekOrTranscode(targetMs: Long) {
        val clamped = targetMs.coerceAtLeast(0L).let {
            if (durationMs > 0L) it.coerceAtMost(durationMs) else it
        }
        when {
            activeHlsSessionId != null && selectedQuality != "direct" -> startHlsQualityAt(selectedQuality, clamped)
            usingTranscode -> startTranscodeAt(clamped)
            else -> exoPlayer.seekTo(clamped)
        }
    }

    /**
     * ten seconds on or back from the remote: on the item's own clock (a
     * transcoded stream's player clock starts where the stream did), and
     * never to 0 when the length isn't known yet (fast forward restarted it)
     */
    fun skipBy(deltaMs: Long) {
        val total = effectiveDurationMs()
        val target = (effectivePositionMs() + deltaMs).coerceAtLeast(0L)
        seekOrTranscode(if (total > 0L) target.coerceAtMost(total) else target)
    }

    /** a new audio sync: kept for this file, then the stream reopens at the same spot */
    fun applyAudioDelay(ms: Int) {
        val v = AudioDelay.clamp(ms)
        if (v == audioDelayMs) return
        audioDelays.save(AudioDelay.key(playingFileId, item.itemType, item.itemId), v)
        audioDelayMs = v
        keepDirectAudioTrack()
        val at = effectivePositionMs()
        when (val route = AudioDelay.route(v, selectedQuality, fileNeedsServer)) {
            is AudioDelay.Route.Converted -> {
                val prevSid = activeHlsSessionId
                activeHlsSessionId = null
                if (prevSid != null) scope.launch { api.stopHlsVod(prevSid) }
                startTranscodeAt(at)
            }
            is AudioDelay.Route.Hls -> startHlsQualityAt(route.quality, at)
            AudioDelay.Route.Direct -> startHlsQualityAt("direct", at)
        }
    }
    /** another of the file's tracks while converted: the converter again, same spot */
    fun pickServerAudio(index: Int) {
        showTracksSheet = false
        if (index == audioIndex) return
        audioIndex = index
        val at = effectivePositionMs()
        if (activeHlsSessionId != null && selectedQuality != "direct") startHlsQualityAt(selectedQuality, at) else startTranscodeAt(at)
    }
    val onPickServerAudio = androidx.compose.runtime.rememberUpdatedState<(Int) -> Unit> { pickServerAudio(it) }.value
    val applyAudioDelayRef = androidx.compose.runtime.rememberUpdatedState<(Int) -> Unit> { applyAudioDelay(it) }
    val audioDelaySteps = remember(item.streamUrl) {
        AudioDelaySteps(scope) { applyAudioDelayRef.value(it) }
    }
    DisposableEffect(audioDelaySteps) { onDispose { audioDelaySteps.cancel() } }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) playbackError = null
            }

            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (directAudioPending && !usingTranscode) {
                    val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                    if (groups.isNotEmpty()) {
                        directAudioPending = false
                        groups.getOrNull(audioIndex)?.let { g ->
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0))
                                .build()
                        }
                    }
                }
                // If direct play reached READY and selected no supported video or audio track
                // (e.g. Dolby E-AC-3/DTS/TrueHD or 10-bit HEVC/AV1 where ExoPlayer silently drops
                // the unsupported track without throwing PlaybackException, resulting in a black
                // screen or silent playback while the timeline clock ticks), switch immediately
                // to the server's H.264 + AAC transcode stream!
                if (!usingTranscode && canTranscode && tracks.groups.isNotEmpty()) {
                    val videoGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                    val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                    val videoUnsupported = videoGroups.isNotEmpty() && videoGroups.none { it.isSupported }
                    val audioUnsupported = audioGroups.isNotEmpty() && audioGroups.none { it.isSupported }
                    if (videoUnsupported || audioUnsupported) {
                        fileNeedsServer = true
                        keepDirectAudioTrack()
                        val resumeAt = effectivePositionMs().takeIf { it > 0L } ?: item.resumePositionMs
                        startTranscodeAt(resumeAt)
                    }
                }
            }

            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                val exoDur = exoPlayer.duration
                if (exoDur > 0L && (!usingTranscode || durationMs <= 0L)) {
                    durationMs = exoDur
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                val exoDur = exoPlayer.duration
                if (exoDur > 0L && (!usingTranscode || durationMs <= 0L)) {
                    durationMs = exoDur
                }
                if (playbackState == Player.STATE_ENDED) {
                    if (latestItem.itemType == "trailer") {
                        latestOnClose(0L, 0L)
                    } else {
                        latestOnVideoEnded?.invoke()
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val cur = latestItem
                if (cur.itemType == "trailer") {
                    latestOnClose(0L, 0L)
                    openTrailer(context, cur.itemId, isTv)
                    return
                }
                val curCanTranscode = cur.itemType == "movie" || cur.itemType == "episode" || cur.itemType == "youtube" || cur.itemType == "home"
                // If a Live Guide commercial clip fails to decode (e.g. broken audio/mpeg frame),
                // skip seamlessly into the next scheduled item instead of interrupting playback.
                if (cur.isLiveGuide && cur.itemType == "commercial") {
                    latestOnVideoEnded?.invoke()
                    return
                }
                // Auto-fallback to server transcode when direct play hits a codec,
                // audio renderer (e.g. audio/mpeg, Dolby E-AC-3 / Atmos 5.1, TrueHD, DTS), or
                // container/parser error on this device.
                val msg = error.localizedMessage.orEmpty()
                val isCodecOrRendererError =
                    error.errorCode in 3000..5999 ||
                        msg.contains("MediaCodec", ignoreCase = true) ||
                        msg.contains("AudioRenderer", ignoreCase = true) ||
                        msg.contains("VideoRenderer", ignoreCase = true) ||
                        msg.contains("audio/mpeg", ignoreCase = true) ||
                        msg.contains("audio/eac3", ignoreCase = true) ||
                        msg.contains("audio/ac3", ignoreCase = true) ||
                        msg.contains("Decoder", ignoreCase = true)
                if (!usingTranscode && curCanTranscode && isCodecOrRendererError) {
                    fileNeedsServer = true
                    keepDirectAudioTrack()
                    val resumeAt = effectivePositionMs().takeIf { it > 0L } ?: cur.resumePositionMs
                    startTranscodeAt(resumeAt)
                    return
                }
                isBuffering = false
                isPlaying = false
                showHud = true
                playbackError = error.localizedMessage
                    ?: "Couldn't play this video (${error.errorCodeName}). The file may be corrupt or unreachable."
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            val pos = effectivePositionMs()
            val dur = effectiveDurationMs()
            runCatching { exoPlayer.stop() }
            runCatching { exoPlayer.release() }
            latestOnClose(pos, dur)
        }
    }

    var videoSession by remember { mutableStateOf<androidx.media3.session.MediaSession?>(null) }
    // the video's own media session (music has the service's): play/pause in
    // the picture-in-picture window, headphone and bluetooth buttons, the
    // assistant. declared after the player's effect, so it lets go first
    DisposableEffect(exoPlayer) {
        val named = object : androidx.media3.common.ForwardingPlayer(exoPlayer) {
            override fun getMediaMetadata(): androidx.media3.common.MediaMetadata =
                androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(latestItem.title)
                    .setArtist(latestItem.subtitle)
                    .apply {
                        latestItem.artworkUrl?.takeIf { it.isNotBlank() }
                            ?.let { runCatching { setArtworkUri(android.net.Uri.parse(it)) } }
                    }
                    .build()
        }
        val session = runCatching {
            androidx.media3.session.MediaSession.Builder(context, named)
                .setId("soulsync-video-" + System.identityHashCode(exoPlayer))
                .build()
        }.getOrNull()
        videoSession = session
        onDispose {
            videoSession = null
            VideoMediaNotification.clear(context)
            runCatching { session?.release() }
        }
    }
    // the shade and the lock screen show what's playing, with its poster
    val imageLoaderForNote = LocalSoulSyncImageLoader.current
    var noteArt by remember(item.artworkUrl) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(item.artworkUrl) {
        val url = item.artworkUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val req = coil.request.ImageRequest.Builder(context).data(url).size(512).allowHardware(false).build()
        noteArt = (imageLoaderForNote.execute(req).drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
    }
    LaunchedEffect(videoSession, isPlaying, noteArt, item.title, item.isLiveGuide) {
        val s = videoSession ?: return@LaunchedEffect
        if (isTv || item.itemType == "trailer") return@LaunchedEffect
        VideoMediaNotification.show(context, s, item.title, item.subtitle, noteArt, isPlaying)
    }

    // the server's subtitles (sidecars and ai ones too), drawn by the app so a delay can move them
    val serverSubs = remember(item.itemType, item.itemId) {
        ServerSubtitleState(
            client = net.ssync.player.SubtitleApiClient(api.baseUrl, api.pinnedAuthenticatedClient),
            itemType = item.itemType,
            itemId = item.itemId,
            scope = scope,
        )
    }
    LaunchedEffect(serverSubs) {
        if (isRemoteStream && canTranscode) serverSubs.refreshTracks()
    }
    // an ai job keeps being asked about while the player is open, sheet or not
    LaunchedEffect(serverSubs, serverSubs.aiJob?.id, serverSubs.aiJob?.isActive == true) {
        serverSubs.pollAi()
    }
    // the app draws a server subtitle itself, so the player's own ones go off
    LaunchedEffect(serverSubs.selected?.id) {
        if (serverSubs.selected != null) {
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        }
    }
    DisposableEffect(serverSubs) {
        onDispose { serverSubs.flushDelay() }
    }

    var watchedMarked by remember(item.itemType, item.itemId) { mutableStateOf(false) }
    var lastPresenceBeatMs by remember(item.itemType, item.itemId) { mutableLongStateOf(0L) }
    // the position is saved while it plays, not only when the player closes: a
    // crash, a power cut or the app being killed lost everything since play
    var lastProgressSaveMs by remember(item.itemType, item.itemId) { mutableLongStateOf(System.currentTimeMillis()) }
    var wasPlayingForSave by remember(item.itemType, item.itemId) { mutableStateOf(false) }

    LaunchedEffect(exoPlayer) {
        while (true) {
            if (!scrubbing) {
                positionMs = effectivePositionMs()
                val exoDur = exoPlayer.duration
                if (exoDur > 0L && (!usingTranscode || durationMs <= 0L)) {
                    durationMs = exoDur
                }
                val now = System.currentTimeMillis()
                if (item.itemType != "trailer" && now - lastPresenceBeatMs >= 8_000L) {
                    lastPresenceBeatMs = now
                    val channelRef = item.channelId?.takeIf { it.isNotBlank() }?.let { cid ->
                        net.ssync.player.PresenceChannelRef(
                            id = cid,
                            name = item.channelName.orEmpty(),
                            number = item.channelNumber,
                        )
                    }
                    scope.launch {
                        api.sendPresence(
                            itemType = item.itemType,
                            itemId = item.itemId,
                            title = item.title,
                            subtitle = item.subtitle.ifBlank { null },
                            artwork = item.artworkUrl,
                            positionSeconds = positionMs / 1000.0,
                            durationSeconds = durationMs.takeIf { it > 0L }?.let { it / 1000.0 },
                            paused = !isPlaying,
                            live = item.isLiveGuide,
                            channel = channelRef,
                        )
                    }
                }
                val pausedJustNow = wasPlayingForSave && !isPlaying
                wasPlayingForSave = isPlaying
                if (item.itemType != "trailer" && !item.isLiveGuide && positionMs > 10_000L &&
                    ((isPlaying && now - lastProgressSaveMs >= 30_000L) || pausedJustNow)
                ) {
                    lastProgressSaveMs = now
                    onSaveProgress?.invoke(positionMs, durationMs)
                }
                if (
                    !watchedMarked &&
                    durationMs > 0L &&
                    positionMs >= (durationMs * 0.92).toLong() &&
                    (item.itemType == "movie" || item.itemType == "home" || (!item.isLiveGuide && item.itemType == "episode"))
                ) {
                    watchedMarked = true
                    val atS = positionMs / 1000.0
                    val lenS = durationMs / 1000.0
                    scope.launch {
                        val r = api.markWatched(itemType = item.itemType, itemId = item.itemId)
                        // a download remembers it; offline, the mark waits for the connection
                        OfflineSync.noteLocal(item.itemType, item.itemId, atS, lenS, watched = true)
                        if (r is MusicApiResult.Error && item.streamUrl.startsWith("file:")) {
                            OfflineSync.queueEvent("watched", item.itemType, item.itemId, atS, lenS)
                        }
                    }
                }
            }
            delay(400L)
        }
    }

    // True immersive fullscreen while video player is open in fullscreen (restores system bars when minimized or closed)
    DisposableEffect(context, minimized) {
        val window = (context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (!minimized) {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    // Auto-hide cinema HUD after 5.0s on TV (3.5s on touch) while playing in fullscreen
    // plex's "more" under the picture (tv): Down past the buttons
    var showMorePanel by remember(item.itemId) { mutableStateOf(false) }
    var morePanelClosedAt by remember(item.itemId) { mutableStateOf(0L) }
    LaunchedEffect(showHud, isPlaying, hudPoke, showTracksSheet, minimized, isTv, showMorePanel) {
        if (!minimized && showHud && isPlaying && !showTracksSheet && !showMorePanel) {
            delay(if (isTv) 5000L else 3500L)
            showHud = false
        }
    }

    if (minimized && isTv) {
        // the tv's tucked-away video: a live picture top right, under the clock,
        // where the music player sits (a bar along the bottom covered the rows)
        val frac = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
        var pipFocused by remember { mutableStateOf(false) }
        val pipScale by animateFloatAsState(if (pipFocused) 1.05f else 1f, tween(160), label = "pipScale")
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 92.dp, end = 36.dp),
            contentAlignment = Alignment.TopEnd,
        ) {
            Box(
                modifier = Modifier
                    .width(256.dp)
                    .height(144.dp)
                    .graphicsLayer {
                        scaleX = pipScale
                        scaleY = pipScale
                    }
                    .shadow(18.dp, RoundedCornerShape(16.dp))
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black)
                    .border(
                        if (pipFocused) 3.dp else 1.dp,
                        if (pipFocused) Color.White else Color.White.copy(alpha = 0.18f),
                        RoundedCornerShape(16.dp),
                    )
                    .onFocusChanged { pipFocused = it.isFocused }
                    .clickable { onExpand?.invoke() },
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                            this.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                        }
                    },
                    update = { view -> if (view.player !== exoPlayer) view.player = exoPlayer },
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(84.dp)
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))),
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        item.title,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.25f)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(frac)
                                .height(3.dp)
                                .background(SoulSyncColors.AccentLight),
                        )
                    }
                }
                if (pipFocused) {
                    Text(
                        "OK to go back",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.6f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
        }
        return
    }

    if (minimized) {
        val frac = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xF20D111C))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                    .clickable { onExpand?.invoke() },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Live 16:9 Mini Video Frame
                    Box(
                        modifier = Modifier
                            .width(110.dp)
                            .height(62.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black)
                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                            .clickable { onExpand?.invoke() },
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    player = exoPlayer
                                    useController = false
                                    this.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                    layoutParams = FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                }
                            },
                            update = { view ->
                                if (view.player !== exoPlayer) {
                                    view.player = exoPlayer
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onExpand?.invoke() },
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (!item.partyId.isNullOrBlank()) {
                                Text(
                                    text = "🍿 PARTY",
                                    color = SoulSyncColors.AccentLight,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(SoulSyncColors.Accent.copy(alpha = 0.22f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                            Text(
                                text = item.title,
                                color = Color.White,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = item.subtitle.ifBlank { "${formatVideoTime(positionMs)} / ${formatVideoTime(durationMs)}" },
                            color = SoulSyncColors.TextSecondary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    IconButton(
                        onClick = {
                            val pid = item.partyId
                            if (!pid.isNullOrBlank()) {
                                val wasPlaying = exoPlayer.isPlaying
                                val posSec = effectivePositionMs() / 1000.0
                                if (wasPlaying) {
                                    exoPlayer.pause()
                                    scope.launch {
                                        api.updateWatchPartyState(pid, action = "pause", position = posSec)
                                    }
                                } else {
                                    scope.launch {
                                        api.updateWatchPartyState(pid, action = "resume", position = posSec)
                                    }
                                }
                            } else {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            }
                        },
                        modifier = Modifier.size(48.dp).clip(CircleShape).dpadFocusable(CircleShape),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                        )
                    }

                    // the next queued video, when there is one
                    IconButton(
                        onClick = { onVideoEnded?.invoke() },
                        enabled = onVideoEnded != null && !nextVideoTitle.isNullOrBlank(),
                        modifier = Modifier.size(48.dp).clip(CircleShape).dpadFocusable(CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next",
                            tint = if (!nextVideoTitle.isNullOrBlank()) Color.White else Color.White.copy(alpha = 0.3f),
                        )
                    }

                    // stop: saves the spot and closes the mini player
                    IconButton(
                        onClick = { onClose(effectivePositionMs(), effectiveDurationMs()) },
                        modifier = Modifier.size(48.dp).clip(CircleShape).dpadFocusable(CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = "Stop",
                            tint = SoulSyncColors.TextSecondary,
                        )
                    }
                }
                if (durationMs > 0L) {
                    LinearProgressIndicator(
                        progress = { frac },
                        color = SoulSyncColors.AccentLight,
                        trackColor = Color.White.copy(alpha = 0.12f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp),
                    )
                }
            }
        }
        return
    }

    // Standard Android TV Back behavior:
    // 1) If Audio/Subtitles sheet is open -> close it
    // 2) If HUD is visible -> hide HUD so user keeps watching uninterrupted
    // 3) If HUD is hidden -> close video cleanly & return to previous screen (never trap TV user in a minimized bar)
    BackHandler(enabled = isTv && !minimized) {
        when {
            showTracksSheet -> showTracksSheet = false
            showHud -> showHud = false
            else -> onClose(effectivePositionMs(), effectiveDurationMs())
        }
    }

    // TV focus management: when HUD opens, focus lands directly on Play/Pause; when HUD hides,
    // focus returns to rootFocus so remote keys (Play/Pause, Seek, Channel, Center) always work.
    val rootFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val scrubberFocus = remember { FocusRequester() }
    // the reaction tray held the focus on a tv: give it back before the
    // tray's buttons leave, or the remote would point at nothing
    var trayHadFocus by remember { mutableStateOf(false) }
    LaunchedEffect(reactOpen) {
        if (reactOpen) {
            trayHadFocus = true
        } else if (trayHadFocus) {
            trayHadFocus = false
            if (isTv) {
                kotlinx.coroutines.delay(40L)
                if (runCatching { playPauseFocus.requestFocus() }.isFailure) runCatching { rootFocus.requestFocus() }
            }
        }
    }
    var skipFeedbackText by remember { mutableStateOf<String?>(null) }
    var skipFeedbackNonce by remember { mutableStateOf(0) }

    LaunchedEffect(skipFeedbackNonce) {
        if (skipFeedbackText != null) {
            delay(900L)
            skipFeedbackText = null
        }
    }

    LaunchedEffect(showHud, isTv, showTracksSheet) {
        if (isTv && !showTracksSheet) {
            if (showHud) {
                delay(60L)
                runCatching { playPauseFocus.requestFocus() }
            } else {
                runCatching { rootFocus.requestFocus() }
            }
        }
    }
    LaunchedEffect(Unit) {
        if (!isTv) runCatching { rootFocus.requestFocus() }
    }

    fun togglePlayPauseAction() {
        val pid = item.partyId
        if (!pid.isNullOrBlank()) {
            val wasPlaying = exoPlayer.isPlaying
            val posSec = effectivePositionMs() / 1000.0
            if (wasPlaying) {
                exoPlayer.pause()
                scope.launch {
                    api.updateWatchPartyState(pid, action = "pause", position = posSec)
                }
            } else {
                scope.launch {
                    api.updateWatchPartyState(pid, action = "resume", position = posSec)
                }
            }
        } else {
            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
        }
        hudPoke++
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = ev.nativeKeyEvent.keyCode
                // Keep HUD alive while user is actively navigating with D-pad
                if (showHud && code in setOf(
                        android.view.KeyEvent.KEYCODE_DPAD_UP,
                        android.view.KeyEvent.KEYCODE_DPAD_DOWN,
                        android.view.KeyEvent.KEYCODE_DPAD_LEFT,
                        android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
                        android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                        android.view.KeyEvent.KEYCODE_ENTER,
                    )
                ) {
                    hudPoke++
                }
                when (code) {
                    android.view.KeyEvent.KEYCODE_CHANNEL_UP,
                    android.view.KeyEvent.KEYCODE_PAGE_UP -> {
                        if (item.isLiveGuide && onSurfChannel != null) {
                            onSurfChannel(1)
                            showHud = true
                            hudPoke++
                            true
                        } else {
                            false
                        }
                    }
                    android.view.KeyEvent.KEYCODE_CHANNEL_DOWN,
                    android.view.KeyEvent.KEYCODE_PAGE_DOWN -> {
                        if (item.isLiveGuide && onSurfChannel != null) {
                            onSurfChannel(-1)
                            showHud = true
                            hudPoke++
                            true
                        } else {
                            false
                        }
                    }
                    android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        togglePlayPauseAction()
                        showHud = true
                        true
                    }
                    android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> {
                        exoPlayer.play()
                        showHud = true
                        hudPoke++
                        true
                    }
                    android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        exoPlayer.pause()
                        showHud = true
                        hudPoke++
                        true
                    }
                    android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        skipBy(10_000L)
                        skipFeedbackText = "+10s »"
                        skipFeedbackNonce++
                        showHud = true
                        hudPoke++
                        true
                    }
                    android.view.KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        skipBy(-10_000L)
                        skipFeedbackText = "« -10s"
                        skipFeedbackNonce++
                        showHud = true
                        hudPoke++
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                    android.view.KeyEvent.KEYCODE_ENTER,
                    android.view.KeyEvent.KEYCODE_DPAD_UP,
                    android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (!showHud) {
                            showHud = true
                            hudPoke++
                            true
                        } else {
                            false
                        }
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (!showHud) {
                            skipBy(10_000L)
                            skipFeedbackText = "+10s »"
                            skipFeedbackNonce++
                            showHud = true
                            hudPoke++
                            true
                        } else {
                            false
                        }
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (!showHud) {
                            skipBy(-10_000L)
                            skipFeedbackText = "« -10s"
                            skipFeedbackNonce++
                            showHud = true
                            hudPoke++
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
            .then(
                if (!isTv) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        showHud = !showHud
                        hudPoke++
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    this.resizeMode = resizeMode
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            update = { view ->
                view.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (dimAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = dimAlpha)),
            )
        }

        ServerSubtitleCues(
            state = serverSubs,
            positionMs = { effectivePositionMs() },
            raised = showHud,
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        if (isBuffering && playbackError == null) {
            var bufferSeconds by remember(item.streamUrl, usingTranscode) { mutableStateOf(0) }
            LaunchedEffect(isBuffering, item.streamUrl, usingTranscode) {
                bufferSeconds = 0
                while (isBuffering) {
                    delay(1_000L)
                    bufferSeconds += 1
                }
            }
            val statusHeadline = when {
                bufferSeconds >= 18 -> "Still waking storage drive…"
                bufferSeconds >= 8 -> "Waking storage drive…"
                bufferSeconds >= 3 -> if (usingTranscode) "Preparing transcoded stream…" else "Locating media file on server…"
                else -> if (usingTranscode) "Starting transcode…" else "Loading stream…"
            }
            val statusSubtext = when {
                bufferSeconds >= 8 -> "Sleeping drives can take up to 30 seconds to spin up (${bufferSeconds}s)"
                bufferSeconds >= 3 -> "Hang tight (${bufferSeconds}s)"
                else -> null
            }
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    color = SoulSyncColors.AccentLight,
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(34.dp),
                )
                Text(
                    text = statusHeadline,
                    color = Color.White,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (statusSubtext != null) {
                    Text(
                        text = statusSubtext,
                        color = SoulSyncColors.TextSoft,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        if (playbackError != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.86f))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Playback error",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = playbackError.orEmpty(),
                    color = SoulSyncColors.TextSoft,
                    fontSize = 13.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CinemaPill(
                        icon = Icons.Default.PlayArrow,
                        label = "Retry",
                        onClick = {
                            if (usingTranscode) {
                                startTranscodeAt(effectivePositionMs().takeIf { it > 0L } ?: item.resumePositionMs)
                            } else {
                                playbackError = null
                                isBuffering = true
                                exoPlayer.prepare()
                                exoPlayer.playWhenReady = true
                            }
                        },
                    )
                    if (!usingTranscode && canTranscode) {
                        CinemaPill(
                            icon = Icons.Default.Speed,
                            label = "Transcode",
                            onClick = {
                                startTranscodeAt(effectivePositionMs().takeIf { it > 0L } ?: item.resumePositionMs)
                            },
                        )
                    }
                    CinemaPill(
                        icon = Icons.Default.Close,
                        label = "Close",
                        onClick = { onClose(effectivePositionMs(), effectiveDurationMs()) },
                    )
                }
            }
        }

        var showTvInfo by remember(item.itemId) { mutableStateOf(false) }
        var showTvReportDialog by remember(item.itemId) { mutableStateOf(false) }
        if (showTvInfo) {
            ItemInfoSheet(
                api = api,
                itemType = item.itemType,
                itemId = item.itemId,
                fallbackTitle = item.title,
                fallbackSubtitle = item.subtitle,
                fallbackArtwork = item.artworkUrl,
                onDismiss = { showTvInfo = false },
            )
        }
        if (showTvReportDialog) {
            ReportIssueDialog(
                api = api,
                itemType = item.itemType,
                itemId = item.itemId,
                title = item.title,
                subtitle = item.subtitle,
                positionSec = (effectivePositionMs() / 1000L).toInt(),
                onDismiss = { showTvReportDialog = false },
            )
        }

        // the social controls' actions, made here and passed in: the HUD block
        // below is one huge lambda, and older android (the shield's) refuses
        // to load a method past its register limit (a VerifyError on play)
        val onSocialReact: () -> Unit = {
            reactOpen = !reactOpen
            reactPoke++
            hudPoke++
        }
        val onSocialSend: () -> Unit = {
            resumeAfterShare = exoPlayer.isPlaying
            exoPlayer.pause()
            shareMomentAt = effectivePositionMs() / 1000.0
            hudPoke++
        }
        val onHeatSeek: (Long) -> Unit = { ms ->
            seekOrTranscode(ms)
            hudPoke++
        }
        val showSocial = socialPlayback != null && SocialHub.enabled

        // Custom Best-in-Class Cinema HUD (Dedicated TV Bottom Deck vs Mobile Touch HUD)
        AnimatedVisibility(
            visible = showHud,
            enter = if (isTv) fadeIn(tween(200)) + slideInVertically(tween(240)) { it / 7 } else fadeIn(tween(180)),
            exit = if (isTv) fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 7 } else fadeOut(tween(160)),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (isTv) {
                // Flagship 10-Foot Apple TV / Netflix / Plex Bottom-Docked Cinema Deck
                // Leaves the top 65% of the video completely unobstructed; 2-row D-pad flow (Timeline <-> Action Deck)
                Box(modifier = Modifier.fillMaxSize()) {
                    // Subtle top vignette for contrast + deep bottom cinema scrim
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp)
                            .align(Alignment.TopCenter)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent),
                                ),
                            ),
                    )
                    // the deck steps back while the panel under the picture is up
                    val deckAlpha by animateFloatAsState(if (showMorePanel) 0f else 1f, tween(180), label = "deckAlpha")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .graphicsLayer { alpha = deckAlpha }
                            .background(
                                Brush.verticalGradient(
                                    0.0f to Color.Transparent,
                                    0.28f to Color.Black.copy(alpha = 0.72f),
                                    0.65f to Color.Black.copy(alpha = 0.90f),
                                    1.0f to Color.Black.copy(alpha = 0.96f),
                                ),
                            )
                            .padding(start = 40.dp, end = 40.dp, top = 48.dp, bottom = 30.dp),
                    ) {
                        // Row 1: Cinema Title, Live/Transcode Badges, Up Next & Ends-At Clock
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (item.isLiveGuide) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Color(0xFFEF4444).copy(alpha = 0.24f))
                                                .border(1.dp, Color(0xFFEF4444).copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                                .padding(horizontal = 8.dp, vertical = 3.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(Color(0xFFEF4444)),
                                            )
                                            Text(
                                                text = item.channelNumber?.let { "LIVE · CH $it" } ?: "LIVE",
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                letterSpacing = 0.6.sp,
                                            )
                                        }
                                    }
                                    if (usingTranscode) {
                                        Text(
                                            text = "TRANSCODED",
                                            color = SoulSyncColors.AccentLight,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(SoulSyncColors.Accent.copy(alpha = 0.22f))
                                                .padding(horizontal = 7.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                                Text(
                                    text = item.title,
                                    color = Color.White,
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = (-0.4).sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (item.subtitle.isNotBlank()) {
                                    Text(
                                        text = item.subtitle,
                                        color = SoulSyncColors.TextSoft,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(start = 24.dp),
                            ) {
                                if (!nextVideoTitle.isNullOrBlank()) {
                                    Text(
                                        text = "Up Next · $nextVideoTitle",
                                        color = SoulSyncColors.TextSoft,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(Color.White.copy(alpha = 0.10f))
                                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                                            .padding(horizontal = 12.dp, vertical = 5.dp),
                                    )
                                }
                                val remMs = (durationMs - positionMs).coerceAtLeast(0L)
                                if (durationMs > 0L && remMs > 0L) {
                                    val endsAt = remember(remMs / 60_000L) {
                                        val fmt = java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault())
                                        fmt.format(java.util.Date(System.currentTimeMillis() + remMs))
                                    }
                                    Text(
                                        text = "Ends at $endsAt",
                                        color = SoulSyncColors.TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Row 2: D-pad Scrubbable Cinema Timeline
                        val tvFraction = if (scrubbing) scrubValue
                        else if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                        else 0f
                        var tvScrubberFocused by remember { mutableStateOf(false) }
                        SocialHeat(socialPlayback, durationMs, 18.dp, null)

                        val tvPreviewMs = if (scrubbing && durationMs > 0L) (scrubValue * durationMs).toLong() else positionMs
                        val tpManifest = trickplayManifest
                        val tpIdInt = item.itemId.toIntOrNull()
                        if (tpManifest != null && tpIdInt != null && (scrubbing || (tvScrubberFocused && skipFeedbackText != null))) {
                            TrickplayPreviewBubble(
                                manifest = tpManifest,
                                positionMs = tvPreviewMs,
                                itemType = item.itemType,
                                itemId = tpIdInt,
                                api = api,
                                httpClient = pinnedHttpClient,
                                cache = trickplayBitmaps,
                                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .then(
                                    if (tvScrubberFocused) {
                                        Modifier
                                            .background(Color.White.copy(alpha = 0.12f))
                                            .border(2.5.dp, Color.White, RoundedCornerShape(10.dp))
                                    } else {
                                        Modifier
                                    },
                                )
                                .focusRequester(scrubberFocus)
                                .onFocusChanged { tvScrubberFocused = it.isFocused || it.hasFocus }
                                .focusable()
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    val step = if (ev.nativeKeyEvent.repeatCount > 3) 30_000L else 10_000L
                                    when (ev.nativeKeyEvent.keyCode) {
                                        android.view.KeyEvent.KEYCODE_DPAD_LEFT -> {
                                            skipBy(-step)
                                            skipFeedbackText = "« -${step / 1000L}s"
                                            skipFeedbackNonce++
                                            hudPoke++
                                            true
                                        }
                                        android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                            skipBy(step)
                                            skipFeedbackText = "+${step / 1000L}s »"
                                            skipFeedbackNonce++
                                            hudPoke++
                                            true
                                        }
                                        android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                                        android.view.KeyEvent.KEYCODE_ENTER -> {
                                            togglePlayPauseAction()
                                            true
                                        }
                                        else -> false
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Slider(
                                value = tvFraction,
                                onValueChange = { v ->
                                    scrubbing = true
                                    scrubValue = v
                                    hudPoke++
                                },
                                onValueChangeFinished = {
                                    if (durationMs > 0L) {
                                        seekOrTranscode((scrubValue * durationMs).toLong())
                                    }
                                    scrubbing = false
                                    hudPoke++
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = if (tvScrubberFocused) Color.White else SoulSyncColors.AccentLight,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.24f),
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        val tvShownPos = if (scrubbing && durationMs > 0L) (scrubValue * durationMs).toLong() else positionMs
                        val tvRemaining = (durationMs - tvShownPos).coerceAtLeast(0L)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = formatVideoTime(tvShownPos),
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (tvScrubberFocused) {
                                Text(
                                    text = "◀ ▶ Seek ±10s  ·  Hold for ±30s",
                                    color = SoulSyncColors.TextSoft,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            Text(
                                text = if (durationMs > 0L) "-${formatVideoTime(tvRemaining)}" else "--:--",
                                color = SoulSyncColors.TextSoft,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Row 3: Unified Horizontal TV Transport & Cinema Action Bar
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                // Down from any button opens the panel under the picture (its
                                // row sits centred below, which focus search didn't reach from
                                // the pause button at the far left)
                                .onPreviewKeyEvent { ev ->
                                    if ((item.itemType == "movie" || item.itemType == "episode") &&
                                        ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionDown &&
                                        System.currentTimeMillis() - morePanelClosedAt > 700L
                                    ) {
                                        showMorePanel = true
                                        true
                                    } else {
                                        false
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            // Left: Transport controls
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                IconButton(
                                    onClick = { togglePlayPauseAction() },
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                        .focusRequester(playPauseFocus)
                                        .dpadFocusable(CircleShape, scaleOnFocus = true, onLightSurface = true),
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause" else "Play",
                                        tint = Color.Black,
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        skipBy(-10_000L)
                                        skipFeedbackText = "« -10s"
                                        skipFeedbackNonce++
                                        hudPoke++
                                    },
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.14f))
                                        .dpadFocusable(CircleShape, scaleOnFocus = true),
                                ) {
                                    Icon(Icons.Default.Replay10, contentDescription = "Back 10s", tint = Color.White, modifier = Modifier.size(22.dp))
                                }
                                IconButton(
                                    onClick = {
                                        skipBy(10_000L)
                                        skipFeedbackText = "+10s »"
                                        skipFeedbackNonce++
                                        hudPoke++
                                    },
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.14f))
                                        .dpadFocusable(CircleShape, scaleOnFocus = true),
                                ) {
                                    Icon(Icons.Default.Forward10, contentDescription = "Forward 10s", tint = Color.White, modifier = Modifier.size(22.dp))
                                }
                                if (item.isLiveGuide && onSurfChannel != null) {
                                    CinemaPill(
                                        icon = Icons.Default.KeyboardArrowDown,
                                        label = "CH −",
                                        onClick = {
                                            onSurfChannel(-1)
                                            hudPoke++
                                        },
                                    )
                                    CinemaPill(
                                        icon = Icons.Default.KeyboardArrowUp,
                                        label = "CH +",
                                        onClick = {
                                            onSurfChannel(1)
                                            hudPoke++
                                        },
                                    )
                                }
                            }

                            // Right: Audio/Subs, Speed, Fit, Report, Exit
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (showSocial) SocialPills(onSocialReact, onSocialSend)
                                CinemaPill(
                                    icon = Icons.Default.Subtitles,
                                    label = "Audio & Subs",
                                    badge = AudioDelay.badge(audioDelayMs),
                                    onClick = {
                                        showTracksSheet = true
                                        hudPoke++
                                    },
                                )
                                CinemaPill(
                                    icon = Icons.Default.Speed,
                                    label = "${VIDEO_SPEEDS[speedIndex]}x",
                                    onClick = {
                                        speedIndex = (speedIndex + 1) % VIDEO_SPEEDS.size
                                        exoPlayer.playbackParameters = PlaybackParameters(VIDEO_SPEEDS[speedIndex])
                                        hudPoke++
                                    },
                                )
                                // a tv fills its screen already: fit, fill and stretch look the same there
                                if (!isTv) CinemaPill(
                                    icon = Icons.Default.AspectRatio,
                                    label = displayPrefs.pictureFit.replaceFirstChar { it.uppercase() },
                                    onClick = {
                                        val order = listOf("fit", "fill", "stretch")
                                        val next = order[(order.indexOf(displayPrefs.pictureFit) + 1) % order.size]
                                        PlayerDevicePrefs.update { it.copy(pictureFit = next) }
                                        hudPoke++
                                    },
                                )
                                if (net.ssync.player.ItemInfoTypes.supports(item.itemType)) {
                                    CinemaPill(
                                        icon = Icons.Outlined.Info,
                                        label = "Info",
                                        onClick = {
                                            showTvInfo = true
                                            hudPoke++
                                        },
                                    )
                                }
                                CinemaPill(
                                    icon = Icons.Default.Flag,
                                    label = "Report",
                                    onClick = {
                                        showTvReportDialog = true
                                        hudPoke++
                                    },
                                )
                                CinemaPill(
                                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                                    label = "Exit",
                                    onClick = { onClose(effectivePositionMs(), effectiveDurationMs()) },
                                )
                            }
                        }
                        // Down past the buttons: the panel under the picture
                        if (item.itemType == "movie" || item.itemType == "episode") {
                            var peekFocused by remember { mutableStateOf(false) }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .padding(top = 12.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (peekFocused) Color.White.copy(alpha = 0.18f) else Color.Transparent)
                                    .onFocusChanged {
                                        peekFocused = it.isFocused
                                        if (it.isFocused && System.currentTimeMillis() - morePanelClosedAt > 700L) {
                                            showMorePanel = true
                                        }
                                    }
                                    // still loading, the focus is here behind the panel: Up puts it away
                                    .onPreviewKeyEvent { ev ->
                                        if (showMorePanel && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                            morePanelClosedAt = System.currentTimeMillis()
                                            runCatching { playPauseFocus.requestFocus() }
                                            showMorePanel = false
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    .focusable()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
                                Text(
                                    if (item.itemType == "episode") "Episodes, details & cast" else "Details & cast",
                                    color = Color.White.copy(alpha = 0.7f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                    if (showMorePanel) {
                        TvPlayerMorePanel(
                            item = item,
                            api = api,
                            onPlay = { next ->
                                showMorePanel = false
                                onPlayItem?.invoke(next)
                            },
                            onOpen = { dest ->
                                showMorePanel = false
                                onOpenPage?.invoke(dest)
                            },
                            positionMs = { effectivePositionMs() },
                            onSeek = { ms -> exoPlayer.seekTo(ms) },
                            onClose = {
                                morePanelClosedAt = System.currentTimeMillis()
                                // focus moves to play/pause BEFORE the panel goes: removed with
                                // its focused card, the focus fell through the player into the
                                // page under it, so OK pressed that page's buttons unseen
                                runCatching { playPauseFocus.requestFocus() }
                                showMorePanel = false
                                hudPoke++
                            },
                        )
                    }
                }
            } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f)),
            ) {
                // Top Bar: Minimize + Title (+ clickable Channel/Show subtitle) + Cast + Close
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.88f), Color.Transparent),
                            ),
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            if (!isTv && onMinimize != null) {
                                onMinimize(effectivePositionMs(), effectiveDurationMs())
                            } else {
                                onClose(effectivePositionMs(), effectiveDurationMs())
                            }
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .dpadFocusable(CircleShape),
                    ) {
                        Icon(
                            imageVector = when {
                                isTv -> Icons.AutoMirrored.Filled.ArrowBack
                                onMinimize != null -> Icons.Default.KeyboardArrowDown
                                else -> Icons.Default.Close
                            },
                            contentDescription = if (isTv) "Back" else "Minimize video",
                            tint = Color.White,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    val canJumpToChannel = item.itemType == "youtube" && !item.parentId.isNullOrBlank() && onOpenChannel != null
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = item.title,
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (usingTranscode) {
                                Text(
                                    text = "TRANSCODED",
                                    color = SoulSyncColors.AccentLight,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(SoulSyncColors.Accent.copy(alpha = 0.22f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        if (item.subtitle.isNotBlank()) {
                            Text(
                                text = if (canJumpToChannel) "${item.subtitle} ›" else item.subtitle,
                                color = if (canJumpToChannel) SoulSyncColors.AccentLight else SoulSyncColors.TextSoft,
                                fontSize = 12.sp,
                                fontWeight = if (canJumpToChannel) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = if (canJumpToChannel) {
                                    Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { onOpenChannel?.invoke(item.parentId!!) }
                                        .padding(vertical = 2.dp)
                                } else {
                                    Modifier
                                },
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))
                    if (item.isLiveGuide && onSurfChannel != null) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.White.copy(alpha = 0.12f))
                                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "CH ▼",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        onSurfChannel(-1)
                                        hudPoke++
                                    }
                                    .dpadFocusable(RoundedCornerShape(999.dp))
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                            Text(
                                text = "CH ▲",
                                color = SoulSyncColors.AccentLight,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        onSurfChannel(1)
                                        hudPoke++
                                    }
                                    .dpadFocusable(RoundedCornerShape(999.dp))
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    if (!isTv) {
                        ItemInfoIconButton(
                            api = api,
                            itemType = item.itemType,
                            itemId = item.itemId,
                            title = item.title,
                            subtitle = item.subtitle,
                            artworkUrl = item.artworkUrl,
                            size = 40.dp,
                            iconSize = 20.dp,
                            tint = Color.White,
                            background = Color.White.copy(alpha = 0.12f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    var showReportDialog by remember(item.itemId) { mutableStateOf(false) }
                    IconButton(
                        onClick = {
                            showReportDialog = true
                            hudPoke++
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .dpadFocusable(CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Flag,
                            contentDescription = "Report issue",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    if (showReportDialog) {
                        ReportIssueDialog(
                            api = api,
                            itemType = item.itemType,
                            itemId = item.itemId,
                            title = item.title,
                            subtitle = item.subtitle,
                            positionSec = (effectivePositionMs() / 1000L).toInt(),
                            onDismiss = { showReportDialog = false },
                        )
                    }
                    if (!isTv) {
                        Spacer(modifier = Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                if (onOpenCast != null) {
                                    onOpenCast()
                                } else {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_CAST_SETTINGS))
                                    }
                                }
                                hudPoke++
                            },
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(if (castConnected) SoulSyncColors.Accent.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.12f))
                                .dpadFocusable(CircleShape),
                        ) {
                            Icon(
                                imageVector = if (castConnected) Icons.Default.CastConnected else Icons.Default.Cast,
                                contentDescription = "Cast",
                                tint = if (castConnected) SoulSyncColors.AccentLight else Color.White,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            onClose(effectivePositionMs(), effectiveDurationMs())
                        },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .dpadFocusable(CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Stop and close video",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // Center Cinema Transport: -10s / Play-Pause / +10s
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            seekOrTranscode(effectivePositionMs() - 10_000L)
                            hudPoke++
                        },
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                            .dpadFocusable(CircleShape),
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = "Back 10s", tint = Color.White, modifier = Modifier.size(30.dp))
                    }

                    IconButton(
                        onClick = { togglePlayPauseAction() },
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .focusRequester(playPauseFocus)
                            .dpadFocusable(CircleShape, scaleOnFocus = true),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.Black,
                            modifier = Modifier.size(40.dp),
                        )
                    }

                    IconButton(
                        onClick = {
                            seekOrTranscode(effectivePositionMs() + 10_000L)
                            hudPoke++
                        },
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                            .dpadFocusable(CircleShape),
                    ) {
                        Icon(Icons.Default.Forward10, contentDescription = "Forward 10s", tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                }

                // Bottom Bar: Seek Scrubber + Timestamps + Speed + Subtitles/Audio Tracks
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f)),
                            ),
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                ) {
                    val fraction = if (scrubbing) scrubValue
                    else if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    else 0f

                    val mobileTpManifest = trickplayManifest
                    val mobileTpIdInt = item.itemId.toIntOrNull()
                    if (mobileTpManifest != null && mobileTpIdInt != null && scrubbing && durationMs > 0L) {
                        TrickplayPreviewBubble(
                            manifest = mobileTpManifest,
                            positionMs = (scrubValue * durationMs).toLong(),
                            itemType = item.itemType,
                            itemId = mobileTpIdInt,
                            api = api,
                            httpClient = pinnedHttpClient,
                            cache = trickplayBitmaps,
                            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
                        )
                    }

                    SocialHeat(socialPlayback, durationMs, 14.dp, onHeatSeek)
                    var scrubberFocused by remember { mutableStateOf(false) }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .then(
                                if (scrubberFocused) {
                                    Modifier
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .border(2.dp, SoulSyncColors.AccentLight, RoundedCornerShape(10.dp))
                                } else {
                                    Modifier
                                },
                            )
                            .focusRequester(scrubberFocus)
                            .onFocusChanged { scrubberFocused = it.isFocused || it.hasFocus }
                            .then(if (isTv) Modifier.focusable() else Modifier)
                            .onPreviewKeyEvent { ev ->
                                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                val step = if (ev.nativeKeyEvent.repeatCount > 3) 30_000L else 10_000L
                                when (ev.nativeKeyEvent.keyCode) {
                                    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> {
                                        skipBy(-step)
                                        skipFeedbackText = "« -${step / 1000L}s"
                                        skipFeedbackNonce++
                                        hudPoke++
                                        true
                                    }
                                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                        skipBy(step)
                                        skipFeedbackText = "+${step / 1000L}s »"
                                        skipFeedbackNonce++
                                        hudPoke++
                                        true
                                    }
                                    android.view.KeyEvent.KEYCODE_DPAD_CENTER,
                                    android.view.KeyEvent.KEYCODE_ENTER -> {
                                        togglePlayPauseAction()
                                        true
                                    }
                                    else -> false
                                }
                            }
                            .padding(horizontal = 4.dp),
                    ) {
                        Slider(
                            value = fraction,
                            onValueChange = { v ->
                                scrubbing = true
                                scrubValue = v
                                hudPoke++
                            },
                            onValueChangeFinished = {
                                if (durationMs > 0L) {
                                    seekOrTranscode((scrubValue * durationMs).toLong())
                                }
                                scrubbing = false
                                hudPoke++
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = if (scrubberFocused) Color.White else SoulSyncColors.AccentLight,
                                activeTrackColor = if (scrubberFocused) SoulSyncColors.AccentLight else SoulSyncColors.Accent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    val shownPos = if (scrubbing && durationMs > 0L) (scrubValue * durationMs).toLong() else positionMs
                    val remaining = (durationMs - shownPos).coerceAtLeast(0L)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatVideoTime(shownPos),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = if (durationMs > 0L) "-${formatVideoTime(remaining)}" else "--:--",
                            color = SoulSyncColors.TextSoft,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Clean scrollable cinema action bar (never overflows portrait or landscape)
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (showSocial) item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SocialPills(onSocialReact, onSocialSend) } }
                        item {
                            CinemaPill(
                                icon = Icons.Default.Speed,
                                label = "${VIDEO_SPEEDS[speedIndex]}x",
                                onClick = {
                                    speedIndex = (speedIndex + 1) % VIDEO_SPEEDS.size
                                    exoPlayer.playbackParameters = PlaybackParameters(VIDEO_SPEEDS[speedIndex])
                                    hudPoke++
                                },
                            )
                        }
                        item {
                            CinemaPill(
                                icon = Icons.Default.Subtitles,
                                label = "Audio & Subs",
                                badge = AudioDelay.badge(audioDelayMs),
                                onClick = {
                                    showTracksSheet = true
                                    hudPoke++
                                },
                            )
                        }
                        if (!isTv) item {
                            CinemaPill(
                                icon = Icons.Default.AspectRatio,
                                label = displayPrefs.pictureFit.replaceFirstChar { it.uppercase() },
                                onClick = {
                                    val order = listOf("fit", "fill", "stretch")
                                    val next = order[(order.indexOf(displayPrefs.pictureFit) + 1) % order.size]
                                    PlayerDevicePrefs.update { it.copy(pictureFit = next) }
                                    hudPoke++
                                },
                            )
                        }
                        item {
                            CinemaPill(
                                icon = Icons.Default.Brightness6,
                                label = "${(displayPrefs.brightness * 100).roundToInt()}%",
                                onClick = {
                                    val steps = listOf(1.0f, 0.80f, 0.60f, 0.45f, 0.30f)
                                    val curIdx = steps.indexOfFirst { kotlin.math.abs(it - displayPrefs.brightness) < 0.08f }
                                    val next = steps[(curIdx + 1) % steps.size]
                                    PlayerDevicePrefs.update { it.copy(brightness = next) }
                                    hudPoke++
                                },
                            )
                        }
                        if (item.itemType == "youtube" && !item.parentId.isNullOrBlank() && onOpenChannel != null) {
                            item {
                                CinemaPill(
                                    icon = Icons.Default.PlayArrow,
                                    label = "Channel",
                                    onClick = { onOpenChannel(item.parentId) },
                                )
                            }
                        }
                    }
                }
            }
            }
        }

        // Crisp skip feedback pill ("« -10s" / "+10s »") when seeking with TV remote
        AnimatedVisibility(
            visible = skipFeedbackText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 84.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.Black.copy(alpha = 0.82f))
                    .border(1.5.dp, SoulSyncColors.AccentLight, RoundedCornerShape(999.dp))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(
                    text = skipFeedbackText.orEmpty(),
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // skip intro / recap / credits, bottom right over the picture
        if (skipMarkers.isNotEmpty() && !minimized) {
            val skipNow = net.ssync.player.VideoSkips.at(skipMarkers, positionMs / 1000.0, durationMs / 1000.0)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                VideoSkipButton(
                    skip = skipNow,
                    mode = skipNow?.let { net.ssync.player.VideoSkips.mode(playerSettings, it.kind) } ?: "ask",
                    hudVisible = showHud,
                    onSkip = { sk ->
                        seekOrTranscode((sk.toSeconds * 1000).toLong())
                        hudPoke++
                    },
                    onWatchIt = { sk -> seekOrTranscode((sk.fromSeconds * 1000).toLong()) },
                    onReleaseFocus = { if (runCatching { rootFocus.requestFocus() }.isFailure) runCatching { playPauseFocus.requestFocus() } },
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(end = if (isTv) 56.dp else 20.dp, bottom = if (showHud) (if (isTv) 230.dp else 190.dp) else (if (isTv) 72.dp else 40.dp)),
                )
            }
        }

        // reactions rising over the picture, and the tray to make one
        socialPlayback?.let { sp ->
            ReactionBurstLayer(sp.bursts)
            if (reactOpen) {
                // composed after the player's own Back, so Back closes the tray first
                BackHandler {
                    if (isTv && runCatching { playPauseFocus.requestFocus() }.isFailure) runCatching { rootFocus.requestFocus() }
                    reactOpen = false
                }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    ReactionTray(
                        onPick = { e ->
                            reactPoke++
                            hudPoke++
                            socialHaptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            scope.launch { sp.react(e, effectivePositionMs()) }
                        },
                        requestFocus = isTv,
                        modifier = Modifier.padding(bottom = if (isTv) 220.dp else 176.dp),
                    )
                }
            }
        }
        shareMomentAt?.let { at ->
            ShareSheet(
                api = api,
                item = net.ssync.player.ShareItem(
                    itemType = item.itemType,
                    itemId = item.itemId,
                    title = item.title,
                    subtitle = item.subtitle.ifBlank { null },
                    artwork = shareArtwork(api, item.artworkUrl),
                    parentId = item.parentId,
                ),
                atSeconds = at,
                onDismiss = {
                    shareMomentAt = null
                    if (resumeAfterShare) exoPlayer.play()
                    resumeAfterShare = false
                },
            )
        }

        // Fullscreen Watch Party Curtain Unfurl, Live Sync, Pee Break Alert, 5s Resume Countdown & Dual-Side Emoji Reactions
        if (!item.partyId.isNullOrBlank()) {
            WatchPartyFullscreenReactions(
                partyId = item.partyId,
                movieTitle = item.title,
                playingItemId = item.itemId,
                api = api,
                exoPlayer = exoPlayer,
                currentPositionMs = { effectivePositionMs() },
                onSeekMs = { seekOrTranscode(it) },
                hudVisible = showHud,
                onInteract = { hudPoke++ },
                onLeaveParty = {
                    val pid = item.partyId
                    scope.launch {
                        api.leaveWatchParty(pid)
                    }
                    onLeaveParty?.invoke()
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (showTracksSheet) {
            AdaptiveTvSheet(
                onDismissRequest = { showTracksSheet = false },
                containerColor = SoulSyncColors.Surface,
                contentColor = Color.White,
            ) {
                val tracks = exoPlayer.currentTracks
                val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                val canSearchSubs = (item.itemType == "movie" || item.itemType == "episode") && item.itemId.toIntOrNull() != null
                var sheetTab by remember { mutableStateOf("tracks") } // "tracks" | "search"
                var subLang by remember { mutableStateOf("en") }
                var subCandidates by remember { mutableStateOf<List<SubtitleCandidate>>(emptyList()) }
                var searchingSubs by remember { mutableStateOf(false) }
                var subStatus by remember { mutableStateOf<String?>(null) }

                LaunchedEffect(sheetTab, subLang) {
                    if (sheetTab == "search" && canSearchSubs) {
                        searchingSubs = true
                        subStatus = null
                        val idInt = item.itemId.toInt()
                        when (val res = api.searchSubtitles(item.itemType, idInt, subLang)) {
                            is MusicApiResult.Success -> subCandidates = res.data
                            is MusicApiResult.Error -> subStatus = res.message
                            MusicApiResult.DeviceRevoked -> Unit
                        }
                        searchingSubs = false
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 28.dp)
                        .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Audio & Subtitles", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        if (canSearchSubs) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.4f))
                                    .border(1.dp, SoulSyncColors.Line, CircleShape)
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                listOf("tracks" to "Tracks", "search" to "Find Subtitles").forEach { (key, label) ->
                                    val on = sheetTab == key
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.25f) else Color.Transparent)
                                            .clickable { sheetTab = key }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                    ) {
                                        Text(
                                            text = label,
                                            color = if (on) Color.White else SoulSyncColors.TextSecondary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (sheetTab == "tracks") {
                        if (isRemoteStream && canTranscode && item.itemId.toIntOrNull() != null && hlsQualities.isNotEmpty()) {
                            Text("VIDEO QUALITY", color = SoulSyncColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            TrackOptionRow(
                                label = "Direct Play (Original)",
                                selected = selectedQuality == "direct" && !usingTranscode,
                            ) {
                                val resumeAt = effectivePositionMs()
                                startHlsQualityAt("direct", resumeAt)
                                showTracksSheet = false
                            }
                            hlsQualities.forEach { q ->
                                val qLabel = if (q.id == "original") "${q.label} (HLS)" else q.label
                                TrackOptionRow(
                                    label = qLabel,
                                    selected = selectedQuality == q.id,
                                ) {
                                    val resumeAt = effectivePositionMs()
                                    startHlsQualityAt(q.id, resumeAt)
                                    showTracksSheet = false
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        Text("AUDIO TRACKS", color = SoulSyncColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        if (usingTranscode && serverSubs.audio.size > 1) {
                            // a converted stream carries one track: the file's list comes from the server
                            ServerAudioRows(serverSubs.audio, audioIndex, onPickServerAudio)
                        } else if (audioGroups.isEmpty()) {
                            Text("Default audio stream", color = SoulSyncColors.TextSoft, fontSize = 13.sp)
                        } else {
                            audioGroups.forEachIndexed { gIdx, group ->
                                val fmt = group.getTrackFormat(0)
                                val label = listOfNotNull(fmt.label, fmt.language?.uppercase()).joinToString(" · ")
                                    .ifBlank { "Audio Track ${gIdx + 1}" }
                                TrackOptionRow(label = label, selected = group.isSelected) {
                                    if (!usingTranscode) audioIndex = gIdx
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                        .buildUpon()
                                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                                        .build()
                                    showTracksSheet = false
                                }
                            }
                        }
                        if (canAudioSync) {
                            Spacer(modifier = Modifier.height(4.dp))
                            AudioSyncControl(applied = audioDelayMs, steps = audioDelaySteps)
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        Text("SUBTITLES", color = SoulSyncColors.TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        TrackOptionRow(
                            label = "Off",
                            selected = textGroups.none { it.isSelected } && serverSubs.selected == null,
                        ) {
                            serverSubs.select(null)
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                            showTracksSheet = false
                        }
                        // the server's text subtitles, drawn by the app (works on a converted stream too)
                        val serverText = serverSubs.textSubtitles
                        serverText.forEach { sub ->
                            ServerSubtitleRow(sub = sub, selected = serverSubs.selected?.id == sub.id) {
                                serverSubs.select(sub)
                                showTracksSheet = false
                            }
                        }
                        // the player's own ones: all of them, or only picture ones the server can't send as text
                        val imageMimes = setOf(MimeTypes.APPLICATION_PGS, MimeTypes.APPLICATION_VOBSUB, MimeTypes.APPLICATION_DVBSUBS)
                        val ownGroups = if (serverText.isEmpty()) {
                            textGroups
                        } else {
                            textGroups.filter { it.getTrackFormat(0).sampleMimeType in imageMimes }
                        }
                        ownGroups.forEachIndexed { gIdx, group ->
                            val fmt = group.getTrackFormat(0)
                            val label = listOfNotNull(fmt.label, fmt.language?.uppercase()).joinToString(" · ")
                                .ifBlank { "Subtitle ${gIdx + 1}" }
                            TrackOptionRow(label = label, selected = group.isSelected && serverSubs.selected == null) {
                                serverSubs.select(null)
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                                    .build()
                                showTracksSheet = false
                            }
                        }
                        if (serverSubs.selected != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            when {
                                serverSubs.loadingCues -> Text("Loading subtitle…", color = SoulSyncColors.TextSoft, fontSize = 12.sp)
                                serverSubs.cueError != null -> Text(serverSubs.cueError.orEmpty(), color = SoulSyncColors.AccentLight, fontSize = 12.sp)
                            }
                            SubtitleDelayControl(serverSubs)
                        }
                    } else {
                        // Find Subtitles via SoulSync's subtitle providers
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(SUB_LANGS, key = { it }) { code ->
                                val on = subLang == code
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (on) SoulSyncColors.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f))
                                        .border(1.dp, if (on) SoulSyncColors.Accent.copy(alpha = 0.6f) else SoulSyncColors.Line, CircleShape)
                                        .clickable { subLang = code }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(code.uppercase(), color = if (on) Color.White else SoulSyncColors.TextSoft, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        if (serverSubs.canAi) {
                            AiSubtitleRow(state = serverSubs, lang = subLang) { made ->
                                serverSubs.select(made)
                                showTracksSheet = false
                            }
                        }
                        if (subStatus != null) {
                            Text(subStatus!!, color = SoulSyncColors.AccentLight, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (searchingSubs) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(color = SoulSyncColors.AccentLight, modifier = Modifier.size(22.dp))
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("Searching subtitle providers…", color = SoulSyncColors.TextSoft, fontSize = 13.sp)
                            }
                        } else if (subCandidates.isEmpty()) {
                            Text("No subtitle matches found for ${subLang.uppercase()}.", color = SoulSyncColors.TextSecondary, fontSize = 13.sp)
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(subCandidates, key = { it.candidateId }) { cand ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color.White.copy(alpha = 0.04f))
                                            .border(
                                                1.dp,
                                                if (cand.hashMatch) SoulSyncColors.Accent.copy(alpha = 0.5f) else SoulSyncColors.Line,
                                                RoundedCornerShape(10.dp),
                                            )
                                            .clickable {
                                                val idInt = item.itemId.toIntOrNull() ?: return@clickable
                                                subStatus = "Downloading subtitle…"
                                                scope.launch {
                                                    when (val r = api.downloadSubtitle(item.itemType, idInt, subLang, cand.candidateId)) {
                                                        is MusicApiResult.Success -> {
                                                            // the new file sits beside the video: show it from the server, no reload
                                                            if (serverSubs.loaded && serverSubs.refreshTracks()) {
                                                                val saved = serverSubs.textSubtitles.lastOrNull {
                                                                    it.external && !it.ai && net.ssync.player.SubtitleLanguages.same(it.language, subLang)
                                                                }
                                                                if (saved != null) {
                                                                    subStatus = "Subtitle saved."
                                                                    serverSubs.select(saved)
                                                                    showTracksSheet = false
                                                                    return@launch
                                                                }
                                                            }
                                                            subStatus = "Subtitle saved! Reloading stream…"
                                                            val resumeAt = effectivePositionMs()
                                                            if (usingTranscode) {
                                                                startTranscodeAt(resumeAt)
                                                            } else {
                                                                exoPlayer.setMediaItem(MediaItem.fromUri(item.streamUrl))
                                                                exoPlayer.seekTo(resumeAt)
                                                                exoPlayer.prepare()
                                                                exoPlayer.playWhenReady = true
                                                            }
                                                            showTracksSheet = false
                                                        }
                                                        is MusicApiResult.Error -> subStatus = r.message
                                                        MusicApiResult.DeviceRevoked -> Unit
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = cand.title.ifBlank { "${cand.provider} (${cand.language})" },
                                                color = Color.White,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = buildString {
                                                    append(cand.provider)
                                                    if (cand.hashMatch) append(" · HASH MATCH")
                                                    if (cand.hi) append(" · HI")
                                                    if (cand.forced) append(" · Forced")
                                                    if (cand.score > 0) append(" · ${cand.score.roundToInt()}%")
                                                },
                                                color = if (cand.hashMatch) SoulSyncColors.AccentLight else SoulSyncColors.TextSecondary,
                                                fontSize = 11.sp,
                                            )
                                        }
                                        Icon(Icons.Default.Download, contentDescription = "Download subtitle", tint = SoulSyncColors.AccentLight, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** React and Send, under the picture: their own function, not more of the HUD's lambda */
@Composable
private fun SocialPills(onReact: () -> Unit, onSend: () -> Unit) {
    CinemaPill(icon = Icons.Outlined.AddReaction, label = "React", onClick = onReact)
    CinemaPill(icon = Icons.AutoMirrored.Filled.Send, label = "Send", onClick = onSend)
}

/** the reactions' heat over the seek bar, when this viewer sees reactions */
@Composable
private fun SocialHeat(
    social: SocialPlayback?,
    durationMs: Long,
    sidePadding: androidx.compose.ui.unit.Dp,
    onSeek: ((Long) -> Unit)?,
) {
    if (social?.sees != true) return
    MomentHeatStrip(
        moments = social.moments,
        durationMs = durationMs,
        modifier = Modifier.padding(horizontal = sidePadding),
        onSeek = onSeek,
    )
}

@Composable
private fun CinemaPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    badge: String? = null,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .dpadFocusable(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(15.dp))
        Text(text = label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        if (badge != null) PillBadge(badge)
    }
}

/** the audio sync on the audio button, "+150" like the web. just text, never focusable */
@Composable
private fun PillBadge(text: String) {
    Text(
        text = text,
        color = Color.White,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(CircleShape)
            .background(SoulSyncColors.Accent.copy(alpha = 0.55f))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
private fun TrackOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) SoulSyncColors.Accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.04f))
            .border(1.dp, if (selected) SoulSyncColors.Accent.copy(alpha = 0.55f) else SoulSyncColors.Line, RoundedCornerShape(10.dp))
            .dpadFocusable(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else SoulSyncColors.TextSoft,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

private fun formatVideoTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0) "%d:%02d:%02d".format(hrs, mins, secs) else "%d:%02d".format(mins, secs)
}

private val PARTY_REACTION_EMOJIS = listOf("🍿", "🔥", "😂", "😮", "👏", "❤️")

private data class FloatingPartyEmoji(
    val uid: String,
    val emoji: String,
    val sender: String,
    val isLeft: Boolean,
    val edgeOffsetDp: Float,
    val swayDp: Float,
)

@Composable
private fun WatchPartyFullscreenReactions(
    partyId: String,
    movieTitle: String,
    /** what's playing here: the room's clock only applies to the room's title */
    playingItemId: String,
    api: PlayerApiClient,
    exoPlayer: ExoPlayer,
    currentPositionMs: () -> Long,
    onSeekMs: (Long) -> Unit,
    hudVisible: Boolean,
    onInteract: () -> Unit,
    onLeaveParty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var party by remember(partyId) { mutableStateOf<net.ssync.player.WatchParty?>(null) }
    var bubbles by remember(partyId) { mutableStateOf<List<FloatingPartyEmoji>>(emptyList()) }
    var muted by remember(partyId) { mutableStateOf(false) }
    var nowMs by remember(partyId) { mutableLongStateOf(System.currentTimeMillis()) }
    var serverOffsetSec by remember(partyId) { mutableStateOf(0.0) }
    var lastLocalActionMs by remember(partyId) { mutableLongStateOf(0L) }
    var rateLimitedUntilMs by remember(partyId) { mutableLongStateOf(0L) }
    var toastMsg by remember(partyId) { mutableStateOf<String?>(null) }
    var chatToasts by remember(partyId) { mutableStateOf<List<Triple<String, String, String>>>(emptyList()) }
    var chatOpen by remember(partyId) { mutableStateOf(false) }
    var chatInput by remember(partyId) { mutableStateOf("") }
    var unreadChat by remember(partyId) { mutableStateOf(0) }
    var videoEnded by remember(partyId) { mutableStateOf(false) }

    // Full-viewport velvet theater curtain unfurl directly over the video player
    var curtainMounted by remember(partyId) { mutableStateOf(true) }
    var curtainOpen by remember(partyId) { mutableStateOf(false) }

    val seenIds = remember(partyId) { HashSet<Int>() }
    var initialized by remember(partyId) { mutableStateOf(false) }
    val reactionTimestamps = remember(partyId) { mutableListOf<Long>() }

    fun spawnChatToast(uid: String, sender: String, body: String) {
        chatToasts = (chatToasts.takeLast(2)) + Triple(uid, sender, body)
        scope.launch {
            delay(5500L)
            chatToasts = chatToasts.filterNot { it.first == uid }
        }
    }

    fun showToast(msg: String) {
        toastMsg = msg
        scope.launch {
            delay(3000L)
            if (toastMsg == msg) toastMsg = null
        }
    }

    LaunchedEffect(partyId) {
        curtainMounted = true
        curtainOpen = false
        delay(420L)
        curtainOpen = true
        delay(2200L)
        curtainMounted = false
    }

    LaunchedEffect(partyId) {
        while (true) {
            delay(200L)
            nowMs = System.currentTimeMillis()
            videoEnded = exoPlayer.playbackState == Player.STATE_ENDED
        }
    }

    fun spawn(uid: String, emoji: String, sender: String, seed: Int) {
        val positiveSeed = seed and 0x7FFFFFFF
        val isLeft = (positiveSeed % 2 == 0)
        val edgeDp = (18f + (((positiveSeed % 62) * 23) % 62)).coerceIn(12f, 84f)
        val sway = (if (positiveSeed % 3 == 0) 1f else -1f) * (11f + (positiveSeed % 15))
        val bubble = FloatingPartyEmoji(uid, emoji, sender, isLeft, edgeDp, sway)
        bubbles = (bubbles.takeLast(18)) + bubble
        scope.launch {
            delay(3300L)
            bubbles = bubbles.filterNot { it.uid == uid }
        }
    }

    var lastSyncSeekMs by remember { mutableLongStateOf(0L) }

    fun applyPartySync(p: net.ssync.player.WatchParty) {
        party = p
        if (p.serverNow > 0.0) {
            serverOffsetSec = p.serverNow - (System.currentTimeMillis() / 1000.0)
        }
        // another title is playing (the next episode): the room's clock isn't its
        if (p.itemId.isNotBlank() && p.itemId != playingItemId) return
        val estServerNow = (System.currentTimeMillis() / 1000.0) + serverOffsetSec
        // a poll cycle plus the request, as the web player: a poll that left
        // before this viewer's change landed mustn't undo it
        val recentlyActed = (System.currentTimeMillis() - lastLocalActionMs) < 3000L
        // a seek this sync made is still landing (a transcode restarting, or
        // buffering at the new spot): seeking again restarted it every poll
        val settling = exoPlayer.playbackState == Player.STATE_BUFFERING ||
            System.currentTimeMillis() - lastSyncSeekMs < 6000L
        fun syncSeek(ms: Long) {
            if (settling) return
            lastSyncSeekMs = System.currentTimeMillis()
            onSeekMs(ms)
        }
        val inResumeCountdown = (p.resumeAt ?: 0.0) > estServerNow
        val localPosSec = currentPositionMs() / 1000.0

        if (p.status == "paused" || inResumeCountdown) {
            if (exoPlayer.isPlaying && !recentlyActed) {
                exoPlayer.pause()
            }
            val targetSec = if (p.position > 0.0) p.position else p.livePosition
            if (kotlin.math.abs(localPosSec - targetSec) > 2.5 && !recentlyActed) {
                syncSeek((targetSec * 1000.0).toLong())
            }
        } else if (p.status == "playing" && !inResumeCountdown) {
            if (!exoPlayer.isPlaying && !recentlyActed) {
                if (kotlin.math.abs(localPosSec - p.livePosition) > 2.5) {
                    syncSeek((p.livePosition * 1000.0).toLong())
                }
                exoPlayer.play()
            } else if (exoPlayer.isPlaying && kotlin.math.abs(localPosSec - p.livePosition) > 4.5 && !recentlyActed) {
                syncSeek((p.livePosition * 1000.0).toLong())
            }
        }
    }

    LaunchedEffect(partyId) {
        while (true) {
            val res = api.fetchWatchParty(partyId)
            if (res is MusicApiResult.Success) {
                val fetched = res.data
                applyPartySync(fetched)
                val msgs = fetched.messages
                if (!initialized) {
                    initialized = true
                    msgs.forEach { seenIds += it.id }
                } else {
                    for (m in msgs) {
                        if (seenIds.add(m.id)) {
                            val body = m.body.trim()
                            val isReaction = m.kind == "reaction" || body in PARTY_REACTION_EMOJIS || body.startsWith("🚽")
                            if (isReaction && !muted) {
                                spawn("srv-${m.id}", body, m.profile?.name.orEmpty(), m.id)
                            } else if (m.kind == "chat" && body.isNotEmpty()) {
                                if (!muted && !chatOpen) {
                                    spawnChatToast("chat-${m.id}", m.profile?.name ?: "Someone", body)
                                }
                                if (!chatOpen) unreadChat += 1
                            }
                        }
                    }
                }
            }
            delay(1800L)
        }
    }

    val estServerNow = (nowMs / 1000.0) + serverOffsetSec
    val resumeRemainingSec = party?.resumeAt?.let { ra ->
        if (ra > estServerNow) kotlin.math.ceil(ra - estServerNow).toInt().coerceAtLeast(1) else null
    }

    // Automatically start playback the exact moment the 5-second countdown hits 0
    var prevResumeRemaining by remember(partyId) { mutableStateOf<Int?>(null) }
    LaunchedEffect(resumeRemainingSec, party?.status) {
        if (prevResumeRemaining != null && resumeRemainingSec == null && party?.status == "playing") {
            if (!exoPlayer.isPlaying) {
                exoPlayer.play()
            }
        }
        prevResumeRemaining = resumeRemainingSec
    }

    val me = party?.members?.firstOrNull { it.you }
    val peeBreak = party?.peeBreak
    val peeEndsRemainingSec = peeBreak?.let { pb ->
        if (pb.endsAt > estServerNow) kotlin.math.ceil(pb.endsAt - estServerNow).toInt().coerceAtLeast(0) else 0
    } ?: 0
    val isMyPeeBreak = peeBreak != null && me?.profileId == peeBreak.profileId
    val canResumePeeBreak = isMyPeeBreak || (party?.isHost == true)
    val peeCooldownSec = party?.peeCooldownRemaining ?: 0
    val isRateLimited = nowMs < rateLimitedUntilMs

    fun triggerTogglePauseResume() {
        val p = party ?: return
        lastLocalActionMs = System.currentTimeMillis()
        val posSec = currentPositionMs() / 1000.0
        scope.launch {
            if (p.status == "playing" && resumeRemainingSec == null) {
                exoPlayer.pause()
                val r = api.updateWatchPartyState(p.id, action = "pause", position = posSec)
                if (r is MusicApiResult.Success) applyPartySync(r.data)
            } else {
                val r = api.updateWatchPartyState(p.id, action = "resume", position = posSec)
                if (r is MusicApiResult.Success) applyPartySync(r.data)
            }
        }
    }

    fun triggerPeeBreak() {
        val p = party ?: return
        lastLocalActionMs = System.currentTimeMillis()
        val posSec = currentPositionMs() / 1000.0
        exoPlayer.pause()
        scope.launch {
            when (val r = api.updateWatchPartyState(p.id, action = "pee_break", position = posSec)) {
                is MusicApiResult.Success -> {
                    applyPartySync(r.data)
                    spawn("pee-L-${System.nanoTime()}", "🚽💨", "You", 2)
                    spawn("pee-R-${System.nanoTime()}", "🚽💨", "You", 3)
                    api.postWatchPartyChat(p.id, "reaction", "🚽💨")
                }
                is MusicApiResult.Error -> showToast(r.message)
                MusicApiResult.DeviceRevoked -> Unit
            }
        }
    }

    fun sendEmojiReaction(emoji: String) {
        val now = System.currentTimeMillis()
        reactionTimestamps.removeAll { now - it >= 4_000L }
        if (reactionTimestamps.size >= 5) {
            rateLimitedUntilMs = now + 2_800L
            showToast("Whoa! Emoji cooldown (3s)…")
            return
        }
        reactionTimestamps += now
        if (reactionTimestamps.size >= 5) {
            rateLimitedUntilMs = now + 2_500L
        }
        val seed = (now.toInt() + reactionTimestamps.size * 19)
        spawn("local-$now-${reactionTimestamps.size}", emoji, "You", seed)
        scope.launch {
            val r = api.postWatchPartyChat(partyId, "reaction", emoji)
            if (r is MusicApiResult.Success) seenIds += r.data.id
        }
    }

    Box(modifier = modifier) {
        // 1. Dual-Side (Left + Right Edge) Floating Emoji Reaction Lanes
        if (!muted) {
            bubbles.forEach { b ->
                key(b.uid) {
                    val safeEdge = b.edgeOffsetDp.coerceAtLeast(0f)
                    FloatingReactionBubble(
                        bubble = b,
                        modifier = Modifier
                            .align(if (b.isLeft) Alignment.BottomStart else Alignment.BottomEnd)
                            .padding(
                                start = if (b.isLeft) safeEdge.dp else 0.dp,
                                end = if (!b.isLeft) safeEdge.dp else 0.dp,
                                bottom = 104.dp,
                            ),
                    )
                }
            }
        }

        // 2. 🚽 5-Minute Pee Break Intermission Banner at Top-Center
        if (peeBreak != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 64.dp, start = 16.dp, end = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xEE1F1408))
                    .border(1.5.dp, Color(0xFFFBBF24).copy(alpha = 0.65f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(text = "🚽", fontSize = 26.sp)
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = "${peeBreak.profile?.name ?: "Someone"} needs a 5-min pee break!",
                        color = Color(0xFFFEF3C7),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = if (peeEndsRemainingSec > 0) {
                            "Stream paused · ${formatVideoTime(peeEndsRemainingSec * 1000L)} remaining"
                        } else {
                            "5 minutes up — ready to resume!"
                        },
                        color = Color(0xFFFCD34D),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (canResumePeeBreak) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFF10B981))
                            .clickable {
                                onInteract()
                                triggerTogglePauseResume()
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = if (isMyPeeBreak) "✓ I'm Back (5s)" else "Resume (5s)",
                            color = Color(0xFF041B11),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }
        }

        // 3. Synchronized 5-Second Resume Countdown Overlay in Center
        if (resumeRemainingSec != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x77060910)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xEB0B0F19))
                        .border(1.5.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(22.dp))
                        .padding(horizontal = 32.dp, vertical = 22.dp),
                ) {
                    Text(
                        text = "EVERYONE READY · SYNCHRONIZED RESUME",
                        color = Color(0xFFA5B4FC),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.4.sp,
                    )
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .clip(CircleShape)
                            .background(Color(0x384F46E5))
                            .border(3.dp, Color(0xFF818CF8), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "$resumeRemainingSec",
                            color = Color.White,
                            fontSize = 42.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                    Text(
                        text = "Resuming together…",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Toast alert for cooldowns
        if (toastMsg != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 18.dp, bottom = 156.dp)
                    .clip(CircleShape)
                    .background(Color(0xEA0F121C))
                    .border(1.dp, Color(0xFFFBBF24).copy(alpha = 0.5f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = toastMsg.orEmpty(),
                    color = Color(0xFFFDE68A),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // 4. Sleek Frosted Watch Party Social & Control Dock inside the Cinema HUD
        AnimatedVisibility(
            visible = hudVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 14.dp, bottom = 104.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0xD80A0D16))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
            ) {
                // Party Pause / 5s Countdown Resume button
                val isPaused = party?.status == "paused"
                val pauseDisabled = peeBreak != null && !canResumePeeBreak
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (isPaused) Color(0x3834D399) else Color.White.copy(alpha = 0.10f),
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                        .clickable(enabled = !pauseDisabled) {
                            onInteract()
                            triggerTogglePauseResume()
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = if (isPaused) "▶ Resume (5s)" else "⏸ Pause",
                        color = if (isPaused) Color(0xFF6EE7B7) else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }

                // 🚽 5-Minute Pee Break Button (10m per-user cooldown, modifier = Modifier.dpadFocusable(androidx.compose.foundation.shape.RoundedCornerShape(999.dp)),)
                val cooldownMin = ((peeCooldownSec + 59) / 60).coerceAtLeast(1)
                val peeDisabled = peeCooldownSec > 0 || peeBreak != null
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (peeCooldownSec > 0) Color.White.copy(alpha = 0.05f) else Color(0x33F59E0B),
                        )
                        .border(1.dp, Color(0xFFFBBF24).copy(alpha = 0.38f), CircleShape)
                        .clickable(enabled = !peeDisabled) {
                            onInteract()
                            triggerPeeBreak()
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = if (peeCooldownSec > 0) "🚽 ${cooldownMin}m" else "🚽 Pee",
                        color = if (peeCooldownSec > 0) Color.White.copy(alpha = 0.45f) else Color(0xFFFDE68A),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                }

                PARTY_REACTION_EMOJIS.forEach { emoji ->
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !isRateLimited) {
                                onInteract()
                                sendEmojiReaction(emoji)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = emoji,
                            fontSize = 17.sp,
                            color = Color.White.copy(alpha = if (isRateLimited) 0.35f else 1f),
                        )
                    }
                }
                Text(
                    text = if (unreadChat > 0 && !chatOpen) "💬 $unreadChat" else "💬",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .padding(start = 2.dp)
                        .clip(CircleShape)
                        .background(if (chatOpen) Color(0x666366F1) else Color.White.copy(alpha = 0.12f))
                        .border(1.dp, Color(0x55A5B4FC), CircleShape)
                        .clickable {
                            onInteract()
                            chatOpen = !chatOpen
                            if (chatOpen) unreadChat = 0
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Text(
                    text = if (muted) "Off" else "Live",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .padding(start = 2.dp)
                        .clip(CircleShape)
                        .background(if (muted) Color(0x44F43F5E) else Color.White.copy(alpha = 0.12f))
                        .clickable {
                            onInteract()
                            muted = !muted
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Text(
                    text = "Leave",
                    color = Color(0xFFFDA4AF),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier
                        .padding(start = 2.dp)
                        .clip(CircleShape)
                        .background(Color(0x38F43F5E))
                        .border(1.dp, Color(0x77F43F5E), CircleShape)
                        .clickable {
                            onInteract()
                            onLeaveParty()
                        }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                )
            }
        }

        // 4b. Top-Right "Who's Here" Presence Strip (when HUD is visible)
        val liveParty = party
        if (hudVisible && liveParty != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 56.dp, end = 16.dp)
                    .clip(CircleShape)
                    .background(Color(0xC80A0D16))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (liveParty.status == "playing") Color(0xFF22C55E) else Color(0xFFF59E0B)),
                )
                Text(
                    text = "${liveParty.memberCount} watching",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                liveParty.members.take(4).forEach { m ->
                    val onBreak = peeBreak?.profileId == m.profileId
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (onBreak) Color(0xFFF59E0B) else Color(0xCC6366F1))
                            .border(1.dp, Color(0xFF0B0F19), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (onBreak) "🚽" else (m.profile?.name ?: "?").take(1).uppercase(),
                            color = if (onBreak) Color.Black else Color.White,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                }
            }
        }

        // 4c. Auto-Fading Live Chat Toasts (bottom-left, non-intrusive)
        if (!muted && !chatOpen && chatToasts.isNotEmpty()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = if (hudVisible) 150.dp else 28.dp, end = 80.dp),
            ) {
                chatToasts.forEach { (_, sender, body) ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xC80A0D16))
                            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(sender, color = Color(0xFFA5B4FC), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                        Text(body, color = Color.White, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        // 4d. Slide-Over In-Player Chat Panel
        if (chatOpen && liveParty != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 14.dp, top = 64.dp, bottom = 148.dp)
                    .width(290.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xE80A0D16))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "PARTY CHAT · ${liveParty.memberCount} LIVE",
                        color = Color(0xFFC7D2FE),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.8.sp,
                    )
                    Text(
                        text = "✕",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.1f))
                            .clickable { chatOpen = false }
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                val chatMsgs = liveParty.messages.filter { it.kind != "reaction" }.takeLast(30)
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(chatMsgs, key = { "inplayer-msg-${it.id}" }) { m ->
                        if (m.kind == "system") {
                            Text(
                                text = "${m.profile?.name ?: "Someone"} ${m.body.lowercase()}",
                                color = Color.White.copy(alpha = 0.55f),
                                fontSize = 11.sp,
                            )
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(
                                    text = m.profile?.name ?: "Someone",
                                    color = Color(0xFFA5B4FC),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = m.body,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.material3.OutlinedTextField(
                        value = chatInput,
                        onValueChange = { chatInput = it },
                        placeholder = { Text("Message…", fontSize = 12.sp, color = Color.White.copy(alpha = 0.5f)) },
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 12.sp),
                        modifier = Modifier.weight(1f).height(46.dp),
                    )
                    Text(
                        text = "Send",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFF6366F1))
                            .clickable {
                                val txt = chatInput.trim()
                                if (txt.isNotEmpty()) {
                                    chatInput = ""
                                    scope.launch {
                                        val r = api.postWatchPartyChat(liveParty.id, "chat", txt)
                                        if (r is MusicApiResult.Success) seenIds += r.data.id
                                        (api.fetchWatchParty(liveParty.id) as? MusicApiResult.Success)?.let { party = it.data }
                                    }
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }

        // 4e. Post-Credits Lounge Overlay when Movie Ends
        if (videoEnded && liveParty != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xB8060910)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .padding(24.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0xF00D111D))
                        .border(1.5.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(22.dp))
                        .padding(horizontal = 28.dp, vertical = 22.dp),
                ) {
                    Text(
                        text = "★ CREDITS ROLLED ★",
                        color = Color(0xFFA5B4FC),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 2.sp,
                    )
                    Text(
                        text = liveParty.title,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                    )
                    Text(
                        text = "Hope everyone enjoyed the show!",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 13.sp,
                    )
                    Text(
                        text = "Leave Party",
                        color = Color.Black,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable { onLeaveParty() }
                            .padding(horizontal = 20.dp, vertical = 9.dp),
                    )
                }
            }
        }

        // 5. Full-Viewport Velvet Theater Curtain Unfurl directly over the Video Player
        if (curtainMounted) {
            val openFrac by androidx.compose.animation.core.animateFloatAsState(
                targetValue = if (curtainOpen) 1f else 0f,
                animationSpec = androidx.compose.animation.core.tween(
                    durationMillis = 1900,
                    easing = androidx.compose.animation.core.FastOutSlowInEasing,
                ),
                label = "fullscreen_velvet_curtains",
            )
            val velvetPleats = remember {
                Brush.horizontalGradient(
                    listOf(
                        Color(0xFF6B0714),
                        Color(0xFFA81226),
                        Color(0xFF4A030D),
                        Color(0xFF960E20),
                        Color(0xFF590511),
                        Color(0xFFA81226),
                        Color(0xFF6B0714),
                    ),
                )
            }
            androidx.compose.foundation.layout.BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
            ) {
                val halfW = maxWidth * 0.53f
                val slideOffset = halfW * 0.96f * openFrac

                // Left Pleated Velvet Curtain
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width(halfW)
                        .fillMaxHeight()
                        .offset(x = -slideOffset)
                        .background(velvetPleats)
                        .border(BorderStroke(2.dp, Color(0xAAF6C978))),
                )

                // Right Pleated Velvet Curtain
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(halfW)
                        .fillMaxHeight()
                        .offset(x = slideOffset)
                        .background(velvetPleats)
                        .border(BorderStroke(2.dp, Color(0xAAF6C978))),
                )

                // Top Crimson & Gold Valance
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(28.dp)
                        .offset(y = (-32f * openFrac).dp)
                        .background(velvetPleats)
                        .border(BorderStroke(2.dp, Color(0xCCF6C978))),
                )

                // Feature Presentation Center Plaque (fades out as curtains sweep open)
                if (openFrac < 0.75f) {
                    val plaqueAlpha = (1f - (openFrac / 0.65f)).coerceIn(0f, 1f)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .graphicsLayer {
                                alpha = plaqueAlpha
                                scaleX = 1f + openFrac * 0.08f
                                scaleY = 1f + openFrac * 0.08f
                            }
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xD80A060C))
                            .border(1.5.dp, Color(0x99F6C978), RoundedCornerShape(18.dp))
                            .padding(horizontal = 28.dp, vertical = 18.dp),
                    ) {
                        Text(
                            text = "★ FEATURE PRESENTATION ★",
                            color = Color(0xFFF6C978),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 2.sp,
                        )
                        Text(
                            text = party?.title ?: movieTitle,
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingReactionBubble(
    bubble: FloatingPartyEmoji,
    modifier: Modifier = Modifier,
) {
    val progress = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(bubble.uid) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.tween(
                durationMillis = 3200,
                easing = androidx.compose.animation.core.FastOutSlowInEasing,
            ),
        )
    }
    val p = progress.value
    val yOffset = (-300f * p).dp
    val xOffset = (kotlin.math.sin(p * Math.PI * 2.0).toFloat() * bubble.swayDp).dp
    val alpha = when {
        p < 0.12f -> p / 0.12f
        p > 0.72f -> ((1f - p) / 0.28f).coerceIn(0f, 1f)
        else -> 1f
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .graphicsLayer {
                this.alpha = alpha
                translationX = xOffset.toPx()
                translationY = yOffset.toPx()
            },
    ) {
        Text(text = bubble.emoji, fontSize = 28.sp)
        if (bubble.sender.isNotBlank()) {
            Text(
                text = bubble.sender,
                color = Color.White.copy(alpha = 0.92f),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0xAA0A0C14))
                    .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .padding(horizontal = 7.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
private fun TrickplayPreviewBubble(
    manifest: TrickplayManifest,
    positionMs: Long,
    itemType: String,
    itemId: Int,
    api: PlayerApiClient,
    httpClient: OkHttpClient,
    cache: android.util.LruCache<Int, android.graphics.Bitmap>,
    modifier: Modifier = Modifier,
) {
    val interval = manifest.intervalS.coerceAtLeast(1)
    val cols = manifest.cols.coerceAtLeast(1)
    val rows = manifest.rows.coerceAtLeast(1)
    val perSprite = cols * rows
    val maxIdx = (manifest.spriteCount.coerceAtLeast(1) * perSprite - 1).coerceAtLeast(0)
    val tileIdx = ((positionMs.coerceAtLeast(0L) / 1000L) / interval).toInt().coerceIn(0, maxIdx)
    val spriteIdx = tileIdx / perSprite
    val within = tileIdx % perSprite
    val col = within % cols
    val row = within / cols

    var spriteBitmap by remember(spriteIdx) { mutableStateOf(cache.get(spriteIdx)) }
    LaunchedEffect(spriteIdx, itemType, itemId) {
        val hit = cache.get(spriteIdx)
        if (hit != null) {
            spriteBitmap = hit
            return@LaunchedEffect
        }
        val url = api.trickplaySpriteUrl(itemType, itemId, spriteIdx)
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(url).get().build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body?.byteStream()?.let { android.graphics.BitmapFactory.decodeStream(it) }
                }
            }.getOrNull()
        }
        if (decoded != null) {
            cache.put(spriteIdx, decoded)
            spriteBitmap = decoded
        }
    }

    val bmp = spriteBitmap ?: return
    val tileW = (bmp.width / cols).coerceAtLeast(1)
    val tileH = (bmp.height / rows).coerceAtLeast(1)
    val srcOffset = IntOffset(col * tileW, row * tileH)
    val srcSize = IntSize(tileW, tileH)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .width(192.dp)
                .height(108.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black)
                .border(1.5.dp, Color.White.copy(alpha = 0.72f), RoundedCornerShape(10.dp)),
        ) {
            androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
                drawImage(
                    image = bmp.asImageBitmap(),
                    srcOffset = srcOffset,
                    srcSize = srcSize,
                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                )
            }
        }
        Text(
            text = formatVideoTime(positionMs),
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(CircleShape)
                .background(Color(0xCC0A0C14))
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

/** picture in picture, between the video overlay and MainActivity */
internal object PipState {
    /** a phone's full-screen video is playing: leaving the app shrinks it */
    var canEnter by androidx.compose.runtime.mutableStateOf(false)
    /** the activity is the small window now: only the picture shows */
    var inPip by androidx.compose.runtime.mutableStateOf(false)
}
