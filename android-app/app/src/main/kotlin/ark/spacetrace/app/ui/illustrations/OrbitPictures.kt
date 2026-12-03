package ark.spacetrace.app.ui.illustrations

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot

// Lessons 1–4 and 14: satellites and the Moon, staying in orbit, getting to space, orbit families,
// how far away. Plus Pip for the recap screens.

// ------------------------------------------------------------------------------- earth-moon

internal fun Pic.drawEarthMoon(state: String) {
    stars(11)
    val cx = 80f
    val cy = 50f
    val moonOrbit = state != "satellite"
    val satOrbit = state != "moon"
    if (moonOrbit) {
        dashedCircle(cx, cy, 43f, p.text.copy(alpha = 0.45f), 0.8f, 2f)
        // The Moon goes around anticlockwise (seen from above the North Pole).
        arcArrow(cx, cy, 43f, -12f, -32f, p.text.copy(alpha = 0.8f), 1.1f)
    }
    if (satOrbit) {
        dashedCircle(cx, cy, 22f, p.accent2.copy(alpha = 0.7f), 0.8f, 1.6f)
        arcArrow(cx, cy, 22f, 148f, -34f, p.accent2, 1.1f)
    }
    globe(cx, cy, 12f, spin = 0.6f)
    if (moonOrbit) {
        val m = polar(cx, cy, 43f, -55f)
        moon(m.x, m.y, 5.5f)
        if (state == "moon") label("The Moon: a natural satellite", m.x, m.y, Anchor.LEFT_OF, gap = 6f)
        else label("Moon (natural)", m.x, m.y, Anchor.RIGHT_OF, gap = 6f)
    }
    if (satOrbit) {
        val s = polar(cx, cy, 22f, 160f)
        sat(s.x, s.y, 1.8f, p.accent2)
        label("Built satellite", s.x - 6f, s.y + 2f, Anchor.LEFT_OF)
    }
    notToScale()
}

// ------------------------------------------------------------------------------- mascot

internal fun Pic.drawMascot(state: String) {
    stars(23)
    if (state == "think") {
        // A "?" thought, and a satellite with a fuzzy ring: not every answer is known yet.
        fuzzy(132f, 64f, 12f, p.accent4, 0.35f)
        sat(132f, 64f, 2.2f, p.accent4)
        drawCircle(p.surfaceHigh, d(10f), o(122f, 22f))
        drawCircle(p.outline, d(10f), o(122f, 22f), style = Stroke(d(0.8f)))
        label("?", 122f, 22f, color = p.accent, size = 11f, bg = false)
        globe(18f, 104f, 26f, spin = 1.2f)
        pip(64f, 54f, 80f, "think")
    } else {
        moon(20f, 22f, 7f)
        dashedCircle(132f, 30f, 12f, p.accent2.copy(alpha = 0.6f), 0.7f, 1.6f)
        sat(144f, 30f, 2f, p.accent2)
        globe(150f, 106f, 30f, spin = 0.9f)
        pip(66f, 54f, 80f, "cheer")
    }
}

// ------------------------------------------------------------------------------- orbit-cannon

/**
 * Newton's thought experiment, drawn with true conic paths from the top of a very tall hill: the
 * sideways speed decides where the path meets the ground. Gravity always points at Earth's centre;
 * nothing pushes outward.
 */
