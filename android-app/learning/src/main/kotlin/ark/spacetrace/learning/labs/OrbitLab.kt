package ark.spacetrace.learning.labs

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt

/**
 * What the child chose: a starting height above the ground and a sideways speed.
 * The object starts at (0, R + h), straight above Earth's centre, moving in +x (exactly sideways).
 */
data class OrbitLabInput(val startAltitudeKm: Double, val sidewaysSpeedKmS: Double)

enum class OrbitOutcome { HITS_EARTH, ORBIT, ESCAPE }

/** Explanation keys for the orbit lab. */
enum class OrbitExplanation(override val english: String) : LabExplanation {
    ON_THE_GROUND("It starts on the ground and is not fast enough to stay up. Try more speed, or start higher."),
    FALLS_STRAIGHT_DOWN("With no sideways speed, gravity pulls it straight down to the ground."),
    FALLS_BACK("It moves sideways, but gravity bends its path down to the ground. More speed would carry it further."),
    NEARLY_CIRCULAR_ORBIT("It keeps falling around Earth and never lands. That is an orbit, and this one is almost a circle."),
    OVAL_ORBIT_START_IS_HIGHEST("It stays in orbit on an oval path. It dips closer to Earth, then climbs back to where it started."),
    OVAL_ORBIT_START_IS_LOWEST("It stays in orbit on an oval path. It swings far out, slows down, then falls back round."),
    JUST_ESCAPES("This is exactly escape speed. It keeps slowing down but never quite stops, and never comes back."),
    ESCAPES("It is too fast for Earth's gravity to pull it back. It flies away and does not return."),
}

/**
 * The result of one orbit-lab run.
 *
 * @property path the path to draw, km, Earth's centre at the origin. Always 2..maxPoints points.
 *   ORBIT: one full lap, the last point equal to the first. HITS_EARTH: from the start to the point
 *   where it meets the surface. ESCAPE: from the start out to
 *   [OrbitLab.ESCAPE_PATH_RADIUS_FACTOR] × the start radius.
 * @property periodMinutes time for one lap; ORBIT only.
 * @property perigeeAltitudeKm lowest height above the ground. ORBIT and ESCAPE (where it is the
 *   start height); null for HITS_EARTH because the lowest point would be underground.
 * @property apogeeAltitudeKm greatest height above the ground. ORBIT and HITS_EARTH (where it is the
 *   start height); null for ESCAPE because there is no highest point.
 * @property minutesUntilImpact time from the start until it meets the surface; HITS_EARTH only.
 * @property circularSpeedKmS the sideways speed that gives a circle at the start height, √(μ/r).
 * @property escapeSpeedKmS the smallest speed that escapes from the start height, √(2μ/r).
 * @property pathMinutes minutes after the start for each point of [path] (same size, increasing),
 *   so the app can move a dot along the path at the true pace.
 * @property eccentricity how far the path is from a circle: 0 circle, between 0 and 1 oval,
 *   1 just escaping (or a straight fall), above 1 escaping.
 * @property explanation the key for the sentence shown to the child.
 */
data class OrbitLabResult(
    val outcome: OrbitOutcome,
    val path: List<P2>,
    val periodMinutes: Double?,
    val perigeeAltitudeKm: Double?,
    val apogeeAltitudeKm: Double?,
    val minutesUntilImpact: Double?,
    val circularSpeedKmS: Double,
    val escapeSpeedKmS: Double,
    val pathMinutes: List<Double>,
    val eccentricity: Double,
    val explanation: OrbitExplanation,
) {
    /** Default English explanation of this outcome. */
    fun explain(): String = explanation.english
}

