package net.ssync.app.player

import net.ssync.pairing.ui.dpadFocusable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.Person
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.DeviceProfileInfo
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/** asked once a launch (a profile switch from the menu is its own question) */
internal object ProfileGate {
    @Volatile var pickedThisLaunch: Boolean = false

    enum class Launch {
        /** no question: home, as the profile this device is on */
        STRAIGHT_IN,

        /** sign in as the last profile; its PIN is asked for if it has one */
        LAST_PROFILE,

        /** "Who's watching?" */
        ASK,
    }

    /**
     * how a launch begins. [auto]: Settings, "Sign in automatically".
     * [last]: the profile this device is on. [pinSkippedFor]: the profile that
     * chose not to be asked for its PIN here. [open]: the last profile, if it
     * had no PIN when it was picked.
     */
    fun launch(picked: Boolean, auto: Boolean, last: String, pinSkippedFor: String?, open: String?): Launch = when {
        picked -> Launch.STRAIGHT_IN
        !auto -> Launch.ASK
        last == pinSkippedFor || last == open -> Launch.STRAIGHT_IN
        else -> Launch.LAST_PROFILE
    }

    fun launch(context: android.content.Context, record: net.ssync.storage.PairedServerRecord): Launch = launch(
        picked = pickedThisLaunch,
        auto = PlayerDevicePrefs.autoSignIn(context, record.lookupId),
        last = record.profileId,
        pinSkippedFor = PlayerDevicePrefs.pinSkippedFor(context, record.lookupId),
        open = PlayerDevicePrefs.openProfile(context, record.lookupId),
    )
}

/**
 * "Who's watching?", plex's way: every profile this device may use, picked
 * with the remote or a tap; a profile with a PIN asks for it on a number pad
 * (admin always has one, the manager enforces it). the server checks the PIN
 * on every pick, the one you're already on included.
 *
 * [onPicked] gets the profile signed in to; [onSkip] when the list can't be
 * read (no server): the app opens as it was rather than locking you out.
 *
 * [last]: sign in as this profile right away (Settings, "Sign in
 * automatically"), its PIN pad first when it has one; Back from there is the
 * list of everyone.
 */
