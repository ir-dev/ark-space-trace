package ark.spacetrace.app.ui.illustrations

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// Lessons 5–9, 11 and 12: satellite jobs, inside a satellite, power and shadow, talking across
// space, navigation, pointing, the space station.

// ------------------------------------------------------------------------------- small icons

private fun Pic.iconCloud(x: Float, y: Float, s: Float, c: Color) = cloud(x, y + s * 0.2f, s * 2f, c, 1f)

private fun Pic.iconPhone(x: Float, y: Float, s: Float, c: Color) {
    drawRoundRect(c, o(x - s * 0.5f, y - s * 0.85f), sz(s, s * 1.7f), CornerRadius(d(s * 0.2f)))
    drawRoundRect(Color(0xFF1B2440), o(x - s * 0.36f, y - s * 0.65f), sz(s * 0.72f, s * 1.15f), CornerRadius(d(s * 0.1f)))
}

private fun Pic.iconPin(x: Float, y: Float, s: Float, c: Color) {
    val path = Path().apply {
        moveTo(d(x), d(y + s))
        quadraticTo(d(x - s * 0.9f), d(y - s * 0.1f), d(x - s * 0.7f), d(y - s * 0.5f))
        quadraticTo(d(x), d(y - s * 1.5f), d(x + s * 0.7f), d(y - s * 0.5f))
        quadraticTo(d(x + s * 0.9f), d(y - s * 0.1f), d(x), d(y + s))
        close()
    }
    drawPath(path, c)
    drawCircle(Color(0xFF1B2440), d(s * 0.28f), o(x, y - s * 0.45f))
}

private fun Pic.iconTree(x: Float, y: Float, s: Float, c: Color) {
    line(x, y + s, x, y, Color(0xFF9A7650), s * 0.3f)
    val path = Path().apply {
        moveTo(d(x), d(y - s * 1.1f)); lineTo(d(x + s * 0.8f), d(y + s * 0.3f)); lineTo(d(x - s * 0.8f), d(y + s * 0.3f)); close()
    }
    drawPath(path, c)
}

/** A round badge holding a job icon. */
private fun Pic.jobBadge(job: String, x: Float, y: Float, on: Boolean, color: Color) {
    val a = if (on) 1f else 0.4f
    drawCircle(p.surfaceHigh.copy(alpha = 0.95f * a), d(4.6f), o(x, y))
    drawCircle(color.copy(alpha = a), d(4.6f), o(x, y), style = Stroke(d(0.7f)))
    val c = p.text.copy(alpha = a)
    when (job) {
        "weather" -> iconCloud(x, y, 2.2f, c)
        "communications" -> iconPhone(x, y, 2.4f, c)
        "navigation" -> iconPin(x, y, 2.4f, Ink.red.copy(alpha = a))
        "science" -> star(x, y, 3f, Ink.gold.copy(alpha = a))
        else -> iconTree(x, y, 2.4f, Ink.green.copy(alpha = a))
    }
}

// ------------------------------------------------------------------------------- satellite-jobs

private data class Job(val key: String, val name: String, val sat: Offset, val badge: Offset, val anchor: Anchor)

internal fun Pic.drawSatelliteJobs(state: String) {
    stars(71)
    val cx = 80f
    val cy = 60f
    val er = 21f
    val jobs = listOf(
        Job("navigation", "Finding the way", Offset(44f, 60f), Offset(35f, 60f), Anchor.BELOW),
        Job("communications", "Calls and TV", fromTop(cx, cy, 36f, -45f), fromTop(cx, cy, 45f, -45f), Anchor.LEFT_OF),
        Job("science", "Science", Offset(80f, 24f), Offset(80f, 14f), Anchor.RIGHT_OF),
        Job("earth-observation", "Watching Earth", fromTop(cx, cy, 36f, 45f), fromTop(cx, cy, 45f, 45f), Anchor.RIGHT_OF),
        Job("weather", "Weather", Offset(116f, 60f), Offset(125f, 60f), Anchor.BELOW),
    )
    val chosen = state.takeIf { it != "all" }
    globe(cx, cy, er, spin = 0.5f, equator = true)
    val hl = p.accent
    // What the chosen job does, drawn under the satellites.
    when (chosen) {
        "weather" -> {
            // A satellite above the equator sees the disc up to its tangent points: the far north
            // and south are at the edge of its view.
            val s = jobs.last().sat
            val dist = s.x - cx
            val a = acos(er / dist)
            val t1 = Offset(cx + er * cos(a), cy - er * sin(a))
            val t2 = Offset(cx + er * cos(a), cy + er * sin(a))
            val cone = Path().apply { moveTo(d(s.x), d(s.y)); lineTo(d(t1.x), d(t1.y)); lineTo(d(t2.x), d(t2.y)); close() }
            drawPath(cone, hl.copy(alpha = 0.14f))
            line(s.x, s.y, t1.x, t1.y, hl, 0.8f, dash = 1.2f)
            line(s.x, s.y, t2.x, t2.y, hl, 0.8f, dash = 1.2f)
            // A storm swirl below the satellite.
            for (k in 0..2) drawArc(Color.White.copy(alpha = 0.85f), k * 120f, 200f, false, o(91f - 2.4f - k, 58f - 2.4f - k), sz(4.8f + 2 * k, 4.8f + 2 * k), style = Stroke(d(0.9f), cap = StrokeCap.Round))
            label("Edge of its view", t1.x, t1.y - 2f, Anchor.ABOVE, size = 4.6f)
        }
        "communications" -> {
            val s = jobs[1].sat
            val a = fromTop(cx, cy, er, -75f)
            val b = fromTop(cx, cy, er, -12f)
            radioWaves(a.x, a.y, s.x, s.y, hl, 2)
            radioWaves(s.x, s.y, b.x, b.y, hl, 2)
            drawCircle(Ink.white, d(1.1f), o(a.x, a.y)); drawCircle(Ink.white, d(1.1f), o(b.x, b.y))
        }
        "navigation" -> {
            val s = jobs[0].sat
            val pin = fromTop(cx, cy, er - 2f, -62f)
            radioWaves(s.x, s.y, pin.x, pin.y, hl, 2)
            iconPin(pin.x, pin.y - 1f, 2.2f, Ink.red)
        }
        "science" -> {
            val s = jobs[2].sat
            line(s.x - 2f, s.y - 3f, 54f, 8f, hl, 0.8f, dash = 1.2f)
            line(s.x + 2f, s.y - 3f, 62f, 4f, hl, 0.8f, dash = 1.2f)
            star(56f, 6f, 2.6f, Ink.gold)
            drawSparkleAt(48f, 12f, 1.6f, p.accent4)
        }
        "earth-observation" -> {
            val s = jobs[3].sat
            val a = fromTop(cx, cy, er, 33f)
            val b = fromTop(cx, cy, er, 42f)
            val wedge = Path().apply { moveTo(d(s.x), d(s.y)); lineTo(d(a.x), d(a.y)); lineTo(d(b.x), d(b.y)); close() }
            drawPath(wedge, hl.copy(alpha = 0.2f))
            drawArc(hl, -90f + 33f, 9f, false, o(cx - er, cy - er), sz(2 * er, 2 * er), style = Stroke(d(1.6f), cap = StrokeCap.Round))
        }
    }
    for (j in jobs) {
        val on = chosen == null || chosen == j.key
        if (chosen == j.key) highlight(j.sat.x, j.sat.y, 6.5f, hl)
        sat(j.sat.x, j.sat.y, 1.9f, if (chosen == j.key) hl else p.accent2, dim = !on)
        jobBadge(j.key, j.badge.x, j.badge.y, on, if (chosen == j.key) hl else p.accent2)
        if (on) label(j.name, j.badge.x, j.badge.y, j.anchor, color = if (chosen == j.key) hl else p.text, size = if (chosen == null) 4.6f else 5.4f, gap = 5f)
    }
}

