package net.ssync.app.player

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.withResumed
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.dpadFocusable
import net.ssync.player.HearApiClient
import net.ssync.player.HearResult
import net.ssync.player.HearSessionStatus
import net.ssync.player.HearWav
import net.ssync.player.MusicApiResult
import net.ssync.player.MusicTrackRequestResult
import net.ssync.player.PlayerApiClient
import net.ssync.player.together.ListeningRooms
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * hear (design §5-§8): tap, the phone listens for up to 12 seconds, the
 * capture streams in ~2.5 s wav segments to the user's own server, and the
 * answer comes back as a card: play it or open it if it's in the library,
 * wishlist or download it if it isn't.
 *
 * the microphone rules are the design's, and they are not negotiable:
 * capture starts only on a tap here, the listening state shows itself the
 * whole time, and HearRecorder has no background or remote way in.
 */

private sealed interface HearUi {
    data object Idle : HearUi
    /** the one-time plain statement, shown before the first capture ever (design §7) */
    data object FirstAsk : HearUi
    /** recording, or done recording and waiting on the answer */
    data class Listening(val searching: Boolean) : HearUi
    data class Found(val result: HearResult) : HearUi
    /** askedOthers: false when only your own library got the question */
    data class NoMatch(val askedOthers: Boolean) : HearUi
    data object CouldntHear : HearUi
    data class Failed(val why: String, val settings: Boolean = false) : HearUi
}

/** the demo has no server that could listen */
internal object HearPlace {
    var demo by mutableStateOf(false)
}

/** whether hear has a way in: a microphone, music on, and your own server */
@Composable
internal fun rememberHears(visiting: Boolean = LocalVisiting.current): Boolean {
    val context = LocalContext.current
    val mic = remember(context) { context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) }
    return mic && musicIsOn() && !HearPlace.demo && !visiting
}

private const val HEAR_PREFS = HearSurfaces.PREFS
private const val KEY_HONESTY_SHOWN = "hear_honesty_shown"

