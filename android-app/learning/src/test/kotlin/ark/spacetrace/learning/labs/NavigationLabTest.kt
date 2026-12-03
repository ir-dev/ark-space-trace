package ark.spacetrace.learning.labs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

class NavigationLabTest {

    private val a = Beacon("A", P2(0.0, 0.0))
    private val b = Beacon("B", P2(90.0, 40.0))
    private val c = Beacon("C", P2(30.0, 100.0))
    private val receiver = P2(30.0, 40.0)

    private fun assertPoint(expected: P2, actual: P2, tolerance: Double) {
        assertEquals(expected.x, actual.x, tolerance)
        assertEquals(expected.y, actual.y, tolerance)
    }

    private fun rmsMisfit(beacons: List<Beacon>, m: List<RangeMeasurement>, p: P2): Double {
        var s = 0.0
        for (r in m) {
            val beacon = beacons.first { it.id == r.beaconId }
            val f = hypot(p.x - beacon.position.x, p.y - beacon.position.y) - r.rangeKm
            s += f * f
        }
        return sqrt(s / m.size)
    }

    @Test
    fun presetsTellOneStoryWithOneHiddenReceiver() {
        assertEquals(listOf("default", "two-circles", "three-circles"), NavigationLab.presets.keys.toList())
        assertEquals(listOf(4, 2, 3), NavigationLab.presets.values.map { it.first.size })
        // The default kit starts with the same beacons as the other two examples.
        assertEquals(NavigationLab.presets.getValue("three-circles").first, NavigationLab.presets.getValue("default").first.take(3))
        assertEquals(NavigationLab.presets.getValue("two-circles").first, NavigationLab.presets.getValue("default").first.take(2))
        // 16-63-65 triangle: the fourth beacon is exactly 65 km from the receiver.
        assertEquals(65.0, NavigationLab.ranges(NavigationLab.presets.getValue("default").first, receiver)[3].rangeKm, 1e-12)
        for ((beacons, hidden) in NavigationLab.presets.values) assertEquals(receiver, hidden)
        val (beacons, hidden) = NavigationLab.presets.getValue("three-circles")
        assertEquals(listOf(a, b, c), beacons)
        // Whole-number distances: 3-4-5 triangles. √(30² + 40²) = 50, √(60² + 0²) = 60, √(0² + 60²) = 60.
        assertEquals(listOf(RangeMeasurement("A", 50.0), RangeMeasurement("B", 60.0), RangeMeasurement("C", 60.0)),
            NavigationLab.ranges(beacons, hidden))

        val kit = NavigationLab.presets.getValue("default")
        assertTrue(NavigationLab.fix(kit.first, NavigationLab.ranges(kit.first.take(1), kit.second)) is FixResult.Ring)
        val all = NavigationLab.fix(kit.first, NavigationLab.ranges(kit.first, kit.second)) as FixResult.OnePoint
        assertEquals(receiver.x, all.p.x, 1e-9); assertEquals(receiver.y, all.p.y, 1e-9)
        val two = NavigationLab.presets.getValue("two-circles")
        assertTrue(NavigationLab.fix(two.first, NavigationLab.ranges(two.first, two.second)) is FixResult.TwoPoints)
        assertTrue(NavigationLab.fix(beacons, NavigationLab.ranges(beacons, hidden)) is FixResult.OnePoint)
    }

    @Test
    fun oneDistanceGivesARing() {
        val result = NavigationLab.fix(listOf(a, b, c), listOf(RangeMeasurement("B", 60.0)))
        assertEquals(FixResult.Ring(b, 60.0), result)
        assertEquals(FixExplanation.RING, result.explanation)
        assertChildFriendly(result.explain())
    }

