package net.ssync.app.player

import androidx.compose.runtime.Composable

/**
 * a stretch of a big page, compiled as a function of its own.
 *
 * Android never compiles a function over 10,000 dex instructions, and says
 * nothing: it runs in the interpreter, many times slower, on every pass. Home,
 * the guide and the video player had all grown past it (Dec 21: 330 ms to come
 * back to Home). Row, Column and Box are inlined into the page they're in, so a
 * page's size is everything drawn in it; what's inside a Part isn't.
 *
 * it draws nothing itself and still sees the page's own state and scopes
 * (weight, align). scripts/check_dex_method_sizes.py holds every page to it.
 */
@Composable
internal fun Part(content: @Composable () -> Unit) {
    content()
}
