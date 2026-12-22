package net.ssync.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import net.ssync.connect.PairingCode
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Response from `POST /api/devices/redeem` in SoulSync (`api/devices.py`).
 */
@Serializable
data class RedeemCodeResponse(
    val success: Boolean = true,
    val token: String,
    @SerialName("device_id")
    val deviceId: Long = 0L,
    @SerialName("pick_seconds")
    val pickSeconds: Long = 900L,
    /** set when the code was a grant minted for a profile (DESIGN-CONNECT
     *  11.5): the token already belongs to it and there's nothing to pick */
    val profile: PickedProfileDto? = null,
) {
    val joinedProfile: PickedProfileDto? get() = profile?.takeIf { pickSeconds == 0L }

    override fun toString(): String =
        "RedeemCodeResponse(deviceId=$deviceId, pickSeconds=$pickSeconds, token=REDACTED)"
}

/**
 * Profile item from `GET /api/devices/me/profiles` (`core/connect/pick.py:pick_list`).
 * `needs` is `"pin"`, `"password"`, or `null`.
 */
@Serializable
data class MusicProfile(
    val id: JsonPrimitive,
    val name: String,
    val needs: String? = null,
    @SerialName("avatar_color")
    val avatarColor: String? = null,
    @SerialName("avatar_url")
    val avatarUrl: String? = null,
) {
    val idString: String get() = id.content
    val idInt: Int get() = id.content.toInt()
    val requiresPin: Boolean get() = needs == "pin"
    val requiresPassword: Boolean get() = needs == "password"
}

/**
 * How a device gets its profile (#2846): in login mode ([required]) it signs in
 * with a username and password ([methods] has "password"; empty on a single
 * sign-on only server) and the pick list names nobody but the Guest.
 */
@Serializable
data class SignInInfo(
    val required: Boolean = false,
    val methods: List<String> = emptyList(),
    val guest: Boolean = false,
) {
    val passwordAllowed: Boolean get() = "password" in methods
}

@Serializable
data class ProfilePickListResponse(
    val success: Boolean = true,
    val profiles: List<MusicProfile> = emptyList(),
    @SerialName("sign_in")
    val signIn: SignInInfo? = null,
)

/** the pick list and how this server wants a device to sign in */
data class PickOptions(val profiles: List<MusicProfile>, val signIn: SignInInfo)

@Serializable
data class PickedProfileDto(
    val id: JsonPrimitive,
    val name: String,
)

@Serializable
internal data class PickProfileEnvelope(
    val success: Boolean = true,
    val profile: PickedProfileDto,
)

/**
 * Completed profile pick result carrying the upgraded permanent revocable device token.
 */
data class PickProfileResponse(
    val deviceToken: String,
    val profileId: String,
    val profileName: String,
) {
    override fun toString(): String =
        "PickProfileResponse(profileId=$profileId, profileName=$profileName, deviceToken=REDACTED)"
}

sealed interface AdmitResult<out T> {
    data class Success<T>(val data: T) : AdmitResult<T>
    data object UnprofiledTokenExpired : AdmitResult<Nothing>
    data object InvalidCredentials : AdmitResult<Nothing>
    /** [status] is the HTTP status, 0 when the server never answered */
    data class Failed(val message: String, val status: Int = 0) : AdmitResult<Nothing>
}

@Serializable
private data class RedeemRequestBody(
    val code: String,
    val name: String,
    val platform: String = "android",
    val app: String = "player",
)

@Serializable
private data class SignInRequestBody(val username: String, val password: String)

@Serializable
private data class PickProfileRequestBody(
    @SerialName("profile_id")
    val profileId: Int,
    val pin: String? = null,
    val password: String? = null,
)

/**
 * Direct SoulSync Admit layer client aligned 1:1 with `api/devices.py` (DESIGN-CONNECT v0 Section 7).
 *
 * All calls go directly to the paired SoulSync server over cert-pinned HTTPS:
 * 1. `POST /api/devices/redeem`: presents raw pairing code -> mints 15-min unprofiled token.
 * 2. `GET /api/devices/me/profiles`: returns profiles ALREADY filtered server-side by `"Use music apps"`
 *    (kid profiles excluded; client never filters).
 * 3. `POST /api/devices/me/profile`: completes profile pick (with PIN or password if `needs` requires it)
 *    -> upgrades the token in-place to a permanent per-device revocable token.
 */
