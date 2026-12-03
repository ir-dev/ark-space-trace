package ark.spacetrace.app.ui.illustrations

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import ark.spacetrace.app.ui.components.drawPip
import ark.spacetrace.app.ui.components.drawStar
import ark.spacetrace.app.ui.theme.Fredoka
import ark.spacetrace.app.ui.theme.SpacePalette
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// Drawing kit shared by the lesson pictures in this package. Every picture is drawn on a virtual
// 160 × 100 grid ("units"), so the same code fits any frame of aspect 1.6. All helpers here take
// positions and sizes in UNITS and convert them; raw DrawScope calls use o()/d() to convert.

/** Fixed picture colours (Earth, metal, sunlight). Palette colours come from [Pic.p]. */
internal object Ink {
    val oceanLight = Color(0xFF7FD0F7)
    val ocean = Color(0xFF3B93DC)
    val oceanDeep = Color(0xFF1C55A3)
    val land = Color(0xFF6CCB7E)
    val landLight = Color(0xFF8BD17C)
    val desert = Color(0xFFD9C27A)
    val ice = Color(0xFFE6F2F4)
    val ground = Color(0xFF2E6B4F)
    val groundDark = Color(0xFF1F4D39)
    val metal = Color(0xFFBFC7D5)
    val metalDark = Color(0xFF8A93A6)
    val white = Color(0xFFF4F6FA)
    val panel = Color(0xFF2C5FA8)
    val panelLine = Color(0xFF7FB3F0)
    val gold = Color(0xFFFFC94D)
    val goldDark = Color(0xFFE59E2E)
    val sun = Color(0xFFFFE08A)
    val sunCore = Color(0xFFFFF4C2)
    val flame = Color(0xFFFF9A76)
    val moon = Color(0xFFD9D6CF)
    val moonDark = Color(0xFFA9A49A)
    val night = Color(0xFF081530)
    val roof = Color(0xFF0A1226)
    val red = Color(0xFFFF6B6B)
    val green = Color(0xFF7BE38F)
}

internal enum class Anchor { CENTER, LEFT_OF, RIGHT_OF, ABOVE, BELOW }

/**
 * A DrawScope with the picture's palette, text measurer and unit scale. One unit is a hundredth of
 * the picture's height.
 */
internal class Pic(ds: DrawScope, val p: SpacePalette, private val tm: TextMeasurer) : DrawScope by ds {
    val u: Float = ds.size.height / 100f
    /** Width of the picture in units (160 for the usual 1.6 frame). */
    val wu: Float = ds.size.width / u

    fun o(x: Float, y: Float) = Offset(x * u, y * u)
    fun d(v: Float) = v * u
    fun sz(w: Float, h: Float) = Size(w * u, h * u)

    /**
     * A short label drawn on a soft pill so it stays readable over any part of the picture. The
     * size follows the picture and grows a little (not fully) with the font-size setting, so it
     * never swamps the drawing. The picture's description, not the label, is the accessible text.
     */
    fun label(
        text: String,
        x: Float,
        y: Float,
        anchor: Anchor = Anchor.CENTER,
        color: Color = p.text,
        size: Float = 5.4f,
        maxWidth: Float = 62f,
        bg: Boolean = true,
        bold: Boolean = true,
        gap: Float = 2.2f,
    ) {
        val px = size * u * fontScale.coerceIn(1f, 1.3f)
        val style = TextStyle(
            fontFamily = Fredoka,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = (px / (density * fontScale)).sp,
            lineHeight = (px * 1.12f / (density * fontScale)).sp,
            color = color,
            textAlign = TextAlign.Center,
        )
        val layout = tm.measure(AnnotatedString(text), style, constraints = Constraints(maxWidth = (maxWidth * u).roundToInt().coerceAtLeast(1)))
        val w = layout.size.width.toFloat()
        val h = layout.size.height.toFloat()
        val padX = 1.6f * u
        val padY = 0.6f * u
        val ax = x * u
        val ay = y * u
        val g = gap * u
        var left = when (anchor) {
            Anchor.CENTER, Anchor.ABOVE, Anchor.BELOW -> ax - w / 2
            Anchor.LEFT_OF -> ax - g - padX - w
            Anchor.RIGHT_OF -> ax + g + padX
        }
        var top = when (anchor) {
            Anchor.CENTER, Anchor.LEFT_OF, Anchor.RIGHT_OF -> ay - h / 2
            Anchor.ABOVE -> ay - g - padY - h
            Anchor.BELOW -> ay + g + padY
        }
        left = left.coerceIn(padX + u, (this.size.width - w - padX - u).coerceAtLeast(padX + u))
        top = top.coerceIn(padY + u, (this.size.height - h - padY - u).coerceAtLeast(padY + u))
        if (bg) {
            drawRoundRect(
                p.background.copy(alpha = 0.74f),
                Offset(left - padX, top - padY),
                Size(w + 2 * padX, h + 2 * padY),
                CornerRadius(minOf(h, 5f * u)),
            )
        }
        drawText(layout, topLeft = Offset(left, top))
    }

