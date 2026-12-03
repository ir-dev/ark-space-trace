package ark.spacetrace.learning.labs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

class SignalLabTest {

    private fun state(station: Double, sat: Double, alt: Double, mask: Double = 5.0) =
        SignalLabState(stationAngleDeg = station, satelliteAngleDeg = sat, satelliteAltitudeKm = alt, minElevationDeg = mask)

    /** Independent textbook formula: tan E = (cos γ − R/r) / sin γ for a centre angle γ > 0. */
    private fun elevationByFormula(gammaDeg: Double, altitudeKm: Double): Double {
        val g = gammaDeg * PI / 180.0
        return atan((cos(g) - TEST_R / (TEST_R + altitudeKm)) / sin(g)) * 180.0 / PI
    }

    /** Central angle (degrees) at which a satellite at this height sits exactly on the horizon. */
    private fun horizonAngleDeg(altitudeKm: Double) = acos(TEST_R / (TEST_R + altitudeKm)) * 180.0 / PI

    @Test
    fun satelliteStraightOverheadIs90DegreesUpAndItsHeightAway() {
        for (station in listOf(0.0, 33.0, 180.0, 271.5)) {
            val r = SignalLab.evaluate(state(station, station, 550.0))
            assertEquals(90.0, r.satelliteElevationDeg, 1e-9)
            assertEquals(550.0, r.directRangeKm, 1e-9)
            assertEquals(LinkPath.DIRECT, r.path)
            assertEquals(TEST_R, r.stationPoint.radius(), 1e-9)
            assertEquals(TEST_R + 550.0, r.satellitePoint.radius(), 1e-9)
        }
        val top = SignalLab.evaluate(state(0.0, 0.0, 550.0))
        assertEquals(0.0, top.stationPoint.x, 1e-12); assertEquals(TEST_R, top.stationPoint.y, 1e-12)
        // 90° is a quarter turn clockwise: to the right of the diagram.
        val right = SignalLab.evaluate(state(90.0, 90.0, 550.0))
        assertEquals(TEST_R, right.stationPoint.x, 1e-9); assertEquals(0.0, right.stationPoint.y, 1e-9)
    }

    @Test
    fun leftAndRightAreMirrorImagesAndTheWholePictureCanBeTurned() {
        for (gamma in listOf(3.0, 10.0, 22.0, 75.0, 179.0)) {
            val right = SignalLab.evaluate(state(0.0, gamma, 550.0))
            val left = SignalLab.evaluate(state(0.0, -gamma, 550.0))
            assertEquals(right.satelliteElevationDeg, left.satelliteElevationDeg, 1e-9)
            assertEquals(right.directRangeKm, left.directRangeKm, 1e-9)
            assertEquals(right.path, left.path)
            assertEquals(right.satellitePoint.x, -left.satellitePoint.x, 1e-9)
            for (turn in listOf(77.0, -140.0, 360.0, 725.0)) {
                val turned = SignalLab.evaluate(state(turn, turn + gamma, 550.0))
                assertEquals(right.satelliteElevationDeg, turned.satelliteElevationDeg, 1e-8)
                assertEquals(right.directRangeKm, turned.directRangeKm, 1e-8)
                assertEquals(right.path, turned.path)
            }
        }
    }

    @Test
    fun elevationAndRangeMatchIndependentFormulas() {
        for (alt in listOf(100.0, 550.0, 20_000.0, 35_786.0)) for (gamma in listOf(0.5, 5.0, 10.0, 30.0, 60.0, 120.0, 179.5)) {
            val r = SignalLab.evaluate(state(0.0, gamma, alt))
            assertEquals("alt=$alt gamma=$gamma", elevationByFormula(gamma, alt), r.satelliteElevationDeg, 1e-9)
            val rr = TEST_R + alt
            val lawOfCosines = sqrt(TEST_R * TEST_R + rr * rr - 2.0 * TEST_R * rr * cos(gamma * PI / 180.0))
            assertEquals(lawOfCosines, r.directRangeKm, 1e-8)
        }
    }

