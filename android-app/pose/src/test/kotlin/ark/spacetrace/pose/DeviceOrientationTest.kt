package ark.spacetrace.pose

import ark.spacetrace.pose.TestSupport.DOWN
import ark.spacetrace.pose.TestSupport.SOUTH
import ark.spacetrace.pose.TestSupport.WEST
import ark.spacetrace.pose.TestSupport.assertAzimuth
import ark.spacetrace.pose.TestSupport.assertVector
import ark.spacetrace.pose.TestSupport.poseFromAxes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * Known physical poses. Each pose is written down as "where do the device's X, Y and Z axes point
 * in the world" (East, North, Up), which is the definition of Android's rotation matrix; the
 * helper turns that into the float values the rotation-vector sensor would deliver, and the
 * production chain takes it from there. Nothing in a pose is derived from the code under test.
 *
 * Device frame reminder (natural orientation): X = right edge, Y = top edge, Z = out of the screen
 * towards the viewer. Back camera looks along -Z.
 */
class DeviceOrientationTest {

    private val east = V3.EAST
    private val north = V3.NORTH
    private val up = V3.UP

    /** Pose -> sensor values -> production quaternion (device to magnetic-north world). */
    private fun sensed(xWorld: V3, yWorld: V3, zWorld: V3): Quaternion {
        val values = TestSupport.toRotationVector(poseFromAxes(xWorld, yWorld, zWorld))
        return Quaternion.fromRotationVector(values)!!
    }

    private val tol = 1e-6 // sensor values are float32

    // ---- flat on a table -----------------------------------------------------------------------

    @Test
    fun flatOnTableFaceUpTopEdgeNorthLooksAtNadir() {
        // Screen up: Z = Up. Top edge to magnetic north: Y = North. Then X = East. This is the pose
        // Android calls identity ("R is the identity matrix when ... the device's X axis points
        // toward East, the Y axis points to the North Pole and the device is facing the sky").
        val q = sensed(east, north, up)
        assertEquals(0.0, q.angleTo(Quaternion.IDENTITY), tol)

        val basis = DeviceOrientation.viewBasis(q, DisplayRotation.R0)
        assertVector("back camera looks straight down", DOWN, basis.forward, tol)
        assertVector("screen right is East", east, basis.right, tol)
        assertVector("screen up is North", north, basis.up, tol)

        val p = DeviceOrientation.pointing(basis)
        assertEquals(-90.0, p.elevationDeg, 1e-3)
        assertFalse("no azimuth at the nadir", p.azimuthReliable)
        // The fallback heading is where the top edge points.
        assertAzimuth("facing", 0.0, p.azimuthDeg, 1e-3)
    }

    @Test
    fun flatOnTableFaceUpTopEdgeEastStillLooksAtNadir() {
        // Top edge East: Y = East; right edge then points South; Z = Up.
        val basis = DeviceOrientation.viewBasis(sensed(SOUTH, east, up), DisplayRotation.R0)
        assertVector("forward", DOWN, basis.forward, tol)
        val p = DeviceOrientation.pointing(basis)
        assertEquals(-90.0, p.elevationDeg, 1e-3)
        assertFalse(p.azimuthReliable)
        assertAzimuth("facing follows the top edge", 90.0, p.azimuthDeg, 1e-3)
    }

    @Test
    fun flatOnTableHeadingMatchesAndroidGetOrientationAzimuth() {
        // Cross-check of the world-frame convention against Android's own getOrientation: lying
        // flat with the top edge towards azimuth 30, Android's azimuth must read +30 degrees
        // ("angle between the device's y axis and the magnetic north pole ... when facing east,
        // this angle is pi/2").
        val topEdge = SkyDirections.toWorld(30.0, 0.0)
        val rightEdge = SkyDirections.toWorld(120.0, 0.0)
        val values = TestSupport.toRotationVector(poseFromAxes(rightEdge, topEdge, up))
        val androidAzimuth = AndroidReference.getOrientation(AndroidReference.getRotationMatrixFromVector(values))[0]
        assertEquals(30.0, Math.toDegrees(androidAzimuth.toDouble()), 1e-4)

        val ours = Quaternion.fromRotationVector(values)!!
        val (az, el) = SkyDirections.toAzEl(ours.rotate(V3.Y))
        assertEquals(30.0, az, 1e-4)
        assertEquals(0.0, el, 1e-4)
    }