    @Test
    fun twoCirclesCrossAtTwoPointsAndOneIsTheReceiver() {
        val beacons = listOf(a, b)
        val result = NavigationLab.fix(beacons, NavigationLab.ranges(beacons, receiver)) as FixResult.TwoPoints
        val (near, far) = if (dist(result.a, receiver) < dist(result.b, receiver)) result.a to result.b else result.b to result.a
        assertPoint(receiver, near, 1e-9)
        // Both points are exactly 50 km from A and 60 km from B.
        for (p in listOf(result.a, result.b)) {
            assertEquals(50.0, dist(p, a.position), 1e-9)
            assertEquals(60.0, dist(p, b.position), 1e-9)
        }
        // The other point is the mirror image of the receiver in the line A–B.
        // Mirror of (30, 40) in the line through (0,0) and (90,40): worked independently below.
        val ux = 90.0 / hypot(90.0, 40.0); val uy = 40.0 / hypot(90.0, 40.0)
        val along = receiver.x * ux + receiver.y * uy
        val mirror = P2(2.0 * along * ux - receiver.x, 2.0 * along * uy - receiver.y)
        assertPoint(mirror, far, 1e-9)
        assertTrue(dist(near, far) > 1.0)
        assertEquals(FixExplanation.TWO_POINTS, result.explanation)
    }

    @Test
    fun threeCirclesMeetAtTheReceiver() {
        val beacons = listOf(a, b, c)
        val result = NavigationLab.fix(beacons, NavigationLab.ranges(beacons, receiver)) as FixResult.OnePoint
        assertPoint(receiver, result.p, 1e-9)
        assertEquals(0.0, result.residualKm, 1e-9)
        assertEquals(FixExplanation.ONE_POINT, result.explanation)

        // Many receivers, inside and outside the triangle, and a fourth beacon.
        val d = Beacon("D", P2(-40.0, 70.0))
        for (x in listOf(-80.0, 0.5, 30.0, 61.0, 200.0)) for (y in listOf(-60.0, 12.0, 40.0, 99.0, 180.0)) {
            for (set in listOf(listOf(a, b, c), listOf(a, b, c, d))) {
                val truth = P2(x, y)
                val fix = NavigationLab.fix(set, NavigationLab.ranges(set, truth)) as FixResult.OnePoint
                assertPoint(truth, fix.p, 1e-7)
                assertEquals(0.0, fix.residualKm, 1e-7)
            }
        }
        // The order of the measurements does not matter.
        val shuffled = NavigationLab.ranges(beacons, receiver).reversed()
        assertPoint(receiver, (NavigationLab.fix(beacons, shuffled) as FixResult.OnePoint).p, 1e-9)
    }

    @Test
    fun circlesThatJustTouchOrDoNotMeet() {
        val left = Beacon("L", P2(0.0, 0.0))
        val right = Beacon("R", P2(100.0, 0.0))
        val beacons = listOf(left, right)
        fun fix(r1: Double, r2: Double) = NavigationLab.fix(beacons, listOf(RangeMeasurement("L", r1), RangeMeasurement("R", r2)))

        val touching = fix(40.0, 60.0) as FixResult.OnePoint          // touch from outside at (40, 0)
        assertPoint(P2(40.0, 0.0), touching.p, 1e-9)
        assertEquals(FixExplanation.ONE_POINT_RINGS_JUST_TOUCH, touching.explanation)
        val inner = fix(150.0, 50.0) as FixResult.OnePoint            // touch from inside at (150, 0)
        assertPoint(P2(150.0, 0.0), inner.p, 1e-9)

        val apart = fix(30.0, 60.0) as FixResult.NoIntersection
        assertEquals(NoFixReason.CIRCLES_TOO_FAR_APART, apart.key)
        val nested = fix(200.0, 50.0) as FixResult.NoIntersection
        assertEquals(NoFixReason.CIRCLE_INSIDE_THE_OTHER, nested.key)
        assertEquals(nested.key.english, nested.reason)
        assertEquals(nested.reason, nested.explain())

        val same = NavigationLab.fix(listOf(left, Beacon("L2", P2(0.0, 0.0))), listOf(RangeMeasurement("L", 10.0), RangeMeasurement("L2", 10.0)))
        assertEquals(NoFixReason.BEACONS_IN_THE_SAME_PLACE, (same as FixResult.NoIntersection).key)

        // Zero distance to a beacon: you are standing on it.
        val onBeacon = fix(0.0, 100.0) as FixResult.OnePoint
        assertPoint(P2(0.0, 0.0), onBeacon.p, 1e-9)
    }