    @Test
    fun horizonIsExactlyZeroDegrees() {
        for (alt in listOf(100.0, 550.0, 35_786.0)) {
            val horizon = horizonAngleDeg(alt)
            val onHorizon = SignalLab.evaluate(state(0.0, horizon, alt, mask = 0.0))
            assertEquals(0.0, onHorizon.satelliteElevationDeg, 1e-9)
            // With no mask, "exactly on the horizon" is a link (grazing counts as clear).
            assertEquals(LinkPath.DIRECT, onHorizon.path)
            // Range to the horizon: √(r² − R²)
            val rr = TEST_R + alt
            assertEquals(sqrt(rr * rr - TEST_R * TEST_R), onHorizon.directRangeKm, 1e-6)

            val justBelow = SignalLab.evaluate(state(0.0, horizon + 0.001, alt, mask = 0.0))
            assertTrue(justBelow.satelliteElevationDeg < 0.0)
            assertEquals(LinkPath.BLOCKED, justBelow.path)
            assertEquals(SignalExplanation.BLOCKED_BY_EARTH, justBelow.explanation)
            assertNull(justBelow.pathLengthKm); assertNull(justBelow.signalDelayMs)

            val justAbove = SignalLab.evaluate(state(0.0, horizon - 0.001, alt, mask = 0.0))
            assertTrue(justAbove.satelliteElevationDeg > 0.0)
            assertEquals(LinkPath.DIRECT, justAbove.path)
        }
        // 550 km: the horizon is 23.0° round the Earth from the station.
        assertEquals(23.0, horizonAngleDeg(550.0), 0.05)
    }

    @Test
    fun elevationMaskDecidesBetweenLinkAndTooLow() {
        // 550 km, 20° round: tan E = (cos 20° − 6371/6921)/sin 20° → E = 3.2°: up, but under a 5° mask.
        val low = SignalLab.evaluate(state(0.0, 20.0, 550.0, mask = 5.0))
        assertEquals(3.2, low.satelliteElevationDeg, 0.05)
        assertEquals(LinkPath.BLOCKED, low.path)
        assertEquals(SignalExplanation.BLOCKED_TOO_LOW, low.explanation)
        assertEquals(LinkPath.DIRECT, SignalLab.evaluate(state(0.0, 20.0, 550.0, mask = 0.0)).path)
        assertEquals(LinkPath.DIRECT, SignalLab.evaluate(state(0.0, 20.0, 550.0, mask = 3.0)).path)

        // Exactly at the mask counts as reaching it.
        val exact = SignalLab.evaluate(state(0.0, 20.0, 550.0, mask = low.satelliteElevationDeg))
        assertEquals(LinkPath.DIRECT, exact.path)
        assertEquals(LinkPath.BLOCKED, SignalLab.evaluate(state(0.0, 20.0, 550.0, mask = low.satelliteElevationDeg + 1e-6)).path)

        // A 90° mask only accepts straight overhead.
        assertEquals(LinkPath.DIRECT, SignalLab.evaluate(state(0.0, 0.0, 550.0, mask = 90.0)).path)
        assertEquals(LinkPath.BLOCKED, SignalLab.evaluate(state(0.0, 0.1, 550.0, mask = 90.0)).path)
        // Raising the mask never turns a blocked link into a clear one.
        var wasBlocked = false
        for (mask in 0..90) {
            val blocked = SignalLab.evaluate(state(0.0, 12.0, 550.0, mask = mask.toDouble())).path == LinkPath.BLOCKED
            if (wasBlocked) assertTrue(blocked)
            wasBlocked = blocked
        }
        assertTrue(wasBlocked)
    }

