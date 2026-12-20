package net.ssync.connect

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * Device-started pairing (DESIGN-CONNECT section 11): this device shows a
 * short code, a person types it into SoulSync's "Link a device", and the
 * server's sealed answer comes back through the service. The answer is
 * opened with the session hash the service gave at creation (11.3) and
 * verified exactly like a typed code's; its `grant` is then redeemed at
 * /api/devices/redeem like a code the person typed (11.4).
 *
 * Offered only when GET /v1/status lists "device_codes" (11.8).
 */
class DeviceCodeClient(
    private val baseUrl: String = RendezvousClient.PROD_BASE_URL,
    private val okHttpClient: OkHttpClient = OkHttpClient(),
    private val verifier: RendezvousAnswerVerifier = RendezvousAnswerVerifier(),
    private val keyPairFactory: () -> EphemeralX25519KeyPair = { EphemeralX25519KeyPair.generate() },
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    /** true only when the service says it hands out short codes */
    suspend fun available(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url("${root()}/v1/status").get().build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use false
                json.decodeFromString<StatusResponse>(response.body?.string().orEmpty()).offersDeviceCodes
            }
        }.getOrDefault(false)
    }

    /** 11.1 step 1: a new session with a fresh keypair */
    suspend fun start(deviceName: String, app: String, appVersion: String): DeviceCodeStart =
        withContext(Dispatchers.IO) {
            val keys = keyPairFactory()
            val body = CreateBody(
                devicePubkey = CryptoUtils.base64UrlEncodeNoPadding(keys.publicKey),
                deviceName = deviceName,
                app = app,
                appVersion = appVersion,
            )
            val request = Request.Builder()
                .url("${root()}/v1/device-codes")
                .post(json.encodeToString(CreateBody.serializer(), body).toRequestBody(JSON))
                .build()
            try {
                okHttpClient.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        keys.privateKey.fill(0)
                        return@withContext failure(text)
                    }
                    val parsed = runCatching { json.decodeFromString<CreateResponse>(text) }.getOrNull()
                    if (parsed == null || !validShortCode(parsed.shortCode) || !isHex64(parsed.sessionHash) ||
                        parsed.pollToken.isBlank()
                    ) {
                        keys.privateKey.fill(0)
                        return@withContext DeviceCodeStart.Failed(PairingMessages.RELAY_ERROR)
                    }
                    DeviceCodeStart.Started(
                        DeviceCodeSession(
                            shortCode = parsed.shortCode.uppercase().filter { it != '-' },
                            pollToken = parsed.pollToken,
                            sessionHash = parsed.sessionHash.lowercase(),
                            expiresInSeconds = parsed.expiresIn.coerceIn(1, MAX_LIFETIME_SECONDS),
                            intervalSeconds = parsed.interval.coerceIn(1, 60),
                            privateKey = keys.privateKey,
                        ),
                    )
                }
            } catch (_: IOException) {
                keys.privateKey.fill(0)
                DeviceCodeStart.Failed(PairingMessages.NO_INTERNET)
            } catch (_: Exception) {
                keys.privateKey.fill(0)
                DeviceCodeStart.Failed(PairingMessages.RELAY_ERROR)
            }
        }

    /** 11.1 step 3: one poll. the token goes in the body, never the url */
    suspend fun poll(session: DeviceCodeSession): DeviceCodePoll = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${root()}/v1/device-codes/poll")
            .post(json.encodeToString(PollBody.serializer(), PollBody(session.pollToken)).toRequestBody(JSON))
            .build()
        try {
            okHttpClient.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val envelope = runCatching { json.decodeFromString<ConnectErrorEnvelope>(text) }.getOrNull()
                    return@withContext when {
                        envelope?.error?.errorCode == ConnectErrorCode.RATE_LIMITED ->
                            DeviceCodePoll.SlowDown(envelope.error.retryAfterSeconds ?: session.intervalSeconds.toLong())
                        // the record is gone: it ran out, or was collected already
                        response.code == 404 || response.code == 410 -> DeviceCodePoll.Expired
                        else -> DeviceCodePoll.TryAgain
                    }
                }
                val parsed = runCatching { json.decodeFromString<PollResponse>(text) }.getOrNull()
                    ?: return@withContext DeviceCodePoll.TryAgain
                when (parsed.state) {
                    "waiting" -> DeviceCodePoll.Waiting
                    "expired" -> DeviceCodePoll.Expired
                    "denied" -> DeviceCodePoll.Denied
                    "approved" -> open(session, parsed.sealedAnswer)
                    else -> DeviceCodePoll.TryAgain
                }
            }
        } catch (_: IOException) {
            DeviceCodePoll.TryAgain
        } catch (_: Exception) {
            DeviceCodePoll.TryAgain
        }
    }

    private fun open(session: DeviceCodeSession, sealed: String?): DeviceCodePoll {
        val bytes = sealed?.let { decodeSealed(it) } ?: return DeviceCodePoll.BadAnswer(PairingMessages.forBadAnswer(null))
        return try {
            val answer = verifier.verifyAndUnseal(
                ephemeralPrivateKey = session.privateKey,
                sealedBytes = bytes,
                requestedCodeHash = session.sessionHash,
            )
            val grant = answer.grant?.let { PairingCode.parse(it).getOrNull() }
                ?: return DeviceCodePoll.BadAnswer(PairingMessages.forBadAnswer(null))
            DeviceCodePoll.Approved(answer, grant)
        } catch (e: Exception) {
            DeviceCodePoll.BadAnswer(PairingMessages.forBadAnswer(e))
        } finally {
            session.forget()
        }
    }

    private fun failure(text: String): DeviceCodeStart {
        val envelope = runCatching { json.decodeFromString<ConnectErrorEnvelope>(text) }.getOrNull()
        return when (envelope?.error?.errorCode) {
            ConnectErrorCode.RATE_LIMITED -> DeviceCodeStart.RateLimited(envelope.error.retryAfterSeconds ?: 60L)
            ConnectErrorCode.VERSION_MISMATCH -> DeviceCodeStart.Failed(
                "Please update the SoulSync app to sign in with a code.",
            )
            else -> DeviceCodeStart.Failed(PairingMessages.RELAY_ERROR)
        }
    }

    private fun root() = baseUrl.trimEnd('/')

    private fun decodeSealed(encoded: String): ByteArray? {
        val trimmed = encoded.trim()
        if (trimmed.length % 2 == 0 && trimmed.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            return runCatching { CryptoUtils.fromHex(trimmed) }.getOrNull()
        }
        return runCatching { CryptoUtils.base64UrlDecodeNoPadding(trimmed) }.getOrNull()
    }

    @Serializable
    private data class CreateBody(
        @SerialName("device_pubkey") val devicePubkey: String,
        @SerialName("device_name") val deviceName: String,
        val app: String,
        @SerialName("app_version") val appVersion: String,
    )

    @Serializable
    private data class CreateResponse(
        @SerialName("short_code") val shortCode: String,
        @SerialName("poll_token") val pollToken: String,
        @SerialName("session_hash") val sessionHash: String,
        @SerialName("expires_in") val expiresIn: Int = 600,
        val interval: Int = 2,
    )

    @Serializable
    private data class PollBody(@SerialName("poll_token") val pollToken: String)

    @Serializable
    private data class PollResponse(
        val state: String,
        @SerialName("sealed_answer") val sealedAnswer: String? = null,
    )

    companion object {
        const val MAX_LIFETIME_SECONDS = 600
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

        fun validShortCode(code: String): Boolean {
            val clean = code.uppercase().filter { it != '-' }
            return clean.length == 6 && clean.all { it in ALPHABET }
        }

        /** shown as XXX-XXX (11.1) */
        fun display(code: String): String {
            val clean = code.uppercase().filter { it != '-' }
            return if (clean.length == 6) "${clean.take(3)}-${clean.drop(3)}" else clean
        }

        private fun isHex64(v: String) = v.length == 64 && v.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }
}

