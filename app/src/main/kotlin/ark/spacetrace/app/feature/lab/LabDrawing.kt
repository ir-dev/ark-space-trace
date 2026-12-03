package ark.spacetrace.app.feature.lab

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.app.ui.theme.SpacePalette
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Colours of the lab pictures that are not theme colours (Earth, Sun, sea, land). */
internal object LabInk {
    val ocean = Color(0xFF1C55A3)
    val oceanLight = Color(0xFF4FA3E0)
    val land = Color(0xFF5DBB78)
    val air = Color(0x557FD0F7)
    val sun = Color(0xFFFFD45E)
    val shadow = Color(0xCC02050F)
    val panel = Color(0xFF2C5FA8)
}

/** The frame every lab picture sits in: rounded, outlined, clipped, described in words. */
@Composable
internal fun LabCanvas(
    description: String,
    modifier: Modifier = Modifier,
    aspect: Float = 1.25f,
    draw: DrawScope.(TextMeasurer) -> Unit,
) {
    val p = LocalSpace.current
    val measurer = rememberTextMeasurer()
    val shape = RoundedCornerShape(24.dp)
    Canvas(
        modifier.fillMaxWidth().aspectRatio(aspect).clip(shape).clipToBounds()
            .border(1.5.dp, p.outline.copy(alpha = 0.8f), shape)
            .semantics { contentDescription = description },
    ) {
        drawRect(Brush.verticalGradient(listOf(p.skyTop, p.skyHorizon.copy(alpha = 0.85f))))
        draw(measurer)
    }
}

internal fun CanvasPoint.offset() = Offset(x, y)

/** A round Earth at [c] with radius [r]: sea, a few simple land shapes, a thin air glow. */
internal fun DrawScope.drawLabEarth(c: Offset, r: Float, night: Boolean, air: Boolean = true) {
    if (air) drawCircle(LabInk.air, r * 1.025f, c)
    drawCircle(Brush.radialGradient(listOf(LabInk.oceanLight, LabInk.ocean), center = Offset(c.x - r * 0.35f, c.y - r * 0.35f), radius = r * 1.5f), r, c)
    val earth = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
    clipPath(earth) {
        drawOval(LabInk.land, Offset(c.x - r * 0.75f, c.y - r * 0.55f), Size(r * 0.6f, r * 0.45f))
        drawOval(LabInk.land, Offset(c.x - r * 0.05f, c.y - r * 0.85f), Size(r * 0.55f, r * 0.35f))
        drawOval(LabInk.land, Offset(c.x + r * 0.15f, c.y + r * 0.05f), Size(r * 0.45f, r * 0.6f))
        drawOval(LabInk.land, Offset(c.x - r * 0.6f, c.y + r * 0.35f), Size(r * 0.35f, r * 0.3f))
    }
    if (night) drawCircle(Color.Black.copy(alpha = 0.3f), r, c)
}

/** A straight arrow from [from] to [to] with a solid head. */
internal fun DrawScope.drawArrow(from: Offset, to: Offset, color: Color, width: Float, head: Float = width * 3.2f) {
    val a = atan2((to.y - from.y).toDouble(), (to.x - from.x).toDouble())
    val shaftEnd = Offset(to.x - (head * 0.7f * cos(a)).toFloat(), to.y - (head * 0.7f * sin(a)).toFloat())
    drawLine(color, from, shaftEnd, width, StrokeCap.Round)
    val left = Offset(to.x - (head * cos(a - 0.45)).toFloat(), to.y - (head * sin(a - 0.45)).toFloat())
    val right = Offset(to.x - (head * cos(a + 0.45)).toFloat(), to.y - (head * sin(a + 0.45)).toFloat())
    drawPath(Path().apply { moveTo(to.x, to.y); lineTo(left.x, left.y); lineTo(right.x, right.y); close() }, color)
}

/** A dashed line (used for "blocked", "not used" or "the path it would take"). */
internal fun DrawScope.drawDashed(from: Offset, to: Offset, color: Color, width: Float, on: Float = 14f, off: Float = 10f) {
    drawLine(color, from, to, width, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(on, off)))
}