internal fun Pic.drawOrbitCannon(state: String) {
    stars(31)
    val cx = 80f
    val cy = 62f
    val surface = 30f
    val start = 46f
    globe(cx, cy, surface, spin = 0.25f, nightDeg = 60f)
    // The tall hill (much taller than any real mountain: not to scale).
    val l = fromTop(cx, cy, surface - 0.5f, -24f)
    val r = fromTop(cx, cy, surface - 0.5f, 24f)
    val hill = Path().apply {
        moveTo(d(l.x), d(l.y))
        quadraticTo(d(cx - 6f), d(cy - start + 6f), d(cx), d(cy - start + 1.5f))
        quadraticTo(d(cx + 6f), d(cy - start + 6f), d(r.x), d(r.y))
        close()
    }
    drawPath(hill, Ink.ground)
    val cap = Path().apply {
        moveTo(d(cx - 3.2f), d(cy - start + 4.6f))
        lineTo(d(cx), d(cy - start + 1.5f))
        lineTo(d(cx + 3.2f), d(cy - start + 4.6f))
        close()
    }
    drawPath(cap, Ink.ice)

    // r(φ) for a path that starts sideways at the hilltop: φ measured clockwise from the top.
    fun conicPoints(e: Float, apo: Boolean, toDeg: Float, steps: Int = 40): List<Offset> = (0..steps).map { i ->
        val phi = toDeg * i / steps
        val c = cos(Math.toRadians(phi.toDouble())).toFloat()
        val rr = if (apo) start * (1 - e) / (1 - e * c) else start * (1 + e) / (1 + e * c)
        fromTop(cx, cy, rr, phi)
    }
    fun gravityFrom(pt: Offset, len: Float) {
        val dx = cx - pt.x
        val dy = cy - pt.y
        val n = hypot(dx, dy)
        arrow(pt.x, pt.y, pt.x + dx / n * len, pt.y + dy / n * len, p.accent3, 1.5f)
    }
    when (state) {
        "slow", "faster" -> {
            // Apoapsis at the hilltop; e chosen so the path meets the ground at 28° or 100°.
            val (e, land) = if (state == "slow") 0.82f to 28f else 0.3125f to 100f
            val pts = conicPoints(e, apo = true, toDeg = land)
            strokePath(smoothPath(pts), p.accent, 1.3f, dash = 1.8f)
            val ball = pts[pts.size / 2]
            gravityFrom(ball, 11f)
            drawCircle(Ink.white, d(2.1f), o(ball.x, ball.y))
            val tip = Offset(ball.x + (cx - ball.x) / hypot(cx - ball.x, cy - ball.y) * 11f, ball.y + (cy - ball.y) / hypot(cx - ball.x, cy - ball.y) * 11f)
            label("Gravity", tip.x + 2f, tip.y - 2f, Anchor.RIGHT_OF, color = p.accent3)
            val end = pts.last()
            // The slow path lands right under its "Gravity" label: drop that label lower on the ground.
            if (state == "slow") label("Lands close by", end.x + 2f, end.y + 7f, Anchor.RIGHT_OF, gap = 3f)
            else label("Lands far away", end.x, end.y, Anchor.RIGHT_OF, gap = 3f)
        }
        "orbit" -> {
            dashedCircle(cx, cy, start, p.accent.copy(alpha = 0.85f), 1.1f, 1.8f)
            val phi = 62f
            val s = fromTop(cx, cy, start, phi)
            val a = Math.toRadians(phi.toDouble())
            // Moving clockwise: the velocity points along (cos φ, sin φ) on screen.
            val vx = cos(a).toFloat()
            val vy = kotlin.math.sin(a).toFloat()
            arrow(s.x, s.y, s.x + vx * 15f, s.y + vy * 15f, p.accent2, 1.5f)
            gravityFrom(s, 12f)
            sat(s.x, s.y, 2.1f, p.accent)
            label("Speed", s.x + vx * 15f, s.y + vy * 15f, Anchor.RIGHT_OF, color = p.accent2)
            label("Gravity", s.x - 13f, s.y + 1f, Anchor.LEFT_OF, color = p.accent3)
            label("Keeps falling around Earth", 6f, 8f, Anchor.RIGHT_OF, gap = 0f)
        }
        else -> { // escape: a hyperbola, periapsis at the hilltop
            val pts = conicPoints(1.4f, apo = false, toDeg = 80f)
            strokePath(smoothPath(pts), p.accent, 1.3f, dash = 1.8f)
            val ball = pts[pts.size / 2]
            gravityFrom(ball, 8f)
            drawCircle(Ink.white, d(2.1f), o(ball.x, ball.y))
            label("Gravity", ball.x - 3f, ball.y + 9f, Anchor.LEFT_OF, color = p.accent3)
            arrowHead(158f, 41.5f, 0.62f, p.accent)
            label("Flies away", 150f, 30f, Anchor.ABOVE)
        }
    }
    if (state == "slow" || state == "faster" || state == "escape") {
        // The starting push is sideways.
        arrow(cx + 2f, cy - start - 3.5f, cx + 12f, cy - start - 3.5f, p.accent2, 1.2f, 2.6f)
    }
    notToScale()
}

// ------------------------------------------------------------------------------- rocket-launch

private const val GroundCx = 90f
private const val GroundCy = 330f
private const val GroundR = 255f
private const val OrbitR = GroundR + 45f

