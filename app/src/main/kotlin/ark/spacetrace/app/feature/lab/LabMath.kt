package ark.spacetrace.app.feature.lab

import ark.spacetrace.learning.labs.OrbitOutcome
import ark.spacetrace.learning.labs.P2
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

/*
 * Pure helpers for the lab screens: how lab kilometres become canvas pixels, how a path is timed
 * on screen, and how numbers are written for children. No Android or Compose types, so the JVM
 * tests in app/src/test cover them directly.
 */

/** A point on the canvas, pixels, y growing downwards. */
data class CanvasPoint(val x: Float, val y: Float)

/**
 * Fits a rectangle of lab kilometres into a canvas with ONE scale for both axes (a true-shape,
 * to-scale drawing), centred, with [paddingPx] kept free on every side. Lab `y` grows upwards, so
 * it is flipped for the screen.
 */
class UniformFit(
    minX: Double, maxX: Double, minY: Double, maxY: Double,
    widthPx: Float, heightPx: Float, paddingPx: Float = 0f,
) {
    /** Pixels per kilometre. */
    val scale: Double
    private val cx = (minX + maxX) / 2.0
    private val cy = (minY + maxY) / 2.0
    private val centreX = widthPx / 2.0
    private val centreY = heightPx / 2.0

    init {
        val spanX = max(maxX - minX, 1e-9)
        val spanY = max(maxY - minY, 1e-9)
        val w = max(widthPx - 2 * paddingPx, 1f).toDouble()
        val h = max(heightPx - 2 * paddingPx, 1f).toDouble()
        scale = min(w / spanX, h / spanY)
    }

    fun map(p: P2): CanvasPoint = map(p.x, p.y)
    fun map(x: Double, y: Double): CanvasPoint =
        CanvasPoint((centreX + (x - cx) * scale).toFloat(), (centreY - (y - cy) * scale).toFloat())

    /** A length in kilometres as pixels. */
    fun px(km: Double): Float = (km * scale).toFloat()
}

/**
 * Fits a rectangle of lab kilometres into a canvas filling it exactly, with a separate scale for
 * each axis. Used where heights would be too thin to see at true shape (the distance lab). A
 * stretch along one axis maps straight lines to straight lines and keeps which lines cross Earth
 * and which only touch it, so "blocked", "clear" and "on the horizon" look the same as they are
 * computed; only angles look steeper. [stretch] says by how much, for the label.
 */
class StretchFit(
    private val minX: Double, maxX: Double, minY: Double, private val maxY: Double,
    private val widthPx: Float, private val heightPx: Float,
) {
    val scaleX: Double = widthPx / max(maxX - minX, 1e-9)
    val scaleY: Double = heightPx / max(maxY - minY, 1e-9)

    /** How many times more stretched up-and-down than across (1 = true shape). */
    val stretch: Double get() = scaleY / scaleX

    fun map(p: P2): CanvasPoint = map(p.x, p.y)
    fun map(x: Double, y: Double): CanvasPoint =
        CanvasPoint(((x - minX) * scaleX).toFloat(), ((maxY - y) * scaleY).toFloat())
}

/** The bounding box of points, as (minX, maxX, minY, maxY). */
data class Bounds(val minX: Double, val maxX: Double, val minY: Double, val maxY: Double) {
    fun include(x: Double, y: Double) = Bounds(min(minX, x), max(maxX, x), min(minY, y), max(maxY, y))
    fun includeCircle(cx: Double, cy: Double, r: Double) = include(cx - r, cy - r).include(cx + r, cy + r)

    companion object {
        fun of(points: Iterable<P2>): Bounds? {
            var b: Bounds? = null
            for (p in points) b = b?.include(p.x, p.y) ?: Bounds(p.x, p.x, p.y, p.y)
            return b
        }
    }
}

// ------------------------------------------------------------------------------- path timing

/**
 * Where a lab object is [minute] minutes after the start, on a path whose points are reached at
 * [pathMinutes] (increasing, same size as [path]). Linear between points; before the start it is at
 * the first point, after the end at the last.
 */