    // ---- upright, portrait ---------------------------------------------------------------------

    @Test
    fun uprightPortraitUserFacingNorth() {
        // Held up in front of the face: top edge Up (Y = Up); the screen faces the user, who faces
        // north, so the screen normal points back at them: Z = South; right edge East (X = East).
        val q = sensed(east, up, SOUTH)
        val basis = DeviceOrientation.viewBasis(q, DisplayRotation.R0)
        assertVector("camera looks North", north, basis.forward, tol)
        assertVector("screen up is Up", up, basis.up, tol)
        assertVector("screen right is East", east, basis.right, tol)
        assertTrue(basis.isOrthonormal(1e-6))

        val p = DeviceOrientation.pointing(basis)
        assertAzimuth("azimuth", 0.0, p.azimuthDeg, 1e-4)
        assertEquals(0.0, p.elevationDeg, 1e-4)
        assertEquals(0.0, p.rollDeg, 1e-4)
        assertTrue(p.azimuthReliable)
    }

    @Test
    fun uprightPortraitUserFacingEast() {
        // Facing east: screen normal points West (Z = West), right edge South (X = South), Y = Up.
        val basis = DeviceOrientation.viewBasis(sensed(SOUTH, up, WEST), DisplayRotation.R0)
        assertVector("camera looks East", east, basis.forward, tol)
        assertVector("screen up is Up", up, basis.up, tol)
        assertVector("screen right is South", SOUTH, basis.right, tol)
        val p = DeviceOrientation.pointing(basis)
        assertEquals(90.0, p.azimuthDeg, 1e-4)
        assertEquals(0.0, p.elevationDeg, 1e-4)
        assertEquals(0.0, p.rollDeg, 1e-4)
    }

    @Test
    fun uprightPortraitFacingSouthAndWest() {
        val south = DeviceOrientation.pointing(DeviceOrientation.viewBasis(sensed(WEST, up, north), DisplayRotation.R0))
        assertEquals(180.0, south.azimuthDeg, 1e-4)
        val west = DeviceOrientation.pointing(DeviceOrientation.viewBasis(sensed(north, up, east), DisplayRotation.R0))
        assertEquals(270.0, west.azimuthDeg, 1e-4)
        assertEquals(0.0, west.elevationDeg, 1e-4)
    }

    @Test
    fun tiltedBack45DegreesFacingNorth() {
        // Camera raised 45 degrees towards the sky while facing north:
        // optical axis = (0, cos45, sin45), so Z = -axis; the top edge leans back over the user:
        // Y = (0, -sin45, cos45); X stays East.
        val h = sqrt(0.5)
        val basis = DeviceOrientation.viewBasis(sensed(east, V3(0.0, -h, h), V3(0.0, -h, -h)), DisplayRotation.R0)
        assertVector("optical axis", V3(0.0, h, h), basis.forward, tol)
        val p = DeviceOrientation.pointing(basis)
        assertEquals(45.0, p.elevationDeg, 1e-4)
        assertAzimuth("azimuth", 0.0, p.azimuthDeg, 1e-4)
        assertEquals(0.0, p.rollDeg, 1e-4)
        assertTrue(p.azimuthReliable)
    }

    @Test
    fun tiltedForward30DegreesFacingEastLooksBelowTheHorizon() {
        val c = Math.cos(Math.toRadians(30.0))
        val s = Math.sin(Math.toRadians(30.0))
        // Optical axis (East, 30 degrees down) = (c, 0, -s); top edge leans forward: Y = (s, 0, c); X = South.
        val basis = DeviceOrientation.viewBasis(sensed(SOUTH, V3(s, 0.0, c), V3(-c, 0.0, s)), DisplayRotation.R0)
        val p = DeviceOrientation.pointing(basis)
        assertEquals(-30.0, p.elevationDeg, 1e-4)
        assertEquals(90.0, p.azimuthDeg, 1e-4)
        assertEquals(0.0, p.rollDeg, 1e-4)
    }

    // ---- display rotations ---------------------------------------------------------------------

