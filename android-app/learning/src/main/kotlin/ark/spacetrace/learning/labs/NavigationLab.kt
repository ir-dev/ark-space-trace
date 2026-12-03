package ark.spacetrace.learning.labs

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/** A transmitter at a known place on the lab's flat map, km. */
data class Beacon(val id: String, val position: P2)

/**
 * A measured distance to one beacon, km. In [NavigationLab.fixWithClockBias] it is a
 * *pseudorange*: the true distance plus the same unknown clock error for every beacon.
 */
data class RangeMeasurement(val beaconId: String, val rangeKm: Double)

/** Why no position could be worked out. */
enum class NoFixReason(override val english: String) : LabExplanation {
    NO_MEASUREMENTS("There are no circles yet, so every place still fits. Add a distance circle to begin."),
    UNKNOWN_BEACON("One of the distances does not belong to anything on the map."),
    NOT_A_NUMBER("One of the numbers is missing, so no position can be worked out yet."),
    NEGATIVE_RANGE("A distance cannot be less than zero. A clock error can cause this."),
    CIRCLES_TOO_FAR_APART("The two circles do not reach each other, so no place fits both. One distance is too short."),
    CIRCLE_INSIDE_THE_OTHER("One circle sits inside the other without touching, so no place fits both."),
    BEACONS_IN_THE_SAME_PLACE("These circles share the same centre, so together they still give only one circle."),
}

/** Explanation keys for the kinds of answer the navigation lab can give. */
enum class FixExplanation(override val english: String) : LabExplanation {
    RING("One distance puts you somewhere on a circle. Every place on that circle fits, so there are many."),
    TWO_POINTS("Two circles cross at two places, so two places fit. A third circle would pick one of them."),
    TWO_POINTS_BEACONS_IN_A_LINE("The centres of the circles are in a straight line, so two mirror-image places fit equally well."),
    ONE_POINT("All the circles meet at one place. Only that one place fits them all."),
    ONE_POINT_RINGS_JUST_TOUCH("The two circles just touch at a single place, so only that one place fits."),
    ONE_POINT_BEST_FIT("The circles do not quite meet at one place. This is the place that fits them best."),
}

/** The answer of [NavigationLab.fix]. */
sealed interface FixResult {
    /** The key for the sentence shown to the child. */
    val explanation: LabExplanation

    /** Default English explanation of this answer. */
    fun explain(): String = explanation.english

    /** One distance: the receiver is somewhere on this circle. */
    data class Ring(val beacon: Beacon, val rangeKm: Double) : FixResult {
        override val explanation: LabExplanation get() = FixExplanation.RING
    }

    /** Two candidate positions. [beaconsInALine] is true when three or more collinear beacons gave them. */
    data class TwoPoints(val a: P2, val b: P2, val beaconsInALine: Boolean = false) : FixResult {
        override val explanation: LabExplanation
            get() = if (beaconsInALine) FixExplanation.TWO_POINTS_BEACONS_IN_A_LINE else FixExplanation.TWO_POINTS
    }

    /**
     * One position. [residualKm] is the root-mean-square misfit: how far, on average, the point is
     * from each ring. 0 means every ring passes exactly through it.
     */
    data class OnePoint(val p: P2, val residualKm: Double, val beaconCount: Int = 3) : FixResult {
        override val explanation: LabExplanation
            get() = when {
                beaconCount == 2 -> FixExplanation.ONE_POINT_RINGS_JUST_TOUCH
                residualKm <= NavigationLab.MEET_TOLERANCE_KM -> FixExplanation.ONE_POINT
                else -> FixExplanation.ONE_POINT_BEST_FIT
            }
    }

    /** No answer. [reason] is the default English text for [key]. */
    data class NoIntersection(val reason: String, val key: NoFixReason = NoFixReason.NO_MEASUREMENTS) : FixResult {
        override val explanation: LabExplanation get() = key
        override fun explain(): String = reason
    }
}

