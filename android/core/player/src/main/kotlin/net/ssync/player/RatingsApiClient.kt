package net.ssync.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * the ratings and reviews routes (api/player_reviews.py), over the paired
 * server's pinned client. a refusal comes back in the server's own words
 * ("Reviews on this profile are stars only.").
 */
class RatingsApiClient(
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

    private fun path(kind: String, id: String) = "${seg(kind)}/${seg(id)}"

    /** your rating, the server's score and what you may do */
    suspend fun fetchRating(kind: String, id: String): MusicApiResult<TitleRating> =
        call(Request.Builder().url("$base/api/player/ratings/${path(kind, id)}").get().build()) {
            json.decodeFromString<TitleRating>(it)
        }

    /** set or change your rating; null (or 0) clears it */
    suspend fun setRating(kind: String, id: String, stars: Double?, meta: RateMeta? = null): MusicApiResult<RatingSaved> {
        val body = buildJsonObject {
            put("rating", JsonPrimitive(stars ?: 0.0))
            meta?.let { put("meta", metaJson(it)) }
        }
        return call(Request.Builder().url("$base/api/player/ratings/${path(kind, id)}").put(body.toBody()).build()) {
            json.decodeFromString<RatingSaved>(it)
        }
    }

    suspend fun clearRating(kind: String, id: String): MusicApiResult<RatingSaved> =
        call(Request.Builder().url("$base/api/player/ratings/${path(kind, id)}").delete().build()) {
            json.decodeFromString<RatingSaved>(it)
        }

    /** your stars and the server's averages for many titles of one kind */
    suspend fun lookup(kind: String, ids: List<String>): MusicApiResult<RatingsLookup> {
        val body = buildJsonObject {
            put("item_type", JsonPrimitive(kind))
            put("item_ids", JsonArray(ids.map { JsonPrimitive(it) }))
        }
        return call(Request.Builder().url("$base/api/player/ratings/lookup").post(body.toBody()).build()) {
            json.decodeFromString<RatingsLookup>(it)
        }
    }

    /** everything you rated: [kind] narrows it, [sort] is recent, rating or lowest */
    suspend fun fetchMine(kind: String? = null, sort: String = "recent", limit: Int = 500, offset: Int = 0): MusicApiResult<MyRatingsPage> {
        val q = buildString {
            append("?sort=").append(seg(sort)).append("&limit=").append(limit).append("&offset=").append(offset)
            if (!kind.isNullOrBlank()) append("&kind=").append(seg(kind))
        }
        return call(Request.Builder().url("$base/api/player/ratings$q").get().build()) {
            json.decodeFromString<MyRatingsPage>(it)
        }
    }

    /**
     * something just finished: should we ask "rate it?". any failure is a no.
     * [atEnd]: the player's own end asks (the credits or the end of a movie or
     * an episode), before the server has it saved as finished
     */
    suspend fun prompt(kind: String, id: String, meta: RateMeta? = null, atEnd: Boolean = false): RatePromptAnswer {
        val body = buildJsonObject {
            put("item_type", JsonPrimitive(kind))
            put("item_id", JsonPrimitive(id))
            meta?.let { put("meta", metaJson(it)) }
            if (atEnd) put("at_end", JsonPrimitive(true))
        }
        val got = call(Request.Builder().url("$base/api/player/ratings/prompt").post(body.toBody()).build()) {
            json.decodeFromString<RatePromptAnswer>(it)
        }
        return (got as? MusicApiResult.Success)?.data?.takeIf { it.ask && it.itemType.isNotBlank() && it.itemId.isNotBlank() }
            ?: RatePromptAnswer(ask = false)
    }

    /** a title's reviews you may read; sort is newest, helpful or friends */
    suspend fun fetchReviews(kind: String, id: String, sort: String = "newest"): MusicApiResult<ReviewsPage> =
        call(Request.Builder().url("$base/api/player/reviews/${path(kind, id)}?sort=${seg(sort)}").get().build()) {
            json.decodeFromString<ReviewsPage>(it)
        }

    /** write your review or change it: only what's sent changes */
    suspend fun saveReview(
        kind: String,
        id: String,
        rating: Double? = null,
        body: String? = null,
        spoiler: Boolean? = null,
        shared: Boolean? = null,
        meta: RateMeta? = null,
    ): MusicApiResult<ReviewSaved> {
        val payload = buildJsonObject {
            rating?.let { put("rating", JsonPrimitive(it)) }
            body?.let { put("body", JsonPrimitive(it)) }
            spoiler?.let { put("spoiler", JsonPrimitive(it)) }
            shared?.let { put("shared", JsonPrimitive(it)) }
            meta?.let { put("meta", metaJson(it)) }
        }
        return call(Request.Builder().url("$base/api/player/reviews/${path(kind, id)}").put(payload.toBody()).build()) {
            json.decodeFromString<ReviewSaved>(it)
        }
    }

    suspend fun fetchReview(reviewId: Int): MusicApiResult<Review> =
        call(Request.Builder().url("$base/api/player/review/$reviewId").get().build()) {
            json.decodeFromString<ReviewEnvelope>(it).review ?: throw IllegalStateException("Nothing here.")
        }

    /** your own, or (an admin) anyone's shared one. the rating stays */
    suspend fun deleteReview(reviewId: Int): MusicApiResult<Unit> =
        call(Request.Builder().url("$base/api/player/review/$reviewId").delete().build()) { }

    /** found it helpful, or take that back */
    suspend fun toggleHelpful(reviewId: Int): MusicApiResult<HelpfulState> =
        call(Request.Builder().url("$base/api/player/review/$reviewId/helpful").post(JsonObject(emptyMap()).toBody()).build()) {
            json.decodeFromString<HelpfulState>(it)
        }

    /** add or take back a reaction (the comments' set) */
    suspend fun react(reviewId: Int, emoji: String): MusicApiResult<ReactionState> {
        val body = buildJsonObject { put("emoji", JsonPrimitive(emoji)) }
        return call(Request.Builder().url("$base/api/player/review/$reviewId/react").post(body.toBody()).build()) {
            json.decodeFromString<ReactionState>(it)
        }
    }

    suspend fun reply(reviewId: Int, text: String): MusicApiResult<ReviewReply?> {
        val body = buildJsonObject { put("body", JsonPrimitive(text)) }
        return call(Request.Builder().url("$base/api/player/review/$reviewId/replies").post(body.toBody()).build()) {
            json.decodeFromString<ReplyEnvelope>(it).reply
        }
    }

    /** Home's row: other people's newest shared reviews (a spoiler's body comes empty) */
    suspend fun fetchRecent(limit: Int = 20): MusicApiResult<List<RecentReview>> =
        call(Request.Builder().url("$base/api/player/reviews/recent?limit=$limit").get().build()) {
            json.decodeFromString<RecentReviewsEnvelope>(it).reviews
        }

    private fun metaJson(m: RateMeta): JsonObject = buildJsonObject {
        m.title?.takeIf { it.isNotBlank() }?.let { put("title", JsonPrimitive(it)) }
        m.subtitle?.takeIf { it.isNotBlank() }?.let { put("subtitle", JsonPrimitive(it)) }
        m.artwork?.takeIf { it.isNotBlank() }?.let { put("artwork", JsonPrimitive(it)) }
        m.href?.takeIf { it.isNotBlank() }?.let { put("href", JsonPrimitive(it)) }
        m.parentId?.takeIf { it.isNotBlank() }?.let { put("parent_id", JsonPrimitive(it)) }
    }

    private fun JsonObject.toBody() = toString().toRequestBody(JSON_TYPE)

    private suspend fun <T> call(request: Request, parse: (String) -> T): MusicApiResult<T> =
        withContext(Dispatchers.IO) {
            try {
                http.newCall(request).execute().use { r ->
                    val body = r.body?.string().orEmpty()
                    when {
                        r.isSuccessful -> MusicApiResult.Success(parse(body))
                        r.code == 401 && net.ssync.network.isRevocation(body) -> MusicApiResult.DeviceRevoked
                        r.code == 401 -> MusicApiResult.Error("Not signed in to SoulSync. Pick your profile again.")
                        // a 404 that isn't the server's own json "Nothing here": the route itself is missing,
                        // a server older than ratings. said once, so the app hides ratings instead of dead stars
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
    }.getOrNull()

    companion object {
        private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

        /** the server has no ratings routes (it's older than them) */
        const val NOT_ON_SERVER = "Ratings need a newer SoulSync on the server."
    }
}
