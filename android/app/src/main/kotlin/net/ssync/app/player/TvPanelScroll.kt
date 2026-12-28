@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package net.ssync.app.player

import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/**
 * how a side panel scrolls under the remote: not at all while the button you're on is
 * around the middle. the tv's own rule pulls every button to 30 % down, so a panel that
 * fit just fine opened with its title cut off
 */
internal object TvPanelScroll : BringIntoViewSpec {
    private const val TOP = 0.4f
    private const val BOTTOM = 0.7f

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val top = containerSize * TOP
        val bottom = containerSize * BOTTOM
        return when {
            offset < top -> offset - top
            // taller than the middle: its start counts
            offset + size > bottom -> minOf(offset + size - bottom, offset - top)
            else -> 0f
        }
    }
}

@Composable
internal fun TvPanelScrolls(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalBringIntoViewSpec provides TvPanelScroll, content = content)