    @Test
    fun landscapeRotation90() {
        // Android: "if the device is rotated 90 degrees counter-clockwise ... the returned value
        // here will be Surface.ROTATION_90". Turned counter-clockwise (as the user sees it) while
        // facing north: the natural top edge now points to the user's left = West (Y = West), the
        // natural right edge points Up (X = Up), the screen still faces the user (Z = South).
        val q = sensed(up, WEST, SOUTH)
        val basis = DeviceOrientation.viewBasis(q, DisplayRotation.R90)
        assertVector("camera still looks North", north, basis.forward, tol)
        assertVector("screen right is East", east, basis.right, tol)
        assertVector("screen up is Up", up, basis.up, tol)
        val p = DeviceOrientation.pointing(basis)
        assertAzimuth("pointing unchanged", 0.0, p.azimuthDeg, 1e-4)
        assertEquals(0.0, p.elevationDeg, 1e-4)
        assertEquals(0.0, p.rollDeg, 1e-4)

        // Ignoring the display rotation gets the pointing right but the screen axes wrong by a
        // quarter turn: roll reads -90 (device turned counter-clockwise). This is the bug the
        // rotation parameter exists to prevent.
        val wrong = DeviceOrientation.viewBasis(q, DisplayRotation.R0)
        assertVector("optical axis does not depend on display rotation", basis.forward, wrong.forward, 0.0)
        assertVector("natural top edge points West", WEST, wrong.up, tol)
        assertEquals(-90.0, DeviceOrientation.pointing(wrong).rollDeg, 1e-4)
    }

    @Test
    fun landscapeRotation270() {
        // Turned clockwise: natural top edge points to the user's right = East (Y = East), natural
        // right edge points Down (X = Down), screen faces the user (Z = South).
        val q = sensed(DOWN, east, SOUTH)
        val basis = DeviceOrientation.viewBasis(q, DisplayRotation.R270)
        assertVector("camera still looks North", north, basis.forward, tol)
        assertVector("screen right is East", east, basis.right, tol)
        assertVector("screen up is Up", up, basis.up, tol)
        val p = DeviceOrientation.pointing(basis)
        assertAzimuth("pointing unchanged", 0.0, p.azimuthDeg, 1e-4)
        assertEquals(0.0, p.elevationDeg, 1e-4)
        assertEquals(0.0, p.rollDeg, 1e-4)
        // Without the rotation the roll would read +90 (device turned clockwise).
        assertEquals(90.0, DeviceOrientation.pointing(DeviceOrientation.viewBasis(q, DisplayRotation.R0)).rollDeg, 1e-4)
    }

    @Test
    fun upsideDownRotation180() {
        // Upside down, still facing north: Y = Down, X = West, Z = South.
        val q = sensed(WEST, DOWN, SOUTH)
        val basis = DeviceOrientation.viewBasis(q, DisplayRotation.R180)
        assertVector("camera still looks North", north, basis.forward, tol)
        assertVector("screen right is East", east, basis.right, tol)
        assertVector("screen up is Up", up, basis.up, tol)
        val p = DeviceOrientation.pointing(basis)
        assertAzimuth("pointing unchanged", 0.0, p.azimuthDeg, 1e-4)
        assertEquals(0.0, p.rollDeg, 1e-4)
        assertEquals(180.0, Math.abs(DeviceOrientation.pointing(DeviceOrientation.viewBasis(q, DisplayRotation.R0)).rollDeg), 1e-4)
    }

    @Test
    fun landscapeTiltedUpKeepsPointingAndLevelScreen() {
        // Landscape (R90), facing east, camera raised 60 degrees.
        val c = Math.cos(Math.toRadians(60.0))
        val s = Math.sin(Math.toRadians(60.0))
        val axis = V3(c, 0.0, s) // East, 60 up
        val screenUp = V3(-s, 0.0, c) // perpendicular to the axis, in the vertical plane
        val screenRight = SOUTH // facing east, right hand is south
        // R90: screen right = -Y, screen up = +X  =>  Y = -screenRight = North, X = screenUp, Z = -axis.
        val q = sensed(screenUp, north, -axis)
        val basis = DeviceOrientation.viewBasis(q, DisplayRotation.R90)
        assertVector("right", screenRight, basis.right, tol)
        assertVector("up", screenUp, basis.up, tol)
        val p = DeviceOrientation.pointing(basis)
        assertEquals(90.0, p.azimuthDeg, 1e-4)
        assertEquals(60.0, p.elevationDeg, 1e-4)
        assertEquals(0.0, p.rollDeg, 1e-4)
    }

