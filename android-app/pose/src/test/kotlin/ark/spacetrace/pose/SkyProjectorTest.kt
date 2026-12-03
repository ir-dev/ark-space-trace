package ark.spacetrace.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.tan

class SkyProjectorTest {

    private val portrait = ViewPort(1080.0, 1920.0, 60.0)
    private val landscape = ViewPort(1920.0, 1080.0, 90.0)

    private fun assertPoint(message: String, x: Double, y: Double, actual: ScreenPoint?, tolerance: Double = 1e-9) {
        assertNotNull("$message: expected a point", actual)
        assertEquals("$message: x", x, actual!!.x, tolerance)
        assertEquals("$message: y", y, actual.y, tolerance)
    }

    // ---- viewport ------------------------------------------------------------------------------

    @Test
    fun verticalFovFollowsFromAspectRatioWithSquarePixels() {
        // 90 degrees across 1920 px -> focal = 960 px; the 1080 px side then spans 2 atan(540/960).
        assertEquals(960.0, landscape.focalLengthPx, 1e-9)
        assertEquals(2 * Math.toDegrees(atan(540.0 / 960.0)), landscape.verticalFovDeg, 1e-12)
        assertEquals(58.7155, landscape.verticalFovDeg, 1e-4)
        // A square view has equal fields of view.
        assertEquals(50.0, ViewPort(700.0, 700.0, 50.0).verticalFovDeg, 1e-12)
        // Portrait: the vertical field is the larger one.
        assertTrue(portrait.verticalFovDeg > portrait.horizontalFovDeg)
        assertEquals(2 * Math.toDegrees(atan(tan(Math.toRadians(30.0)) * 1920.0 / 1080.0)), portrait.verticalFovDeg, 1e-12)
    }

    // ---- centre and edges ----------------------------------------------------------------------

    @Test
    fun viewCentreProjectsToViewportCentre() {
        for (vp in listOf(portrait, landscape)) {
            for ((az, el, roll) in listOf(Triple(0.0, 0.0, 0.0), Triple(133.0, 41.0, 0.0), Triple(359.5, -20.0, 35.0), Triple(250.0, 80.0, -120.0))) {
                val basis = VirtualCamera.basis(az, el, roll)
                assertPoint("centre of ($az, $el, $roll)", vp.widthPx / 2, vp.heightPx / 2, SkyProjector.project(az, el, basis, vp), 1e-9)
            }
        }
    }

    @Test
    fun halfTheHorizontalFovToTheRightLandsOnTheRightEdge() {
        // Camera level, facing north; a point on the horizon half a field of view to the east.
        val basis = VirtualCamera.basis(0.0, 0.0)
        assertPoint("right edge", 1920.0, 540.0, SkyProjector.project(45.0, 0.0, basis, landscape))
        assertPoint("left edge", 0.0, 540.0, SkyProjector.project(-45.0, 0.0, basis, landscape))
        assertPoint("right edge, portrait", 1080.0, 960.0, SkyProjector.project(30.0, 0.0, basis, portrait))
        // Half-way in angle is NOT half-way in pixels for a pinhole: tan(22.5)/tan(45) = 0.414.
        assertPoint("22.5 degrees right", 960.0 + 960.0 * tan(Math.toRadians(22.5)), 540.0, SkyProjector.project(22.5, 0.0, basis, landscape))

        // Same with the camera pointed anywhere: step half the FOV along the camera's own right axis.
        val tilted = VirtualCamera.basis(200.0, 50.0, 15.0)
        val half = Math.toRadians(landscape.horizontalFovDeg / 2)
        val toRightEdge = tilted.forward * Math.cos(half) + tilted.right * Math.sin(half)
        assertPoint("right edge of a tilted, rolled camera", 1920.0, 540.0, SkyProjector.project(toRightEdge, tilted, landscape))
    }

