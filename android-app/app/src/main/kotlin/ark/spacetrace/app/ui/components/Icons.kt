package ark.spacetrace.app.ui.components

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * Small two-tone icons drawn in code (no icon font, no image assets): a soft fill of the colour
 * under a solid line. Always shown next to words.
 */
object ArkIcons {
    private const val SOFT = 0.24f

    private fun DrawScope.line(w: Float) = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round)

    /** A crescent Moon and stars above a hill. */
    val sky: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        val hill = Path().apply {
            moveTo(0f, h * 0.92f)
            quadraticTo(w * 0.3f, h * 0.66f, w * 0.62f, h * 0.8f)
            quadraticTo(w * 0.84f, h * 0.7f, w, h * 0.78f)
            lineTo(w, h * 0.92f)
            close()
        }
        drawPath(hill, c.copy(alpha = SOFT))
        drawLine(c, Offset(w * 0.04f, h * 0.92f), Offset(w * 0.96f, h * 0.92f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
        val moon = Path.combine(
            PathOperation.Difference,
            Path().apply { addOval(Rect(Offset(w * 0.36f, h * 0.38f), w * 0.24f)) },
            Path().apply { addOval(Rect(Offset(w * 0.47f, h * 0.31f), w * 0.21f)) },
        )
        drawPath(moon, c)
        drawStar(Offset(w * 0.76f, h * 0.24f), w * 0.11f, c)
        drawStar(Offset(w * 0.62f, h * 0.56f), w * 0.06f, c)
        drawCircle(c, w * 0.035f, Offset(w * 0.86f, h * 0.5f))
    }

    /** Earth inside a dashed orbit with a small satellite on it (a ring through the planet would read as Saturn). */
    val earth: DrawScope.(Color) -> Unit = { c ->
        val w = size.width
        drawCircle(c, w * 0.42f, center, style = Stroke(w * 0.04f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 0.07f, w * 0.07f))))
        drawCircle(c.copy(alpha = SOFT), w * 0.24f, center)
        drawCircle(c, w * 0.24f, center, style = Stroke(w * 0.06f))
        drawOval(c, Offset(center.x - w * 0.16f, center.y - w * 0.13f), Size(w * 0.15f, w * 0.1f))
        drawOval(c, Offset(center.x + w * 0.02f, center.y + w * 0.03f), Size(w * 0.13f, w * 0.12f))
        val sat = Offset(center.x + w * 0.42f * 0.7071f, center.y - w * 0.42f * 0.7071f)
        drawRoundRect(c, Offset(sat.x - w * 0.065f, sat.y - w * 0.065f), Size(w * 0.13f, w * 0.13f), CornerRadius(w * 0.03f))
    }

    val satellite: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        for (x in listOf(w * 0.04f, w * 0.68f)) {
            drawRoundRect(c.copy(alpha = SOFT), Offset(x, h * 0.4f), Size(w * 0.28f, h * 0.2f), CornerRadius(w * 0.03f))
            drawRoundRect(c, Offset(x, h * 0.4f), Size(w * 0.28f, h * 0.2f), CornerRadius(w * 0.03f), style = line(w * 0.045f))
            drawLine(c, Offset(x + w * 0.14f, h * 0.4f), Offset(x + w * 0.14f, h * 0.6f), w * 0.035f)
        }
        drawRoundRect(c, Offset(w * 0.37f, h * 0.34f), Size(w * 0.26f, h * 0.32f), CornerRadius(w * 0.05f))
        drawLine(c, Offset(w * 0.32f, h * 0.5f), Offset(w * 0.37f, h * 0.5f), w * 0.045f)
        drawLine(c, Offset(w * 0.63f, h * 0.5f), Offset(w * 0.68f, h * 0.5f), w * 0.045f)
        drawLine(c, Offset(w * 0.5f, h * 0.34f), Offset(w * 0.5f, h * 0.2f), w * 0.045f, cap = StrokeCap.Round)
        drawCircle(c, w * 0.06f, Offset(w * 0.5f, h * 0.15f))
    }

    val journal: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        drawRoundRect(c.copy(alpha = SOFT), Offset(w * 0.18f, h * 0.1f), Size(w * 0.64f, h * 0.8f), CornerRadius(w * 0.08f))
        drawRoundRect(c, Offset(w * 0.18f, h * 0.1f), Size(w * 0.64f, h * 0.8f), CornerRadius(w * 0.08f), style = line(w * 0.06f))
        for (i in 0..2) drawLine(c, Offset(w * 0.32f, h * (0.36f + i * 0.15f)), Offset(w * (if (i == 2) 0.54f else 0.66f), h * (0.36f + i * 0.15f)), w * 0.05f, cap = StrokeCap.Round)
        drawStar(Offset(w * 0.76f, h * 0.16f), w * 0.14f, c)
    }

    val search: DrawScope.(Color) -> Unit = { c ->
        val w = size.width
        drawCircle(c.copy(alpha = SOFT), w * 0.26f, Offset(w * 0.42f, w * 0.42f))
        drawCircle(c, w * 0.26f, Offset(w * 0.42f, w * 0.42f), style = Stroke(w * 0.08f))
        drawLine(c, Offset(w * 0.63f, w * 0.63f), Offset(w * 0.86f, w * 0.86f), w * 0.11f, cap = StrokeCap.Round)
    }

    val book: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        val left = Path().apply { moveTo(w * 0.5f, h * 0.25f); quadraticTo(w * 0.3f, h * 0.15f, w * 0.08f, h * 0.2f); lineTo(w * 0.08f, h * 0.82f); quadraticTo(w * 0.3f, h * 0.77f, w * 0.5f, h * 0.86f); close() }
        val right = Path().apply { moveTo(w * 0.5f, h * 0.25f); quadraticTo(w * 0.7f, h * 0.15f, w * 0.92f, h * 0.2f); lineTo(w * 0.92f, h * 0.82f); quadraticTo(w * 0.7f, h * 0.77f, w * 0.5f, h * 0.86f); close() }
        drawPath(left, c.copy(alpha = SOFT)); drawPath(right, c.copy(alpha = SOFT))
        drawPath(left, c, style = line(w * 0.06f)); drawPath(right, c, style = line(w * 0.06f))
    }

    val chevronLeft: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        val p = Path().apply { moveTo(w * 0.62f, h * 0.2f); lineTo(w * 0.32f, h * 0.5f); lineTo(w * 0.62f, h * 0.8f) }
        drawPath(p, c, style = line(w * 0.13f))
    }

    val chevronRight: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        val p = Path().apply { moveTo(w * 0.38f, h * 0.2f); lineTo(w * 0.68f, h * 0.5f); lineTo(w * 0.38f, h * 0.8f) }
        drawPath(p, c, style = line(w * 0.13f))
    }

    val lock: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        drawArc(c, 180f, 180f, false, Offset(w * 0.3f, h * 0.12f), Size(w * 0.4f, h * 0.44f), style = line(w * 0.1f))
        drawLine(c, Offset(w * 0.3f, h * 0.34f), Offset(w * 0.3f, h * 0.45f), w * 0.1f)
        drawLine(c, Offset(w * 0.7f, h * 0.34f), Offset(w * 0.7f, h * 0.45f), w * 0.1f)
        drawRoundRect(c, Offset(w * 0.18f, h * 0.44f), Size(w * 0.64f, h * 0.46f), CornerRadius(w * 0.1f))
    }

    val clock: DrawScope.(Color) -> Unit = { c ->
        val w = size.width
        drawCircle(c.copy(alpha = SOFT), w * 0.4f, center)
        drawCircle(c, w * 0.4f, center, style = Stroke(w * 0.09f))
        drawLine(c, center, Offset(center.x, center.y - w * 0.22f), w * 0.09f, cap = StrokeCap.Round)
        drawLine(c, center, Offset(center.x + w * 0.16f, center.y + w * 0.08f), w * 0.09f, cap = StrokeCap.Round)
    }

    val check: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        val p = Path().apply { moveTo(w * 0.2f, h * 0.52f); lineTo(w * 0.42f, h * 0.72f); lineTo(w * 0.8f, h * 0.3f) }
        drawPath(p, c, style = line(w * 0.14f))
    }

    val flask: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        val body = Path().apply {
            moveTo(w * 0.4f, h * 0.12f); lineTo(w * 0.4f, h * 0.4f); lineTo(w * 0.16f, h * 0.82f)
            quadraticTo(w * 0.14f, h * 0.9f, w * 0.24f, h * 0.9f); lineTo(w * 0.76f, h * 0.9f)
            quadraticTo(w * 0.86f, h * 0.9f, w * 0.84f, h * 0.82f); lineTo(w * 0.6f, h * 0.4f); lineTo(w * 0.6f, h * 0.12f)
        }
        val liquid = Path().apply {
            moveTo(w * 0.28f, h * 0.62f); lineTo(w * 0.72f, h * 0.62f); lineTo(w * 0.84f, h * 0.82f)
            quadraticTo(w * 0.86f, h * 0.9f, w * 0.76f, h * 0.9f); lineTo(w * 0.24f, h * 0.9f)
            quadraticTo(w * 0.14f, h * 0.9f, w * 0.16f, h * 0.82f); close()
        }
        drawPath(liquid, c.copy(alpha = 0.5f))
        drawPath(body, c, style = line(w * 0.07f))
        drawLine(c, Offset(w * 0.32f, h * 0.12f), Offset(w * 0.68f, h * 0.12f), w * 0.08f, cap = StrokeCap.Round)
        drawCircle(c, w * 0.05f, Offset(w * 0.46f, h * 0.74f))
        drawCircle(c, w * 0.035f, Offset(w * 0.58f, h * 0.68f))
    }

    val rocket: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        val body = Path().apply {
            moveTo(w * 0.5f, h * 0.06f)
            quadraticTo(w * 0.72f, h * 0.26f, w * 0.66f, h * 0.66f)
            lineTo(w * 0.34f, h * 0.66f)
            quadraticTo(w * 0.28f, h * 0.26f, w * 0.5f, h * 0.06f)
            close()
        }
        val fins = Path().apply {
            moveTo(w * 0.35f, h * 0.48f); lineTo(w * 0.18f, h * 0.7f); lineTo(w * 0.36f, h * 0.66f); close()
            moveTo(w * 0.65f, h * 0.48f); lineTo(w * 0.82f, h * 0.7f); lineTo(w * 0.64f, h * 0.66f); close()
        }
        drawPath(fins, c)
        drawPath(body, c.copy(alpha = SOFT))
        drawPath(body, c, style = line(w * 0.06f))
        drawCircle(c, w * 0.07f, Offset(w * 0.5f, h * 0.34f))
        val flame = Path().apply { moveTo(w * 0.4f, h * 0.7f); quadraticTo(w * 0.5f, h * 1.0f, w * 0.6f, h * 0.7f); close() }
        drawPath(flame, c.copy(alpha = 0.6f))
    }

    val pin: DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        val p = Path().apply {
            moveTo(w * 0.5f, h * 0.92f)
            cubicTo(w * 0.12f, h * 0.5f, w * 0.16f, h * 0.08f, w * 0.5f, h * 0.08f)
            cubicTo(w * 0.84f, h * 0.08f, w * 0.88f, h * 0.5f, w * 0.5f, h * 0.92f)
            close()
        }
        drawPath(p, c)
        drawCircle(Color.Black.copy(alpha = 0.35f), w * 0.12f, Offset(w * 0.5f, h * 0.38f))
    }

    val info: DrawScope.(Color) -> Unit = { c ->
        val w = size.width
        drawCircle(c.copy(alpha = SOFT), w * 0.42f, center)
        drawCircle(c, w * 0.42f, center, style = Stroke(w * 0.08f))
        drawCircle(c, w * 0.06f, Offset(center.x, center.y - w * 0.2f))
        drawLine(c, Offset(center.x, center.y - w * 0.04f), Offset(center.x, center.y + w * 0.22f), w * 0.1f, cap = StrokeCap.Round)
    }

    /** A speaker, with sound waves when [waves] is on. */
    fun speaker(waves: Boolean): DrawScope.(Color) -> Unit = { c ->
        val w = size.width; val h = size.height
        val body = Path().apply {
            moveTo(w * 0.1f, h * 0.38f); lineTo(w * 0.3f, h * 0.38f); lineTo(w * 0.52f, h * 0.18f)
            lineTo(w * 0.52f, h * 0.82f); lineTo(w * 0.3f, h * 0.62f); lineTo(w * 0.1f, h * 0.62f); close()
        }
        drawPath(body, c)
        drawPath(body, c, style = line(w * 0.05f))
        for (i in 1..(if (waves) 2 else 1)) {
            val r = w * (0.16f + 0.16f * i)
            drawArc(c, -45f, 90f, false, Offset(w * 0.5f - r, h / 2 - r), Size(r * 2, r * 2), style = line(w * 0.08f))
        }
    }

    val sparkle: DrawScope.(Color) -> Unit = { c ->
        drawSparkle(center, size.minDimension * 0.45f, c)
        drawSparkle(Offset(size.width * 0.85f, size.height * 0.18f), size.minDimension * 0.14f, c)
    }
}