    @Test
    fun clockBiasIsRecoveredExactlyFromThreePseudoranges() {
        val beacons = listOf(a, b, c)
        for (bias in listOf(-25.0, -3.0, 0.0, 0.001, 7.5, 40.0)) {
            val pseudo = NavigationLab.ranges(beacons, receiver, clockBiasKm = bias)
            assertEquals(50.0 + bias, pseudo[0].rangeKm, 1e-12)
            val solved = NavigationLab.fixWithClockBias(beacons, pseudo)
            assertNotNull("bias $bias", solved)
            assertPoint(receiver, solved!!.first, 1e-8)
            assertEquals(bias, solved.second, 1e-8)
        }
    }

    @Test
    fun clockBiasIsRecoveredForReceiversAllOverTheBeaconTriangle() {
        val beacons = listOf(a, b, c)
        var tried = 0
        // Points inside the triangle A, B, C, by weights that sum to 1.
        for (i in 1..8) for (j in 1..(9 - i - 1)) {
            val wa = i / 10.0; val wb = j / 10.0; val wc = 1.0 - wa - wb
            val truth = P2(wa * a.position.x + wb * b.position.x + wc * c.position.x, wa * a.position.y + wb * b.position.y + wc * c.position.y)
            for (bias in listOf(-20.0, -5.0, 5.0, 20.0)) {
                val solved = NavigationLab.fixWithClockBias(beacons, NavigationLab.ranges(beacons, truth, bias))
                assertNotNull("truth=$truth bias=$bias", solved)
                assertPoint(truth, solved!!.first, 1e-6)
                assertEquals(bias, solved.second, 1e-6)
                tried++
            }
        }
        assertTrue(tried > 100)
    }

    @Test
    fun ignoringAClockBiasMakesTheThreeCirclesMissEachOther() {
        val beacons = listOf(a, b, c)
        val bias = 7.5
        val pseudo = NavigationLab.ranges(beacons, receiver, clockBiasKm = bias)
        // Treating the pseudoranges as true distances: the three rings no longer share a point.
        val naive = NavigationLab.fix(beacons, pseudo) as FixResult.OnePoint
        assertTrue("residual ${naive.residualKm}", naive.residualKm > 0.5)
        assertEquals(FixExplanation.ONE_POINT_BEST_FIT, naive.explanation)
        assertEquals(rmsMisfit(beacons, pseudo, naive.p), naive.residualKm, 1e-9)
        // No pair of crossings coincides either: each pair of rings crosses somewhere else.
        val ab = NavigationLab.fix(beacons, pseudo.filter { it.beaconId != "C" }) as FixResult.TwoPoints
        val ac = NavigationLab.fix(beacons, pseudo.filter { it.beaconId != "B" }) as FixResult.TwoPoints
        val closest = listOf(ab.a, ab.b).minOf { p -> listOf(ac.a, ac.b).minOf { q -> dist(p, q) } }
        assertTrue(closest > 1.0)
        // The best-fit point really is a best fit: nudging it in any direction fits worse.
        for ((dx, dy) in listOf(0.01 to 0.0, -0.01 to 0.0, 0.0 to 0.01, 0.0 to -0.01, 0.007 to 0.007)) {
            assertTrue(rmsMisfit(beacons, pseudo, P2(naive.p.x + dx, naive.p.y + dy)) > naive.residualKm)
        }
        // Solving for the clock as a third unknown brings the rings back together.
        val solved = NavigationLab.fixWithClockBias(beacons, pseudo)!!
        assertPoint(receiver, solved.first, 1e-8)
        assertEquals(bias, solved.second, 1e-8)
        val corrected = pseudo.map { RangeMeasurement(it.beaconId, it.rangeKm - solved.second) }
        assertEquals(0.0, (NavigationLab.fix(beacons, corrected) as FixResult.OnePoint).residualKm, 1e-7)
    }