/**
 * NAVIGATION LAB. Finding where you are from *distances* to known places (trilateration), not from
 * angles.
 *
 * **Model.** A flat map in km. Each beacon is at a known point. A measured distance r to a beacon
 * at (xᵢ, yᵢ) says the receiver is on the circle (x − xᵢ)² + (y − yᵢ)² = rᵢ².
 *  - 1 distance → a ring.
 *  - 2 distances → the two crossing points of two circles (closed form).
 *  - 3 or more → the point that best fits all circles: least squares on the misfits
 *    fᵢ = |p − beaconᵢ| − rᵢ, solved by Gauss–Newton with Levenberg–Marquardt damping, started from
 *    the linear solution obtained by subtracting the first circle's equation from the others.
 *
 * **Clock error.** A receiver measures distance as travel time × the speed of light, with its own
 * cheap clock. If that clock is wrong by δt, *every* distance is wrong by the same b = c·δt. The
 * measurements are then pseudoranges ρᵢ = |p − beaconᵢ| + b, with three unknowns on a flat map
 * (x, y, b). Three unknowns need at least three measurements. In real, three-dimensional space the
 * unknowns are (x, y, z, b), which is why a real receiver needs at least four satellites.
 *
 * No Earth constants are used: this lab is map geometry only (R and μ play no part).
 */
object NavigationLab {
    /** Coordinates are clamped to ±this many km; ranges and clock errors to this size too. */
    const val MAP_LIMIT_KM: Double = 1.0e6

    /** A misfit at or below this (1e-6 km = 1 mm) counts as "the rings meet at one place". */
    const val MEET_TOLERANCE_KM: Double = 1e-6

    private val beaconA = Beacon("A", P2(0.0, 0.0))
    private val beaconB = Beacon("B", P2(90.0, 40.0))
    private val beaconC = Beacon("C", P2(30.0, 100.0))
    private val beaconD = Beacon("D", P2(-33.0, 56.0))
    private val hidden = P2(30.0, 40.0)

    /**
     * One scene, all with the same hidden receiver at (30, 40) km, which is exactly 50 km from A,
     * 60 km from B, 60 km from C and 65 km from D:
     *  - `default`: the whole kit, beacons A, B, C and D, for "add a circle" and "remove a circle"
     *    buttons. Use the first k beacons, `fix(beacons, ranges(beacons.take(k), receiver))`:
     *    k = 0 no circle yet, 1 a circle (many places), 2 two places, 3 one place, 4 still that one
     *    place;
     *  - `two-circles`: beacons A and B only, giving two possible places;
     *  - `three-circles`: beacons A, B and C, giving one place.
     */
    val presets: Map<String, Pair<List<Beacon>, P2>> = linkedMapOf(
        "default" to (listOf(beaconA, beaconB, beaconC, beaconD) to hidden),
        "two-circles" to (listOf(beaconA, beaconB) to hidden),
        "three-circles" to (listOf(beaconA, beaconB, beaconC) to hidden),
    )

    /**
     * The distances a receiver at [receiver] would measure, one per beacon, each with
     * [clockBiasKm] added (0 for a perfect clock). Beacons or a receiver with a `NaN` coordinate
     * are skipped; coordinates and the bias are clamped to ±[MAP_LIMIT_KM].
     */
    fun ranges(beacons: List<Beacon>, receiver: P2, clockBiasKm: Double = 0.0): List<RangeMeasurement> {
        if (receiver.x.isNaN() || receiver.y.isNaN()) return emptyList()
        val p = clampPoint(receiver)
        val bias = if (clockBiasKm.isNaN()) 0.0 else clockBiasKm.coerceIn(-MAP_LIMIT_KM, MAP_LIMIT_KM)
        return beacons.filter { !it.position.x.isNaN() && !it.position.y.isNaN() }.map {
            val b = clampPoint(it.position)
            RangeMeasurement(it.id, hypot(p.x - b.x, p.y - b.y) + bias)
        }
    }

    /**
     * Works out where the receiver can be from plain distances (no clock error allowed for).
     * Measurements are matched to beacons by id; a second measurement for the same beacon is
     * ignored.
     *
     *  - 1 measurement → [FixResult.Ring];
     *  - 2 → [FixResult.TwoPoints], or [FixResult.OnePoint] if the circles just touch, or
     *    [FixResult.NoIntersection] if they do not meet;
     *  - 3 or more → [FixResult.OnePoint] by least squares. If the beacons lie on one straight
     *    line the two mirror-image answers are returned as [FixResult.TwoPoints], because nothing
     *    in the data can tell them apart.
     */
    fun fix(beacons: List<Beacon>, measurements: List<RangeMeasurement>): FixResult {
        val matched = match(beacons, measurements, allowNegative = false)
        matched.problem?.let { return none(it) }
        val pts = matched.points
        val r = matched.ranges
        return when (pts.size) {
            0 -> none(NoFixReason.NO_MEASUREMENTS)
            1 -> FixResult.Ring(Beacon(matched.ids[0], pts[0]), r[0])
            2 -> twoCircles(pts[0], r[0], pts[1], r[1])
            else -> manyCircles(pts, r)
        }
    }