/** The ascent: straight up off the pad, then bending over until it runs along the orbit. */
private val AscentPath = listOf(
    Offset(30f, 82f), Offset(30f, 70f), Offset(31f, 60f), Offset(35f, 50f), Offset(43f, 42f),
    Offset(55f, 36f), Offset(70f, 32.5f), Offset(86f, 30.6f), Offset(100f, 30.1f),
)

private fun orbitY(x: Float): Float = GroundCy - kotlin.math.sqrt(OrbitR * OrbitR - (x - GroundCx) * (x - GroundCx))

internal fun Pic.drawRocketLaunch(state: String) {
    stars(41, maxY = 60f)
    groundArc(GroundCx, GroundCy, GroundR)
    // The orbit the rocket aims for, faint, all the way across.
    val orbit = (0..32).map { i -> val x = 100f + i * 2f; Offset(x, orbitY(x)) }
    fun launchTower() {
        line(25f, 82.5f, 25f, 66f, Ink.metalDark, 1.2f)
        for (k in 0..3) line(25f, 80f - k * 4f, 28f, 80f - k * 4f, Ink.metalDark, 0.6f)
    }
    launchTower()
    when (state) {
        "liftoff" -> {
            strokePath(smoothPath(AscentPath), p.text.copy(alpha = 0.25f), 0.9f, dash = 1.6f)
            // Exhaust cloud at the pad.
            for ((x, w) in listOf(24f to 9f, 33f to 10f, 29f to 8f)) cloud(x, 83f, w, Color(0xFFE8E2D8), 0.75f)
            rocket(30f, 62f, 1.6f, 0f)
            arrow(42f, 76f, 42f, 50f, p.accent2, 1.6f)
            label("Height", 43f, 60f, Anchor.RIGHT_OF, color = p.accent2)
            label("Straight up first", 100f, 14f)
        }
        "turn" -> {
            strokePath(smoothPath(AscentPath.take(5)), p.accent.copy(alpha = 0.9f), 1.1f)
            strokePath(smoothPath(AscentPath.drop(4)), p.text.copy(alpha = 0.3f), 0.9f, dash = 1.6f)
            rocket(43f, 42f, 1.5f, 48f)
            arrow(52f, 39f, 70f, 33f, p.accent2, 1.6f)
            label("More push sideways", 71f, 32f, Anchor.RIGHT_OF, color = p.accent2)
            label("Turning sideways", 100f, 14f)
        }
        "staging" -> {
            strokePath(smoothPath(AscentPath.take(7)), p.accent.copy(alpha = 0.9f), 1.1f)
            strokePath(smoothPath(AscentPath.drop(6)), p.text.copy(alpha = 0.3f), 0.9f, dash = 1.6f)
            // The empty first stage keeps its forward speed when it lets go, so it does not drop
            // straight down: it falls behind the still-pushing rocket and curves down far downrange.
            strokePath(smoothPath(listOf(Offset(56f, 36.5f), Offset(64f, 39f), Offset(74f, 44f), Offset(84f, 54f), Offset(91f, 65f), Offset(95f, 74.5f))), p.textMuted.copy(alpha = 0.7f), 0.9f, dash = 1.2f)
            turn(115f, o(63f, 39f)) {
                drawRoundRect(Color(0xFFD9DEE8), o(61.4f, 35f), sz(3.2f, 8f), CornerRadius(d(0.6f)))
                drawRect(Ink.metalDark, o(61.8f, 43f), sz(2.4f, 1.4f))
            }
            rocket(72f, 32.4f, 1.5f, 80f, stages = 1)
            label("Empty stage drops away", 90f, 55f, Anchor.RIGHT_OF)
            label("Lighter now", 82f, 22f, Anchor.RIGHT_OF, color = p.accent2)
        }
        "insertion" -> {
            strokePath(smoothPath(AscentPath), p.accent.copy(alpha = 0.6f), 1f)
            strokePath(smoothPath(orbit), p.accent, 1.1f, dash = 1.8f)
            rocket(100f, 30.2f, 1.3f, 88f, flame = false, stages = 1)
            sat(118f, orbitY(118f), 2f, p.accent)
            arrow(124f, orbitY(124f), 140f, orbitY(140f), p.accent2, 1.5f)
            label("In orbit!", 118f, 22f, Anchor.ABOVE, gap = 0f)
            label("Fast sideways", 140f, orbitY(140f) + 3f, Anchor.BELOW, color = p.accent2)
        }
        else -> { // height-only: a sounding rocket's up-and-down next to an orbit
            line(28f, 80f, 28f, 22f, p.accent3, 1.1f, dash = 1.4f)
            arrowHead(28f, 20f, -1.5708f, p.accent3)
            line(32f, 22f, 32f, 79f, p.accent3, 1.1f, dash = 1.4f)
            arrowHead(32f, 81f, 1.5708f, p.accent3)
            label("Straight up: falls back down", 36f, 16f, Anchor.RIGHT_OF, color = p.accent3, gap = 0f)
            strokePath(smoothPath(AscentPath), p.accent, 1.1f)
            strokePath(smoothPath(orbit), p.accent, 1.1f, dash = 1.8f)
            sat(128f, orbitY(128f), 1.9f, p.accent)
            label("Up and sideways: orbit", 128f, orbitY(128f) + 4f, Anchor.BELOW, color = p.accent)
        }
    }
    notToScale()
}

