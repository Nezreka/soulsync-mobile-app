package net.ssync.app.player

import android.graphics.Color
import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/**
 * a dialog on the whole screen, under the bars and the camera hole too.
 *
 * compose measures its own without the bars before android 15, whatever it's
 * told: the page ended above the clock with a black strip. asked for the
 * platform's width it leaves the size to the window, and that one is ours
 */
@Composable
internal fun FullScreenDialog(onDismiss: () -> Unit, keepOn: Boolean = false, content: @Composable () -> Unit) =
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = true, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view, keepOn) {
            (view.parent as? DialogWindowProvider)?.window?.wholeScreen()
            view.keepScreenOn = keepOn
            onDispose { view.keepScreenOn = false }
        }
        content()
    }

/** a sheet's window goes by the phone's own light or dark mode. our pages are dark, so are our sheets: light letters on the bars */
@Composable
internal fun LightBars() {
    val view = LocalView.current
    DisposableEffect(view) {
        (view.parent as? DialogWindowProvider)?.window?.lightBars()
        onDispose { }
    }
}

private fun Window.lightBars() = WindowCompat.getInsetsController(this, decorView).run {
    isAppearanceLightStatusBars = false
    isAppearanceLightNavigationBars = false
}

@Suppress("DEPRECATION")
private fun Window.wholeScreen() {
    // a dialog's window keeps clear of the bars by itself, and the page behind
    // showed in the gap. these are what a normal screen's window has
    clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    addFlags(
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
    )
    if (Build.VERSION.SDK_INT >= 30) attributes = attributes.apply { fitInsetsTypes = 0; fitInsetsSides = 0 }
    setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
    statusBarColor = Color.TRANSPARENT
    navigationBarColor = Color.TRANSPARENT
    if (Build.VERSION.SDK_INT >= 29) isNavigationBarContrastEnforced = false
    if (Build.VERSION.SDK_INT >= 28) {
        attributes = attributes.apply {
            layoutInDisplayCutoutMode =
                if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
    lightBars()
}
