package net.ssync.pairing

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import net.ssync.connect.ServerIdentity
import net.ssync.connect.VerifiedServerAnswer
import net.ssync.network.AdmitClient
import net.ssync.network.AdmitResult
import net.ssync.network.SignInInfo
import okhttp3.OkHttpClient

/** debug only: the sign-in page of a server with [methods], called [serverName] */
@Composable
fun PairingSignInPreview(methods: List<String>, serverName: String?, onShortCode: (() -> Unit)?) {
    ProfilePickStage(
        state = PairingStep.ProfilePick(
            answer = VerifiedServerAnswer(ServerIdentity.fromEd25519PublicKey(ByteArray(32) { 7 }), emptyList(), "", serverName),
            baseUrl = "",
            unprofiledToken = "preview",
            profiles = emptyList(),
            signIn = SignInInfo(required = true, methods = methods),
        ),
        pictures = emptyMap(),
        onProfileClick = {},
        onSubmitCredentials = {},
        onDismissCredentials = {},
        onShortCode = onShortCode,
    )
}

/**
 * debug only: pairing's "pick a profile" step against a stand-in server at
 * [baseUrl], its list and pictures loaded the way pairing loads them.
 */
@Composable
fun PairingPickPreview(baseUrl: String) {
    var step by remember { mutableStateOf<PairingStep.ProfilePick?>(null) }
    var pictures by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    LaunchedEffect(baseUrl) {
        val admit = AdmitClient(baseUrl, OkHttpClient())
        val listed = admit.fetchPickOptions("preview") as? AdmitResult.Success ?: return@LaunchedEffect
        step = PairingStep.ProfilePick(
            answer = VerifiedServerAnswer(ServerIdentity.fromEd25519PublicKey(ByteArray(32) { 7 }), emptyList(), "", "Den"),
            baseUrl = baseUrl,
            unprofiledToken = "preview",
            profiles = listed.data.profiles,
            signIn = listed.data.signIn,
        )
        for (p in listed.data.profiles) {
            val picture = admit.fetchPicture("preview", p.avatarUrl)?.let(::decodePicture) ?: continue
            pictures = pictures + (p.idString to picture)
        }
    }
    step?.let { s ->
        ProfilePickStage(
            state = s,
            pictures = pictures,
            onProfileClick = { step = s.copy(selectedProfile = it) },
            onSubmitCredentials = {},
            onDismissCredentials = { step = s.copy(selectedProfile = null) },
        )
    }
}