fun pointAtMinute(path: List<P2>, pathMinutes: List<Double>, minute: Double): P2 {
    require(path.isNotEmpty() && path.size == pathMinutes.size) { "path and times must match" }
    if (minute <= pathMinutes.first()) return path.first()
    if (minute >= pathMinutes.last()) return path.last()
    val i = lastIndexAtOrBefore(pathMinutes, minute)
    val t0 = pathMinutes[i]
    val t1 = pathMinutes[i + 1]
    val f = if (t1 > t0) (minute - t0) / (t1 - t0) else 0.0
    val a = path[i]
    val b = path[i + 1]
    return P2(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
}

/** The index of the last time in [times] (increasing) that is ≤ [minute]; 0 if none. */
fun lastIndexAtOrBefore(times: List<Double>, minute: Double): Int {
    if (times.isEmpty() || minute < times.first()) return 0
    var lo = 0
    var hi = times.lastIndex
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (times[mid] <= minute) lo = mid else hi = mid - 1
    }
    return lo
}

/**
 * How long one run of the orbit lab takes on screen, milliseconds. Real minutes are sped up so a
 * whole lap, a fall or an escape is over in a few seconds; inside a run the dot keeps the real
 * pace (faster near Earth, slower far out), because it follows the lab's own times.
 */
fun orbitRunMillis(outcome: OrbitOutcome): Long = when (outcome) {
    OrbitOutcome.HITS_EARTH -> 3_500L
    OrbitOutcome.ORBIT -> 7_000L
    OrbitOutcome.ESCAPE -> 6_000L
}

/** Laps shown before the dot stops by itself (it never loops for ever). */
const val ORBIT_LAPS_SHOWN = 3

/** The power lab's sample step: about 200 samples per orbit at any height. */
fun powerStepMinutes(periodMinutes: Double): Double = (periodMinutes / 200.0).coerceIn(0.1, 60.0)

/**
 * The power lab's picture: where the satellite is at [orbitAngleDeg] on a circle of [radiusKm],
 * with the Sun far to the LEFT. 0° is the point facing the Sun, 180° the point straight behind
 * Earth, in the middle of the shadow. Earth's centre is the origin, y up.
 */
fun powerOrbitPoint(orbitAngleDeg: Double, radiusKm: Double): P2 {
    val a = Math.toRadians(orbitAngleDeg)
    return P2(-radiusKm * cos(a), radiusKm * sin(a))
}

/**
 * True when [p] lies inside the drawn shadow: the band behind Earth (x > 0) no wider than Earth.
 * With the Sun in the orbit plane (all presets) this is exactly the lab's cylindrical shadow.
 */
fun inDrawnShadow(p: P2, earthRadiusKm: Double): Boolean = p.x > 0.0 && abs(p.y) < earthRadiusKm

/**
 * Where a straight line from [from] (inside the canvas) towards [to] leaves the canvas rectangle
 * 0..[w] × 0..[h]. Null when [to] is itself inside (the line never leaves) or the points coincide.
 */
fun edgeExit(from: CanvasPoint, to: CanvasPoint, w: Float, h: Float): CanvasPoint? {
    if (to.x in 0f..w && to.y in 0f..h) return null
    val dx = (to.x - from.x).toDouble()
    val dy = (to.y - from.y).toDouble()
    if (dx == 0.0 && dy == 0.0) return null
    var t = Double.POSITIVE_INFINITY
    if (dx > 0) t = min(t, (w - from.x) / dx)
    if (dx < 0) t = min(t, -from.x / dx)
    if (dy > 0) t = min(t, (h - from.y) / dy)
    if (dy < 0) t = min(t, -from.y / dy)
    if (!t.isFinite() || t < 0) return null
    return CanvasPoint((from.x + dx * t).toFloat(), (from.y + dy * t).toFloat())
}

/** The point of segment a–b closest to the origin (Earth's centre), km. */
fun closestToCentre(a: P2, b: P2): P2 {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val len2 = dx * dx + dy * dy
    val t = if (len2 <= 0.0) 0.0 else (-(a.x * dx + a.y * dy) / len2).coerceIn(0.0, 1.0)
    return P2(a.x + t * dx, a.y + t * dy)
}

// ------------------------------------------------------------------------------ number words

/** Number formatting for the labs: English first, grouping commas, units always written. */
object LabFormat {
    private val en: Locale = Locale.ENGLISH

    /** Whole kilometres: "1,105 km". */
    fun km(v: Double): String = String.format(en, "%,d km", v.roundToLong())