    @Test
    fun threeUnknownsNeedThreeMeasurements() {
        val beacons = listOf(a, b, c)
        val pseudo = NavigationLab.ranges(beacons, receiver, 7.5)
        assertNull(NavigationLab.fixWithClockBias(beacons, pseudo.take(2)))
        assertNull(NavigationLab.fixWithClockBias(beacons, pseudo.take(1)))
        assertNull(NavigationLab.fixWithClockBias(beacons, emptyList()))
        // The same beacon measured three times is still one measurement.
        assertNull(NavigationLab.fixWithClockBias(beacons, listOf(pseudo[0], pseudo[0], pseudo[0])))
        // With two pseudoranges there really are endless answers: here are two different
        // (place, clock error) pairs that fit the same two numbers exactly.
        val two = listOf(a, b)
        val first = NavigationLab.ranges(two, P2(30.0, 40.0), 0.0)                // (50, 60)
        // Any point whose distance to B is 10 km more than its distance to A fits, with clock
        // error 50 − (distance to A). Those points form a whole curve (one branch of a hyperbola).
        // Find two of them, on two different rows of the map, by bisection.
        val fits = ArrayList<P2>()
        var y = -200.0
        while (y <= 200.0 && fits.size < 2) {
            var lo = -500.0; var hi = 500.0     // bisection on x for dB − dA = 10 along this row
            fun gap(x: Double) = hypot(x - 90.0, y - 40.0) - hypot(x, y) - 10.0
            if (gap(lo) > 0.0 && gap(hi) < 0.0) {
                repeat(200) { val mid = (lo + hi) / 2.0; if (gap(mid) > 0.0) lo = mid else hi = mid }
                fits += P2((lo + hi) / 2.0, y)
            }
            y += 150.0
        }
        assertEquals(2, fits.size)
        for (p in fits) {
            val bias = first[0].rangeKm - hypot(p.x, p.y)
            assertEquals(first[1].rangeKm, hypot(p.x - 90.0, p.y - 40.0) + bias, 1e-9)
        }
        assertTrue(dist(fits[0], fits[1]) > 10.0)
    }

    @Test
    fun fourBeaconsWithClockBiasAndSlightlyNoisyNumbers() {
        val d = Beacon("D", P2(-40.0, 70.0))
        val beacons = listOf(a, b, c, d)
        val exact = NavigationLab.ranges(beacons, receiver, 12.0)
        val solved = NavigationLab.fixWithClockBias(beacons, exact)!!
        assertPoint(receiver, solved.first, 1e-8)
        assertEquals(12.0, solved.second, 1e-8)
        // Fixed, made-up errors of a few metres: the answer moves by metres, not kilometres.
        val errors = listOf(0.004, -0.003, 0.002, -0.005)
        val noisy = exact.mapIndexed { i, m -> RangeMeasurement(m.beaconId, m.rangeKm + errors[i]) }
        val rough = NavigationLab.fixWithClockBias(beacons, noisy)!!
        assertTrue(dist(rough.first, receiver) < 0.05)
        assertEquals(12.0, rough.second, 0.05)
    }