    @Test
    fun viewBasisMatchesAndroidRemapCoordinateSystemForEveryDisplayRotation() {
        // The documented Android recipe: remapCoordinateSystem(R, X, Y) with the axis pair for the
        // display rotation gives a matrix whose columns are the screen's right, up and out-of-screen
        // directions in world coordinates. (The R90 pair is the one in the SensorManager javadoc.)
        val remapArgs = mapOf(
            DisplayRotation.R0 to Pair(AndroidReference.AXIS_X, AndroidReference.AXIS_Y),
            DisplayRotation.R90 to Pair(AndroidReference.AXIS_Y, AndroidReference.AXIS_MINUS_X),
            DisplayRotation.R180 to Pair(AndroidReference.AXIS_MINUS_X, AndroidReference.AXIS_MINUS_Y),
            DisplayRotation.R270 to Pair(AndroidReference.AXIS_MINUS_Y, AndroidReference.AXIS_X),
        )
        var compared = 0
        for (pose in TestSupport.assortedRotations()) {
            val values = TestSupport.toRotationVector(pose)
            val androidR = AndroidReference.getRotationMatrixFromVector(values)
            val ours = Quaternion.fromRotationVector(values)!!
            for (rotation in DisplayRotation.values()) {
                val (xArg, yArg) = remapArgs.getValue(rotation)
                val remapped = AndroidReference.remapCoordinateSystem(androidR, xArg, yArg)!!
                val basis = DeviceOrientation.viewBasis(ours, rotation)
                assertVector("$rotation right", AndroidReference.column(remapped, 0), basis.right, 2e-6)
                assertVector("$rotation up", AndroidReference.column(remapped, 1), basis.up, 2e-6)
                assertVector("$rotation forward = -Z", -AndroidReference.column(remapped, 2), basis.forward, 2e-6)
                assertTrue(basis.isOrthonormal(1e-9))
                compared++
            }
        }
        assertEquals(160, compared)
    }

    @Test
    fun screenAxesAreAQuarterTurnApartAndRightHanded() {
        for (rotation in DisplayRotation.values()) {
            val r = DeviceOrientation.screenRightInDevice(rotation)
            val u = DeviceOrientation.screenUpInDevice(rotation)
            // right x up = out of the screen (+Z) for every rotation: the screen is never mirrored.
            assertVector("$rotation", V3.Z, r cross u, 0.0)
        }
        // Each step of 90 degrees turns the drawn graphics clockwise, i.e. the screen axes
        // counter-clockwise in the device frame... expressed without words: up(R90) = right(R0).
        assertEquals(DeviceOrientation.screenRightInDevice(DisplayRotation.R0), DeviceOrientation.screenUpInDevice(DisplayRotation.R90))
        assertEquals(DeviceOrientation.screenRightInDevice(DisplayRotation.R90), DeviceOrientation.screenUpInDevice(DisplayRotation.R180))
        assertEquals(DeviceOrientation.screenRightInDevice(DisplayRotation.R180), DeviceOrientation.screenUpInDevice(DisplayRotation.R270))
        assertEquals(DeviceOrientation.screenRightInDevice(DisplayRotation.R270), DeviceOrientation.screenUpInDevice(DisplayRotation.R0))
    }

    @Test
    fun displayRotationFromSurfaceConstants() {
        assertEquals(DisplayRotation.R0, DisplayRotation.fromSurfaceRotation(0))
        assertEquals(DisplayRotation.R90, DisplayRotation.fromSurfaceRotation(1))
        assertEquals(DisplayRotation.R180, DisplayRotation.fromSurfaceRotation(2))
        assertEquals(DisplayRotation.R270, DisplayRotation.fromSurfaceRotation(3))
        assertNull(DisplayRotation.fromSurfaceRotation(4))
        assertNull(DisplayRotation.fromSurfaceRotation(90))
        assertEquals(listOf(0, 90, 180, 270), DisplayRotation.values().map { it.degrees })
    }