private fun Pic.drawSparkleAt(x: Float, y: Float, r: Float, c: Color) {
    line(x - r, y, x + r, y, c, 0.6f)
    line(x, y - r, x, y + r, c, 0.6f)
}

// ------------------------------------------------------------------------------- satellite-cutaway

/** A generic satellite with its front wall cut away. Not any particular real spacecraft. */
internal fun Pic.drawCutaway(state: String) {
    stars(81)
    val hl = p.accent
    val arrays = state == "solar-arrays"
    val prop = state == "propulsion"
    val all = state == "all"
    val bx = 64f; val by = 28f; val bw = 32f; val bh = 46f
    // Solar arrays.
    for (x0 in listOf(24f, 102f)) {
        drawRoundRect(Ink.panel, o(x0, 46f), sz(34f, 10f), CornerRadius(d(1f)))
        for (k in 1..5) line(x0 + k * 34f / 6f, 46f, x0 + k * 34f / 6f, 56f, Ink.panelLine.copy(alpha = 0.8f), 0.4f)
        line(x0, 51f, x0 + 34f, 51f, Ink.panelLine.copy(alpha = 0.8f), 0.4f)
        if (arrays) drawRoundRect(hl, o(x0 - 1f, 45f), sz(36f, 12f), CornerRadius(d(1.5f)), style = Stroke(d(1.1f)))
    }
    line(58f, 51f, bx, 51f, Ink.metal, 1.2f)
    line(bx + bw, 51f, 102f, 51f, Ink.metal, 1.2f)
    // Dish antenna on top.
    line(80f, by, 80f, 22f, Ink.metal, 1f)
    drawArc(Ink.white, 0f, 180f, true, o(72f, 14f), sz(16f, 9f))
    drawArc(Ink.metalDark, 0f, 180f, false, o(72f, 14f), sz(16f, 9f), style = Stroke(d(0.5f)))
    // The bus: outer walls, gold thermal blanket on the left edge, white radiator on the right.
    drawRoundRect(Color(0xFF26324F), o(bx, by), sz(bw, bh), CornerRadius(d(2f)))
    drawRect(Ink.gold, o(bx - 1.6f, by + 1f), sz(1.8f, bh - 2f))
    for (k in 0..7) line(bx - 1.6f, by + 3f + k * 5.5f, bx + 0.2f, by + 4.5f + k * 5.5f, Ink.goldDark, 0.4f)
    drawRect(Ink.white, o(bx + bw - 0.2f, by + 4f), sz(1.8f, bh - 8f))
    for (k in 0..5) line(bx + bw - 0.2f, by + 7f + k * 6f, bx + bw + 1.6f, by + 7f + k * 6f, Ink.metalDark, 0.4f)
    drawRoundRect(Ink.metal, o(bx, by), sz(bw, bh), CornerRadius(d(2f)), style = Stroke(d(0.9f)))
    // Inside: battery, computer, reaction wheel, fuel tank, camera.
    drawRoundRect(Color(0xFF2E4A3A), o(67f, 31f), sz(11f, 9f), CornerRadius(d(1f)))
    for (k in 0..2) drawRoundRect(Ink.green, o(68.2f + k * 3.4f, 32.5f), sz(2.6f, 6f), CornerRadius(d(0.5f)))
    drawRoundRect(Color(0xFF3B3F55), o(82f, 31f), sz(11f, 9f), CornerRadius(d(1f)))
    drawRoundRect(p.accent4, o(84.5f, 33f), sz(6f, 5f), CornerRadius(d(0.6f)))
    for (k in 0..3) { line(85.5f + k * 1.4f, 32f, 85.5f + k * 1.4f, 33f, Ink.metal, 0.3f); line(85.5f + k * 1.4f, 38f, 85.5f + k * 1.4f, 39f, Ink.metal, 0.3f) }
    drawCircle(Ink.metalDark, d(4.4f), o(72f, 51f))
    drawCircle(Ink.metal, d(4.4f), o(72f, 51f), style = Stroke(d(0.6f)))
    for (k in 0..3) { val a = k * 45f; val q = polar(72f, 51f, 4f, a); val r = polar(72f, 51f, 4f, a + 180f); line(q.x, q.y, r.x, r.y, Ink.metal, 0.4f) }
    drawCircle(Ink.white, d(1f), o(72f, 51f))
    drawRoundRect(Color(0xFFB9C2D6), o(83f, 45.5f), sz(9f, 13f), CornerRadius(d(4.5f)))
    drawRoundRect(Ink.metalDark, o(83f, 45.5f), sz(9f, 13f), CornerRadius(d(4.5f)), style = Stroke(d(0.5f)))
    line(87.5f, 58.5f, 87.5f, 74f, Ink.metalDark, 0.5f, dash = 0.8f)
    drawRoundRect(Color(0xFF3B3F55), o(75f, 63f), sz(10f, 8f), CornerRadius(d(1f)))
    drawRect(Ink.metalDark, o(77f, 71f), sz(6f, 4f))
    drawCircle(Color(0xFF2C7F96), d(2.6f), o(80f, 77f))
    drawCircle(Color.White.copy(alpha = 0.5f), d(0.8f), o(79.2f, 76.2f))
    // Small thrusters at the bottom corners.
    for ((x, dir) in listOf(66f to -1f, 94f to 1f)) {
        val noz = Path().apply {
            moveTo(d(x - 1f), d(by + bh)); lineTo(d(x + 1f), d(by + bh))
            lineTo(d(x + 1.6f + dir * 0.8f), d(by + bh + 3.5f)); lineTo(d(x - 1.6f + dir * 0.8f), d(by + bh + 3.5f)); close()
        }
        drawPath(noz, Ink.metalDark)
    }
    if (prop) {
        drawRoundRect(hl, o(82f, 44.5f), sz(11f, 15f), CornerRadius(d(5.5f)), style = Stroke(d(1.1f)))
        highlight(66f, by + bh + 2f, 4f, hl)
        highlight(94f, by + bh + 2f, 4f, hl)
    }
    fun tag(text: String, lx: Float, ly: Float, tx: Float, ty: Float, right: Boolean, color: Color = p.text) {
        line(lx, ly, tx, ty, color.copy(alpha = 0.7f), 0.45f)
        drawCircle(color, d(0.8f), o(tx, ty))
        label(text, lx, ly, if (right) Anchor.RIGHT_OF else Anchor.LEFT_OF, color, size = 4.6f, gap = 0.6f)
    }
    when {
        all -> {
            tag("Antenna", 100f, 11f, 86f, 17f, true)
            tag("Computer", 112f, 24f, 92f, 35f, true)
            tag("Thrusters", 112f, 72f, 95f, 77f, true)
            tag("Payload", 112f, 86f, 83f, 77f, true)
            tag("Battery", 48f, 22f, 68f, 35f, false)
            tag("Heat control", 48f, 36f, 63.4f, 40f, false)
            tag("Pointing", 48f, 76f, 70f, 54f, false)
            tag("Bus", 48f, 88f, 65f, 71f, false)
            label("Solar array", 41f, 57f, Anchor.BELOW, size = 4.6f, gap = 1.2f)
        }
        arrays -> {
            label("Solar arrays", 80f, 88f, color = hl)
            line(70f, 86f, 44f, 57f, hl, 0.5f)
            line(90f, 86f, 116f, 57f, hl, 0.5f)
        }
        prop -> {
            tag("Fuel tank", 112f, 48f, 92f, 51f, true, hl)
            tag("Thrusters", 112f, 78f, 95f, 78f, true, hl)
            label("Optional: not every satellite has these", 80f, 6f, color = hl, size = 4.8f)
        }
    }
}

