package ark.spacetrace.learning.labs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class DistanceLabTest {

    private fun eval(alt: Double, offset: Double) = DistanceLab.evaluate(DistanceLabState(alt, offset))

    @Test
    fun overheadTheRangeIsTheAltitudeAndTheElevationIs90() {
        for (alt in listOf(100.0, 400.0, 1200.0, 35_786.0, 40_000.0)) {
            val r = eval(alt, 0.0)
            assertEquals(alt, r.slantRangeKm, 0.0)
            assertEquals(90.0, r.elevationDeg, 0.0)
            assertTrue(r.aboveHorizon)
            assertEquals(DistanceExplanation.DIRECTLY_OVERHEAD, r.explanation)
            assertEquals(P2(0.0, TEST_R), r.observerPoint)
            assertEquals(P2(0.0, TEST_R + alt), r.satellitePoint)
        }
    }

    @Test
    fun slantRangeObeysTheLawOfCosinesAndMatchesTheDrawnPoints() {
        for (alt in listOf(100.0, 400.0, 5000.0, 35_786.0)) for (offset in listOf(1.0, 250.0, 1000.0, 2000.0, 6000.0, 15_000.0, 20_000.0, -700.0)) {
            val r = eval(alt, offset)
            val gamma = offset / TEST_R
            val rr = TEST_R + alt
            // d² = R² + r² − 2·R·r·cos γ
            val expected = sqrt(TEST_R * TEST_R + rr * rr - 2.0 * TEST_R * rr * cos(gamma))
            assertEquals("alt=$alt offset=$offset", expected, r.slantRangeKm, 1e-7)
            assertEquals(r.slantRangeKm, dist(r.observerPoint, r.satellitePoint), 1e-7)
            assertEquals(TEST_R, r.observerPoint.radius(), 1e-9)
            // Elevation from the drawn points: angle between the line of sight and the local "up",
            // taken from the right angle. sin E = (d · up) / |d|.
            val up = P2(r.observerPoint.x / TEST_R, r.observerPoint.y / TEST_R)
            val dx = r.satellitePoint.x - r.observerPoint.x
            val dy = r.satellitePoint.y - r.observerPoint.y
            val sinE = (dx * up.x + dy * up.y) / r.slantRangeKm
            assertEquals(asin(sinE.coerceIn(-1.0, 1.0)) * 180.0 / PI, r.elevationDeg, 1e-6)
        }
    }

    @Test
    fun atTheHorizonOffsetTheElevationIsZero() {
        for (alt in listOf(100.0, 400.0, 1200.0, 20_000.0, 35_786.0, 40_000.0)) {
            val horizon = eval(alt, 0.0).horizonOffsetKm
            // s_h = R·acos(R/r)
            assertEquals(TEST_R * acos(TEST_R / (TEST_R + alt)), horizon, 1e-9)
            val at = eval(alt, horizon)
            assertEquals(0.0, at.elevationDeg, 1e-9)
            assertTrue(at.aboveHorizon)
            // Range to the horizon is the tangent length √(r² − R²).
            val rr = TEST_R + alt
            assertEquals(sqrt(rr * rr - TEST_R * TEST_R), at.slantRangeKm, 1e-7)
            assertEquals(horizon, eval(alt, -horizon).horizonOffsetKm, 0.0)
            assertEquals(0.0, eval(alt, -horizon).elevationDeg, 1e-9)

            val beyond = eval(alt, horizon + 0.001)
            assertFalse(beyond.aboveHorizon)
            assertTrue(beyond.elevationDeg < 0.0)
            assertEquals(DistanceExplanation.BELOW_THE_HORIZON, beyond.explanation)
            val inside = eval(alt, horizon - 0.001)
            assertTrue(inside.aboveHorizon)
            assertTrue(inside.elevationDeg > 0.0)
        }
        // 400 km: the horizon is 2200.8 km away along the ground.
        assertEquals(2200.8, eval(400.0, 0.0).horizonOffsetKm, 0.05)
    }

    @Test
    fun rangeIsNeverLessThanTheAltitudeAndGrowsWithOffset() {
        for (alt in listOf(100.0, 400.0, 2000.0, 35_786.0)) {
            var previous = eval(alt, 0.0)
            var offset = 10.0
            while (offset <= DistanceLab.maxOffsetKm) {
                val r = eval(alt, offset)
                assertTrue(r.slantRangeKm >= alt)
                assertTrue(r.slantRangeKm > previous.slantRangeKm)
                assertTrue(r.elevationDeg < previous.elevationDeg)
                assertEquals(r.elevationDeg >= 0.0, r.aboveHorizon)
                previous = r
                offset += 137.0
            }
            // Tiny offsets keep their digits: 1 mm away is still essentially the altitude.
            assertEquals(alt, eval(alt, 1e-6).slantRangeKm, 1e-9)
            assertTrue(eval(alt, 1e-6).slantRangeKm >= alt)
        }
    }

    @Test
    fun a400KmSatelliteSeen10DegreesUpIsAbout1440KmAway() {
        // Independent formulas from the triangle (Earth's centre, observer, satellite), using the
        // elevation E as the known angle instead of the ground distance:
        //   d = √(r² − R²·cos²E) − R·sin E          (slant range)
        //   γ = acos((R/r)·cos E) − E               (centre angle), offset = R·γ
        // With R = 6371, r = 6771, E = 10°:
        //   R·cos E = 6274.21, √(6771² − 6274.21²) = 2545.72, R·sin E = 1106.31 → d = 1439.41 km
        val e = 10.0 * PI / 180.0
        val rr = TEST_R + 400.0
        val range = sqrt(rr * rr - (TEST_R * cos(e)) * (TEST_R * cos(e))) - TEST_R * sin(e)
        val offset = TEST_R * (acos(TEST_R / rr * cos(e)) - e)
        assertEquals(1439.41, range, 0.01)
        assertEquals(1343.75, offset, 0.01)
        assertTrue(range in 1400.0..1500.0)

        val r = eval(400.0, offset)
        assertEquals(10.0, r.elevationDeg, 1e-9)
        assertEquals(range, r.slantRangeKm, 1e-8)
        assertEquals(DistanceExplanation.LOW_IN_THE_SKY, r.explanation)
        // More than three and a half times its height.
        assertTrue(r.slantRangeKm / r.altitudeKm > 3.5)
    }

    @Test
    fun bothSidesAreMirrorImages() {
        for (offset in listOf(1.0, 500.0, 2500.0, 12_000.0)) {
            val right = eval(400.0, offset)
            val left = eval(400.0, -offset)
            assertEquals(right.slantRangeKm, left.slantRangeKm, 0.0)
            assertEquals(right.elevationDeg, left.elevationDeg, 0.0)
            assertEquals(right.aboveHorizon, left.aboveHorizon)
            assertEquals(right.observerPoint.x, -left.observerPoint.x, 0.0)
            assertEquals(right.observerPoint.y, left.observerPoint.y, 0.0)
            assertTrue(right.observerPoint.x > 0.0)
        }
    }

    @Test
    fun presetsAndExplanations() {
        assertEquals(listOf("default", "overhead", "low"), DistanceLab.presets.keys.toList())
        val default = DistanceLab.evaluate(DistanceLab.presets.getValue("default"))
        assertEquals(1104.9, default.slantRangeKm, 0.5)
        assertEquals(16.7, default.elevationDeg, 0.05)
        assertEquals(DistanceExplanation.LOW_IN_THE_SKY, default.explanation)
        val overhead = DistanceLab.evaluate(DistanceLab.presets.getValue("overhead"))
        assertEquals(400.0, overhead.slantRangeKm, 0.0)
        val low = DistanceLab.evaluate(DistanceLab.presets.getValue("low"))
        assertEquals(1.9, low.elevationDeg, 0.05)
        assertTrue(low.aboveHorizon)
        assertTrue(low.slantRangeKm > 2000.0)
        for (s in DistanceLab.presets.values) assertEquals(s, DistanceLab.sanitize(s))

        assertEquals(DistanceExplanation.HIGH_IN_THE_SKY, eval(400.0, 100.0).explanation)
        assertEquals(DistanceExplanation.PARTWAY_UP, eval(400.0, 500.0).explanation)
        // "High" promises "not by much": at or above 60° the range is at most 1/sin 60° of the height.
        for (alt in listOf(100.0, 400.0, 35_786.0)) {
            var offset = 0.0
            while (offset < 3000.0) {
                val r = eval(alt, offset)
                if (r.explanation == DistanceExplanation.HIGH_IN_THE_SKY) assertTrue(r.slantRangeKm / alt <= 1.0 / sin(PI / 3.0) + 1e-12)
                offset += 5.0
            }
        }
    }

    @Test
    fun inputsAreClampedAndNeverProduceNaN() {
        val odd = listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -1.0, 0.0, -0.0, 1e300, -1e300, Double.MIN_VALUE)
        for (a in odd) for (b in odd) {
            val r = eval(a, b)
            listOf(r.altitudeKm, r.slantRangeKm, r.elevationDeg, r.horizonOffsetKm).forEach { assertFinite("a=$a b=$b", it) }
            assertFinite("observer", r.observerPoint); assertFinite("satellite", r.satellitePoint)
            assertTrue(r.elevationDeg in -90.0..90.0)
            assertTrue(r.altitudeKm in DistanceLab.altitudeRangeKm)
            assertTrue(r.slantRangeKm >= r.altitudeKm)
            assertChildFriendly(r.explain())
            assertEquals(r, eval(a, b))
        }
        assertEquals(DistanceLabState(400.0, 1000.0), DistanceLab.sanitize(DistanceLabState(Double.NaN, Double.NaN)))
        assertEquals(DistanceLabState(100.0, DistanceLab.maxOffsetKm), DistanceLab.sanitize(DistanceLabState(-9.0, 1e9)))
        assertEquals(20_015.09, DistanceLab.maxOffsetKm, 0.01)
        // Half-way round the world: straight below your feet, on the far side.
        val far = eval(400.0, DistanceLab.maxOffsetKm)
        assertEquals(-90.0, far.elevationDeg, 1e-9)
        assertEquals(2.0 * TEST_R + 400.0, far.slantRangeKm, 1e-9)
    }
}