    @Test
    fun beaconsInAStraightLineGiveTwoMirrorImageAnswersNotNaN() {
        val line = listOf(Beacon("P", P2(0.0, 0.0)), Beacon("Q", P2(50.0, 50.0)), Beacon("S", P2(120.0, 120.0)))
        val truth = P2(70.0, 20.0)
        val result = NavigationLab.fix(line, NavigationLab.ranges(line, truth))
        assertTrue(result is FixResult.TwoPoints)
        result as FixResult.TwoPoints
        assertTrue(result.beaconsInALine)
        assertEquals(FixExplanation.TWO_POINTS_BEACONS_IN_A_LINE, result.explanation)
        val mirror = P2(20.0, 70.0)                          // (x, y) → (y, x) mirrors in the line y = x
        val (near, far) = if (dist(result.a, truth) < dist(result.b, truth)) result.a to result.b else result.b to result.a
        assertPoint(truth, near, 1e-7)
        assertPoint(mirror, far, 1e-7)

        // A receiver on the line itself has no mirror twin.
        val onLine = P2(80.0, 80.0)
        val single = NavigationLab.fix(line, NavigationLab.ranges(line, onLine)) as FixResult.OnePoint
        assertPoint(onLine, single.p, 1e-4)
        assertTrue(single.residualKm < 1e-6)

        // Collinear beacons along an axis, more than three of them, and inconsistent numbers.
        val axis = listOf(Beacon("1", P2(-30.0, 5.0)), Beacon("2", P2(0.0, 5.0)), Beacon("3", P2(45.0, 5.0)), Beacon("4", P2(90.0, 5.0)))
        val twin = NavigationLab.fix(axis, NavigationLab.ranges(axis, P2(10.0, 65.0))) as FixResult.TwoPoints
        val pts = listOf(twin.a, twin.b).sortedBy { it.y }
        assertPoint(P2(10.0, -55.0), pts[0], 1e-7)
        assertPoint(P2(10.0, 65.0), pts[1], 1e-7)
        val messy = NavigationLab.fix(axis, listOf(RangeMeasurement("1", 3.0), RangeMeasurement("2", 80.0), RangeMeasurement("3", 1.0), RangeMeasurement("4", 200.0)))
        assertAllFinite(messy)

        // With a clock error as well, a line of beacons cannot give a single answer.
        assertNull(NavigationLab.fixWithClockBias(line, NavigationLab.ranges(line, truth, 5.0)))
        assertNull(NavigationLab.fixWithClockBias(axis, NavigationLab.ranges(axis, truth, 5.0)))

        // Three beacons in one spot.
        val heap = listOf(Beacon("x", P2(5.0, 5.0)), Beacon("y", P2(5.0, 5.0)), Beacon("z", P2(5.0, 5.0)))
        val stuck = NavigationLab.fix(heap, NavigationLab.ranges(heap, truth))
        assertEquals(NoFixReason.BEACONS_IN_THE_SAME_PLACE, (stuck as FixResult.NoIntersection).key)
        assertNull(NavigationLab.fixWithClockBias(heap, NavigationLab.ranges(heap, truth, 1.0)))
    }

    private fun assertAllFinite(result: FixResult) {
        when (result) {
            is FixResult.Ring -> { assertFinite("ring", result.beacon.position); assertFinite("range", result.rangeKm) }
            is FixResult.TwoPoints -> { assertFinite("a", result.a); assertFinite("b", result.b) }
            is FixResult.OnePoint -> { assertFinite("p", result.p); assertFinite("residual", result.residualKm); assertTrue(result.residualKm >= 0.0) }
            is FixResult.NoIntersection -> assertTrue(result.reason.isNotBlank())
        }
        assertChildFriendly(result.explain())
    }

    @Test
    fun badInputIsReportedNotComputed() {
        val beacons = listOf(a, b, c)
        fun key(result: FixResult) = (result as FixResult.NoIntersection).key
        assertEquals(NoFixReason.NO_MEASUREMENTS, key(NavigationLab.fix(beacons, emptyList())))
        assertEquals(NoFixReason.NO_MEASUREMENTS, key(NavigationLab.fix(emptyList(), emptyList())))
        assertEquals(NoFixReason.UNKNOWN_BEACON, key(NavigationLab.fix(beacons, listOf(RangeMeasurement("Z", 5.0)))))
        assertEquals(NoFixReason.UNKNOWN_BEACON, key(NavigationLab.fix(emptyList(), listOf(RangeMeasurement("A", 5.0)))))
        assertEquals(NoFixReason.NOT_A_NUMBER, key(NavigationLab.fix(beacons, listOf(RangeMeasurement("A", Double.NaN)))))
        assertEquals(NoFixReason.NEGATIVE_RANGE, key(NavigationLab.fix(beacons, listOf(RangeMeasurement("A", 5.0), RangeMeasurement("B", -1.0)))))
        val broken = listOf(Beacon("N", P2(Double.NaN, 0.0)))
        assertEquals(NoFixReason.NOT_A_NUMBER, key(NavigationLab.fix(broken, listOf(RangeMeasurement("N", 5.0)))))
        assertEquals(emptyList<RangeMeasurement>(), NavigationLab.ranges(broken, receiver))
        assertEquals(emptyList<RangeMeasurement>(), NavigationLab.ranges(beacons, P2(Double.NaN, 1.0)))
        assertEquals(emptyList<RangeMeasurement>(), NavigationLab.ranges(emptyList(), receiver))
        assertNull(NavigationLab.fixWithClockBias(beacons, listOf(RangeMeasurement("A", Double.NaN), RangeMeasurement("B", 1.0), RangeMeasurement("C", 1.0))))
        assertNull(NavigationLab.fixWithClockBias(beacons, listOf(RangeMeasurement("A", 1.0), RangeMeasurement("B", 1.0), RangeMeasurement("Q", 1.0))))
        // A second measurement for the same beacon is ignored.
        assertEquals(FixResult.Ring(a, 50.0), NavigationLab.fix(beacons, listOf(RangeMeasurement("A", 50.0), RangeMeasurement("A", 99.0))))
        for (reason in NoFixReason.values()) assertChildFriendly(reason.english)
        for (e in FixExplanation.values()) assertChildFriendly(e.english)
    }