/** one waiting session. the poll token is the credential; the short code is a label */
class DeviceCodeSession(
    val shortCode: String,
    val pollToken: String,
    val sessionHash: String,
    val expiresInSeconds: Int,
    val intervalSeconds: Int,
    internal val privateKey: ByteArray,
) {
    val displayCode: String get() = DeviceCodeClient.display(shortCode)

    /** wipe the private key once the answer is opened, or the session is dropped */
    fun forget() = privateKey.fill(0)

    internal fun privateKeyForTest(): ByteArray = privateKey

    override fun toString(): String = "DeviceCodeSession(code=$displayCode, token=REDACTED)"
}

sealed interface DeviceCodeStart {
    data class Started(val session: DeviceCodeSession) : DeviceCodeStart
    data class RateLimited(val retryAfterSeconds: Long) : DeviceCodeStart
    data class Failed(val userMessage: String) : DeviceCodeStart
}

sealed interface DeviceCodePoll {
    data object Waiting : DeviceCodePoll

    /** the answer opened and verified: [grant] is the invite code to redeem */
    data class Approved(val answer: VerifiedServerAnswer, val grant: PairingCode) : DeviceCodePoll {
        override fun toString(): String = "Approved(answer=$answer, grant=REDACTED)"
    }
    data object Expired : DeviceCodePoll
    data object Denied : DeviceCodePoll

    /** the network blinked or the service hiccuped: poll again at the interval */
    data object TryAgain : DeviceCodePoll
    data class SlowDown(val seconds: Long) : DeviceCodePoll
    data class BadAnswer(val userMessage: String) : DeviceCodePoll
}