    /** "Not to scale", bottom right. */
    fun notToScale(x: Float = wu - 2f, y: Float = 96f) = label("Not to scale", x, y, Anchor.LEFT_OF, p.textMuted, size = 4.4f, gap = 0f)

    /** For drawings that look like views of Earth: they are drawings, never real images. */
    fun drawingNotReal(x: Float = wu - 2f, y: Float = 96f) =
        label("Drawing, not a real image", x, y, Anchor.LEFT_OF, p.textMuted, size = 4.4f, gap = 0f)
}

// DrawScope's own rotate/clipPath blocks run with a DSL-marked receiver, which hides this
// picture's helpers inside them; these keep the Pic as the receiver.

/** Draws [block] turned by [degrees] (clockwise) around [pivot] (in pixels, e.g. from o()). */
internal inline fun Pic.turn(degrees: Float, pivot: Offset, block: Pic.() -> Unit) {
    withTransform({ rotate(degrees, pivot) }) { this@turn.block() }
}

/** Draws [block] clipped to [path] (in pixels). */
internal inline fun Pic.clip(path: Path, block: Pic.() -> Unit) {
    withTransform({ clipPath(path) }) { this@clip.block() }
}

// ------------------------------------------------------------------------------- lines, arrows

internal fun Pic.line(x1: Float, y1: Float, x2: Float, y2: Float, color: Color, w: Float = 1.2f, dash: Float = 0f) {
    drawLine(
        color, o(x1, y1), o(x2, y2), d(w), StrokeCap.Round,
        if (dash > 0f) PathEffect.dashPathEffect(floatArrayOf(d(dash), d(dash * 0.9f))) else null,
    )
}

/** A straight arrow with a solid head at (x2, y2). */
internal fun Pic.arrow(x1: Float, y1: Float, x2: Float, y2: Float, color: Color, w: Float = 1.4f, head: Float = 3.4f, dash: Float = 0f) {
    val a = atan2(y2 - y1, x2 - x1)
    val len = hypot(x2 - x1, y2 - y1)
    val back = (len - head * 0.8f).coerceAtLeast(0f)
    line(x1, y1, x1 + cos(a) * back, y1 + sin(a) * back, color, w, dash)
    arrowHead(x2, y2, a, color, head)
}

/** A solid triangular head pointing along [angleRad] with its tip at (x, y). */
internal fun Pic.arrowHead(x: Float, y: Float, angleRad: Float, color: Color, head: Float = 3.4f) {
    val path = Path().apply {
        moveTo(d(x), d(y))
        lineTo(d(x - head * cos(angleRad - 0.45f)), d(y - head * sin(angleRad - 0.45f)))
        lineTo(d(x - head * cos(angleRad + 0.45f)), d(y - head * sin(angleRad + 0.45f)))
        close()
    }
    drawPath(path, color)
}

/**
 * A curved arrow along a circle of radius [r] around (cx, cy). Angles in degrees, screen
 * convention: 0 is to the right, positive sweeps clockwise. The head sits at the end of the sweep.
 */
internal fun Pic.arcArrow(cx: Float, cy: Float, r: Float, startDeg: Float, sweepDeg: Float, color: Color, w: Float = 1.4f, head: Float = 3.2f) {
    drawArc(color, startDeg, sweepDeg, false, o(cx - r, cy - r), sz(2 * r, 2 * r), style = Stroke(d(w), cap = StrokeCap.Round))
    val end = Math.toRadians((startDeg + sweepDeg).toDouble()).toFloat()
    val ex = cx + r * cos(end)
    val ey = cy + r * sin(end)
    // Tangent direction at the end: clockwise sweeps move along +90°, anticlockwise along -90°.
    val tangent = end + if (sweepDeg >= 0) (PI / 2).toFloat() else -(PI / 2).toFloat()
    arrowHead(ex + cos(tangent) * head * 0.5f, ey + sin(tangent) * head * 0.5f, tangent, color, head)
}

internal fun Pic.dashedCircle(cx: Float, cy: Float, r: Float, color: Color, w: Float = 1f, dash: Float = 2.2f) {
    drawCircle(color, d(r), o(cx, cy), style = Stroke(d(w), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(d(dash), d(dash)))))
}

internal fun Pic.circleLine(cx: Float, cy: Float, r: Float, color: Color, w: Float = 1f) {
    drawCircle(color, d(r), o(cx, cy), style = Stroke(d(w)))
}

