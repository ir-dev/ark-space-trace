package ark.spacetrace.app.feature

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.components.Pip
import ark.spacetrace.app.ui.components.InfoCard
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.app.ui.components.SecondaryButton

/** TEMPORARY stand-in while a screen is being written. Must not exist in a release (checked in docs/progress.md). */
@Composable
fun PendingScreen(title: String, onBack: () -> Unit) {
    ArkScreen(title = title, onBack = onBack) {
        Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) {
            Pip(Modifier.size(180.dp), "think", "Pip the explorer, thinking")
        }
        InfoCard("Not ready yet", "This part is being built. Come back soon!", accent = LocalSpace.current.accent, icon = ArkIcons.sparkle) {
            SecondaryButton("Go back", Modifier.fillMaxWidth().padding(top = 6.dp), onClick = onBack)
        }
    }
}