@Composable
internal fun WhoIsWatching(
    api: PlayerApiClient,
    last: String? = null,
    onPicked: (DeviceProfileInfo) -> Unit,
    onSkip: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var profiles by remember { mutableStateOf<List<DeviceProfileInfo>?>(null) }
    var asking by remember { mutableStateOf<DeviceProfileInfo?>(null) }
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // the last profile, being signed in without a question
    var entering by remember { mutableStateOf(false) }

    LaunchedEffect(api) {
        // right after the phone unlocks the network can take a moment: a
        // first failure skipped the picker straight into the last profile.
        // a few tries first; still nothing means offline (downloads only)
        var r = api.fetchSwitchProfiles()
        var tries = 0
        while (r is MusicApiResult.Error && tries < 4) {
            delay(1_200L)
            r = api.fetchSwitchProfiles()
            tries += 1
        }
        when (r) {
            is MusicApiResult.Success -> {
                // login mode (#2846): whoever signed in is who's watching, straight in
                if (r.data.isEmpty() || api.signInRequired) onSkip() else {
                    val back = r.data.firstOrNull { it.id.toString() == last }
                    if (back != null) {
                        if (asksFor(back)) asking = back else entering = true
                    }
                    profiles = r.data
                }
            }
            else -> onSkip()
        }
    }

    fun signIn(p: DeviceProfileInfo, code: String?, password: String? = null) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            when (val r = api.switchDeviceProfile(p.id, pin = code, password = password)) {
                is MusicApiResult.Success -> onPicked(r.data)
                is MusicApiResult.Error -> {
                    error = when {
                        code != null -> "That PIN didn't work"
                        password != null -> "That password didn't work"
                        else -> r.message
                    }
                    pin = ""
                }
                MusicApiResult.DeviceRevoked -> onSkip()
            }
            busy = false
            entering = false
        }
    }

    // (after signIn is there to call)
    LaunchedEffect(entering) {
        if (entering) profiles?.firstOrNull { it.id.toString() == last }?.let { signIn(it, null) }
    }

    fun choose(p: DeviceProfileInfo) {
        error = null
        if (asksFor(p)) {
            pin = ""
            asking = p
        } else {
            signIn(p, null)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF07080D)),
        contentAlignment = Alignment.Center,
    ) {
        PickerBackdrop(api)
        val list = profiles
        val who = asking
        when {
            list == null || entering -> CircularProgressIndicator(color = SoulSyncColors.AccentLight)
            who != null && who.needs == "password" -> PasswordEntry(
                profile = who,
                busy = busy,
                error = error,
                onSubmit = { pw -> signIn(who, null, pw) },
                onBack = {
                    asking = null
                    error = null
                },
            )
            who != null -> PinPad(
                profile = who,
                api = api,
                pin = pin,
                busy = busy,
                error = error,
                onDigit = { d ->
                    error = null
                    if (pin.length < 8) pin += d
                },
                onDelete = { pin = pin.dropLast(1) },
                onSubmit = { if (pin.isNotEmpty()) signIn(who, pin) },
                onBack = {
                    asking = null
                    error = null
                },
            )
            // a phone gets one rail of bubbles, not a row of tv-sized tiles
            !net.ssync.pairing.ui.LocalIsTv.current -> PhoneProfileRail(
                profiles = list,
                api = api,
                error = error,
                onChoose = { choose(it) },
            )
            else -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(44.dp),
            ) {
                var shown by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { shown = true }
                val titleAlpha by animateFloatAsState(if (shown) 1f else 0f, tween(520), label = "pickerTitle")
                val titleLift by animateFloatAsState(if (shown) 0f else 18f, tween(520), label = "pickerTitleLift")
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.graphicsLayer {
                        alpha = titleAlpha
                        translationY = titleLift
                    },
                ) {
                    Text("Who's watching?", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp)
                    Text("Pick your profile", color = Color.White.copy(alpha = 0.55f), fontSize = 15.sp)
                }
                val first = remember { FocusRequester() }
                var tileFocused by remember { mutableStateOf(false) }
                val target = PickerFocus.target(list)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(34.dp),
                    modifier = Modifier.onFocusChanged { tileFocused = it.hasFocus },
                ) {
                    itemsIndexed(list, key = { _, it -> it.id }) { i, p ->
                        ProfileTile(
                            profile = p,
                            api = api,
                            index = i,
                            modifier = if (p == target) {
                                Modifier.focusRequester(first)
                            } else {
                                Modifier
                            },
                            onClick = { choose(p) },
                        )
                    }
                }
                error?.let { Text(it, color = Color(0xFFFCA5A5), fontSize = 14.sp) }
                // the last-here profile is focused (and ringed) the moment the picker
                // shows. one request 80 ms in wasn't enough: after the screensaver
                // the window had no focus yet (and the lazy row's tile might not be
                // laid out), the request fell through and nothing asked again, so no
                // ring until a direction key. now: whenever the window has focus and
                // no tile does, keep asking for a few frames until one holds it
                val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
                LaunchedEffect(list, windowFocused) {
                    repeat(PickerFocus.MAX_FRAMES) {
                        if (!PickerFocus.shouldRequest(windowFocused, tileFocused, target != null)) return@LaunchedEffect
                        androidx.compose.runtime.withFrameNanos { }
                        runCatching { first.requestFocus() }
                    }
                }
            }
        }
    }
}

/** a PIN or a password first (an admin always has one) */
private fun asksFor(p: DeviceProfileInfo) = p.needs == "pin" || p.needs == "password" || p.isAdmin

/** this device is the Guest: hide what a guest can't do (core/guest.py on the server) */
internal val LocalIsGuest = androidx.compose.runtime.compositionLocalOf { false }