    @Test
    fun presetsHaveExactlyTheAgreedKeysAndPaths() {
        assertEquals(listOf("default", "blocked", "relay"), SignalLab.presets.keys.toList())
        val direct = SignalLab.evaluate(SignalLab.presets.getValue("default"))
        assertEquals(LinkPath.DIRECT, direct.path)
        assertEquals(20.3, direct.satelliteElevationDeg, 0.05)
        assertNull(direct.relayPoint); assertNull(direct.relayElevationDeg); assertNull(direct.relayToSatelliteClear)
        assertEquals(direct.directRangeKm, direct.pathLengthKm!!, 0.0)

        val blocked = SignalLab.evaluate(SignalLab.presets.getValue("blocked"))
        assertEquals(LinkPath.BLOCKED, blocked.path)
        assertEquals(SignalExplanation.BLOCKED_BY_EARTH, blocked.explanation)
        assertTrue(blocked.satelliteElevationDeg < 0.0)

        val relay = SignalLab.evaluate(SignalLab.presets.getValue("relay"))
        assertEquals(LinkPath.VIA_RELAY, relay.path)
        assertEquals(SignalExplanation.VIA_RELAY, relay.explanation)
        assertEquals(21.9, relay.relayElevationDeg!!, 0.05)
        assertEquals(true, relay.relayToSatelliteClear)
        assertEquals(TEST_R + 35_786.0, relay.relayPoint!!.radius(), 1e-6)
        val hops = dist(relay.stationPoint, relay.relayPoint!!) + dist(relay.relayPoint!!, relay.satellitePoint)
        assertEquals(hops, relay.pathLengthKm!!, 1e-9)
        // Radio delay = distance ÷ 299 792.458 km/s: about a quarter of a second for two hops via GEO.
        assertEquals(hops / 299_792.458 * 1000.0, relay.signalDelayMs!!, 1e-9)
        assertTrue(relay.signalDelayMs!! > 200.0 && relay.signalDelayMs!! < 300.0)
        for (s in SignalLab.presets.values) {
            assertEquals(s, SignalLab.sanitize(s))
            // The examples check only for a clear straight line (no elevation mask), with the relay
            // parked in one place.
            assertEquals(0.0, s.minElevationDeg, 0.0)
            assertEquals(60.0, s.relayAngleDeg, 0.0)
            assertEquals(35_786.0, s.relayAltitudeKm, 0.0)
        }
    }

    @Test
    fun directLinkIsPreferredEvenWhenARelayIsAvailable() {
        val both = SignalLab.evaluate(SignalLabState(0.0, 10.0, 550.0, relayEnabled = true, relayAngleDeg = 5.0))
        assertEquals(LinkPath.DIRECT, both.path)
        assertNotNull(both.relayPoint)
        assertEquals(both.directRangeKm, both.pathLengthKm!!, 0.0)
    }

    @Test
    fun relayHelpsOnlyWhenItSeesBothEnds() {
        // Relay overhead of the station, satellite on the exact far side: Earth is between them.
        val behind = SignalLab.evaluate(SignalLabState(0.0, 180.0, 550.0, relayEnabled = true, relayAngleDeg = 0.0))
        assertEquals(LinkPath.BLOCKED, behind.path)
        assertEquals(90.0, behind.relayElevationDeg!!, 1e-9)
        assertEquals(false, behind.relayToSatelliteClear)
        assertEquals(SignalExplanation.RELAY_CANNOT_SEE_SATELLITE, behind.explanation)

        // Relay next to the satellite on the far side: it sees the satellite but the station cannot see it.
        val hidden = SignalLab.evaluate(SignalLabState(0.0, 180.0, 550.0, relayEnabled = true, relayAngleDeg = 170.0))
        assertEquals(LinkPath.BLOCKED, hidden.path)
        assertTrue(hidden.relayElevationDeg!! < 0.0)
        assertEquals(true, hidden.relayToSatelliteClear)
        assertEquals(SignalExplanation.RELAY_TOO_LOW_FOR_STATION, hidden.explanation)

        // A relay that the station sees, but under the mask, does not count either.
        val lowRelay = SignalLabState(0.0, 120.0, 550.0, relayEnabled = true, relayAngleDeg = 79.0, minElevationDeg = 5.0)
        val low = SignalLab.evaluate(lowRelay)
        assertTrue(low.relayElevationDeg!! > 0.0 && low.relayElevationDeg!! < 5.0)
        assertEquals(LinkPath.BLOCKED, low.path)
        assertEquals(LinkPath.VIA_RELAY, SignalLab.evaluate(lowRelay.copy(minElevationDeg = 0.0)).path)

        // Relay switched off: its settings are ignored.
        val off = SignalLab.evaluate(SignalLabState(0.0, 120.0, 550.0, relayEnabled = false, relayAngleDeg = 60.0))
        assertEquals(LinkPath.BLOCKED, off.path)
        assertNull(off.relayPoint)
    }

    /** Brute force: walk along the segment and see whether any point is inside Earth. */
    private fun clearBySampling(a: P2, b: P2): Boolean {
        val n = 200_000
        for (i in 0..n) {
            val t = i.toDouble() / n
            if (hypot(a.x + t * (b.x - a.x), a.y + t * (b.y - a.y)) < TEST_R) return false
        }
        return true
    }

