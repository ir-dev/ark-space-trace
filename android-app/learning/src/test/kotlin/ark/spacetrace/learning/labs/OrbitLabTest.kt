package ark.spacetrace.learning.labs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

class OrbitLabTest {

    private fun run(h: Double, v: Double, n: Int = 400) = OrbitLab.simulate(OrbitLabInput(h, v), n)

    // ---- headline numbers ------------------------------------------------------------------

    @Test
    fun circularSpeedAt400KmIsAbout7Point67KmS() {
        // v = √(μ/r) = √(398600.4418 / 6771) = √58.8688... = 7.6726 km/s
        val expected = sqrt(TEST_MU / (TEST_R + 400.0))
        assertEquals(7.6726, expected, 1e-4)
        assertEquals(expected, OrbitLab.circularSpeedKmS(400.0), 1e-12)
        assertEquals(expected, run(400.0, 5.0).circularSpeedKmS, 1e-12)
        assertEquals(7.67, run(400.0, 5.0).circularSpeedKmS, 0.005)
    }

    @Test
    fun escapeSpeedIsRootTwoTimesCircularSpeed() {
        for (h in listOf(0.0, 400.0, 1200.0, 20_000.0, 40_000.0)) {
            val r = run(h, 3.0)
            assertEquals(sqrt(2.0) * r.circularSpeedKmS, r.escapeSpeedKmS, 1e-12)
            assertEquals(r.escapeSpeedKmS, OrbitLab.escapeSpeedKmS(h), 1e-12)
        }
        assertEquals(10.8507, run(400.0, 3.0).escapeSpeedKmS, 1e-4)
    }

    @Test
    fun periodAt400KmFromKeplersThirdLaw() {
        // Kepler's third law, T = 2π·√(r³/μ), with r = 6371.0 + 400 = 6771.0 km:
        //   r³        = 6771³                 = 310 426 252 011 km³
        //   r³/μ      = 3.10426252011e11 / 398600.4418 = 778 790.54 s²
        //   √(r³/μ)   = 882.4911 s
        //   T         = 2π × 882.4911         = 5544.86 s = 92.414 min
        // (The often-quoted 92.6 min uses the equatorial radius 6378.137 km; with the mean radius
        //  6371.0 km that this lab is required to use, the same law gives 92.41 min.)
        val r = 6771.0
        assertEquals(310_426_252_011.0, r * r * r, 1.0)
        val seconds = 2.0 * PI * sqrt(r * r * r / TEST_MU)
        assertEquals(5544.86, seconds, 0.01)
        assertEquals(92.414, seconds / 60.0, 0.001)
        assertEquals(seconds / 60.0, OrbitLab.circularPeriodMinutes(400.0), 1e-9)

        val result = run(400.0, OrbitLab.circularSpeedKmS(400.0))
        assertEquals(OrbitOutcome.ORBIT, result.outcome)
        assertEquals(seconds / 60.0, result.periodMinutes!!, 1e-9)
        // The same law with the equatorial radius reproduces the familiar figure.
        assertEquals(92.56, 2.0 * PI * sqrt(6778.137 * 6778.137 * 6778.137 / TEST_MU) / 60.0, 0.01)
    }

    @Test
    fun geostationaryRadiusGivesAbout1436Minutes() {
        // r = 42 164 km: T = 2π·√(42164³/398600.4418) = 86 163.6 s = 1436.06 min (one sidereal day).
        val geoAltitude = 42_164.0 - TEST_R     // 35 793 km above the mean-radius sphere
        val result = run(geoAltitude, sqrt(TEST_MU / 42_164.0))
        assertEquals(OrbitOutcome.ORBIT, result.outcome)
        assertEquals(1436.06, result.periodMinutes!!, 0.01)
        assertEquals(geoAltitude, result.perigeeAltitudeKm!!, 1e-6)
        assertEquals(geoAltitude, result.apogeeAltitudeKm!!, 1e-6)
    }

    // ---- presets ---------------------------------------------------------------------------