/**
 * ORBIT LAB. Start at a height, pick a sideways speed, and see whether the object hits Earth,
 * stays in orbit, or escapes.
 *
 * **Model.** Two-body gravity: Earth is a point mass at the origin with
 * μ = [LabConstants.EARTH_MU_KM3_S2] = 398600.4418 km³/s², drawn as a sphere of mean radius
 * R = [LabConstants.EARTH_RADIUS_KM] = 6371.0 km. Nothing else acts on the object.
 *
 * **Classification** (analytic, not by stepping time). With r₀ = R + h and speed v at right
 * angles to the radius, the start point is an apsis (the nearest or farthest point of the path).
 * Let q = r₀·v²/μ = (v / circular speed)². Then
 *  - specific energy ε = v²/2 − μ/r₀ = (μ/r₀)(q/2 − 1), so ε ≥ 0 ⇔ q ≥ 2 → ESCAPE;
 *  - specific angular momentum h = r₀·v, semi-latus rectum p = h²/μ = r₀·q, eccentricity e = |q − 1|;
 *  - q < 1: the start is the highest point and the lowest is r_p = r₀·q/(2 − q);
 *    r_p < R → HITS_EARTH, otherwise ORBIT;
 *  - 1 ≤ q < 2: the start is the lowest point, the highest is r₀·q/(2 − q) → ORBIT.
 *
 * **Path and times** use the universal-variable form of Kepler's equation (Stumpff functions),
 * which is one formula for ovals, the parabola and hyperbolas, and also for a straight fall.
 *
 * **Rounding guards.** q within 1e-12 of 1 is treated as exactly circular and q within 1e-12 of 2 as
 * exactly escape speed, so feeding [OrbitLabResult.circularSpeedKmS] or
 * [OrbitLabResult.escapeSpeedKmS] back in gives the expected outcome. A lowest point less than
 * 1e-9 km (a thousandth of a millimetre) under the surface still counts as clearing it.
 */
object OrbitLab {
    val altitudeRangeKm: ClosedFloatingPointRange<Double> = 0.0..40_000.0
    val speedRangeKmS: ClosedFloatingPointRange<Double> = 0.0..12.0

    /** `maxPoints` is clamped into this range. */
    val maxPointsRange: IntRange = 8..4000

    /** An escape path is drawn until it is this many start radii from Earth's centre. */
    const val ESCAPE_PATH_RADIUS_FACTOR: Double = 6.0

    /** Below this eccentricity an orbit is described as "almost a circle". */
    const val NEARLY_CIRCULAR_ECCENTRICITY: Double = 0.01

    private const val Q_TOLERANCE = 1e-12
    private const val SURFACE_TOLERANCE_KM = 1e-9

    /** Circular-orbit speed √(μ/r) at a height, km/s. The height is clamped to [altitudeRangeKm]. */
    fun circularSpeedKmS(altitudeKm: Double): Double =
        sqrt(MU_EARTH / (R_EARTH + sanitize(altitudeKm, altitudeRangeKm, DEFAULT_ALTITUDE_KM)))

    /** Escape speed √(2μ/r) at a height, km/s: √2 times the circular speed. */
    fun escapeSpeedKmS(altitudeKm: Double): Double =
        sqrt(2.0 * MU_EARTH / (R_EARTH + sanitize(altitudeKm, altitudeRangeKm, DEFAULT_ALTITUDE_KM)))

    /**
     * Period of a circular orbit at a height, minutes: T = 2π·√(r³/μ) (Kepler's third law).
     * The height is clamped to [altitudeRangeKm].
     */
    fun circularPeriodMinutes(altitudeKm: Double): Double {
        val r = R_EARTH + sanitize(altitudeKm, altitudeRangeKm, DEFAULT_ALTITUDE_KM)
        return 2.0 * PI * sqrt(r * r * r / MU_EARTH) / 60.0
    }

    private const val DEFAULT_ALTITUDE_KM = 400.0
    private const val DEFAULT_SPEED_KM_S = 8.0

