package net.ssync.app.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.player.DeviceProfileInfo
import net.ssync.player.MusicApiResult
import net.ssync.player.PlayerApiClient

/**
 * The profile sheet's "Sign in as someone else" (#2846): on a server that signs
 * people in, another person switches the device by their own username and
 * password; nobody else's name is ever listed. Its own composable to keep the
 * sheet's lambda small (the Shield's verifier).
 */
@Composable
internal fun AccountSignInSection(api: PlayerApiClient, onSignedIn: (DeviceProfileInfo) -> Unit) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (busy || username.isBlank() || password.isEmpty()) return
        busy = true
        error = null
        scope.launch {
            when (val r = api.signInAsAccount(username, password)) {
                is MusicApiResult.Success -> {
                    password = ""
                    onSignedIn(r.data)
                }
                is MusicApiResult.Error -> error = r.message
                MusicApiResult.DeviceRevoked -> error = "This device was removed from the server."
            }
            busy = false
        }
    }

    Text(
        text = "ACCOUNT",
        color = Color.White.copy(alpha = 0.52f),
        fontSize = 10.5.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 1.1.sp,
    )
    if (!open) {
        Text(
            text = "Sign in as someone else",
            color = Color.White,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                .clickable { open = true }
                .padding(horizontal = 14.dp, vertical = 14.dp),
        )
        return
    }
    val colors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = SoulSyncColors.AccentLight,
        unfocusedBorderColor = Color.White.copy(alpha = 0.18f),
        cursorColor = SoulSyncColors.AccentLight,
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("Username") },
            singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
            colors = colors,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            enabled = !busy,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            colors = colors,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, color = SoulSyncColors.Danger, fontSize = 13.sp) }
        Button(
            onClick = { submit() },
            enabled = !busy && username.isNotBlank() && password.isNotEmpty(),
            shape = RoundedCornerShape(999.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0A0C14)),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) { Text(if (busy) "Signing in…" else "Sign in", fontWeight = FontWeight.ExtraBold) }
    }
}