    @Test
    fun landscapeNaturalTabletNeedsNoSpecialCase() {
        // A tablet whose natural orientation is landscape, held that way facing north: by the
        // definition of the sensor frame its X is the (long) right edge = East, Y the top edge =
        // Up, Z towards the user = South, and Display.getRotation() is ROTATION_0. That is
        // numerically the same input as the upright phone, so the same output follows.
        val tablet = DeviceOrientation.viewBasis(sensed(east, up, SOUTH), DisplayRotation.R0)
        assertVector("forward", north, tablet.forward, tol)
        assertVector("up", up, tablet.up, tol)
        // Turned to portrait by rotating it clockwise: ROTATION_270 on any device, phone or tablet.
        val portrait = DeviceOrientation.viewBasis(sensed(DOWN, east, SOUTH), DisplayRotation.R270)
        assertVector("up", up, portrait.up, tol)
        assertVector("right", east, portrait.right, tol)
    }

    // ---- declination ---------------------------------------------------------------------------

    @Test
    fun eastDeclinationAddsToMagneticHeading() {
        // Sign convention. Declination D is the angle from TRUE north, clockwise (eastward), to
        // MAGNETIC north; "east positive". With D = +10 the compass needle points 10 degrees east
        // of true north. A phone held so that the sensor reports magnetic azimuth 0 is looking
        // along the needle, i.e. at true azimuth +10. Hence true = magnetic + D.
        val facingMagneticNorth = sensed(east, up, SOUTH)
        val magnetic = DeviceOrientation.pointing(DeviceOrientation.viewBasis(facingMagneticNorth, DisplayRotation.R0))
        assertAzimuth("magnetic heading", 0.0, magnetic.azimuthDeg, 1e-4)

        val trueNorth = DeviceOrientation.toTrueNorth(facingMagneticNorth, 10.0)
        val p = DeviceOrientation.pointing(DeviceOrientation.viewBasis(trueNorth, DisplayRotation.R0))
        assertEquals(10.0, p.azimuthDeg, 1e-4)
        assertEquals(0.0, p.elevationDeg, 1e-4)
        assertEquals(0.0, p.rollDeg, 1e-4)

        // The magnetic-north axis itself (world Y of the sensor frame) lands at true azimuth D.
        val q = DeviceOrientation.toTrueNorth(Quaternion.IDENTITY, 10.0)
        val (az, el) = SkyDirections.toAzEl(q.rotate(V3.Y))
        assertEquals(10.0, az, 1e-12)
        assertEquals(0.0, el, 1e-12)
    }

    @Test
    fun westDeclinationSubtractsAndElevationRollAreUntouched() {
        val h = sqrt(0.5)
        val tilted = sensed(east, V3(0.0, -h, h), V3(0.0, -h, -h)) // magnetic north, 45 up
        val p = DeviceOrientation.pointing(DeviceOrientation.viewBasis(DeviceOrientation.toTrueNorth(tilted, -5.0), DisplayRotation.R0))
        assertEquals(355.0, p.azimuthDeg, 1e-4)
        assertEquals(45.0, p.elevationDeg, 1e-4)
        assertEquals(0.0, p.rollDeg, 1e-4)

        // For any pose and any display rotation: azimuth shifts by exactly D, nothing else moves.
        for (pose in TestSupport.assortedRotations()) {
            val before = DeviceOrientation.pointing(DeviceOrientation.viewBasis(pose, DisplayRotation.R90))
            val after = DeviceOrientation.pointing(DeviceOrientation.viewBasis(DeviceOrientation.toTrueNorth(pose, 23.5), DisplayRotation.R90))
            assertAzimuth("azimuth + D", before.azimuthDeg + 23.5, after.azimuthDeg, 1e-9)
            assertEquals(before.elevationDeg, after.elevationDeg, 1e-9)
            assertEquals(before.rollDeg, after.rollDeg, 1e-9)
        }
        assertEquals(0.0, DeviceOrientation.toTrueNorth(tilted, 0.0).angleTo(tilted), 1e-15)
    }

    // ---- pointing ------------------------------------------------------------------------------