/** A smooth path through unit points (quadratic curves through midpoints). */
internal fun Pic.smoothPath(points: List<Offset>): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(d(points[0].x), d(points[0].y))
    if (points.size == 2) {
        path.lineTo(d(points[1].x), d(points[1].y))
        return path
    }
    for (i in 1 until points.size - 1) {
        val mx = (points[i].x + points[i + 1].x) / 2
        val my = (points[i].y + points[i + 1].y) / 2
        path.quadraticTo(d(points[i].x), d(points[i].y), d(mx), d(my))
    }
    path.lineTo(d(points.last().x), d(points.last().y))
    return path
}

internal fun Pic.strokePath(path: Path, color: Color, w: Float = 1.3f, dash: Float = 0f) {
    drawPath(
        path, color,
        style = Stroke(
            d(w), cap = StrokeCap.Round, join = StrokeJoin.Round,
            pathEffect = if (dash > 0f) PathEffect.dashPathEffect(floatArrayOf(d(dash), d(dash))) else null,
        ),
    )
}

/** Illustrative radio waves along a line: a dashed track, little arcs and arrowheads toward (x2, y2). */
internal fun Pic.radioWaves(x1: Float, y1: Float, x2: Float, y2: Float, color: Color, arcs: Int = 3) {
    line(x1, y1, x2, y2, color.copy(alpha = 0.55f), 0.8f, dash = 1.6f)
    val a = atan2(y2 - y1, x2 - x1)
    val deg = Math.toDegrees(a.toDouble()).toFloat()
    for (i in 1..arcs) {
        val t = i / (arcs + 1f)
        val cx = x1 + (x2 - x1) * t
        val cy = y1 + (y2 - y1) * t
        for (k in 0..1) {
            val r = 2.4f + k * 1.8f
            drawArc(color.copy(alpha = 0.95f - k * 0.3f), deg - 50f, 100f, false, o(cx - r, cy - r), sz(2 * r, 2 * r), style = Stroke(d(0.9f), cap = StrokeCap.Round))
        }
    }
    arrowHead(x2 - cos(a) * 1.5f, y2 - sin(a) * 1.5f, a, color, 3f)
}

/** A soft round blob, e.g. a fuzzy cloud of possible positions. */
internal fun Pic.fuzzy(cx: Float, cy: Float, r: Float, color: Color, alpha: Float = 0.45f) {
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = alpha * 0.5f), Color.Transparent), center = o(cx, cy), radius = d(r)), d(r), o(cx, cy))
}

// ------------------------------------------------------------------------------- sky things

/** Fixed faint stars across the frame, the same each time for a given seed. */
internal fun Pic.stars(seed: Int, count: Int = 34, maxY: Float = 100f, alpha: Float = 1f) {
    val rnd = java.util.Random(seed.toLong())
    repeat(count) {
        val x = rnd.nextFloat() * wu
        val y = rnd.nextFloat() * maxY
        drawCircle(p.text.copy(alpha = (0.2f + rnd.nextFloat() * 0.45f) * alpha), d(0.25f + rnd.nextFloat() * 0.45f), o(x, y))
    }
}

/** The Sun: a warm disc with short soft rays. Only ever drawn in the virtual pictures. */
internal fun Pic.sun(cx: Float, cy: Float, r: Float, rays: Boolean = true) {
    drawCircle(Brush.radialGradient(listOf(Ink.sun.copy(alpha = 0.35f), Color.Transparent), center = o(cx, cy), radius = d(r * 1.9f)), d(r * 1.9f), o(cx, cy))
    if (rays) {
        for (i in 0 until 12) {
            val a = i * PI.toFloat() / 6f
            line(cx + cos(a) * r * 1.2f, cy + sin(a) * r * 1.2f, cx + cos(a) * r * 1.5f, cy + sin(a) * r * 1.5f, Ink.sun, 1f)
        }
    }
    drawCircle(Brush.radialGradient(listOf(Ink.sunCore, Ink.sun, Ink.gold), center = o(cx - r * 0.3f, cy - r * 0.3f), radius = d(r * 1.3f)), d(r), o(cx, cy))
}

internal fun Pic.moon(cx: Float, cy: Float, r: Float) {
    drawCircle(Brush.radialGradient(listOf(Color(0xFFF2EFE8), Ink.moon, Ink.moonDark), center = o(cx - r * 0.35f, cy - r * 0.35f), radius = d(r * 1.5f)), d(r), o(cx, cy))
    drawCircle(Ink.moonDark.copy(alpha = 0.7f), d(r * 0.22f), o(cx + r * 0.25f, cy - r * 0.2f))
    drawCircle(Ink.moonDark.copy(alpha = 0.6f), d(r * 0.15f), o(cx - r * 0.35f, cy + r * 0.3f))
    drawCircle(Ink.moonDark.copy(alpha = 0.5f), d(r * 0.1f), o(cx + r * 0.1f, cy + r * 0.45f))
}

