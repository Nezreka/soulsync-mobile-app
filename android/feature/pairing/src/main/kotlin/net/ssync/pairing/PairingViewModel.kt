package net.ssync.pairing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.ssync.network.isFireTv
import net.ssync.connect.DeviceCodeClient
import net.ssync.connect.DeviceCodePoll
import net.ssync.connect.DeviceCodeSession
import net.ssync.connect.DeviceCodeStart
import net.ssync.connect.LocalServer
import net.ssync.connect.LocalServerFinder
import net.ssync.connect.LookupOutcome
import net.ssync.connect.PairingCode
import net.ssync.connect.PairingLink
import net.ssync.connect.PairingMessages
import net.ssync.connect.RendezvousClient
import net.ssync.connect.VerifiedServerAnswer
import net.ssync.network.AdmitClient
import net.ssync.network.AdmitResult
import net.ssync.network.CandidateAddressRacer
import net.ssync.network.CertPinningOkHttp
import net.ssync.network.MusicProfile
import net.ssync.network.SignInInfo
import net.ssync.storage.PairedServerRecord
import net.ssync.storage.ServerVault

sealed interface PairingStep {
    data class CodeEntry(
        val codeInput: String = "",
        val isBusy: Boolean = false,
        val errorMessage: String? = null,
        /** a SoulSync found on this network: the code is looked up there first */
        val localServer: LocalServer? = null,
    ) : PairingStep

    /**
     * this device shows a short code and waits for someone to type it into
     * SoulSync's Link a device (DESIGN-CONNECT 11). [code] is null while a
     * new one is fetched; [expiresAtMillis] counts it down on screen.
     */
    data class ShortCode(
        val code: String? = null,
        val expiresAtMillis: Long = 0L,
        val errorMessage: String? = null,
        /** stopped (ran out more than twice, turned away, or failed): a press fetches another */
        val stopped: Boolean = false,
    ) : PairingStep

    data class ConfirmFingerprint(
        val code: PairingCode,
        val answer: VerifiedServerAnswer,
        val isBusy: Boolean = false,
        val errorMessage: String? = null,
        /** approved from SoulSync's Link a device: the fingerprint is the one shown there */
        val linked: Boolean = false,
    ) : PairingStep

    data class ProfilePick(
        val answer: VerifiedServerAnswer,
        val baseUrl: String,
        val unprofiledToken: String,
        val profiles: List<MusicProfile>,
        val selectedProfile: MusicProfile? = null,
        val isBusy: Boolean = false,
        val errorMessage: String? = null,
        /** the server's sign-in rule (#2846): login mode signs in, it never lists people */
        val signIn: SignInInfo = SignInInfo(),
    ) : PairingStep

    data class Paired(val record: PairedServerRecord) : PairingStep
}

