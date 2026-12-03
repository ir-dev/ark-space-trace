package ark.spacetrace.app.ui

import android.provider.Settings as AndroidSettings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** True when animations should be minimal: the parent setting, else the system "remove animations". */
val LocalReducedMotion = compositionLocalOf { false }

@Composable
fun resolveReducedMotion(setting: Boolean?): Boolean {
    val context = LocalContext.current
    val system = remember {
        runCatching {
            AndroidSettings.Global.getFloat(context.contentResolver, AndroidSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    return setting ?: system
}
