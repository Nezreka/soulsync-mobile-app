package net.ssync.app.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** where the tv player's focus has to go now, if anywhere */
internal enum class HudFocusMove { NONE, CONTROLS, ROOT }

/**
 * the tv player's focus, decided from where it is. the remote's keys only
 * reach the player's own key handler while the focus is on the player or
 * inside it: with the controls up and the focus on a node that left (the
 * mini player after expand, the page under a new video, a button that went
 * away), every arrow went nowhere until Back hid the controls (Dec 16)
 */
internal object HudFocusRules {
    fun decide(
        isTv: Boolean,
        hudVisible: Boolean,
        /** the focus is on the player or anything in it */
        rootHasFocus: Boolean,
        /** the focus is on the player itself (the picture), nothing in it */
        rootSelfFocused: Boolean,
        /** the focus is on one of the controls */
        hudHasFocus: Boolean,
        /** a sheet, panel, tray, dialog or prompt has the remote, or the player is leaving */
        layerOpen: Boolean,
    ): HudFocusMove = when {
        !isTv || layerOpen -> HudFocusMove.NONE
        // the controls are up with nothing of theirs selected: play/pause.
        // focus on a pop-up over the picture (skip, up next, the stars) stays
        hudVisible -> if (!hudHasFocus && (rootSelfFocused || !rootHasFocus)) HudFocusMove.CONTROLS else HudFocusMove.NONE
        // hidden controls never hold the focus, and the player never lets it go
        hudHasFocus || !rootHasFocus -> HudFocusMove.ROOT
        else -> HudFocusMove.NONE
    }
}

/**
 * puts the focus where [move] says, once the target is attached: a frame
 * first (a requester asked before its node is placed throws or doesn't
 * hold), then a few more tries. [move] reads the player's state, so the
 * player doesn't recompose on every focus change; it changes as soon as the
 * focus lands, which ends the tries
 */
@Composable
internal fun TvHudFocusKeeper(move: () -> HudFocusMove, controls: FocusRequester, timeline: FocusRequester, root: FocusRequester) {
    val latest = rememberUpdatedState(move)
    LaunchedEffect(controls, timeline, root) {
        snapshotFlow { latest.value() }.collectLatest { m ->
            if (m == HudFocusMove.NONE) return@collectLatest
            repeat(8) {
                withFrameNanos { }
                if (m == HudFocusMove.ROOT) {
                    tryFocus(root)
                } else if (!tryFocus(controls) && !tryFocus(timeline)) {
                    tryFocus(root)
                }
                delay(60L)
            }
        }
    }
}

private fun tryFocus(target: FocusRequester): Boolean = runCatching { target.requestFocus() }.isSuccess

/** whether the focus is on anything under this (the controls): [onChange] */
internal fun Modifier.hudFocusWatch(onChange: (Boolean) -> Unit): Modifier = onFocusChanged { onChange(it.hasFocus) }

/** the controls left with the focus on them: nothing reports that, so this does */
@Composable
internal fun HudGone(onGone: () -> Unit) {
    val latest = rememberUpdatedState(onGone)
    DisposableEffect(Unit) { onDispose { latest.value() } }
}