    @Test
    fun halfTheVerticalFovUpLandsOnTheTopEdgeAndYGrowsDownwards() {
        val basis = VirtualCamera.basis(0.0, 0.0)
        val halfV = landscape.verticalFovDeg / 2
        assertPoint("top edge", 960.0, 0.0, SkyProjector.project(0.0, halfV, basis, landscape))
        assertPoint("bottom edge", 960.0, 1080.0, SkyProjector.project(0.0, -halfV, basis, landscape))
        // Higher in the sky = smaller y.
        val low = SkyProjector.project(0.0, 5.0, basis, landscape)!!
        val high = SkyProjector.project(0.0, 10.0, basis, landscape)!!
        assertTrue(high.y < low.y && low.y < 540.0)
        // East of the centre = larger x (the sky is seen from inside, not mirrored).
        assertTrue(SkyProjector.project(5.0, 0.0, basis, landscape)!!.x > 960.0)
    }

    @Test
    fun pointsOutsideTheViewportAreStillReturned() {
        val basis = VirtualCamera.basis(0.0, 0.0)
        val p = SkyProjector.project(70.0, 0.0, basis, landscape)!!
        assertEquals(960.0 + 960.0 * tan(Math.toRadians(70.0)), p.x, 1e-9)
        assertTrue("off the right edge", p.x > landscape.widthPx)
        assertEquals(540.0, p.y, 1e-9)
    }

    // ---- behind the camera and guard -----------------------------------------------------------

    @Test
    fun behindTheCameraReturnsNull() {
        val basis = VirtualCamera.basis(0.0, 0.0)
        assertNull("directly behind", SkyProjector.project(180.0, 0.0, basis, landscape))
        assertNull("behind and up", SkyProjector.project(170.0, 30.0, basis, landscape))
        assertNull("exactly sideways", SkyProjector.project(90.0, 0.0, basis, landscape))
        assertNull("just behind sideways", SkyProjector.project(90.5, 0.0, basis, landscape))
        assertNull("zenith with a level camera is 90 degrees off axis", SkyProjector.project(0.0, 90.0, basis, landscape))
        // Guard angle: 88.9 degrees off axis still projects, 89.1 does not.
        assertNotNull(SkyProjector.project(88.9, 0.0, basis, landscape))
        assertNull(SkyProjector.project(89.1, 0.0, basis, landscape))
        assertEquals(89.0, SkyProjector.MAX_OFF_AXIS_DEG, 0.0)
        // A mirrored ghost of something behind the camera must never appear: scan the whole sky.
        var az = 0.0
        while (az < 360.0) {
            var el = -90.0
            while (el <= 90.0) {
                val p = SkyProjector.project(az, el, basis, landscape)
                val offAxis = Angles.separationDeg(SkyDirections.toWorld(az, el), basis.forward)
                assertEquals("($az, $el) is $offAxis off axis", offAxis <= 89.0, p != null)
                el += 6.0
            }
            az += 6.0
        }
    }

    @Test
    fun unusableInputReturnsNullInsteadOfNonsense() {
        val basis = VirtualCamera.basis(0.0, 0.0)
        assertNull(SkyProjector.project(Double.NaN, 0.0, basis, landscape))
        assertNull(SkyProjector.project(0.0, 0.0, basis, ViewPort(0.0, 0.0, 60.0)))
        assertNull(SkyProjector.project(0.0, 0.0, basis, ViewPort(1080.0, 1920.0, 0.0)))
        assertNull(SkyProjector.project(0.0, 0.0, basis, ViewPort(1080.0, 1920.0, 180.0)))
        assertNull(SkyProjector.project(0.0, 0.0, basis, ViewPort(1080.0, Double.NaN, 60.0)))
        assertNull(SkyProjector.project(V3.ZERO, basis, landscape))
        val nan = V3(Double.NaN, Double.NaN, Double.NaN)
        assertNull(SkyProjector.project(0.0, 0.0, ViewBasis(nan, nan, nan), landscape))
        assertFalse(ViewPort(-5.0, 10.0, 60.0).isValid)
        assertTrue(landscape.isValid)
        val (az, el) = SkyProjector.unproject(ScreenPoint(1.0, 1.0), basis, ViewPort(0.0, 0.0, 60.0))
        assertTrue(az.isNaN() && el.isNaN())
    }