    /**
     * Ready-made starting points, all from 400 km:
     *  - `default`: 8.0 km/s, a little faster than circular, giving an oval orbit;
     *  - `too-slow`: 6.0 km/s, falls back to the ground;
     *  - `just-right`: exactly the circular speed for 400 km (about 7.67 km/s);
     *  - `escape`: 11.0 km/s, above the escape speed for 400 km (about 10.85 km/s).
     */
    val presets: Map<String, OrbitLabInput> = linkedMapOf(
        "default" to OrbitLabInput(DEFAULT_ALTITUDE_KM, DEFAULT_SPEED_KM_S),
        "too-slow" to OrbitLabInput(DEFAULT_ALTITUDE_KM, 6.0),
        "just-right" to OrbitLabInput(DEFAULT_ALTITUDE_KM, sqrt(MU_EARTH / (R_EARTH + DEFAULT_ALTITUDE_KM))),
        "escape" to OrbitLabInput(DEFAULT_ALTITUDE_KM, 11.0),
    )

    /**
     * The input the lab will really use: height clamped to [altitudeRangeKm], speed to
     * [speedRangeKmS]. A `NaN` becomes the `default` preset's value.
     */
    fun sanitize(input: OrbitLabInput): OrbitLabInput = OrbitLabInput(
        startAltitudeKm = sanitize(input.startAltitudeKm, altitudeRangeKm, DEFAULT_ALTITUDE_KM),
        sidewaysSpeedKmS = sanitize(input.sidewaysSpeedKmS, speedRangeKmS, DEFAULT_SPEED_KM_S),
    )

    /**
     * Runs the lab. [input] is first passed through [sanitize]; [maxPoints] is clamped to
     * [maxPointsRange]. Same input, same output: there is no randomness and no clock.
     */
    fun simulate(input: OrbitLabInput, maxPoints: Int = 400): OrbitLabResult {
        val clean = sanitize(input)
        val n = maxPoints.coerceIn(maxPointsRange.first, maxPointsRange.last)
        val h = clean.startAltitudeKm
        val v = clean.sidewaysSpeedKmS
        val r0 = R_EARTH + h
        val vCirc = sqrt(MU_EARTH / r0)
        val vEsc = sqrt(2.0 * MU_EARTH / r0)

        var q = r0 * v * v / MU_EARTH
        if (abs(q - 1.0) <= Q_TOLERANCE) q = 1.0
        if (abs(q - 2.0) <= Q_TOLERANCE) q = 2.0
        val state = Start(r0, v, q)
        val e = abs(q - 1.0)

        if (q >= 2.0) {
            val (path, minutes) = escapePath(state, n)
            return OrbitLabResult(
                outcome = OrbitOutcome.ESCAPE,
                path = path,
                periodMinutes = null,
                perigeeAltitudeKm = h,
                apogeeAltitudeKm = null,
                minutesUntilImpact = null,
                circularSpeedKmS = vCirc,
                escapeSpeedKmS = vEsc,
                pathMinutes = minutes,
                eccentricity = e,
                explanation = if (q == 2.0) OrbitExplanation.JUST_ESCAPES else OrbitExplanation.ESCAPES,
            )
        }

        val a = r0 / (2.0 - q)                    // semi-major axis, km
        val otherApsis = r0 * q / (2.0 - q)       // the apsis opposite the start, km from the centre

        if (q < 1.0 && otherApsis < R_EARTH - SURFACE_TOLERANCE_KM) {
            // Eccentric-anomaly angle ΔE travelled from the start (the highest point) to the surface:
            // r = r₀ − (1 − q)·a·(1 − cos ΔE) = R  ⇒  sin²(ΔE/2) = h / (2·(1 − q)·a).
            val half = (h / (2.0 * (1.0 - q) * a)).coerceIn(0.0, 1.0)
            val dE = 2.0 * asin(sqrt(half))
            val chiHit = sqrt(a) * dE
            val (path, minutes) = sampleUniform(state, chiHit, n)
            return OrbitLabResult(
                outcome = OrbitOutcome.HITS_EARTH,
                path = path,
                periodMinutes = null,
                perigeeAltitudeKm = null,
                apogeeAltitudeKm = h,
                minutesUntilImpact = minutes.last(),
                circularSpeedKmS = vCirc,
                escapeSpeedKmS = vEsc,
                pathMinutes = minutes,
                eccentricity = e,
                explanation = when {
                    h <= 0.0 -> OrbitExplanation.ON_THE_GROUND
                    v <= 0.0 -> OrbitExplanation.FALLS_STRAIGHT_DOWN
                    else -> OrbitExplanation.FALLS_BACK
                },
            )
        }

        val periodS = 2.0 * PI * sqrt(a * a * a / MU_EARTH)
        val (path, minutes) = orbitPath(state, a, periodS, n)
        val otherAltitude = (otherApsis - R_EARTH).coerceAtLeast(0.0)
        return OrbitLabResult(
            outcome = OrbitOutcome.ORBIT,
            path = path,
            periodMinutes = periodS / 60.0,
            perigeeAltitudeKm = if (q < 1.0) otherAltitude else h,
            apogeeAltitudeKm = if (q < 1.0) h else otherAltitude,
            minutesUntilImpact = null,
            circularSpeedKmS = vCirc,
            escapeSpeedKmS = vEsc,
            pathMinutes = minutes,
            eccentricity = e,
            explanation = when {
                e < NEARLY_CIRCULAR_ECCENTRICITY -> OrbitExplanation.NEARLY_CIRCULAR_ORBIT
                q < 1.0 -> OrbitExplanation.OVAL_ORBIT_START_IS_HIGHEST
                else -> OrbitExplanation.OVAL_ORBIT_START_IS_LOWEST
            },
        )
    }

