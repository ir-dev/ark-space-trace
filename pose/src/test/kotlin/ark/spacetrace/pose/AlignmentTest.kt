package ark.spacetrace.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlignmentTest {

    private val view = ViewPort(1080.0, 1920.0, 60.0)

    /** Device-to-world rotation of an upright portrait phone whose camera looks at (az, el), rolled by roll. */
    private fun deviceLookingAt(azDeg: Double, elDeg: Double, rollDeg: Double = 0.0): Quaternion {
        val b = VirtualCamera.basis(azDeg, elDeg, rollDeg)
        // Portrait, ROTATION_0: X = screen right, Y = screen up, Z = -forward.
        return TestSupport.poseFromAxes(b.right, b.up, -b.forward)
    }

    private fun basisOf(q: Quaternion) = DeviceOrientation.viewBasis(q, DisplayRotation.R0)

    @Test
    fun referenceAt120WhileCameraReports112GivesPlus8AndThenCentres() {
        // The person has the Moon (true az 120, el 30) dead centre, but the sensors say the view
        // centre is at az 112, el 30: the compass reads 8 degrees low.
        val sensed = deviceLookingAt(112.0, 30.0)
        val before = basisOf(sensed)
        assertEquals(112.0, DeviceOrientation.pointing(before).azimuthDeg, 1e-9)
        // Before alignment the Moon is drawn well to the right of the centre.
        val drawnBefore = SkyProjector.project(120.0, 30.0, before, view)!!
        assertTrue(drawnBefore.x - 540.0 > 100.0)

        val alignment = Alignment.fromReference(before, 120.0, 30.0)
        assertEquals(8.0, alignment.headingOffsetDeg, 1e-9)
        assertEquals(0.0, alignment.elevationOffsetDeg, 0.0)

        val after = basisOf(alignment.apply(sensed))
        val p = DeviceOrientation.pointing(after)
        assertEquals(120.0, p.azimuthDeg, 1e-9)
        assertEquals(30.0, p.elevationDeg, 1e-9)
        assertEquals(0.0, p.rollDeg, 1e-9)
        val drawnAfter = SkyProjector.project(120.0, 30.0, after, view)!!
        assertEquals(540.0, drawnAfter.x, 1e-6)
        assertEquals(960.0, drawnAfter.y, 1e-6)
        assertTrue(after.isOrthonormal(1e-9))
    }

    @Test
    fun headingOffsetAppliesToEveryLaterPoseNotJustTheOneAlignedOn() {
        val alignment = Alignment(headingOffsetDeg = 8.0)
        for ((az, el, roll) in listOf(Triple(0.0, 0.0, 0.0), Triple(355.0, 50.0, 20.0), Triple(200.0, -40.0, -100.0))) {
            val p = DeviceOrientation.pointing(basisOf(alignment.apply(deviceLookingAt(az, el, roll))))
            TestSupport.assertAzimuth("azimuth", az + 8.0, p.azimuthDeg, 1e-9)
            assertEquals(el, p.elevationDeg, 1e-9)
            assertEquals(roll, p.rollDeg, 1e-9)
        }
    }

    @Test
    fun offsetIsTheShortWayRoundAcrossNorth() {
        // Camera reports 357, reference is at 3: +6, not -354.
        assertEquals(6.0, Alignment.fromReference(VirtualCamera.basis(357.0, 20.0), 3.0, 20.0).headingOffsetDeg, 1e-9)
        assertEquals(-6.0, Alignment.fromReference(VirtualCamera.basis(3.0, 20.0), 357.0, 20.0).headingOffsetDeg, 1e-9)
        assertEquals(-170.0, Alignment.fromReference(VirtualCamera.basis(180.0, 20.0), 10.0, 20.0).headingOffsetDeg, 1e-9)
    }

    @Test
    fun headingOnlyAlignmentLeavesAnElevationMismatchAlone() {
        // Sensors say el 27 while the reference is at el 30: by default only the heading is corrected.
        val sensed = deviceLookingAt(112.0, 27.0)
        val alignment = Alignment.fromReference(basisOf(sensed), 120.0, 30.0)
        assertEquals(8.0, alignment.headingOffsetDeg, 1e-9)
        assertEquals(0.0, alignment.elevationOffsetDeg, 0.0)
        val p = DeviceOrientation.pointing(basisOf(alignment.apply(sensed)))
        assertEquals(120.0, p.azimuthDeg, 1e-9)
        assertEquals(27.0, p.elevationDeg, 1e-9)
        // The reference is then drawn straight above the centre, 3 degrees up.
        val drawn = SkyProjector.project(120.0, 30.0, basisOf(alignment.apply(sensed)), view)!!
        assertEquals(540.0, drawn.x, 1e-6)
        assertEquals(960.0 - view.focalLengthPx * Math.tan(Math.toRadians(3.0)), drawn.y, 1e-6)
    }

    @Test
    fun withElevationTheReferenceLandsOnTheCentreEvenWhenRolled() {
        val sensed = deviceLookingAt(112.0, 27.0, rollDeg = 25.0)
        val alignment = Alignment.fromReference(basisOf(sensed), 120.0, 30.0, includeElevation = true)
        assertEquals(8.0, alignment.headingOffsetDeg, 1e-9)
        assertEquals(3.0, alignment.elevationOffsetDeg, 1e-9)
        val after = basisOf(alignment.apply(sensed))
        val p = DeviceOrientation.pointing(after)
        assertEquals(120.0, p.azimuthDeg, 1e-9)
        assertEquals(30.0, p.elevationDeg, 1e-9)
        assertEquals("roll is not touched", 25.0, p.rollDeg, 1e-9)
        val drawn = SkyProjector.project(120.0, 30.0, after, view)!!
        assertEquals(540.0, drawn.x, 1e-6)
        assertEquals(960.0, drawn.y, 1e-6)
        assertTrue(after.isOrthonormal(1e-9))

        // Applied to another pose, the elevation offset raises the optical axis by 3 degrees there too.
        val elsewhere = DeviceOrientation.pointing(basisOf(alignment.apply(deviceLookingAt(300.0, -10.0, -40.0))))
        assertEquals(308.0, elsewhere.azimuthDeg, 1e-9)
        assertEquals(-7.0, elsewhere.elevationDeg, 1e-9)
        assertEquals(-40.0, elsewhere.rollDeg, 1e-9)
    }

    @Test
    fun worksForEveryDisplayRotation() {
        // Landscape phone (ROTATION_90) looking at az 112, el 30: screen right = -Y, screen up = +X.
        val b = VirtualCamera.basis(112.0, 30.0)
        val sensed = TestSupport.poseFromAxes(b.up, -b.right, -b.forward)
        val before = DeviceOrientation.viewBasis(sensed, DisplayRotation.R90)
        val alignment = Alignment.fromReference(before, 120.0, 32.0, includeElevation = true)
        val after = DeviceOrientation.viewBasis(alignment.apply(sensed), DisplayRotation.R90)
        val p = DeviceOrientation.pointing(after)
        assertEquals(120.0, p.azimuthDeg, 1e-9)
        assertEquals(32.0, p.elevationDeg, 1e-9)
        assertEquals(0.0, p.rollDeg, 1e-9)
    }

    @Test
    fun resetIsTheDefaultAlignmentAndChangesNothing() {
        val reset = Alignment()
        assertTrue(reset.isIdentity)
        assertEquals(0.0, reset.headingOffsetDeg, 0.0)
        assertEquals(0.0, reset.elevationOffsetDeg, 0.0)
        for (q in TestSupport.assortedRotations()) {
            assertEquals(q, reset.apply(q))
        }
        assertFalse(Alignment(1.0, 0.0).isIdentity)
    }

    @Test
    fun persistsAsTwoPlainDoubles() {
        val a = Alignment.fromReference(VirtualCamera.basis(112.0, 27.0), 120.0, 30.0, includeElevation = true)
        val restored = Alignment(a.headingOffsetDeg, a.elevationOffsetDeg) // e.g. read back from DataStore
        assertEquals(a, restored)
        val q = deviceLookingAt(40.0, 10.0)
        assertEquals(a.apply(q), restored.apply(q))
        // A corrupted store (NaN) degrades to "no correction" rather than poisoning the pose.
        val corrupted = Alignment(Double.NaN, Double.POSITIVE_INFINITY)
        assertEquals(q, corrupted.apply(q))
    }

    @Test
    fun refiningAnExistingAlignmentAddsTheOffsets() {
        val sensed = deviceLookingAt(112.0, 27.0)
        val first = Alignment(headingOffsetDeg = 5.0, elevationOffsetDeg = 1.0)
        // The person aligns again while the first alignment is active: the basis they see already includes it.
        val seen = basisOf(first.apply(sensed))
        val refinement = Alignment.fromReference(seen, 120.0, 30.0, includeElevation = true)
        assertEquals(3.0, refinement.headingOffsetDeg, 1e-9)
        assertEquals(2.0, refinement.elevationOffsetDeg, 1e-9)
        val total = first + refinement
        assertEquals(8.0, total.headingOffsetDeg, 1e-9)
        assertEquals(3.0, total.elevationOffsetDeg, 1e-9)
        val p = DeviceOrientation.pointing(basisOf(total.apply(sensed)))
        assertEquals(120.0, p.azimuthDeg, 1e-9)
        assertEquals(30.0, p.elevationDeg, 1e-9)
        // Heading sums wrap.
        assertEquals(-170.0, (Alignment(100.0) + Alignment(90.0)).headingOffsetDeg, 1e-12)
    }

    @Test
    fun highReferencesAreRefusedBecauseHeadingBecomesIllConditioned() {
        assertTrue(Alignment.canAlignOn(VirtualCamera.basis(112.0, 30.0), 30.0))
        assertTrue(Alignment.canAlignOn(VirtualCamera.basis(112.0, 74.0), 74.0))
        assertFalse("reference too high", Alignment.canAlignOn(VirtualCamera.basis(112.0, 30.0), 80.0))
        assertFalse("camera too high", Alignment.canAlignOn(VirtualCamera.basis(112.0, 80.0), 30.0))
        assertFalse(Alignment.canAlignOn(VirtualCamera.basis(112.0, 30.0), Double.NaN))
        // The reason, in numbers: centring error of 1 degree on the sky at elevation 75 is
        // 1 / cos(75 deg) = 3.86 degrees of azimuth.
        val exact = Alignment.fromReference(VirtualCamera.basis(100.0, 75.0), 100.0, 75.0).headingOffsetDeg
        val oneDegreeOffOnSky = SkyDirections.toAzEl(
            VirtualCamera.basis(100.0, 75.0).forward * Math.cos(Math.toRadians(1.0)) +
                VirtualCamera.basis(100.0, 75.0).right * Math.sin(Math.toRadians(1.0)),
        )
        val sloppy = Alignment.fromReference(VirtualCamera.basis(oneDegreeOffOnSky.first, oneDegreeOffOnSky.second), 100.0, 75.0).headingOffsetDeg
        assertEquals(0.0, exact, 1e-9)
        assertEquals(1.0 / Math.cos(Math.toRadians(75.0)), Math.abs(sloppy), 0.05)
    }

    @Test
    fun elevationOffsetIsSkippedWhenLookingStraightUp() {
        val up = TestSupport.poseFromAxes(TestSupport.WEST, V3.NORTH, TestSupport.DOWN) // camera at the zenith
        val out = Alignment(0.0, 5.0).apply(up)
        assertTrue(out.isFinite)
        assertEquals(0.0, out.angleTo(up), 1e-12)
    }
}
