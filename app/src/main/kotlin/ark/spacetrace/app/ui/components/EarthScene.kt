package ark.spacetrace.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ark.spacetrace.app.ui.LocalReducedMotion
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.app.ui.theme.SpacePalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A small decorative Earth that turns slowly, with three orbits and helpers moving around it, shown
 * at once on the first screens (bundled, drawn in code). Not to scale and not real positions: it is
 * labelled as a picture for screen readers. Still when reduced motion is on; dimmer at night.
 */
@Composable
fun EarthScene(modifier: Modifier, stars: Boolean = true) {
    val p = LocalSpace.current
    val reduced = LocalReducedMotion.current
    val t by if (reduced) {
        remember { mutableFloatStateOf(0.15f) }
    } else {
        rememberInfiniteTransition(label = "orbits").animateFloat(0f, 1f, infiniteRepeatable(tween(48_000, easing = LinearEasing), RepeatMode.Restart), label = "t")
    }
    Canvas(
        modifier
            .graphicsLayer { alpha = if (p.isNight) 0.75f else 1f }
            .semantics { contentDescription = "Picture of Earth with satellites going around it. Not to scale." },
    ) { drawEarthScene(t, p, stars) }
}

private data class Ring(val k: Float, val laps: Int, val tiltDeg: Float, val phase: Float)

private val Rings = listOf(Ring(1.42f, 6, -18f, 0.1f), Ring(1.95f, 3, 26f, 0.55f), Ring(2.6f, 1, -4f, 0.3f))
private const val Flat = 0.36f

/** Draws the scene filling the canvas. [t] runs 0..1 (one turn of Earth); a fixed t is a still picture. */
fun DrawScope.drawEarthScene(t: Float, p: SpacePalette, stars: Boolean = true, satellites: Boolean = true) {
    val c = center
    val r = min(size.width / 5.6f, size.height / 2.5f)
    val ringColours = listOf(p.accent2, p.accent4, p.accent)

    if (stars) {
        val rnd = java.util.Random(7)
        repeat(46) {
            drawCircle(
                p.text.copy(alpha = 0.2f + rnd.nextFloat() * 0.5f),
                (0.5f + rnd.nextFloat() * rnd.nextFloat() * 1.4f) * density,
                Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height),
            )
        }
    }

    fun ringPos(ring: Ring): Float = ((t * ring.laps + ring.phase) * 2 * PI).toFloat()

    // Back halves of the orbits and the helpers on them: Earth covers them.
    for ((i, ring) in Rings.withIndex()) {
        val a = r * ring.k
        val b = a * Flat
        rotate(ring.tiltDeg, c) {
            drawArc(ringColours[i].copy(alpha = 0.35f), 180f, 180f, false, Offset(c.x - a, c.y - b), Size(2 * a, 2 * b), style = Stroke(1.6f * density))
            val ang = ringPos(ring)
            if (satellites && sin(ang) < 0) drawHelper(Offset(c.x + a * cos(ang), c.y + b * sin(ang)), r * 0.085f, ringColours[i])
        }
    }

    drawGlobe(c, r, t * 2 * PI.toFloat(), p.isNight)

    // Front halves.
    for ((i, ring) in Rings.withIndex()) {
        val a = r * ring.k
        val b = a * Flat
        rotate(ring.tiltDeg, c) {
            drawArc(ringColours[i].copy(alpha = 0.7f), 0f, 180f, false, Offset(c.x - a, c.y - b), Size(2 * a, 2 * b), style = Stroke(2f * density))
            val ang = ringPos(ring)
            if (satellites && sin(ang) >= 0) drawHelper(Offset(c.x + a * cos(ang), c.y + b * sin(ang)), r * 0.1f, ringColours[i])
        }
    }
}

/** A tiny satellite: a body with two solar wings. */
private fun DrawScope.drawHelper(at: Offset, s: Float, colour: Color) {
    drawRoundRect(colour, Offset(at.x - s * 2.1f, at.y - s * 0.45f), Size(s * 1.4f, s * 0.9f), CornerRadius(s * 0.15f))
    drawRoundRect(colour, Offset(at.x + s * 0.7f, at.y - s * 0.45f), Size(s * 1.4f, s * 0.9f), CornerRadius(s * 0.15f))
    drawLine(colour, Offset(at.x - s, at.y), Offset(at.x + s, at.y), strokeWidth = s * 0.3f)
    drawRoundRect(Color.White, Offset(at.x - s * 0.55f, at.y - s * 0.6f), Size(s * 1.1f, s * 1.2f), CornerRadius(s * 0.3f))
    drawRoundRect(colour, Offset(at.x - s * 0.55f, at.y - s * 0.6f), Size(s * 1.1f, s * 1.2f), CornerRadius(s * 0.3f), style = Stroke(s * 0.22f))
}