    /**
     * What the model leaves out. Each line is safe to show beside the lab.
     */
    val limits: List<String> = listOf(
        "No air. Thin air slows real low satellites, and below about 200 km they soon come down.",
        "Earth does not spin here. A real launch gets a small push from Earth's spin.",
        "Earth's pull is treated as coming from one point at its centre.",
        "The real Earth is slightly squashed, and the Moon and Sun also pull. Those slowly change real orbits.",
        "No engines fire after the start, so there are no course changes.",
        "There is no rocket: the object simply begins at its height, already moving sideways.",
        "The ground is a smooth ball, with no mountains or buildings to hit.",
    )

    // ---- internals ------------------------------------------------------------------------

    /** The start state: radius r₀ (km), sideways speed v (km/s) and q = r₀v²/μ. */
    private class Start(val r0: Double, val v: Double, val q: Double) {
        /** α = 1/a = (2 − q)/r₀, in 1/km: positive for ovals, 0 parabola, negative hyperbola. */
        val alpha: Double = (2.0 - q) / r0
    }

    private class Sample(val point: P2, val seconds: Double, val radiusKm: Double)

    /**
     * Position and time at universal anomaly χ (km^½) for a start at an apsis (radial speed 0):
     *
     *     z = αχ²
     *     r = r₀ + (q − 1)·χ²·C(z)
     *     √μ·t = (q − 1)·χ³·S(z) + r₀·χ
     *     f = 1 − χ²·C(z)/r₀            g = t − χ³·S(z)/√μ
     *     position = f·(0, r₀) + g·(v, 0)
     *
     * (Bate, Mueller & White, "Fundamentals of Astrodynamics", universal-variable formulation.)
     */
    private fun sampleAt(s: Start, chi: Double): Sample {
        val z = s.alpha * chi * chi
        val c = stumpffC(z)
        val bigS = stumpffS(z)
        val chi2c = chi * chi * c
        val chi3s = chi * chi * chi * bigS
        val sqrtMu = sqrt(MU_EARTH)
        val t = ((s.q - 1.0) * chi3s + s.r0 * chi) / sqrtMu
        val g = ((s.q - 2.0) * chi3s + s.r0 * chi) / sqrtMu
        return Sample(
            point = P2(g * s.v, s.r0 - chi2c),
            seconds = t,
            radiusKm = s.r0 + (s.q - 1.0) * chi2c,
        )
    }

