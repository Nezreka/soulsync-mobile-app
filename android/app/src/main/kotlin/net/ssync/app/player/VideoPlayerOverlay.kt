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
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.AddReaction
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.DontMemoize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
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
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.app.player.skins.staysIn
import net.ssync.player.AudioDelay
import net.ssync.player.AudioDelaySteps
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.CecPauseResumes
import net.ssync.player.HlsQualityOption
import net.ssync.player.MediaKeyAction
import net.ssync.player.MediaKeys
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
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.roundToInt

private val VIDEO_SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
// the remote keys that move or press: with the controls up and nothing
// selected, the first of these selects play/pause
private val TV_NAV_KEYS = setOf(
    android.view.KeyEvent.KEYCODE_DPAD_UP,
    android.view.KeyEvent.KEYCODE_DPAD_DOWN,
    android.view.KeyEvent.KEYCODE_DPAD_LEFT,
    android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
    android.view.KeyEvent.KEYCODE_DPAD_CENTER,
    android.view.KeyEvent.KEYCODE_ENTER,
)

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
    /** what plays after this one (the up next card shows it) */
    nextVideo: ActivePlayable? = null,
    onVideoEnded: (() -> Unit)? = null,
    /** the next button: a person's own Next (the resume ask waits for them) */
    onSkipNext: (() -> Unit)? = null,
    /** the previous button has somewhere to go (what played before, or the episode before) */
    hasPrevious: Boolean = false,
    onPrevious: (() -> Unit)? = null,
    /** played to its end with autoplay on (the coordinator counts these for "still watching?") */
    onPlayedToEnd: (() -> Unit)? = null,
    /** "are you still watching?" is up, and its yes */
    stillWatching: Boolean = false,
    onKeepWatching: (() -> Unit)? = null,
    /** a key, a tap: someone's there */
    onActivity: (() -> Unit)? = null,
    onSurfChannel: ((delta: Int) -> Unit)? = null,
    /** a position saved while it plays (every 30s and on pause) */
    onSaveProgress: ((positionMs: Long, durationMs: Long) -> Unit)? = null,
    /** another item from the panel under the picture (an episode of this season) */
    onPlayItem: ((ActivePlayable) -> Unit)? = null,
    /** a page opened from the panel under the picture: the video tucks away first */
    onOpenPage: ((PlayerDestination) -> Unit)? = null,
    /** started over in the player (the chip, the Start over button), from this spot */
    onStartedOver: ((fromMs: Long) -> Unit)? = null,
    /** ended with nothing next (VideoEndReturn): when, so the shell counts down; 0 is playing again */
    onEndWait: ((endedAtMs: Long) -> Unit)? = null,
    /** the player is closing (the shell's exit fade): the focus is the page's again */
    leaving: Boolean = false,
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

    val exoPlayer = remember { videoPlayer(context, pinnedHttpClient) }
    val latestItem by androidx.compose.runtime.rememberUpdatedState(item)
    val latestOnVideoEnded by androidx.compose.runtime.rememberUpdatedState(onVideoEnded)
    val latestHasNext by androidx.compose.runtime.rememberUpdatedState(nextVideo != null)
    val latestOnPlayedToEnd by androidx.compose.runtime.rememberUpdatedState(onPlayedToEnd)
    val latestAutoplay by androidx.compose.runtime.rememberUpdatedState(LocalPlayerSettings.current.autoplayNext)
    // played to its end: the up next card waits here when autoplay is off
    var endedHere by remember(item.streamUrl) { mutableStateOf(false) }
    val latestOnClose by androidx.compose.runtime.rememberUpdatedState(onClose)
    val latestOnEndWait by androidx.compose.runtime.rememberUpdatedState(onEndWait)

    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var positionMs by remember(item.streamUrl) { mutableLongStateOf(item.resumePositionMs.coerceAtLeast(0L)) }
    var durationMs by remember(item.streamUrl) { mutableLongStateOf(item.durationMs.coerceAtLeast(0L)) }
    // how far ahead the player has, on the item's own clock (the tv timeline draws it)
    var bufferedMs by remember(item.streamUrl) { mutableLongStateOf(0L) }

    // the social layer: reactions at moments, others' floating up as they
    // pass, the heat on the seek bar, and sending this moment to someone.
    // a watch party has its own live reactions; the guide and trailers none
    val socialPlayback = if (item.partyId.isNullOrBlank() && !item.isLiveGuide && item.itemType != "trailer") {
        rememberSocialPlayback(api, item.itemType, item.itemId, durationMs)
    } else null
    val played = rememberPlayedFile(item, isRemoteStream)
    // skip intro, recap and credits, from the server's markers (Settings > Playback)
    var skipMarkers by remember(item.itemType, item.itemId) { mutableStateOf<List<net.ssync.player.VideoMarker>>(emptyList()) }
    Part {
        LaunchedEffect(item.itemType, item.itemId) @DontMemoize {
            if (item.itemType != "trailer") SkipSitting.videosStarted++
        }
        LaunchedEffect(item.itemType, played.copy) @DontMemoize {
            val file = played.copy ?: return@LaunchedEffect
            if (item.itemType in setOf("movie", "episode") && !item.isLiveGuide) {
                skipMarkers = (api.fetchMarkers(item.itemType, file.itemId, file.part) as? MusicApiResult.Success)?.data.orEmpty()
            }
        }
    }
    val playerSettings = LocalPlayerSettings.current
    var reactOpen by remember(item.streamUrl) { mutableStateOf(false) }
    var reactPoke by remember { mutableStateOf(0) }
    var shareMomentAt by remember { mutableStateOf<Double?>(null) }
    var resumeAfterShare by remember { mutableStateOf(false) }
    // closing React or Send puts the remote back on its own pill
    val socialFocus = remember { SocialPillFocus() }
    LaunchedEffect(socialPlayback) @DontMemoize {
        val sp = socialPlayback ?: return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { positionMs to isPlaying }.collect { (p, playing) -> sp.tick(p, playing) }
    }
    // the tray tucks itself away after a few quiet seconds on a phone. on a
    // tv it holds the focus, so it stays until Back (or Up past it)
    Part {
        LaunchedEffect(reactOpen, reactPoke) @DontMemoize {
            if (reactOpen && !isTv) {
                kotlinx.coroutines.delay(5_000L)
                reactOpen = false
            }
        }
    }
    var usingTranscode by remember(item.streamUrl) { mutableStateOf(false) }
    var transcodeOffsetMs by remember(item.streamUrl) { mutableLongStateOf(0L) }
    var selectedQuality by remember(item.streamUrl) { mutableStateOf("direct") } // "direct" | "original" | "1080p" | ...
    // auto quality (the device's Auto): the server's pick for this device and
    // connection (AutoPlayback.kt, core/player/auto_quality.py). a rung it
    // picks starts like a hand-picked one, once startHlsQualityAt exists below
    val autoPlayback = remember(item.streamUrl) { AutoPlayback(api, context.applicationContext) }
    var pendingAutoRung by remember(item.streamUrl) { mutableStateOf<String?>(null) }
    // the playable answer's quality badges (QualityBadgeRow)
    var playQuality by remember(item.streamUrl) { mutableStateOf<net.ssync.player.PlayQuality?>(null) }
    var activeHlsSessionId by remember(item.streamUrl) { mutableStateOf<String?>(null) }
    // the converter's signed address, and whether its playlist is what plays now:
    // the whole item in one stream, so it seeks like a file (ConverterHls)
    var converterUrl by remember(item.streamUrl) { mutableStateOf<String?>(null) }
    var playingConverterHls by remember(item.streamUrl) { mutableStateOf(false) }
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
    DisposableEffect(isTv, minimized, isPlaying) @DontMemoize {
        PipState.canEnter = !isTv && !minimized && isPlaying
        onDispose { PipState.canEnter = false }
    }
    LaunchedEffect(inPip) { if (inPip) showHud = false }
    // "play on": a phone driving this screen through the server (RemotePlay)
    Part {
        LaunchedEffect(exoPlayer) @DontMemoize {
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
    }
    var speedIndex by remember { mutableStateOf(1) }
    var showTracksSheet by remember { mutableStateOf(false) }
    // which panel it is: "audio" (tracks, subtitles, sync) or "video" (quality, brightness)
    var tracksMode by remember { mutableStateOf("audio") }
    // the audio sync control, opened from its own pill next to Audio & Subs
    var showSyncSheet by remember { mutableStateOf(false) }
    // plex's chapter picker: the server's chapters (with pictures once made), asked for once per video
    val chapters = rememberChapters(api, item.itemType, played.copy)
    var showChapters by remember(item.itemId) { mutableStateOf(false) }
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
    val filmTracks = played.tracks

    // the first ready of this item: did its resume land (resume on an unseekable file)
    var resumeChecked by remember(item.streamUrl) { mutableStateOf(false) }
    // auto quality's stall count (AutoQualityStepper): up here so a skip can reset it
    val autoStepper = remember(item.streamUrl) { AutoQualityStepper().also { it.settle(android.os.SystemClock.elapsedRealtime()) } }

    // the last start still asking the server where it lands: a newer seek replaces it
    var transcodeStartJob by remember(item.streamUrl) { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun effectivePositionMs(): Long {
        val raw = exoPlayer.currentPosition.coerceAtLeast(0L)
        return when {
            usingTranscode -> ConvertedStream.at(transcodeOffsetMs, raw, transcodeStartJob?.isActive == true)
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

    // ended with nothing next: the shell counts down and goes back to its
    // page (EndReturnCountdown.kt), unless a key or touch comes first
    Part {
        LaunchedEffect(endedHere, minimized, PipState.inPip) @DontMemoize {
            if (!endedHere || !net.ssync.player.VideoEndReturn.returns(latestHasNext, latestItem.isLiveGuide, latestItem.itemType, minimized, PipState.inPip)) {
                latestOnEndWait?.invoke(0L)
                return@LaunchedEffect
            }
            latestOnEndWait?.invoke(android.os.SystemClock.elapsedRealtime())
        }
    }

    fun startTranscodeAt(targetMs: Long, play: Boolean = true) {
        val clamped = targetMs.coerceAtLeast(0L).let {
            if (durationMs > 0L) it.coerceAtMost((durationMs - 1000L).coerceAtLeast(0L)) else it
        }
        usingTranscode = true
        playingConverterHls = false
        played.converted.asked = clamped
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
                    item.itemType, autoPlayback.itemFor(item.itemId), startSec, quality = transcodeQuality,
                    part = autoPlayback.partFor(item.part),
                    delayMs = audioDelayMs, audioIndex = filmTracks.audio, burn = filmTracks.burn,
                    caps = VideoVolume.caps(context),
                )
                if (point != null) {
                    startSec = point.seek
                    transcodeOffsetMs = (point.start * 1000.0).toLong()
                    positionMs = transcodeOffsetMs
                }
            }
            val url = api.transcodeUrl(
                itemType = item.itemType,
                itemId = autoPlayback.itemFor(item.itemId),
                startSec = startSec,
                screenId = transcodeScreenId,
                quality = transcodeQuality,
                part = autoPlayback.partFor(item.part),
                delayMs = audioDelayMs,
                audioIndex = filmTracks.audio,
                burn = filmTracks.burn,
                caps = played.volume.askedWith(playQuality),
                voices = played.sound.askConverter(),
            )
            exoPlayer.setMediaItem(MediaItem.fromUri(url))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = play
        }
    }

    Part {
        LaunchedEffect(item.streamUrl, item.itemType, item.itemId) @DontMemoize {
            playbackError = null
            isBuffering = true
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            if (!isRemoteStream) {
                filmTracks.startAlone()
                exoPlayer.setMediaItem(MediaItem.fromUri(item.streamUrl))
                if (item.resumePositionMs > 0L) {
                    exoPlayer.seekTo(item.resumePositionMs)
                }
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
                return@LaunchedEffect
            }
            if (canTranscode) {
                val useAuto = PlayerDevicePrefs.state.value.videoQuality == "auto" && !item.isLiveGuide &&
                    item.itemType != "trailer" && item.partyId.isNullOrBlank()
                val res = if (useAuto) {
                    autoPlayback.decide(item.itemType, item.itemId, item.part)
                } else {
                    api.fetchPlayable(item.itemType, item.itemId, part = item.part, caps = VideoVolume.caps(context), pick = true)
                }
                filmTracks.startWith((res as? MusicApiResult.Success)?.data?.pick)
                played.copy = PlayingCopy.of(item.itemId, item.part, (res as? MusicApiResult.Success)?.data)
                if (res == null) {
                    // the 4k question was answered no
                    isBuffering = false
                    playbackError = "Not played: converting this 4K video was declined."
                    return@LaunchedEffect
                }
                if (res is MusicApiResult.Success) {
                    val decision = res.data
                    playQuality = decision.quality
                    converterUrl = decision.converterUrl
                    played.sound.starts(decision.loudness, decision.makesFilmSound, decision.quality?.atmos == true)
                    val pick = decision.auto
                    // auto picked another copy that plays as it is (a 1080p one before the 4k)
                    if (pick != null && !pick.converts && !decision.needsTranscode && decision.url.isNotBlank() &&
                        pick.fileId != null && pick.fileId != item.part
                    ) {
                        playingFileId = decision.fileId ?: pick.fileId
                        played.directUrl = decision.url
                        exoPlayer.setMediaItem(MediaItem.fromUri(decision.url))
                        if (item.resumePositionMs > 0L) exoPlayer.seekTo(item.resumePositionMs)
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                        return@LaunchedEffect
                    }
                    // auto picked a smaller rung of this file: the same converted
                    // stream a hand pick uses, so delay, tracks and the stepper agree
                    if (pick != null && pick.converts && pick.quality in AUTO_RUNGS) {
                        playingFileId = decision.fileId
                        if (decision.durationMs > 0L) durationMs = decision.durationMs
                        pendingAutoRung = pick.quality
                        return@LaunchedEffect
                    }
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
    }

    // Load HLS VOD quality options and Trickplay seek thumbnail manifest in parallel
    Part {
        LaunchedEffect(api.baseUrl, item.itemType, played.copy, isRemoteStream) @DontMemoize {
            if (!isRemoteStream || !canTranscode) return@LaunchedEffect
            val idInt = (played.copy ?: return@LaunchedEffect).itemId.toIntOrNull()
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
        LaunchedEffect(item.itemType, item.itemId) @DontMemoize {
            if (item.itemType != "live_tv" || item.itemId.isBlank()) return@LaunchedEffect
            while (true) {
                delay(15_000L)
                // home pressed on a fire tv: nobody is watching, so the tuner is let go
                if (!FireTvAway.away) api.heartbeatLiveTvChannel(item.itemId)
            }
        }
        DisposableEffect(item.streamUrl, item.itemType, item.itemId) @DontMemoize {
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
    }

    fun startHlsQualityAt(quality: String, targetMs: Long, play: Boolean = true) {
        val idInt = item.itemId.toIntOrNull()
        if (!usingTranscode) filmTracks.keepWhatPlays(exoPlayer)
        if (audioDelayMs != 0) {
            // hls and direct play can't move the sound: the converter at this quality can
            val prevSid = activeHlsSessionId
            activeHlsSessionId = null
            if (prevSid != null) scope.launch { api.stopHlsVod(prevSid) }
            selectedQuality = quality
            startTranscodeAt(targetMs, play)
            return
        }
        if (quality == "direct" || idInt == null) {
            val prevSid = activeHlsSessionId
            activeHlsSessionId = null
            if (prevSid != null) scope.launch { api.stopHlsVod(prevSid) }
            selectedQuality = "direct"
            usingTranscode = false
            playingConverterHls = false
            transcodeStartJob?.cancel()
            filmTracks.backToFile()
            played.sound.playsTheFile()
            transcodeOffsetMs = 0L
            playbackError = null
            isBuffering = true
            exoPlayer.stop()
            exoPlayer.setMediaItem(MediaItem.fromUri(played.directUrl))
            if (targetMs > 0L) exoPlayer.seekTo(targetMs)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = play
            return
        }
        val clamped = targetMs.coerceAtLeast(0L).let {
            if (durationMs > 0L) it.coerceAtMost((durationMs - 1000L).coerceAtLeast(0L)) else it
        }
        selectedQuality = quality
        usingTranscode = true
        val signed = converterUrl
        if (signed != null) {
            // the playlist is the whole item: the player's clock is the item's own
            transcodeStartJob?.cancel()
            playingConverterHls = true
            transcodeOffsetMs = 0L
            positionMs = clamped
            playbackError = null
            isBuffering = true
            exoPlayer.stop()
            exoPlayer.setMediaItem(
                MediaItem.Builder()
                    .setUri(net.ssync.player.ConverterHls.playlist(signed, quality, filmTracks.audio, filmTracks.burn, played.sound.askConverter()))
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .build(),
                clamped,
            )
            exoPlayer.prepare()
            exoPlayer.playWhenReady = play
            return
        }
        // an older server: its hls sessions, restarted at every seek
        playingConverterHls = false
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
                audioIndex = filmTracks.audio,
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
                    exoPlayer.playWhenReady = play
                }
                is MusicApiResult.Error -> {
                    playbackError = res.message
                    isBuffering = false
                }
                MusicApiResult.DeviceRevoked -> Unit
            }
        }
    }

    // a fire tv wants its video decoder back the moment home is pressed (FireTvAway).
    // a film waits where it was; a live channel has moved on, so it closes
    val livesOn = item.isLiveGuide || item.itemType == "live_tv" || item.itemType == "trailer"
    FreeDecoderWhenAway(
        player = exoPlayer,
        onLeave = { if (livesOn) latestOnClose(effectivePositionMs(), effectiveDurationMs()) },
        onReturn = { wasPlaying ->
            when {
                livesOn -> Unit
                activeHlsSessionId != null -> startHlsQualityAt(selectedQuality, effectivePositionMs(), play = wasPlaying)
                // the converter's stream starts where it was asked to: ask for this spot
                usingTranscode && !playingConverterHls -> startTranscodeAt(effectivePositionMs(), play = wasPlaying)
                else -> exoPlayer.prepare()
            }
        },
    )

    /** try the picked quality again on a fresh address: the signed one is good for six hours */
    fun retryConverterHls() {
        val at = effectivePositionMs().takeIf { it > 0L } ?: item.resumePositionMs
        playbackError = null
        isBuffering = true
        scope.launch {
            val fresh = api.fetchPlayable(
                item.itemType, autoPlayback.itemFor(item.itemId), part = playingFileId ?: item.part,
                caps = VideoVolume.caps(context),
            )
            (fresh as? MusicApiResult.Success)?.data?.converterUrl?.let { converterUrl = it }
            startHlsQualityAt(selectedQuality, at)
        }
    }

    fun seekOrTranscode(targetMs: Long) {
        autoStepper.settle(android.os.SystemClock.elapsedRealtime()) // a skip is not a stall
        val clamped = targetMs.coerceAtLeast(0L).let {
            if (durationMs > 0L) it.coerceAtMost(durationMs) else it
        }
        when {
            playingConverterHls -> exoPlayer.seekTo(clamped)
            activeHlsSessionId != null && selectedQuality != "direct" -> startHlsQualityAt(selectedQuality, clamped)
            usingTranscode -> startTranscodeAt(clamped)
            // a file the player can't jump into (an mkv whose index sits only at
            // its end, say): seekTo would start it over, the converter starts anywhere
            exoPlayer.playbackState != Player.STATE_IDLE && !exoPlayer.isCurrentMediaItemSeekable ->
                startTranscodeAt(clamped)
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
        val now = effectivePositionMs()
        val from = if (usingTranscode && !playingConverterHls && activeHlsSessionId == null) played.converted.skipsFrom(now) else now
        val target = (from + deltaMs).coerceAtLeast(0L)
        seekOrTranscode(if (total > 0L) target.coerceAtMost(total) else target)
    }

    /** a new audio sync: kept for this file, then the stream reopens at the same spot */
    fun applyAudioDelay(ms: Int) {
        val v = AudioDelay.clamp(ms)
        if (v == audioDelayMs) return
        audioDelays.save(AudioDelay.key(playingFileId, item.itemType, item.itemId), v)
        audioDelayMs = v
        if (!usingTranscode) filmTracks.keepWhatPlays(exoPlayer)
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
        if (index == filmTracks.audio) return
        filmTracks.pickConverted(index)
        val at = effectivePositionMs()
        if ((playingConverterHls || activeHlsSessionId != null) && selectedQuality != "direct") {
            startHlsQualityAt(selectedQuality, at)
        } else {
            startTranscodeAt(at)
        }
    }
    // @DontMemoize: only read when pressed, and remembering each one compared
    // everything it touches on every pass (700 instructions of this function)
    val onPickServerAudioRef = androidx.compose.runtime.rememberUpdatedState<(Int) -> Unit> @DontMemoize { pickServerAudio(it) }
    val applyAudioDelayRef = androidx.compose.runtime.rememberUpdatedState<(Int) -> Unit> @DontMemoize { applyAudioDelay(it) }
    val audioDelaySteps = remember(item.streamUrl) {
        AudioDelaySteps(scope) { applyAudioDelayRef.value(it) }
    }
    DisposableEffect(audioDelaySteps) { onDispose { audioDelaySteps.cancel() } }

    // the Audio & Subtitles panel's actions, made here once: the panel is its
    // own function now, so it skips while the player recomposes around it
    val latestPickQuality = androidx.compose.runtime.rememberUpdatedState<(String) -> Unit> @DontMemoize { q ->
        startHlsQualityAt(q, effectivePositionMs())
        showTracksSheet = false
    }
    val latestPickPlayerAudio = androidx.compose.runtime.rememberUpdatedState<(Int, androidx.media3.common.Tracks.Group) -> Unit> @DontMemoize { gIdx, group ->
        if (!usingTranscode) {
            filmTracks.pickAudio(exoPlayer, gIdx, group)
        }
        showTracksSheet = false
    }
    // the stream once more, at the same spot. null: the way it plays now. for the
    // volume, true: the file as it is, false: from the converter (VideoVolume).
    // one action for both: each one carries everything it touches (Part.kt)
    val latestReopen = androidx.compose.runtime.rememberUpdatedState<(Boolean?) -> Unit> @DontMemoize { asItIs ->
        val at = effectivePositionMs()
        if (asItIs != null) {
            if (!usingTranscode) filmTracks.keepWhatPlays(exoPlayer)
            if (asItIs && audioDelayMs == 0) startHlsQualityAt("direct", at, exoPlayer.playWhenReady) else startTranscodeAt(at, exoPlayer.playWhenReady)
        } else if (playingConverterHls) {
            startHlsQualityAt(selectedQuality, at)
        } else if (usingTranscode) {
            startTranscodeAt(at)
        } else {
            exoPlayer.setMediaItem(MediaItem.fromUri(played.directUrl))
            exoPlayer.seekTo(at)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }
    Part {
        played.volume.Follow(
            exoPlayer,
            serverHelps = isRemoteStream && canTranscode,
            converted = { usingTranscode && !playingConverterHls && activeHlsSessionId == null },
            plays = {
                api.fetchPlayable(
                    item.itemType, autoPlayback.itemFor(item.itemId), part = playingFileId ?: item.part,
                    caps = net.ssync.player.DeviceCaps.of(context),
                )
            },
            open = latestReopen,
        )
    }
    val audioSubsActions = remember(canAudioSync) {
        AudioSubsActions(
            pickQuality = { latestPickQuality.value(it) },
            pickPlayerAudio = { i, g -> latestPickPlayerAudio.value(i, g) },
            pickServerAudio = { onPickServerAudioRef.value(it) },
            reloadStream = { latestReopen.value(null) },
            openSync = if (canAudioSync) {
                {
                    showTracksSheet = false
                    showSyncSheet = true
                }
            } else {
                null
            },
            dismiss = { showTracksSheet = false },
        )
    }
    val openSyncSheet: () -> Unit = remember {
        {
            showSyncSheet = true
            hudPoke++
        }
    }
    val closeSyncSheet: () -> Unit = remember { { showSyncSheet = false } }

    // auto quality (the device's Auto, the default): a video that keeps
    // stalling steps down a rung instead of spinning (AutoQualityStepper)
    var autoRung by remember(item.streamUrl) { mutableStateOf("direct") }
    Part {
        LaunchedEffect(pendingAutoRung) @DontMemoize {
            val rung = pendingAutoRung ?: return@LaunchedEffect
            pendingAutoRung = null
            autoRung = rung
            startHlsQualityAt(rung, item.resumePositionMs)
        }
    }
    fun autoStepDown(early: Boolean = false) {
        if (PlayerDevicePrefs.state.value.videoQuality != "auto") return
        if (item.isLiveGuide || item.itemType == "trailer" || !item.partyId.isNullOrBlank()) return
        if (!item.streamUrl.startsWith("http")) return // a downloaded file plays from the phone
        if (selectedQuality != autoRung) return // picked by hand: leave it
        // only the original file played as it is: a converted stream restarts on
        // every skip, and those restarts are not the connection running dry
        if (usingTranscode || activeHlsSessionId != null) return
        // early: the buffer kept shrinking (AutoPlayback.thinBuffer), step before it stalls
        val next = if (early) AutoQualityStepper.nextRung(selectedQuality) ?: return
        else autoStepper.onStall(android.os.SystemClock.elapsedRealtime(), selectedQuality) ?: return
        autoRung = next
        android.widget.Toast.makeText(context, "It kept stalling, so it's playing at $next now", android.widget.Toast.LENGTH_SHORT).show()
        startHlsQualityAt(next, effectivePositionMs())
    }

    DisposableEffect(exoPlayer) @DontMemoize {
        val listener = object : Player.Listener {
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    autoStepper.settle(android.os.SystemClock.elapsedRealtime())
                    autoPlayback.seeked()
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) playbackError = null
            }

            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                // your language only comes in a sound this device can't play: converted, it does
                if (!usingTranscode && filmTracks.settle(exoPlayer, tracks)) {
                    fileNeedsServer = true
                    startTranscodeAt(effectivePositionMs().takeIf { it > 0L } ?: item.resumePositionMs)
                    return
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
                        filmTracks.keepWhatPlays(exoPlayer)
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
                when (playbackState) {
                    Player.STATE_READY -> {
                        autoStepper.ready(android.os.SystemClock.elapsedRealtime())
                        // resume on a file the player can't jump into started it at 0:
                        // the converter picks it up where it was left instead
                        if (!resumeChecked) {
                            resumeChecked = true
                            if (!usingTranscode && item.resumePositionMs > 5_000L &&
                                !exoPlayer.isCurrentMediaItemSeekable
                            ) startTranscodeAt(item.resumePositionMs)
                        }
                    }
                    Player.STATE_BUFFERING -> if (exoPlayer.playWhenReady) {
                        // a real stall (not a seek or the start) tells the server, so its
                        // heavy background work steps aside (the heartbeat carries it)
                        autoPlayback.buffering()
                        autoStepDown()
                    }
                    else -> Unit
                }
                val exoDur = exoPlayer.duration
                if (exoDur > 0L && (!usingTranscode || durationMs <= 0L)) {
                    durationMs = exoDur
                }
                endedHere = playbackState == Player.STATE_ENDED
                if (playbackState == Player.STATE_ENDED) {
                    if (latestItem.itemType == "trailer") {
                        latestOnClose(0L, 0L)
                    } else if (net.ssync.player.VideoUpNext.playsOn(latestAutoplay, latestItem.isLiveGuide, latestHasNext)) {
                        (latestOnPlayedToEnd ?: latestOnVideoEnded)?.invoke()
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
                    filmTracks.keepWhatPlays(exoPlayer)
                    val resumeAt = effectivePositionMs().takeIf { it > 0L } ?: cur.resumePositionMs
                    startTranscodeAt(resumeAt)
                    return
                }
                if (usingTranscode && !playingConverterHls && activeHlsSessionId == null && curCanTranscode &&
                    played.converted.goesOnAt(effectivePositionMs(), error.errorCode)
                ) {
                    startTranscodeAt(effectivePositionMs(), exoPlayer.playWhenReady)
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
    DisposableEffect(exoPlayer) @DontMemoize {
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
                .setCallback(CecPauseResumes)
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
    Part {
        LaunchedEffect(item.artworkUrl) @DontMemoize {
            val url = item.artworkUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
            val req = coil.request.ImageRequest.Builder(context).data(url).size(512).allowHardware(false).build()
            noteArt = (imageLoaderForNote.execute(req).drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
        }
        LaunchedEffect(videoSession, isPlaying, noteArt, item.title, item.isLiveGuide) @DontMemoize {
            val s = videoSession ?: return@LaunchedEffect
            if (isTv || item.itemType == "trailer") return@LaunchedEffect
            VideoMediaNotification.show(context, s, item.title, item.subtitle, noteArt, isPlaying)
        }
    }

    // the server's subtitles (sidecars and ai ones too), drawn by the app so a delay can move them
    val serverSubs = remember(item.itemType, item.itemId, played.copy) {
        ServerSubtitleState(
            client = net.ssync.player.SubtitleApiClient(api.baseUrl, api.pinnedAuthenticatedClient),
            itemType = item.itemType,
            itemId = item.itemId,
            scope = scope,
            copy = played.copy,
            tracks = filmTracks,
        )
    }
    Part {
        LaunchedEffect(serverSubs) @DontMemoize {
            if (isRemoteStream && canTranscode && serverSubs.refreshTracks()) {
                filmTracks.know(serverSubs.subtitles, serverSubs.startWith, exoPlayer, usingTranscode)
                serverSubs.showFirst()
            }
        }
        // an ai job keeps being asked about while the player is open, sheet or not
        LaunchedEffect(serverSubs, serverSubs.aiJob?.id, serverSubs.aiJob?.isActive == true) @DontMemoize {
            serverSubs.pollAi()
        }
        // the app draws a server subtitle itself, so the player's own ones go off
        LaunchedEffect(serverSubs.selected?.id) @DontMemoize {
            if (serverSubs.selected != null) {
                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
        }
        DisposableEffect(serverSubs) @DontMemoize {
            onDispose { serverSubs.flushDelay() }
        }
    }

    var watchedMarked by remember(item.itemType, item.itemId) { mutableStateOf(false) }
    var lastPresenceBeatMs by remember(item.itemType, item.itemId) { mutableLongStateOf(0L) }
    // the position is saved while it plays, not only when the player closes: a
    // crash, a power cut or the app being killed lost everything since play
    var lastProgressSaveMs by remember(item.itemType, item.itemId) { mutableLongStateOf(System.currentTimeMillis()) }
    var wasPlayingForSave by remember(item.itemType, item.itemId) { mutableStateOf(false) }

    Part {
        LaunchedEffect(exoPlayer) @DontMemoize {
            while (true) {
                if (!scrubbing) {
                    positionMs = effectivePositionMs()
                    bufferedMs = exoPlayer.bufferedPosition.coerceAtLeast(0L).let {
                        if (usingTranscode) ConvertedStream.at(transcodeOffsetMs, it, transcodeStartJob?.isActive == true) else it
                    }
                    // running thin and still shrinking for 15s: step down before it stalls
                    if (exoPlayer.isPlaying &&
                        autoPlayback.thinBuffer(
                            aheadMs = exoPlayer.bufferedPosition - exoPlayer.currentPosition,
                            // not known (-1): as if it never ended
                            leftMs = exoPlayer.duration.let { if (it > 0L) (it - exoPlayer.currentPosition).coerceAtLeast(0L) else -1L },
                        )
                    ) {
                        autoStepDown(early = true)
                    }
                    val exoDur = exoPlayer.duration
                    if (exoDur > 0L && (!usingTranscode || durationMs <= 0L)) {
                        durationMs = exoDur
                    }
                    val now = System.currentTimeMillis()
                    if (item.itemType != "trailer" && !FireTvAway.away && now - lastPresenceBeatMs >= 8_000L) {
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
                        marksWatchedMidPlay(item.itemType, item.isLiveGuide, positionMs, durationMs)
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
    }

    // True immersive fullscreen while video player is open in fullscreen (restores system bars when minimized or closed)
    Part {
        DisposableEffect(context, minimized) @DontMemoize {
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
    }

    // Auto-hide cinema HUD after 5.0s on TV (3.5s on touch) while playing in fullscreen
    // plex's "more" under the picture (tv): Down past the buttons
    var showMorePanel by remember(item.itemId) { mutableStateOf(false) }
    var morePanelClosedAt by remember(item.itemId) { mutableStateOf(0L) }
    // the party's remote at the side of the video (tv): the Party pill opens it (TvPartyPanel.kt)
    val tvParty = remember(item.itemId) { TvPartyPill() }
    // the tv deck's height, so Skip credits sits above it instead of over Ends at
    var tvDeckPx by remember { mutableIntStateOf(0) }
    Part {
        LaunchedEffect(showHud, isPlaying, hudPoke, showTracksSheet, showSyncSheet, minimized, isTv, showMorePanel, tvParty.open, reactOpen, shareMomentAt) @DontMemoize {
            // the controls stay up under the party panel, so its pill is there to take the focus back.
            // and under the reaction tray: hiding them moved the focus off the tray it held
            if (!minimized && showHud && isPlaying && !showTracksSheet && !showSyncSheet && !reactOpen && shareMomentAt == null && !showMorePanel && !tvParty.open) {
                delay(if (isTv) 5000L else 3500L)
                showHud = false
            }
        }
    }

    if (minimized && isTv) {
        TvMiniVideo(exoPlayer, item.title, positionMs, durationMs, onExpand)
        return
    }

    if (minimized) {
        Part {
            PhoneMiniVideo(
                exoPlayer, item, positionMs, durationMs, isPlaying,
                hasNext = !nextVideoTitle.isNullOrBlank(),
                onExpand = onExpand, onOpenPage = onOpenPage, onOpenChannel = onOpenChannel,
                onPlayPause = {
                    val pid = item.partyId
                    if (!pid.isNullOrBlank()) {
                        val wasPlaying = exoPlayer.isPlaying
                        val posSec = effectivePositionMs() / 1000.0
                        if (wasPlaying) exoPlayer.pause()
                        scope.launch {
                            api.updateWatchPartyState(pid, action = if (wasPlaying) "pause" else "resume", position = posSec)
                        }
                    } else {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                    }
                },
                onNext = onVideoEnded,
                onStop = { onClose(effectivePositionMs(), effectiveDurationMs()) },
            )
        }
        return
    }

    // Standard Android TV Back behavior:
    // 1) If Audio/Subtitles sheet is open -> close it
    // 2) If HUD is visible -> hide HUD so user keeps watching uninterrupted
    // 3) If HUD is hidden -> close video cleanly & return to previous screen (never trap TV user in a minimized bar)
    Part {
        BackHandler(enabled = isTv && !minimized) {
            when {
                // the error card's own Back (Close) normally gets it first
                playbackError != null -> onClose(effectivePositionMs(), effectiveDurationMs())
                showTracksSheet -> showTracksSheet = false
                showHud -> showHud = false
                else -> onClose(effectivePositionMs(), effectiveDurationMs())
            }
        }
    }

    // TV focus management: when HUD opens, focus lands directly on Play/Pause; when HUD hides,
    // focus returns to rootFocus so remote keys (Play/Pause, Seek, Channel, Center) always work.
    val rootFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val scrubberFocus = remember { FocusRequester() }
    // the tv timeline's way down is always play/pause, and its keys keep the
    // controls up. made once, here: the deck's lambda is at the shield's
    // verifier limit
    val tvTimelineDown: () -> Unit = remember { { runCatching { playPauseFocus.requestFocus() }; Unit } }
    val tvHudPoke: () -> Unit = remember { { hudPoke++; Unit } }
    // the pop-ups over the picture Up reaches while the controls are hidden
    val skipTarget = remember { PopupFocusTarget() }
    val undoSkipTarget = remember { PopupFocusTarget() }
    val upNextTarget = remember { PopupFocusTarget() }
    // "how was it?" at the credits or the end (RateAtEnd.kt): Up reaches its stars
    val rateFocus = remember { RateAtEndFocus() }
    // the reaction tray held the focus on a tv: give it back before the
    // tray's buttons leave, or the remote would point at nothing
    var trayHadFocus by remember { mutableStateOf(false) }
    // the up next card's press and its focus hand-back, made out here (UpNextCard.kt)
    val playUpNext: () -> Unit = { onVideoEnded?.invoke() }
    val keepWatchingNow: () -> Unit = { onKeepWatching?.invoke() }
    val doneWatching: () -> Unit = { onClose(effectivePositionMs(), effectiveDurationMs()) }
    // the picture itself holds the focus (the card only takes it from there)
    var rootFocused by remember { mutableStateOf(false) }
    // the root itself holds the highlight (nothing on the controls does).
    // rootFocused can't say that: observed after .focusable() it also reads
    // true while any button inside has focus, so 0.7.2's self-heal grabbed
    // every arrow and sent it back to play/pause (Dec 4)
    var rootSelfFocused by remember { mutableStateOf(false) }
    // the focus is on the player or anything in it / on one of the controls (HudFocus.kt)
    var rootHasFocus by remember { mutableStateOf(false) }
    var hudHasFocus by remember { mutableStateOf(false) }
    val releaseUpNextFocus: () -> Unit = {
        if (runCatching { rootFocus.requestFocus() }.isFailure) runCatching { playPauseFocus.requestFocus() }
    }
    Part {
        LaunchedEffect(reactOpen) @DontMemoize {
            if (reactOpen) {
                trayHadFocus = true
            } else if (trayHadFocus) {
                trayHadFocus = false
                if (isTv) {
                    kotlinx.coroutines.delay(40L)
                    socialFocus.restore(socialFocus.react, playPauseFocus, rootFocus)
                }
            }
        }
    }
    var skipFeedbackText by remember { mutableStateOf<String?>(null) }
    var skipFeedbackNonce by remember { mutableStateOf(0) }

    Part {
        LaunchedEffect(skipFeedbackNonce) @DontMemoize {
            if (skipFeedbackText != null) {
                delay(900L)
                skipFeedbackText = null
            }
        }

        LaunchedEffect(showHud, isTv, showTracksSheet, showSyncSheet, playbackError) @DontMemoize {
            // an error card holds the focus while it's up
            if (isTv && !showTracksSheet && !showSyncSheet && playbackError == null) {
                if (showHud) {
                    delay(60L)
                    runCatching { playPauseFocus.requestFocus() }
                    // play/pause may not be there yet (re-buffering after a skip):
                    // once more, so the controls never come up with nothing selected
                    delay(240L)
                    if (rootSelfFocused && showHud) {
                        if (runCatching { playPauseFocus.requestFocus() }.isFailure) runCatching { scrubberFocus.requestFocus() }
                    }
                } else {
                    runCatching { rootFocus.requestFocus() }
                }
            }
        }
        LaunchedEffect(Unit) @DontMemoize {
            if (!isTv) runCatching { rootFocus.requestFocus() }
        }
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

    // remote, headset and keyboard play/pause, wherever focus is. eats the key up and
    // held repeats too so nothing else gets a second go at it
    fun onMediaKey(native: android.view.KeyEvent): Boolean {
        if (native.action != android.view.KeyEvent.ACTION_DOWN || native.repeatCount > 0) return true
        val action = MediaKeys.actionFor(native.keyCode, native.source, exoPlayer.playWhenReady) ?: return false
        val play = action == MediaKeyAction.PLAY
        if (!item.partyId.isNullOrBlank()) {
            if (play != exoPlayer.isPlaying) togglePlayPauseAction()
        } else if (play) {
            exoPlayer.play()
        } else {
            exoPlayer.pause()
        }
        showHud = true
        hudPoke++
        return true
    }

    // start over: a seek to 0 on this player (same tracks, same audio delay),
    // and the coordinator holds the old spot. none in a party or on the guide
    val resumeChip = remember { ResumeChipState() }
    val latestOnStartedOver by androidx.compose.runtime.rememberUpdatedState(onStartedOver)
    val canStartOver = item.partyId.isNullOrBlank() && !item.isLiveGuide && item.itemType in setOf("movie", "episode", "youtube", "home")
    val onStartOverClick: () -> Unit = {
        val from = effectivePositionMs()
        seekOrTranscode(0L)
        latestOnStartedOver?.invoke(from)
        hudPoke++
    }
    // previous and next: a few seconds in, previous starts this one over
    // (like every remote); next is the queue's next one. never in a party or on the guide
    val latestOnPrevious by androidx.compose.runtime.rememberUpdatedState(onPrevious)
    val latestOnSkipNext by androidx.compose.runtime.rememberUpdatedState(onSkipNext)
    val showPrevButton = hasPrevious && onPrevious != null && item.partyId.isNullOrBlank() && !item.isLiveGuide
    val showNextButton = nextVideo != null && onSkipNext != null && item.partyId.isNullOrBlank() && !item.isLiveGuide
    val showTrackButtons = showPrevButton || showNextButton
    val onPrevClick: () -> Unit = {
        if (canStartOver && net.ssync.player.VideoPrevious.restartsInstead(effectivePositionMs())) {
            onStartOverClick()
        } else {
            latestOnPrevious?.invoke()
        }
        hudPoke++
    }
    val onNextClick: () -> Unit = {
        latestOnSkipNext?.invoke()
        hudPoke++
    }
    val releaseChipFocus: () -> Unit = { if (runCatching { rootFocus.requestFocus() }.isFailure) runCatching { playPauseFocus.requestFocus() } }
    // the layers' shared callbacks (VideoOverlayLayers.kt), made once here
    val currentPositionMs: () -> Long = { effectivePositionMs() }
    val seekToMs: (Long) -> Unit = { ms -> seekOrTranscode(ms) }
    val onReactionPicked: () -> Unit = {
        reactPoke++
        hudPoke++
    }
    val closeReactionTray: () -> Unit = {
        if (isTv) socialFocus.restore(socialFocus.react, playPauseFocus, rootFocus)
        reactOpen = false
    }
    val onDismissShare: () -> Unit = {
        if (isTv) socialFocus.restore(socialFocus.send, playPauseFocus, rootFocus)
        shareMomentAt = null
        if (resumeAfterShare) exoPlayer.play()
        resumeAfterShare = false
    }

    Part {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .staysIn()
                .focusRequester(rootFocus)
                .onFocusChanged {
                    rootSelfFocused = it.isFocused
                    rootHasFocus = it.hasFocus
                }
                .focusable()
                .onFocusChanged { rootFocused = it.isFocused }
                .playerActivity(onActivity)
                .onPreviewKeyEvent { ev ->
                    if (MediaKeys.isPlayPauseKey(ev.nativeKeyEvent.keyCode)) return@onPreviewKeyEvent onMediaKey(ev.nativeKeyEvent)
                    if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val code = ev.nativeKeyEvent.keyCode
                    onActivity?.invoke()
                    // "still watching?" is up: its buttons get the keys, nothing seeks or rates under it
                    if (stillWatching) return@onPreviewKeyEvent false
                    // nor under an error card: its buttons are the only way on
                    if (playbackError != null) return@onPreviewKeyEvent false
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
                    // the controls are hidden and something is offered over the
                    // picture: Up goes straight to it (skip intro, watch the intro,
                    // up next; then the resume chip and the stars below)
                    if (isTv && !showHud && code == android.view.KeyEvent.KEYCODE_DPAD_UP &&
                        (skipTarget.take() || undoSkipTarget.take() || upNextTarget.take())
                    ) {
                        return@onPreviewKeyEvent true
                    }
                    rateFocus.keys(code, showHud)?.let { return@onPreviewKeyEvent it }
                    resumeChip.onRootKey(code, showHud)?.let { return@onPreviewKeyEvent it }
                    // the controls are up but the highlight is on nothing (the picture
                    // holds it): the first arrow or OK puts it on play/pause. a skip
                    // that re-buffered could swallow the hand-off, and every key then
                    // went nowhere until the controls hid and came back (Dec 4)
                    if (isTv && showHud && rootSelfFocused && !showTracksSheet && !showSyncSheet &&
                        !showMorePanel && !reactOpen && code in TV_NAV_KEYS
                    ) {
                        if (runCatching { playPauseFocus.requestFocus() }.isFailure) runCatching { scrubberFocus.requestFocus() }
                        hudPoke++
                        return@onPreviewKeyEvent true
                    }
                    when (code) {
                        android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> {
                            if (showNextButton) onNextClick()
                            showNextButton
                        }
                        android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                            if (showPrevButton) onPrevClick()
                            showPrevButton
                        }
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
            Part {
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
                    VideoBufferingStatus(item.streamUrl, usingTranscode, isBuffering)
                }

                if (playbackError != null) {
                    VideoPlaybackErrorCard(
                        message = playbackError.orEmpty(),
                        showTranscode = !usingTranscode && canTranscode,
                        onRetry = {
                            if (playingConverterHls) {
                                retryConverterHls()
                            } else if (usingTranscode) {
                                startTranscodeAt(effectivePositionMs().takeIf { it > 0L } ?: item.resumePositionMs)
                            } else {
                                playbackError = null
                                isBuffering = true
                                exoPlayer.prepare()
                                exoPlayer.playWhenReady = true
                            }
                        },
                        onTranscode = {
                            startTranscodeAt(effectivePositionMs().takeIf { it > 0L } ?: item.resumePositionMs)
                        },
                        onClose = { onClose(effectivePositionMs(), effectiveDurationMs()) },
                    )
                }
            }

            var showTvInfo by remember(item.itemId) { mutableStateOf(false) }
            var showTvReportDialog by remember(item.itemId) { mutableStateOf(false) }
            TvInfoAndReport(
                api = api,
                item = item,
                showInfo = showTvInfo,
                showReport = showTvReportDialog,
                positionMs = currentPositionMs,
                onDismissInfo = { showTvInfo = false },
                onDismissReport = { showTvReportDialog = false },
            )
            Part {
                // the controls up with nothing of theirs selected, or the focus off the
                // player altogether: play/pause (or the picture, controls hidden) takes it
                if (isTv) {
                    TvHudFocusKeeper(
                        move = {
                            HudFocusRules.decide(
                                isTv = true,
                                hudVisible = showHud,
                                rootHasFocus = rootHasFocus,
                                rootSelfFocused = rootSelfFocused,
                                hudHasFocus = hudHasFocus,
                                layerOpen = playbackError != null || leaving || stillWatching || showTracksSheet || showSyncSheet || showMorePanel || reactOpen ||
                                    tvParty.open || showChapters || showTvInfo || showTvReportDialog || shareMomentAt != null ||
                                    net.ssync.app.games.GameHost.request != null,
                            )
                        },
                        controls = playPauseFocus,
                        timeline = scrubberFocus,
                        root = rootFocus,
                    )
                }
            }

            // the end strip's callbacks, made out here for the same reason as below
            val releaseToPlayer: () -> Unit = {
                val target = if (showHud) playPauseFocus else rootFocus
                if (runCatching { target.requestFocus() }.isFailure) runCatching { rootFocus.requestFocus() }
            }
            val pauseForReview: () -> Unit = { exoPlayer.pause() }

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
            // the tv's pill row, same reason as above: made here, not in the HUD lambda
            // a new TvPillActions every pass anyway: its lambdas aren't remembered
            val tvPillActions = TvPillActions(
                openTracks = @DontMemoize {
                    tracksMode = "audio"
                    showTracksSheet = true
                    hudPoke++
                },
                openVideo = @DontMemoize {
                    tracksMode = "video"
                    showTracksSheet = true
                    hudPoke++
                },
                openSync = openSyncSheet,
                cycleSpeed = @DontMemoize {
                    speedIndex = (speedIndex + 1) % VIDEO_SPEEDS.size
                    exoPlayer.playbackParameters = PlaybackParameters(VIDEO_SPEEDS[speedIndex])
                    hudPoke++
                },
                openInfo = @DontMemoize {
                    showTvInfo = true
                    hudPoke++
                },
                openReport = @DontMemoize {
                    showTvReportDialog = true
                    hudPoke++
                },
                exit = @DontMemoize { onClose(effectivePositionMs(), effectiveDurationMs()) },
                party = if (!item.partyId.isNullOrBlank()) tvParty else null,
                social = socialFocus,
                openChapters = if (chapters.isNotEmpty()) {
                    @DontMemoize {
                        showChapters = true
                        hudPoke++
                    }
                } else {
                    null
                },
            )

            // Custom Best-in-Class Cinema HUD (Dedicated TV Bottom Deck vs Mobile Touch HUD)
            AnimatedVisibility(
                // an error card is a choice to make: the controls stay away until it's made
                visible = showHud && playbackError == null,
                enter = if (isTv) fadeIn(tween(200)) + slideInVertically(tween(240)) { it / 7 } else fadeIn(tween(180)),
                exit = if (isTv) fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 7 } else fadeOut(tween(160)),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (isTv) {
                    // Flagship 10-Foot Apple TV / Netflix / Plex Bottom-Docked Cinema Deck
                    // Leaves the top 65% of the video completely unobstructed; 2-row D-pad flow (Timeline <-> Action Deck)
                    Part {
                        Box(modifier = Modifier.fillMaxSize().hudFocusWatch { hudHasFocus = it }) {
                            HudGone { hudHasFocus = false }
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
                            QualityBadgeRow(
                                playQuality, usingTranscode, selectedQuality, tv = true,
                                modifier = Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 40.dp),
                            )
                            // the deck steps back while the panel under the picture is up
                            val deckAlpha by animateFloatAsState(if (showMorePanel) 0f else 1f, tween(180), label = "deckAlpha")
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.BottomCenter)
                                    .graphicsLayer { alpha = deckAlpha }
                                    .onSizeChanged { tvDeckPx = it.height }
                                    // hidden behind the panel the deck is still there: Down in the
                                    // panel jumped onto a button nobody could see. nothing enters it
                                    // while the panel is up (the focus already in it stays)
                                    .closedWhile(showMorePanel)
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
                                Part {
                                    // Row 1: Cinema Title, Live Badge, Up Next & Ends-At Clock (quality badges: top right)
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
                                            }
                                            Text(
                                                text = item.title,
                                                modifier = Modifier.titleOpensItsPage(item, onOpenPage, onOpenChannel),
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

                                        Part {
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
                                    }
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                // Row 2: the timeline (TvWavyTimeline.kt). Down from it is
                                // always play/pause; Up is the stars when they're showing
                                SocialHeat(socialPlayback, durationMs, 18.dp, null)
                                val tpManifest = trickplayManifest
                                val tpIdInt = item.itemId.toIntOrNull()
                                TvWavyTimeline(
                                    positionMs = positionMs,
                                    durationMs = durationMs,
                                    bufferedMs = bufferedMs,
                                    isPlaying = isPlaying,
                                    chapters = chapters,
                                    markers = skipMarkers,
                                    focusRequester = scrubberFocus,
                                    onSeek = ::seekOrTranscode,
                                    onTogglePlay = ::togglePlayPauseAction,
                                    onDown = tvTimelineDown,
                                    onUp = rateFocus::up,
                                    onActivity = tvHudPoke,
                                    thumbnail = if (tpManifest != null && tpIdInt != null) {
                                        { ms -> TrickplayPreviewBubble(tpManifest, ms, item.itemType, tpIdInt, api, pinnedHttpClient, trickplayBitmaps) }
                                    } else {
                                        null
                                    },
                                )

                                Spacer(modifier = Modifier.height(14.dp))

                                Part {
                                    // Row 3: Unified Horizontal TV Transport & Cinema Action Bar
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            // Down from any button opens the panel under the picture (its
                                            // row sits centred below, which focus search didn't reach from
                                            // the pause button at the far left)
                                            .onPreviewKeyEvent { ev ->
                                                // Up from any button is the timeline, never a button that
                                                // happens to sit above it
                                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionUp) {
                                                    return@onPreviewKeyEvent runCatching { scrubberFocus.requestFocus() }.isSuccess
                                                }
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
                                        Part {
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
                                                        .focusRequester(playPauseFocus)
                                                        .dpadFocusable(CircleShape, scaleOnFocus = true)
                                                        .hudPlayFill(),
                                                ) {
                                                    Icon(
                                                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                                        contentDescription = if (isPlaying) "Pause" else "Play",
                                                        tint = Color.Black,
                                                        modifier = Modifier.size(30.dp),
                                                    )
                                                }
                                                if (showPrevButton) TvHudTrackButton(next = false, onClick = onPrevClick)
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
                                                        .dpadFocusable(CircleShape, scaleOnFocus = true)
                                                        .hudRoundFill(),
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
                                                        .dpadFocusable(CircleShape, scaleOnFocus = true)
                                                        .hudRoundFill(),
                                                ) {
                                                    Icon(Icons.Default.Forward10, contentDescription = "Forward 10s", tint = Color.White, modifier = Modifier.size(22.dp))
                                                }
                                                if (showNextButton) TvHudTrackButton(next = true, onClick = onNextClick)
                                                // previous starts it over past a few seconds: one button, not two
                                                if (canStartOver && !showPrevButton) StartOverHudButton(onStartOverClick)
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
                                        }

                                        // Right: Audio/Subs, Sync, Speed, Info, Report, Exit. its own
                                        // function: this lambda is at the shield's verifier limit
                                        TvRightPills(
                                            showSocial = showSocial,
                                            onReact = onSocialReact,
                                            onSend = onSocialSend,
                                            syncMs = if (canAudioSync) audioDelayMs else null,
                                            speedLabel = "${VIDEO_SPEEDS[speedIndex]}x",
                                            showInfo = net.ssync.player.ItemInfoTypes.supports(item.itemType),
                                            actions = tvPillActions,
                                            trackButtons = showTrackButtons,
                                        )
                                    }
                                }
                                Part {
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
                            }
                            Part {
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
                                        // the item's own clock: a converted stream's player clock starts
                                        // where the stream did, so a plain seekTo landed in the wrong place
                                        onSeek = { ms -> seekOrTranscode(ms) },
                                        chapters = chapters,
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
                        }
                    }
                } else {
                Part {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.36f)),
                    ) {
                        QualityBadgeRow(
                            playQuality, usingTranscode, selectedQuality, tv = false,
                            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 70.dp, end = 16.dp),
                        )
                        Part {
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
                                HudTitle(item, canJumpToChannel, onOpenChannel, Modifier.weight(1f))

                                Spacer(modifier = Modifier.width(8.dp))
                                if (item.isLiveGuide && onSurfChannel != null) {
                                    HudSurfPills { delta -> onSurfChannel(delta); hudPoke++ }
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
                        }

                        Part {
                            // Center Cinema Transport: -10s / Play-Pause / +10s
                            Row(
                                modifier = Modifier.align(Alignment.Center),
                                horizontalArrangement = Arrangement.spacedBy(if (showPrevButton || showNextButton) 18.dp else 28.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (showPrevButton) PhoneHudTrackButton(next = false, onClick = onPrevClick)
                                IconButton(
                                    onClick = {
                                        skipBy(-10_000L)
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
                                        .focusRequester(playPauseFocus)
                                        .dpadFocusable(CircleShape, scaleOnFocus = true)
                                        .hudPlayFill(),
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
                                        skipBy(10_000L)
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
                                if (showNextButton) PhoneHudTrackButton(next = true, onClick = onNextClick)
                            }
                        }

                        Part {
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
                                    if (canStartOver) item { StartOverPill(onStartOverClick) }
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
                                            label = "Audio",
                                            onClick = {
                                                tracksMode = "audio"
                                                showTracksSheet = true
                                                hudPoke++
                                            },
                                        )
                                    }
                                    item {
                                        // quality and brightness
                                        CinemaPill(
                                            icon = Icons.Default.Tune,
                                            label = "Video",
                                            onClick = {
                                                tracksMode = "video"
                                                showTracksSheet = true
                                                hudPoke++
                                            },
                                        )
                                    }
                                    if (chapters.isNotEmpty()) item {
                                        CinemaPill(
                                            icon = Icons.Default.VideoLibrary,
                                            label = "Chapters",
                                            onClick = {
                                                showChapters = true
                                                hudPoke++
                                            },
                                        )
                                    }
                                    if (canAudioSync) item { SyncPill(audioDelayMs, openSyncSheet) }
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
                }
            }

            Part {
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
            }

            Part {
                // up next, in the same corner when no skip button is up
                if (!minimized && !inPip) {
                    UpNextLayer(
                        next = nextVideo,
                        itemType = item.itemType,
                        rootFocused = rootFocused,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        ended = endedHere,
                        autoplay = playerSettings.autoplayNext,
                        live = item.isLiveGuide,
                        skipMarkers = skipMarkers,
                        hudVisible = showHud,
                        onPlayNow = playUpNext,
                        onReleaseFocus = releaseUpNextFocus,
                        target = upNextTarget,
                    )
                }

                // skip intro / recap / credits, bottom right over the picture
                if (skipMarkers.isNotEmpty() && !minimized) {
                    VideoSkipLayer(
                        markers = skipMarkers,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        settings = playerSettings,
                        hudVisible = showHud,
                        isTv = isTv,
                        deckPx = tvDeckPx,
                        onSeek = seekToMs,
                        onPoke = tvHudPoke,
                        onReleaseFocus = releaseChipFocus,
                        skipTarget = skipTarget,
                        undoTarget = undoSkipTarget,
                    )
                }

                // "how was it?": small stars at the credits or the end, never over the last scene
                if (!minimized && !inPip) {
                    RateAtEndLayer(
                        api = api,
                        item = item,
                        markers = skipMarkers,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        isPlaying = isPlaying,
                        hudVisible = showHud,
                        focus = rateFocus,
                        onReleaseFocus = releaseToPlayer,
                        onWriteReview = pauseForReview,
                    )
                }

                // resumed on its own: "resumed from 4:10 · start over" for a few seconds
                if (!minimized && item.resumedFromMs > 0L) ResumedChip(item.resumedFromMs, hasRenderedFirstFrame, showHud, resumeChip, onStartOverClick, releaseChipFocus)

                // reactions rising over the picture, and the tray to make one
                socialPlayback?.let { sp ->
                    VideoReactionLayer(
                        sp = sp,
                        trayOpen = reactOpen,
                        isTv = isTv,
                        scope = scope,
                        positionMs = currentPositionMs,
                        onPicked = onReactionPicked,
                        onCloseTray = closeReactionTray,
                    )
                }
                shareMomentAt?.let { at ->
                    VideoShareMoment(api, item, at, onDismissShare)
                }
            }

            Part {
                // Fullscreen Watch Party Curtain Unfurl, Live Sync, Pee Break Alert, 5s Resume Countdown & Dual-Side Emoji Reactions
                if (!item.partyId.isNullOrBlank()) {
                    WatchPartyFullscreenReactions(
                        partyId = item.partyId,
                        movieTitle = item.title,
                        playingItemId = item.itemId,
                        api = api,
                        exoPlayer = exoPlayer,
                        currentPositionMs = currentPositionMs,
                        onSeekMs = seekToMs,
                        hudVisible = showHud,
                        onInteract = tvHudPoke,
                        tvParty = if (isTv) tvParty else null,
                        playerKeys = ::onMediaKey,
                        returnFocus = releaseChipFocus,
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

                // "are you still watching?", over everything in the picture
                StillWatchingPrompt(
                    visible = stillWatching && !minimized,
                    nextTitle = nextVideo?.title,
                    onKeepWatching = keepWatchingNow,
                    onDone = doneWatching,
                )
            }

            Part {
                if (showChapters && chapters.isNotEmpty()) {
                    ChaptersSheet(
                        chapters = chapters,
                        positionMs = effectivePositionMs(),
                        onSeek = { ms ->
                            seekOrTranscode(ms)
                            hudPoke++
                        },
                        onDismiss = { showChapters = false },
                    )
                }
                if (showTracksSheet) {
                    AudioSubsSheet(
                        player = exoPlayer,
                        api = api,
                        serverSubs = serverSubs,
                        itemType = item.itemType,
                        itemId = item.itemId,
                        qualities = if (isRemoteStream && canTranscode && item.itemId.toIntOrNull() != null) hlsQualities else emptyList(),
                        selectedQuality = selectedQuality,
                        usingTranscode = usingTranscode,
                        audioIndex = filmTracks.audio,
                        syncMs = audioDelayMs,
                        actions = audioSubsActions,
                        mode = tracksMode,
                    )
                }
                if (showSyncSheet) {
                    AudioSyncSheet(applied = audioDelayMs, steps = audioDelaySteps, onDismiss = closeSyncSheet)
                }
            }
        }
    }
}

/** what the tv's pill row does, made outside the HUD lambda */
private class TvPillActions(
    val openTracks: () -> Unit,
    /** the Video panel: quality and brightness */
    val openVideo: () -> Unit,
    val openSync: () -> Unit,
    val cycleSpeed: () -> Unit,
    val openInfo: () -> Unit,
    val openReport: () -> Unit,
    val exit: () -> Unit,
    /** null: this video has no chapters */
    val openChapters: (() -> Unit)? = null,
    /** null: not in a watch party */
    val party: TvPartyPill? = null,
    /** React and Send's focus, for closing back onto them */
    val social: SocialPillFocus? = null,
)

/** the tv's pills right of play/pause. syncMs null hides Sync */
@Composable
private fun TvRightPills(
    showSocial: Boolean,
    onReact: () -> Unit,
    onSend: () -> Unit,
    syncMs: Int?,
    speedLabel: String,
    showInfo: Boolean,
    actions: TvPillActions,
    /** previous and next are on the left: a long row shows React and Send as icons */
    trackButtons: Boolean = false,
) {
    val count = (if (actions.party != null) 1 else 0) + (if (showSocial) 2 else 0) + 5 +
        (if (actions.openChapters != null) 1 else 0) + (if (syncMs != null) 1 else 0) + (if (showInfo) 1 else 0)
    val compactSocial = showSocial && trackButtons && count >= 7
    // more pills than fit (Chapters, Sync, React and Send all showing) squeezed
    // the last one to a sliver: the row scrolls instead, and focus brings each into view
    Row(
        modifier = Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        actions.party?.let { CinemaPill(icon = Icons.Default.Groups, label = "Party", onClick = it::show, focusRequester = it.focus) }
        if (showSocial) SocialPills(onReact, onSend, iconOnly = compactSocial, focus = actions.social)
        CinemaPill(icon = Icons.Default.Subtitles, label = "Audio", onClick = actions.openTracks)
        CinemaPill(icon = Icons.Default.Tune, label = "Video", onClick = actions.openVideo)
        actions.openChapters?.let { CinemaPill(icon = Icons.Default.VideoLibrary, label = "Chapters", onClick = it) }
        if (syncMs != null) SyncPill(syncMs, actions.openSync)
        CinemaPill(icon = Icons.Default.Speed, label = speedLabel, onClick = actions.cycleSpeed)
        if (showInfo) CinemaPill(icon = Icons.Outlined.Info, label = "Info", onClick = actions.openInfo)
        if (!LocalVisiting.current) CinemaPill(icon = Icons.Default.Flag, label = "Report", onClick = actions.openReport)
        CinemaPill(icon = Icons.AutoMirrored.Filled.ArrowBack, label = "Exit", onClick = actions.exit)
    }
}

/** "Sync", or the set offset like "+150". its own function, not more of the HUD's lambda */
@Composable
private fun SyncPill(ms: Int, onClick: () -> Unit) {
    CinemaPill(icon = Icons.Default.GraphicEq, label = AudioDelay.pillLabel(ms), onClick = onClick)
}

/** React and Send, under the picture: their own function, not more of the HUD's lambda */
@Composable
private fun SocialPills(onReact: () -> Unit, onSend: () -> Unit, iconOnly: Boolean = false, focus: SocialPillFocus? = null) {
    CinemaPill(icon = Icons.Outlined.AddReaction, label = "React", onClick = onReact, focusRequester = focus?.react, iconOnly = iconOnly)
    CinemaPill(icon = Icons.AutoMirrored.Filled.Send, label = "Send", onClick = onSend, focusRequester = focus?.send, iconOnly = iconOnly)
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
internal fun CinemaPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    /** just the icon (the label is still what a screen reader says) */
    iconOnly: Boolean = false,
) {
    val isTv = LocalIsTv.current
    Row(
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .clip(CircleShape)
            // a tv: white with dark words while focused (the pill paints it, no wash)
            .tvFocusFill(CircleShape, HudPillRest, HudPillRest)
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .dpadFocusable(CircleShape, drawRim = !isTv)
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = if (isTv) null else androidx.compose.foundation.LocalIndication.current,
                onClick = onClick,
            )
            .padding(horizontal = if (iconOnly) 8.dp else 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(15.dp))
        if (!iconOnly) Text(text = label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

private val HudPillRest = Color.Black.copy(alpha = 0.55f)

internal fun formatVideoTime(ms: Long): String {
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
    /** tv: the side panel the player's Party pill opens (the touch dock isn't reachable by remote) */
    tvParty: TvPartyPill? = null,
    /** play/pause keys pressed in the panel still drive the player */
    playerKeys: (android.view.KeyEvent) -> Boolean = { false },
    /** the focus back on the player (its root, or play/pause): before a focused card leaves */
    returnFocus: () -> Unit = {},
) {
    val isTv = LocalIsTv.current
    var tvSaying by remember(partyId) { mutableStateOf(false) }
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
    // the credits card stays up once shown (a tv): a sync seek moved the player off its end and the card, with the focus on it, vanished
    // (per title: the next episode starts without it)
    var creditsUp by remember(partyId, playingItemId) { mutableStateOf(false) }
    LaunchedEffect(videoEnded, playingItemId) { if (videoEnded) creditsUp = true }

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
            val now = System.currentTimeMillis()
            // the clock is for the countdowns (resume, a break, the reaction cooldown):
            // with none running it stays still, and the party layer isn't redrawn
            // five times a second through the whole film
            val p = party
            val serverNow = now / 1000.0 + serverOffsetSec
            val counting = (p?.resumeAt ?: 0.0) > serverNow - 1.0 || p?.peeBreak != null ||
                now < rateLimitedUntilMs + 1_000L
            if (counting) nowMs = now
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
        // off screen on a fire tv the video is stopped: the first look after the return catches up
        if (FireTvAway.away) return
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
                            // a system note ("🚽 Called a 5-minute pee break!...") is words, not a bubble
                            val isReaction = m.kind == "reaction" || (m.kind != "system" && (body in PARTY_REACTION_EMOJIS || body.startsWith("🚽")))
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
                // only the host, an "anyone" room or whoever called the break resumes: say so when refused
                when (val r = api.updateWatchPartyState(p.id, action = "resume", position = posSec)) {
                    is MusicApiResult.Success -> applyPartySync(r.data)
                    is MusicApiResult.Error -> showToast(r.message)
                    MusicApiResult.DeviceRevoked -> Unit
                }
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

        PartyBreakBanner(peeBreak, peeEndsRemainingSec, canResumePeeBreak, isMyPeeBreak, isTv, onInteract, ::triggerTogglePauseResume)
        PartyResumeCountdown(resumeRemainingSec)
        PartyToast(toastMsg)
        PartyDock(
            hudVisible, isTv, party, peeBreak, canResumePeeBreak, peeCooldownSec, isRateLimited, unreadChat, chatOpen, muted,
            onInteract, ::triggerTogglePauseResume, ::triggerPeeBreak, ::sendEmojiReaction,
            onToggleChat = {
                chatOpen = !chatOpen
                if (chatOpen) unreadChat = 0
            },
            onToggleMuted = { muted = !muted },
            onLeaveParty = onLeaveParty,
        )
        val liveParty = party
        PartyPresenceStrip(hudVisible, liveParty, peeBreak)
        PartyChatToasts(muted, chatOpen, hudVisible, chatToasts)
        PartyChatPanel(
            chatOpen, isTv, liveParty, chatInput,
            onChatInput = { chatInput = it },
            onCloseChat = { chatOpen = false },
            onSendChat = { txt ->
                if (txt.isNotEmpty() && liveParty != null) {
                    chatInput = ""
                    scope.launch {
                        val r = api.postWatchPartyChat(liveParty.id, "chat", txt)
                        if (r is MusicApiResult.Success) seenIds += r.data.id
                        (api.fetchWatchParty(liveParty.id) as? MusicApiResult.Success)?.let { party = it.data }
                    }
                }
            },
        )
        // a tv keeps the card up through a sync seek: its Leave holds the focus
        // its buttons give the focus back to the player before the card goes (TvPartyPill.close's way)
        PartyCreditsCard(
            if (isTv) creditsUp else videoEnded, liveParty, isTv,
            onLeaveParty = {
                returnFocus()
                onLeaveParty()
            },
        ) {
            returnFocus()
            creditsUp = false
        }
        if (tvParty?.open == true) {
            TvPartyPanel(
                party = party,
                resumeIn = resumeRemainingSec,
                muted = muted,
                cooling = isRateLimited,
                onMediaKey = playerKeys,
                a = TvPartyPanelActions(
                    pauseResume = ::triggerTogglePauseResume,
                    takeBreak = ::triggerPeeBreak,
                    react = ::sendEmojiReaction,
                    say = { tvSaying = true },
                    toggleReactions = { muted = !muted },
                    leave = {
                        tvParty.close()
                        onLeaveParty()
                    },
                    close = tvParty::close,
                ),
            )
        }
        if (tvSaying) PartyChatPrompt(partyId, api, scope, onDone = { tvSaying = false }) { id -> seenIds += id }

        PartyCurtain(curtainMounted, curtainOpen, party?.title ?: movieTitle)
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

/** the skip button's gap from the bottom: above the tv deck as it really is
 *  (the deck grew rows, and a fixed 230dp put Skip credits over Ends at) */
@Composable
internal fun skipBottom(isTv: Boolean, hud: Boolean, deckPx: Int): androidx.compose.ui.unit.Dp {
    if (!hud) return if (isTv) 72.dp else 40.dp
    if (!isTv) return 190.dp
    if (deckPx <= 0) return 230.dp
    val deck = with(androidx.compose.ui.platform.LocalDensity.current) { deckPx.toDp() }
    return deck + 4.dp
}

/** the rungs auto quality converts to (AutoPlayback.RUNGS) */
private val AUTO_RUNGS = setOf("2160p", "1080p", "720p", "480p")

@Composable
private fun BoxScope.PartyBreakBanner(peeBreak: net.ssync.player.WatchPartyPeeBreak?, peeEndsRemainingSec: Int, canResumePeeBreak: Boolean, isMyPeeBreak: Boolean, isTv: Boolean, onInteract: () -> Unit, onResume: () -> Unit) {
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
                        "5 minutes up. Ready when you are."
                    },
                    color = Color(0xFFFCD34D),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (canResumePeeBreak && isTv) {
                Text("Press ▶ to resume", color = Color(0xFFFEF3C7), fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
            } else if (canResumePeeBreak) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color(0xFF10B981))
                        .clickable {
                            onInteract()
                            onResume()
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
}

@Composable
private fun BoxScope.PartyResumeCountdown(resumeRemainingSec: Int?) {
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
}

@Composable
private fun BoxScope.PartyToast(toastMsg: String?) {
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
}

@Composable
private fun BoxScope.PartyDock(hudVisible: Boolean, isTv: Boolean, party: net.ssync.player.WatchParty?, peeBreak: net.ssync.player.WatchPartyPeeBreak?, canResumePeeBreak: Boolean, peeCooldownSec: Int, isRateLimited: Boolean, unreadChat: Int, chatOpen: Boolean, muted: Boolean, onInteract: () -> Unit, onTogglePause: () -> Unit, onPee: () -> Unit, onReact: (String) -> Unit, onToggleChat: () -> Unit, onToggleMuted: () -> Unit, onLeaveParty: () -> Unit) {
    // 4. Sleek Frosted Watch Party Social & Control Dock inside the Cinema HUD
    AnimatedVisibility(
        // a tv has the Party pill and its panel instead: this dock sat over
        // the deck where no arrow reached its chat, mute or leave
        visible = hudVisible && !isTv,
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
                    .dpadFocusable(CircleShape).clickableWhile(!pauseDisabled) {
                        onInteract()
                        onTogglePause()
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
                    .dpadFocusable(CircleShape).clickableWhile(!peeDisabled) {
                        onInteract()
                        onPee()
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
                        .dpadFocusable(CircleShape).clickableWhile(!isRateLimited) {
                            onInteract()
                            onReact(emoji)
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
                        onToggleChat()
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
                        onToggleMuted()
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
}

@Composable
private fun BoxScope.PartyPresenceStrip(hudVisible: Boolean, liveParty: net.ssync.player.WatchParty?, peeBreak: net.ssync.player.WatchPartyPeeBreak?) {
    // 4b. Top-Right "Who's Here" Presence Strip (when HUD is visible)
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
}

@Composable
private fun BoxScope.PartyChatToasts(muted: Boolean, chatOpen: Boolean, hudVisible: Boolean, chatToasts: List<Triple<String, String, String>>) {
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
}

@Composable
private fun BoxScope.PartyChatPanel(chatOpen: Boolean, isTv: Boolean, liveParty: net.ssync.player.WatchParty?, chatInput: String, onChatInput: (String) -> Unit, onCloseChat: () -> Unit, onSendChat: (String) -> Unit) {
    // 4d. Slide-Over In-Player Chat Panel
    if (chatOpen && liveParty != null && !isTv) {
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
                        .clickable { onCloseChat() }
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
                    onValueChange = onChatInput,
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
                        .clickable { onSendChat(chatInput.trim()) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun BoxScope.PartyCreditsCard(show: Boolean, liveParty: net.ssync.player.WatchParty?, isTv: Boolean, onLeaveParty: () -> Unit, onStay: () -> Unit) {
    // 4e. Post-Credits Lounge Overlay when Movie Ends
    if (show && liveParty != null) {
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
                if (isTv) {
                    CreditsLeaveTv(onLeaveParty, onStay)
                } else {
                    Text(
                        text = "Leave Party",
                        color = Color.Black,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .clip(CircleShape)
                            .hudPlayFill()
                            .clickable { onLeaveParty() }
                            .padding(horizontal = 20.dp, vertical = 9.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BoxScope.PartyCurtain(curtainMounted: Boolean, curtainOpen: Boolean, title: String) {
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
                        text = title,
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                    )
                }
            }
        }
    }
}

/** the hud's title and subtitle (its own function: VideoPlayerOverlay's body
 *  must stay under ART's compile limit, 10k code units: Part.kt) */
@Composable
private fun HudTitle(
    item: ActivePlayable,
    canJumpToChannel: Boolean,
    onOpenChannel: ((String) -> Unit)?,
    modifier: Modifier,
) {
    Column(modifier = modifier) {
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
}

/** live tv's CH ▼ / CH ▲ (its own function for the same compile limit) */
@Composable
private fun HudSurfPills(onSurf: (Int) -> Unit) {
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
                .dpadFocusable(RoundedCornerShape(999.dp))
                .clickable {
                    onSurf(-1)
                }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )
        Text(
            text = "CH ▲",
            color = SoulSyncColors.AccentLight,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .dpadFocusable(RoundedCornerShape(999.dp))
                .clickable {
                    onSurf(1)
                }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        )
    }
}

