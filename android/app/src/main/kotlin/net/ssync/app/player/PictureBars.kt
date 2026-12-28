package net.ssync.app.player

import androidx.compose.ui.Alignment

/** youtube's still of a wide video is 4:3, with a black bar above and below */
internal fun hasBars(url: String?): Boolean =
    url != null && "ytimg.com/" in url && url.substringBefore('?').substringAfterLast('/') in setOf("hqdefault.jpg", "sddefault.jpg", "default.jpg", "0.jpg")

/** where a picture behind a tv page sits: faces are near the top, a youtube still has its bar there */
internal fun bigPictureAt(url: String?): Alignment = if (hasBars(url)) Alignment.Center else Alignment.TopCenter
