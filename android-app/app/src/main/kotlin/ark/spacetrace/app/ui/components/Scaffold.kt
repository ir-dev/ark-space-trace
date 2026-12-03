package ark.spacetrace.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.ui.theme.LocalSpace

/**
 * Every screen: the space backdrop, a labelled Back button (text, not only an arrow), a heading,
 * and content kept to a readable width on tablets and in landscape.
 */
@Composable
fun ArkScreen(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    scroll: Boolean = true,
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalSpace.current
    val scrollState = rememberScrollState()
    // Once the page is scrolled, the top bar gets a soft surface and a hairline, so the content
    // slides under a clear edge instead of being cut off in mid-air.
    val scrolled by remember { derivedStateOf { scroll && scrollState.value > 0 } }
    val barColour by animateColorAsState(if (scrolled) p.background.copy(alpha = 0.92f) else Color.Transparent, label = "bar")
    val lineColour by animateColorAsState(if (scrolled) p.outline.copy(alpha = 0.7f) else Color.Transparent, label = "line")
    SpaceBackdrop(modifier) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth()
                    // The bar's surface reaches up behind the status bar; its content stays below it.
                    .drawBehind {
                        drawRect(barColour)
                        drawLine(lineColour, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                    }
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) BackButton(onBack) else Spacer(Modifier.width(4.dp))
                if (title.isBlank()) Spacer(Modifier.weight(1f)) else Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = p.text,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp).semantics { heading() },
                )
                actions()
            }
            Box(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                contentAlignment = Alignment.TopCenter,
            ) {
                val inner = Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 16.dp)
                Column(
                    if (scroll) inner.verticalScroll(scrollState).padding(top = 8.dp, bottom = 28.dp) else inner.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    content = content,
                )
            }
        }
    }
}