    /** `count` samples evenly spaced in χ from 0 to [chiEnd]. */
    private fun sampleUniform(s: Start, chiEnd: Double, count: Int): Pair<List<P2>, List<Double>> {
        val points = ArrayList<P2>(count)
        val minutes = ArrayList<Double>(count)
        for (k in 0 until count) {
            val sample = sampleAt(s, chiEnd * k / (count - 1))
            points += sample.point
            minutes += sample.seconds / 60.0
        }
        return points to minutes
    }

    private fun escapePath(s: Start, count: Int): Pair<List<P2>, List<Double>> {
        // r(χ) rises steadily from r₀. Since C(z) ≥ 1/2 for z ≤ 0 and q − 1 ≥ 1, r ≥ r₀ + χ²/2,
        // so the radius 6·r₀ is reached no later than χ = √(10·r₀). Bisect on that bracket.
        val target = ESCAPE_PATH_RADIUS_FACTOR * s.r0
        var lo = 0.0
        var hi = sqrt(2.0 * (ESCAPE_PATH_RADIUS_FACTOR - 1.0) * s.r0)
        repeat(200) {
            val mid = 0.5 * (lo + hi)
            if (sampleAt(s, mid).radiusKm < target) lo = mid else hi = mid
        }
        return sampleUniform(s, 0.5 * (lo + hi), count)
    }

    /**
     * One full lap. Half the points are evenly spaced in direction as seen from Earth's centre
     * (smooth near Earth) and half evenly spaced in eccentric anomaly (smooth at the far end of a
     * long oval); for a circle the two sets interleave into evenly spaced points.
     */
    private fun orbitPath(s: Start, a: Double, periodS: Double, count: Int): Pair<List<P2>, List<Double>> {
        val m = (count - 1) / 2
        val sweeps = ArrayList<Double>(2 * m + 1)   // eccentric-anomaly angle travelled, 0..2π
        val rootNear = sqrt(2.0 - s.q)
        val rootFar = sqrt(s.q)
        for (k in 0..m) {
            val half = PI * k / m                     // half the direction angle from the start
            sweeps += 2.0 * atan2(rootNear * sin(half), rootFar * cos(half))
        }
        for (j in 0 until m) sweeps += 2.0 * PI * (j + 0.5) / m
        sweeps.sort()

        val rootA = sqrt(a)
        val points = ArrayList<P2>(sweeps.size)
        val minutes = ArrayList<Double>(sweeps.size)
        for (i in sweeps.indices) {
            if (i == sweeps.lastIndex) {
                points += points.first()              // close the lap exactly
                minutes += periodS / 60.0
            } else {
                val sample = sampleAt(s, rootA * sweeps[i])
                points += sample.point
                minutes += sample.seconds / 60.0
            }
        }
        return points to minutes
    }

    /** Stumpff C(z) = (1 − cos√z)/z, written with half angles so it is accurate for every z. */
    internal fun stumpffC(z: Double): Double {
        if (abs(z) < 1e-12) return 0.5 - z / 24.0
        val root = sqrt(abs(z))
        val half = if (z > 0.0) sin(root / 2.0) else sinh(root / 2.0)
        return 2.0 * half * half / abs(z)
    }

    /** Stumpff S(z) = (√z − sin√z)/√z³; a power series near zero where that form loses digits. */
    internal fun stumpffS(z: Double): Double {
        if (abs(z) < 1.0) {
            // S(z) = Σ (−z)^k / (2k+3)!  — 14 terms are far below rounding for |z| < 1.
            var term = 1.0 / 6.0
            var sum = term
            for (k in 1..14) {
                term *= -z / ((2.0 * k + 2.0) * (2.0 * k + 3.0))
                sum += term
            }
            return sum
        }
        val root = sqrt(abs(z))
        return if (z > 0.0) (root - sin(root)) / (root * root * root)
        else (sinh(root) - root) / (root * root * root)
    }
}
