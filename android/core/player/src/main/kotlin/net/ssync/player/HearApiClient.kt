package net.ssync.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream

/**
 * Hear: identify a song playing nearby (design-hear §5-§8).
 *
 * the app records a few seconds of pcm and streams it, in short wav
 * segments, to the user's own server only (POST /api/hear/session...).
 * the server extracts the fingerprint landmarks and discards the audio;
 * only landmark hashes ever reach other libraries, never audio. the app
 * itself never extracts and never talks to the network of libraries.
 *
 * capture format deviation from design §5 (which says low-bitrate opus):
 * the app has no opus encoder (MediaRecorder opus needs api 29+, minSdk
 * is 26), so v1 sends lossless 16 khz mono 16-bit pcm in wav segments
 * (~2.5 s each, ~80 kb). quality is at or above the opus path; the bytes
 * cross only to the user's own server. see HearWav.
 */

/** a recording as the answering node knows it */
@Serializable
data class HearRecording(
    @SerialName("recording_mbid")
    val recordingMbid: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    @SerialName("image_url")
    val imageUrl: String? = null,
    @SerialName("album_id")
    val albumId: Int? = null,
    @SerialName("artist_id")
    val artistId: Int? = null,
    /** provider ids as the answering node carries them; values are read as text */
    @SerialName("provider_ids")
    val providerIdsRaw: Map<String, kotlinx.serialization.json.JsonElement> = emptyMap(),
) {
    val providerIds: Map<String, String>
        get() = providerIdsRaw.mapValues { (it.value as? kotlinx.serialization.json.JsonPrimitive)?.content ?: it.value.toString() }
}

/** one identification answer: its tier, where it came from, and the recording */
@Serializable
data class HearResult(
    /** "match" | "likely" | "none" (design §6.4 tiers) */
    val tier: String = "",
    /** "local" (the user's own library) | "network" (other libraries) */
    val source: String? = null,
    val recording: HearRecording? = null,
    @SerialName("in_library")
    val inLibrary: Boolean = false,
    @SerialName("track_id")
    val trackId: Int? = null,
    @SerialName("album_id")
    val albumId: Int? = null,
    @SerialName("artist_id")
    val artistId: Int? = null,
    /** how many independent libraries reported this recording */
    val witnesses: Int? = null,
    val score: Int? = null,
    val margin: Int? = null,
    /** in your Liked Songs, on your wishlist. null: the server can't do that from here yet */
    val liked: Boolean? = null,
    val wanted: Boolean? = null,
    /** where the song was when the microphone came on. null: an older server or MetaSync, or not your own copy */
    @SerialName("song_at_s")
    val songAtS: Double? = null,
    @SerialName("duration_ms")
    val durationMs: Long? = null,
    /** when that was, on this phone's clock since it was started. only while it's fresh, it's never kept */
    @Transient
    val micAt: Long = 0L,
) {
    /** where the song in the room is [now], as long as it can still be playing */
    fun placeNow(now: Long): Long? {
        val began = songAtS ?: return null
        val since = now - micAt
        if (micAt <= 0L || since !in 0..STILL_ON_MS) return null
        val at = (began * 1000).toLong() + since
        return at.takeIf { it >= 0 && it < (durationMs ?: Long.MAX_VALUE) - NEARLY_OVER_MS }
    }

    val isMatch: Boolean get() = tier.equals("match", ignoreCase = true)
    val isLikely: Boolean get() = tier.equals("likely", ignoreCase = true)

    /**
     * a real name for the song: a recording with no title or no artist is
     * not an answer anyone can act on, however strong the tier claims to
     * be. the screen treats a match without this as no match at all, and
     * never sends a request for it.
     */
    val hasRealIdentity: Boolean
        get() = recording?.title?.isNotBlank() == true && recording?.artist?.isNotBlank() == true

    /** the library ids the Open actions need: the result's own, else the recording's */
    val openAlbumId: Int? get() = albumId ?: recording?.albumId
    val openArtistId: Int? get() = artistId ?: recording?.artistId

    /** how the answer was known, in the user's words (design §8) */
    fun provenance(): String = when {
        // your own MetaSync can still know a song that has left the library since
        inLibrary -> "In your library"
        (witnesses ?: 0) > 1 -> "Matched by $witnesses libraries"
        witnesses == 1 -> "Matched by 1 library"
        source.equals("network", ignoreCase = true) -> "Matched by another library"
        else -> "Not in your library"
    }
}