    @Test
    fun presetsHaveExactlyTheAgreedKeysAndOutcomes() {
        assertEquals(listOf("default", "too-slow", "just-right", "escape"), OrbitLab.presets.keys.toList())
        assertEquals(OrbitOutcome.ORBIT, OrbitLab.simulate(OrbitLab.presets.getValue("default")).outcome)
        assertEquals(OrbitOutcome.HITS_EARTH, OrbitLab.simulate(OrbitLab.presets.getValue("too-slow")).outcome)
        assertEquals(OrbitOutcome.ESCAPE, OrbitLab.simulate(OrbitLab.presets.getValue("escape")).outcome)
        val circle = OrbitLab.simulate(OrbitLab.presets.getValue("just-right"))
        assertEquals(OrbitOutcome.ORBIT, circle.outcome)
        assertEquals(0.0, circle.eccentricity, 0.0)
        assertEquals(400.0, circle.perigeeAltitudeKm!!, 1e-9)
        assertEquals(400.0, circle.apogeeAltitudeKm!!, 1e-9)
        assertEquals(OrbitExplanation.NEARLY_CIRCULAR_ORBIT, circle.explanation)
        for (input in OrbitLab.presets.values) assertEquals(input, OrbitLab.sanitize(input))
    }

    // ---- boundary cases --------------------------------------------------------------------

    @Test
    fun exactlyCircularStaysAtOneHeight() {
        for (h in listOf(0.0, 400.0, 35_793.0)) {
            val result = run(h, OrbitLab.circularSpeedKmS(h))
            assertEquals(OrbitOutcome.ORBIT, result.outcome)
            for (p in result.path) assertEquals(TEST_R + h, p.radius(), 1e-8)
            assertEquals(h, result.perigeeAltitudeKm!!, 1e-9)
            assertEquals(h, result.apogeeAltitudeKm!!, 1e-9)
            assertNull(result.minutesUntilImpact)
        }
    }

    @Test
    fun exactlyEscapeSpeedEscapes() {
        val result = run(400.0, OrbitLab.escapeSpeedKmS(400.0))
        assertEquals(OrbitOutcome.ESCAPE, result.outcome)
        assertEquals(OrbitExplanation.JUST_ESCAPES, result.explanation)
        assertEquals(1.0, result.eccentricity, 0.0)
        assertNull(result.periodMinutes)
        assertNull(result.apogeeAltitudeKm)
        assertEquals(400.0, result.perigeeAltitudeKm!!, 0.0)
        // A parabola from its lowest point: r = p / (1 + cos φ) with p = 2·r₀.
        val r0 = TEST_R + 400.0
        for (p in result.path) {
            val phi = atan2(p.x, p.y)
            assertEquals(2.0 * r0 / (1.0 + cos(phi)), p.radius(), 1e-6)
        }
        assertEquals(OrbitLab.ESCAPE_PATH_RADIUS_FACTOR * r0, result.path.last().radius(), 1e-6)

        // A hair under escape speed is still (a very long) orbit; a hair over escapes.
        val under = run(400.0, OrbitLab.escapeSpeedKmS(400.0) * (1.0 - 1e-6))
        assertEquals(OrbitOutcome.ORBIT, under.outcome)
        assertFinite("period", under.periodMinutes)
        assertFinite("apogee", under.apogeeAltitudeKm)
        assertEquals(OrbitOutcome.ESCAPE, run(400.0, OrbitLab.escapeSpeedKmS(400.0) * (1.0 + 1e-6)).outcome)
    }

    @Test
    fun zeroSpeedFallsStraightDown() {
        val result = run(400.0, 0.0)
        assertEquals(OrbitOutcome.HITS_EARTH, result.outcome)
        assertEquals(OrbitExplanation.FALLS_STRAIGHT_DOWN, result.explanation)
        assertEquals(1.0, result.eccentricity, 0.0)
        for (p in result.path) assertEquals(0.0, p.x, 0.0)
        for (i in 1 until result.path.size) assertTrue(result.path[i].y < result.path[i - 1].y)
        assertEquals(TEST_R + 400.0, result.path.first().y, 1e-9)
        assertEquals(TEST_R, result.path.last().y, 1e-9)
        // Independent closed form for a straight fall from rest at r₀ to radius R:
        //   t = √(r₀³/(2μ)) · [ acos(√(R/r₀)) + √((R/r₀)(1 − R/r₀)) ]
        val r0 = TEST_R + 400.0
        val u = TEST_R / r0
        val seconds = sqrt(r0 * r0 * r0 / (2.0 * TEST_MU)) * (acos(sqrt(u)) + sqrt(u * (1.0 - u)))
        assertEquals(seconds / 60.0, result.minutesUntilImpact!!, 1e-9)
        assertEquals(5.005, result.minutesUntilImpact!!, 0.001)
        assertEquals(400.0, result.apogeeAltitudeKm!!, 0.0)
        assertNull(result.perigeeAltitudeKm)
        assertNull(result.periodMinutes)
    }

