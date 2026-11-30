package net.ssync.app.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
}

/**
 * "Who's watching?", plex's way: every profile this device may use, picked
 * with the remote or a tap; a profile with a PIN asks for it on a number pad
 * (admin always has one, the manager enforces it). the server checks the PIN
 * on every pick, the one you're already on included.
 *
 * [onPicked] gets the profile signed in to; [onSkip] when the list can't be
 * read (no server): the app opens as it was rather than locking you out.
 */
@Composable
internal fun WhoIsWatching(
    api: PlayerApiClient,
    onPicked: (DeviceProfileInfo) -> Unit,
    onSkip: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var profiles by remember { mutableStateOf<List<DeviceProfileInfo>?>(null) }
    var asking by remember { mutableStateOf<DeviceProfileInfo?>(null) }
    var pin by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(api) {
        when (val r = api.fetchSwitchProfiles()) {
            is MusicApiResult.Success -> {
                if (r.data.isEmpty()) onSkip() else profiles = r.data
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
        }
    }

    fun choose(p: DeviceProfileInfo) {
        error = null
        if (p.needs == "pin" || p.needs == "password" || p.isAdmin) {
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
        val list = profiles
        val who = asking
        when {
            list == null -> CircularProgressIndicator(color = SoulSyncColors.AccentLight)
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
                onDigit = { d -> if (pin.length < 8) pin += d },
                onDelete = { pin = pin.dropLast(1) },
                onSubmit = { if (pin.isNotEmpty()) signIn(who, pin) },
                onBack = {
                    asking = null
                    error = null
                },
            )
            else -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(34.dp),
            ) {
                Text("Who's watching?", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                val first = remember { FocusRequester() }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    items(list, key = { it.id }) { p ->
                        ProfileTile(
                            profile = p,
                            api = api,
                            modifier = if (p == (list.firstOrNull { it.active } ?: list.first())) {
                                Modifier.focusRequester(first)
                            } else {
                                Modifier
                            },
                            onClick = { choose(p) },
                        )
                    }
                }
                error?.let { Text(it, color = Color(0xFFFCA5A5), fontSize = 14.sp) }
                LaunchedEffect(list) {
                    delay(80L)
                    runCatching { first.requestFocus() }
                }
            }
        }
    }
}

@Composable
private fun ProfileTile(
    profile: DeviceProfileInfo,
    api: PlayerApiClient,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, tween(150), label = "profileTileScale")
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .width(180.dp)
            .graphicsLayer {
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
        Box(
            modifier = Modifier
                .size(112.dp)
                .clip(CircleShape)
                .border(if (focused) 3.dp else 0.dp, if (focused) Color.White else Color.Transparent, CircleShape)
                .padding(if (focused) 4.dp else 0.dp),
        ) {
            ProfileAvatarCircle(
                avatarUrl = api.artwork.resolve(profile.avatarUrl) ?: api.artwork.profileAvatar(profile.id.toString()),
                name = profile.name,
                size = 104.dp,
                fontSize = 38.sp,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                profile.name,
                color = if (focused) Color.White else Color.White.copy(alpha = 0.72f),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (profile.needs != null || profile.isAdmin) {
                Icon(Icons.Default.Lock, contentDescription = if (profile.needs == "password") "Password" else "PIN", tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(13.dp))
            }
        }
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
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.onPreviewKeyEvent { ev ->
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
        },
    ) {
        ProfileAvatarCircle(
            avatarUrl = api.artwork.resolve(profile.avatarUrl) ?: api.artwork.profileAvatar(profile.id.toString()),
            name = profile.name,
            size = 76.dp,
            fontSize = 28.sp,
        )
        Text("Enter ${profile.name}'s PIN", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.height(18.dp)) {
            repeat(maxOf(4, pin.length)) { i ->
                Box(
                    Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(if (i < pin.length) Color.White else Color.White.copy(alpha = 0.18f)),
                )
            }
        }
        Text(error ?: " ", color = Color(0xFFFCA5A5), fontSize = 13.sp)
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("del", "0", "ok"))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEachIndexed { c, k ->
                        PadKey(
                            label = k,
                            enabled = !busy,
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
        Spacer(Modifier.height(4.dp))
        Text("Back to profiles", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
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
            .size(width = 76.dp, height = 52.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    focused -> Color.White
                    label == "ok" -> SoulSyncColors.Accent.copy(alpha = 0.55f)
                    else -> Color.White.copy(alpha = 0.08f)
                },
            )
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable(
                enabled = enabled,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        val color = if (focused) Color(0xFF0B0D14) else Color.White
        when (label) {
            "del" -> Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Delete", tint = color, modifier = Modifier.size(20.dp))
            "ok" -> Text("OK", color = color, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            else -> Text(label, color = color, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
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