@Composable
private fun ProfileTile(
    profile: DeviceProfileInfo,
    api: PlayerApiClient,
    index: Int = 0,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // a phone has no remote focus: every tile full strength there
    val isTv = net.ssync.pairing.ui.LocalIsTv.current
    // in one after another, a beat apart
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(120L + index * 70L)
        shown = true
    }
    val enter by animateFloatAsState(if (shown) 1f else 0f, tween(460), label = "tileEnter")
    val scale by animateFloatAsState(if (focused) 1.12f else 1f, tween(220), label = "profileTileScale")
    val ring by animateFloatAsState(if (focused) 1f else 0f, tween(220), label = "profileTileRing")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .width(190.dp)
            .graphicsLayer {
                alpha = enter * (if (isTv) 0.62f + 0.38f * maxOf(ring, 0f) else 1f)
                translationY = (1f - enter) * 40f
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(164.dp)) {
            // a soft glow and a bright ring behind the focused one
            Box(
                Modifier
                    .size(164.dp)
                    .graphicsLayer { alpha = ring }
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(SoulSyncColors.AccentLight.copy(alpha = 0.55f), Color.Transparent),
                        ),
                    ),
            )
            Box(
                Modifier
                    .size(146.dp)
                    .graphicsLayer { alpha = ring }
                    .clip(CircleShape)
                    .background(Brush.sweepGradient(listOf(SoulSyncColors.AccentLight, Color.White, SoulSyncColors.Accent, SoulSyncColors.AccentLight))),
            )
            if (profile.guest && profile.avatarUrl == null) {
                // the guest: a quiet figure, not a letter
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(138.dp)
                        .clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(Color(0xFF3A4152), Color(0xFF1C212C))))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                ) {
                    Icon(Icons.Default.Person, contentDescription = null, tint = Color.White.copy(alpha = 0.75f), modifier = Modifier.size(70.dp))
                }
            } else {
                ProfileAvatarCircle(
                    avatarUrl = api.artwork.resolve(profile.avatarUrl) ?: api.artwork.profileAvatar(profile.id.toString()),
                    name = profile.name,
                    size = 138.dp,
                    fontSize = 50.sp,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                profile.name,
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (profile.needs != null || profile.isAdmin) {
                Icon(Icons.Default.Lock, contentDescription = if (profile.needs == "password") "Password" else "PIN", tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(14.dp))
            }
        }
        if (profile.guest) {
            Text("Watch and listen", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
        } else if (profile.active) {
            Text("Last here", color = SoulSyncColors.AccentLight.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * behind the picker: your library's backdrops, slow and soft, one fading into
 * the next. family-rated only (anyone can be standing at this screen); a small
 * picture stretched makes the blur, which an older tv's renderer can't do.
 */
@Composable
private fun PickerBackdrop(api: PlayerApiClient) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val imageLoader = LocalSoulSyncImageLoader.current
    var urls by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(api) {
        val family = setOf("G", "PG", "TV-G", "TV-Y", "TV-Y7", "TV-PG")
        fun pick(c: net.ssync.player.VideoCatalog): List<String> =
            c.movies.filter { it.hasBackdrop && it.contentRating in family }.shuffled().take(8)
                .map { api.artwork.movieBackdrop(it.id, width = 300) }
        val warm = HomeWarmCache.catalog.takeIf { it.movies.isNotEmpty() }
        urls = warm?.let(::pick).orEmpty()
        if (urls.isEmpty()) {
            (api.fetchVideoCatalog() as? MusicApiResult.Success)?.data?.let { urls = pick(it) }
        }
    }
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(urls) {
        while (urls.size > 1) {
            delay(9_000L)
            index = (index + 1) % urls.size
        }
    }
    val drift = androidx.compose.animation.core.rememberInfiniteTransition(label = "pickerDrift")
    val zoom by drift.animateFloat(
        initialValue = 1.08f,
        targetValue = 1.18f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(tween(18_000), androidx.compose.animation.core.RepeatMode.Reverse),
        label = "pickerZoom",
    )
    Box(Modifier.fillMaxSize()) {
        androidx.compose.animation.Crossfade(targetState = urls.getOrNull(index), animationSpec = tween(1600), label = "pickerBackdrop") { url ->
            if (url != null) {
                coil.compose.AsyncImage(
                    model = coil.request.ImageRequest.Builder(context).data(url).size(300, 170).build(),
                    imageLoader = imageLoader,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.Low,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            alpha = 0.55f
                        },
                )
            }
        }
        // darker toward the edges and the bottom, so the faces read first
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        listOf(Color(0x8807080D), Color(0xF207080D)),
                        radius = 1900f,
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0x6607080D), Color.Transparent, Color(0xCC07080D)))),
        )
    }
}