internal fun Pic.cloud(cx: Float, cy: Float, w: Float, color: Color = Color.White, alpha: Float = 0.85f) {
    val c = color.copy(alpha = alpha)
    drawOval(c, o(cx - w / 2, cy - w * 0.12f), sz(w, w * 0.3f))
    drawCircle(c, d(w * 0.2f), o(cx - w * 0.15f, cy - w * 0.08f))
    drawCircle(c, d(w * 0.25f), o(cx + w * 0.1f, cy - w * 0.12f))
}

internal fun Pic.star(cx: Float, cy: Float, r: Float, color: Color) = drawStar(o(cx, cy), d(r), color)

// ------------------------------------------------------------------------------- Earth

/**
 * A round Earth like the one on the home screen: ocean, friendly continent shapes, a few clouds,
 * a soft night side and a thin rim of air. [nightDeg] is the direction of the night side (screen
 * degrees: 0 right, 90 down); [tiltDeg] tips the north pole toward the viewer, so that orbits drawn
 * as ellipses with flatness sin(tilt) line up with the equator.
 */
internal fun Pic.globe(
    cx: Float,
    cy: Float,
    r: Float,
    spin: Float = 0.35f,
    nightDeg: Float = 45f,
    tiltDeg: Float = 23f,
    equator: Boolean = false,
    nightAmount: Float = 0.7f,
    clouds: Boolean = true,
) {
    val c = o(cx, cy)
    val rr = d(r)
    drawCircle(
        Brush.radialGradient(0f to Color.Transparent, 0.86f to Color.Transparent, 0.9f to Color(0x669FD8FF), 1f to Color.Transparent, center = c, radius = rr * 1.12f),
        rr * 1.12f, c,
    )
    drawCircle(Brush.radialGradient(listOf(Ink.oceanLight, Ink.ocean, Ink.oceanDeep), center = Offset(c.x - rr * 0.35f, c.y - rr * 0.4f), radius = rr * 1.5f), rr, c)
    val tilt = Math.toRadians(tiltDeg.toDouble()).toFloat()
    val disc = Path().apply { addOval(Rect(c, rr)) }
    val v = FloatArray(3)
    clip(disc) {
        for ((colour, pts) in GlobeLand) {
            val n = pts.size / 2
            val xs = FloatArray(n)
            val ys = FloatArray(n)
            var anyVisible = false
            for (i in 0 until n) {
                spherePoint(pts[2 * i], pts[2 * i + 1], spin, tilt, v)
                var x = v[0]
                var y = v[1]
                if (v[2] >= 0f) anyVisible = true else {
                    val len = sqrt(x * x + y * y).coerceAtLeast(1e-4f)
                    x /= len; y /= len
                }
                xs[i] = c.x + rr * x
                ys[i] = c.y - rr * y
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
        if (clouds) {
            for (i in 0 until GlobeClouds.size / 2) {
                spherePoint(GlobeClouds[2 * i], GlobeClouds[2 * i + 1], spin * 1.15f, tilt, v)
                if (v[2] <= 0.08f) continue
                val oo = Offset(c.x + rr * v[0], c.y - rr * v[1])
                val w = rr * 0.26f * (0.35f + 0.65f * v[2])
                drawOval(Color.White.copy(alpha = 0.55f), Offset(oo.x - w / 2, oo.y - w * 0.18f), Size(w, w * 0.36f))
            }
        }
        if (equator) {
            // The front half of the equator: an ellipse of flatness sin(tilt), lower half.
            val b = rr * sin(tilt)
            drawArc(
                Color.White.copy(alpha = 0.55f), 0f, 180f, false, Offset(c.x - rr, c.y - b), Size(2 * rr, 2 * b),
                style = Stroke(1.2f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f * density, 3f * density))),
            )
        }
        val na = Math.toRadians(nightDeg.toDouble()).toFloat()
        drawRect(
            Brush.linearGradient(
                0f to Color.Transparent, 0.48f to Color.Transparent, 1f to Ink.night.copy(alpha = nightAmount),
                start = Offset(c.x - rr * cos(na), c.y - rr * sin(na)), end = Offset(c.x + rr * cos(na), c.y + rr * sin(na)),
            ),
            Offset(c.x - rr, c.y - rr), Size(2 * rr, 2 * rr),
        )
        if (p.isNight) drawCircle(Color(0xFF060A14).copy(alpha = 0.45f), rr, c)
        else drawCircle(
            Brush.radialGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent), center = Offset(c.x - rr * cos(na) * 0.45f, c.y - rr * sin(na) * 0.45f), radius = rr * 0.5f),
            rr * 0.5f, Offset(c.x - rr * cos(na) * 0.45f, c.y - rr * sin(na) * 0.45f),
        )
    }
    drawCircle(Color.White.copy(alpha = 0.18f), rr, c, style = Stroke(1.2f * density))
}

