package ark.spacetrace.sky

import ark.spacetrace.pose.Angles
import ark.spacetrace.pose.ScreenPoint
import ark.spacetrace.pose.SkyProjector
import ark.spacetrace.pose.ViewBasis
import ark.spacetrace.pose.ViewPort
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * An axis-aligned rectangle in view pixels (origin top-left, x right, y down), `left <= right` and
 * `top <= bottom`.
 */
data class Rect(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    /** Width [px]. */
    val width: Double get() = right - left

    /** Height [px]. */
    val height: Double get() = bottom - top

    /** True when the two rectangles share an area; touching edges do not count. */
    fun intersects(other: Rect): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom

    /** True when [p] is inside or on the border. */
    fun contains(p: ScreenPoint): Boolean = p.x >= left && p.x <= right && p.y >= top && p.y <= bottom
}

/** Which way to turn the device, in the words a child is given. Screen-relative. */
enum class TurnHint { LEFT, RIGHT, UP, DOWN, TURN_AROUND }

/**
 * Where to draw an arrow at the screen edge towards an off-screen direction.
 *
 * @property x arrow position [px], on the inset rectangle.
 * @property y arrow position [px], on the inset rectangle.
 * @property screenBearingDeg direction the arrow points, as `SkyProjector.offAxis`: 0 = towards
 *   the top of the screen, 90 = towards the right edge, clockwise, [0, 360).
 * @property offAxisDeg angle between the view centre and the direction [deg], 0..180.
 * @property turn the hint; [TurnHint.TURN_AROUND] when [offAxisDeg] > 120.
 */
data class EdgeHint(val x: Double, val y: Double, val screenBearingDeg: Double, val offAxisDeg: Double, val turn: TurnHint)

/**
 * Screen geometry of the sky chart, in view pixels (origin top-left, x right, y down), for the
 * pinhole projection of [SkyProjector]. Everything here is derived from that projection's own
 * mapping, so what is drawn with these functions and what [SkyProjector.project] places on screen
 * cannot disagree.
 *
 * The mapping: the sky direction drawn at pixel `(x, y)` is, up to its length,
 *
 *     d(x, y) = forward + ((x - cx) / f) right - ((y - cy) / f) up        cx = W/2, cy = H/2
 *
 * with `f = ViewPort.focalLengthPx`. Its vertical component `d . Up` is linear in `(x, y)`. So the
 * horizon (`d . Up = 0`) is a straight line on screen and the ground (`d . Up < 0`) is a
 * half-plane; clipping the viewport rectangle by it is exact.
 *
 * Nothing here throws. An invalid viewport (`ViewPort.isValid` false, e.g. 0 x 0 before the first
 * layout) or a non-finite basis gives the empty answer of each function.
 */
object SkyChart {
    /** Smallest and largest azimuth step [elevationCircle] accepts [deg]; other values are clamped. */
    const val MIN_CIRCLE_STEP_DEG: Double = 0.25
    const val MAX_CIRCLE_STEP_DEG: Double = 30.0

    /** Default distance [px] outside the viewport up to which [elevationCircle] keeps a segment. */
    const val DEFAULT_CIRCLE_MARGIN_PX: Double = 32.0

    /** Beyond this angle from the view centre [deg] the hint is "turn around". */
    const val TURN_AROUND_DEG: Double = 120.0

    private fun usable(basis: ViewBasis, viewPort: ViewPort): Boolean =
        viewPort.isValid && basis.forward.isFinite && basis.right.isFinite && basis.up.isFinite

    /**
     * Vertical (world Up) component of the direction drawn at `(x, y)`, with the same arithmetic as
     * [SkyProjector.unproject]. Negative = ground, zero = horizon, positive = sky.
     */
    private fun upComponent(x: Double, y: Double, basis: ViewBasis, viewPort: ViewPort, f: Double): Double {
        val xc = (x - viewPort.widthPx / 2.0) / f
        val yc = (viewPort.heightPx / 2.0 - y) / f
        return basis.forward.z + basis.right.z * xc + basis.up.z * yc
    }

    /** The viewport corners, clockwise on screen from the top-left: TL, TR, BR, BL. */
    private fun corners(viewPort: ViewPort): Array<ScreenPoint> = arrayOf(
        ScreenPoint(0.0, 0.0),
        ScreenPoint(viewPort.widthPx, 0.0),
        ScreenPoint(viewPort.widthPx, viewPort.heightPx),
        ScreenPoint(0.0, viewPort.heightPx),
    )

    /** The point between [p] and [q] where the up-component changes sign ([gp] and [gq] have opposite signs). */
    private fun crossing(p: ScreenPoint, q: ScreenPoint, gp: Double, gq: Double): ScreenPoint {
        val t = gp / (gp - gq)
        // on a viewport edge one coordinate of p and q is equal and stays exact
        return ScreenPoint(p.x + t * (q.x - p.x), p.y + t * (q.y - p.y))
    }

