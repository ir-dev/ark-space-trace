package ark.spacetrace.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import ark.spacetrace.app.ui.theme.LocalSpace
import kotlin.math.max

/** A full-size [SpaceBackground] with [content] on top of it. */
@Composable
fun SpaceBackdrop(modifier: Modifier = Modifier, contentAlignment: Alignment = Alignment.TopStart, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = contentAlignment) {
        SpaceBackground(Modifier.matchParentSize())
        content()
    }
}

/**
 * The space behind every screen: a deep gradient, two faint colour clouds and a fixed field of small
 * stars. It does not move or twinkle (no flashing, nothing to switch off), and it is drawn once for a
 * given size into its own cached layer, so scrolling or animating above it costs almost nothing.
 */
@Composable
fun SpaceBackground(modifier: Modifier = Modifier, stars: Int = 90) {
    val p = LocalSpace.current
    Spacer(
        // Offscreen: the backdrop is drawn once into its own cached layer and reused while anything
        // above it animates, instead of being painted again every frame.
        modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithCache {
            val w = size.width
            val h = size.height
            val base = Brush.verticalGradient(0f to p.skyTop, 0.55f to p.background, 1f to p.skyHorizon)
            val cloudA = Brush.radialGradient(
                listOf(p.nebulaA.copy(alpha = if (p.isNight) 0.35f else 0.42f), Color.Transparent),
                center = Offset(w * 0.95f, h * 0.12f), radius = max(w, h) * 0.55f,
            )
            val cloudB = Brush.radialGradient(
                listOf(p.nebulaB.copy(alpha = if (p.isNight) 0.3f else 0.38f), Color.Transparent),
                center = Offset(0f, h * 0.7f), radius = max(w, h) * 0.6f,
            )
            // Fixed positions: the same sky every time the screen opens.
            val rnd = java.util.Random(2026)
            val dots = List(stars) {
                Triple(
                    Offset(rnd.nextFloat() * w, rnd.nextFloat() * h),
                    (0.4f + rnd.nextFloat() * rnd.nextFloat() * 1.3f) * density,
                    (0.18f + rnd.nextFloat() * 0.5f) * if (p.isNight) 0.6f else 1f,
                )
            }
            onDrawBehind {
                drawRect(base)
                drawRect(cloudA)
                drawRect(cloudB)
                for ((o, r, a) in dots) drawCircle(p.text.copy(alpha = a), r, o)
            }
        },
    )
}