// ------------------------------------------------------------------------------- sun-shadow

/**
 * Seen from above the orbit: the Sun far to the left, parallel sunlight, Earth's shadow a band of
 * Earth's own width behind it (a simple cylinder shadow). The satellite goes round anticlockwise.
 */
internal fun Pic.drawSunShadow(state: String) {
    stars(91)
    val cx = 74f
    val cy = 50f
    val er = 16f
    val orbit = 33f
    // Shadow band behind Earth.
    drawRect(
        Brush.horizontalGradient(listOf(Ink.night.copy(alpha = 0.85f), Ink.night.copy(alpha = 0.55f)), startX = d(cx), endX = size.width),
        o(cx, cy - er), sz(wu - cx, 2 * er),
    )
    line(cx, cy - er, wu, cy - er, p.textMuted.copy(alpha = 0.5f), 0.4f, dash = 1f)
    line(cx, cy + er, wu, cy + er, p.textMuted.copy(alpha = 0.5f), 0.4f, dash = 1f)
    sun(6f, cy, 10f, rays = false)
    for (y in listOf(30f, 38f, 62f, 70f)) arrow(20f, y, 44f, y, Ink.sun.copy(alpha = 0.6f), 0.6f, 2f)
    label("Sunlight", 30f, 22f, color = Ink.sun, size = 4.6f)
    dashedCircle(cx, cy, orbit, p.text.copy(alpha = 0.45f), 0.7f, 1.6f)
    arcArrow(cx, cy, orbit, 150f, -30f, p.text.copy(alpha = 0.7f), 0.9f, 2.6f)
    arcArrow(cx, cy, orbit, -150f, -30f, p.text.copy(alpha = 0.7f), 0.9f, 2.6f)
    globe(cx, cy, er, spin = 0.8f, nightDeg = 0f, nightAmount = 0.85f)
    label("Earth's shadow", 140f, cy, size = 4.6f, color = p.textMuted)
    val deg = when (state) {
        "sunlit" -> 180f
        "entering" -> 29f
        "eclipse" -> 0f
        else -> -29f
    }
    val s = polar(cx, cy, orbit, deg)
    val lit = state == "sunlit" || state == "leaving"
    if (state == "sunlit") for (y in listOf(s.y - 2f, s.y + 2f)) line(s.x - 12f, y, s.x - 5f, y, Ink.sun.copy(alpha = 0.7f), 0.6f)
    if (state == "leaving") {
        drawCircle(Brush.radialGradient(listOf(Ink.sun.copy(alpha = 0.8f), Color.Transparent), center = o(s.x - 2.5f, s.y), radius = d(5f)), d(5f), o(s.x - 2.5f, s.y))
    }
    sat(s.x, s.y, 2.2f, if (lit) p.accent else p.textMuted, rotDeg = 90f, lit = lit || state == "entering")
    // The satellite's lights stay on in the shadow: batteries power it.
    if (!lit) drawCircle(Ink.green, d(0.7f), o(s.x, s.y))
    val meterX = if (state == "sunlit") s.x - 3f else s.x + 6f
    val meterY = if (state == "sunlit") s.y - 22f else if (state == "leaving") s.y - 15f else s.y + 5f
    batteryMeter(meterX, meterY, when (state) { "sunlit" -> 0.75f; "entering" -> 0.8f; "eclipse" -> 0.5f; else -> 0.4f }, charging = lit)
    val text = when (state) {
        "sunlit" -> "In sunlight: the battery charges"
        "entering" -> "Slipping into Earth's shadow"
        "eclipse" -> "In the shadow: batteries keep it working"
        else -> "Out of the shadow: sunrise!"
    }
    label(text, 80f, 7f, color = if (lit) p.accent else p.text)
}

