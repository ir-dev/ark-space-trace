package ark.spacetrace.app.ui.illustrations

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Lessons 10, 13, 15–18: seeing Earth, why satellites appear and disappear, space debris, caring
// for space, how the app knows, satellites and other lights.

// ------------------------------------------------------------------------------- earth-sensing

private class SenseColours(
    val sea: Color, val land: Color, val forest: Color, val city: Color, val hills: Color,
    val cloud: Color, val cloudAlpha: Float, val background: Color,
)

/** The same patch of Earth (coast, city, forest, hills, clouds) as four instruments would show it. */
internal fun Pic.drawEarthSensing(state: String) {
    stars(151, maxY = 24f)
    val c = when (state) {
        "optical-night" -> SenseColours(Color(0xFF03060C), Color(0xFF0B1018), Color(0xFF090D12), Color(0xFF151A24), Color(0xFF0D121A), Color.White, 0.06f, Color(0xFF03060C))
        "infrared" -> SenseColours(Color(0xFF3B3F9E), Color(0xFFE07B39), Color(0xFFB85C38), Color(0xFFFFD166), Color(0xFFC9673A), Color(0xFFDDE7FF), 0.95f, Color(0xFF3B3F9E))
        "radar" -> SenseColours(Color(0xFF1E2229), Color(0xFF6E737C), Color(0xFF8A8F98), Color(0xFFD8DCE2), Color(0xFFA9AEB6), Color.White, 0f, Color(0xFF1E2229))
        else -> SenseColours(Ink.ocean, Ink.land, Color(0xFF2F8A4A), Color(0xFFB7BCC6), Color(0xFF8DB86B), Color.White, 0.92f, Ink.ocean)
    }
    val left = 16f; val top = 26f; val w = 128f; val h = 64f
    val sat = Offset(80f, 10f)
    // The satellite looks down at the patch.
    val cone = Path().apply { moveTo(d(sat.x), d(sat.y)); lineTo(d(left + 10f), d(top)); lineTo(d(left + w - 10f), d(top)); close() }
    drawPath(cone, p.accent2.copy(alpha = 0.12f))
    val patch = Path().apply { addRoundRect(RoundRect(Rect(o(left, top), sz(w, h)), CornerRadius(d(4f)))) }
    clip(patch) {
        drawRect(c.background, o(left, top), sz(w, h))
        val landPath = Path().apply {
            moveTo(d(58f), d(top)); quadraticTo(d(50f), d(40f), d(56f), d(52f)); quadraticTo(d(62f), d(66f), d(50f), d(76f))
            quadraticTo(d(44f), d(84f), d(48f), d(top + h)); lineTo(d(left + w), d(top + h)); lineTo(d(left + w), d(top)); close()
        }
        drawPath(landPath, c.land)
        // Hills, forest, city, a small fire.
        for ((x, y, r) in listOf(Triple(116f, 40f, 9f), Triple(128f, 44f, 7f))) {
            drawArc(c.hills, 180f, 180f, true, o(x - r, y - r * 0.6f), sz(2 * r, r * 1.2f))
            if (state == "radar") drawArc(Color.White.copy(alpha = 0.8f), 200f, 70f, false, o(x - r, y - r * 0.6f), sz(2 * r, r * 1.2f), style = Stroke(d(0.7f)))
        }
        for ((x, y) in listOf(104f to 70f, 112f to 74f, 108f to 80f, 118f to 78f, 100f to 78f, 114f to 66f)) drawCircle(c.forest, d(5f), o(x, y))
        for (i in 0..4) for (j in 0..3) {
            val x = 70f + i * 5f
            val y = 40f + j * 5f
            when (state) {
                "optical-night" -> drawCircle(Ink.gold.copy(alpha = 0.95f), d(0.9f + ((i + j) % 2) * 0.4f), o(x + 1.6f, y + 1.6f))
                else -> drawRect(c.city, o(x, y), sz(3.4f, 3.4f))
            }
        }
        if (state == "optical-night") {
            drawCircle(Brush.radialGradient(listOf(Ink.gold.copy(alpha = 0.35f), Color.Transparent), center = o(81f, 49f), radius = d(16f)), d(16f), o(81f, 49f))
            drawCircle(Brush.radialGradient(listOf(Ink.flame, Color.Transparent), center = o(132f, 82f), radius = d(4f)), d(4f), o(132f, 82f))
        } else drawCircle(if (state == "infrared") Color(0xFFFF5D5D) else Ink.flame.copy(alpha = 0.7f), d(1.2f), o(132f, 82f))
        // Clouds: white by day, cold (bright) in infrared, faint at night, invisible to radar.
        for ((x, y, cw) in listOf(Triple(66f, 34f, 18f), Triple(98f, 62f, 24f), Triple(34f, 70f, 16f))) {
            if (state == "radar") {
                drawOval(Color.White.copy(alpha = 0.55f), o(x - cw / 2, y - cw * 0.16f), sz(cw, cw * 0.36f), style = Stroke(d(0.5f)))
            } else cloud(x, y, cw, c.cloud, c.cloudAlpha)
        }
    }
    drawRoundRect(p.outline, o(left, top), sz(w, h), CornerRadius(d(4f)), style = Stroke(d(0.7f)))
    if (state == "radar") {
        // Radio waves go down through the clouds and echoes come back.
        for (k in 0..3) drawArc(p.accent2.copy(alpha = 0.9f - k * 0.15f), 60f, 60f, false, o(sat.x - 6f - k * 5f, sat.y - 6f - k * 5f), sz(12f + k * 10f, 12f + k * 10f), style = Stroke(d(0.9f), cap = StrokeCap.Round))
    }
    sat(sat.x, sat.y, 2.2f, p.accent2)
    val text = when (state) {
        "optical-night" -> "Night-light camera: city lights glow"
        "infrared" -> "Infrared: warm and cool places"
        "radar" -> "Radar: echoes, even through cloud"
        else -> "Daylight camera: like a photo"
    }
    label(text, sat.x + 6f, sat.y, Anchor.RIGHT_OF, color = p.text, size = 4.8f, maxWidth = 60f)
    if (state == "infrared") {
        drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFFDDE7FF), Color(0xFF3B3F9E), Color(0xFFE07B39), Color(0xFFFFD166))), o(4f, 93f), sz(28f, 3f), CornerRadius(d(1.5f)))
        label("cool", 4f, 91f, Anchor.RIGHT_OF, p.textMuted, size = 3.8f, gap = 0f, bg = false)
        label("warm", 32f, 91f, Anchor.LEFT_OF, p.textMuted, size = 3.8f, gap = 0f, bg = false)
    }
    drawingNotReal()
}

