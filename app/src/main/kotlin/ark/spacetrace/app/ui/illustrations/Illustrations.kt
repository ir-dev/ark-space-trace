package ark.spacetrace.app.ui.illustrations

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.ui.components.drawEarthScene
import ark.spacetrace.app.ui.components.drawPip
import ark.spacetrace.app.ui.components.drawStar
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.app.ui.theme.SpacePalette

// TEMPORARY STUB, replaced by the full set of drawings (same API). Until then each picture is a
// framed space scene with a general motif for its id (Pip, Earth and orbits, a satellite, a rocket
// or an evening sky), not the specific drawing its description asks for. Screen readers already get
// the full description.
val DrawnIllustrations: Map<String, Set<String>> = emptyMap()

private enum class Motif { PIP, GLOBE, SATELLITE, ROCKET, SKY }

private fun motifFor(id: String): Motif = when (id) {
    "mascot" -> Motif.PIP
    "satellite-cutaway", "reaction-wheel", "space-station" -> Motif.SATELLITE
    "rocket-launch" -> Motif.ROCKET
    "visibility-sky", "sky-lights" -> Motif.SKY
    else -> Motif.GLOBE
}

@Composable
fun Illustration(id: String, state: String?, description: String, modifier: Modifier = Modifier) {
    val p = LocalSpace.current
    val shape = RoundedCornerShape(26.dp)
    Canvas(
        modifier.fillMaxWidth().aspectRatio(1.6f).clip(shape)
            .border(1.5.dp, p.outline.copy(alpha = 0.8f), shape)
            .graphicsLayer { alpha = if (p.isNight) 0.8f else 1f }
            .semantics { contentDescription = description },
    ) {
        drawRect(Brush.verticalGradient(listOf(p.skyTop, p.skyHorizon)))
        drawCircle(Brush.radialGradient(listOf(p.nebulaA.copy(alpha = 0.55f), Color.Transparent), center = Offset(size.width * 0.85f, size.height * 0.1f), radius = size.width * 0.6f), size.width * 0.6f, Offset(size.width * 0.85f, size.height * 0.1f))
        val rnd = java.util.Random(id.hashCode().toLong())
        repeat(36) {
            drawCircle(p.text.copy(alpha = 0.2f + rnd.nextFloat() * 0.5f), (0.5f + rnd.nextFloat() * 1.2f) * density, Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height * 0.85f))
        }
        when (motifFor(id)) {
            Motif.PIP -> {
                drawSmallEarthCorner(p)
                translate(left = -size.width * 0.12f) { drawPip(if (state == "think") "think" else "cheer") }
            }
            Motif.GLOBE -> drawEarthScene(0.2f, p, stars = false)
            Motif.SATELLITE -> drawBigSatellite(p)
            Motif.ROCKET -> drawRocketScene(p)
            Motif.SKY -> drawEveningSky(p)
        }
    }
}

@Composable
fun IllustrationGallery(modifier: Modifier = Modifier) {}

private fun DrawScope.drawSmallEarthCorner(p: SpacePalette) {
    val r = size.height * 0.55f
    val c = Offset(size.width * 0.92f, size.height * 1.12f)
    drawCircle(Brush.radialGradient(listOf(Color(0xFF7FD0F7), Color(0xFF1C55A3)), center = Offset(c.x - r * 0.4f, c.y - r * 0.5f), radius = r * 1.4f), r, c)
    drawOval(Color(0xFF6CCB7E), Offset(c.x - r * 0.7f, c.y - r * 0.75f), Size(r * 0.5f, r * 0.3f))
    drawOval(Color(0xFF8BD17C), Offset(c.x - r * 0.15f, c.y - r * 0.9f), Size(r * 0.35f, r * 0.25f))
    drawStar(Offset(size.width * 0.12f, size.height * 0.2f), size.height * 0.05f, p.accent)
}

private fun DrawScope.drawBigSatellite(p: SpacePalette) {
    val c = Offset(size.width / 2, size.height / 2)
    val s = size.height * 0.11f
    // Earth glimpsed below, then the satellite.
    drawCircle(Brush.radialGradient(listOf(Color(0xFF7FD0F7), Color(0xFF1C55A3)), center = Offset(size.width * 0.3f, size.height * 1.5f), radius = size.width * 0.8f), size.width * 0.75f, Offset(size.width * 0.5f, size.height * 1.62f))
    for (side in listOf(-1f, 1f)) {
        val x0 = if (side < 0) c.x - s * 4.6f else c.x + s * 1.4f
        drawRoundRect(Color(0xFF2C5FA8), Offset(x0, c.y - s * 0.9f), Size(s * 3.2f, s * 1.8f), CornerRadius(s * 0.2f))
        for (i in 1..3) drawLine(Color(0xFF7FB3F0), Offset(x0 + s * 0.8f * i, c.y - s * 0.9f), Offset(x0 + s * 0.8f * i, c.y + s * 0.9f), s * 0.08f)
        drawLine(Color(0xFF7FB3F0), Offset(x0, c.y), Offset(x0 + s * 3.2f, c.y), s * 0.08f)
        drawLine(Color(0xFFBFC7D5), Offset(c.x + side * s, c.y), Offset(c.x + side * s * 1.4f, c.y), s * 0.25f)
    }
    drawRoundRect(Color(0xFFFFC94D), Offset(c.x - s, c.y - s * 1.2f), Size(s * 2f, s * 2.4f), CornerRadius(s * 0.35f))
    drawRoundRect(Color(0xFFE59E2E), Offset(c.x - s, c.y + s * 0.6f), Size(s * 2f, s * 0.6f), CornerRadius(s * 0.2f))
    drawLine(Color(0xFFBFC7D5), Offset(c.x, c.y - s * 1.2f), Offset(c.x, c.y - s * 1.9f), s * 0.18f)
    drawArc(Color(0xFFEDEFF4), 200f, 140f, true, Offset(c.x - s * 0.9f, c.y - s * 2.6f), Size(s * 1.8f, s * 1.4f))
    drawStar(Offset(size.width * 0.86f, size.height * 0.2f), s * 0.6f, p.accent)
}