// ------------------------------------------------------------------------------- reaction-wheel

/**
 * A cartoon satellite with a heavy wheel inside. [wheelSweep] > 0 draws a clockwise arrow on the
 * wheel (< 0 anticlockwise); [bodySweep] the same around the whole satellite.
 */
private fun Pic.wheelSat(
    cx: Float, cy: Float, k: Float, rotDeg: Float,
    panelsEdgeOn: Boolean = false, wheelSweep: Float = 0f, bodySweep: Float = 0f,
    wheelColor: Color = p.accent, bodyColor: Color = p.accent2,
) {
    turn(rotDeg, o(cx, cy)) {
        for (side in listOf(-1f, 1f)) {
            val x0 = if (side < 0) cx - k * 40f else cx + k * 16f
            line(cx + side * k * 13f, cy, cx + side * k * 16f, cy, Ink.metal, k * 1.4f)
            if (panelsEdgeOn) {
                drawRoundRect(Ink.panel, o(x0, cy - k * 0.9f), sz(k * 24f, k * 1.8f), CornerRadius(d(k * 0.6f)))
            } else {
                drawRoundRect(Ink.panel, o(x0, cy - k * 5f), sz(k * 24f, k * 10f), CornerRadius(d(k)))
                for (j in 1..3) line(x0 + j * k * 6f, cy - k * 5f, x0 + j * k * 6f, cy + k * 5f, Ink.panelLine.copy(alpha = 0.8f), k * 0.4f)
            }
        }
        // Dish on the underside, pointing down toward Earth.
        line(cx, cy + k * 13f, cx, cy + k * 16f, Ink.metal, k * 0.8f)
        drawArc(Ink.white, 180f, 180f, true, o(cx - k * 6f, cy + k * 15.5f), sz(k * 12f, k * 7f))
        drawRoundRect(Ink.white, o(cx - k * 13f, cy - k * 13f), sz(k * 26f, k * 26f), CornerRadius(d(k * 3f)))
        drawRoundRect(bodyColor, o(cx - k * 13f, cy - k * 13f), sz(k * 26f, k * 26f), CornerRadius(d(k * 3f)), style = Stroke(d(k * 1f)))
        wheelWindow(cx, cy, k, wheelSweep, wheelColor)
    }
    if (bodySweep != 0f) arcArrow(cx, cy, k * 31f, if (bodySweep > 0) -120f else -60f, bodySweep, bodyColor, k * 1.4f, k * 3.6f)
}

/** A cut-away window showing the reaction wheel, with an arrow for its spin when [sweep] is not 0. */
private fun Pic.wheelWindow(cx: Float, cy: Float, k: Float, sweep: Float = 0f, color: Color = p.accent) {
    drawCircle(Color(0xFF1B2440), d(k * 8.5f), o(cx, cy))
    drawCircle(Ink.metalDark, d(k * 6.5f), o(cx, cy))
    drawCircle(Ink.metal, d(k * 6.5f), o(cx, cy), style = Stroke(d(k * 0.8f)))
    for (j in 0..3) { val q = polar(cx, cy, k * 6f, j * 45f + 10f); val r = polar(cx, cy, k * 6f, j * 45f + 190f); line(q.x, q.y, r.x, r.y, Ink.metal, k * 0.5f) }
    drawCircle(Ink.white, d(k * 1.3f), o(cx, cy))
    if (sweep != 0f) arcArrow(cx, cy, k * 7.6f, if (sweep > 0) -70f else 70f, sweep, color, k * 1.1f, k * 3.2f)
}

/**
 * A long space telescope (a generic tube with wings, not a model of a real one), a wheel spinning
 * inside it, and a short, slow arrow: it turns the other way, gently.
 */