    /**
     * With an unknown clock error b shared by every measurement, solves (x, y, b) from three or
     * more pseudoranges ρᵢ = |p − beaconᵢ| + b by Gauss–Newton (with Levenberg–Marquardt damping),
     * starting at the middle of the beacons.
     *
     * Three unknowns need three measurements: with two there are endless answers, so null is
     * returned. (In three dimensions the unknowns are x, y, z and b, so four are needed.)
     *
     * Returns the position and the clock error in km, or null when there are fewer than three
     * usable measurements, when the beacons lie on one straight line (mirror-image answers cannot
     * be told apart), or when the numbers do not settle on an answer.
     *
     * With exactly three beacons the equations can have a second exact answer far from the
     * beacons. The lab returns the one found from the middle of the beacons, which is the true one
     * for a receiver among them and a modest clock error. Real receivers use extra satellites.
     */
    fun fixWithClockBias(beacons: List<Beacon>, pseudoranges: List<RangeMeasurement>): Pair<P2, Double>? {
        val matched = match(beacons, pseudoranges, allowNegative = true)
        if (matched.problem != null) return null
        val pts = matched.points
        val rho = matched.ranges
        val n = pts.size
        if (n < 3) return null
        val spread = Spread.of(pts)
        if (spread.coincident || spread.collinear) return null

        var x = spread.cx
        var y = spread.cy
        var b = 0.0
        for (i in 0 until n) b += rho[i] - hypot(x - pts[i].x, y - pts[i].y)
        b /= n

        fun cost(px: Double, py: Double, pb: Double): Double {
            var s = 0.0
            for (i in 0 until n) {
                val f = hypot(px - pts[i].x, py - pts[i].y) + pb - rho[i]
                s += f * f
            }
            return s
        }

        val scale = max(spread.size, 1e-9)
        var lambda = 1e-3
        var current = cost(x, y, b)
        var settled = false
        for (iteration in 0 until 500) {
            // Normal equations JᵀJ·δ = −Jᵀf with rows J = [ux, uy, 1].
            val m = Array(3) { DoubleArray(3) }
            val g = DoubleArray(3)
            for (i in 0 until n) {
                val dx = x - pts[i].x
                val dy = y - pts[i].y
                val d = hypot(dx, dy)
                val row = if (d > 1e-12) doubleArrayOf(dx / d, dy / d, 1.0) else doubleArrayOf(1.0, 0.0, 1.0)
                val f = d + b - rho[i]
                for (p in 0..2) {
                    g[p] += row[p] * f
                    for (q in 0..2) m[p][q] += row[p] * row[q]
                }
            }
            var stepped = false
            var tiny = false
            for (attempt in 0 until 60) {
                val damped = Array(3) { p -> DoubleArray(3) { q -> m[p][q] + if (p == q) lambda * max(m[p][p], 1e-12) else 0.0 } }
                val delta = solve(damped, DoubleArray(3) { -g[it] })
                if (delta == null) { lambda *= 10.0; continue }
                val nx = x + delta[0]
                val ny = y + delta[1]
                val nb = b + delta[2]
                val next = cost(nx, ny, nb)
                if (next.isFinite() && next <= current) {
                    tiny = hypot(delta[0], delta[1]) + abs(delta[2]) <= 1e-13 * scale
                    x = nx; y = ny; b = nb; current = next
                    lambda = max(lambda / 10.0, 1e-15)
                    stepped = true
                    break
                }
                lambda *= 10.0
            }
            if (!stepped || tiny) { settled = true; break }
        }
        if (!settled) return null
        // The answer must be a well-defined one: the plain (undamped) equations must be solvable there.
        if (!wellPosedWithBias(pts, x, y)) return null
        if (!x.isFinite() || !y.isFinite() || !b.isFinite()) return null
        return P2(x, y) to b
    }

    /** What the model leaves out. Each line is safe to show beside the lab. */
    val limits: List<String> = listOf(
        "This is a flat, simplified map with beacons that stay still.",
        "Real navigation satellites move fast, and receivers work in three dimensions.",
        "A real receiver cannot measure distance directly. It times a radio signal and multiplies by the speed of light.",
        "A real receiver needs at least four satellites: three for position and one more to correct its own clock.",
        "Air is left out. Earth's atmosphere slows real signals a little, and receivers must correct for it.",
        "Distances here are exact. Real measurements are always a little off, so real positions are too.",
        "This shows the idea only. It is not how a real receiver is built.",
    )