/** somebody can pause it, or the next one starts */
private const val STILL_ON_MS = 12 * 60_000L
private const val NEARLY_OVER_MS = 4_000L

/** the session's state as the server reports it on the long poll */
@Serializable
data class HearSessionStatus(
    /** listening | matched | searching_wider | no_match | couldnt_hear | node_unavailable (nobody could be asked) */
    val state: String = "listening",
    val result: HearResult? = null,
    /** whether other libraries were asked too. false: only your own */
    @SerialName("network_asked") val networkAsked: Boolean = false,
) {
    /** no more answers are coming: the screen can settle */
    val isTerminal: Boolean get() = state in TERMINAL_STATES

    companion object {
        val TERMINAL_STATES = setOf("matched", "no_match", "couldnt_hear", "node_unavailable")
    }
}

@Serializable
private data class HearSessionCreated(
    @SerialName("session_id")
    val sessionId: String = "",
)

/** what became of a wish for a found song */
@Serializable
data class HearWish(
    /** added | already | owned */
    val state: String = "",
    /** ask: an admin says yes first */
    val mode: String = "download",
    val song: Song? = null,
) {
    @Serializable
    data class Song(val title: String = "", val artist: String = "", val album: String = "")

    val owned: Boolean get() = state == "owned"

    /** in words, for under the button */
    fun says(): String = when {
        owned -> "That one is in your library already."
        state == "already" -> "That one is on your wishlist already."
        mode == "ask" -> "Asked for. It comes once an admin says yes."
        song?.album.isNullOrBlank() -> "On your wishlist."
        else -> "On your wishlist, from ${song?.album}."
    }
}

@Serializable
private data class HearLiked(val liked: Boolean = false)

/** wav wrapping and level maths for the capture: pure, so tests can pin them */
object HearWav {
    const val SAMPLE_RATE = 16_000
    const val SEGMENT_SECONDS = 2.5

    /** samples in one uploaded segment */
    val SEGMENT_SAMPLES: Int = (SAMPLE_RATE * SEGMENT_SECONDS).toInt()

    /** wrap 16-bit little-endian mono pcm in a wav header the server can decode on its own */
    fun encode(pcm: ByteArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val out = ByteArrayOutputStream(44 + pcm.size)
        fun ascii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun u32(v: Int) {
            out.write(v and 0xFF); out.write((v shr 8) and 0xFF); out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF)
        }
        fun u16(v: Int) {
            out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
        }
        ascii("RIFF"); u32(36 + pcm.size); ascii("WAVE")
        ascii("fmt "); u32(16); u16(1); u16(1) // pcm, mono
        u32(sampleRate); u32(sampleRate * 2); u16(2); u16(16) // byte rate, block align, bits
        ascii("data"); u32(pcm.size)
        out.write(pcm)
        return out.toByteArray()
    }
}

/**
 * the hear session routes (/api/hear/session...), over the paired server's
 * pinned client. device-token gated like the other player apis.
 */