private fun Pic.telescopeTurning() {
    val cx = 76f; val cy = 52f
    turn(-8f, o(cx, cy)) {
        // Solar wings above and below the middle of the tube.
        for (dir in listOf(-1f, 1f)) {
            val top = if (dir < 0) cy - 34f else cy + 12f
            line(cx, cy + dir * 10f, cx, cy + dir * 12f, Ink.metal, 1f)
            drawRoundRect(Ink.panel, o(cx - 5f, top), sz(10f, 22f), CornerRadius(d(1f)))
            for (j in 1..3) line(cx - 5f, top + j * 5.5f, cx + 5f, top + j * 5.5f, Ink.panelLine.copy(alpha = 0.8f), 0.4f)
        }
        // The tube: open end (the telescope's eye) on the right, with its door open.
        drawRoundRect(Ink.white, o(cx - 40f, cy - 10f), sz(78f, 20f), CornerRadius(d(4f)))
        drawRoundRect(Ink.metal, o(cx - 40f, cy - 10f), sz(14f, 20f), CornerRadius(d(4f)))
        drawRoundRect(p.accent2, o(cx - 40f, cy - 10f), sz(78f, 20f), CornerRadius(d(4f)), style = Stroke(d(0.9f)))
        drawOval(Color(0xFF1B2440), o(cx + 35f, cy - 9f), sz(5f, 18f))
        line(cx + 38f, cy - 10f, cx + 47f, cy - 17f, Ink.metal, 1.4f)
        wheelWindow(cx - 18f, cy, 0.95f, sweep = 140f)
    }
    // Slow: a short arrow at the open end, swinging it up (anticlockwise), opposite to the wheel.
    arcArrow(cx, cy, 50f, 16f, -32f, p.accent2, 1.4f, 3.6f)
}

internal fun Pic.drawReactionWheel(state: String) {
    stars(101)
    when (state) {
        "body-turns" -> {
            // Spin the wheel up: the satellite turns the other way. Slow it: it turns back.
            line(80f, 14f, 80f, 92f, p.outline, 0.6f, dash = 1.4f)
            wheelSat(40f, 52f, 0.62f, -10f, wheelSweep = 120f, bodySweep = -60f)
            wheelSat(120f, 52f, 0.62f, -4f, wheelSweep = 50f, bodySweep = 60f, wheelColor = p.textMuted)
            label("1. Wheel speeds up: satellite turns the other way", 40f, 10f, size = 4.6f, maxWidth = 74f)
            label("2. Wheel slows: satellite turns back", 120f, 10f, size = 4.6f, maxWidth = 74f)
            label("Cartoon satellite", 158f, 96f, Anchor.LEFT_OF, p.textMuted, size = 4.2f, gap = 0f)
            return
        }
    }
    if (state == "telescope") {
        telescopeTurning()
        label("Wheel spins", 50f, 76f, color = p.accent, size = 5f)
        label("The telescope turns slowly the other way", 124f, 86f, color = p.accent2, size = 4.8f, maxWidth = 60f)
        label("Cartoon telescope", 2f, 96f, Anchor.RIGHT_OF, p.textMuted, size = 4.2f, gap = 0f)
        return
    }
    globe(14f, 102f, 24f, spin = 0.2f)
    sun(150f, 12f, 6f)
    when (state) {
        "still" -> {
            wheelSat(80f, 48f, 1f, 0f)
            arrow(110f, 40f, 140f, 18f, Ink.sun, 1f, 2.8f, dash = 1.4f)
            arrow(76f, 72f, 30f, 86f, p.accent2, 1f, 2.8f, dash = 1.4f)
            label("Panels face the Sun", 126f, 32f, Anchor.RIGHT_OF, size = 4.6f, maxWidth = 30f)
            label("Dish points at Earth", 52f, 82f, Anchor.BELOW, size = 4.6f)
            label("Wheel still: nothing turns", 80f, 8f)
        }
        "wheel-spins" -> {
            wheelSat(80f, 48f, 1f, -14f, wheelSweep = 140f, bodySweep = -80f)
            label("Wheel spins clockwise", 30f, 10f, color = p.accent, size = 5f)
            label("Satellite turns anticlockwise", 118f, 86f, color = p.accent2, size = 5f)
        }
        "panels-to-sun" -> {
            for (dy in listOf(-4f, 0f, 4f)) arrow(140f, 18f + dy, 112f, 44f + dy, Ink.sun.copy(alpha = 0.7f), 0.6f, 2f)
            wheelSat(80f, 48f, 1f, 0f)
            powerMeter(18f, 14f, 0.9f)
            label("Panels face the Sun: lots of power", 80f, 92f, color = p.accent)
        }
        else -> { // panels-away
            for (dy in listOf(-4f, 0f, 4f)) arrow(140f, 18f + dy, 112f, 44f + dy, Ink.sun.copy(alpha = 0.5f), 0.6f, 2f)
            wheelSat(80f, 48f, 1f, 0f, panelsEdgeOn = true)
            powerMeter(18f, 14f, 0.15f)
            label("Panels turned away: little power", 80f, 92f)
        }
    }
}

private fun Pic.powerMeter(x: Float, y: Float, fill: Float) {
    label("Power", x, y, Anchor.CENTER, size = 4.4f, bg = false)
    drawRoundRect(Color(0xFF1B2440), o(x - 8f, y + 4f), sz(16f, 4f), CornerRadius(d(2f)))
    drawRoundRect(if (fill > 0.3f) Ink.green else Ink.gold, o(x - 8f, y + 4f), sz(16f * fill, 4f), CornerRadius(d(2f)))
    drawRoundRect(p.text, o(x - 8f, y + 4f), sz(16f, 4f), CornerRadius(d(2f)), style = Stroke(d(0.5f)))
}

// ------------------------------------------------------------------------------- space-station