    @Test
    fun altitudeZero() {
        // On the ground and too slow: it is already down.
        val slow = run(0.0, 5.0)
        assertEquals(OrbitOutcome.HITS_EARTH, slow.outcome)
        assertEquals(OrbitExplanation.ON_THE_GROUND, slow.explanation)
        assertEquals(0.0, slow.minutesUntilImpact!!, 0.0)
        assertTrue(slow.path.size >= 2)
        for (p in slow.path) assertEquals(P2(0.0, TEST_R), p)

        val still = run(0.0, 0.0)
        assertEquals(OrbitOutcome.HITS_EARTH, still.outcome)
        assertEquals(0.0, still.minutesUntilImpact!!, 0.0)

        // Exactly circular speed at the surface skims the (airless, smooth) ground: an orbit.
        val skim = run(0.0, OrbitLab.circularSpeedKmS(0.0))
        assertEquals(OrbitOutcome.ORBIT, skim.outcome)
        assertEquals(0.0, skim.perigeeAltitudeKm!!, 1e-9)
        // v = √(398600.4418/6371) = 7.9098 km/s; T = 2π·√(6371³/μ) = 84.35 min
        assertEquals(7.9098, skim.circularSpeedKmS, 1e-4)
        assertEquals(84.35, skim.periodMinutes!!, 0.01)

        // Faster than circular from the surface: the start is the lowest point, so it orbits.
        val fast = run(0.0, 9.0)
        assertEquals(OrbitOutcome.ORBIT, fast.outcome)
        assertEquals(0.0, fast.perigeeAltitudeKm!!, 0.0)
        assertTrue(fast.apogeeAltitudeKm!! > 0.0)
    }

    @Test
    fun grazingPerigeeIsTheBoundaryBetweenOrbitAndImpact() {
        // From 400 km, the speed whose lowest point is exactly at the surface:
        // r_p = r₀·q/(2 − q) = R  ⇒  q = 2R/(r₀ + R), v = √(q·μ/r₀).
        val r0 = TEST_R + 400.0
        val v = sqrt(2.0 * TEST_R / (r0 + TEST_R) * TEST_MU / r0)
        assertEquals(OrbitOutcome.ORBIT, run(400.0, v * (1.0 + 1e-9)).outcome)
        assertEquals(OrbitOutcome.HITS_EARTH, run(400.0, v * (1.0 - 1e-9)).outcome)
        assertEquals(7.555, v, 0.001)
    }

    // ---- analytic checks -------------------------------------------------------------------

    @Test
    fun apsidesMatchEnergyAndAngularMomentum() {
        for ((h, v) in listOf(400.0 to 8.0, 400.0 to 7.6, 1000.0 to 8.5, 20_000.0 to 3.0, 300.0 to 10.5, 35_793.0 to 3.5)) {
            val result = run(h, v)
            assertEquals("h=$h v=$v", OrbitOutcome.ORBIT, result.outcome)
            val r0 = TEST_R + h
            val energy = v * v / 2.0 - TEST_MU / r0                 // km²/s²
            val momentum = r0 * v                                    // km²/s
            val a = -TEST_MU / (2.0 * energy)
            val e = sqrt(max(0.0, 1.0 + 2.0 * energy * momentum * momentum / (TEST_MU * TEST_MU)))
            assertEquals(a * (1.0 - e) - TEST_R, result.perigeeAltitudeKm!!, 1e-6 * a)
            assertEquals(a * (1.0 + e) - TEST_R, result.apogeeAltitudeKm!!, 1e-6 * a)
            assertEquals(e, result.eccentricity, 1e-7)
            assertEquals(2.0 * PI * sqrt(a * a * a / TEST_MU) / 60.0, result.periodMinutes!!, 1e-9 * result.periodMinutes!!)
            // The lap is closed, and the drawn path really reaches both apsides.
            assertEquals(result.path.first(), result.path.last())
            assertEquals(result.periodMinutes!!, result.pathMinutes.last(), 0.0)
            assertEquals(result.perigeeAltitudeKm!!, result.path.minOf { it.radius() } - TEST_R, 1e-6 * a)
            assertEquals(result.apogeeAltitudeKm!!, result.path.maxOf { it.radius() } - TEST_R, 2e-4 * a)
        }
    }