    /** Speed with one decimal: "7.7 km/s"; [decimals] 2 for the detail view. */
    fun kmPerS(v: Double, decimals: Int = 1): String = String.format(en, "%.${decimals}f km/s", v)

    /**
     * "92 minutes", "23 hours 56 minutes", "under a minute". Under two hours it stays in minutes,
     * as the lessons say it ("about 94 minutes" for one orbit at 500 km).
     */
    fun duration(minutes: Double): String {
        val m = minutes.roundToLong()
        if (m <= 0L) return "under a minute"
        if (m < 120L) return if (m == 1L) "1 minute" else "$m minutes"
        val h = m / 60
        val r = m % 60
        return if (r == 0L) "$h hours" else "$h hours " + (if (r == 1L) "1 minute" else "$r minutes")
    }

    /** Whole percent: "62%". */
    fun percent(fraction: Double): String = "${(fraction * 100.0).roundToInt()}%"

    /** Whole watts: "100 W". */
    fun watts(v: Double): String = "${v.roundToInt()} W"

    /** Whole watt-hours: "50 Wh". */
    fun wattHours(v: Double): String = String.format(en, "%,d Wh", v.roundToLong())

    /** Whole degrees: "20°". */
    fun degrees(v: Double): String = "${v.roundToInt()}°"

    /** Milliseconds, one decimal under 100: "2.3 milliseconds", "240 milliseconds". */
    fun millis(v: Double): String =
        if (v < 100.0) String.format(en, "%.1f milliseconds", v) else "${v.roundToInt()} milliseconds"
}

// ------------------------------------------------------------------------------ signal picture

/**
 * The signal lab's picture, in Earth radii. The real relay is 35 786 km up and the satellite
 * 550 km: at one scale either the relay leaves the picture or the satellite sits on the ground.
 * So heights are squeezed (and labelled "not to scale"): the satellite is drawn at
 * [SATELLITE_RADII] and the relay at [RELAY_RADII] Earth radii.
 *
 * The two radii are chosen so that what the picture SHOWS (a line clear of Earth or through it)
 * is what the lab COMPUTES, at every position the buttons can reach (the satellite moves in 10°
 * steps from the presets' 10° and 120°; the station stays at 0° and the relay at 60°). The drawn
 * horizon of the satellite is 29.6° (real: 23.0°) and the relay reaches satellites from −41.4° to
 * 161.4° (real: −44.3° to 164.3°): the same 10° steps fall on each side. A unit test checks all 72
 * arrangements against SignalLab.evaluate.
 */
object SignalPicture {
    const val SATELLITE_RADII = 1.15
    const val RELAY_RADII = 3.2
    const val STEP_DEG = 10.0

    /** A point [radii] Earth radii from the centre, [angleDeg] clockwise from the top, y up. */
    fun point(angleDeg: Double, radii: Double): P2 {
        val a = Math.toRadians(angleDeg)
        return P2(radii * sin(a), radii * cos(a))
    }

    /** True when [target] is on or above the horizon of the surface point [station] (unit Earth). */
    fun sees(station: P2, target: P2): Boolean {
        val up = (target.x - station.x) * station.x + (target.y - station.y) * station.y
        return up >= -1e-12
    }

    /** True when the segment a–b does not pass inside the unit Earth. */
    fun clears(a: P2, b: P2): Boolean {
        val c = closestToCentre(a, b)
        return kotlin.math.hypot(c.x, c.y) >= 1.0 - 1e-12
    }

    enum class Drawn { DIRECT, VIA_RELAY, BLOCKED }

    /** What the picture shows for a satellite at [satAngleDeg] (station at 0°, relay at [relayAngleDeg]). */
    fun drawn(satAngleDeg: Double, relayOn: Boolean, relayAngleDeg: Double = 60.0): Drawn {
        val st = point(0.0, 1.0)
        val sat = point(satAngleDeg, SATELLITE_RADII)
        val relay = point(relayAngleDeg, RELAY_RADII)
        return when {
            sees(st, sat) -> Drawn.DIRECT
            relayOn && sees(st, relay) && clears(relay, sat) -> Drawn.VIA_RELAY
            else -> Drawn.BLOCKED
        }
    }
}