    // ---- internals ------------------------------------------------------------------------

    private fun none(key: NoFixReason) = FixResult.NoIntersection(key.english, key)

    private fun clampPoint(p: P2) = P2(p.x.coerceIn(-MAP_LIMIT_KM, MAP_LIMIT_KM), p.y.coerceIn(-MAP_LIMIT_KM, MAP_LIMIT_KM))

    private class Matched(val ids: List<String>, val points: List<P2>, val ranges: List<Double>, val problem: NoFixReason?)

    private fun match(beacons: List<Beacon>, measurements: List<RangeMeasurement>, allowNegative: Boolean): Matched {
        val ids = ArrayList<String>()
        val points = ArrayList<P2>()
        val ranges = ArrayList<Double>()
        for (m in measurements) {
            if (m.beaconId in ids) continue
            val beacon = beacons.firstOrNull { it.id == m.beaconId }
                ?: return Matched(ids, points, ranges, NoFixReason.UNKNOWN_BEACON)
            if (beacon.position.x.isNaN() || beacon.position.y.isNaN() || m.rangeKm.isNaN()) {
                return Matched(ids, points, ranges, NoFixReason.NOT_A_NUMBER)
            }
            if (!allowNegative && m.rangeKm < 0.0) return Matched(ids, points, ranges, NoFixReason.NEGATIVE_RANGE)
            ids += m.beaconId
            points += clampPoint(beacon.position)
            ranges += m.rangeKm.coerceIn(-MAP_LIMIT_KM, 4.0 * MAP_LIMIT_KM)
        }
        return Matched(ids, points, ranges, null)
    }

    private fun twoCircles(c1: P2, r1: Double, c2: P2, r2: Double): FixResult {
        val dx = c2.x - c1.x
        val dy = c2.y - c1.y
        val d = hypot(dx, dy)
        val scale = max(d, max(r1, r2))
        if (d <= 1e-12 * max(scale, 1.0)) return none(NoFixReason.BEACONS_IN_THE_SAME_PLACE)
        // Distance from c1, along the line of centres, to the chord joining the crossing points,
        // and half the chord's length squared.
        val along = (d * d + r1 * r1 - r2 * r2) / (2.0 * d)
        val halfChord2 = r1 * r1 - along * along
        val touch = 1e-12 * scale * scale
        if (halfChord2 < -touch) {
            return none(if (d > r1 + r2) NoFixReason.CIRCLES_TOO_FAR_APART else NoFixReason.CIRCLE_INSIDE_THE_OTHER)
        }
        val ux = dx / d
        val uy = dy / d
        val mx = c1.x + along * ux
        val my = c1.y + along * uy
        if (halfChord2 <= touch) return FixResult.OnePoint(P2(mx, my), 0.0, beaconCount = 2)
        val half = sqrt(halfChord2)
        return FixResult.TwoPoints(P2(mx - half * uy, my + half * ux), P2(mx + half * uy, my - half * ux))
    }

