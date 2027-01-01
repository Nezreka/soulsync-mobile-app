package net.ssync.player

/**
 * Exact SoulSync `/player` artwork URL builder (ported from `webui/src/routes/player/-lib/images.ts`),
 * with guaranteed per-item fallback resolvers so no card ever drops its cover image.
 */
class PlayerArtwork(baseUrl: String) {
    private val base = baseUrl.trimEnd('/')

    companion object {
        /**
         * a TV draws posters and stills larger than a phone does, and it was
         * asking for the phone's sizes. set once at start on a TV; the image
         * loader still scales each picture down to the size it is shown at.
         * (album covers in rows stay thumbnails on every screen: a row of
         * full-size covers costs more to fetch and decode than it shows. the
         * big ones ask for [full].)
         */
        @Volatile
        var largeScreen: Boolean = false

        /**
         * the full-size picture behind a library thumbnail address: for the one
         * cover that is drawn large (an album's page, now playing). the 256 px
         * thumbnail drawn at half a TV screen is what looked pixelated.
         */
        fun full(url: String?): String? = url
            ?.replace("?size=thumb&", "?")
            ?.replace("?size=thumb", "")
            ?.replace("&size=thumb", "")

        private const val STORE_COVER = 1000
        private val APPLE_SIZE = Regex("/(\\d+)x(\\d+)([a-z]*\\.[a-z]+)$")
        private val BEATPORT_SIZE = Regex("/image_size/(\\d+)x(\\d+)/")

        /**
         * an imported playlist can carry the store's original cover: 3000 px,
         * megabytes for one row. the shops that keep smaller copies say the
         * size in the address.
         */
        internal fun storeCover(url: String): String = when {
            url.contains("mzstatic.com/") -> url.replace(APPLE_SIZE) { m ->
                if (m.groupValues[1].toLong() <= STORE_COVER) m.value
                else "/${STORE_COVER}x$STORE_COVER${m.groupValues[3]}"
            }
            url.contains("beatport.com/") -> url.replace(BEATPORT_SIZE) { m ->
                if (m.groupValues[1].toLong() <= STORE_COVER) m.value
                else "/image_size/${STORE_COVER}x$STORE_COVER/"
            }
            url.contains("coverartarchive.org/") && (url.endsWith("/front") || url.endsWith("/back")) -> "$url-1200"
            else -> url
        }
    }

    /** the width to ask for: half as much again on a TV */
    private fun w(width: Int): Int = if (largeScreen) width * 3 / 2 else width

    fun moviePoster(id: Int, width: Int = 342): String =
        "$base/api/video/poster/movie/$id?w=${w(width)}"

    fun showPoster(id: Int, width: Int = 342): String =
        "$base/api/video/poster/show/$id?w=${w(width)}"

    fun seasonPoster(id: Int, width: Int = 342): String =
        "$base/api/video/poster/season/$id?w=${w(width)}"

    fun episodeStill(id: Int, width: Int = 500): String =
        "$base/api/video/poster/episode/$id?w=${w(width)}"

    fun movieBackdrop(id: Int, width: Int = 780): String =
        "$base/api/video/backdrop/movie/$id?w=${w(width)}"

    fun showBackdrop(id: Int, width: Int = 780): String =
        "$base/api/video/backdrop/show/$id?w=${w(width)}"

    fun albumArtwork(albumId: Int?): String? =
        albumId?.let { "$base/api/library/v2/artwork/album/$it?size=thumb" }

    fun audiobookCover(asin: String): String =
        "$base/api/audiobooks/library/$asin/cover"

    fun profileAvatar(profileId: String): String =
        "$base/api/profiles/$profileId/avatar"

