package net.ssync.app.player

import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Headphones
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.network.HttpException
import coil.request.ImageRequest
import coil.size.Precision
import net.ssync.pairing.theme.SoulSyncColors
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

val LocalSoulSyncImageLoader = staticCompositionLocalOf<ImageLoader> {
    error("LocalSoulSyncImageLoader not provided")
}

/**
 * Host-aware Coil ImageLoader:
 * - Requests targeting the paired SoulSync server use `pinnedClient` (leaf cert pin + Bearer token).
 * - Requests targeting external public image CDNs (YouTube `i.ytimg.com`, TMDB `image.tmdb.org`,
 *   podcast RSS artwork hosts) use a clean system-CA OkHttpClient with zero Bearer token leakage.
 */
fun createPinnedImageLoader(
    context: Context,
    serverBaseUrl: String,
    pinnedClient: OkHttpClient,
    /** two of them can't share the folder: the lock screen's one cover does without */
    onDisk: Boolean = true,
): ImageLoader {
    val serverHost = serverBaseUrl.toHttpUrlOrNull()?.host?.lowercase()
    val externalClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val routingFactory = Call.Factory { request ->
        val reqHost = request.url.host.lowercase()
        if (serverHost != null && reqHost == serverHost) {
            pinnedClient.newCall(request)
        } else {
            externalClient.newCall(request)
        }
    }

    return ImageLoader.Builder(context)
        .callFactory(routingFactory)
        .memoryCache {
            MemoryCache.Builder(context)
                .maxSizeBytes(PlayerMemory.pictureBytes(context))
                .build()
        }
        .diskCache {
            if (!onDisk) null else DiskCache.Builder()
                .directory(freshImageCacheDir(context))
                .maxSizeBytes(256L * 1024L * 1024L)
                .build()
        }
        .respectCacheHeaders(false)
        .allowHardware(true)
        .allowRgb565(false)
        .crossfade(160)
        .build()
}

private const val IMAGE_CACHE_PREFIX = "soulsync_img_cache"

/**
 * the artwork cache of THIS install of the app. pictures are kept by their
 * address for as long as the cache lives (the server's cache headers are not
 * consulted), so an update that changes how artwork is asked for, or art that
 * was replaced on the server, kept showing the old pictures. every update of
 * the app starts a new cache and removes the ones before it.
 */
private fun freshImageCacheDir(context: Context): File {
    val stamp = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    }.getOrDefault(0L)
    val current = File(context.cacheDir, "${IMAGE_CACHE_PREFIX}_$stamp")
    runCatching {
        context.cacheDir.listFiles { f -> f.name.startsWith(IMAGE_CACHE_PREFIX) && f.name != current.name }
            ?.forEach { it.deleteRecursively() }
    }
    return current
}

/** what a song, a book or an episode with no cover shows (the default is a film, for video) */
internal fun audioFallbackIcon(itemType: String): ImageVector = when (itemType) {
    "audiobook", "audiobook_chapter" -> Icons.Default.Headphones
    "podcast", "podcast_episode", "episode_audio" -> Icons.Default.Podcasts
    else -> Icons.Default.MusicNote
}

/**
 * High-performance 60fps artwork renderer using `AsyncImage` (no SubcomposeLayout overhead in
 * LazyColumn/LazyRow) with `Precision.INEXACT` and explicit `maxPx` decode cap so 4K backdrops
 * never thrash TV RAM or trigger GC pauses while scrolling.
 */