    private fun manyCircles(pts: List<P2>, r: List<Double>): FixResult {
        val n = pts.size
        val spread = Spread.of(pts)
        if (spread.coincident) return none(NoFixReason.BEACONS_IN_THE_SAME_PLACE)
        val scale = max(spread.size, r.max())

        if (spread.collinear) {
            // Along-line coordinate uᵢ of each beacon; unknown (u, w) = along and across the line.
            // rᵢ² = (u − uᵢ)² + w²  ⇒  rᵢ² − uᵢ² = s − 2uᵢ·u with s = u² + w²: a straight-line fit.
            var su = 0.0; var suu = 0.0; var sy = 0.0; var suy = 0.0
            for (i in 0 until n) {
                val u = (pts[i].x - spread.cx) * spread.tx + (pts[i].y - spread.cy) * spread.ty
                val yv = r[i] * r[i] - u * u
                su += u; suu += u * u; sy += yv; suy += u * yv
            }
            val det = n * suu - su * su
            if (abs(det) <= 1e-300) return none(NoFixReason.BEACONS_IN_THE_SAME_PLACE)
            val slope = (n * suy - su * sy) / det         // = −2u
            val s = (sy - slope * su) / n
            val u = -slope / 2.0
            val w2 = s - u * u
            val onLine = P2(spread.cx + u * spread.tx, spread.cy + u * spread.ty)
            if (w2 <= 1e-12 * scale * scale) {
                val p = refine(pts, r, onLine, scale)
                return FixResult.OnePoint(p, rms(pts, r, p), beaconCount = n)
            }
            val w = sqrt(w2)
            val start = P2(onLine.x - w * spread.ty, onLine.y + w * spread.tx)
            val p = refine(pts, r, start, scale)
            // Mirror p in the line of beacons.
            val across = (p.x - spread.cx) * -spread.ty + (p.y - spread.cy) * spread.tx
            if (abs(across) <= 1e-9 * scale) return FixResult.OnePoint(p, rms(pts, r, p), beaconCount = n)
            val mirror = P2(p.x + 2.0 * across * spread.ty, p.y - 2.0 * across * spread.tx)
            return FixResult.TwoPoints(p, mirror, beaconsInALine = true)
        }

        // Linear start: subtract circle 0 from circle i:
        // 2(xᵢ − x₀)x + 2(yᵢ − y₀)y = (xᵢ² + yᵢ² − rᵢ²) − (x₀² + y₀² − r₀²), about the centroid.
        val m = Array(2) { DoubleArray(2) }
        val g = DoubleArray(2)
        val x0 = pts[0].x - spread.cx
        val y0 = pts[0].y - spread.cy
        for (i in 1 until n) {
            val xi = pts[i].x - spread.cx
            val yi = pts[i].y - spread.cy
            val ax = 2.0 * (xi - x0)
            val ay = 2.0 * (yi - y0)
            val rhs = (xi * xi + yi * yi - r[i] * r[i]) - (x0 * x0 + y0 * y0 - r[0] * r[0])
            m[0][0] += ax * ax; m[0][1] += ax * ay; m[1][0] += ax * ay; m[1][1] += ay * ay
            g[0] += ax * rhs; g[1] += ay * rhs
        }
        val linear = solve(m, g)
        val start = if (linear != null) P2(spread.cx + linear[0], spread.cy + linear[1]) else P2(spread.cx, spread.cy)
        val p = refine(pts, r, start, scale)
        return FixResult.OnePoint(p, rms(pts, r, p), beaconCount = n)
    }

    /** Root-mean-square of |p − beaconᵢ| − rᵢ, km. */
    private fun rms(pts: List<P2>, r: List<Double>, p: P2): Double {
        var s = 0.0
        for (i in pts.indices) {
            val f = hypot(p.x - pts[i].x, p.y - pts[i].y) - r[i]
            s += f * f
        }
        val value = sqrt(s / pts.size)
        return if (value.isFinite()) value else Double.MAX_VALUE
    }

    /** Least squares on the range misfits from [start], by damped Gauss–Newton. Never returns NaN. */
    private fun refine(pts: List<P2>, r: List<Double>, start: P2, scale: Double): P2 {
        fun cost(px: Double, py: Double): Double {
            var s = 0.0
            for (i in pts.indices) {
                val f = hypot(px - pts[i].x, py - pts[i].y) - r[i]
                s += f * f
            }
            return s
        }
        var x = start.x
        var y = start.y
        if (!x.isFinite() || !y.isFinite()) { x = pts[0].x; y = pts[0].y }
        var current = cost(x, y)
        var lambda = 1e-3
        for (iteration in 0 until 200) {
            val m = Array(2) { DoubleArray(2) }
            val g = DoubleArray(2)
            for (i in pts.indices) {
                val dx = x - pts[i].x
                val dy = y - pts[i].y
                val d = hypot(dx, dy)
                val ux = if (d > 1e-12) dx / d else 1.0
                val uy = if (d > 1e-12) dy / d else 0.0
                val f = d - r[i]
                m[0][0] += ux * ux; m[0][1] += ux * uy; m[1][0] += ux * uy; m[1][1] += uy * uy
                g[0] += ux * f; g[1] += uy * f
            }
            var stepped = false
            var tiny = false
            for (attempt in 0 until 60) {
                val damped = Array(2) { p -> DoubleArray(2) { q -> m[p][q] + if (p == q) lambda * max(m[p][p], 1e-12) else 0.0 } }
                val delta = solve(damped, doubleArrayOf(-g[0], -g[1]))
                if (delta == null) { lambda *= 10.0; continue }
                val nx = x + delta[0]
                val ny = y + delta[1]
                val next = cost(nx, ny)
                if (next.isFinite() && next <= current) {
                    tiny = hypot(delta[0], delta[1]) <= 1e-13 * max(scale, 1e-9)
                    x = nx; y = ny; current = next
                    lambda = max(lambda / 10.0, 1e-15)
                    stepped = true
                    break
                }
                lambda *= 10.0
            }
            if (!stepped || tiny) break
        }
        return P2(x, y)
    }

