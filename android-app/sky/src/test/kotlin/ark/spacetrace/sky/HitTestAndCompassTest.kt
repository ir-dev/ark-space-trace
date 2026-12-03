package ark.spacetrace.sky

import ark.spacetrace.pose.ScreenPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HitTestAndCompassTest {

    @Test
    fun `hits come back nearest first, within the radius only`() {
        val tap = ScreenPoint(100.0, 100.0)
        val candidates = listOf(
            10L to ScreenPoint(130.0, 140.0),  // 50 px
            11L to ScreenPoint(100.0, 110.0),  // 10 px
            12L to ScreenPoint(100.0, 100.0),  // 0 px
            13L to ScreenPoint(70.0, 60.0),    // 50 px, listed after 10
            14L to ScreenPoint(151.0, 100.0),  // 51 px
            15L to ScreenPoint(100.0, 70.0),   // 30 px
        )
        assertEquals(listOf(12L, 11L, 15L, 10L, 13L), HitTest.near(candidates, tap, 50.0))  // the radius is inclusive
        assertEquals(listOf(12L, 11L, 15L), HitTest.near(candidates, tap, 49.999))
        assertEquals(listOf(12L, 11L, 15L, 10L, 13L, 14L), HitTest.near(candidates, tap, 51.0))
        assertEquals(listOf(12L), HitTest.near(candidates, tap, 0.0))
        assertEquals(listOf(13L, 10L), HitTest.near(listOf(candidates[3], candidates[0]), tap, 50.0)) // ties keep the given order
        assertTrue(HitTest.near(candidates, ScreenPoint(900.0, 900.0), 48.0).isEmpty())
        assertTrue(HitTest.near(emptyList(), tap, 48.0).isEmpty())
    }

    @Test
    fun `hit test ignores what it cannot measure`() {
        val tap = ScreenPoint(0.0, 0.0)
        val candidates = listOf(1L to ScreenPoint(Double.NaN, 0.0), 2L to ScreenPoint(3.0, 4.0), 3L to ScreenPoint(Double.POSITIVE_INFINITY, 0.0), 2L to ScreenPoint(1.0, 0.0), 4L to ScreenPoint(2.0, 0.0))
        // key 2 is listed twice: it appears once, at its nearer position
        assertEquals(listOf(2L, 4L), HitTest.near(candidates, tap, 10.0))
        assertTrue(HitTest.near(candidates, tap, -1.0).isEmpty())
        assertTrue(HitTest.near(candidates, tap, Double.NaN).isEmpty())
        assertTrue(HitTest.near(candidates, ScreenPoint(Double.NaN, 0.0), 10.0).isEmpty())
        assertEquals(listOf(2L, 4L), HitTest.near(candidates, tap, Double.MAX_VALUE))
    }

    @Test
    fun `eight sectors of 45 degrees centred on the compass points`() {
        val centres = listOf(0.0 to CompassPoint.N, 45.0 to CompassPoint.NE, 90.0 to CompassPoint.E, 135.0 to CompassPoint.SE, 180.0 to CompassPoint.S, 225.0 to CompassPoint.SW, 270.0 to CompassPoint.W, 315.0 to CompassPoint.NW)
        for ((centre, point) in centres) {
            assertEquals(point, Compass.point(centre))
            assertEquals(point, Compass.point(centre - 22.5))          // the lower boundary belongs to the sector
            assertEquals(point, Compass.point(centre + 22.499999))
            assertEquals(point, Compass.point(centre - 22.4))
            assertTrue(Compass.point(centre + 22.5) != point)          // the upper boundary is the next sector's
            assertTrue(Compass.point(centre - 22.500001) != point)
        }
        // every degree lands in the sector whose centre is nearest
        for (tenth in 0 until 3600) {
            val az = tenth / 10.0
            val nearest = centres.minBy { minOf(Math.abs(az - it.first), 360.0 - Math.abs(az - it.first)) }.second
            if ((az - 22.5) % 45.0 != 0.0) assertEquals("$az", nearest, Compass.point(az))
        }
    }

    @Test
    fun `the boundaries and the wrap-around named in the contract`() {
        assertEquals(CompassPoint.NE, Compass.point(22.5))
        assertEquals(CompassPoint.N, Compass.point(22.499999999))
        assertEquals(CompassPoint.N, Compass.point(337.5))
        assertEquals(CompassPoint.NW, Compass.point(337.499999999))
        assertEquals(CompassPoint.N, Compass.point(359.999))
        assertEquals(CompassPoint.N, Compass.point(-10.0))
        assertEquals(CompassPoint.NW, Compass.point(-30.0))
        assertEquals(CompassPoint.N, Compass.point(720.0))
        assertEquals(CompassPoint.N, Compass.point(360.0))
        assertEquals(CompassPoint.E, Compass.point(450.0))
        assertEquals(CompassPoint.W, Compass.point(-90.0))
        assertEquals(CompassPoint.S, Compass.point(-180.0))
        assertEquals(CompassPoint.NW, Compass.point(1.0e9 + 15.0)) // 1e9 deg = 2777777 turns + 280 deg
        assertEquals(CompassPoint.N, Compass.point(-1.0e-17))
        assertEquals(CompassPoint.N, Compass.point(Double.NaN))
        assertEquals(CompassPoint.N, Compass.point(Double.POSITIVE_INFINITY))
    }

    @Test
    fun `names for the child and for the label`() {
        assertEquals(listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW"), CompassPoint.entries.map { it.short })
        assertEquals(
            listOf("North", "North-East", "East", "South-East", "South", "South-West", "West", "North-West"),
            CompassPoint.entries.map { it.words },
        )
    }
}