    @Test
    fun nothingEverComesBackAsNaN() {
        // A fixed pseudo-random sequence (no randomness: the seed is a constant).
        var seed = 20261202L
        fun next(): Double { seed = (seed * 6364136223846793005L + 1442695040888963407L); return ((seed ushr 11).toDouble() / (1L shl 53).toDouble()) }
        val odd = listOf(0.0, -0.0, 1e-300, 1e300, -1e300, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1e6, -1e6, 1e-9)
        repeat(4000) { round ->
            val count = 1 + (next() * 5).toInt()
            val beacons = (0 until count).map {
                val weird = next() < 0.15
                val x = if (weird) odd[(next() * odd.size).toInt()] else next() * 400.0 - 200.0
                val yy = if (next() < 0.1) x else next() * 400.0 - 200.0       // sometimes on the diagonal
                Beacon("b$it", P2(x, if (weird && next() < 0.5) 0.0 else yy))
            }
            val measurements = beacons.map {
                val weird = next() < 0.1
                RangeMeasurement(it.id, if (weird) odd[(next() * odd.size).toInt()] else next() * 300.0)
            }
            assertAllFinite(NavigationLab.fix(beacons, measurements))
            val solved = NavigationLab.fixWithClockBias(beacons, measurements)
            if (solved != null) { assertFinite("p", solved.first); assertFinite("bias", solved.second) }
            val truth = P2(next() * 300.0 - 150.0, next() * 300.0 - 150.0)
            val exact = NavigationLab.ranges(beacons, truth, next() * 20.0 - 10.0)
            exact.forEach { assertFinite("range", it.rangeKm) }
            assertAllFinite(NavigationLab.fix(beacons, exact.map { RangeMeasurement(it.beaconId, abs(it.rangeKm)) }))
            val again = NavigationLab.fixWithClockBias(beacons, exact)
            if (again != null) { assertFinite("p", again.first); assertFinite("bias", again.second) }
            if (round == 0) assertEquals(NavigationLab.fix(beacons, measurements), NavigationLab.fix(beacons, measurements))
        }
    }

    @Test
    fun clockBiasAnswerAlwaysFitsItsPseudoranges() {
        // Whatever answer comes back for exact data must reproduce every pseudorange.
        var seed = 77L
        fun next(): Double { seed = (seed * 6364136223846793005L + 1442695040888963407L); return ((seed ushr 11).toDouble() / (1L shl 53).toDouble()) }
        var solvedCount = 0
        repeat(500) {
            val beacons = listOf(a, b, c)
            val truth = P2(next() * 300.0 - 100.0, next() * 300.0 - 100.0)
            val bias = next() * 60.0 - 30.0
            val pseudo = NavigationLab.ranges(beacons, truth, bias)
            val solved = NavigationLab.fixWithClockBias(beacons, pseudo) ?: return@repeat
            solvedCount++
            for (m in pseudo) {
                val beacon = beacons.first { it.id == m.beaconId }
                val fitted = dist(solved.first, beacon.position) + solved.second
                if (abs(fitted - m.rangeKm) > 1e-5) fail("truth=$truth bias=$bias gave $solved, which does not fit ${m.beaconId}")
            }
        }
        assertTrue(solvedCount > 400)
    }
}