// ------------------------------------------------------------------------------- visibility-sky

/**
 * An evening sky above rooftops. A satellite shines only by reflected sunlight: it must be sunlit
 * while the sky around it is dark, and above the horizon.
 */
internal fun Pic.drawVisibilitySky(state: String) {
    val day = state == "daytime"
    if (day) drawRect(Brush.verticalGradient(listOf(Color(0xFF6FB1E8), Color(0xFFCFE8FA))), o(0f, 0f), sz(wu, 100f))
    else {
        drawRect(Brush.verticalGradient(listOf(p.skyTop, Color(0xFF243B73)), startY = 0f, endY = d(90f)), o(0f, 0f), sz(wu, 100f))
        stars(161, 40, maxY = 70f)
    }
    val satAt = Offset(98f, 24f)
    when (state) {
        "visible" -> {
            // Sunlight from below the horizon reaches the satellite, not the ground.
            for (dy in listOf(-3f, 0f, 3f)) line(-6f, 104f, satAt.x - 2f, satAt.y + dy + 2f, Ink.sun.copy(alpha = 0.32f), 1.4f)
        }
        "in-shadow" -> {
            val shadow = Path().apply { moveTo(d(60f), 0f); lineTo(size.width, 0f); lineTo(size.width, d(52f)); close() }
            drawPath(shadow, Color(0xFF020409).copy(alpha = 0.55f))
            for (dy in listOf(-3f, 0f, 3f)) line(-6f, 104f, 58f, 44f + dy, Ink.sun.copy(alpha = 0.28f), 1.4f)
            label("Earth's shadow", 140f, 10f, color = p.textMuted, size = 4.4f)
        }
        "daytime" -> sun(18f, 16f, 6f)
    }
    // The satellite's path across the sky.
    drawArc(
        (if (day) Color.White else p.text).copy(alpha = 0.55f), 200f, 125f, false, o(10f, 18f), sz(150f, 120f),
        style = Stroke(d(0.8f), cap = StrokeCap.Round, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(d(1.4f), d(2.4f)))),
    )
    when (state) {
        "visible" -> {
            drawCircle(Color.White.copy(alpha = 0.25f), d(3.2f), o(satAt.x, satAt.y))
            drawCircle(Color.White, d(1.5f), o(satAt.x, satAt.y))
        }
        "in-shadow" -> circleLine(satAt.x, satAt.y, 1.6f, p.textMuted, 0.6f)
        "daytime" -> drawCircle(Color.White.copy(alpha = 0.55f), d(1.2f), o(satAt.x, satAt.y))
    }
    rooftops(80f, windowsLit = !day)
    if (state == "below-horizon") {
        // Still on its path, but hidden behind Earth: drawn as an outline below the rooftops.
        dashedCircle(150f, 88f, 2.2f, p.text.copy(alpha = 0.8f), 0.5f, 0.8f)
        line(0f, 80f, wu, 80f, p.textMuted, 0.5f, dash = 1.2f)
        label("Horizon", 4f, 76f, Anchor.RIGHT_OF, p.textMuted, size = 4.2f, gap = 0f)
    }
    val (text, color) = when (state) {
        "visible" -> "Dark sky, sunlit satellite: you can see it" to p.accent
        "in-shadow" -> "In Earth's shadow: no sunlight to reflect" to p.text
        "daytime" -> "Sky too bright to see it" to p.text
        else -> "Below the horizon: Earth is in the way" to p.text
    }
    label(text, 80f, 94f, color = color, size = 5f)
}