    /**
     * Guaranteed fallback artwork resolver by item type and ID when metadata
     * omits an explicit `backdrop` or `artwork` path.
     */
    fun forItem(
        itemType: String,
        itemId: String,
        preferBackdrop: Boolean = false,
        parentId: String? = null,
    ): String? {
        val intId = itemId.toIntOrNull()
        return when (itemType) {
            "movie" -> intId?.let { if (preferBackdrop) movieBackdrop(it) else moviePoster(it) }
            "show" -> intId?.let { if (preferBackdrop) showBackdrop(it) else showPoster(it) }
            "episode" -> intId?.let { episodeStill(it) }
                ?: parentId?.toIntOrNull()?.let { if (preferBackdrop) showBackdrop(it) else showPoster(it) }
            "audiobook" -> audiobookCover(itemId)
            "track" -> parentId?.toIntOrNull()?.let { albumArtwork(it) }
            "youtube" -> "https://i.ytimg.com/vi/$itemId/mqdefault.jpg"
            "home" -> "$base/api/player/home/thumb/${java.net.URLEncoder.encode(itemId, "UTF-8")}"
            else -> null
        }
    }

    /** a picture from anywhere, asked for by the server and kept in its picture cache */
    private fun throughServer(url: String): String =
        "$base/api/image-proxy?url=${java.net.URLEncoder.encode(url, "UTF-8")}"

    /**
     * a plain http picture's way through the server. the app itself only speaks
     * https, so every one of them stayed blank: a tuner's or an iptv playlist's
     * channel logos mostly (app #68), a media server's own covers too. and one
     * that lives in your home network is there when you're out.
     */
    private fun overTheServer(url: String): String? {
        if (!url.startsWith("http://") || url.startsWith("$base/") || url.startsWith("http://127.0.0.1")) return null
        // soulsync's own picture, saved with the address it had that day
        val path = url.removePrefix("http://").substringAfter('/', "")
        if (path.startsWith("api/video/") || path.startsWith("api/library/") || path.startsWith("api/player/")) return "$base/$path"
        return throughServer(url)
    }

    /** a station's logo: where it is, then the way through the server, which may reach what this device can't */
    fun logo(url: String?): List<String> {
        val own = resolve(url) ?: return emptyList()
        return if (own.startsWith("$base/") || !own.startsWith("https://")) listOf(own) else listOf(own, throughServer(own))
    }

    fun resolve(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val trimmed = url.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            // YouTube A/B test thumbnails (hq720_custom_*?sqp=...) expire with 404;
            // normalize to the permanent hqdefault.jpg for the video ID.
            if (trimmed.contains("i.ytimg.com/vi/") && (trimmed.contains("_custom_") || trimmed.contains("?sqp="))) {
                val vid = trimmed.substringAfter("i.ytimg.com/vi/").substringBefore("/")
                if (vid.isNotBlank()) return "https://i.ytimg.com/vi/$vid/hqdefault.jpg"
            }
            if (trimmed.contains("yt3.googleusercontent.com/") && trimmed.endsWith("=s0")) {
                return trimmed.dropLast(3) + "=s512"
            }
            return overTheServer(trimmed) ?: storeCover(trimmed)
        }
        if (trimmed.startsWith("file://") || trimmed.startsWith("content://")) return trimmed
        if (trimmed.startsWith("//")) return "https:$trimmed"
        val normalized = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
        // TMDB bare image paths (e.g. "/abc123.jpg") from cast or similar titles
        if (!normalized.startsWith("/api/") && !normalized.startsWith("/static/") &&
            (normalized.endsWith(".jpg", ignoreCase = true) ||
                normalized.endsWith(".png", ignoreCase = true) ||
                normalized.endsWith(".webp", ignoreCase = true))
        ) {
            return "https://image.tmdb.org/t/p/${if (largeScreen) "w500" else "w342"}$normalized"
        }
        return if (normalized.startsWith("/api/library/v2/artwork/") && !normalized.contains("size=")) {
            val join = if (normalized.contains("?")) "&" else "?"
            "$base$normalized${join}size=thumb"
        } else {
            "$base$normalized"
        }
    }
}
