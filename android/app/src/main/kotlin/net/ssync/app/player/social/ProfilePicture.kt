package net.ssync.app.player.social

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Build
import android.util.Base64
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Scale
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** what a page's picture may weigh. metasync takes no more (soulsync webui social/-social-avatar.ts) */
internal const val PICTURE_BYTES = 24 * 1024

private val SIZES = listOf(512, 384, 256, 192, 128, 96, 64, 48)
private val QUALITIES = listOf(85, 70, 55, 40)

/** a photo as a page's picture: its middle, square and small. null: it can't be read */
internal suspend fun pagePicture(context: Context, photo: Uri): String? = withContext(Dispatchers.Default) {
    runCatching {
        // coil turns it the way it was taken. nothing of it stays in the app's picture cache
        val ask = ImageRequest.Builder(context).data(photo).size(1024).scale(Scale.FILL).allowHardware(false)
            .memoryCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.DISABLED).build()
        (context.imageLoader.execute(ask).drawable as? BitmapDrawable)?.bitmap?.let(::smallSquare)
    }.getOrNull()
}

/** the biggest one that fits */
internal fun smallSquare(whole: Bitmap): String? {
    val side = minOf(whole.width, whole.height)
    if (side == 0) return null
    val middle = Bitmap.createBitmap(whole, (whole.width - side) / 2, (whole.height - side) / 2, side, side)
    // a small photo isn't blown up
    for (size in SIZES.filter { it <= side }.ifEmpty { listOf(SIZES.last()) }) {
        val small = Bitmap.createScaledBitmap(middle, size, size, true)
        for (quality in QUALITIES) {
            val out = ByteArrayOutputStream()
            if (!small.compress(webp(), quality, out)) return null
            if (out.size() <= PICTURE_BYTES) return "data:image/webp;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    }
    return null
}

@Suppress("DEPRECATION") // its new name is only there from android 11
private fun webp(): Bitmap.CompressFormat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