    // ---- round trip ----------------------------------------------------------------------------

    @Test
    fun unprojectInvertsProject() {
        val cameras = listOf(
            VirtualCamera.basis(0.0, 0.0), VirtualCamera.basis(359.0, 10.0, 20.0),
            VirtualCamera.basis(123.0, 67.0, -75.0), VirtualCamera.basis(250.0, -30.0, 170.0),
            VirtualCamera.basis(10.0, 89.5, 0.0),
        )
        var checked = 0
        for (basis in cameras) for (vp in listOf(portrait, landscape)) {
            // pixel -> sky -> pixel, on a grid that includes the corners and points outside the view
            var x = -200.0
            while (x <= vp.widthPx + 200.0) {
                var y = -200.0
                while (y <= vp.heightPx + 200.0) {
                    val (az, el) = SkyProjector.unproject(ScreenPoint(x, y), basis, vp)
                    assertPoint("pixel ($x, $y)", x, y, SkyProjector.project(az, el, basis, vp), 1e-7)
                    assertTrue(az >= 0.0 && az < 360.0 && el >= -90.0 && el <= 90.0)
                    checked++
                    y += 212.0
                }
                x += 160.0
            }
        }
        assertTrue(checked > 500)

        // sky -> pixel -> sky
        val basis = VirtualCamera.basis(300.0, 35.0, 10.0)
        for ((az, el) in listOf(Pair(300.0, 35.0), Pair(280.0, 20.0), Pair(330.0, 60.0), Pair(301.0, 34.0))) {
            val p = SkyProjector.project(az, el, basis, portrait)!!
            val (az2, el2) = SkyProjector.unproject(p, basis, portrait)
            TestSupport.assertAzimuth("azimuth", az, az2, 1e-9)
            assertEquals(el, el2, 1e-9)
        }
    }

    @Test
    fun unprojectOfTheCentrePixelIsThePointing() {
        val basis = VirtualCamera.basis(211.0, 17.0, 33.0)
        val (az, el) = SkyProjector.unproject(ScreenPoint(540.0, 960.0), basis, portrait)
        assertEquals(211.0, az, 1e-10)
        assertEquals(17.0, el, 1e-10)
    }

    // ---- continuity ----------------------------------------------------------------------------

    @Test
    fun azimuthWrapAcrossNorthProjectsContinuously() {
        // Camera looking just west of north; a row of points across the 359 -> 0 seam.
        val basis = VirtualCamera.basis(359.5, 10.0)
        var previous: ScreenPoint? = null
        var az = 355.0
        var steps = 0
        while (az <= 365.0 + 1e-9) { // 355 .. 365 in 0.25 degree steps, passed as 355..359.75, 0..5
            val wrapped = if (az >= 360.0) az - 360.0 else az
            val p = SkyProjector.project(wrapped, 10.0, basis, landscape)!!
            if (previous != null) {
                val dx = p.x - previous.x
                assertTrue("x increases smoothly across the seam at az=$wrapped (dx=$dx)", dx > 3.5 && dx < 5.0)
                assertTrue(abs(p.y - previous.y) < 0.2)
            }
            previous = p
            az += 0.25
            steps++
        }
        assertEquals(41, steps)
        // 359.9 and 0.1 are neighbours on screen, not a screen-width apart.
        val a = SkyProjector.project(359.9, 10.0, basis, landscape)!!
        val b = SkyProjector.project(0.1, 10.0, basis, landscape)!!
        assertTrue(abs(a.x - b.x) < 4.0)
        // Azimuth given as -0.5, 359.5 or 719.5 is the same point.
        val c = SkyProjector.project(359.5, 10.0, basis, landscape)!!
        assertPoint("negative azimuth", c.x, c.y, SkyProjector.project(-0.5, 10.0, basis, landscape))
        assertPoint("azimuth > 360", c.x, c.y, SkyProjector.project(719.5, 10.0, basis, landscape))
        // And a camera at azimuth 359.5 equals a camera at -0.5.
        assertPoint("camera wrap", c.x, c.y, SkyProjector.project(359.5, 10.0, VirtualCamera.basis(-0.5, 10.0), landscape))
    }

