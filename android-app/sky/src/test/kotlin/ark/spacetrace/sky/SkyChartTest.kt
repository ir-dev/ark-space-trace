package ark.spacetrace.sky

import ark.spacetrace.pose.Angles
import ark.spacetrace.pose.ScreenPoint
import ark.spacetrace.pose.SkyProjector
import ark.spacetrace.pose.V3
import ark.spacetrace.pose.ViewBasis
import ark.spacetrace.pose.ViewPort
import ark.spacetrace.pose.VirtualCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class SkyChartTest {

    private val views = listOf(
        ViewPort(1080.0, 1920.0, 60.0),   // phone, portrait
        ViewPort(1920.0, 1080.0, 90.0),   // phone, landscape
        ViewPort(800.0, 600.0, 120.0),
        ViewPort(300.0, 300.0, 30.0),
        ViewPort(1000.0, 500.0, 170.0),   // absurdly wide: the projection still has to hold
        ViewPort(1.0, 1.0, 45.0),
    )

    /** Views of every kind: anywhere, rolled, at and next to the zenith and the nadir, level and upright. */
    private fun randomBasis(r: Random, kind: Int): ViewBasis {
        val az = r.nextDouble() * 360.0
        val roll = r.nextDouble() * 360.0 - 180.0
        return when (kind % 8) {
            0, 1, 2 -> VirtualCamera.basis(az, r.nextDouble() * 180.0 - 90.0, roll)
            3 -> VirtualCamera.basis(az, 90.0 - r.nextDouble() * 0.01, roll)
            4 -> VirtualCamera.basis(az, -90.0 + r.nextDouble() * 0.01, roll)
            5 -> VirtualCamera.basis(az, if (r.nextBoolean()) 90.0 else -90.0, roll)
            6 -> VirtualCamera.basis(az, r.nextDouble() * 40.0 - 20.0, 90.0 * r.nextInt(4))
            else -> VirtualCamera.basis(90.0 * r.nextInt(4), 0.0, 90.0 * r.nextInt(4))
        }
    }

    private fun elevation(p: ScreenPoint, basis: ViewBasis, view: ViewPort): Double = SkyProjector.unproject(p, basis, view).second

    /** Inside or on the border of a convex polygon, whichever way round it is listed. */
    private fun insideConvex(p: ScreenPoint, poly: List<ScreenPoint>): Boolean {
        var positive = false
        var negative = false
        for (i in poly.indices) {
            val a = poly[i]
            val b = poly[(i + 1) % poly.size]
            val cross = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
            if (cross > 0.0) positive = true
            if (cross < 0.0) negative = true
        }
        return !(positive && negative)
    }

    private fun isCorner(p: ScreenPoint, view: ViewPort) = (p.x == 0.0 || p.x == view.widthPx) && (p.y == 0.0 || p.y == view.heightPx)

    private fun onBorder(p: ScreenPoint, view: ViewPort) =
        p.x >= 0.0 && p.x <= view.widthPx && p.y >= 0.0 && p.y <= view.heightPx &&
            (p.x == 0.0 || p.x == view.widthPx || p.y == 0.0 || p.y == view.heightPx)

    /** True when some pixel within [radius] of [p] lies on the other side of the horizon. */
    private fun horizonWithin(p: ScreenPoint, radius: Double, basis: ViewBasis, view: ViewPort): Boolean {
        val below = elevation(p, basis, view) < 0.0
        for (k in 0 until 16) {
            val a = k * Math.PI / 8.0
            if ((elevation(ScreenPoint(p.x + radius * cos(a), p.y + radius * sin(a)), basis, view) < 0.0) != below) return true
        }
        return false
    }

    // ---------------------------------------------------------------- ground polygon, horizon

    @Test
    fun `a pixel is inside the ground polygon exactly when its direction is below the horizon`() {
        val r = Random(20261203L)
        var empty = 0
        var full = 0
        var partial = 0
        var pixels = 0
        var nearHorizon = 0
        for (view in views) {
            val corners = listOf(ScreenPoint(0.0, 0.0), ScreenPoint(view.widthPx, 0.0), ScreenPoint(view.widthPx, view.heightPx), ScreenPoint(0.0, view.heightPx))
            for (case in 0 until 800) {
                val basis = randomBasis(r, case)
                assertTrue(basis.isOrthonormal(1.0e-9))
                val poly = SkyChart.groundPolygon(basis, view)
                val segment = SkyChart.horizonSegment(basis, view)

                // shape
                assertTrue(poly.isEmpty() || poly.size in 3..5)
                assertEquals(poly.size, poly.distinct().size)
                for (v in poly) {
                    assertTrue(onBorder(v, view))
                    if (isCorner(v, view)) assertTrue(elevation(v, basis, view) <= 1.0e-9) else assertEquals(0.0, elevation(v, basis, view), 1.0e-9)
                }
                when {
                    poly.isEmpty() -> empty++
                    poly == corners -> full++
                    else -> partial++
                }

                // horizon line
                if (segment == null) {
                    assertTrue(poly.isEmpty() || poly == corners)
                } else {
                    val (a, b) = segment
                    assertTrue(onBorder(a, view) && onBorder(b, view))
                    assertEquals(0.0, elevation(a, basis, view), 1.0e-9)
                    assertEquals(0.0, elevation(b, basis, view), 1.0e-9)
                    val length = hypot(b.x - a.x, b.y - a.y)
                    assertTrue(length > 0.0)
                    assertTrue(poly.contains(a) && poly.contains(b))
                    // walking a -> b, the ground is on the right-hand side as seen on screen (y down)
                    val nx = -(b.y - a.y) / length
                    val ny = (b.x - a.x) / length
                    val mid = ScreenPoint((a.x + b.x) / 2.0, (a.y + b.y) / 2.0)
                    assertTrue(elevation(ScreenPoint(mid.x + 0.25 * nx, mid.y + 0.25 * ny), basis, view) < 0.0)
                    assertTrue(elevation(ScreenPoint(mid.x - 0.25 * nx, mid.y - 0.25 * ny), basis, view) > 0.0)
                }

                // pixels
                val probes = corners + ScreenPoint(view.widthPx / 2.0, view.heightPx / 2.0) +
                    List(60) { ScreenPoint(r.nextDouble() * view.widthPx, r.nextDouble() * view.heightPx) } +
                    // and some right next to the horizon line, where a wrong clip would show first
                    (segment?.let { (a, b) ->
                        List(10) {
                            val t = r.nextDouble()
                            ScreenPoint(a.x + t * (b.x - a.x) + (r.nextDouble() - 0.5) * 1.0e-3, a.y + t * (b.y - a.y) + (r.nextDouble() - 0.5) * 1.0e-3)
                        }.filter { it.x >= 0.0 && it.x <= view.widthPx && it.y >= 0.0 && it.y <= view.heightPx }
                    } ?: emptyList())
                for (p in probes) {
                    pixels++
                    val inside = poly.isNotEmpty() && insideConvex(p, poly)
                    val below = elevation(p, basis, view) < 0.0
                    if (inside != below) {
                        // only allowed for a pixel within a millionth of a pixel of the horizon
                        nearHorizon++
                        if (!horizonWithin(p, 1.0e-6, basis, view)) {
                            fail("pixel $p: inside=$inside but elevation ${elevation(p, basis, view)} (view $view, basis $basis, polygon $poly)")
                        }
                    }
                }
            }
        }
        println("ground polygon: $pixels pixels in ${views.size * 800} views ($empty all sky, $full all ground, $partial with a horizon); $nearHorizon within 1e-6 px of the horizon line")
        assertTrue(empty > 300 && full > 300 && partial > 1000)
    }

    @Test
    fun `looking level, the ground is the lower half and the horizon runs left to right`() {
        val view = ViewPort(1080.0, 1920.0, 60.0)
        val basis = VirtualCamera.basis(0.0, 0.0)
        assertEquals(
            listOf(ScreenPoint(1080.0, 960.0), ScreenPoint(1080.0, 1920.0), ScreenPoint(0.0, 1920.0), ScreenPoint(0.0, 960.0)),
            SkyChart.groundPolygon(basis, view),
        )
        assertEquals(Pair(ScreenPoint(0.0, 960.0), ScreenPoint(1080.0, 960.0)), SkyChart.horizonSegment(basis, view))

        // looking 10 deg up moves the horizon down by f tan(10 deg), still level
        val up = SkyChart.horizonSegment(VirtualCamera.basis(123.0, 10.0), view)!!
        val expectedY = 960.0 + view.focalLengthPx * Math.tan(10.0 * Angles.DEG_TO_RAD)
        assertEquals(expectedY, up.first.y, 1.0e-9)
        assertEquals(expectedY, up.second.y, 1.0e-9)
        assertEquals(0.0, up.first.x, 0.0)
        assertEquals(1080.0, up.second.x, 0.0)
    }

    @Test
    fun `a device turned on its side has the ground on one side`() {
        val view = ViewPort(1000.0, 600.0, 70.0)
        // rolled clockwise by 90 deg: the world's "down" is at the left of the screen... or the right; ask the projection
        for (roll in listOf(90.0, -90.0)) {
            val basis = VirtualCamera.basis(40.0, 0.0, roll)
            val poly = SkyChart.groundPolygon(basis, view)
            assertEquals(4, poly.size)
            val groundIsLeft = elevation(ScreenPoint(1.0, 300.0), basis, view) < 0.0
            assertEquals(!groundIsLeft, elevation(ScreenPoint(999.0, 300.0), basis, view) < 0.0)
            for (v in poly) assertTrue(if (groundIsLeft) v.x <= 500.0 + 1.0e-9 else v.x >= 500.0 - 1.0e-9)
            val (a, b) = SkyChart.horizonSegment(basis, view)!!
            assertEquals(500.0, a.x, 1.0e-9)
            assertEquals(500.0, b.x, 1.0e-9)
            assertEquals(setOf(0.0, 600.0), setOf(a.y, b.y))
        }
    }

    @Test
    fun `straight up is all sky and straight down is all ground`() {
        for (view in views) for (az in listOf(0.0, 77.0, 180.0, 359.0)) for (roll in listOf(0.0, 33.0, -90.0)) {
            assertTrue(SkyChart.groundPolygon(VirtualCamera.basis(az, 90.0, roll), view).isEmpty())
            assertNull(SkyChart.horizonSegment(VirtualCamera.basis(az, 90.0, roll), view))
            assertEquals(
                listOf(ScreenPoint(0.0, 0.0), ScreenPoint(view.widthPx, 0.0), ScreenPoint(view.widthPx, view.heightPx), ScreenPoint(0.0, view.heightPx)),
                SkyChart.groundPolygon(VirtualCamera.basis(az, -90.0, roll), view),
            )
            assertNull(SkyChart.horizonSegment(VirtualCamera.basis(az, -90.0, roll), view))
        }
    }

    /**
     * Bases built so that the up-component is EXACTLY zero at chosen corners. They are not unit
     * length, which the mapping does not need: only the sign of `forward.z + right.z xc + up.z yc`
     * matters, and with these numbers the sums cancel without rounding.
     */
    @Test
    fun `a horizon exactly through corners or along an edge is handled without slivers`() {
        val view = ViewPort(800.0, 800.0, 90.0)
        val h = (view.heightPx / 2.0) / view.focalLengthPx // |xc| and |yc| at the viewport border
        val tl = ScreenPoint(0.0, 0.0)
        val tr = ScreenPoint(800.0, 0.0)
        val br = ScreenPoint(800.0, 800.0)
        val bl = ScreenPoint(0.0, 800.0)
        fun basis(forwardZ: Double, rightZ: Double, upZ: Double) = ViewBasis(V3(0.0, 1.0, forwardZ), V3(1.0, 0.0, rightZ), V3(0.0, 0.0, upZ))

        // touches the top-left corner only, the rest is sky
        var b = basis(2.0 * h, 1.0, -1.0)
        assertEquals(0.0, elevation(tl, b, view), 0.0)
        assertTrue(elevation(tr, b, view) > 0.0 && elevation(bl, b, view) > 0.0 && elevation(br, b, view) > 0.0)
        assertTrue(SkyChart.groundPolygon(b, view).isEmpty())
        assertNull(SkyChart.horizonSegment(b, view))

        // touches the top-left corner only, the rest is ground
        b = basis(-2.0 * h, -1.0, 1.0)
        assertEquals(0.0, elevation(tl, b, view), 0.0)
        assertEquals(listOf(tl, tr, br, bl), SkyChart.groundPolygon(b, view))
        assertNull(SkyChart.horizonSegment(b, view))

        // the diagonal from the top-left to the bottom-right corner; ground at the bottom-left
        b = basis(0.0, 1.0, 1.0)
        assertEquals(0.0, elevation(tl, b, view), 0.0)
        assertEquals(0.0, elevation(br, b, view), 0.0)
        assertTrue(elevation(bl, b, view) < 0.0 && elevation(tr, b, view) > 0.0)
        assertEquals(listOf(tl, br, bl), SkyChart.groundPolygon(b, view))
        assertEquals(Pair(tl, br), SkyChart.horizonSegment(b, view))

        // exactly along the top edge, ground inside
        b = basis(-h, 0.0, 1.0)
        assertEquals(0.0, elevation(tl, b, view), 0.0)
        assertEquals(0.0, elevation(tr, b, view), 0.0)
        assertEquals(listOf(tl, tr, br, bl), SkyChart.groundPolygon(b, view))
        assertEquals(Pair(tl, tr), SkyChart.horizonSegment(b, view))

        // exactly along the top edge, sky inside: no ground area, the line is still the edge
        b = basis(h, 0.0, -1.0)
        assertEquals(0.0, elevation(tl, b, view), 0.0)
        assertTrue(SkyChart.groundPolygon(b, view).isEmpty())
        assertEquals(Pair(tr, tl), SkyChart.horizonSegment(b, view))

        // parallel to the left and right edges, through the centre; ground on the left, which is
        // the right-hand side of somebody walking down the screen
        b = basis(0.0, 1.0, 0.0)
        assertEquals(listOf(tl, ScreenPoint(400.0, 0.0), ScreenPoint(400.0, 800.0), bl), SkyChart.groundPolygon(b, view))
        assertEquals(Pair(ScreenPoint(400.0, 0.0), ScreenPoint(400.0, 800.0)), SkyChart.horizonSegment(b, view))
    }

    @Test
    fun `unusable input gives the empty answers`() {
        val basis = VirtualCamera.basis(0.0, 0.0)
        val broken = ViewBasis(V3(Double.NaN, 0.0, 0.0), V3.X, V3.Z)
        for (view in listOf(ViewPort(0.0, 0.0, 60.0), ViewPort(100.0, 100.0, 180.0), ViewPort(Double.NaN, 100.0, 60.0), ViewPort(100.0, -1.0, 60.0))) {
            assertTrue(SkyChart.groundPolygon(basis, view).isEmpty())
            assertNull(SkyChart.horizonSegment(basis, view))
            assertTrue(SkyChart.elevationCircle(10.0, basis, view).isEmpty())
            assertTrue(SkyChart.polyline(listOf(0.0 to 0.0, 1.0 to 0.0), basis, view).isEmpty())
            assertNull(SkyChart.edgeHint(180.0, 0.0, basis, view, 10.0))
            assertFalse(SkyChart.onScreen(ScreenPoint(0.0, 0.0), view))
        }
        val view = ViewPort(100.0, 100.0, 60.0)
        assertTrue(SkyChart.groundPolygon(broken, view).isEmpty())
        assertNull(SkyChart.horizonSegment(broken, view))
        assertTrue(SkyChart.elevationCircle(10.0, broken, view).isEmpty())
        assertTrue(SkyChart.polyline(listOf(0.0 to 0.0, 1.0 to 0.0), broken, view).isEmpty())
        assertNull(SkyChart.edgeHint(180.0, 0.0, broken, view, 10.0))
        // three horizontal vectors are no view at all (the up-component is zero at every pixel):
        // no ground and no horizon line, not a full-screen polygon
        val flat = ViewBasis(V3.X, V3.Y, V3(-1.0, 0.0, 0.0))
        assertTrue(SkyChart.groundPolygon(flat, view).isEmpty())
        assertNull(SkyChart.horizonSegment(flat, view))
        for (el in listOf(90.0, -90.0, 91.0, Double.NaN, Double.POSITIVE_INFINITY)) assertTrue(SkyChart.elevationCircle(el, basis, view).isEmpty())
        assertNull(SkyChart.edgeHint(Double.NaN, 0.0, basis, view, 10.0))
        assertNull(SkyChart.edgeHint(0.0, Double.NEGATIVE_INFINITY, basis, view, 10.0))
    }

    // ---------------------------------------------------------------- elevation circles

    /** Angle between neighbouring samples of a circle at [elevationDeg] taken at n azimuths [deg]. */
    private fun sampleSpacingDeg(elevationDeg: Double, n: Int): Double =
        2.0 * asin(cos(elevationDeg * Angles.DEG_TO_RAD) * sin(Math.PI / n)) * Angles.RAD_TO_DEG

    @Test
    fun `elevation circles lie on their elevation, keep everything in view and never jump`() {
        val r = Random(77L)
        var polylines = 0
        var points = 0
        var worstRatio = 0.0
        for (view in views.dropLast(1)) {
            for (case in 0 until 300) {
                val basis = randomBasis(r, case)
                val el = listOf(-60.0, -30.0, 0.0, 10.0, 30.0, 45.0, 60.0, 75.0, 85.0, 89.5)[r.nextInt(10)]
                val step = listOf(0.5, 2.0, 5.0)[r.nextInt(3)]
                val margin = listOf(0.0, 32.0)[r.nextInt(2)]
                val n = SkyChart.circleSampleCount(step)
                val circle = SkyChart.elevationCircle(el, basis, view, step, margin)
                val spacing = sampleSpacingDeg(el, n)

                // the bound of the KDoc: f D / cos^2(c + D), c = angle to the corner of the enlarged viewport
                val f = view.focalLengthPx
                val corner = atan(hypot(view.widthPx / 2.0 + margin, view.heightPx / 2.0 + margin) / f)
                val reach = corner + spacing * Angles.DEG_TO_RAD
                val bound = if (reach < 89.0 * Angles.DEG_TO_RAD) f * spacing * Angles.DEG_TO_RAD / (cos(reach) * cos(reach)) else Double.POSITIVE_INFINITY

                val drawn = HashSet<ScreenPoint>()
                for (line in circle) {
                    polylines++
                    assertTrue(line.size >= 2)
                    for ((i, p) in line.withIndex()) {
                        points++
                        drawn.add(p)
                        val (az, e) = SkyProjector.unproject(p, basis, view)
                        assertEquals(el, e, 1.0e-9)
                        if (i > 0) {
                            val q = line[i - 1]
                            val (az0, e0) = SkyProjector.unproject(q, basis, view)
                            // neighbours on the line are neighbouring samples of the circle: nothing is skipped
                            assertEquals(spacing, Angles.separationDeg(az0, e0, az, e), 1.0e-7)
                            val jump = hypot(p.x - q.x, p.y - q.y)
                            assertTrue("jump $jump px > bound $bound px", jump <= bound * (1.0 + 1.0e-9))
                            if (bound.isFinite()) worstRatio = maxOf(worstRatio, jump / bound)
                        }
                    }
                }
                // every sample that projects into the viewport is drawn, joined to both its neighbours
                for (i in 0 until n) {
                    val p = SkyProjector.project(i * 360.0 / n, el, basis, view) ?: continue
                    if (!SkyChart.onScreen(p, view)) continue
                    assertTrue("sample $i of the $el deg circle is in view but not drawn", p in drawn)
                    val line = circle.single { p in it }
                    for (neighbour in listOf(i + 1, i - 1 + n)) {
                        val q = SkyProjector.project((neighbour % n) * 360.0 / n, el, basis, view) ?: continue
                        val at = line.indexOf(p)
                        assertTrue(line.getOrNull(at + 1) == q || line.getOrNull(at - 1) == q || (line.first() == line.last() && (at == 0 || at == line.size - 1)))
                    }
                }
            }
        }
        println("elevation circles: $polylines polylines, $points points; longest segment is ${"%.3f".format(worstRatio)} of its bound")
        assertTrue(polylines > 300 && points > 10_000)
        assertTrue(worstRatio <= 1.0)
    }

    @Test
    fun `a circle wholly in view is one closed line, one that leaves the view is cut there`() {
        val view = ViewPort(1000.0, 1000.0, 100.0)
        val zenith = VirtualCamera.basis(0.0, 90.0)
        val closed = SkyChart.elevationCircle(80.0, zenith, view)
        assertEquals(1, closed.size)
        assertEquals(181, closed[0].size)
        assertEquals(closed[0].first(), closed[0].last())
        // a circle 10 deg from the zenith is a circle of radius f tan(10 deg) around the view centre
        val radius = view.focalLengthPx * Math.tan(10.0 * Angles.DEG_TO_RAD)
        for (p in closed[0]) assertEquals(radius, hypot(p.x - 500.0, p.y - 500.0), 1.0e-9)

        // looking north, the 30 deg circle enters at the left and leaves at the right: one line, although
        // its azimuths run through north (..., 358, 0, 2, ...) where the sample numbering starts again
        val north = VirtualCamera.basis(0.0, 20.0)
        val arc = SkyChart.elevationCircle(30.0, north, ViewPort(1080.0, 1920.0, 60.0))
        assertEquals(1, arc.size)
        for (i in 1 until arc[0].size) assertTrue(arc[0][i].x > arc[0][i - 1].x)
        assertTrue(arc[0].first().x < 0.0 && arc[0].last().x > 1080.0)
        assertTrue(arc[0].first().x > -150.0 && arc[0].last().x < 1230.0)

        // the horizon drawn as a circle coincides with the exact horizon line
        val level = VirtualCamera.basis(200.0, 0.0)
        val horizon = SkyChart.elevationCircle(0.0, level, ViewPort(1080.0, 1920.0, 60.0))
        assertEquals(1, horizon.size)
        for (p in horizon[0]) assertEquals(960.0, p.y, 1.0e-9)

        // behind the camera nothing is drawn; a circle the view never meets gives nothing
        assertTrue(SkyChart.elevationCircle(-60.0, north, ViewPort(1080.0, 1920.0, 60.0)).isEmpty())
    }

    @Test
    fun `the azimuth step is clamped`() {
        assertEquals(180, SkyChart.circleSampleCount(2.0))
        assertEquals(1440, SkyChart.circleSampleCount(0.0001))
        assertEquals(1440, SkyChart.circleSampleCount(-3.0))
        assertEquals(12, SkyChart.circleSampleCount(1000.0))
        assertEquals(180, SkyChart.circleSampleCount(Double.NaN))
        assertEquals(52, SkyChart.circleSampleCount(7.0)) // 360 / 7 rounded up: never coarser than asked
        val view = ViewPort(1000.0, 1000.0, 100.0)
        assertEquals(1441, SkyChart.elevationCircle(80.0, VirtualCamera.basis(0.0, 90.0), view, stepDeg = 0.0).single().size)
        assertEquals(13, SkyChart.elevationCircle(80.0, VirtualCamera.basis(0.0, 90.0), view, stepDeg = 90.0).single().size)
    }

    // ---------------------------------------------------------------- polyline

    @Test
    fun `a path is split at unprojectable points and at gaps, and nowhere else`() {
        val view = ViewPort(1080.0, 1920.0, 60.0)
        val basis = VirtualCamera.basis(0.0, 10.0)
        fun p(az: Double, el: Double) = SkyProjector.project(az, el, basis, view)!!

        assertEquals(listOf(listOf(p(0.0, 10.0), p(5.0, 10.0), p(10.0, 10.0))), SkyChart.polyline(listOf(0.0 to 10.0, 5.0 to 10.0, 10.0 to 10.0), basis, view))

        val jump = listOf(0.0 to 10.0, 5.0 to 10.0, 40.0 to 10.0, 45.0 to 10.0)
        assertEquals(listOf(listOf(p(0.0, 10.0), p(5.0, 10.0)), listOf(p(40.0, 10.0), p(45.0, 10.0))), SkyChart.polyline(jump, basis, view))
        val joined = listOf(listOf(p(0.0, 10.0), p(5.0, 10.0), p(40.0, 10.0), p(45.0, 10.0)))
        assertEquals(joined, SkyChart.polyline(jump, basis, view, maxGapDeg = 50.0))
        assertEquals(joined, SkyChart.polyline(jump, basis, view, maxGapDeg = 0.0))
        assertEquals(joined, SkyChart.polyline(jump, basis, view, maxGapDeg = Double.NaN))

        // the gap is measured on the sky, on both sides of the limit
        assertEquals(1, SkyChart.polyline(listOf(0.0 to 0.0, 0.0 to 9.99), basis, view).size)
        assertTrue(SkyChart.polyline(listOf(0.0 to 0.0, 0.0 to 10.01), basis, view).isEmpty())

        // a point behind the camera, or not a number, ends a line; single points are not lines
        assertTrue(SkyChart.polyline(listOf(0.0 to 10.0, 180.0 to 10.0, 5.0 to 10.0), basis, view).isEmpty())
        assertEquals(
            listOf(listOf(p(0.0, 10.0), p(5.0, 10.0)), listOf(p(10.0, 10.0), p(15.0, 10.0))),
            SkyChart.polyline(listOf(0.0 to 10.0, 5.0 to 10.0, 180.0 to 0.0, 10.0 to 10.0, 15.0 to 10.0), basis, view),
        )
        assertEquals(
            listOf(listOf(p(0.0, 10.0), p(5.0, 10.0)), listOf(p(10.0, 10.0), p(15.0, 10.0))),
            SkyChart.polyline(listOf(0.0 to 10.0, 5.0 to 10.0, Double.NaN to 10.0, 10.0 to 10.0, 15.0 to 10.0), basis, view),
        )
        assertTrue(SkyChart.polyline(emptyList(), basis, view).isEmpty())
        assertTrue(SkyChart.polyline(listOf(0.0 to 10.0), basis, view).isEmpty())

        // through the zenith the azimuth flips by 180 deg while the sky direction moves 2 deg: no split
        val overhead = SkyChart.polyline(listOf(0.0 to 80.0, 0.0 to 89.0, 180.0 to 89.0, 180.0 to 80.0), VirtualCamera.basis(0.0, 90.0), view)
        assertEquals(1, overhead.size)
        assertEquals(4, overhead[0].size)
    }

    @Test
    fun `a long random path comes back complete and in order`() {
        val r = Random(5L)
        val view = ViewPort(1920.0, 1080.0, 90.0)
        for (case in 0 until 200) {
            val basis = randomBasis(r, case)
            var az = r.nextDouble() * 360.0
            var el = r.nextDouble() * 120.0 - 60.0
            val path = List(300) {
                az += r.nextDouble() * 8.0 - 2.0
                el = (el + r.nextDouble() * 4.0 - 2.0).coerceIn(-89.0, 89.0)
                az to el
            }
            val lines = SkyChart.polyline(path, basis, view)
            val projected = path.map { SkyProjector.project(it.first, it.second, basis, view) }
            // every returned point is a projected input point, in input order, each used once
            var cursor = 0
            for (line in lines) {
                assertTrue(line.size >= 2)
                for ((i, q) in line.withIndex()) {
                    while (cursor < projected.size && projected[cursor] != q) {
                        // a skipped input is unprojectable, or stood alone between two breaks
                        cursor++
                    }
                    assertTrue(cursor < projected.size)
                    if (i > 0) {
                        // consecutive on the line = consecutive in the input, and close enough
                        assertEquals(line[i - 1], projected[cursor - 1])
                        assertTrue(Angles.separationDeg(path[cursor - 1].first, path[cursor - 1].second, path[cursor].first, path[cursor].second) <= 10.0)
                    }
                    cursor++
                }
            }
            // every pair of projectable, close neighbours is joined
            val segments = lines.flatMap { it.zipWithNext() }.toSet()
            for (i in 1 until path.size) {
                val a = projected[i - 1] ?: continue
                val b = projected[i] ?: continue
                if (Angles.separationDeg(path[i - 1].first, path[i - 1].second, path[i].first, path[i].second) <= 10.0) assertTrue(Pair(a, b) in segments)
            }
        }
    }

    // ---------------------------------------------------------------- on screen, edge arrows

    @Test
    fun `onScreen includes the border and honours the margin`() {
        val view = ViewPort(100.0, 200.0, 60.0)
        assertTrue(SkyChart.onScreen(ScreenPoint(0.0, 0.0), view))
        assertTrue(SkyChart.onScreen(ScreenPoint(100.0, 200.0), view))
        assertFalse(SkyChart.onScreen(ScreenPoint(-0.001, 50.0), view))
        assertFalse(SkyChart.onScreen(ScreenPoint(50.0, 200.001), view))
        assertTrue(SkyChart.onScreen(ScreenPoint(-5.0, 205.0), view, marginPx = 5.0))
        assertFalse(SkyChart.onScreen(ScreenPoint(-5.001, 50.0), view, marginPx = 5.0))
        assertFalse(SkyChart.onScreen(ScreenPoint(4.0, 50.0), view, marginPx = -5.0))
        assertTrue(SkyChart.onScreen(ScreenPoint(5.0, 50.0), view, marginPx = -5.0))
        assertFalse(SkyChart.onScreen(ScreenPoint(Double.NaN, 50.0), view))
        assertFalse(SkyChart.onScreen(ScreenPoint(50.0, 50.0), view, marginPx = Double.NaN))
    }

    @Test
    fun `the edge arrow says left, right, up, down or turn around`() {
        val view = ViewPort(1000.0, 2000.0, 60.0)
        val basis = VirtualCamera.basis(0.0, 20.0) // facing north, tilted 20 deg up
        val inset = 40.0

        // in view: no arrow
        assertNull(SkyChart.edgeHint(0.0, 20.0, basis, view, inset))
        assertNull(SkyChart.edgeHint(10.0, 30.0, basis, view, inset))
        assertNull(SkyChart.edgeHint(350.0, -10.0, basis, view, inset))

        val right = SkyChart.edgeHint(70.0, 20.0, basis, view, inset)!!
        assertEquals(TurnHint.RIGHT, right.turn)
        assertEquals(960.0, right.x, 0.0)
        val left = SkyChart.edgeHint(290.0, 20.0, basis, view, inset)!!
        assertEquals(TurnHint.LEFT, left.turn)
        assertEquals(40.0, left.x, 0.0)
        // east and west of north at the same height mirror each other
        assertEquals(right.y, left.y, 1.0e-9)
        assertEquals(360.0 - right.screenBearingDeg, left.screenBearingDeg, 1.0e-9)

        val up = SkyChart.edgeHint(0.0, 85.0, basis, view, inset)!!
        assertEquals(TurnHint.UP, up.turn)
        assertEquals(40.0, up.y, 0.0)
        assertEquals(500.0, up.x, 1.0e-9)
        assertEquals(65.0, up.offAxisDeg, 1.0e-9)
        val down = SkyChart.edgeHint(0.0, -45.0, basis, view, inset)!!
        assertEquals(TurnHint.DOWN, down.turn)
        assertEquals(1960.0, down.y, 0.0)
        assertEquals(500.0, down.x, 1.0e-9)
        assertEquals(180.0, down.screenBearingDeg, 1.0e-9)

        // behind: due south at the same height is 140 deg away
        val behind = SkyChart.edgeHint(180.0, 20.0, basis, view, inset)!!
        assertEquals(TurnHint.TURN_AROUND, behind.turn)
        assertEquals(140.0, behind.offAxisDeg, 1.0e-9)
        // exactly behind: still an arrow on the rectangle, with finite numbers
        val opposite = SkyChart.edgeHint(180.0, -20.0, basis, view, inset)!!
        assertEquals(TurnHint.TURN_AROUND, opposite.turn)
        assertEquals(180.0, opposite.offAxisDeg, 1.0e-6)
        assertTrue(opposite.x in 40.0..960.0 && opposite.y in 40.0..1960.0)

        // "turn around" starts beyond 120 deg from the view centre
        val level = VirtualCamera.basis(0.0, 0.0)
        assertEquals(TurnHint.RIGHT, SkyChart.edgeHint(119.9, 0.0, level, view, inset)!!.turn)
        assertEquals(TurnHint.TURN_AROUND, SkyChart.edgeHint(120.1, 0.0, level, view, inset)!!.turn)
        assertEquals(TurnHint.LEFT, SkyChart.edgeHint(240.1, 0.0, level, view, inset)!!.turn)
        assertEquals(TurnHint.TURN_AROUND, SkyChart.edgeHint(239.9, 0.0, level, view, inset)!!.turn)

        // inside the viewport but in the inset band: an arrow; just inside the inset rectangle: none
        val (azBand, elBand) = SkyProjector.unproject(ScreenPoint(990.0, 700.0), basis, view)
        val band = SkyChart.edgeHint(azBand, elBand, basis, view, inset)!!
        assertEquals(960.0, band.x, 0.0)
        assertEquals(TurnHint.RIGHT, band.turn)
        val (azIn, elIn) = SkyProjector.unproject(ScreenPoint(959.0, 700.0), basis, view)
        assertNull(SkyChart.edgeHint(azIn, elIn, basis, view, inset))
    }

    @Test
    fun `the edge arrow lies on the inset rectangle, on the ray towards the object`() {
        val r = Random(99L)
        var arrows = 0
        val turns = HashSet<TurnHint>()
        for (view in views.dropLast(1)) {
            val cx = view.widthPx / 2.0
            val cy = view.heightPx / 2.0
            for (case in 0 until 400) {
                val basis = randomBasis(r, case)
                val inset = listOf(0.0, 24.0, 60.0)[r.nextInt(3)]
                val az = r.nextDouble() * 360.0
                val el = asin(r.nextDouble() * 2.0 - 1.0) * Angles.RAD_TO_DEG // uniform on the sphere
                val p = SkyProjector.project(az, el, basis, view)
                val hint = SkyChart.edgeHint(az, el, basis, view, inset)
                val inside = p != null && p.x >= inset && p.x <= view.widthPx - inset && p.y >= inset && p.y <= view.heightPx - inset
                assertEquals(inside, hint == null)
                if (hint == null) continue
                arrows++
                turns.add(hint.turn)
                val off = SkyProjector.offAxis(az, el, basis)
                assertEquals(off.screenBearingDeg, hint.screenBearingDeg, 0.0)
                assertEquals(off.angleDeg, hint.offAxisDeg, 0.0)
                assertEquals(off.angleDeg > 120.0, hint.turn == TurnHint.TURN_AROUND)
                // on the border of the inset rectangle
                assertTrue(hint.x >= inset && hint.x <= view.widthPx - inset && hint.y >= inset && hint.y <= view.heightPx - inset)
                assertTrue(hint.x == inset || hint.x == view.widthPx - inset || hint.y == inset || hint.y == view.heightPx - inset)
                // on the ray from the view centre along the screen bearing (0 = up, 90 = right)
                val ux = sin(off.screenBearingDeg * Angles.DEG_TO_RAD)
                val uy = -cos(off.screenBearingDeg * Angles.DEG_TO_RAD)
                val dx = hint.x - cx
                val dy = hint.y - cy
                assertEquals(0.0, dx * uy - dy * ux, 1.0e-9 * (view.widthPx + view.heightPx))
                assertTrue(dx * ux + dy * uy > 0.0)
                // for an object in front of the camera that ray leads to its own pixel
                if (p != null) {
                    val px = p.x - cx
                    val py = p.y - cy
                    assertEquals(0.0, (dx * py - dy * px) / hypot(px, py), 1.0e-7 * (view.widthPx + view.heightPx))
                    assertTrue(dx * px + dy * py > 0.0)
                    assertTrue(hypot(dx, dy) <= hypot(px, py) + 1.0e-9)
                }
            }
        }
        assertTrue(arrows > 1500)
        assertEquals(TurnHint.entries.toSet(), turns)
    }

    @Test
    fun `an inset larger than the view collapses to the centre line instead of failing`() {
        val view = ViewPort(300.0, 500.0, 60.0)
        val basis = VirtualCamera.basis(0.0, 0.0)
        val hint = SkyChart.edgeHint(90.0, 0.0, basis, view, 10_000.0)!!
        assertEquals(150.0, hint.x, 0.0)
        assertEquals(250.0, hint.y, 1.0e-9)
        assertNotNull(SkyChart.edgeHint(90.0, 0.0, basis, view, Double.NaN))
        assertEquals(300.0, SkyChart.edgeHint(90.0, 0.0, basis, view, -50.0)!!.x, 0.0)
    }
}