// --------------------------------------------------------------------------------- the globe

private const val Tilt = 23f * (PI.toFloat() / 180f)
private val CosT = cos(Tilt)
private val SinT = sin(Tilt)

/** Rough, friendly continent outlines as (longitude, latitude) pairs: recognisable, not a map. */
private val Land: List<Pair<Color, FloatArray>> = listOf(
    Color(0xFF8BD17C) to floatArrayOf( // Africa
        -17f, 21f, -16f, 12f, -8f, 5f, 5f, 5f, 9f, 4f, 12f, -5f, 14f, -17f, 18f, -34f, 26f, -34f, 33f, -26f,
        40f, -15f, 40f, -4f, 51f, 11f, 43f, 12f, 37f, 18f, 33f, 30f, 20f, 32f, 10f, 37f, -6f, 36f, -10f, 30f,
    ),
    Color(0xFF6CCB7E) to floatArrayOf( // Europe
        -9f, 37f, -9f, 43f, -2f, 44f, -5f, 48f, 0f, 50f, 5f, 54f, 8f, 57f, 12f, 56f, 10f, 59f, 5f, 62f,
        15f, 69f, 25f, 71f, 30f, 70f, 40f, 66f, 45f, 55f, 40f, 46f, 30f, 45f, 28f, 41f, 24f, 38f, 20f, 40f,
        16f, 38f, 12f, 44f, 8f, 44f, 3f, 43f,
    ),
    Color(0xFF6CCB7E) to floatArrayOf( // Asia
        40f, 46f, 45f, 55f, 40f, 66f, 60f, 70f, 80f, 73f, 100f, 77f, 120f, 73f, 140f, 72f, 160f, 70f, 180f, 66f,
        170f, 60f, 160f, 58f, 155f, 50f, 140f, 52f, 135f, 43f, 128f, 35f, 122f, 30f, 120f, 23f, 110f, 20f,
        108f, 12f, 104f, 2f, 100f, 8f, 98f, 16f, 92f, 22f, 88f, 22f, 80f, 15f, 77f, 8f, 73f, 20f, 66f, 25f,
        57f, 25f, 55f, 17f, 44f, 12f, 35f, 28f, 36f, 36f,
    ),
    Color(0xFF6CCB7E) to floatArrayOf( // North America
        -165f, 65f, -160f, 58f, -140f, 60f, -130f, 55f, -124f, 48f, -124f, 40f, -117f, 32f, -110f, 23f,
        -105f, 20f, -97f, 16f, -88f, 15f, -83f, 9f, -78f, 8f, -87f, 21f, -90f, 29f, -82f, 29f, -80f, 25f,
        -81f, 31f, -76f, 35f, -74f, 40f, -70f, 42f, -66f, 45f, -60f, 47f, -55f, 52f, -60f, 56f, -65f, 60f,
        -78f, 62f, -80f, 55f, -92f, 57f, -95f, 62f, -90f, 68f, -110f, 68f, -128f, 70f, -141f, 70f, -157f, 71f, -166f, 68f,
    ),
    Color(0xFFE6F2F4) to floatArrayOf( // Greenland (ice)
        -55f, 60f, -45f, 60f, -35f, 66f, -20f, 70f, -20f, 78f, -35f, 83f, -60f, 82f, -70f, 77f, -55f, 70f,
    ),
    Color(0xFF6CCB7E) to floatArrayOf( // South America
        -80f, 8f, -75f, 11f, -62f, 10f, -52f, 5f, -50f, 0f, -35f, -5f, -35f, -9f, -40f, -22f, -48f, -28f,
        -58f, -38f, -65f, -41f, -68f, -52f, -74f, -52f, -75f, -40f, -72f, -30f, -70f, -18f, -76f, -14f,
        -81f, -5f, -80f, 0f, -78f, 3f,
    ),
    Color(0xFFD9C27A) to floatArrayOf( // Australia
        114f, -22f, 114f, -34f, 118f, -35f, 124f, -33f, 131f, -31f, 136f, -35f, 140f, -38f, 147f, -38f,
        150f, -37f, 153f, -30f, 153f, -25f, 146f, -19f, 142f, -11f, 136f, -12f, 131f, -11f, 126f, -14f, 121f, -19f,
    ),
)

