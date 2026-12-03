package ark.spacetrace.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ark.spacetrace.app.ui.LocalReducedMotion
import ark.spacetrace.app.ui.theme.LocalSpace
import kotlin.math.PI
import kotlin.math.sin

/**
 * Pip, the app's original explorer mascot: a round little traveller with a visor face, a star
 * antenna, mittens and a coral scarf. States: "wave", "cheer", "think".
 *
 * Pip floats gently and the waving hand moves, unless reduced motion is on (then Pip is still).
 * In the night theme Pip is drawn dimmer, like everything else. A null [description] makes Pip
 * decorative (nothing for a screen reader), for when words beside Pip already say everything.
 */
@Composable
fun Pip(modifier: Modifier = Modifier, state: String = "wave", description: String? = "Pip the explorer, waving") {
    val p = LocalSpace.current
    val phase by pipPhase(LocalReducedMotion.current)
    val described = if (description != null) Modifier.semantics { contentDescription = description } else Modifier
    Canvas(modifier.graphicsLayer { alpha = if (p.isNight) 0.72f else 1f }.then(described)) {
        drawPip(state, phase)
    }
}

@Composable
private fun pipPhase(reduced: Boolean): State<Float> =
    if (reduced) remember { mutableFloatStateOf(0.25f) }
    else rememberInfiniteTransition(label = "pip").animateFloat(0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "phase")

private val PipBody = Color(0xFFFFC94D)
private val PipBodyLight = Color(0xFFFFE39A)
private val PipBodyDark = Color(0xFFE59E2E)
private val PipRim = Color(0xFFC98421)
private val PipVisorTop = Color(0xFF2C7F96)
private val PipVisorBottom = Color(0xFF0F3A4D)
private val PipFace = Color(0xFFFFF4E0)
private val PipScarf = Color(0xFFFF9A76)
private val PipScarfDark = Color(0xFFE27858)
private val PipCheek = Color(0xFFFF8C7A)
private val PipBadge = Color(0xFF5ED6C9)

/**
 * Draws Pip in the middle of the canvas. [phase] runs 0..1 and drives the float and the wave; a
 * fixed phase gives a still picture.
 */