/** A generic crewed station: a long truss with solar wings and modules. Not a model of a real one. */
private fun Pic.station(cx: Float, cy: Float, k: Float) {
    line(cx - 24f * k, cy, cx + 24f * k, cy, Ink.metal, 1.6f * k)
    for (dx in listOf(-21f, -14f, 14f, 21f)) {
        for (dir in listOf(-1f, 1f)) {
            val top = if (dir < 0) cy - 14f * k else cy + 1.5f * k
            drawRoundRect(Ink.panel, o(cx + dx * k - 2.6f * k, top), sz(5.2f * k, 12.5f * k), CornerRadius(d(0.5f * k)))
            line(cx + dx * k, top, cx + dx * k, top + 12.5f * k, Ink.panelLine.copy(alpha = 0.7f), 0.3f * k)
        }
    }
    drawRoundRect(Ink.white, o(cx - 8f * k, cy - 2.6f * k), sz(16f * k, 5.2f * k), CornerRadius(d(2.6f * k)))
    drawRoundRect(Ink.white, o(cx - 2f * k, cy - 7f * k), sz(4f * k, 14f * k), CornerRadius(d(2f * k)))
    drawRoundRect(Ink.metalDark, o(cx - 8f * k, cy - 2.6f * k), sz(16f * k, 5.2f * k), CornerRadius(d(2.6f * k)), style = Stroke(d(0.3f * k)))
    drawCircle(Color(0xFF6FC7E8), d(0.9f * k), o(cx + 4f * k, cy))
}

/** A floating person in a work suit, generic and faceless enough to be anyone. */
private fun Pic.astronaut(cx: Float, cy: Float, k: Float, rotDeg: Float, suit: Boolean = false) {
    turn(rotDeg, o(cx, cy)) {
        val body = if (suit) Ink.white else Color(0xFF4F7CC9)
        line(cx - 2.2f * k, cy + 4f * k, cx - 3.4f * k, cy + 10f * k, body, 2f * k)
        line(cx + 2.2f * k, cy + 4f * k, cx + 3.4f * k, cy + 10f * k, body, 2f * k)
        line(cx - 3f * k, cy - 1.5f * k, cx - 7f * k, cy - 4.5f * k, body, 1.7f * k)
        line(cx + 3f * k, cy - 1.5f * k, cx + 7f * k, cy + 1f * k, body, 1.7f * k)
        drawRoundRect(body, o(cx - 3.4f * k, cy - 3.5f * k), sz(6.8f * k, 9f * k), CornerRadius(d(2.4f * k)))
        if (suit) {
            drawRoundRect(Ink.metal, o(cx - 4.6f * k, cy - 3f * k), sz(2f * k, 7f * k), CornerRadius(d(0.6f * k)))
            drawCircle(Ink.white, d(3.4f * k), o(cx, cy - 6.4f * k))
            drawCircle(Color(0xFF2C7F96), d(2.4f * k), o(cx + 0.4f * k, cy - 6.4f * k))
            drawCircle(Color.White.copy(alpha = 0.5f), d(0.7f * k), o(cx - 0.4f * k, cy - 7.2f * k))
        } else {
            drawCircle(Color(0xFFC99A74), d(2.7f * k), o(cx, cy - 6.4f * k))
            drawArc(Color(0xFF4A3426), 180f, 180f, true, o(cx - 2.8f * k, cy - 9.2f * k), sz(5.6f * k, 4.6f * k))
        }
    }
}

private fun Pic.apple(cx: Float, cy: Float, r: Float) {
    drawCircle(Color(0xFFE5484D), d(r), o(cx, cy))
    drawCircle(Color.White.copy(alpha = 0.35f), d(r * 0.3f), o(cx - r * 0.35f, cy - r * 0.35f))
    line(cx, cy - r, cx + r * 0.2f, cy - r * 1.5f, Color(0xFF7A5634), r * 0.25f)
    drawOval(Ink.green, o(cx + r * 0.2f, cy - r * 1.6f), sz(r * 0.9f, r * 0.45f))
}