    /** True when the rows [ux, uy, 1] at (x, y) have three independent directions. */
    private fun wellPosedWithBias(pts: List<P2>, x: Double, y: Double): Boolean {
        val m = Array(3) { DoubleArray(3) }
        for (p in pts) {
            val d = hypot(x - p.x, y - p.y)
            if (d <= 1e-12) continue
            val row = doubleArrayOf((x - p.x) / d, (y - p.y) / d, 1.0)
            for (i in 0..2) for (j in 0..2) m[i][j] += row[i] * row[j]
        }
        return solve(m, doubleArrayOf(0.0, 0.0, 0.0), pivotFloor = 1e-10) != null
    }

    /**
     * Solves the small system m·x = rhs by Gaussian elimination with partial pivoting.
     * Returns null when a pivot is at or below [pivotFloor] times the largest entry (singular).
     */
    private fun solve(m: Array<DoubleArray>, rhs: DoubleArray, pivotFloor: Double = 1e-14): DoubleArray? {
        val n = rhs.size
        val a = Array(n) { i -> DoubleArray(n + 1) { j -> if (j < n) m[i][j] else rhs[i] } }
        var largest = 0.0
        for (i in 0 until n) for (j in 0 until n) largest = max(largest, abs(a[i][j]))
        if (largest == 0.0 || !largest.isFinite()) return null
        for (col in 0 until n) {
            var pivot = col
            for (row in col + 1 until n) if (abs(a[row][col]) > abs(a[pivot][col])) pivot = row
            if (abs(a[pivot][col]) <= pivotFloor * largest) return null
            val swap = a[col]; a[col] = a[pivot]; a[pivot] = swap
            for (row in col + 1 until n) {
                val factor = a[row][col] / a[col][col]
                for (j in col..n) a[row][j] -= factor * a[col][j]
            }
        }
        val x = DoubleArray(n)
        for (i in n - 1 downTo 0) {
            var s = a[i][n]
            for (j in i + 1 until n) s -= a[i][j] * x[j]
            x[i] = s / a[i][i]
            if (!x[i].isFinite()) return null
        }
        return x
    }

    /** Where the beacons are and how they are spread: centre, size, and whether they form a line. */
    private class Spread(
        val cx: Double, val cy: Double,
        /** Unit vector along the direction of greatest spread. */
        val tx: Double, val ty: Double,
        /** Root-mean-square distance of the beacons from their centre, km. */
        val size: Double,
        val coincident: Boolean,
        val collinear: Boolean,
    ) {
        companion object {
            fun of(pts: List<P2>): Spread {
                val n = pts.size
                val cx = pts.sumOf { it.x } / n
                val cy = pts.sumOf { it.y } / n
                var sxx = 0.0; var sxy = 0.0; var syy = 0.0
                for (p in pts) {
                    val dx = p.x - cx
                    val dy = p.y - cy
                    sxx += dx * dx; sxy += dx * dy; syy += dy * dy
                }
                val size = sqrt((sxx + syy) / n)
                val largestCoordinate = pts.maxOf { max(abs(it.x), abs(it.y)) }
                if (size <= 1e-12 * max(largestCoordinate, 1.0)) return Spread(cx, cy, 1.0, 0.0, size, coincident = true, collinear = true)
                // Eigen-decomposition of the 2×2 scatter matrix.
                val root = hypot(sxx - syy, 2.0 * sxy)
                val big = (sxx + syy + root) / 2.0
                val small = max((sxx * syy - sxy * sxy) / big, 0.0)
                var tx: Double
                var ty: Double
                if (abs(sxy) > 1e-300 || sxx != syy) {
                    if (sxx >= syy) { tx = big - syy; ty = sxy } else { tx = sxy; ty = big - sxx }
                } else { tx = 1.0; ty = 0.0 }
                val norm = hypot(tx, ty)
                if (norm > 0.0) { tx /= norm; ty /= norm } else { tx = 1.0; ty = 0.0 }
                // "In a line" when the sideways spread is under a millionth of the lengthways spread.
                return Spread(cx, cy, tx, ty, size, coincident = false, collinear = small <= 1e-12 * big)
            }
        }
    }
}