    @Test
    fun everyPathPointLiesOnTheConic() {
        // Independent polar equation of a conic with focus at Earth's centre and an apsis at the
        // top: r(φ) = r₀·q / (1 + (q − 1)·cos φ), φ clockwise from the start, q = r₀v²/μ.
        for ((h, v) in sweep()) {
            val result = run(h, v, 200)
            if (v == 0.0) continue                     // a straight line, checked separately
            val r0 = TEST_R + h
            val q = r0 * v * v / TEST_MU
            for (p in result.path) {
                val phi = atan2(p.x, p.y)
                val expected = r0 * q / (1.0 + (q - 1.0) * cos(phi))
                assertEquals("h=$h v=$v", expected, p.radius(), 1e-9 * max(expected, p.radius()) + 1e-7)
            }
        }
    }

    @Test
    fun impactTimeMatchesKeplersEquation() {
        // Classical Kepler's equation, written out independently: M = E − e·sin E, t = M/n.
        for ((h, v) in listOf(400.0 to 6.0, 400.0 to 7.5, 2000.0 to 4.0, 30_000.0 to 1.0, 100.0 to 0.5)) {
            val result = run(h, v)
            assertEquals(OrbitOutcome.HITS_EARTH, result.outcome)
            val r0 = TEST_R + h
            val q = r0 * v * v / TEST_MU
            val a = r0 / (2.0 - q)
            val e = 1.0 - q
            val n = sqrt(TEST_MU / (a * a * a))
            // r = a(1 − e·cos E); the start is the apoapsis (E = π); the surface is met at E > π.
            val eHit = 2.0 * PI - acos(((1.0 - TEST_R / a) / e).coerceIn(-1.0, 1.0))
            val seconds = ((eHit - e * sin(eHit)) - PI) / n
            assertEquals("h=$h v=$v", seconds / 60.0, result.minutesUntilImpact!!, 1e-9 * seconds + 1e-9)
            assertEquals(result.minutesUntilImpact!!, result.pathMinutes.last(), 0.0)
            assertEquals(TEST_R, result.path.last().radius(), 1e-6)
            for (p in result.path) assertTrue(p.radius() >= TEST_R - 1e-6)
        }
    }

    // ---- cross-check against an independent numerical integration --------------------------

    @Test
    fun analyticPathAgreesWithRk4Integration() {
        // Tolerance: 1e-6 km (1 mm).
        // RK4 with steps of at most 1 s has a global error that scales as (n·dt)⁴ per radian
        // travelled, n being the angular rate (at most ~1.2e-3 rad/s here): about 2e-12 of the
        // radius per radian, so of the order of 1e-8 km over these paths. Rounding over up to
        // ~2e5 steps adds roughly 1e-16 × 4e4 km × √(2e5) ≈ 2e-9 km. The measured worst case
        // (printed below) is about 3e-8 km. 1 mm is therefore some 30 times looser than what the two
        // methods actually achieve, yet a billion times finer than anything a screen can show, and
        // any real error in the formulas (a wrong sign, period or anomaly) would miss by kilometres.
        val cases = listOf(
            400.0 to 8.0,                              // oval orbit, start lowest
            400.0 to 7.6,                              // oval orbit, start highest
            400.0 to OrbitLab.circularSpeedKmS(400.0), // circle
            400.0 to 6.0,                              // falls back
            400.0 to 0.0,                              // straight fall
            2000.0 to 3.0,                             // steep fall from higher up
            400.0 to 10.0,                             // long oval (e ≈ 0.70)
            400.0 to OrbitLab.escapeSpeedKmS(400.0),   // parabola
            400.0 to 11.0,                             // hyperbola
            0.0 to 12.0,                               // fastest allowed, from the surface
            40_000.0 to 2.0,                           // high start
        )
        var worst = 0.0
        for ((h, v) in cases) {
            val result = run(h, v, 60)
            val rk = Rk4(0.0, TEST_R + h, v, 0.0)
            for (i in result.path.indices) {
                rk.advanceTo(result.pathMinutes[i] * 60.0, 1.0)
                val error = dist(result.path[i], P2(rk.x, rk.y))
                worst = max(worst, error)
                assertTrue("h=$h v=$v point $i differs by $error km", error < 1e-6)
            }
        }
        assertTrue(worst < 1e-6)
        println("OrbitLab: largest difference between the analytic path and RK4 = $worst km")
    }