private fun DrawScope.drawRocketScene(p: SpacePalette) {
    val w = size.width; val h = size.height
    // Curved ground and a dotted path up and over.
    drawCircle(Color(0xFF2E6B4F), w * 1.2f, Offset(w * 0.5f, h + w * 1.05f))
    drawArc(
        p.accent.copy(alpha = 0.7f), 200f, 70f, false, Offset(w * 0.1f, h * 0.15f), Size(w * 1.1f, h * 1.6f),
        style = Stroke(2.5f * density, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 12f))),
    )
    val c = Offset(w * 0.32f, h * 0.55f)
    val s = h * 0.075f
    val body = Path().apply {
        moveTo(c.x, c.y - s * 4f)
        quadraticTo(c.x + s * 1.6f, c.y - s * 2.2f, c.x + s * 1.1f, c.y + s * 1.6f)
        lineTo(c.x - s * 1.1f, c.y + s * 1.6f)
        quadraticTo(c.x - s * 1.6f, c.y - s * 2.2f, c.x, c.y - s * 4f)
        close()
    }
    val fins = Path().apply {
        moveTo(c.x - s * 1.1f, c.y); lineTo(c.x - s * 2.2f, c.y + s * 2.1f); lineTo(c.x - s * 0.9f, c.y + s * 1.6f); close()
        moveTo(c.x + s * 1.1f, c.y); lineTo(c.x + s * 2.2f, c.y + s * 2.1f); lineTo(c.x + s * 0.9f, c.y + s * 1.6f); close()
    }
    val flame = Path().apply { moveTo(c.x - s * 0.8f, c.y + s * 1.7f); quadraticTo(c.x, c.y + s * 5f, c.x + s * 0.8f, c.y + s * 1.7f); close() }
    drawPath(flame, Brush.verticalGradient(listOf(Color(0xFFFFE08A), Color(0xFFFF9A76), Color.Transparent), startY = c.y + s * 1.6f, endY = c.y + s * 5f))
    drawPath(fins, Color(0xFFFF9A76))
    drawPath(body, Brush.horizontalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFD9DEE8)), startX = c.x - s, endX = c.x + s))
    drawCircle(Color(0xFF2C7F96), s * 0.55f, Offset(c.x, c.y - s * 1.5f))
    drawCircle(Color.White.copy(alpha = 0.5f), s * 0.18f, Offset(c.x - s * 0.18f, c.y - s * 1.7f))
}

private fun DrawScope.drawEveningSky(p: SpacePalette) {
    val w = size.width; val h = size.height
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x553A6FB0)), startY = h * 0.4f, endY = h))
    // A gliding helper with its dotted path.
    drawArc(
        p.text.copy(alpha = 0.5f), 200f, 120f, false, Offset(w * 0.08f, h * 0.18f), Size(w * 0.9f, h * 1.1f),
        style = Stroke(2f * density, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 12f))),
    )
    drawCircle(Color.White, 4.5f * density, Offset(w * 0.62f, h * 0.24f))
    drawCircle(Color.White.copy(alpha = 0.25f), 10f * density, Offset(w * 0.62f, h * 0.24f))
    // Rooftops.
    val roof = Path().apply {
        moveTo(0f, h)
        lineTo(0f, h * 0.78f); lineTo(w * 0.1f, h * 0.7f); lineTo(w * 0.2f, h * 0.78f); lineTo(w * 0.2f, h * 0.72f)
        lineTo(w * 0.3f, h * 0.72f); lineTo(w * 0.3f, h * 0.8f); lineTo(w * 0.42f, h * 0.68f); lineTo(w * 0.54f, h * 0.8f)
        lineTo(w * 0.6f, h * 0.8f); lineTo(w * 0.6f, h * 0.64f); lineTo(w * 0.68f, h * 0.64f); lineTo(w * 0.68f, h * 0.76f)
        lineTo(w * 0.8f, h * 0.7f); lineTo(w * 0.92f, h * 0.78f); lineTo(w, h * 0.74f); lineTo(w, h); close()
    }
    drawPath(roof, Color(0xFF0A1226))
    for ((x, y) in listOf(0.08f to 0.84f, 0.36f to 0.82f, 0.63f to 0.72f, 0.84f to 0.82f)) {
        drawRoundRect(p.accent.copy(alpha = 0.75f), Offset(w * x, h * y), Size(w * 0.03f, h * 0.05f), CornerRadius(2f * density))
    }
    drawStar(Offset(w * 0.2f, h * 0.22f), h * 0.035f, p.text.copy(alpha = 0.8f))
}