// ------------------------------------------------------------------------------- sky-lights

private fun Pic.plane(x: Float, y: Float, s: Float) {
    drawRoundRect(Color(0xFF39445E), o(x - s * 3f, y - s * 0.4f), sz(s * 6f, s * 0.8f), CornerRadius(d(s * 0.4f)))
    val wings = Path().apply {
        moveTo(d(x - s * 0.3f), d(y)); lineTo(d(x - s * 1.6f), d(y - s * 2.6f)); lineTo(d(x - s * 0.6f), d(y - s * 2.6f)); lineTo(d(x + s * 0.9f), d(y))
        lineTo(d(x - s * 0.6f), d(y + s * 2.6f)); lineTo(d(x - s * 1.6f), d(y + s * 2.6f)); close()
    }
    drawPath(wings, Color(0xFF39445E))
    drawCircle(Ink.red, d(0.8f), o(x - s * 1.2f, y - s * 2.6f))
    drawCircle(Ink.green, d(0.8f), o(x - s * 1.2f, y + s * 2.6f))
    drawCircle(Color.White, d(0.7f), o(x - s * 3f, y))
    drawCircle(Color.White.copy(alpha = 0.3f), d(1.8f), o(x - s * 3f, y))
}

private fun Pic.meteor(x1: Float, y1: Float, x2: Float, y2: Float) {
    drawLine(
        Brush.linearGradient(listOf(Color.Transparent, Ink.sun.copy(alpha = 0.6f), Color.White), start = o(x1, y1), end = o(x2, y2)),
        o(x1, y1), o(x2, y2), d(1.1f), StrokeCap.Round,
    )
}