/** An "X" mark: never colour alone for "blocked". */
internal fun DrawScope.drawCross(c: Offset, r: Float, color: Color, width: Float) {
    drawCircle(Color.Black.copy(alpha = 0.55f), r * 1.5f, c)
    drawLine(color, Offset(c.x - r, c.y - r), Offset(c.x + r, c.y + r), width, StrokeCap.Round)
    drawLine(color, Offset(c.x - r, c.y + r), Offset(c.x + r, c.y - r), width, StrokeCap.Round)
}

/** A small generic satellite: a body with two panels. [s] is about half its width. */
internal fun DrawScope.drawLabSatellite(c: Offset, s: Float, body: Color) {
    val panelW = s * 0.9f
    val panelH = s * 0.55f
    drawRoundRect(LabInk.panel, Offset(c.x - s - panelW * 0.6f, c.y - panelH / 2), Size(panelW, panelH), CornerRadius(s * 0.1f))
    drawRoundRect(LabInk.panel, Offset(c.x + s - panelW * 0.4f, c.y - panelH / 2), Size(panelW, panelH), CornerRadius(s * 0.1f))
    drawRoundRect(body, Offset(c.x - s * 0.45f, c.y - s * 0.45f), Size(s * 0.9f, s * 0.9f), CornerRadius(s * 0.2f))
    drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(c.x - s * 0.45f, c.y - s * 0.45f), Size(s * 0.9f, s * 0.9f), CornerRadius(s * 0.2f), style = Stroke(s * 0.08f))
}

/** A ground-station dish standing on the surface at [c], pointing along the local "up" [upX], [upY]. */
internal fun DrawScope.drawStation(c: Offset, s: Float, upX: Float, upY: Float, color: Color) {
    val n = hypot(upX, upY).takeIf { it > 0f } ?: 1f
    val ux = upX / n
    val uy = upY / n
    val top = Offset(c.x + ux * s * 1.1f, c.y + uy * s * 1.1f)
    drawLine(color, c, top, s * 0.28f, StrokeCap.Round)
    drawCircle(color, s * 0.65f, top)
    drawCircle(Color.Black.copy(alpha = 0.4f), s * 0.3f, top)
}

/** A short label with a dark backing so it stays readable over any part of a picture. */
internal fun DrawScope.drawLabel(
    measurer: TextMeasurer,
    text: String,
    at: Offset,
    p: SpacePalette,
    color: Color = p.text,
    centred: Boolean = true,
    size: Float = 13f,
    backing: Boolean = true,
    /** When true, [at] is the label's right edge (wins over [centred]). */
    end: Boolean = false,
) {
    val layout = measurer.measure(text, TextStyle(color = color, fontSize = size.sp, fontWeight = FontWeight.SemiBold))
    val w = layout.size.width.toFloat()
    val h = layout.size.height.toFloat()
    val pad = 4.dp.toPx()
    var x = when {
        end -> at.x - w
        centred -> at.x - w / 2
        else -> at.x
    }
    var y = at.y - h / 2
    // Keep the whole label inside the picture.
    x = x.coerceIn(pad, (this.size.width - w - pad).coerceAtLeast(pad))
    y = y.coerceIn(pad, (this.size.height - h - pad).coerceAtLeast(pad))
    if (backing) drawRoundRect(p.background.copy(alpha = 0.78f), Offset(x - pad, y - pad / 2), Size(w + 2 * pad, h + pad), CornerRadius(pad * 2))
    drawText(layout, topLeft = Offset(x, y))
}

/** The Sun as a disc with short rays. Only ever in a drawn model, never a camera view. */
internal fun DrawScope.drawLabSun(c: Offset, r: Float) {
    for (i in 0 until 8) {
        val a = Math.PI / 4 * i
        drawLine(LabInk.sun, Offset(c.x + (r * 1.25f * cos(a)).toFloat(), c.y + (r * 1.25f * sin(a)).toFloat()),
            Offset(c.x + (r * 1.7f * cos(a)).toFloat(), c.y + (r * 1.7f * sin(a)).toFloat()), r * 0.22f, StrokeCap.Round)
    }
    drawCircle(LabInk.sun, r, c)
}