class PairingViewModel(
    private val vault: ServerVault,
    private val rendezvousClient: RendezvousClient = RendezvousClient(),
    private val localFinder: LocalServerFinder = LocalServerFinder(),
    private val deviceCodes: DeviceCodeClient? = null,
    /** what the approver sees on Link a device: honest name, app and version (11.1) */
    private val appName: String = "SoulSync Player",
    private val appVersion: String = "",
    private val deviceName: String = defaultDeviceName(),
    private val clock: () -> Long = System::currentTimeMillis,
    /** a tv: nobody wants to type sixteen characters with a remote, so it opens
     *  with the short code. it waits on that page until the service has said it
     *  hands them out, and goes to the typed code when it doesn't */
    private val codeFirst: Boolean = false,
) : ViewModel() {

    private val waitsForCode = codeFirst && deviceCodes != null
    private val _step = MutableStateFlow(if (waitsForCode) PairingStep.ShortCode() else PairingStep.CodeEntry())
    val step: StateFlow<PairingStep> = _step.asStateFlow()

    // a server found on this network; looked for once as the screen opens
    private var localServer: LocalServer? = null

    // its own flow, not a field of the step: a lookup finishing as the status
    // check lands would copy an older step over it
    private val _shortCodeOffered = MutableStateFlow(false)

    /** connect.ssync.net hands out short codes: offer "Sign in with a code" */
    val shortCodeOffered: StateFlow<Boolean> = _shortCodeOffered.asStateFlow()

    init {
        viewModelScope.launch {
            val found = runCatching { localFinder.find() }.getOrDefault(emptyList()).firstOrNull() ?: return@launch
            localServer = found
            (_step.value as? PairingStep.CodeEntry)?.let { _step.value = it.copy(localServer = found) }
        }
        // short codes only when the service says it has them (11.8)
        val codes = deviceCodes
        if (codes != null) {
            viewModelScope.launch {
                val offered = codes.available()
                _shortCodeOffered.value = offered
                // somebody may have gone on to the typed code, or come in by a link
                if (!waitsForCode || _step.value != PairingStep.ShortCode()) return@launch
                if (offered) startShortCode() else _step.value = codeEntry()
            }
        }
    }

    // its own flow too: a picture landing as someone picks must not put an
    // older step back
    private val _pictures = MutableStateFlow<Map<String, Bitmap>>(emptyMap())

    /** the pick list's pictures by profile id, as they arrive */
    val pictures: StateFlow<Map<String, Bitmap>> = _pictures.asStateFlow()
    private var pictureWork: Job? = null

    private fun loadPictures(admit: AdmitClient, unprofiledToken: String, profiles: List<MusicProfile>) {
        pictureWork?.cancel()
        _pictures.value = emptyMap()
        pictureWork = viewModelScope.launch {
            for (profile in profiles) launch {
                val bytes = admit.fetchPicture(unprofiledToken, profile.avatarUrl) ?: return@launch
                val picture = withContext(Dispatchers.Default) { decodePicture(bytes) } ?: return@launch
                _pictures.update { it + (profile.idString to picture) }
            }
        }
    }

    private var session: DeviceCodeSession? = null

    // the fingerprint a scanned link named: the relay's answer must match it
    private var linkFingerprint: String? = null
    private var work: Job? = null

    fun onCodeChanged(value: String) {
        val current = _step.value as? PairingStep.CodeEntry ?: return
        linkFingerprint = null
        _step.value = current.copy(codeInput = value, errorMessage = null)
    }

    /** a scanned soulsync://pair link: fill the code in and look it up. the
     *  user still confirms the fingerprint, as with a typed code. */
    fun startFromLink(link: PairingLink) {
        work?.cancel()
        linkFingerprint = link.fingerprint
        _step.value = codeEntry().copy(codeInput = link.codeText)
        submitCode(keepLinkFingerprint = true)
    }

    /** a link that couldn't be read: say so over the normal code boxes */
    fun showLinkProblem(message: String) {
        work?.cancel()
        linkFingerprint = null
        _step.value = codeEntry(message)
    }

    fun submitCode() = submitCode(keepLinkFingerprint = false)

    private fun submitCode(keepLinkFingerprint: Boolean) {
        val current = _step.value as? PairingStep.CodeEntry ?: return
        if (!keepLinkFingerprint) linkFingerprint = null
        val parsed = PairingCode.parse(current.codeInput).getOrElse {
            _step.value = current.copy(
                errorMessage = "Enter the 16-character pairing code shown in SoulSync Settings.",
            )
            return
        }

        _step.value = current.copy(isBusy = true, errorMessage = null)
        val expected = linkFingerprint
        work = viewModelScope.launch {
            // on the home network: ask that server directly (same sealed answer,
            // same verification); anything short of a verified answer falls
            // back to connect.ssync.net, so nothing that worked before stops
            val local = localServer?.let { localFinder.lookup(it, parsed) }
            val outcome = if (local is LookupOutcome.Verified) local else rendezvousClient.lookup(parsed)
            when (outcome) {
                is LookupOutcome.Verified -> {
                    if (expected != null && expected != outcome.answer.fingerprint) {
                        _step.value = codeEntry(
                            "The server that answered isn't the one in the QR code, so pairing stopped. " +
                                "Make a new code in SoulSync and try again.",
                        )
                        return@launch
                    }
                    _step.value = PairingStep.ConfirmFingerprint(
                        code = parsed,
                        answer = outcome.answer,
                    )
                }
                is LookupOutcome.RateLimited -> {
                    _step.value = current.copy(
                        isBusy = false,
                        errorMessage = "Too many attempts. Try again in ${outcome.retryAfterSeconds}s.",
                    )
                }
                is LookupOutcome.VersionMismatch -> {
                    _step.value = current.copy(isBusy = false, errorMessage = outcome.userMessage)
                }
                is LookupOutcome.Unreachable -> {
                    _step.value = current.copy(isBusy = false, errorMessage = outcome.userMessage)
                }
            }
        }
    }

    // ── sign in with a code (DESIGN-CONNECT 11) ──────────────────────────

    /** show a short code and wait for SoulSync to approve it */
    fun startShortCode() {
        work?.cancel()
        dropSession()
        _step.value = PairingStep.ShortCode()
        work = viewModelScope.launch { runShortCode() }
    }

    /** back to typing the 16-character code */
    fun cancelShortCode() {
        work?.cancel()
        dropSession()
        _step.value = codeEntry()
    }

    private suspend fun runShortCode() {
        val codes = deviceCodes ?: return
        var refreshes = 0
        while (true) {
            val live = when (val started = codes.start(deviceName, appName, appVersion)) {
                is DeviceCodeStart.Started -> started.session
                is DeviceCodeStart.RateLimited -> {
                    _step.value = PairingStep.ShortCode(
                        errorMessage = "Too many codes asked for. Try again in ${started.retryAfterSeconds}s.",
                        stopped = true,
                    )
                    return
                }
                is DeviceCodeStart.Failed -> {
                    _step.value = PairingStep.ShortCode(errorMessage = started.userMessage, stopped = true)
                    return
                }
            }
            session = live
            val expiresAt = clock() + live.expiresInSeconds * 1000L
            _step.value = PairingStep.ShortCode(code = live.displayCode, expiresAtMillis = expiresAt)
            var wait = live.intervalSeconds * 1000L
            while (true) {
                delay(wait)
                wait = live.intervalSeconds * 1000L
                if (clock() >= expiresAt) break
                when (val poll = codes.poll(live)) {
                    DeviceCodePoll.Waiting, DeviceCodePoll.TryAgain -> Unit
                    is DeviceCodePoll.SlowDown -> wait = maxOf(wait, poll.seconds * 1000L)
                    DeviceCodePoll.Expired -> break
                    DeviceCodePoll.Denied -> {
                        dropSession()
                        _step.value = PairingStep.ShortCode(
                            errorMessage = "That was turned away in SoulSync. Get a new code to try again.",
                            stopped = true,
                        )
                        return
                    }
                    is DeviceCodePoll.BadAnswer -> {
                        dropSession()
                        _step.value = PairingStep.ShortCode(errorMessage = poll.userMessage, stopped = true)
                        return
                    }
                    is DeviceCodePoll.Approved -> {
                        session = null
                        // the same Verify step as a typed code (11.1 step 6)
                        _step.value = PairingStep.ConfirmFingerprint(
                            code = poll.grant,
                            answer = poll.answer,
                            linked = true,
                        )
                        return
                    }
                }
            }
            // ran out: a fresh code on its own, a couple of times, then wait for a press
            dropSession()
            refreshes += 1
            if (refreshes > MAX_REFRESHES) {
                _step.value = PairingStep.ShortCode(
                    errorMessage = "The code ran out. Get a new one when you're ready.",
                    stopped = true,
                )
                return
            }
        }
    }

    private fun dropSession() {
        session?.forget()
        session = null
    }

    override fun onCleared() {
        dropSession()
        super.onCleared()
    }

    private fun codeEntry(errorMessage: String? = null) = PairingStep.CodeEntry(
        errorMessage = errorMessage,
        localServer = localServer,
    )

    fun rejectFingerprint() {
        _step.value = codeEntry("Pairing cancelled because the server fingerprint did not match.")
    }

    fun confirmFingerprintAndRedeem() {
        val current = _step.value as? PairingStep.ConfirmFingerprint ?: return
        _step.value = current.copy(isBusy = true, errorMessage = null)

        work = viewModelScope.launch {
            val pinnedClient = CertPinningOkHttp.createPinnedClient(
                expectedCertFingerprintSha256 = current.answer.certFingerprintSha256,
            )
            val racer = CandidateAddressRacer(pinnedClient)
            val baseUrl = racer.selectBestBaseUrl(current.answer.candidateAddresses)
            if (baseUrl == null) {
                // the relay found the server; none of its addresses answered (#2328)
                _step.value = current.copy(
                    isBusy = false,
                    errorMessage = PairingMessages.CANT_CONNECT,
                )
                return@launch
            }

            val admit = AdmitClient(baseUrl = baseUrl, pinnedClient = pinnedClient)
            val redeem = admit.redeemCode(current.code, deviceName)
            if (redeem !is AdmitResult.Success) {
                val status = (redeem as? AdmitResult.Failed)?.status ?: -1
                _step.value = codeEntry(PairingMessages.forRedeemStatus(status))
                return@launch
            }

            // a grant minted for a profile joins as it, nothing to pick (11.5);
            // anything else picks on this screen as always
            val joined = redeem.data.joinedProfile
            if (joined != null) {
                val record = PairedServerRecord(
                    lookupId = current.answer.lookupId,
                    serverPubkey = current.answer.identity.publicKeyBase64Url,
                    certFingerprintSha256 = current.answer.certFingerprintSha256,
                    candidateAddresses = current.answer.candidateAddresses,
                    lastWorkingBaseUrl = baseUrl,
                    deviceToken = redeem.data.token,
                    serverName = current.answer.serverName,
                    profileId = joined.id.content,
                    profileName = joined.name,
                )
                vault.save(record)
                _step.value = PairingStep.Paired(record)
                return@launch
            }

            when (val listResult = admit.fetchPickOptions(redeem.data.token)) {
                is AdmitResult.Success -> {
                    _step.value = PairingStep.ProfilePick(
                        answer = current.answer,
                        baseUrl = baseUrl,
                        unprofiledToken = redeem.data.token,
                        profiles = listResult.data.profiles,
                        signIn = listResult.data.signIn,
                    )
                    loadPictures(admit, redeem.data.token, listResult.data.profiles)
                }
                AdmitResult.UnprofiledTokenExpired -> resetToCodeEntryExpired()
                AdmitResult.InvalidCredentials,
                is AdmitResult.Failed,
                -> _step.value = current.copy(
                    isBusy = false,
                    errorMessage = "Could not load profiles from your SoulSync server.",
                )
            }
        }
    }

    fun selectProfile(profile: MusicProfile) {
        val current = _step.value as? PairingStep.ProfilePick ?: return
        if (profile.requiresPin || profile.requiresPassword) {
            _step.value = current.copy(selectedProfile = profile, errorMessage = null)
        } else {
            completeProfilePick(profile = profile, pin = null, password = null)
        }
    }

    fun dismissCredentialPrompt() {
        val current = _step.value as? PairingStep.ProfilePick ?: return
        _step.value = current.copy(selectedProfile = null, errorMessage = null)
    }

    fun submitProfileCredentials(secret: String) {
        val current = _step.value as? PairingStep.ProfilePick ?: return
        val profile = current.selectedProfile ?: return
        val pin = if (profile.requiresPin) secret else null
        val password = if (profile.requiresPassword) secret else null
        completeProfilePick(profile = profile, pin = pin, password = password)
    }

    /** login mode (#2846): sign in as your own account, the server's directory never shown */
    fun submitSignIn(username: String, password: String) {
        val current = _step.value as? PairingStep.ProfilePick ?: return
        if (current.isBusy) return
        if (username.isBlank() || password.isEmpty()) {
            _step.value = current.copy(errorMessage = "Enter your username and password.")
            return
        }
        _step.value = current.copy(isBusy = true, errorMessage = null, selectedProfile = null)
        work = viewModelScope.launch {
            val pinnedClient = CertPinningOkHttp.createPinnedClient(
                expectedCertFingerprintSha256 = current.answer.certFingerprintSha256,
            )
            val admit = AdmitClient(baseUrl = current.baseUrl, pinnedClient = pinnedClient)
            when (val res = admit.signIn(current.unprofiledToken, username, password)) {
                is AdmitResult.Success -> savePaired(current, res.data)
                AdmitResult.UnprofiledTokenExpired -> resetToCodeEntryExpired()
                AdmitResult.InvalidCredentials ->
                    _step.value = current.copy(isBusy = false, errorMessage = "Wrong username or password.")
                is AdmitResult.Failed -> _step.value = current.copy(isBusy = false, errorMessage = res.message)
            }
        }
    }

    private suspend fun savePaired(current: PairingStep.ProfilePick, picked: net.ssync.network.PickProfileResponse) {
        val record = PairedServerRecord(
            lookupId = current.answer.lookupId,
            serverPubkey = current.answer.identity.publicKeyBase64Url,
            certFingerprintSha256 = current.answer.certFingerprintSha256,
            candidateAddresses = current.answer.candidateAddresses,
            lastWorkingBaseUrl = current.baseUrl,
            deviceToken = picked.deviceToken,
            serverName = current.answer.serverName,
            profileId = picked.profileId,
            profileName = picked.profileName,
        )
        vault.save(record)
        _step.value = PairingStep.Paired(record)
    }

    private fun completeProfilePick(profile: MusicProfile, pin: String?, password: String?) {
        val current = _step.value as? PairingStep.ProfilePick ?: return
        _step.value = current.copy(isBusy = true, errorMessage = null)

        work = viewModelScope.launch {
            val pinnedClient = CertPinningOkHttp.createPinnedClient(
                expectedCertFingerprintSha256 = current.answer.certFingerprintSha256,
            )
            val admit = AdmitClient(baseUrl = current.baseUrl, pinnedClient = pinnedClient)
            when (val res = admit.pickProfile(current.unprofiledToken, profile.idInt, pin, password)) {
                is AdmitResult.Success -> savePaired(current, res.data)
                AdmitResult.UnprofiledTokenExpired -> resetToCodeEntryExpired()
                AdmitResult.InvalidCredentials -> {
                    _step.value = current.copy(
                        isBusy = false,
                        errorMessage = if (profile.requiresPin) "Incorrect PIN. Try again." else "Incorrect password. Try again.",
                    )
                }
                is AdmitResult.Failed -> {
                    _step.value = current.copy(isBusy = false, errorMessage = res.message)
                }
            }
        }
    }

    private fun resetToCodeEntryExpired() {
        _step.value = codeEntry("Your pairing session expired. Generate a new code in SoulSync Settings.")
    }
}

private const val MAX_REFRESHES = 2

/** the name this device is listed under: the one its owner gave a fire tv, not "Amazon AFTKA" */
fun pairingDeviceName(context: android.content.Context): String = fireTvName(
    isFireTv = context.isFireTv(),
    given = runCatching {
        android.provider.Settings.Global.getString(context.contentResolver, android.provider.Settings.Global.DEVICE_NAME)
    }.getOrNull(),
    model = Build.MODEL.orEmpty(),
) ?: defaultDeviceName()

/** null on anything but a fire tv */
fun fireTvName(isFireTv: Boolean, given: String?, model: String): String? = when {
    !isFireTv -> null
    !given.isNullOrBlank() && !given.trim().equals(model, ignoreCase = true) -> given.trim().take(60)
    model.isBlank() -> "Fire TV"
    else -> "Fire TV ($model)"
}

internal fun defaultDeviceName(): String =
    "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android Device" }

/** a tile's picture is 108 dp across: never held bigger than it's drawn on a 4K screen */
internal fun decodePicture(bytes: ByteArray): Bitmap? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    var sample = 1
    while (minOf(size.outWidth, size.outHeight) / (sample * 2) >= 432) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}