internal fun Pic.drawSkyLights(state: String) {
    drawRect(Brush.verticalGradient(listOf(p.skyTop, Color(0xFF1F3468))), o(0f, 0f), sz(wu, 100f))
    stars(171, 46, maxY = 80f, alpha = if (state == "satellite") 0.7f else 1f)
    val path = (0..10).map { i -> Offset(8f + i * 14.4f, 76f - i * 2.2f - sin(i / 10f * PI.toFloat()) * 10f) }
    strokePath(smoothPath(path), p.text.copy(alpha = 0.5f), 0.7f, dash = 1.2f)
    if (state == "station") {
        // How the space station usually looks: a bright dot that stays steady along a smooth line.
        val dot = path[6]
        drawCircle(Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0.25f), Color.Transparent), center = o(dot.x, dot.y), radius = d(4.5f)), d(4.5f), o(dot.x, dot.y))
        drawCircle(Color.White, d(1.9f), o(dot.x, dot.y))
        label("The space station", dot.x, dot.y - 4f, Anchor.ABOVE, color = p.accent)
        label("Bright and steady, in a smooth line", dot.x, dot.y + 4f, Anchor.BELOW, size = 4.6f, maxWidth = 100f)
        rooftops(90f, windowsLit = true)
        return
    }
    if (state == "satellite") {
        // A steady dot on a smooth path flares for a moment: one look cannot say what it is.
        val dot = path[3]
        drawCircle(Color.White, d(1.3f), o(dot.x, dot.y))
        val flare = path[7]
        drawCircle(Brush.radialGradient(listOf(Color.White, Ink.sun.copy(alpha = 0.5f), Color.Transparent), center = o(flare.x, flare.y), radius = d(6f)), d(6f), o(flare.x, flare.y))
        for (k in 0..3) { val a = k * 45f; val q = polar(flare.x, flare.y, 7f, a); val r = polar(flare.x, flare.y, 7f, a + 180f); line(q.x, q.y, r.x, r.y, Color.White.copy(alpha = 0.6f), 0.4f) }
        label("?", flare.x + 9f, flare.y - 9f, color = p.accent, size = 9f, bg = false)
        label("Satellite or meteor?", flare.x, flare.y - 10f, Anchor.ABOVE, color = p.accent)
        label("Smooth, steady path", dot.x, dot.y + 3f, Anchor.BELOW, size = 4.6f)
    } else {
        star(20f, 22f, 2.2f, Color.White)
        line(20f, 17f, 20f, 27f, Color.White.copy(alpha = 0.5f), 0.3f)
        line(15f, 22f, 25f, 22f, Color.White.copy(alpha = 0.5f), 0.3f)
        label("Star", 20f, 26f, Anchor.BELOW, size = 4.6f)
        drawCircle(Color(0xFFFFF1D0).copy(alpha = 0.3f), d(3.4f), o(52f, 14f))
        drawCircle(Color(0xFFFFF1D0), d(2f), o(52f, 14f))
        label("Planet", 52f, 17f, Anchor.BELOW, size = 4.6f)
        plane(126f, 22f, 1.6f)
        label("Plane", 126f, 27f, Anchor.BELOW, size = 4.6f)
        meteor(84f, 36f, 104f, 48f)
        label("Meteor", 104f, 49f, Anchor.BELOW, size = 4.6f)
        val dot = path[4]
        drawCircle(Color.White, d(1.3f), o(dot.x, dot.y))
        label("Satellite", dot.x, dot.y - 2f, Anchor.ABOVE, size = 4.6f)
    }
    // Treetops and roofs along the bottom.
    rooftops(90f, windowsLit = true)
}

// ------------------------------------------------------------------------------- debris-types

private fun Pic.rocketBody(x: Float, y: Float, s: Float, rotDeg: Float, alpha: Float) {
    turn(rotDeg, o(x, y)) {
        drawRoundRect(Color(0xFFD9DEE8).copy(alpha = alpha), o(x - s * 4f, y - s), sz(s * 8f, s * 2f), CornerRadius(d(s * 0.5f)))
        drawRect(Ink.metalDark.copy(alpha = alpha), o(x - s * 4f, y - s), sz(s * 1.2f, s * 2f))
        val noz = Path().apply { moveTo(d(x + s * 4f), d(y - s * 0.6f)); lineTo(d(x + s * 5.4f), d(y - s)); lineTo(d(x + s * 5.4f), d(y + s)); lineTo(d(x + s * 4f), d(y + s * 0.6f)); close() }
        drawPath(noz, Ink.metalDark.copy(alpha = alpha))
    }
}

private fun Pic.shards(x: Float, y: Float, s: Float, alpha: Float) {
    val pieces = listOf(Triple(0f, 0f, 10f), Triple(4f, -3f, 60f), Triple(-3f, 3.5f, 130f), Triple(5f, 4f, 200f))
    for ((dx, dy, rot) in pieces) {
        turn(rot, o(x + dx * s, y + dy * s)) {
            val q = Path().apply {
                moveTo(d(x + dx * s - s), d(y + dy * s - s * 0.6f)); lineTo(d(x + dx * s + s * 1.2f), d(y + dy * s - s * 0.3f))
                lineTo(d(x + dx * s + s * 0.4f), d(y + dy * s + s * 0.8f)); close()
            }
            drawPath(q, Ink.metal.copy(alpha = alpha))
        }
    }
}