/**
 * A piece of the ground seen from the side: a very large circle, so only a gentle curve shows.
 * Land on top, with a thin rim of air. (cx, cy) is the circle's centre, usually below the frame.
 */
internal fun Pic.groundArc(cx: Float, cy: Float, r: Float, air: Boolean = true, sea: Boolean = false) {
    val c = o(cx, cy)
    val rr = d(r)
    if (air) drawCircle(Brush.radialGradient(0f to Color.Transparent, 0.95f to Color.Transparent, 0.975f to Color(0x559FD8FF), 1f to Color.Transparent, center = c, radius = rr * 1.04f), rr * 1.04f, c)
    drawCircle(
        Brush.radialGradient(
            if (sea) listOf(Ink.oceanDeep, Ink.ocean, Ink.oceanLight) else listOf(Ink.groundDark, Ink.ground, Color(0xFF3F8A62)),
            center = c, radius = rr,
        ),
        rr, c,
    )
    drawCircle(Color.White.copy(alpha = 0.18f), rr, c, style = Stroke(1.2f * density))
    if (p.isNight) drawCircle(Color(0xFF060A14).copy(alpha = 0.4f), rr, c)
}

/** A point on the unit sphere as seen on screen: x right, y up, z toward the viewer. */
private fun spherePoint(lonDeg: Float, latDeg: Float, spin: Float, tilt: Float, out: FloatArray) {
    val lon = lonDeg * (PI.toFloat() / 180f) + spin
    val lat = latDeg * (PI.toFloat() / 180f)
    val x0 = cos(lat) * sin(lon)
    val y0 = sin(lat)
    val z0 = cos(lat) * cos(lon)
    out[0] = x0
    out[1] = y0 * cos(tilt) - z0 * sin(tilt)
    out[2] = z0 * cos(tilt) + y0 * sin(tilt)
}

/** Rough, friendly continent outlines (longitude, latitude): recognisable, not a map. */
private val GlobeLand: List<Pair<Color, FloatArray>> = listOf(
    Ink.landLight to floatArrayOf(
        -17f, 21f, -16f, 12f, -8f, 5f, 5f, 5f, 9f, 4f, 12f, -5f, 14f, -17f, 18f, -34f, 26f, -34f, 33f, -26f,
        40f, -15f, 40f, -4f, 51f, 11f, 43f, 12f, 37f, 18f, 33f, 30f, 20f, 32f, 10f, 37f, -6f, 36f, -10f, 30f,
    ),
    Ink.land to floatArrayOf(
        -9f, 37f, -9f, 43f, -2f, 44f, -5f, 48f, 0f, 50f, 5f, 54f, 8f, 57f, 12f, 56f, 10f, 59f, 5f, 62f,
        15f, 69f, 25f, 71f, 30f, 70f, 40f, 66f, 45f, 55f, 40f, 46f, 30f, 45f, 28f, 41f, 24f, 38f, 20f, 40f,
        16f, 38f, 12f, 44f, 8f, 44f, 3f, 43f,
    ),
    Ink.land to floatArrayOf(
        40f, 46f, 45f, 55f, 40f, 66f, 60f, 70f, 80f, 73f, 100f, 77f, 120f, 73f, 140f, 72f, 160f, 70f, 180f, 66f,
        170f, 60f, 160f, 58f, 155f, 50f, 140f, 52f, 135f, 43f, 128f, 35f, 122f, 30f, 120f, 23f, 110f, 20f,
        108f, 12f, 104f, 2f, 100f, 8f, 98f, 16f, 92f, 22f, 88f, 22f, 80f, 15f, 77f, 8f, 73f, 20f, 66f, 25f,
        57f, 25f, 55f, 17f, 44f, 12f, 35f, 28f, 36f, 36f,
    ),
    Ink.land to floatArrayOf(
        -165f, 65f, -160f, 58f, -140f, 60f, -130f, 55f, -124f, 48f, -124f, 40f, -117f, 32f, -110f, 23f,
        -105f, 20f, -97f, 16f, -88f, 15f, -83f, 9f, -78f, 8f, -87f, 21f, -90f, 29f, -82f, 29f, -80f, 25f,
        -81f, 31f, -76f, 35f, -74f, 40f, -70f, 42f, -66f, 45f, -60f, 47f, -55f, 52f, -60f, 56f, -65f, 60f,
        -78f, 62f, -80f, 55f, -92f, 57f, -95f, 62f, -90f, 68f, -110f, 68f, -128f, 70f, -141f, 70f, -157f, 71f, -166f, 68f,
    ),
    Ink.ice to floatArrayOf(-55f, 60f, -45f, 60f, -35f, 66f, -20f, 70f, -20f, 78f, -35f, 83f, -60f, 82f, -70f, 77f, -55f, 70f),
    Ink.land to floatArrayOf(
        -80f, 8f, -75f, 11f, -62f, 10f, -52f, 5f, -50f, 0f, -35f, -5f, -35f, -9f, -40f, -22f, -48f, -28f,
        -58f, -38f, -65f, -41f, -68f, -52f, -74f, -52f, -75f, -40f, -72f, -30f, -70f, -18f, -76f, -14f,
        -81f, -5f, -80f, 0f, -78f, 3f,
    ),
    Ink.desert to floatArrayOf(
        114f, -22f, 114f, -34f, 118f, -35f, 124f, -33f, 131f, -31f, 136f, -35f, 140f, -38f, 147f, -38f,
        150f, -37f, 153f, -30f, 153f, -25f, 146f, -19f, 142f, -11f, 136f, -12f, 131f, -11f, 126f, -14f, 121f, -19f,
    ),
    Ink.ice to floatArrayOf(-180f, -72f, -120f, -74f, -60f, -70f, 0f, -70f, 60f, -68f, 120f, -67f, 180f, -72f, 180f, -90f, -180f, -90f),
)