@Composable
fun SoulSyncArtwork(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    fallbackUrl: String? = null,
    secondaryFallbackUrl: String? = null,
    fallbackIcon: ImageVector = Icons.Default.Movie,
    contentScale: ContentScale = ContentScale.Crop,
    maxPx: Int = 720,
    /** every candidate failed to load: a caller with something better to draw takes over */
    onAllFailed: (() -> Unit)? = null,
    /** what's there before the picture, and without one */
    behind: Color = SoulSyncColors.CardRaised,
    iconTint: Color = SoulSyncColors.TextSecondary,
    colorFilter: ColorFilter? = null,
) {
    val loader = LocalSoulSyncImageLoader.current
    val context = LocalContext.current
    val candidates = remember(url, fallbackUrl, secondaryFallbackUrl) {
        listOfNotNull(url, fallbackUrl, secondaryFallbackUrl)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }
    if (candidates.isEmpty()) {
        Box(
            modifier = modifier.background(behind),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = fallbackIcon,
                contentDescription = contentDescription,
                tint = iconTint,
            )
        }
    } else {
        var attemptIdx by remember(candidates) { mutableStateOf(0) }
        var round by remember(candidates) { mutableStateOf(0) }
        var worthAnother by remember(candidates) { mutableStateOf(false) }
        val activeUrl = candidates.getOrNull(attemptIdx)
        Box(
            modifier = modifier.background(behind),
            contentAlignment = Alignment.Center,
        ) {
            if (activeUrl == null) {
                if (onAllFailed != null) LaunchedEffect(candidates) { onAllFailed() }
                // a busy or restarting server: asked again a little later. one
                // slow moment used to leave the card blank until the page was reopened
                if (worthAnother && round < ARTWORK_RETRY_MS.size) {
                    LaunchedEffect(candidates, round) {
                        delay(ARTWORK_RETRY_MS[round])
                        worthAnother = false
                        round += 1
                        attemptIdx = 0
                    }
                }
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = contentDescription,
                    tint = iconTint,
                )
            } else {
                // decoded at the size it's drawn (coil reads the box's constraints when
                // no size is given), not a fixed 720: a 264px poster at 720 made the
                // shield's gpu sample ~7x the pixels it showed, every scroll frame.
                // (maxPx stays in the signature for callers; every caller sizes its box)
                val request = remember(context, activeUrl, maxPx) {
                    ImageRequest.Builder(context)
                        .data(activeUrl)
                        .precision(Precision.INEXACT)
                        .crossfade(160)
                        .build()
                }
                AsyncImage(
                    model = request,
                    imageLoader = loader,
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    colorFilter = colorFilter,
                    onError = {
                        if (artworkWorthAnother(it.result.throwable)) worthAnother = true
                        attemptIdx += 1
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

private val ARTWORK_RETRY_MS = longArrayOf(3_000, 10_000, 30_000)

/** a picture that failed for now (no answer, too slow, the server busy), not one that isn't there */
internal fun artworkWorthAnother(e: Throwable): Boolean = when (e) {
    is HttpException -> e.response.code >= 500 || e.response.code == 429 || e.response.code == 408
    is IOException -> true
    else -> false
}

/**
 * a picture the wrong shape for its frame (a poster on a wide card, #2819):
 * whole, over a dimmed blur of itself, never stretched or cut. the blur is
 * android 12+; older boxes (the shield) get the dimmed crop behind
 */
@Composable
fun WholeArtwork(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    fallbackIcon: ImageVector = Icons.Default.Movie,
    maxPx: Int = 720,
) {
    Box(modifier) {
        SoulSyncArtwork(
            url = url,
            contentDescription = null,
            fallbackIcon = fallbackIcon,
            maxPx = maxPx,
            modifier = Modifier.fillMaxSize().blur(18.dp),
        )
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
        SoulSyncArtwork(
            url = url,
            contentDescription = contentDescription,
            fallbackIcon = fallbackIcon,
            contentScale = ContentScale.Fit,
            maxPx = maxPx,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** a wide card's picture, as the server picked it (#2819) */
data class WideArt(val url: String, val whole: Boolean)

/**
 * the landscape picture, else the poster shown whole; null when the server
 * sent neither (an older one): the caller keeps its own pick
 */
fun wideArtOf(resolve: (String?) -> String?, landscape: String?, poster: String?): WideArt? =
    resolve(landscape)?.let { WideArt(it, whole = false) }
        ?: resolve(poster)?.let { WideArt(it, whole = true) }