@Composable
internal fun HearScreen(
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val visitingNow = LocalVisiting.current
    var ui by remember { mutableStateOf<HearUi>(HearUi.Idle) }
    var level by remember { mutableFloatStateOf(0f) }
    var elapsed by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var likelyConfirmed by remember { mutableStateOf(false) }
    var recorder by remember { mutableStateOf<HearRecorder?>(null) }
    var sessionJob by remember { mutableStateOf<Job?>(null) }
    // a listen is starting or running: a second tap must not start a second
    // recorder and session alongside it
    var captureActive by remember { mutableStateOf(false) }

    fun honestyShown(): Boolean =
        context.getSharedPreferences(HEAR_PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HONESTY_SHOWN, false)

    fun micGranted(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startCapture() {
        if (captureActive) return
        captureActive = true
        sessionJob?.cancel()
        recorder?.stop()
        ui = HearUi.Listening(searching = false)
        level = 0f
        elapsed = 0
        note = null
        busy = null
        likelyConfirmed = false
        // it would only hear itself. a listening room goes on for the others
        if (coordinator.isPlaying && !ListeningRooms.on) coordinator.togglePlayPause()
        val job = scope.launch {
            val sid = when (val r = api.hear.createSession()) {
                is MusicApiResult.Success -> r.data
                is MusicApiResult.Error -> {
                    ui = HearUi.Failed(r.message)
                    return@launch
                }
                MusicApiResult.DeviceRevoked -> {
                    onDeviceRevoked()
                    return@launch
                }
            }
            if (sid.isBlank()) {
                ui = HearUi.Failed("The server didn't start a hear session.")
                return@launch
            }
            // shared with the recorder thread and the upload loop, which do
            // not live on this coroutine: the first failure anywhere settles
            // the whole listen, and a settled session takes no more chunks
            val captureError = AtomicReference<String?>(null)
            val uploadError = AtomicReference<String?>(null)
            val uploadRevoked = AtomicBoolean(false)
            val sessionSettled = AtomicBoolean(false)
            val segments = Channel<ByteArray>(Channel.UNLIMITED)
            val rec = HearRecorder(
                onLevel = { level = it },
                onSegment = { segments.trySend(it) },
                onFinished = {
                    segments.close()
                    scope.launch { if (ui is HearUi.Listening) ui = HearUi.Listening(searching = true) }
                },
                onError = { why ->
                    // the mic itself failed: say so at once, with its own
                    // message, and end the listen (design §5's honesty)
                    if (captureError.compareAndSet(null, why)) {
                        segments.close()
                        scope.launch {
                            if (ui is HearUi.Listening) {
                                recorder?.stop()
                                sessionJob?.cancel()
                                ui = HearUi.Failed(why)
                            }
                        }
                    }
                },
            )
            recorder = rec
            rec.start()
            val startedAt = System.currentTimeMillis()
            // one segment is always held back: the one in hand when the
            // channel closes is the last, and it goes out marked final.
            // every send's answer is read: a refused chunk (an old server,
            // a revoked device, any error) stops the capture and fails the
            // listen out loud, never a silent gap in the sequence
            val uploadJob = launch {
                var held: ByteArray? = null
                var seq = 0
                var failed = false
                suspend fun send(bytes: ByteArray, isFinal: Boolean): Boolean =
                    when (val r = api.hear.sendChunk(sid, seq, isFinal, HearWav.encode(bytes))) {
                        is MusicApiResult.Success -> {
                            seq++
                            true
                        }
                        is MusicApiResult.Error -> {
                            uploadError.compareAndSet(null, r.message)
                            false
                        }
                        MusicApiResult.DeviceRevoked -> {
                            uploadRevoked.set(true)
                            false
                        }
                    }
                for (seg in segments) {
                    val prev = held
                    if (prev != null && !sessionSettled.get() && captureError.get() == null) {
                        if (!send(prev, false)) {
                            failed = true
                            break
                        }
                    }
                    held = seg
                }
                // a session that already settled, or a capture the mic gave
                // up on, takes no final chunk
                if (!failed && !sessionSettled.get() && captureError.get() == null && uploadError.get() == null && !uploadRevoked.get()) {
                    val last = held
                    if (last != null) send(last, true)
                    else uploadError.compareAndSet(null, "The microphone gave no sound. Is another app using it?")
                }
                if (uploadError.get() != null || uploadRevoked.get()) rec.stop()
            }
            val ticker = launch {
                while (true) {
                    elapsed = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
                    delay(250)
                }
            }
            var settled: HearSessionStatus? = null
            var failure: String? = null
            var pollErrors = 0
            val deadline = startedAt + 75_000
            while (isActive && System.currentTimeMillis() < deadline) {
                delay(1_200)
                val micErr = captureError.get()
                if (micErr != null) {
                    failure = micErr
                    break
                }
                if (uploadRevoked.get()) {
                    rec.stop()
                    ticker.cancel()
                    uploadJob.cancel()
                    onDeviceRevoked()
                    return@launch
                }
                val upErr = uploadError.get()
                if (upErr != null) {
                    failure = upErr
                    break
                }
                when (val r = api.hear.pollSession(sid)) {
                    is MusicApiResult.Success -> {
                        pollErrors = 0
                        val st = r.data
                        var stopLoop = false
                        when (st.state) {
                            "listening" -> Unit
                            "searching_wider" -> if (ui is HearUi.Listening) {
                                ui = HearUi.Listening(searching = true)
                            }
                            "matched", "no_match", "couldnt_hear", "node_unavailable" -> {
                                // a terminal state ends the capture the moment it lands (design §5)
                                sessionSettled.set(true)
                                rec.stop()
                                settled = st
                                stopLoop = true
                            }
                            else -> {
                                failure = "The server answered with a state Hear doesn't know: '${st.state}'."
                                stopLoop = true
                            }
                        }
                        if (stopLoop) break
                    }
                    is MusicApiResult.Error -> {
                        // one dropped poll is weather; the same failure three
                        // polls running is the answer, and a plain refusal
                        // (no hear on the server, a refused token) is never
                        // worth waiting out
                        pollErrors++
                        if (r.message == HearApiClient.NOT_ON_SERVER ||
                            r.message == HearApiClient.NOT_SIGNED_IN ||
                            pollErrors >= 3
                        ) {
                            failure = r.message
                            break
                        }
                    }
                    MusicApiResult.DeviceRevoked -> {
                        rec.stop()
                        ticker.cancel()
                        uploadJob.cancel()
                        onDeviceRevoked()
                        return@launch
                    }
                }
            }
            rec.stop()
            ticker.cancel()
            // an answer that's here doesn't wait for a piece still on its way
            uploadJob.cancel()
            if (failure == null && uploadRevoked.get()) {
                onDeviceRevoked()
                return@launch
            }
            val uploadFailure = failure ?: uploadError.get()
            val micFailure = captureError.get()
            val st = settled
            val found = st?.result
            ui = when {
                micFailure != null -> HearUi.Failed(micFailure)
                uploadFailure != null -> HearUi.Failed(uploadFailure)
                failure != null -> HearUi.Failed(failure)
                st == null -> HearUi.Failed("The search took too long. Try again.")
                st.state == "couldnt_hear" -> HearUi.CouldntHear
                st.state == "no_match" -> HearUi.NoMatch(st.networkAsked)
                st.state == "node_unavailable" ->
                    HearUi.Failed("Your server can't reach its MetaSync right now. Try again in a while.")
                st.state == "matched" && found != null && !found.tier.equals("none", ignoreCase = true) && found.hasRealIdentity ->
                    HearUi.Found(found)
                // a "match" with no real title and artist is not an answer:
                // nothing to show, and nothing a request could be sent for
                st.state == "matched" -> HearUi.NoMatch(st.networkAsked)
                else -> HearUi.Failed("Something went wrong.")
            }
        }
        sessionJob = job
        job.invokeOnCompletion { if (sessionJob === job) captureActive = false }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            startCapture()
        } else {
            // refused twice, android doesn't ask again: only its settings help
            ui = HearUi.Failed("Hear can't listen without the microphone. Allow it for SoulSync and try again.", settings = true)
        }
    }

    fun onListenTap() {
        if (!honestyShown()) {
            // the first identification ever: say plainly what happens to
            // the audio and the hashes before any capture starts (design
            // §7). the session protocol carries no flag for this in v1;
            // the statement is the app's, shown once, never again.
            ui = HearUi.FirstAsk
            return
        }
        if (!micGranted()) {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startCapture()
    }

    fun stopListening() {
        val now = ui as? HearUi.Listening ?: return
        recorder?.stop()
        if (now.searching) {
            sessionJob?.cancel()
            ui = HearUi.Idle
        } else {
            ui = HearUi.Listening(searching = true)
        }
    }

    // another app, a locked phone: the microphone is off at once
    val onScreen = rememberOnScreen()
    LaunchedEffect(onScreen.value) {
        if (!onScreen.value) recorder?.stop()
    }

    // the app leaves the foreground (home, lock, a call): the microphone
    // stops that moment and the session is cancelled, never carried into
    // the background (design §7). leaving the page does the same through
    // the dispose below
    fun settleBackgrounded() {
        recorder?.stop()
        recorder = null
        sessionJob?.cancel()
        sessionJob = null
        // the slot is freed here, in the same breath: cancellation lands
        // whenever the coroutine gets to it, and by then sessionJob is
        // already null, so the job's invokeOnCompletion guard
        // (sessionJob === job) would skip its reset and leave captureActive
        // set for the life of this screen, with "try again" silently dead
        captureActive = false
        if (ui is HearUi.Listening) {
            ui = if (HearArrival.interrupted()) HearUi.Idle
            else HearUi.Failed("Listening stopped because the app went to the background. Hear never listens back there.")
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    // identify was tapped outside the app: the same as the button here, once
    // the phone is unlocked and this page is in front. for good: while the
    // panel with the tile still closes over it android pauses it once more,
    // and a pause ends the listening
    val arrival by HearArrival.state.collectAsState()
    val inFront = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(arrival, inFront) {
        if (arrival != HearArrival.State.READY || !inFront) return@LaunchedEffect
        delay(300)
        lifecycleOwner.lifecycle.withResumed { if (HearArrival.consume()) onListenTap() }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                settleBackgrounded()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            recorder?.stop()
            sessionJob?.cancel()
            // same rule as settleBackgrounded: whoever drops the job frees
            // the listen slot in the same breath, never via the completion
            // handler alone
            sessionJob = null
            captureActive = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Hear", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(
                "Hold your phone up to a song and Hear asks your SoulSync what it is.",
                color = SoulSyncColors.TextSoft,
                fontSize = 14.sp,
            )
        }

        when (val s = ui) {
            HearUi.Idle -> {
                HearMicButton(listening = false, level = 0f) { onListenTap() }
                Text(
                    "Tap to listen. Hear listens for up to ${HearRecorder.MAX_SECONDS} seconds and stops " +
                        "on its own the moment it knows. The microphone only ever runs from your tap, on this page.",
                    color = SoulSyncColors.TextSecondary,
                    fontSize = 13.sp,
                )
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.05f))) { HearOutsideRows() }
            }
            HearUi.FirstAsk -> {
                HearCard {
                    Text("Before the first listen", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Hear sends a few seconds of audio only to your own SoulSync server. Your server " +
                            "turns it into fingerprint hashes and throws the audio away. Nothing is stored.\n\n" +
                            "When the song isn't in your library, your server can ask other SoulSync libraries " +
                            "what it is. Only the fingerprint hashes travel for that, never audio, and a library " +
                            "that answers learns that someone is hearing that song right now.",
                        color = SoulSyncColors.TextSoft,
                        fontSize = 14.sp,
                    )
                    HearPills(
                        listOf(
                            "I understand, start listening" to {
                                context.getSharedPreferences(HEAR_PREFS, Context.MODE_PRIVATE)
                                    .edit().putBoolean(KEY_HONESTY_SHOWN, true).apply()
                                if (!micGranted()) {
                                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    startCapture()
                                }
                            },
                            "Not now" to { ui = HearUi.Idle },
                        ),
                    )
                }
            }
            is HearUi.Listening -> {
                HearMicButton(listening = true, level = level) { stopListening() }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFFF87171)))
                    Text(
                        if (s.searching) "Searching..." else "Listening...",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = SoulSyncColors.AccentLight)
                    if (!s.searching) Text(
                        "${elapsed.coerceAtMost(HearRecorder.MAX_SECONDS)}s / ${HearRecorder.MAX_SECONDS}s",
                        color = SoulSyncColors.TextSecondary,
                        fontSize = 13.sp,
                    )
                }
                if (!s.searching) LinearProgressIndicator(
                    progress = { level.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = SoulSyncColors.AccentLight,
                    trackColor = Color.White.copy(alpha = 0.10f),
                )
                Text(
                    if (s.searching) {
                        "Your server has the sound and is asking. You can put the phone down. Tap to stop looking."
                    } else {
                        "Keep the music playing and hold the phone toward it. Tap the mic to stop early."
                    },
                    color = SoulSyncColors.TextSecondary,
                    fontSize = 13.sp,
                )
            }
            is HearUi.Found -> HearResultCard(
                result = s.result,
                api = api,
                coordinator = coordinator,
                onNavigate = onNavigate,
                onDeviceRevoked = onDeviceRevoked,
                likelyConfirmed = likelyConfirmed,
                onConfirmLikely = { likelyConfirmed = true },
                busy = busy,
                onBusy = { busy = it },
                note = note,
                onNote = { note = it },
                onAgain = { onListenTap() },
            )
            is HearUi.NoMatch -> {
                HearCard {
                    Text("No match", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Nothing that answered knows that one. It happens with rare songs, quiet rooms " +
                            "and short listens.",
                        color = SoulSyncColors.TextSoft,
                        fontSize = 14.sp,
                    )
                    if (!s.askedOthers) Text(
                        "Only your own library was asked. To ask other people's too, turn on Ask other servers too " +
                            "in SoulSync under Settings, Connections, MetaSync.",
                        color = SoulSyncColors.TextSoft,
                        fontSize = 14.sp,
                    )
                    HearPills(
                        buildList {
                            add("Try again" to { onListenTap() })
                            // search at a friend's place searches their
                            // catalogue, not the one this answer came from
                            if (!visitingNow) {
                                add("Type to search" to { onNavigate(PlayerDestination.Search) })
                            }
                        },
                    )
                }
            }
            HearUi.CouldntHear -> {
                HearCard {
                    Text("Couldn't hear it well enough", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "That was too quiet or too noisy to read. Move closer to the music, point the " +
                            "phone at it, and keep talking and other noise down, then try again.",
                        color = SoulSyncColors.TextSoft,
                        fontSize = 14.sp,
                    )
                    HearPills(listOf("Try again" to { onListenTap() }))
                }
            }
            is HearUi.Failed -> {
                HearCard {
                    Text(s.why, color = SoulSyncColors.TextSoft, fontSize = 14.sp)
                    HearPills(
                        listOfNotNull(
                            "Try again" to { onListenTap() },
                            if (s.settings) "App settings" to {
                                val page = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                )
                                runCatching { context.startActivity(page) }
                                Unit
                            } else null,
                        ),
                    )
                }
            }
        }
    }
}