/** a number pad the remote can work: digits, delete, and the remote's own number keys */
@Composable
private fun PinPad(
    profile: DeviceProfileInfo,
    api: PlayerApiClient,
    pin: String,
    busy: Boolean,
    error: String?,
    onDigit: (String) -> Unit,
    onDelete: () -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    val firstKey = remember { FocusRequester() }
    val keys = Modifier.onPreviewKeyEvent { ev ->
            if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            // the remote's number keys (and a keyboard's numpad). Key.keyCode is
            // compose's own (shifted) code, so the digit comes from android's
            val code = ev.key.nativeKeyCode
            val n = when (code) {
                in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> code - android.view.KeyEvent.KEYCODE_0
                in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 -> code - android.view.KeyEvent.KEYCODE_NUMPAD_0
                else -> -1
            }
            when {
                n in 0..9 -> { onDigit(n.toString()); true }
                ev.key == Key.Backspace || ev.key == Key.Delete -> { onDelete(); true }
                else -> false
            }
        }
    val left: @Composable () -> Unit = {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
        ProfileAvatarCircle(
            avatarUrl = api.artwork.resolve(profile.avatarUrl) ?: api.artwork.profileAvatar(profile.id.toString()),
            name = profile.name,
            size = 150.dp,
            fontSize = 54.sp,
        )
        Text("Enter ${profile.name}'s PIN", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        // a wrong PIN shakes the slots, the way a phone's lock screen does
        val shake = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(error) {
            if (error != null) {
                for (x in listOf(22f, -18f, 14f, -10f, 6f, 0f)) shake.animateTo(x, tween(55))
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.graphicsLayer { translationX = shake.value },
        ) {
            repeat(maxOf(4, pin.length)) { i ->
                val filled = i < pin.length
                val pop by animateFloatAsState(if (filled) 1f else 0f, tween(160), label = "pinSlot$i")
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(width = 54.dp, height = 62.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.07f))
                        .border(
                            1.5.dp,
                            when {
                                error != null -> Color(0xFFFCA5A5)
                                i == pin.length -> Color.White.copy(alpha = 0.8f)
                                else -> Color.White.copy(alpha = 0.18f)
                            },
                            RoundedCornerShape(14.dp),
                        ),
                ) {
                    Box(
                        Modifier
                            .size(16.dp)
                            .graphicsLayer {
                                scaleX = pop
                                scaleY = pop
                                alpha = pop
                            }
                            .clip(CircleShape)
                            .background(Color.White),
                    )
                }
            }
        }
        Text(error ?: " ", color = Color(0xFFFCA5A5), fontSize = 14.sp)
        Text(
            "‹  Other profiles",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .dpadFocusable(RoundedCornerShape(50)).clickable(onClick = onBack)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        )
        }
    }
    val pad: @Composable () -> Unit = {
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("del", "0", "ok"))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            rows.forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEachIndexed { c, k ->
                        PadKey(
                            label = k,
                            // never switched off while the PIN is checked: a disabled key
                            // drops the focus, and the remote had nothing to press after
                            enabled = true,
                            modifier = if (r == 0 && c == 0) Modifier.focusRequester(firstKey) else Modifier,
                            onClick = {
                                when (k) {
                                    "del" -> onDelete()
                                    "ok" -> onSubmit()
                                    else -> onDigit(k)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
    // side by side where there's room (a tv, an open fold): stacked on a
    // phone, where side by side pushed the keys off the right edge; and on a
    // tv stacked ran the last row off the bottom
    androidx.compose.foundation.layout.BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize().then(keys),
    ) {
        if (maxWidth > 720.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(110.dp), verticalAlignment = Alignment.CenterVertically) {
                left()
                pad()
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(26.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
            ) {
                left()
                pad()
            }
        }
    }
    LaunchedEffect(profile.id) {
        delay(80L)
        runCatching { firstKey.requestFocus() }
    }
}

@Composable
private fun PadKey(label: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(68.dp)
            .graphicsLayer {
                val k = if (focused) 1.08f else 1f
                scaleX = k
                scaleY = k
            }
            .clip(CircleShape)
            .background(
                when {
                    focused -> Color.White
                    label == "ok" -> SoulSyncColors.Accent.copy(alpha = 0.7f)
                    else -> Color.White.copy(alpha = 0.09f)
                },
            )
            .border(1.dp, Color.White.copy(alpha = if (focused) 0f else 0.12f), CircleShape)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                enabled = enabled,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        val color = if (focused) SoulSyncColors.Ink else Color.White
        when (label) {
            "del" -> Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Delete", tint = color, modifier = Modifier.size(20.dp))
            "ok" -> Text("OK", color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            else -> Text(label, color = color, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PasswordEntry(
    profile: DeviceProfileInfo,
    busy: Boolean,
    error: String?,
    onSubmit: (String) -> Unit,
    onBack: () -> Unit,
) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    var value by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.width(420.dp),
    ) {
        Text("${profile.name}'s password", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        androidx.compose.material3.OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            singleLine = true,
            enabled = !busy,
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
            ),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { if (value.isNotEmpty()) onSubmit(value) }),
            modifier = Modifier.focusRequester(field),
        )
        Text(error ?: " ", color = Color(0xFFFCA5A5), fontSize = 13.sp)
        PadKey(label = "ok", enabled = !busy && value.isNotEmpty(), onClick = { onSubmit(value) })
    }
    LaunchedEffect(profile.id) {
        delay(80L)
        runCatching { field.requestFocus() }
    }
}

/** who the profile picker focuses, and when it asks (unit tested: PickerFocusTest) */
internal object PickerFocus {
    /** about a second of frames: long enough for the row to lay out after a wake */
    const val MAX_FRAMES = 60

    /** the profile that was here last, else the first */
    fun target(list: List<DeviceProfileInfo>): DeviceProfileInfo? =
        list.firstOrNull { it.active } ?: list.firstOrNull()

    /** ask for focus only with the window focused (a request before that is lost)
     *  and only while no tile has it (never steal it back from a move) */
    fun shouldRequest(windowFocused: Boolean, tileFocused: Boolean, hasTarget: Boolean): Boolean =
        windowFocused && !tileFocused && hasTarget
}