fun DrawScope.drawPip(state: String, phase: Float = 0.25f) {
    val k = size.minDimension / 100f
    val ox = (size.width - 100f * k) / 2f
    val oy = (size.height - 100f * k) / 2f
    fun o(x: Float, y: Float) = Offset(ox + x * k, oy + y * k)
    fun sz(w: Float, h: Float) = Size(w * k, h * k)

    val bob = sin(2 * PI * phase).toFloat()
    val waveDeg = sin(4 * PI * phase).toFloat() * 14f

    // Shadow on the "ground": smaller when Pip floats up.
    val shadowW = 40f - bob * 4f
    drawOval(Color.Black.copy(alpha = 0.22f), o(50f - shadowW / 2, 92f), sz(shadowW, 6f))

    translate(top = -bob * 2.2f * k) {
        val bodyC = o(50f, 58f)
        val bodyR = 28f * k

        // Antenna with a star on top.
        drawLine(PipRim, o(53f, 31f), o(60f, 15f), strokeWidth = 2.6f * k, cap = StrokeCap.Round)
        drawStar(o(61f, 11.5f), 7f * k, PipFace)

        // Arms behind the body (except the thinking hand, which comes in front).
        fun arm(shoulder: Offset, hand: Offset) {
            drawLine(PipBodyDark, shoulder, hand, strokeWidth = 7.5f * k, cap = StrokeCap.Round)
            drawCircle(PipFace, 5.6f * k, hand)
            drawCircle(Color(0xFFE8DCC6), 5.6f * k, hand, style = Stroke(1.2f * k))
        }
        val leftShoulder = o(28f, 62f)
        val rightShoulder = o(72f, 62f)
        when (state) {
            "cheer" -> {
                arm(leftShoulder, o(13f, 35f + bob * 1.5f))
                arm(rightShoulder, o(87f, 35f - bob * 1.5f))
            }
            "think" -> arm(leftShoulder, o(15f, 80f))
            else -> {
                arm(leftShoulder, o(15f, 80f))
                rotate(waveDeg, rightShoulder) { arm(rightShoulder, o(88f, 34f)) }
            }
        }

        // Body: a lit round shape, light from the upper left.
        drawCircle(
            Brush.radialGradient(listOf(PipBodyLight, PipBody, PipBodyDark), center = o(40f, 44f), radius = 40f * k),
            bodyR, bodyC,
        )

        // Scarf: a band that follows the body, a knot and a tail.
        val bodyPath = Path().apply { addOval(androidx.compose.ui.geometry.Rect(bodyC, bodyR)) }
        clipPath(bodyPath) {
            drawRect(PipScarf, o(20f, 67.5f), sz(60f, 8f))
            drawRect(PipScarfDark, o(20f, 74f), sz(60f, 1.5f))
        }
        val tail = Path().apply {
            moveTo(ox + 63f * k, oy + 71f * k)
            quadraticTo(ox + 70f * k, oy + 80f * k, ox + 70f * k, oy + 90f * k)
            lineTo(ox + 77f * k, oy + 88f * k)
            quadraticTo(ox + 75f * k, oy + 79f * k, ox + 69f * k, oy + 70f * k)
            close()
        }
        drawPath(tail, PipScarf)
        drawLine(PipScarfDark, o(71f, 86f), o(76.5f, 84.5f), strokeWidth = 1.4f * k)
        drawCircle(PipScarfDark, 4.4f * k, o(65f, 71.5f))
        drawCircle(PipScarf, 3.6f * k, o(65f, 71f))

        // Explorer badge.
        drawStar(o(42f, 80f), 3.6f * k, PipBadge)

        // Visor: a rounded dark screen with a glossy highlight.
        val visorTl = o(30.5f, 39f)
        val visorSize = sz(39f, 26f)
        drawRoundRect(PipRim, o(29.5f, 38f), sz(41f, 28f), CornerRadius(14f * k))
        drawRoundRect(Brush.verticalGradient(listOf(PipVisorTop, PipVisorBottom), startY = visorTl.y, endY = visorTl.y + visorSize.height), visorTl, visorSize, CornerRadius(13f * k))
        drawRoundRect(Color.White.copy(alpha = 0.42f), o(34.5f, 42f), sz(9f, 3f), CornerRadius(1.5f * k))
        drawCircle(Color.White.copy(alpha = 0.36f), 1.3f * k, o(46f, 43.5f))

        // Face on the visor.
        when (state) {
            "cheer" -> {
                drawArc(PipFace, 200f, 140f, false, o(39.5f, 49f), sz(7f, 6f), style = Stroke(2.2f * k, cap = StrokeCap.Round))
                drawArc(PipFace, 200f, 140f, false, o(53.5f, 49f), sz(7f, 6f), style = Stroke(2.2f * k, cap = StrokeCap.Round))
                drawArc(PipScarf, 0f, 180f, true, o(45f, 54.5f), sz(10f, 7f))
            }
            "think" -> {
                drawOval(PipFace, o(42.5f, 48f), sz(5f, 6.5f))
                drawOval(PipFace, o(55.5f, 48f), sz(5f, 6.5f))
                drawLine(PipFace, o(48f, 59f), o(53f, 58f), strokeWidth = 2f * k, cap = StrokeCap.Round)
            }
            else -> {
                drawOval(PipFace, o(40.5f, 48.5f), sz(5.5f, 7.5f))
                drawOval(PipFace, o(54f, 48.5f), sz(5.5f, 7.5f))
                drawArc(PipFace, 20f, 140f, false, o(45.5f, 53.5f), sz(9f, 6f), style = Stroke(2f * k, cap = StrokeCap.Round))
            }
        }
        drawCircle(PipCheek.copy(alpha = 0.55f), 2.6f * k, o(37f, 58.5f))
        drawCircle(PipCheek.copy(alpha = 0.55f), 2.6f * k, o(63f, 58.5f))

        if (state == "think") {
            // Hand to the chin, in front of the body, and thought bubbles.
            drawLine(PipBodyDark, rightShoulder, o(60f, 77f), strokeWidth = 7.5f * k, cap = StrokeCap.Round)
            drawCircle(PipFace, 5.6f * k, o(58f, 74f))
            drawCircle(Color(0xFFE8DCC6), 5.6f * k, o(58f, 74f), style = Stroke(1.2f * k))
            drawCircle(PipFace.copy(alpha = 0.9f), 2.4f * k, o(78f, 33f))
            drawCircle(PipFace.copy(alpha = 0.9f), 3.4f * k, o(84f, 25f))
            drawCircle(PipFace.copy(alpha = 0.9f), 5f * k, o(91f, 15f))
        }
        if (state == "cheer") {
            drawSparkle(o(8f, 22f), 4.5f * k, PipBody)
            drawSparkle(o(93f, 22f), 4.5f * k, PipBadge)
        }
    }
}

/** A four-pointed sparkle. */
fun DrawScope.drawSparkle(center: Offset, radius: Float, color: Color) {
    val r2 = radius * 0.28f
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        quadraticTo(center.x + r2, center.y - r2, center.x + radius, center.y)
        quadraticTo(center.x + r2, center.y + r2, center.x, center.y + radius)
        quadraticTo(center.x - r2, center.y + r2, center.x - radius, center.y)
        quadraticTo(center.x - r2, center.y - r2, center.x, center.y - radius)
        close()
    }
    drawPath(path, color)
}
