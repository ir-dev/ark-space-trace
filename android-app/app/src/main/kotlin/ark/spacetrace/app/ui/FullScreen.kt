package ark.spacetrace.app.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Gives the picture the whole screen while this is on screen: the status bar and the navigation
 * bar slide away, and come back for a moment when someone swipes in from an edge. They return for
 * good when the screen is left. Used by the two "window" screens (the sky, and Earth in 3D); every
 * other screen keeps the bars.
 *
 * The screen's own Back button stays, so nobody depends on the hidden navigation bar.
 */
@Composable
fun FullScreenView() {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(window, view) {
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}