private val GlobeClouds = floatArrayOf(-40f, 30f, 60f, -12f, 140f, 38f, -120f, -20f, 10f, 55f, 100f, 8f, -70f, -40f, 170f, -30f, -150f, 20f)

// ------------------------------------------------------------------------------- orbit rings

/**
 * An orbit drawn as a flattened ellipse of half-width [a] (units), turned by [tiltDeg]. The half
 * with angles 180..360° (the upper half before turning) passes behind Earth, so it is drawn first,
 * faint; the other half is drawn after Earth. [satDeg] places a small satellite on it.
 */
internal data class RingSpec(
    val a: Float,
    val flat: Float,
    val tiltDeg: Float,
    val color: Color,
    val width: Float = 1.2f,
    val alpha: Float = 1f,
    val dash: Float = 0f,
    val satDeg: Float? = null,
    val satSize: Float = 2.4f,
)

internal fun Pic.ringPoint(cx: Float, cy: Float, ring: RingSpec, deg: Float): Offset {
    val t = Math.toRadians(deg.toDouble()).toFloat()
    val x = ring.a * cos(t)
    val y = ring.a * ring.flat * sin(t)
    val k = Math.toRadians(ring.tiltDeg.toDouble()).toFloat()
    return Offset(cx + x * cos(k) - y * sin(k), cy + x * sin(k) + y * cos(k))
}

internal fun Pic.ringsAround(cx: Float, cy: Float, rings: List<RingSpec>, earth: Pic.() -> Unit) {
    fun half(ring: RingSpec, back: Boolean) {
        val b = ring.a * ring.flat
        turn(ring.tiltDeg, o(cx, cy)) {
            drawArc(
                ring.color.copy(alpha = ring.alpha * if (back) 0.4f else 1f),
                if (back) 180f else 0f, 180f, false, o(cx - ring.a, cy - b), sz(2 * ring.a, 2 * b),
                style = Stroke(
                    d(ring.width * if (back) 0.8f else 1f), cap = StrokeCap.Round,
                    pathEffect = if (ring.dash > 0f) PathEffect.dashPathEffect(floatArrayOf(d(ring.dash), d(ring.dash))) else null,
                ),
            )
        }
        val sd = ring.satDeg ?: return
        val norm = ((sd % 360f) + 360f) % 360f
        val isBack = norm > 180f
        if (isBack == back) {
            val pt = ringPoint(cx, cy, ring, sd)
            sat(pt.x, pt.y, ring.satSize, ring.color, dim = ring.alpha < 0.6f)
        }
    }
    for (r in rings) half(r, back = true)
    earth()
    for (r in rings) half(r, back = false)
}

// ------------------------------------------------------------------------------- machines

/**
 * A small generic satellite: a body with two solar wings, centred at (x, y); [s] is about half the
 * body's height. Never a model of a particular real spacecraft.
 */