internal fun Pic.drawDebrisTypes(state: String) {
    stars(181)
    if (state == "too-small") {
        // A close-up: tiny flecks spread far apart; one, magnified, is a fleck of paint.
        globe(10f, 104f, 30f, spin = 1.4f)
        val rnd = java.util.Random(5)
        repeat(60) { drawCircle(p.text.copy(alpha = 0.35f), d(0.35f), o(rnd.nextFloat() * wu, rnd.nextFloat() * 92f)) }
        line(118f, 70f, 132f, 86f, Ink.metalDark, 3f)
        drawCircle(Color(0xFF0E1A36), d(22f), o(104f, 48f))
        val fleck = Path().apply { moveTo(d(96f), d(44f)); lineTo(d(108f), d(40f)); lineTo(d(113f), d(48f)); lineTo(d(104f), d(55f)); lineTo(d(95f), d(51f)); close() }
        drawPath(fleck, Color(0xFFEDEFF4))
        drawPath(fleck, Ink.metalDark, style = Stroke(d(0.5f)))
        circleLine(104f, 48f, 22f, Ink.metal, 1.8f)
        label("A fleck of paint, magnified", 104f, 72f, Anchor.BELOW, size = 4.6f)
        label("Too small to track one by one", 50f, 10f, color = p.accent)
        return
    }
    val chosen = state.takeIf { it != "all" }
    val cx = 80f; val cy = 56f
    for (a in listOf(34f, 50f)) {
        drawOval(p.text.copy(alpha = 0.18f), o(cx - a, cy - a * 0.34f), sz(2 * a, a * 0.68f), style = Stroke(d(0.6f)))
    }
    // Tiny bits: grey square specks (white dots would read as stars), thickest in a small cloud
    // under their label.
    val rnd = java.util.Random(9)
    val speck = Ink.metal.copy(alpha = if (chosen == null) 0.8f else 0.3f)
    repeat(40) { drawRect(speck, o(rnd.nextFloat() * wu, rnd.nextFloat() * 92f), sz(0.6f, 0.6f)) }
    if (chosen == null) repeat(14) { drawRect(speck, o(100f + rnd.nextFloat() * 16f, 12.5f + rnd.nextFloat() * 6f), sz(0.7f, 0.7f)) }
    globe(cx, cy, 20f, spin = 0.7f)
    fun a(key: String) = if (chosen == null || chosen == key) 1f else 0.3f
    val active = Offset(34f, 28f)
    val inactive = Offset(124f, 26f)
    val rb = Offset(128f, 74f)
    val fr = Offset(30f, 76f)
    if (chosen != null) {
        val at = when (chosen) { "active" -> active; "inactive" -> inactive; "rocket-body" -> rb; else -> fr }
        highlight(at.x, at.y, 10f)
    }
    sat(active.x, active.y, 2.4f, p.good, dim = a("active") < 1f)
    if (a("active") == 1f) drawCircle(Ink.green, d(0.7f), o(active.x, active.y))
    sat(inactive.x, inactive.y, 2.4f, Ink.metalDark, rotDeg = 32f, dim = a("inactive") < 1f, lit = false)
    rocketBody(rb.x, rb.y, 1.6f, -18f, a("rocket-body"))
    shards(fr.x, fr.y, 1.4f, a("fragments"))
    when (chosen) {
        null -> {
            label("Working satellite", active.x, active.y + 4f, Anchor.BELOW, size = 4.6f)
            label("Not working", inactive.x, inactive.y + 5f, Anchor.BELOW, size = 4.6f)
            label("Rocket body", rb.x, rb.y + 4f, Anchor.BELOW, size = 4.6f)
            label("Fragments", fr.x, fr.y + 6f, Anchor.BELOW, size = 4.6f)
            label("Tiny bits", 108f, 8f, color = p.textMuted, size = 4.4f)
        }
        "active" -> label("Working payload: not debris", active.x, active.y + 11f, Anchor.BELOW, color = p.accent)
        "inactive" -> {
            shards(inactive.x - 12f, inactive.y + 12f, 0.8f, 0.8f)
            label("Type: payload", inactive.x, inactive.y + 11f, Anchor.BELOW, color = p.accent)
            label("Status: not working", inactive.x, inactive.y + 19f, Anchor.BELOW, color = p.accent)
        }
        "rocket-body" -> label("Rocket body: debris", rb.x, rb.y - 11f, Anchor.ABOVE, color = p.accent)
        "fragments" -> label("Fragments from a break-up: debris", fr.x, fr.y - 11f, Anchor.ABOVE, color = p.accent)
    }
}