// ------------------------------------------------------------------------------- orbit-families

private const val FamFlat = 0.3f

internal fun Pic.drawOrbitFamilies(state: String) {
    stars(53)
    val cx = 80f
    val cy = 52f
    val er = 12f
    val tilt = Math.toDegrees(asin(FamFlat.toDouble())).toFloat()
    val chosen = state.takeIf { it != "all" }
    fun spec(key: String, a: Float, flat: Float, tiltDeg: Float, color: Color, satDeg: Float): RingSpec {
        val on = chosen == null || chosen == key || (chosen == "inclined-geo" && key == "geo")
        val big = chosen != null && on
        return RingSpec(
            a = a, flat = flat, tiltDeg = tiltDeg, color = color,
            width = if (big) 1.9f else 1.1f,
            alpha = if (on) 1f else 0.22f,
            satDeg = if (big || chosen == null) satDeg else null,
            satSize = if (big) 2.3f else 1.7f,
        )
    }
    val leo = spec("leo", 19f, FamFlat, -16f, p.accent2, 35f)
    val meo = spec("meo", 31f, FamFlat, 20f, p.accent4, 150f)
    val geo = spec("geo", 66f, FamFlat, 0f, p.accent, 52f)
    val polar = spec("polar", 21f, 0.36f, 84f, p.good, 120f)
    val sso = spec("sso", 24.5f, 0.36f, 97f, p.accent3, 60f)
    val byKey = linkedMapOf("geo" to geo, "meo" to meo, "leo" to leo, "polar" to polar, "sso" to sso)
    // The chosen ring is drawn last, on top of the others.
    val rings = when (chosen) {
        "inclined-geo" -> listOf(geo, RingSpec(66f, FamFlat, 11f, p.accent4, 1.9f, 1f, satDeg = 150f, satSize = 2.3f))
        null -> byKey.values.toList()
        else -> byKey.filterKeys { it != chosen }.values + listOfNotNull(byKey[chosen])
    }
    ringsAround(cx, cy, rings) { globe(cx, cy, er, spin = 0.4f, tiltDeg = tilt, equator = true) }
    when (chosen) {
        null -> {
            label("Low", ringPoint(cx, cy, leo, 0f).x + 1f, ringPoint(cx, cy, leo, 0f).y - 3f, Anchor.RIGHT_OF, color = p.accent2, size = 4.6f, gap = 0f)
            label("Medium", ringPoint(cx, cy, meo, 180f).x, ringPoint(cx, cy, meo, 180f).y - 2f, Anchor.LEFT_OF, color = p.accent4, size = 4.6f)
            label("Geostationary", 146f, 52f, Anchor.ABOVE, color = p.accent, size = 4.6f, gap = 1.5f)
            label("Polar", cx + 3f, cy - 24f, Anchor.RIGHT_OF, color = p.good, size = 4.6f, gap = 1f)
        }
        "leo" -> label("Low Earth orbit: below about 2,000 km", 80f, 8f, color = p.accent2)
        "meo" -> label("Medium Earth orbit: GPS flies here", 80f, 8f, color = p.accent4)
        "geo" -> {
            // Straight below the satellite: the same spot on the ground, all day.
            val s = ringPoint(cx, cy, geo, 52f)
            val toward = Offset(cx - s.x, cy - s.y)
            val n = hypot(toward.x, toward.y)
            val spot = Offset(cx - toward.x / n * er * 0.92f, cy - toward.y / n * er * 0.6f)
            line(s.x, s.y, spot.x, spot.y, p.accent, 0.8f, dash = 1.2f)
            drawCircle(p.accent, d(1.2f), o(spot.x, spot.y))
            label("Geostationary: round, above the equator", 80f, 8f, color = p.accent)
            label("Over the same spot", s.x + 3f, s.y + 2f, Anchor.RIGHT_OF, size = 4.6f)
        }
        "inclined-geo" -> {
            label("Flat, above the equator", 146f, 50f, Anchor.ABOVE, color = p.accent, size = 4.8f, gap = 1f)
            label("Tilted: swings north and south", 80f, 8f, color = p.accent4)
        }
        "polar" -> label("Polar orbit: over the North and South Poles", 80f, 8f, color = p.good)
        "sso" -> label("Sun-synchronous: a special polar orbit", 80f, 8f, color = p.accent3)
    }
    notToScale()
}