    @Test
    fun nearZenithCentreIsStable() {
        // A star 5 degrees from the zenith, towards azimuth 200.
        val starAz = 200.0
        val starEl = 85.0
        // Steer the virtual camera through the zenith along a fixed azimuth: the star's screen
        // position must move smoothly (no jump, no NaN) all the way through elevation 90.
        var previous: ScreenPoint? = null
        var el = 80.0
        while (el <= 90.0 + 1e-9) {
            val basis = VirtualCamera.basis(30.0, el)
            assertTrue("basis orthonormal at el=$el", basis.isOrthonormal(1e-12))
            val p = SkyProjector.project(starAz, starEl, basis, landscape)!!
            assertTrue(p.x.isFinite() && p.y.isFinite())
            if (previous != null) {
                val step = Math.hypot(p.x - previous.x, p.y - previous.y)
                // 0.5 degrees of camera motion at 960 px focal is about 8.4 px.
                assertTrue("smooth step at el=$el: $step px", step > 7.5 && step < 9.5)
            }
            previous = p
            el += 0.5
        }
        // Exactly at the zenith the centre still projects to the centre, for any azimuth setting.
        for (az in doubleArrayOf(0.0, 30.0, 180.0, 299.0)) {
            val basis = VirtualCamera.basis(az, 90.0)
            assertPoint("zenith centre", 960.0, 540.0, SkyProjector.project(az, 90.0, basis, landscape))
            assertPoint("zenith via another azimuth", 960.0, 540.0, SkyProjector.project(az + 77.0, 90.0, basis, landscape))
        }
        // At the zenith, turning the azimuth control just spins the picture about the centre:
        // the star keeps its distance from the centre (5 degrees -> 960 * tan(5 deg) px).
        val r = 960.0 * tan(Math.toRadians(5.0))
        for (az in doubleArrayOf(0.0, 45.0, 200.0, 310.0)) {
            val p = SkyProjector.project(starAz, starEl, VirtualCamera.basis(az, 90.0), landscape)!!
            assertEquals(r, Math.hypot(p.x - 960.0, p.y - 540.0), 1e-9)
        }
        // With the camera azimuth equal to the star's azimuth the star is "ahead": below the
        // centre when looking straight up (the top of the screen points behind you).
        val ahead = SkyProjector.project(starAz, starEl, VirtualCamera.basis(starAz, 90.0), landscape)!!
        assertEquals(960.0, ahead.x, 1e-9)
        assertEquals(540.0 + r, ahead.y, 1e-9)
    }

    @Test
    fun rollTurnsThePictureAboutItsCentre() {
        // Camera rolled +30 (turned clockwise as seen from behind): a point straight "above" the
        // optical axis appears turned counter-clockwise on screen, i.e. up and to the left.
        val vp = ViewPort(1000.0, 1000.0, 60.0)
        val level = SkyProjector.project(0.0, 10.0, VirtualCamera.basis(0.0, 0.0, 0.0), vp)!!
        val rolled = SkyProjector.project(0.0, 10.0, VirtualCamera.basis(0.0, 0.0, 30.0), vp)!!
        val r = 500.0 - level.y
        assertEquals(500.0, level.x, 1e-9)
        assertEquals(500.0 - r * Math.sin(Math.toRadians(30.0)), rolled.x, 1e-9)
        assertEquals(500.0 - r * Math.cos(Math.toRadians(30.0)), rolled.y, 1e-9)
    }