// ------------------------------------------------------------------------------- clean-space

private fun Pic.airLayer(cx: Float, cy: Float, r: Float, strong: Boolean) {
    drawCircle(
        Brush.radialGradient(0f to Color.Transparent, 0.84f to Color.Transparent, 0.9f to Color(0xFF9FD8FF).copy(alpha = if (strong) 0.7f else 0.35f), 1f to Color.Transparent, center = o(cx, cy), radius = d(r * 1.2f)),
        d(r * 1.2f), o(cx, cy),
    )
}

internal fun Pic.drawCleanSpace(state: String) {
    stars(191)
    when (state) {
        "graveyard" -> {
            val cx = 80f; val cy = 54f
            val busy = RingSpec(50f, 0.3f, 0f, p.accent, 1.3f)
            val grave = RingSpec(60f, 0.3f, 0f, p.textMuted, 1f, dash = 1.6f)
            ringsAround(cx, cy, listOf(grave, busy)) { globe(cx, cy, 12f, spin = 0.5f) }
            for (deg in listOf(20f, 70f, 130f, 160f)) { val q = ringPoint(cx, cy, busy, deg); sat(q.x, q.y, 1.6f, p.accent) }
            val from = ringPoint(cx, cy, busy, 100f)
            val to = ringPoint(cx, cy, grave, 100f)
            arrow(from.x, from.y + 2f, to.x, to.y - 0.5f, p.text, 1f, 2.4f)
            sat(to.x, to.y + 1.5f, 1.6f, Ink.metalDark, lit = false)
            label("Busy geostationary ring", 80f, 33f, Anchor.ABOVE, color = p.accent, size = 4.8f, gap = 0f)
            label("Graveyard orbit: about 300 km higher", 80f, 6f, size = 4.8f)
            notToScale()
        }
        "drag" -> {
            val cx = 56f; val cy = 56f; val er = 24f
            airLayer(cx, cy, er, strong = true)
            globe(cx, cy, er, spin = 0.6f)
            // A spiral: a little lower each time round, until it meets the thin air.
            val turns = 2.5f
            val pts = (0..120).map { i ->
                val t = i / 120f
                fromTop(cx, cy, 40f - 12f * t, t * turns * 360f)
            }
            strokePath(smoothPath(pts), p.accent.copy(alpha = 0.85f), 0.9f, dash = 1.4f)
            val end = pts.last()
            drawLine(Brush.linearGradient(listOf(Color.Transparent, Ink.flame), start = o(end.x - 6f, end.y - 4f), end = o(end.x, end.y)), o(end.x - 6f, end.y - 4f), o(end.x, end.y), d(1.6f), StrokeCap.Round)
            sat(pts[8].x, pts[8].y, 1.8f, Ink.metalDark, lit = false)
            label("Thin air slows it down", 98f, 30f, Anchor.RIGHT_OF, color = p.accent, size = 4.8f, maxWidth = 50f)
            label("Some strong parts may reach the ground or sea", 112f, 82f, size = 4.6f, maxWidth = 80f)
        }
        "controlled-reentry" -> {
            val cx = 56f; val cy = 56f; val er = 24f
            airLayer(cx, cy, er, strong = false)
            globe(cx, cy, er, spin = 2.2f)
            // A remote stretch of ocean, marked.
            drawArc(p.accent2, 25f, 30f, false, o(cx - er, cy - er), sz(2 * er, 2 * er), style = Stroke(d(2f), cap = StrokeCap.Round))
            dashedCircle(cx, cy, 38f, p.text.copy(alpha = 0.3f), 0.6f, 1.6f)
            val s = fromTop(cx, cy, 38f, 35f)
            val land = fromTop(cx, cy, er, 130f)
            strokePath(smoothPath(listOf(s, fromTop(cx, cy, 36f, 70f), fromTop(cx, cy, 30f, 105f), land)), p.accent, 1.1f, dash = 1.4f)
            arrowHead(land.x, land.y, 2.6f, p.accent)
            sat(s.x, s.y, 1.9f, p.accent, rotDeg = 40f)
            drawCircle(Ink.flame, d(1f), o(s.x - 2.5f, s.y - 2.2f))
            label("Engines steer it down", s.x + 4f, s.y - 2f, Anchor.RIGHT_OF, color = p.accent, size = 4.8f)
            label("Over a remote ocean", land.x + 4f, land.y + 2f, Anchor.RIGHT_OF, color = p.accent2, size = 4.8f)
            label("Pieces that survive land far from people", 112f, 92f, size = 4.4f, maxWidth = 80f)
        }
        else -> { // left-in-orbit
            val cx = 56f; val cy = 56f; val er = 24f
            airLayer(cx, cy, er, strong = false)
            globe(cx, cy, er, spin = 0.4f)
            dashedCircle(cx, cy, 36f, p.textMuted.copy(alpha = 0.7f), 0.7f, 1.4f)
            dashedCircle(cx, cy, 37.5f, p.textMuted.copy(alpha = 0.45f), 0.6f, 1.4f)
            arcArrow(cx, cy, 36f, -60f, 40f, p.textMuted, 0.9f, 2.6f)
            val s = fromTop(cx, cy, 36f, 50f)
            sat(s.x, s.y, 1.9f, Ink.metalDark, rotDeg = 20f, lit = false)
            label("Keeps circling as debris", cx, cy + 36f, Anchor.BELOW, size = 4.6f, gap = 0f)
            // A thought bubble with a plan for the ending.
            drawCircle(p.surfaceHigh, d(1.4f), o(s.x + 6f, s.y - 6f))
            drawCircle(p.surfaceHigh, d(2.2f), o(s.x + 11f, s.y - 11f))
            drawRoundRect(p.surfaceHigh, o(100f, 12f), sz(52f, 34f), CornerRadius(d(10f)))
            drawRoundRect(p.outline, o(100f, 12f), sz(52f, 34f), CornerRadius(d(10f)), style = Stroke(d(0.6f)))
            for (k in 0..2) {
                val y = 22f + k * 7f
                line(108f, y, 110f, y + 2f, p.good, 0.8f); line(110f, y + 2f, 113.5f, y - 2f, p.good, 0.8f)
                line(117f, y, 134f, y, p.textMuted, 0.8f)
            }
            arrow(137f, 22f, 146f, 34f, p.accent, 0.8f, 2.2f)
            label("Plan the ending first", 126f, 47f, Anchor.BELOW, color = p.accent, size = 4.6f)
        }
    }
}

