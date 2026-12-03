package ark.spacetrace.pose

import ark.spacetrace.pose.TestSupport.assertVector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyDirectionsTest {

    @Test
    fun cardinalDirectionsInEastNorthUp() {
        assertVector("north", V3(0.0, 1.0, 0.0), SkyDirections.toWorld(0.0, 0.0), 1e-15)
        assertVector("east", V3(1.0, 0.0, 0.0), SkyDirections.toWorld(90.0, 0.0), 1e-15)
        assertVector("south", V3(0.0, -1.0, 0.0), SkyDirections.toWorld(180.0, 0.0), 1e-15)
        assertVector("west", V3(-1.0, 0.0, 0.0), SkyDirections.toWorld(270.0, 0.0), 1e-15)
        assertVector("zenith", V3(0.0, 0.0, 1.0), SkyDirections.toWorld(123.0, 90.0), 1e-15)
        assertVector("nadir", V3(0.0, 0.0, -1.0), SkyDirections.toWorld(123.0, -90.0), 1e-15)
        // North-east, 30 degrees up.
        val v = SkyDirections.toWorld(45.0, 30.0)
        assertEquals(0.5, v.z, 1e-15)
        assertEquals(v.x, v.y, 1e-15)
        assertTrue(v.x > 0)
    }

    @Test
    fun azimuthIsClockwiseFromNorthInZeroTo360() {
        assertEquals(Pair(90.0, 0.0), SkyDirections.toAzEl(V3(5.0, 0.0, 0.0)))
        assertEquals(Pair(180.0, 0.0), SkyDirections.toAzEl(V3(0.0, -2.0, 0.0)))
        assertEquals(Pair(270.0, 0.0), SkyDirections.toAzEl(V3(-0.1, 0.0, 0.0)))
        val (az, el) = SkyDirections.toAzEl(V3(-1.0, 1.0, 0.0)) // north-west
        assertEquals(315.0, az, 1e-12)
        assertEquals(0.0, el, 0.0)
        val (az2, el2) = SkyDirections.toAzEl(V3(0.0, 1.0, 1.0))
        assertEquals(0.0, az2, 0.0)
        assertEquals(45.0, el2, 1e-12)
    }

    @Test
    fun roundTripOverTheSphere() {
        var az = 0.0
        while (az < 360.0) {
            var el = -89.0
            while (el <= 89.0) {
                val (a, e) = SkyDirections.toAzEl(SkyDirections.toWorld(az, el))
                TestSupport.assertAzimuth("azimuth at ($az, $el)", az, a, 1e-10)
                assertEquals(el, e, 1e-10)
                assertTrue(a >= 0.0 && a < 360.0)
                el += 8.9
            }
            az += 7.3
        }
    }

    @Test
    fun zenithNadirAndDegenerateInput() {
        assertEquals(Pair(0.0, 90.0), SkyDirections.toAzEl(V3(0.0, 0.0, 3.0)))
        assertEquals(Pair(0.0, -90.0), SkyDirections.toAzEl(V3(0.0, 0.0, -3.0)))
        val (az, el) = SkyDirections.toAzEl(V3.ZERO)
        assertTrue(az.isNaN() && el.isNaN())
        val (az2, el2) = SkyDirections.toAzEl(V3(Double.NaN, 0.0, 1.0))
        assertTrue(az2.isNaN() && el2.isNaN())
    }

    @Test
    fun angleHelpers() {
        assertEquals(0.0, Angles.normalizeAzimuth(360.0), 0.0)
        assertEquals(350.0, Angles.normalizeAzimuth(-10.0), 0.0)
        assertEquals(10.0, Angles.normalizeAzimuth(730.0), 1e-12)
        assertTrue(Angles.normalizeAzimuth(-1e-17) < 360.0)
        assertEquals(8.0, Angles.wrap180(120.0 - 112.0), 0.0)
        assertEquals(-20.0, Angles.wrap180(350.0 - 10.0), 0.0)
        assertEquals(20.0, Angles.wrap180(10.0 - 350.0), 0.0)
        assertEquals(180.0, Angles.wrap180(180.0), 0.0)
        assertEquals(180.0, Angles.wrap180(-180.0), 0.0)
        assertEquals(90.0, Angles.separationDeg(0.0, 0.0, 90.0, 0.0), 1e-12)
        assertEquals(60.0, Angles.separationDeg(10.0, 30.0, 190.0, 90.0), 1e-12)
        // Two points 1 degree of azimuth apart at elevation 60 are only cos(60) = 0.5 degrees apart.
        assertEquals(0.5, Angles.separationDeg(100.0, 60.0, 101.0, 60.0), 1e-4)
    }
}