    @Test
    fun relayToSatelliteVisibilityMatchesBruteForce() {
        for (relayAngle in listOf(0.0, 40.0, 95.0, 200.0, 310.0)) for (satAngle in listOf(10.0, 85.0, 150.0, 180.0, 260.0, 359.0)) {
            for (satAlt in listOf(300.0, 2000.0, 20_000.0)) for (relayAlt in listOf(800.0, 35_786.0)) {
                val r = SignalLab.evaluate(SignalLabState(0.0, satAngle, satAlt, true, relayAngle, relayAlt))
                val brute = clearBySampling(r.relayPoint!!, r.satellitePoint)
                // Skip arrangements within a metre of grazing, where sampling cannot decide.
                val a = r.relayPoint!!; val b = r.satellitePoint
                val dx = b.x - a.x; val dy = b.y - a.y
                val t = (-(a.x * dx + a.y * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
                val closest = hypot(a.x + t * dx, a.y + t * dy)
                if (kotlin.math.abs(closest - TEST_R) > 1e-3) {
                    assertEquals("relay=$relayAngle/$relayAlt sat=$satAngle/$satAlt", brute, r.relayToSatelliteClear)
                }
            }
        }
    }

    @Test
    fun aRelayLineThatJustTouchesEarthCountsAsClear() {
        // Relay and satellite at the same height, mirror images either side of the top, exactly the
        // horizon angle away: the straight line between them touches the surface at the top.
        val alt = 2000.0
        val horizon = horizonAngleDeg(alt)
        val grazing = SignalLab.evaluate(SignalLabState(180.0, horizon, alt, true, -horizon, alt))
        assertEquals(true, grazing.relayToSatelliteClear)
        val through = SignalLab.evaluate(SignalLabState(180.0, horizon + 0.001, alt, true, -(horizon + 0.001), alt))
        assertEquals(false, through.relayToSatelliteClear)
        val over = SignalLab.evaluate(SignalLabState(180.0, horizon - 0.001, alt, true, -(horizon - 0.001), alt))
        assertEquals(true, over.relayToSatelliteClear)
        // Relay and satellite in the same place: no segment, nothing in the way.
        assertEquals(true, SignalLab.evaluate(SignalLabState(0.0, 50.0, 800.0, true, 50.0, 800.0)).relayToSatelliteClear)
    }

    @Test
    fun inputsAreClampedAndNeverProduceNaN() {
        val odd = listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -1.0, 0.0, 1e300, -1e300, 360.0, -360.0, 1e17)
        for (a in odd) for (b in odd) for (relay in listOf(false, true)) {
            val r = SignalLab.evaluate(SignalLabState(a, b, a, relay, b, a, b))
            val label = "a=$a b=$b"
            assertFinite(label, r.satelliteElevationDeg); assertFinite(label, r.directRangeKm)
            assertFinite(label, r.relayElevationDeg); assertFinite(label, r.pathLengthKm); assertFinite(label, r.signalDelayMs)
            assertFinite(label, r.stationPoint); assertFinite(label, r.satellitePoint); assertFinite(label, r.relayPoint)
            assertTrue(r.satelliteElevationDeg in -90.0..90.0)
            assertEquals(relay, r.relayPoint != null)
            assertEquals(r.path == LinkPath.BLOCKED, r.pathLengthKm == null)
            assertChildFriendly(r.explain())
            assertEquals(r, SignalLab.evaluate(SignalLabState(a, b, a, relay, b, a, b)))
        }
        val clean = SignalLab.sanitize(SignalLabState(-90.0, 725.0, 5.0, true, Double.NaN, 1e9, -3.0))
        assertEquals(SignalLabState(270.0, 5.0, 100.0, true, 60.0, 40_000.0, 0.0), clean)
        // NaN falls back to the default preset's value, field by field.
        assertEquals(SignalLab.presets.getValue("default"),
            SignalLab.sanitize(SignalLabState(Double.NaN, Double.NaN, Double.NaN, false, Double.NaN, Double.NaN, Double.NaN)))
        assertFalse(SignalLab.sanitize(SignalLabState(0.0, 0.0, 550.0)).relayEnabled)
    }
}