/** the big round button: a mic when idle, a stop square while listening, ringed by the live level */
@Composable
private fun HearMicButton(listening: Boolean, level: Float, onClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(112.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.05f + level * 0.10f))
                .border(2.dp, if (listening) Color(0xFFF87171) else SoulSyncColors.AccentLight, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(CircleShape)
                    .background(if (listening) Color(0xFF7F1D1D) else SoulSyncColors.Accent.copy(alpha = 0.85f))
                    .dpadFocusable(CircleShape)
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (listening) Icons.Default.Stop else Icons.Default.Mic,
                    contentDescription = if (listening) "Stop listening" else "Listen",
                    tint = Color.White,
                    modifier = Modifier.size(38.dp),
                )
            }
        }
    }
}

/** the card every hear state answers in, cloned from PastedLinkCard's shape */
@Composable
private fun HearCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
internal fun HearPills(actions: List<Pair<String, () -> Unit>>) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(actions.size) { i ->
            val (label, run) = actions[i]
            LyricsPill(label = label, on = i == 0, onClick = run)
        }
    }
}

@Composable
private fun HearResultCard(
    result: HearResult,
    api: PlayerApiClient,
    coordinator: PlaybackCoordinator,
    onNavigate: (PlayerDestination) -> Unit,
    onDeviceRevoked: () -> Unit,
    likelyConfirmed: Boolean,
    onConfirmLikely: () -> Unit,
    busy: String?,
    onBusy: (String?) -> Unit,
    note: String?,
    onNote: (String?) -> Unit,
    onAgain: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val visiting = LocalVisiting.current
    // the screen only builds this card for a result with a real title and
    // artist (HearResult.hasRealIdentity); there is no "Untitled" here
    val recording = result.recording
    val title = recording?.title.orEmpty()
    val artist = recording?.artist.orEmpty()
    val art = result.openAlbumId?.let { api.artwork.albumArtwork(it) } ?: api.artwork.resolve(recording?.imageUrl)
    HearCard {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp).clip(RoundedCornerShape(10.dp))) {
                SoulSyncArtwork(url = art, contentDescription = title, fallbackIcon = Icons.Default.MusicNote, modifier = Modifier.size(72.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.widthIn(max = 560.dp)) {
                Text(
                    if (result.isLikely) "LIKELY" else "MATCH",
                    color = if (result.isLikely) Color(0xFFF5C15C) else SoulSyncColors.AccentLight,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (artist.isNotBlank()) {
                    Text(artist, color = SoulSyncColors.TextSoft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!recording?.album.isNullOrBlank()) {
                    Text(recording!!.album!!, color = SoulSyncColors.TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    result.provenance(),
                    color = if (result.inLibrary) SoulSyncColors.AccentLight else SoulSyncColors.TextSecondary,
                    fontSize = 12.sp,
                )
            }
        }
        if (result.isLikely) {
            Text(
                "Likely means one library reported this and nothing backed it up yet. " +
                    "If it looks right, say so and the actions open up.",
                color = Color(0xFFF5C15C),
                fontSize = 13.sp,
            )
        }
        val trackId = result.trackId
        val actions = buildList<Pair<String, () -> Unit>> {
            if (result.isLikely && !likelyConfirmed) {
                add("That's the song" to { onConfirmLikely() })
            } else if (result.inLibrary && trackId != null) {
                add("Play" to {
                    coordinator.playAudio(
                        ActivePlayable(
                            itemType = "track",
                            itemId = trackId.toString(),
                            title = title,
                            subtitle = artist,
                            artworkUrl = art,
                            streamUrl = api.streamUrl("track", trackId.toString()),
                            parentId = result.openAlbumId?.toString(),
                        ),
                    )
                })
                // while visiting a friend, those pages would render the
                // friend's catalogue under your own server's numbers: the
                // wrong album, the wrong artist. play is home-routed and
                // stays; the opens wait until you're home again
                if (!visiting) {
                    result.openAlbumId?.let { albumId -> add("Open album" to { onNavigate(PlayerDestination.AlbumDetail(albumId)) }) }
                    result.openArtistId?.let { artistId -> add("Open artist" to { onNavigate(PlayerDestination.ArtistDetail(artistId)) }) }
                }
            } else if (!result.inLibrary) {
                // one request, honestly named: wishlist-or-download is the
                // server profile's mode, not a choice this card can offer
                // twice under two names. the note under the card says which
                // of the two the server actually did. the identity hear
                // matched (album and artist ids) rides along, the way the
                // library pages send it
                add((if (busy == "request") "Asking..." else "Get this song") to {
                    if (busy == null) {
                        onBusy("request")
                        scope.launch {
                            val res = api.requestMusicTrack(
                                title = title,
                                artist = artist,
                                album = recording?.album,
                                albumId = result.openAlbumId,
                                artistId = result.openArtistId,
                                imageUrl = recording?.imageUrl,
                            )
                            onBusy(null)
                            onNote(
                                when (res) {
                                    is MusicApiResult.Success -> when (res.data) {
                                        MusicTrackRequestResult.Wishlist -> "On the wishlist: your server looks for it now"
                                        MusicTrackRequestResult.Requested -> "Requested: it comes once an admin says yes"
                                        MusicTrackRequestResult.Owned -> "Already in your library"
                                        is MusicTrackRequestResult.Error -> (res.data as MusicTrackRequestResult.Error).message
                                    }
                                    is MusicApiResult.Error -> res.message
                                    MusicApiResult.DeviceRevoked -> {
                                        onDeviceRevoked()
                                        "Signed out"
                                    }
                                },
                            )
                        }
                    }
                })
            }
            add("Listen again" to { onAgain() })
        }
        HearPills(actions)
        note?.let { Text(it, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp) }
    }
}