internal fun Pic.sat(x: Float, y: Float, s: Float, color: Color, rotDeg: Float = 0f, dim: Boolean = false, wingColor: Color = Ink.panel, lit: Boolean = true) {
    val a = if (dim) 0.45f else 1f
    turn(rotDeg, o(x, y)) {
        val wing = if (lit) wingColor else Color(0xFF3A4152)
        for (side in listOf(-1f, 1f)) {
            val x0 = if (side < 0) x - s * 3.4f else x + s * 1.3f
            drawRoundRect(wing.copy(alpha = a), o(x0, y - s * 0.7f), sz(s * 2.1f, s * 1.4f), CornerRadius(d(s * 0.2f)))
            line(x0 + s * 1.05f, y - s * 0.7f, x0 + s * 1.05f, y + s * 0.7f, Ink.panelLine.copy(alpha = 0.8f * a), s * 0.12f)
            line(x + side * s * 0.9f, y, x + side * s * 1.35f, y, Ink.metal.copy(alpha = a), s * 0.3f)
        }
        drawRoundRect((if (lit) Ink.white else Ink.metalDark).copy(alpha = a), o(x - s * 0.9f, y - s), sz(s * 1.8f, s * 2f), CornerRadius(d(s * 0.4f)))
        drawRoundRect(color.copy(alpha = a), o(x - s * 0.9f, y - s), sz(s * 1.8f, s * 2f), CornerRadius(d(s * 0.4f)), style = Stroke(d(s * 0.28f)))
    }
}

/** A dish antenna on a stand with its base at (x, y), opening toward [aimDeg] (screen degrees, -90 is straight up). */
internal fun Pic.dish(x: Float, y: Float, s: Float, aimDeg: Float = -60f, color: Color = Ink.white) {
    val hx = x
    val hy = y - s * 1.1f
    line(x - s * 0.6f, y, hx, hy, Ink.metalDark, s * 0.22f)
    line(x + s * 0.6f, y, hx, hy, Ink.metalDark, s * 0.22f)
    turn(aimDeg + 90f, o(hx, hy)) {
        // The bowl opens "up" before turning; after turning it opens toward aimDeg.
        drawArc(color, 0f, 180f, true, o(hx - s * 1.2f, hy - s * 0.9f), sz(s * 2.4f, s * 1.5f))
        drawArc(Ink.metalDark, 0f, 180f, false, o(hx - s * 1.2f, hy - s * 0.9f), sz(s * 2.4f, s * 1.5f), style = Stroke(d(s * 0.15f)))
        line(hx, hy - s * 0.15f, hx, hy - s * 1.2f, Ink.metalDark, s * 0.15f)
        drawCircle(Ink.gold, d(s * 0.22f), o(hx, hy - s * 1.25f))
    }
}

/** A phone standing upright with its bottom at (x, y). */
internal fun Pic.phone(x: Float, y: Float, s: Float) {
    drawRoundRect(Color(0xFF2B2F3A), o(x - s * 0.55f, y - s * 2f), sz(s * 1.1f, s * 2f), CornerRadius(d(s * 0.22f)))
    drawRoundRect(Color(0xFF6FC7E8), o(x - s * 0.45f, y - s * 1.85f), sz(s * 0.9f, s * 1.6f), CornerRadius(d(s * 0.12f)))
    // A map pin on the screen.
    drawCircle(Ink.red, d(s * 0.18f), o(x, y - s * 1.15f))
    drawCircle(Color(0xFF2B2F3A), d(s * 0.07f), o(x, y - s * 1.15f))
}

/** A rocket pointing up before turning by [rotDeg] (clockwise), centred at (x, y); [s] scales it. */
internal fun Pic.rocket(x: Float, y: Float, s: Float, rotDeg: Float = 0f, flame: Boolean = true, stages: Int = 2) {
    turn(rotDeg, o(x, y)) {
        val top = y - s * 4f
        val bodyBottom = y + s * (if (stages >= 2) 3.2f else 1.6f)
        if (flame) {
            val f = Path().apply {
                moveTo(d(x - s * 0.7f), d(bodyBottom))
                quadraticTo(d(x), d(bodyBottom + s * 4.2f), d(x + s * 0.7f), d(bodyBottom))
                close()
            }
            drawPath(f, Brush.verticalGradient(listOf(Ink.sun, Ink.flame, Color.Transparent), startY = d(bodyBottom), endY = d(bodyBottom + s * 4.2f)))
        }
        val nose = Path().apply {
            moveTo(d(x), d(top))
            quadraticTo(d(x + s * 1.1f), d(top + s * 1.4f), d(x + s), d(top + s * 2.6f))
            lineTo(d(x - s), d(top + s * 2.6f))
            quadraticTo(d(x - s * 1.1f), d(top + s * 1.4f), d(x), d(top))
            close()
        }
        drawRect(Brush.horizontalGradient(listOf(Color.White, Color(0xFFD9DEE8)), startX = d(x - s), endX = d(x + s)), o(x - s, top + s * 2.5f), sz(2 * s, bodyBottom - top - s * 2.5f))
        drawPath(nose, Ink.flame)
        if (stages >= 2) {
            // The joint between the stages.
            line(x - s, y + s * 1.6f, x + s, y + s * 1.6f, Ink.metalDark, 0.5f)
            val fins = Path().apply {
                moveTo(d(x - s), d(bodyBottom - s * 1.4f)); lineTo(d(x - s * 2f), d(bodyBottom + s * 0.3f)); lineTo(d(x - s), d(bodyBottom)); close()
                moveTo(d(x + s), d(bodyBottom - s * 1.4f)); lineTo(d(x + s * 2f), d(bodyBottom + s * 0.3f)); lineTo(d(x + s), d(bodyBottom)); close()
            }
            drawPath(fins, Ink.flame)
        }
        drawCircle(Color(0xFF2C7F96), d(s * 0.5f), o(x, top + s * 3.4f))
    }
}