    @Test
    fun virtualCameraBasisIsOrthonormalEverywhere() {
        for (az in doubleArrayOf(-720.0, 0.0, 12.0, 90.0, 180.0, 359.9, 1000.0)) {
            for (el in doubleArrayOf(-120.0, -90.0, -89.999, -10.0, 0.0, 45.0, 89.999, 90.0, 95.0)) {
                for (roll in doubleArrayOf(0.0, 33.0, -179.0)) {
                    val b = VirtualCamera.basis(az, el, roll)
                    assertTrue("($az, $el, $roll)", b.isOrthonormal(1e-12))
                    val (_, e) = SkyDirections.toAzEl(b.forward)
                    assertEquals("elevation is clamped to -90..90", el.coerceIn(-90.0, 90.0), e, 1e-6)
                }
            }
        }
        // Level camera facing north: forward North, right East, up Up.
        val n = VirtualCamera.basis(0.0, 0.0)
        TestSupport.assertVector("forward", V3.NORTH, n.forward, 1e-15)
        TestSupport.assertVector("right", V3.EAST, n.right, 1e-15)
        TestSupport.assertVector("up", V3.UP, n.up, 1e-15)
    }

    // ---- the real chain: device pose -> basis -> projection ------------------------------------

    @Test
    fun deviceHeldUprightProjectsAnObjectAboveAndToTheRightCorrectly() {
        // Phone upright in portrait facing north (X = East, Y = Up, Z = South).
        val q = TestSupport.poseFromAxes(V3.EAST, V3.UP, TestSupport.SOUTH)
        val basis = DeviceOrientation.viewBasis(q, DisplayRotation.R0)
        val p = SkyProjector.project(10.0, 20.0, basis, portrait)!! // north-north-east, 20 up
        assertTrue("right of centre", p.x > 540.0)
        assertTrue("above centre", p.y < 960.0)

        // Same phone turned to landscape (counter-clockwise, ROTATION_90) with a landscape view:
        // the object is still up and to the right.
        val qLand = TestSupport.poseFromAxes(V3.UP, TestSupport.WEST, TestSupport.SOUTH)
        val pLand = SkyProjector.project(10.0, 20.0, DeviceOrientation.viewBasis(qLand, DisplayRotation.R90), landscape)!!
        assertTrue(pLand.x > 960.0 && pLand.y < 540.0)
        // ...and with ROTATION_270 (turned clockwise).
        val qLand270 = TestSupport.poseFromAxes(TestSupport.DOWN, V3.EAST, TestSupport.SOUTH)
        val pLand270 = SkyProjector.project(10.0, 20.0, DeviceOrientation.viewBasis(qLand270, DisplayRotation.R270), landscape)!!
        assertEquals(pLand.x, pLand270.x, 1e-9)
        assertEquals(pLand.y, pLand270.y, 1e-9)
    }

    // ---- off-axis helper -----------------------------------------------------------------------

    @Test
    fun offAxisGivesAngleAndScreenBearingEvenBehindTheCamera() {
        val basis = VirtualCamera.basis(0.0, 0.0)
        val ahead = SkyProjector.offAxis(0.0, 0.0, basis)
        assertEquals(0.0, ahead.angleDeg, 1e-12)
        val right = SkyProjector.offAxis(120.0, 0.0, basis) // behind the right shoulder
        assertEquals(120.0, right.angleDeg, 1e-12)
        assertEquals(90.0, right.screenBearingDeg, 1e-12)
        val left = SkyProjector.offAxis(250.0, 0.0, basis)
        assertEquals(110.0, left.angleDeg, 1e-12)
        assertEquals(270.0, left.screenBearingDeg, 1e-12)
        val above = SkyProjector.offAxis(0.0, 70.0, basis)
        assertEquals(70.0, above.angleDeg, 1e-12)
        assertEquals(0.0, above.screenBearingDeg, 1e-12)
        val below = SkyProjector.offAxis(0.0, -30.0, basis)
        assertEquals(180.0, below.screenBearingDeg, 1e-12)
        // The bearing agrees with where project() puts a visible point.
        val p = SkyProjector.project(20.0, 15.0, basis, landscape)!!
        val bearingFromPixels = Angles.normalizeAzimuth(Math.toDegrees(Math.atan2(p.x - 960.0, 540.0 - p.y)))
        assertEquals(bearingFromPixels, SkyProjector.offAxis(20.0, 15.0, basis).screenBearingDeg, 1e-9)
    }
}