    @Test
    fun rk4AlsoReachesTheSurfaceAtTheReportedImpactTime() {
        val result = run(400.0, 6.0)
        val rk = Rk4(0.0, TEST_R + 400.0, 6.0, 0.0)
        rk.advanceTo(result.minutesUntilImpact!! * 60.0, 0.5)
        assertEquals(TEST_R, P2(rk.x, rk.y).radius(), 1e-6)
        // One second earlier it is still above the ground.
        val before = Rk4(0.0, TEST_R + 400.0, 6.0, 0.0)
        before.advanceTo(result.minutesUntilImpact!! * 60.0 - 1.0, 0.5)
        assertTrue(P2(before.x, before.y).radius() > TEST_R)
    }

    // ---- shape of the output ---------------------------------------------------------------

    private fun sweep(): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>()
        for (h in listOf(0.0, 1.0, 150.0, 400.0, 1200.0, 8000.0, 20_000.0, 35_793.0, 40_000.0)) {
            var v = 0.0
            while (v <= 12.0 + 1e-9) { out += h to v; v += 0.25 }
            out += h to OrbitLab.circularSpeedKmS(h)
            out += h to OrbitLab.escapeSpeedKmS(h).coerceAtMost(12.0)
        }
        return out
    }

    @Test
    fun everyResultIsFiniteWellFormedAndConsistentWithTheEnergyRule() {
        for ((h, v) in sweep()) {
            val result = run(h, v, 120)
            val label = "h=$h v=$v"
            assertTrue(label, result.path.size in 2..120)
            assertEquals(label, result.path.size, result.pathMinutes.size)
            result.path.forEach { assertFinite(label, it) }
            result.pathMinutes.forEach { assertFinite(label, it) }
            for (i in 1 until result.pathMinutes.size) assertTrue(label, result.pathMinutes[i] >= result.pathMinutes[i - 1])
            assertEquals(label, 0.0, result.pathMinutes.first(), 0.0)
            assertEquals(label, P2(0.0, TEST_R + h), result.path.first())
            listOf(result.periodMinutes, result.perigeeAltitudeKm, result.apogeeAltitudeKm, result.minutesUntilImpact,
                result.circularSpeedKmS, result.escapeSpeedKmS, result.eccentricity).forEach { assertFinite(label, it) }
            for (p in result.path) assertTrue("$label dips underground", p.radius() >= TEST_R - 1e-6)
            assertChildFriendly(result.explain())

            // Independent classification from specific energy and the lowest point.
            val r0 = TEST_R + h
            val energy = v * v / 2.0 - TEST_MU / r0
            val q = r0 * v * v / TEST_MU
            val nearBoundary = abs(q - 2.0) < 1e-9 || abs(q - 1.0) < 1e-9 ||
                (q < 1.0 && abs(r0 * q / (2.0 - q) - TEST_R) < 1e-6)
            if (!nearBoundary) {
                val expected = when {
                    energy >= 0.0 -> OrbitOutcome.ESCAPE
                    q < 1.0 && r0 * q / (2.0 - q) < TEST_R -> OrbitOutcome.HITS_EARTH
                    else -> OrbitOutcome.ORBIT
                }
                assertEquals(label, expected, result.outcome)
            }
            when (result.outcome) {
                OrbitOutcome.ORBIT -> {
                    assertNotNull(result.periodMinutes); assertNotNull(result.perigeeAltitudeKm)
                    assertNotNull(result.apogeeAltitudeKm); assertNull(result.minutesUntilImpact)
                    assertTrue(label, result.perigeeAltitudeKm!! >= 0.0)
                    assertTrue(label, result.apogeeAltitudeKm!! >= result.perigeeAltitudeKm!!)
                }
                OrbitOutcome.HITS_EARTH -> {
                    assertNull(result.periodMinutes); assertNull(result.perigeeAltitudeKm)
                    assertNotNull(result.minutesUntilImpact)
                    assertTrue(label, result.minutesUntilImpact!! >= 0.0)
                }
                OrbitOutcome.ESCAPE -> {
                    assertNull(result.periodMinutes); assertNull(result.apogeeAltitudeKm); assertNull(result.minutesUntilImpact)
                    assertEquals(label, OrbitLab.ESCAPE_PATH_RADIUS_FACTOR * r0, result.path.last().radius(), 1e-6 * r0)
                }
            }
        }
    }

    @Test
    fun circularPathPointsAreEvenlySpaced() {
        val result = run(400.0, OrbitLab.circularSpeedKmS(400.0), 401)
        assertEquals(401, result.path.size)
        val gaps = (1 until result.path.size).map { dist(result.path[it], result.path[it - 1]) }
        assertEquals(gaps.min(), gaps.max(), 1e-6)
        // and evenly spaced in time: a circle is flown at constant speed
        val steps = (1 until result.pathMinutes.size).map { result.pathMinutes[it] - result.pathMinutes[it - 1] }
        assertEquals(steps.min(), steps.max(), 1e-9)
    }

    @Test
    fun inputsAreClampedAndNeverProduceNaN() {
        val odd = listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -1.0, -1e300, 1e300, 0.0, Double.MIN_VALUE, -0.0)
        for (h in odd) for (v in odd) for (n in listOf(Int.MIN_VALUE, -5, 0, 1, 2, 9, 400, Int.MAX_VALUE)) {
            val result = OrbitLab.simulate(OrbitLabInput(h, v), n)
            assertTrue(result.path.size in 2..OrbitLab.maxPointsRange.last)
            result.path.forEach { assertFinite("h=$h v=$v", it) }
            result.pathMinutes.forEach { assertFinite("h=$h v=$v", it) }
            listOf(result.periodMinutes, result.perigeeAltitudeKm, result.apogeeAltitudeKm, result.minutesUntilImpact,
                result.circularSpeedKmS, result.escapeSpeedKmS, result.eccentricity).forEach { assertFinite("h=$h v=$v", it) }
            val clean = OrbitLab.sanitize(OrbitLabInput(h, v))
            assertTrue(clean.startAltitudeKm in OrbitLab.altitudeRangeKm)
            assertTrue(clean.sidewaysSpeedKmS in OrbitLab.speedRangeKmS)
        }
        assertEquals(OrbitLabInput(400.0, 8.0), OrbitLab.sanitize(OrbitLabInput(Double.NaN, Double.NaN)))
        assertEquals(OrbitLabInput(40_000.0, 0.0), OrbitLab.sanitize(OrbitLabInput(Double.POSITIVE_INFINITY, -3.0)))
        assertEquals(8, OrbitLab.simulate(OrbitLabInput(400.0, 11.0), 1).path.size)
    }

    @Test
    fun sameInputGivesTheSameOutput() {
        for (input in OrbitLab.presets.values) assertEquals(OrbitLab.simulate(input), OrbitLab.simulate(input))
    }

    @Test
    fun stumpffFunctionsMatchTheirDefinitionsAndAreContinuous() {
        // C(z) = (1 − cos√z)/z, S(z) = (√z − sin√z)/√z³ for z > 0; cosh/sinh forms for z < 0.
        for (z in listOf(0.5, 1.5, 4.0, 39.0)) {
            val s = sqrt(z)
            assertEquals((1.0 - cos(s)) / z, OrbitLab.stumpffC(z), 1e-14)
            assertEquals((s - sin(s)) / (s * s * s), OrbitLab.stumpffS(z), 1e-13)
        }
        for (z in listOf(-0.5, -1.5, -40.0)) {
            val s = sqrt(-z)
            assertEquals((kotlin.math.cosh(s) - 1.0) / -z, OrbitLab.stumpffC(z), 1e-12 * OrbitLab.stumpffC(z))
            assertEquals((kotlin.math.sinh(s) - s) / (s * s * s), OrbitLab.stumpffS(z), 1e-12 * OrbitLab.stumpffS(z))
        }
        assertEquals(0.5, OrbitLab.stumpffC(0.0), 0.0)
        assertEquals(1.0 / 6.0, OrbitLab.stumpffS(0.0), 1e-16)
        assertEquals(OrbitLab.stumpffS(1.0 - 1e-12), OrbitLab.stumpffS(1.0 + 1e-12), 1e-12)
        assertEquals(OrbitLab.stumpffS(-1.0 - 1e-12), OrbitLab.stumpffS(-1.0 + 1e-12), 1e-12)
    }
}