    private fun oppositeSigns(a: Double, b: Double): Boolean = (a < 0.0 && b > 0.0) || (a > 0.0 && b < 0.0)

    /**
     * Polygon (screen corners + horizon intersections, in order) covering the part of the viewport
     * whose directions have elevation < 0. Empty when none, the full rectangle when all. Exact: a
     * great circle projects to a straight line in this pinhole model.
     *
     * The vertices are listed as they are met walking the viewport border clockwise (as seen on
     * screen) from the top-left corner; the polygon is convex with 3 to 5 vertices. A horizon that
     * only touches the viewport (through one corner, or along one edge with the sky inside) gives
     * the empty list, since no pixel area is ground.
     */
    fun groundPolygon(basis: ViewBasis, viewPort: ViewPort): List<ScreenPoint> {
        if (!usable(basis, viewPort)) return emptyList()
        val f = viewPort.focalLengthPx
        val c = corners(viewPort)
        val g = DoubleArray(4) { upComponent(c[it].x, c[it].y, basis, viewPort, f) }
        if (g.any { !it.isFinite() } || g.none { it < 0.0 }) return emptyList()
        val out = ArrayList<ScreenPoint>(6)
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            if (g[i] <= 0.0) out.add(c[i])
            if (oppositeSigns(g[i], g[j])) out.add(crossing(c[i], c[j], g[i], g[j]))
        }
        return dropRepeats(out).let { if (it.size >= 3) it else emptyList() }
    }

    private fun dropRepeats(points: List<ScreenPoint>): List<ScreenPoint> {
        val out = ArrayList<ScreenPoint>(points.size)
        for (p in points) if (out.isEmpty() || out[out.size - 1] != p) out.add(p)
        while (out.size > 1 && out[0] == out[out.size - 1]) out.removeAt(out.size - 1)
        return out
    }

    /**
     * The horizon line clipped to the viewport (two points), or null when it does not cross the
     * view. Both points lie on the viewport border and their directions have elevation 0.
     *
     * Order: walking from the first point to the second, the ground is on the right-hand side as
     * seen on screen; with the device held level the first point is the left one. A horizon lying
     * exactly along a viewport edge is returned as that edge; one that only touches a corner is
     * not a crossing (null).
     */
    fun horizonSegment(basis: ViewBasis, viewPort: ViewPort): Pair<ScreenPoint, ScreenPoint>? {
        if (!usable(basis, viewPort)) return null
        val f = viewPort.focalLengthPx
        val c = corners(viewPort)
        val g = DoubleArray(4) { upComponent(c[it].x, c[it].y, basis, viewPort, f) }
        if (g.any { !it.isFinite() }) return null
        val hits = ArrayList<ScreenPoint>(4)
        for (i in 0 until 4) {
            val j = (i + 1) % 4
            if (g[i] == 0.0) hits.add(c[i])
            if (oppositeSigns(g[i], g[j])) hits.add(crossing(c[i], c[j], g[i], g[j]))
        }
        val ends = dropRepeats(hits)
        if (ends.size != 2) return null
        val a = ends[0]
        val b = ends[1]
        // d(up-component)/dx has the sign of right.z, d/dy the sign of -up.z; the ground lies
        // against that gradient. Ground on the visual right of a -> b means
        // (-(b.y - a.y), b.x - a.x) . (-gradient) > 0.
        val side = (b.y - a.y) * basis.right.z + (b.x - a.x) * basis.up.z
        return if (side >= 0.0) Pair(a, b) else Pair(b, a)
    }

    /**
     * A circle of constant elevation as screen polylines, split where it leaves the projectable
     * region; segments never jump across the screen.
     *
     * The circle is sampled at `n = ceil(360 / stepDeg)` equally spaced azimuths, starting at
     * north; every returned point is the [SkyProjector.project] image of one sample, so it
     * unprojects to [elevationDeg]. Two neighbouring samples are joined only when both are
     * projectable and the straight segment between them meets the viewport enlarged by [marginPx]
     * on every side. A returned polyline therefore begins and ends up to one sample outside that
     * rectangle; a circle that is wholly in view comes back as one closed polyline (first point
     * repeated at the end).
     *
     * Bound on a segment: neighbouring samples are `D = 2 asin(cos(elevation) sin(180 / n))` apart
     * in the sky, and no kept segment is longer than `f D / cos^2(c + D)` pixels (D in radians),
     * where `c` is the angle from the view centre to the corner of the enlarged rectangle
     * (derivation in docs/sky.md).
     *
     * Empty for an elevation outside (-90, 90) (at +-90 the circle is a point), for non-finite
     * input or an invalid viewport.
     *
     * @param elevationDeg elevation of the circle [deg].
     * @param stepDeg azimuth step [deg], clamped to [MIN_CIRCLE_STEP_DEG]..[MAX_CIRCLE_STEP_DEG].
     * @param marginPx how far outside the viewport a segment may lie and still be kept [px];
     *   negative or non-finite values act as 0.
     */
    fun elevationCircle(
        elevationDeg: Double,
        basis: ViewBasis,
        viewPort: ViewPort,
        stepDeg: Double = 2.0,
        marginPx: Double = DEFAULT_CIRCLE_MARGIN_PX,
    ): List<List<ScreenPoint>> {
        if (!usable(basis, viewPort) || !elevationDeg.isFinite() || abs(elevationDeg) >= 90.0) return emptyList()
        val n = circleSampleCount(stepDeg)
        val margin = if (marginPx.isFinite() && marginPx > 0.0) marginPx else 0.0
        val left = -margin
        val top = -margin
        val right = viewPort.widthPx + margin
        val bottom = viewPort.heightPx + margin

        val points = arrayOfNulls<ScreenPoint>(n)
        for (i in 0 until n) points[i] = SkyProjector.project(i * 360.0 / n, elevationDeg, basis, viewPort)
        // segment i joins sample i and sample (i + 1) mod n
        val keep = BooleanArray(n) { i ->
            val a = points[i]
            val b = points[(i + 1) % n]
            a != null && b != null && segmentMeetsRect(a, b, left, top, right, bottom)
        }
        val firstGap = keep.indexOfFirst { !it }
        if (firstGap < 0) {
            val closed = ArrayList<ScreenPoint>(n + 1)
            for (i in 0..n) closed.add(points[i % n]!!)
            return listOf(closed)
        }
        // start right after a dropped segment, so that no run wraps around the end of the arrays
        val out = ArrayList<List<ScreenPoint>>()
        var run: ArrayList<ScreenPoint>? = null
        for (k in 1..n) {
            val i = (firstGap + k) % n
            if (keep[i]) {
                val current = run ?: ArrayList<ScreenPoint>().also { it.add(points[i]!!); run = it }
                current.add(points[(i + 1) % n]!!)
            } else {
                run?.let { out.add(it) }
                run = null
            }
        }
        run?.let { out.add(it) }
        return out
    }

    /** Number of samples [elevationCircle] takes for [stepDeg]: `ceil(360 / step)` after clamping the step. */
    fun circleSampleCount(stepDeg: Double): Int {
        val step = if (stepDeg.isFinite()) stepDeg.coerceIn(MIN_CIRCLE_STEP_DEG, MAX_CIRCLE_STEP_DEG) else 2.0
        return ceil(360.0 / step - 1.0e-9).toInt()
    }

    /** Liang-Barsky test: does the segment a-b share a point with the closed rectangle? */
    private fun segmentMeetsRect(a: ScreenPoint, b: ScreenPoint, left: Double, top: Double, right: Double, bottom: Double): Boolean {
        var t0 = 0.0
        var t1 = 1.0
        // keeps the part of the segment with p * t <= q
        fun clip(p: Double, q: Double): Boolean {
            if (p == 0.0) return q >= 0.0
            val r = q / p
            if (p < 0.0) {
                if (r > t1) return false
                if (r > t0) t0 = r
            } else {
                if (r < t0) return false
                if (r < t1) t1 = r
            }
            return true
        }
        val dx = b.x - a.x
        val dy = b.y - a.y
        return clip(-dx, a.x - left) && clip(dx, right - a.x) && clip(-dy, a.y - top) && clip(dy, bottom - a.y)
    }

    /**
     * Any sky path (az, el pairs in order, degrees) as screen polylines, split at unprojectable
     * points and at gaps larger than [maxGapDeg] between consecutive directions.
     *
     * Each returned point is the [SkyProjector.project] image of one input direction, in input
     * order. Points outside the viewport are kept (the caller's canvas clips them). A stretch with
     * a single point cannot be drawn as a line and is left out, so every returned polyline has at
     * least two points.
     *
     * @param maxGapDeg largest great-circle angle [deg] between two consecutive directions that
     *   are still joined; zero, negative or NaN joins every projectable neighbour.
     */
    fun polyline(
        directions: List<Pair<Double, Double>>,
        basis: ViewBasis,
        viewPort: ViewPort,
        maxGapDeg: Double = 10.0,
    ): List<List<ScreenPoint>> {
        if (!usable(basis, viewPort)) return emptyList()
        val out = ArrayList<List<ScreenPoint>>()
        var run = ArrayList<ScreenPoint>()
        var previous: Pair<Double, Double>? = null // the last projectable direction
        for (d in directions) {
            val p = SkyProjector.project(d.first, d.second, basis, viewPort)
            val last = previous
            val gap = p != null && last != null && maxGapDeg > 0.0 &&
                !(Angles.separationDeg(last.first, last.second, d.first, d.second) <= maxGapDeg)
            if (p == null || gap) {
                if (run.size >= 2) out.add(run)
                run = ArrayList()
            }
            if (p != null) {
                run.add(p)
                previous = d
            }
        }
        if (run.size >= 2) out.add(run)
        return out
    }

    /**
     * True when [p] lies in the viewport enlarged by [marginPx] on every side (border included).
     * A negative margin shrinks the rectangle instead. False for a non-finite point or margin and
     * for an invalid viewport.
     */
    fun onScreen(p: ScreenPoint, viewPort: ViewPort, marginPx: Double = 0.0): Boolean {
        if (!viewPort.isValid || !marginPx.isFinite()) return false
        return p.x >= -marginPx && p.x <= viewPort.widthPx + marginPx &&
            p.y >= -marginPx && p.y <= viewPort.heightPx + marginPx
    }

    /**
     * Null when (az, el) projects inside the viewport inset by [insetPx]; else the arrow position
     * on the inset rectangle along the screen bearing, and a child-level hint.
     *
     * The arrow sits where the ray from the view centre along `SkyProjector.offAxis(...)
     * .screenBearingDeg` leaves the inset rectangle. For a direction in front of the camera that
     * ray passes through the direction's own projected pixel, so the arrow points exactly at where
     * the object will appear.
     *
     * The hint is [TurnHint.TURN_AROUND] when the direction is more than [TURN_AROUND_DEG] from the
     * view centre; otherwise the screen bearing rounded to a quadrant: [315, 45) UP, [45, 135)
     * RIGHT, [135, 225) DOWN, [225, 315) LEFT. Exactly behind the camera the bearing has no meaning
     * and is 0.
     *
     * Also null (nothing to draw) for non-finite input or an invalid viewport.
     *
     * @param azimuthDeg azimuth [deg] from true north, clockwise.
     * @param elevationDeg elevation [deg].
     * @param insetPx distance [px] of the arrow rectangle inside the viewport border; clamped to
     *   0 .. half the shorter side.
     */
    fun edgeHint(azimuthDeg: Double, elevationDeg: Double, basis: ViewBasis, viewPort: ViewPort, insetPx: Double): EdgeHint? {
        if (!usable(basis, viewPort) || !azimuthDeg.isFinite() || !elevationDeg.isFinite()) return null
        val w = viewPort.widthPx
        val h = viewPort.heightPx
        val inset = if (insetPx.isFinite()) insetPx.coerceIn(0.0, min(w, h) / 2.0) else 0.0
        val p = SkyProjector.project(azimuthDeg, elevationDeg, basis, viewPort)
        if (p != null && p.x >= inset && p.x <= w - inset && p.y >= inset && p.y <= h - inset) return null

        val off = SkyProjector.offAxis(azimuthDeg, elevationDeg, basis)
        if (!off.angleDeg.isFinite() || !off.screenBearingDeg.isFinite()) return null
        val bearing = off.screenBearingDeg * Angles.DEG_TO_RAD
        val ux = sin(bearing)   // screen x, to the right
        val uy = -cos(bearing)  // screen y, downwards
        val cx = w / 2.0
        val cy = h / 2.0
        val halfW = cx - inset
        val halfH = cy - inset
        // the ray centre + t (ux, uy) reaches a vertical side at tx and a horizontal side at ty
        val tx = if (ux != 0.0) halfW / abs(ux) else Double.POSITIVE_INFINITY
        val ty = if (uy != 0.0) halfH / abs(uy) else Double.POSITIVE_INFINITY
        val x: Double
        val y: Double
        if (tx <= ty) {
            x = if (ux > 0.0) w - inset else inset
            y = (cy + tx * uy).coerceIn(inset, h - inset)
        } else {
            x = (cx + ty * ux).coerceIn(inset, w - inset)
            y = if (uy > 0.0) h - inset else inset
        }
        val b = off.screenBearingDeg
        val turn = when {
            off.angleDeg > TURN_AROUND_DEG -> TurnHint.TURN_AROUND
            b >= 45.0 && b < 135.0 -> TurnHint.RIGHT
            b >= 135.0 && b < 225.0 -> TurnHint.DOWN
            b >= 225.0 && b < 315.0 -> TurnHint.LEFT
            else -> TurnHint.UP
        }
        return EdgeHint(x, y, off.screenBearingDeg, off.angleDeg, turn)
    }
}