// ------------------------------------------------------------------------------- how-we-know

private val KnowSteps = listOf("observe", "catalogue", "predict", "uncertain")

private fun Pic.miniTelescope(x: Float, y: Float, s: Float, c: Color) {
    line(x, y, x - s, y + s * 1.2f, c, s * 0.25f)
    line(x, y, x + s, y + s * 1.2f, c, s * 0.25f)
    turn(-35f, o(x, y)) { drawRoundRect(c, o(x - s * 1.6f, y - s * 0.5f), sz(s * 3.2f, s), CornerRadius(d(s * 0.3f))) }
}

private fun Pic.tablet(left: Float, top: Float, w: Float, h: Float) {
    drawRoundRect(Color(0xFF2B2F3A), o(left, top), sz(w, h), CornerRadius(d(4f)))
    drawRoundRect(Color(0xFF0E1A36), o(left + 2.5f, top + 2.5f), sz(w - 5f, h - 5f), CornerRadius(d(2.5f)))
}

internal fun Pic.drawHowWeKnow(state: String) {
    stars(201, maxY = 24f)
    // The four steps in a row, the current one picked out.
    for ((i, step) in KnowSteps.withIndex()) {
        val x = 26f + i * 36f
        val on = step == state
        val c = if (on) p.accent else p.textMuted.copy(alpha = 0.6f)
        drawRoundRect(p.surfaceHigh.copy(alpha = if (on) 1f else 0.6f), o(x - 11f, 4f), sz(22f, 14f), CornerRadius(d(4f)))
        drawRoundRect(c, o(x - 11f, 4f), sz(22f, 14f), CornerRadius(d(4f)), style = Stroke(d(if (on) 1f else 0.5f)))
        when (step) {
            "observe" -> { dish(x - 4f, 15f, 1.6f, -60f, c); miniTelescope(x + 5f, 11f, 1.6f, c) }
            "catalogue" -> for (k in 0..2) line(x - 6f, 8f + k * 3f, x + 6f, 8f + k * 3f, c, 0.8f)
            "predict" -> { drawRoundRect(c, o(x - 6f, 7f), sz(12f, 8.5f), CornerRadius(d(1f)), style = Stroke(d(0.6f))); drawArc(c, 200f, 120f, false, o(x - 5f, 9f), sz(10f, 8f), style = Stroke(d(0.6f))) }
            else -> { fuzzy(x, 11f, 5f, c, 0.6f); drawCircle(c, d(0.9f), o(x, 11f)) }
        }
        if (i < 3) arrow(x + 12f, 11f, x + 24f, 11f, p.textMuted.copy(alpha = 0.7f), 0.6f, 1.8f)
    }
    when (state) {
        "observe" -> {
            groundArc(80f, 250f, 160f)
            val s = Offset(80f, 36f)
            line(s.x - 2f, s.y + 3f, 52f, 82f, p.accent2, 0.8f, dash = 1.2f)
            line(s.x + 2f, s.y + 3f, 108f, 80f, p.accent2, 0.8f, dash = 1.2f)
            arrowHead(52f, 82f, 2.1f, p.accent2, 2.4f)
            arrowHead(108f, 80f, 1.0f, p.accent2, 2.4f)
            sat(s.x, s.y, 2.4f, p.accent)
            dish(50f, 90.5f, 3.6f, -55f)
            miniTelescope(110f, 85f, 3.4f, Ink.white)
            label("Radar and telescopes measure where it is", 80f, 26f, size = 4.8f, maxWidth = 120f)
        }
        "catalogue" -> {
            drawRoundRect(Color(0xFFF2EEE6), o(30f, 28f), sz(100f, 62f), CornerRadius(d(5f)))
            drawRoundRect(p.accent, o(30f, 28f), sz(100f, 12f), CornerRadius(d(5f)))
            drawRect(p.accent, o(30f, 34f), sz(100f, 6f))
            label("Space station · No. 25544", 34f, 34f, Anchor.RIGHT_OF, color = Color(0xFF1A1400), size = 5f, bg = false, gap = 0f)
            // Words, not a real element set: the card is a picture of the idea.
            for ((k, row) in listOf("Tilt: about 51.6°", "Trips a day: about 15.5", "For: one date and time").withIndex()) {
                label(row, 36f, 48f + k * 9f, Anchor.RIGHT_OF, color = Color(0xFF2B3550), size = 4.4f, bg = false, gap = 0f, bold = false)
            }
            // A small clock: the time the numbers describe.
            drawCircle(Color.White, d(7f), o(116f, 60f))
            circleLine(116f, 60f, 7f, Color(0xFF2B3550), 0.8f)
            line(116f, 60f, 116f, 55.5f, Color(0xFF2B3550), 0.8f)
            line(116f, 60f, 119f, 61.5f, Color(0xFF2B3550), 0.8f)
            label("Time of the orbit numbers", 80f, 93f, color = p.text, size = 4.6f)
        }
        else -> {
            tablet(26f, 26f, 108f, 64f)
            val path = (0..12).map { i -> Offset(34f + i * 7.6f, 76f - sin(i / 12f * PI.toFloat()) * 34f) }
            strokePath(smoothPath(path), p.accent2.copy(alpha = 0.8f), 0.9f, dash = 1.4f)
            val dot = path[7]
            if (state == "predict") {
                circleLine(dot.x, dot.y, 3.4f, p.accent, 0.7f)
                drawCircle(p.accent, d(1.4f), o(dot.x, dot.y))
                label("Fresh numbers: a close prediction", 80f, 94f, size = 4.8f)
                label("Predicted spot", dot.x + 5f, dot.y + 4f, Anchor.RIGHT_OF, size = 4.4f)
            } else {
                fuzzy(dot.x, dot.y, 14f, p.accent4, 0.6f)
                dashedCircle(dot.x, dot.y, 12f, p.accent4, 0.6f, 1.2f)
                drawCircle(p.accent, d(1.4f), o(dot.x, dot.y))
                label("Older numbers: less sure", 80f, 94f, size = 4.8f)
                label("We don't know yet", dot.x + 14f, dot.y + 6f, Anchor.RIGHT_OF, color = p.accent4, size = 4.6f)
            }
        }
    }
}