    @Test
    fun rollIsPositiveWhenTheDeviceIsTurnedClockwise() {
        // Facing north, device turned 20 degrees clockwise as the user sees it: the top edge leans
        // towards the user's right (East).
        val c = Math.cos(Math.toRadians(20.0))
        val s = Math.sin(Math.toRadians(20.0))
        val top = V3(s, 0.0, c)
        val right = V3(c, 0.0, -s)
        val p = DeviceOrientation.pointing(DeviceOrientation.viewBasis(sensed(right, top, SOUTH), DisplayRotation.R0))
        assertEquals(20.0, p.rollDeg, 1e-4)
        assertAzimuth("azimuth", 0.0, p.azimuthDeg, 1e-4)
        assertEquals(0.0, p.elevationDeg, 1e-4)
    }

    @Test
    fun pointingInvertsVirtualCameraAwayFromThePoles() {
        for (az in doubleArrayOf(0.0, 0.001, 37.0, 90.0, 179.999, 180.0, 270.0, 359.999)) {
            for (el in doubleArrayOf(-88.9, -45.0, 0.0, 12.5, 60.0, 88.9)) {
                for (roll in doubleArrayOf(-170.0, -30.0, 0.0, 45.0, 179.0)) {
                    val p = DeviceOrientation.pointing(VirtualCamera.basis(az, el, roll))
                    assertAzimuth("az for ($az, $el, $roll)", az, p.azimuthDeg, 1e-9)
                    assertEquals(el, p.elevationDeg, 1e-9)
                    assertEquals(roll, p.rollDeg, 1e-9)
                    assertTrue(p.azimuthReliable)
                    assertTrue(p.azimuthDeg >= 0.0 && p.azimuthDeg < 360.0)
                }
            }
        }
    }

    @Test
    fun azimuthIsFlaggedUnreliableWithinOneDegreeOfZenithAndNadir() {
        assertTrue(DeviceOrientation.pointing(VirtualCamera.basis(40.0, 88.9)).azimuthReliable)
        assertFalse(DeviceOrientation.pointing(VirtualCamera.basis(40.0, 89.1)).azimuthReliable)
        assertFalse(DeviceOrientation.pointing(VirtualCamera.basis(40.0, -89.1)).azimuthReliable)
        assertTrue(DeviceOrientation.pointing(VirtualCamera.basis(40.0, -88.9)).azimuthReliable)

        // Exactly at the zenith: numbers stay finite and follow the "tilted straight up" limit.
        val zenith = DeviceOrientation.pointing(VirtualCamera.basis(40.0, 90.0))
        assertEquals(90.0, zenith.elevationDeg, 1e-12)
        assertFalse(zenith.azimuthReliable)
        assertEquals(40.0, zenith.azimuthDeg, 1e-9)
        assertEquals(0.0, zenith.rollDeg, 0.0)
        val nadir = DeviceOrientation.pointing(VirtualCamera.basis(40.0, -90.0))
        assertEquals(-90.0, nadir.elevationDeg, 1e-12)
        assertEquals(40.0, nadir.azimuthDeg, 1e-9)

        // Why the flag exists: two views 0.014 degrees apart on the sky, either side of the zenith,
        // report azimuths 90 degrees apart.
        val a = DeviceOrientation.pointing(VirtualCamera.basis(0.0, 89.99))
        val b = DeviceOrientation.pointing(VirtualCamera.basis(90.0, 89.99))
        assertEquals(90.0, Math.abs(Angles.wrap180(a.azimuthDeg - b.azimuthDeg)), 1e-6)
        assertTrue(Angles.separationDeg(a.azimuthDeg, a.elevationDeg, b.azimuthDeg, b.elevationDeg) < 0.015)
        assertFalse(a.azimuthReliable || b.azimuthReliable)
    }

    @Test
    fun facingUpPhoneHeldOverheadLooksAtZenith() {
        // Lying on your back holding the phone above your face, top edge towards North:
        // screen faces down (Z = Down), Y = North, so X = West (X = Y x Z = North x Down = West).
        val basis = DeviceOrientation.viewBasis(sensed(WEST, north, DOWN), DisplayRotation.R0)
        assertVector("camera looks at the zenith", up, basis.forward, tol)
        val p = DeviceOrientation.pointing(basis)
        assertEquals(90.0, p.elevationDeg, 1e-3)
        assertFalse(p.azimuthReliable)
    }
}