class AdmitClient(
    private val baseUrl: String,
    private val pinnedClient: OkHttpClient,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    },
) {
    suspend fun redeemCode(
        pairingCode: PairingCode,
        deviceName: String,
    ): AdmitResult<RedeemCodeResponse> = withContext(Dispatchers.IO) {
        val payload = RedeemRequestBody(
            code = pairingCode.rawForDirectRedemption(),
            name = deviceName,
        )
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/devices/redeem")
            .post(json.encodeToString(RedeemRequestBody.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()

        executeAdmitCall(request) { body ->
            json.decodeFromString<RedeemCodeResponse>(body)
        }
    }

    suspend fun fetchProfilePickList(
        unprofiledToken: String,
    ): AdmitResult<List<MusicProfile>> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/devices/me/profiles")
            .header("Authorization", "Bearer $unprofiledToken")
            .get()
            .build()

        executeAdmitCall(request) { body ->
            json.decodeFromString<ProfilePickListResponse>(body).profiles
        }
    }

    /** the pick list with the server's sign-in rule; an older server answers no rule (pick only) */
    suspend fun fetchPickOptions(
        unprofiledToken: String,
    ): AdmitResult<PickOptions> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/devices/me/profiles")
            .header("Authorization", "Bearer $unprofiledToken")
            .get()
            .build()

        executeAdmitCall(request) { body ->
            val res = json.decodeFromString<ProfilePickListResponse>(body)
            PickOptions(res.profiles, res.signIn ?: SignInInfo())
        }
    }

    /**
     * A picture on the pick list, or null: the tile keeps its letter. The token
     * goes to this server and nobody else. A picture kept somewhere else (a Plex
     * or Steam address) is asked for without it, over an ordinary client: the
     * pinned one knows only the server.
     */
    suspend fun fetchPicture(
        unprofiledToken: String,
        avatarUrl: String?,
    ): ByteArray? = withContext(Dispatchers.IO) {
        val address = avatarUrl?.trim().orEmpty()
        val own = address.startsWith("/") && !address.startsWith("//")
        if (!own && !address.startsWith("https://") && !address.startsWith("http://")) return@withContext null
        try {
            val request = Request.Builder().get()
            if (own) {
                request.url(baseUrl.trimEnd('/') + address).header("Authorization", "Bearer $unprofiledToken")
            } else {
                request.url(address)
            }
            (if (own) pinnedClient else elsewhere).newCall(request.build()).execute().use { response ->
                val source = response.body?.source()
                when {
                    !response.isSuccessful || source == null -> null
                    source.request(MAX_PICTURE_BYTES + 1) -> null // far too big for a face
                    else -> source.readByteArray()
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    private val elsewhere by lazy { OkHttpClient() }

    /**
     * `POST /api/devices/me/sign-in`: sign in as an account (#2846). A wrong
     * name and a wrong password read the same ([AdmitResult.InvalidCredentials]);
     * a 401 the device gate gives (the pick window ran out) is an expired token.
     */
    suspend fun signIn(
        unprofiledToken: String,
        username: String,
        password: String,
    ): AdmitResult<PickProfileResponse> = withContext(Dispatchers.IO) {
        val payload = SignInRequestBody(username = username.trim(), password = password)
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/devices/me/sign-in")
            .header("Authorization", "Bearer $unprofiledToken")
            .post(json.encodeToString(SignInRequestBody.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()
        try {
            pinnedClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> {
                        val env = json.decodeFromString<PickProfileEnvelope>(body)
                        AdmitResult.Success(
                            PickProfileResponse(
                                deviceToken = unprofiledToken,
                                profileId = env.profile.id.content,
                                profileName = env.profile.name,
                            ),
                        )
                    }
                    response.code == 401 && body.contains("Invalid username or password") ->
                        AdmitResult.InvalidCredentials
                    response.code == 401 -> AdmitResult.UnprofiledTokenExpired
                    response.code == 409 && body.contains("device_pick_expired") -> AdmitResult.UnprofiledTokenExpired
                    response.code == 429 ->
                        AdmitResult.Failed("Too many attempts. Wait a moment and try again.", 429)
                    else -> AdmitResult.Failed(
                        serverMessage(body) ?: "Sign-in failed (HTTP ${response.code})",
                        response.code,
                    )
                }
            }
        } catch (e: Exception) {
            AdmitResult.Failed(e.message ?: "Network error during sign-in")
        }
    }

    private fun serverMessage(body: String): String? = runCatching {
        val obj = json.parseToJsonElement(body) as? kotlinx.serialization.json.JsonObject
        val m = obj?.get("message") as? JsonPrimitive
        m?.content?.takeIf { it.isNotBlank() }
    }.getOrNull()

    suspend fun pickProfile(
        unprofiledToken: String,
        profileId: Int,
        pin: String? = null,
        password: String? = null,
    ): AdmitResult<PickProfileResponse> = withContext(Dispatchers.IO) {
        val payload = PickProfileRequestBody(
            profileId = profileId,
            pin = pin,
            password = password,
        )
        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/api/devices/me/profile")
            .header("Authorization", "Bearer $unprofiledToken")
            .post(json.encodeToString(PickProfileRequestBody.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()

        executeAdmitCall(request) { body ->
            val env = json.decodeFromString<PickProfileEnvelope>(body)
            PickProfileResponse(
                deviceToken = unprofiledToken,
                profileId = env.profile.id.content,
                profileName = env.profile.name,
            )
        }
    }

    private fun <T> executeAdmitCall(
        request: Request,
        parser: (String) -> T,
    ): AdmitResult<T> {
        return try {
            pinnedClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> AdmitResult.Success(parser(body))
                    response.code == 401 -> AdmitResult.UnprofiledTokenExpired
                    response.code == 409 && body.contains("device_pick_expired") ->
                        AdmitResult.UnprofiledTokenExpired
                    response.code == 403 -> AdmitResult.InvalidCredentials
                    else -> AdmitResult.Failed("Admit request failed (HTTP ${response.code})", response.code)
                }
            }
        } catch (e: Exception) {
            AdmitResult.Failed(e.message ?: "Network error during Admit flow")
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val MAX_PICTURE_BYTES = 4L * 1024 * 1024
    }
}