internal fun Pic.tree(x: Float, y: Float, s: Float, color: Color = Color(0xFF3F9E5A)) {
    line(x, y, x, y - s, Color(0xFF7A5634), s * 0.35f)
    drawCircle(color, d(s * 0.8f), o(x, y - s * 1.4f))
}

/** Pip in a square box of side [s] centred at (x, y). */
internal fun Pic.pip(x: Float, y: Float, s: Float, state: String) {
    val l = d(x - s / 2)
    val t = d(y - s / 2)
    val r = (size.width - l - d(s)).coerceAtLeast(0f)
    val b = (size.height - t - d(s)).coerceAtLeast(0f)
    inset(l.coerceAtLeast(0f), t.coerceAtLeast(0f), r, b) { drawPip(state) }
}

/** A row of rooftops along the bottom of the frame, top at about [y]. */
internal fun Pic.rooftops(y: Float = 80f, windowsLit: Boolean = true) {
    val w = wu
    val pts = listOf(
        0f to 2f, 0f to -6f, 10f to -12f, 20f to -6f, 20f to -10f, 32f to -10f, 32f to -4f, 45f to -14f, 58f to -4f,
        66f to -4f, 66f to -18f, 76f to -18f, 76f to -7f, 90f to -13f, 104f to -6f, 112f to -6f, 112f to -11f,
        124f to -11f, 124f to -5f, 138f to -14f, 150f to -6f, w to -8f, w to 2f,
    )
    val path = Path().apply {
        moveTo(0f, size.height)
        for ((x, dy) in pts) lineTo(d(x), d(y + dy))
        lineTo(size.width, size.height)
        close()
    }
    drawPath(path, Ink.roof)
    drawRect(Ink.roof, o(0f, y + 2f), sz(w, 100f - y))
    if (windowsLit) {
        for ((x, dy) in listOf(6f to -3f, 36f to -2f, 69f to -12f, 70f to -6f, 116f to -6f, 142f to -6f)) {
            drawRoundRect(p.accent.copy(alpha = 0.7f), o(x, y + dy), sz(2.6f, 3.4f), CornerRadius(d(0.5f)))
        }
    }
}

/** A highlight ring around something chosen: a ring and a soft wash (shape and words, not colour alone). */
internal fun Pic.highlight(cx: Float, cy: Float, r: Float, color: Color = p.accent) {
    drawCircle(color.copy(alpha = 0.16f), d(r), o(cx, cy))
    drawCircle(color, d(r), o(cx, cy), style = Stroke(d(1.1f)))
}

/** A small battery meter, filled to [fill] 0..1; an arrow says whether it is charging (up) or draining (down). */
internal fun Pic.batteryMeter(x: Float, y: Float, fill: Float, charging: Boolean) {
    val w = 5f
    val h = 11f
    drawRoundRect(Color(0xFF1B2440), o(x, y), sz(w, h), CornerRadius(d(1f)))
    drawRoundRect(p.text, o(x, y), sz(w, h), CornerRadius(d(1f)), style = Stroke(d(0.6f)))
    drawRect(p.text, o(x + 1.5f, y - 1.2f), sz(2f, 1.2f))
    val fh = (h - 1.6f) * fill.coerceIn(0f, 1f)
    drawRoundRect(if (fill > 0.3f) Ink.green else Ink.gold, o(x + 0.8f, y + h - 0.8f - fh), sz(w - 1.6f, fh), CornerRadius(d(0.5f)))
    if (charging) arrow(x + w + 3f, y + h - 1f, x + w + 3f, y + 1f, Ink.green, 1f, 2.6f)
    else arrow(x + w + 3f, y + 1f, x + w + 3f, y + h - 1f, Ink.gold, 1f, 2.6f)
}

/** Point at distance [r] from (cx, cy) at screen angle [deg] (0 right, 90 down). */
internal fun polar(cx: Float, cy: Float, r: Float, deg: Float): Offset {
    val a = Math.toRadians(deg.toDouble())
    return Offset((cx + r * cos(a)).toFloat(), (cy + r * sin(a)).toFloat())
}

/** Point on a circle measured clockwise from the top (12 o'clock). */
internal fun fromTop(cx: Float, cy: Float, r: Float, deg: Float): Offset = polar(cx, cy, r, deg - 90f)