private val Clouds = floatArrayOf(-40f, 30f, 60f, -12f, 140f, 38f, -120f, -20f, 10f, 55f, 100f, 8f, -70f, -40f, 170f, -30f, -150f, 20f)

/** Position of a point on the unit sphere as seen on screen: x right, y up, z towards the viewer. */
private fun sphere(lonDeg: Float, latDeg: Float, spin: Float, out: FloatArray) {
    val lon = lonDeg * (PI.toFloat() / 180f) + spin
    val lat = latDeg * (PI.toFloat() / 180f)
    val x0 = cos(lat) * sin(lon)
    val y0 = sin(lat)
    val z0 = cos(lat) * cos(lon)
    out[0] = x0
    out[1] = y0 * CosT - z0 * SinT
    out[2] = z0 * CosT + y0 * SinT
}

private fun DrawScope.drawGlobe(c: Offset, r: Float, spin: Float, night: Boolean) {
    // Thin air around the edge: a faint ring, not a glow.
    drawCircle(
        Brush.radialGradient(0f to Color.Transparent, 0.86f to Color.Transparent, 0.9f to Color(0x669FD8FF), 1f to Color.Transparent, center = c, radius = r * 1.12f),
        r * 1.12f, c,
    )
    drawCircle(
        Brush.radialGradient(listOf(Color(0xFF7FD0F7), Color(0xFF3B93DC), Color(0xFF1C55A3)), center = Offset(c.x - r * 0.35f, c.y - r * 0.4f), radius = r * 1.5f),
        r, c,
    )
    val disc = Path().apply { addOval(Rect(c, r)) }
    val v = FloatArray(3)
    clipPath(disc) {
        for ((colour, pts) in Land) {
            val n = pts.size / 2
            val xs = FloatArray(n)
            val ys = FloatArray(n)
            var anyVisible = false
            for (i in 0 until n) {
                sphere(pts[2 * i], pts[2 * i + 1], spin, v)
                var x = v[0]
                var y = v[1]
                if (v[2] >= 0f) anyVisible = true else {
                    // Behind the globe: hold the point on the visible edge, so shapes slide off neatly.
                    val len = sqrt(x * x + y * y).coerceAtLeast(1e-4f)
                    x /= len; y /= len
                }
                xs[i] = c.x + r * x
                ys[i] = c.y - r * y
            }
            if (!anyVisible) continue
            val path = Path()
            fun mx(i: Int) = (xs[i % n] + xs[(i + 1) % n]) / 2
            fun my(i: Int) = (ys[i % n] + ys[(i + 1) % n]) / 2
            path.moveTo(mx(n - 1), my(n - 1))
            for (i in 0 until n) path.quadraticTo(xs[i], ys[i], mx(i), my(i))
            path.close()
            drawPath(path, colour)
        }
        for (i in 0 until Clouds.size / 2) {
            sphere(Clouds[2 * i], Clouds[2 * i + 1], spin * 1.15f, v)
            if (v[2] <= 0.08f) continue
            val o = Offset(c.x + r * v[0], c.y - r * v[1])
            val w = r * 0.26f * (0.35f + 0.65f * v[2])
            drawOval(Color.White.copy(alpha = 0.55f), Offset(o.x - w / 2, o.y - w * 0.18f), Size(w, w * 0.36f))
            drawOval(Color.White.copy(alpha = 0.45f), Offset(o.x - w * 0.15f, o.y - w * 0.3f), Size(w * 0.5f, w * 0.3f))
        }
        // Night side: a soft shadow towards the lower right (the Sun is up and to the left).
        drawRect(
            Brush.linearGradient(
                0f to Color.Transparent, 0.5f to Color.Transparent, 1f to Color(0xB3081530),
                start = Offset(c.x - r * 0.9f, c.y - r * 0.9f), end = Offset(c.x + r * 0.8f, c.y + r * 0.8f),
            ),
            Offset(c.x - r, c.y - r), Size(2 * r, 2 * r),
        )
        if (night) {
            // Night viewing: the blue and green are the brightest things on the page, so they are
            // veiled to match the dimmer palette (and the shine is left out).
            drawCircle(Color(0xFF060A14).copy(alpha = 0.45f), r, c)
        } else {
            // A little shine where the sunlight hits.
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent), center = Offset(c.x - r * 0.42f, c.y - r * 0.45f), radius = r * 0.5f), r * 0.5f, Offset(c.x - r * 0.42f, c.y - r * 0.45f))
        }
    }
    drawCircle(Color.White.copy(alpha = 0.18f), r, c, style = Stroke(1.2f * density, cap = StrokeCap.Round))
}