class HearApiClient(
    baseUrl: String,
    private val http: OkHttpClient,
) {
    private val base = baseUrl.trimEnd('/')
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    private fun seg(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** open a session on the user's own server; the answer is its id */
    suspend fun createSession(): MusicApiResult<String> =
        call(Request.Builder().url("$base/api/hear/session").post("{}".toRequestBody(JSON_TYPE)).build()) { body ->
            json.decodeFromString<HearSessionCreated>(body).sessionId
        }

    /**
     * send one segment of the capture: [wav] is a whole wav file (see
     * [HearWav.encode]), independently decodable, [seq] counts up from 0,
     * [isFinal] marks the last segment of the capture.
     */
    suspend fun uploadChunk(sessionId: String, seq: Int, isFinal: Boolean, wav: ByteArray): MusicApiResult<Unit> =
        call(
            Request.Builder()
                .url("$base/api/hear/session/${seg(sessionId)}/chunk?seq=$seq&is_final=$isFinal")
                .post(wav.toRequestBody(WAV_TYPE))
                .build(),
        ) { }

    /** [uploadChunk], tried again: one piece missing is a hole in the song. the
     *  server knows a piece it already has by its [seq] */
    suspend fun sendChunk(sessionId: String, seq: Int, isFinal: Boolean, wav: ByteArray): MusicApiResult<Unit> {
        var said = uploadChunk(sessionId, seq, isFinal, wav)
        for (wait in RETRY_MS) {
            if (said !is MusicApiResult.Error) break
            delay(wait)
            said = uploadChunk(sessionId, seq, isFinal, wav)
        }
        return said
    }

    /** where the session stands; the app long-polls this until [HearSessionStatus.isTerminal] */
    suspend fun pollSession(sessionId: String): MusicApiResult<HearSessionStatus> =
        call(Request.Builder().url("$base/api/hear/session/${seg(sessionId)}").get().build()) { body ->
            json.decodeFromString<HearSessionStatus>(body)
        }

    /** what the server needs to know which song: it looks up everything else itself */
    private fun which(song: HearResult, on: Boolean? = null) = buildJsonObject {
        put("title", song.recording?.title.orEmpty())
        put("artist", song.recording?.artist.orEmpty())
        song.recording?.album?.let { put("album", it) }
        song.recording?.recordingMbid?.let { put("recording_mbid", it) }
        if (song.inLibrary) song.trackId?.let { put("track_id", it) }
        if (on != null) put("on", on)
    }.toString().toRequestBody(JSON_TYPE)

    /** the heart under a found song. the answer is whether it's liked now */
    suspend fun like(song: HearResult, on: Boolean): MusicApiResult<Boolean> =
        call(Request.Builder().url("$base/api/hear/like").post(which(song, on)).build()) { body ->
            json.decodeFromString<HearLiked>(body).liked
        }

    /** a found song that isn't here, onto the wishlist. an error is the server's reason */
    suspend fun wish(song: HearResult): MusicApiResult<HearWish> =
        call(Request.Builder().url("$base/api/hear/wishlist").post(which(song)).build()) { body ->
            json.decodeFromString<HearWish>(body)
        }

    private suspend fun <T> call(request: Request, parse: (String) -> T): MusicApiResult<T> =
        withContext(Dispatchers.IO) {
            try {
                http.newCall(request).execute().use { r ->
                    val body = r.body?.string().orEmpty()
                    when {
                        r.isSuccessful -> MusicApiResult.Success(parse(body))
                        r.code == 401 && net.ssync.network.isRevocation(body) -> MusicApiResult.DeviceRevoked
                        r.code == 401 -> MusicApiResult.Error(NOT_SIGNED_IN)
                        r.code == 404 && refusal(body) == null -> MusicApiResult.Error(NOT_ON_SERVER)
                        else -> MusicApiResult.Error(refusal(body) ?: "Server returned HTTP ${r.code}")
                    }
                }
            } catch (e: Exception) {
                MusicApiResult.Error(e.message ?: "Unable to reach SoulSync server")
            }
        }

    private fun refusal(body: String): String? = runCatching {
        val o = json.parseToJsonElement(body) as? JsonObject ?: return null
        (o["message"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() }
            ?: (o["error"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.takeIf { it.isNotBlank() }
    }.getOrNull()

    companion object {
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()
        private val WAV_TYPE = "audio/wav".toMediaType()

        private val RETRY_MS = longArrayOf(400, 1_200)

        /** the server has no hear routes (it's older than them) */
        const val NOT_ON_SERVER = "Hear needs a newer SoulSync on the server."

        /** a plain 401: the device token was refused without a revocation */
        const val NOT_SIGNED_IN = "Not signed in to SoulSync. Pick your profile again."
    }
}