// ------------------------------------------------------------------------------- distance-diagram

/**
 * Altitude versus distance from an observing city on a curved Earth (height exaggerated). The
 * numbers are the true ones for a 400 km orbit: overhead 400 km, about 1,000 km partway down the
 * sky, about 2,300 km at the horizon.
 */
internal fun Pic.drawDistanceDiagram(state: String) {
    stars(61, maxY = 55f)
    val cx = 46f
    val cy = 190f
    val er = 130f
    val orbit = 152f
    groundArc(cx, cy, er)
    // The station's path, faint.
    strokePath(smoothPath((-12..36 step 3).map { fromTop(cx, cy, orbit, it.toFloat()) }), p.text.copy(alpha = 0.3f), 0.8f, dash = 1.6f)
    val city = Offset(cx, cy - er)
    val horizonDeg = Math.toDegrees(acos((er / orbit).toDouble())).toFloat()
    val phi = when (state) {
        "overhead" -> 0f
        "low-angle" -> 15f
        else -> horizonDeg
    }
    val s = fromTop(cx, cy, orbit, phi)
    val foot = fromTop(cx, cy, er, phi)
    if (state == "horizon") {
        line(city.x, city.y, 156f, city.y, p.textMuted, 0.8f, dash = 1.4f)
        label("Horizon", 150f, city.y - 3f, Anchor.ABOVE, color = p.textMuted, size = 4.4f)
    }
    // Altitude: straight down to the ground below the satellite.
    line(s.x, s.y, foot.x, foot.y, p.accent2, 1.5f)
    if (state != "overhead") line(s.x, s.y, city.x, city.y, p.accent, 1.4f, dash = 1.8f)
    // The city: a few buildings and a dot.
    for ((dx, h) in listOf(-4f to 3f, -1.5f to 5f, 1.2f to 3.6f, 3.6f to 2.4f)) drawRect(Ink.roof, o(city.x + dx - 1f, city.y - h), sz(2.2f, h + 0.5f))
    drawCircle(p.accent, d(1.3f), o(city.x, city.y))
    sat(s.x, s.y, 2f, p.accent)
    label("Your city", city.x, city.y + 4f, Anchor.BELOW, size = 4.6f)
    when (state) {
        "overhead" -> {
            label("Altitude: 400 km", s.x + 3f, (s.y + foot.y) / 2, Anchor.RIGHT_OF, color = p.accent2)
            label("Distance: also 400 km", s.x + 3f, s.y - 7f, Anchor.RIGHT_OF, color = p.accent)
        }
        "low-angle" -> {
            label("Altitude: 400 km", s.x + 3f, (s.y + foot.y) / 2, Anchor.RIGHT_OF, color = p.accent2)
            label("Distance: about 1,000 km", (s.x + city.x) / 2 - 2f, (s.y + city.y) / 2 - 3f, Anchor.LEFT_OF, color = p.accent, maxWidth = 40f)
        }
        else -> {
            // Two lines, right of the altitude line: one line would run into the distance label.
            label("Altitude: still 400 km", s.x - 2f, (s.y + foot.y) / 2 + 1f, Anchor.RIGHT_OF, color = p.accent2, maxWidth = 30f)
            label("Distance: about 2,300 km", (s.x + city.x) / 2, (s.y + city.y) / 2 - 4f, Anchor.ABOVE, color = p.accent)
        }
    }
    notToScale(158f, 8f)
}