internal fun Pic.drawSpaceStation(state: String) {
    when (state) {
        "inside-air" -> {
            drawRoundRect(Color(0xFF3A4766), o(4f, 6f), sz(wu - 8f, 88f), CornerRadius(d(14f)))
            drawRoundRect(Color(0xFF4E5D80), o(8f, 10f), sz(wu - 16f, 80f), CornerRadius(d(11f)))
            for (y in listOf(18f, 82f)) line(14f, y, wu - 14f, y, Ink.metal.copy(alpha = 0.6f), 0.8f)
            // Fan.
            drawCircle(Color(0xFF2B3550), d(8f), o(30f, 32f))
            for (k in 0..2) turn(k * 120f, o(30f, 32f)) { drawOval(Ink.metal, o(29f, 25f), sz(2.4f, 7f)) }
            drawCircle(Ink.metalDark, d(1.4f), o(30f, 32f))
            // Air machine.
            drawRoundRect(Color(0xFFD6DCE8), o(18f, 52f), sz(22f, 24f), CornerRadius(d(2f)))
            for (k in 0..4) line(21f, 56f + k * 3.5f, 37f, 56f + k * 3.5f, Ink.metalDark, 0.6f)
            drawCircle(Ink.green, d(1f), o(36f, 74f))
            // Air flowing round the cabin.
            arcArrow(78f, 48f, 26f, 200f, 90f, p.accent2, 1f, 2.6f)
            arcArrow(78f, 48f, 26f, 20f, 90f, p.accent2, 1f, 2.6f)
            arcArrow(78f, 48f, 17f, 300f, 70f, p.accent2.copy(alpha = 0.7f), 0.8f, 2.2f)
            astronaut(80f, 48f, 1.3f, 14f)
            // Airlock door, closed tight.
            drawCircle(Color(0xFF2B3550), d(15f), o(132f, 50f))
            drawCircle(Ink.metal, d(13f), o(132f, 50f))
            for (k in 0 until 8) { val b = polar(132f, 50f, 11f, k * 45f); drawCircle(Ink.metalDark, d(0.8f), o(b.x, b.y)) }
            circleLine(132f, 50f, 5f, Ink.metalDark, 1.2f)
            line(127f, 50f, 137f, 50f, Ink.metalDark, 1f)
            line(132f, 45f, 132f, 55f, Ink.metalDark, 1f)
            label("Air stays inside the sealed station", 80f, 12f, size = 5f)
            label("Airlock: closed tight", 132f, 66f, Anchor.BELOW, size = 4.6f)
        }
        "outside-vacuum" -> {
            drawRect(Color(0xFF4E5D80), o(0f, 0f), sz(wu, 100f))
            val win = Path().apply { addOval(Rect(o(84f, 50f), d(36f))) }
            clip(win) {
                drawRect(Color(0xFF02040A), o(0f, 0f), sz(wu, 100f))
                stars(111, 40)
                groundArc(84f, 190f, 120f, sea = true)
                cloud(70f, 74f, 14f, alpha = 0.5f)
                cloud(104f, 76f, 12f, alpha = 0.5f)
                line(70f, 48f, 96f, 40f, Ink.metal, 0.6f)
                astronaut(102f, 38f, 1.4f, -20f, suit = true)
            }
            circleLine(84f, 50f, 37f, Ink.metal, 3.2f)
            for (k in 0 until 12) { val b = polar(84f, 50f, 37f, k * 30f); drawCircle(Ink.metalDark, d(0.8f), o(b.x, b.y)) }
            label("Outside: almost no air", 84f, 22f, size = 5f)
            label("The spacesuit carries oxygen", 84f, 92f, size = 5f)
        }
        else -> { // free-fall
            stars(121, maxY = 55f)
            groundArc(80f, 210f, 150f, sea = true)
            cloud(50f, 66f, 14f, alpha = 0.6f)
            cloud(112f, 64f, 16f, alpha = 0.6f)
            strokePath(smoothPath((-40..40 step 5).map { fromTop(80f, 210f, 178f, it.toFloat()) }), p.text.copy(alpha = 0.3f), 0.8f, dash = 1.6f)
            station(44f, 32f, 0.9f)
            // A close-up window into the station: an astronaut and an apple floating together.
            line(49f, 30f, 92f, 20f, p.outline, 0.6f)
            line(49f, 34f, 92f, 48f, p.outline, 0.6f)
            val bubble = Path().apply { addOval(Rect(o(116f, 34f), d(24f))) }
            clip(bubble) {
                drawRect(Color(0xFF4E5D80), o(90f, 8f), sz(52f, 52f))
                line(90f, 52f, 142f, 52f, Ink.metal.copy(alpha = 0.6f), 0.8f)
                astronaut(108f, 33f, 1.1f, 25f)
                apple(124f, 28f, 2f)
                arrow(117f, 38f, 117f, 54f, p.accent3, 1.4f, 3f)
            }
            circleLine(116f, 34f, 24f, p.text, 1f)
            label("Gravity", 120f, 50f, Anchor.RIGHT_OF, color = p.accent3, size = 4.8f, gap = 1f)
            label("Everything falls around Earth together", 60f, 92f, size = 4.8f, maxWidth = 100f)
        }
    }
}

// ------------------------------------------------------------------------------- ground-link

internal fun Pic.drawGroundLink(state: String) {
    stars(131)
    when (state) {
        "blocked" -> {
            val cx = 80f; val cy = 54f; val er = 24f
            val st = fromTop(cx, cy, er, -62f)
            val sat = Offset(144f, 64f)
            line(st.x, st.y, sat.x, sat.y, p.accent3, 1f, dash = 1.6f)
            globe(cx, cy, er, spin = 0.9f)
            // Where the straight line runs into Earth.
            val ax = st.x + 4f; val ay = st.y + 0.6f
            line(ax - 2f, ay - 2f, ax + 2f, ay + 2f, p.accent3, 1.2f)
            line(ax - 2f, ay + 2f, ax + 2f, ay - 2f, p.accent3, 1.2f)
            dish(st.x, st.y + 0.5f, 2.6f, -40f)
            sat(sat.x, sat.y, 2.2f, p.accent2)
            label("Earth blocks the straight line", 80f, 8f, color = p.accent3)
            label("Ground station", st.x - 3f, st.y - 6f, Anchor.LEFT_OF, size = 4.6f)
        }
        "relay" -> {
            val cx = 76f; val cy = 64f; val er = 22f
            val st = fromTop(cx, cy, er, -68f)
            val low = fromTop(cx, cy, 30f, 78f)
            val relay = Offset(84f, 10f)
            globe(cx, cy, er, spin = 0.3f)
            radioWaves(low.x, low.y, relay.x + 2f, relay.y + 2f, p.accent2, 2)
            radioWaves(relay.x - 2f, relay.y + 2f, st.x + 1f, st.y - 3f, p.accent2, 2)
            dish(st.x, st.y + 0.5f, 2.4f, -95f)
            sat(low.x, low.y, 1.9f, p.accent2)
            sat(relay.x, relay.y, 2.3f, p.accent)
            label("Relay satellite, high up", relay.x + 9f, relay.y, Anchor.RIGHT_OF, color = p.accent, size = 4.8f)
            label("Low satellite", low.x + 6f, low.y + 2f, Anchor.RIGHT_OF, size = 4.6f)
            label("Ground station", st.x - 4f, st.y - 2f, Anchor.LEFT_OF, size = 4.6f)
        }
        else -> {
            groundArc(80f, 260f, 180f)
            val dx = 34f; val dy = 80.5f
            val top = Offset(36.5f, 72f)
            val sat = Offset(122f, 22f)
            dish(dx, dy, 4f, -48f)
            when (state) {
                "command" -> radioWaves(top.x, top.y, sat.x - 4f, sat.y + 3f, p.accent)
                "telemetry", "data" -> radioWaves(sat.x - 4f, sat.y + 3f, top.x + 1f, top.y - 1f, p.accent2)
                else -> line(top.x, top.y, sat.x - 4f, sat.y + 3f, p.text.copy(alpha = 0.55f), 0.8f, dash = 1f)
            }
            sat(sat.x, sat.y, 2.8f, if (state == "command") p.accent else p.accent2)
            when (state) {
                "telemetry" -> {
                    batteryMeter(134f, 30f, 0.7f, charging = true)
                    // A little thermometer.
                    drawRoundRect(p.text, o(146f, 28f), sz(2f, 9f), CornerRadius(d(1f)))
                    drawCircle(Ink.red, d(1.8f), o(147f, 38f))
                }
                "data" -> {
                    drawRoundRect(Ink.white, o(134f, 30f), sz(14f, 10f), CornerRadius(d(1f)))
                    val m = Path().apply { moveTo(d(135f), d(39f)); lineTo(d(139f), d(33f)); lineTo(d(142f), d(37f)); lineTo(d(144f), d(35f)); lineTo(d(147f), d(39f)); close() }
                    drawPath(m, Ink.ground)
                    drawCircle(Ink.gold, d(1f), o(144.5f, 32.5f))
                }
            }
            val (text, color) = when (state) {
                "command" -> "Command goes up" to p.accent
                "telemetry" -> "Health check comes down" to p.accent2
                "data" -> "Mission data comes down" to p.accent2
                else -> "Ground station and satellite" to p.text
            }
            label(text, 80f, 40f, color = color)
            label("Ground station", dx, dy + 2f, Anchor.BELOW, size = 4.6f)
            if (state != "idle") label("Drawing: real radio waves are invisible and silent", 158f, 96f, Anchor.LEFT_OF, p.textMuted, size = 4.2f, gap = 0f, maxWidth = 80f)
        }
    }
}

// ------------------------------------------------------------------------------- nav-signals

/**
 * A phone works out where it is from distances to satellites. The circles are a flat (2D) picture
 * of what are really spheres in 3D. Signals only come down: the phone never sends anything up.
 */
internal fun Pic.drawNavSignals(state: String) {
    stars(141)
    groundArc(80f, 300f, 230f)
    val ph = Offset(80f, 70.5f)
    val fix = Offset(80f, 65f)
    phone(ph.x, ph.y, 4.2f)
    val satColor = p.accent2
    fun signal(from: Offset) = radioWaves(from.x, from.y + 2.5f, fix.x + (from.x - fix.x) * 0.08f, fix.y - 4f, satColor, 2)
    when (state) {
        "one" -> {
            val s = Offset(80f, 14f)
            signal(s)
            sat(s.x, s.y, 2.4f, satColor)
            label("Signals come down", 84f, 36f, Anchor.RIGHT_OF, color = satColor, size = 4.8f)
            label("The phone only listens: nothing goes up", 80f, 92f, size = 4.8f)
        }
        "two" -> {
            val a = Offset(52f, 38f)
            val b = Offset(108f, 38f)
            for (s in listOf(a, b)) {
                val r = hypot(fix.x - s.x, fix.y - s.y)
                dashedCircle(s.x, s.y, r, satColor.copy(alpha = 0.8f), 0.8f, 1.6f)
            }
            val other = Offset(80f, 2f * a.y - fix.y)
            for (q in listOf(fix, other)) { drawCircle(p.accent, d(1.6f), o(q.x, q.y)); circleLine(q.x, q.y, 3f, p.accent, 0.6f) }
            sat(a.x, a.y, 2.2f, satColor); sat(b.x, b.y, 2.2f, satColor)
            label("Here?", other.x + 4f, other.y, Anchor.RIGHT_OF, color = p.accent, size = 4.8f)
            label("Or here?", fix.x + 5f, fix.y - 2f, Anchor.RIGHT_OF, color = p.accent, size = 4.8f)
            label("Two circles meet in two places", 80f, 92f, size = 4.8f)
        }
        "three" -> {
            val sats = listOf(Offset(40f, 36f), Offset(120f, 36f), Offset(80f, 12f))
            // Each distance is a little too long: the phone's clock is slightly off.
            for (s in sats) dashedCircle(s.x, s.y, hypot(fix.x - s.x, fix.y - s.y) + 3f, satColor.copy(alpha = 0.8f), 0.8f, 1.6f)
            fuzzy(fix.x, fix.y - 1f, 6f, p.accent, 0.55f)
            for (s in sats) sat(s.x, s.y, 2.1f, satColor)
            label("Clock a bit off: the circles miss", 80f, 92f, size = 4.8f)
        }
        else -> { // four
            val sats = listOf(Offset(28f, 34f), Offset(60f, 14f), Offset(100f, 14f), Offset(132f, 34f))
            for (s in sats) signal(s)
            for (s in sats) sat(s.x, s.y, 2.1f, satColor)
            drawCircle(p.good, d(2.4f), o(ph.x + 5.5f, ph.y - 9f))
            line(ph.x + 4.4f, ph.y - 9f, ph.x + 5.3f, ph.y - 8f, Color(0xFF0B1630), 0.6f)
            line(ph.x + 5.3f, ph.y - 8f, ph.x + 6.8f, ph.y - 10.2f, Color(0xFF0B1630), 0.6f)
            label("4 or more: place and clock worked out", 80f, 92f, size = 4.8f)
        }
    }
}
