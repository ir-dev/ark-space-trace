package ark.spacetrace.pose

import ark.spacetrace.pose.TestSupport.assertVector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class QuaternionTest {

    // ---- basic algebra -------------------------------------------------------------------------

    @Test
    fun axisAngleIsRightHanded() {
        // Thumb along Up, fingers curl East -> North (counter-clockwise seen from above).
        val quarterTurnAboutUp = Quaternion.fromAxisAngle(V3.UP, PI / 2)
        assertVector("East turns to North", V3.NORTH, quarterTurnAboutUp.rotate(V3.EAST), 1e-15)
        assertVector("North turns to West", TestSupport.WEST, quarterTurnAboutUp.rotate(V3.NORTH), 1e-15)
        assertVector("the axis stays put", V3.UP, quarterTurnAboutUp.rotate(V3.UP), 1e-15)
        // Axis length does not matter.
        val same = Quaternion.fromAxisAngle(V3(0.0, 0.0, 17.0), PI / 2)
        assertEquals(0.0, quarterTurnAboutUp.angleTo(same), 1e-15)
    }

    @Test
    fun productAppliesRightFactorFirst() {
        val a = Quaternion.fromAxisAngle(V3(1.0, 2.0, -0.5), 0.9)
        val b = Quaternion.fromAxisAngle(V3(-0.3, 0.4, 1.0), -2.1)
        val v = V3(0.3, -1.2, 2.5)
        assertVector("(a*b).rotate(v) == a.rotate(b.rotate(v))", a.rotate(b.rotate(v)), (a * b).rotate(v), 1e-14)
        // ...and the other order really is different, so the test above can fail.
        assertTrue(((b * a).rotate(v) - (a * b).rotate(v)).norm() > 0.1)
    }

    @Test
    fun conjugateUndoesTheRotationAndRotationKeepsLength() {
        val v = V3(0.3, -1.2, 2.5)
        for (q in TestSupport.assortedRotations()) {
            assertVector("q* undoes q", v, q.conjugate().rotate(q.rotate(v)), 1e-13)
            assertEquals(v.norm(), q.rotate(v).norm(), 1e-13)
            val unit = q * q.conjugate()
            assertEquals(1.0, unit.w, 1e-14)
            assertEquals(0.0, sqrt(unit.x * unit.x + unit.y * unit.y + unit.z * unit.z), 1e-14)
        }
    }

    @Test
    fun rotateAgreesWithTheRotationMatrix() {
        val v = V3(0.3, -1.2, 2.5)
        for (q in TestSupport.assortedRotations()) {
            val m = q.toRotationMatrix()
            val byMatrix = V3(
                m[0] * v.x + m[1] * v.y + m[2] * v.z,
                m[3] * v.x + m[4] * v.y + m[5] * v.z,
                m[6] * v.x + m[7] * v.y + m[8] * v.z,
            )
            assertVector("R v == q v q*", byMatrix, q.rotate(v), 1e-13)
        }
    }

    @Test
    fun normalizedScalesToUnitLength() {
        val q = Quaternion(2.0, -4.0, 4.0, 8.0).normalized() // norm 10
        assertEquals(Quaternion(0.2, -0.4, 0.4, 0.8), q)
        assertEquals(1.0, q.norm(), 1e-15)
    }

    // ---- fromRotationVector --------------------------------------------------------------------

    @Test
    fun rotationVectorIdentity() {
        assertEquals(Quaternion.IDENTITY, Quaternion.fromRotationVector(floatArrayOf(0f, 0f, 0f, 1f)))
        // Five values (with the heading-accuracy slot) and three values (w rebuilt) are identity too.
        assertEquals(Quaternion.IDENTITY, Quaternion.fromRotationVector(floatArrayOf(0f, 0f, 0f, 1f, 0.2f)))
        assertEquals(Quaternion.IDENTITY, Quaternion.fromRotationVector(floatArrayOf(0f, 0f, 0f)))
    }

    @Test
    fun rotationVectorWithThreeComponentsRebuildsW() {
        // 60 degrees about the device X axis: values = axis * sin(30 deg) = (0.5, 0, 0), w = cos(30 deg).
        val q = Quaternion.fromRotationVector(floatArrayOf(0.5f, 0f, 0f))!!
        assertEquals(sqrt(0.75), q.w, 1e-7)
        assertEquals(0.5, q.x, 1e-7)
        assertEquals(0.0, q.y, 0.0)
        assertEquals(0.0, q.z, 0.0)
        assertEquals(1.0, q.norm(), 1e-15)

        // The rebuilt w matches the four-component form of the same rotation for assorted poses.
        // Rebuilding w = sqrt(1 - |v|^2) from float32 values amplifies their rounding by 1/(2w):
        // that loss is in the three-value wire format itself (rotations close to 180 degrees),
        // so the tolerance is float rounding (1.2e-7 relative) scaled by 1/w.
        var smallestW = 1.0
        for (r in TestSupport.assortedRotations()) {
            val four = Quaternion.fromRotationVector(TestSupport.toRotationVector(r, 4))!!
            val three = Quaternion.fromRotationVector(TestSupport.toRotationVector(r, 3))!!
            assertEquals(0.0, four.angleTo(r), 2e-7)
            assertEquals(0.0, four.angleTo(three), threeValueTolerance(three.w))
            smallestW = minOf(smallestW, three.w)
        }
        assertTrue("the sample includes a near-180-degree rotation (w = $smallestW)", smallestW < 0.05)
    }

    @Test
    fun rotationVectorThreeComponentsSlightlyOverUnitLengthClampsW() {
        // Float rounding can push |v| a hair over 1 for a 180 degree turn: w must clamp to 0, not NaN.
        val q = Quaternion.fromRotationVector(floatArrayOf(0.6000001f, 0.8000001f, 0f))!!
        assertEquals(0.0, q.w, 0.0)
        assertEquals(1.0, q.norm(), 1e-15)
        assertTrue(q.isFinite)
    }

    @Test
    fun rotationVectorRejectsUnusableInput() {
        assertNull("NaN", Quaternion.fromRotationVector(floatArrayOf(Float.NaN, 0f, 0f, 1f)))
        assertNull("NaN in w", Quaternion.fromRotationVector(floatArrayOf(0f, 0f, 0f, Float.NaN)))
        assertNull("infinity", Quaternion.fromRotationVector(floatArrayOf(0f, Float.POSITIVE_INFINITY, 0f, 1f)))
        assertNull("-infinity, three values", Quaternion.fromRotationVector(floatArrayOf(0f, 0f, Float.NEGATIVE_INFINITY)))
        assertNull("too few values", Quaternion.fromRotationVector(floatArrayOf(0f, 0f)))
        assertNull("empty", Quaternion.fromRotationVector(floatArrayOf()))
        assertNull("all zero is not a rotation", Quaternion.fromRotationVector(floatArrayOf(0f, 0f, 0f, 0f)))
        assertNull("not unit length (norm 2)", Quaternion.fromRotationVector(floatArrayOf(1f, 1f, 1f, 1f)))
        assertNull("three values longer than 1", Quaternion.fromRotationVector(floatArrayOf(0.9f, 0.9f, 0.9f)))
        // A non-finite heading-accuracy slot does not spoil an otherwise good reading.
        assertNotNull(Quaternion.fromRotationVector(floatArrayOf(0f, 0f, 0f, 1f, Float.NaN)))
    }

    @Test
    fun rotationVectorSlightlyOffUnitLengthIsNormalised() {
        val q = Quaternion.fromRotationVector(floatArrayOf(0f, 0f, 0.71f, 0.71f))!! // norm 1.004
        assertEquals(1.0, q.norm(), 1e-15)
        assertEquals(sqrt(0.5), q.w, 1e-7)
        assertEquals(sqrt(0.5), q.z, 1e-7)
    }

    @Test
    fun rotationVectorMatchesAndroidRotationMatrixFormula() {
        // For every assorted pose, in the 4- and 3-value forms: the matrix AOSP's
        // getRotationMatrixFromVector builds from the sensor values must equal ours, entry by entry,
        // and must map device vectors to the same world vectors.
        val probe = V3(0.2, -0.7, 0.4)
        var compared = 0
        for (r in TestSupport.assortedRotations()) {
            for (components in intArrayOf(3, 4, 5)) {
                val values = TestSupport.toRotationVector(r, components)
                val android = AndroidReference.getRotationMatrixFromVector(values)
                val ours = Quaternion.fromRotationVector(values)!!
                val m = ours.toRotationMatrix()
                // Four or five values: both sides use the same numbers, so only float-vs-double
                // rounding separates them. Three values: AOSP rebuilds w in float32, we in double;
                // see threeValueTolerance.
                val tolerance = if (components == 3) threeValueTolerance(ours.w) else 1e-6
                for (i in 0 until 9) {
                    assertEquals("R[$i], $components values", android[i].toDouble(), m[i], tolerance)
                }
                val byAndroid = V3(
                    android[0] * probe.x + android[1] * probe.y + android[2] * probe.z,
                    android[3] * probe.x + android[4] * probe.y + android[5] * probe.z,
                    android[6] * probe.x + android[7] * probe.y + android[8] * probe.z,
                )
                assertVector("device vector -> world vector", byAndroid, ours.rotate(probe), 2 * tolerance)
                compared++
            }
        }
        assertEquals(120, compared)
    }

    /** Allowed angle/matrix error of the three-value form: float32 rounding amplified by 1/w when w is rebuilt. */
    private fun threeValueTolerance(w: Double): Double = 1e-6 + 3e-7 / maxOf(w, 1e-3)

    @Test
    fun rotationVectorSignOfQDoesNotMatter() {
        val a = Quaternion.fromRotationVector(floatArrayOf(0.1f, -0.5f, 0.3f, 0.8062258f))!!
        val b = Quaternion.fromRotationVector(floatArrayOf(-0.1f, 0.5f, -0.3f, -0.8062258f))!!
        val v = V3(0.2, -0.7, 0.4)
        assertVector("q and -q rotate alike", a.rotate(v), b.rotate(v), 1e-12)
        assertEquals(0.0, a.angleTo(b), 1e-12)
    }

    @Test
    fun headingAccuracyIsReadFromTheFifthValue() {
        assertNull(Quaternion.headingAccuracyDeg(floatArrayOf(0f, 0f, 0f, 1f)))
        assertNull("-1 means unavailable", Quaternion.headingAccuracyDeg(floatArrayOf(0f, 0f, 0f, 1f, -1f)))
        assertNull(Quaternion.headingAccuracyDeg(floatArrayOf(0f, 0f, 0f, 1f, Float.NaN)))
        assertEquals(10.0, Quaternion.headingAccuracyDeg(floatArrayOf(0f, 0f, 0f, 1f, (PI / 18).toFloat()))!!, 1e-5)
    }

    // ---- slerp ---------------------------------------------------------------------------------

    @Test
    fun slerpEndpointsAndConstantAngularSpeed() {
        val axis = V3(0.3, -0.4, 0.5)
        val a = Quaternion.fromAxisAngle(V3(1.0, 1.0, 0.0), 0.7)
        val b = Quaternion.fromAxisAngle(axis, 1.2) * a // 1.2 rad away from a
        assertEquals(0.0, a.slerp(b, 0.0).angleTo(a), 1e-12)
        assertEquals(0.0, a.slerp(b, 1.0).angleTo(b), 1e-12)
        for (t in doubleArrayOf(0.1, 0.25, 0.5, 0.9)) {
            val m = a.slerp(b, t)
            assertEquals("unit length", 1.0, m.norm(), 1e-14)
            assertEquals("angle from start at t=$t", 1.2 * t, a.angleTo(m), 1e-12)
            assertEquals("angle to end at t=$t", 1.2 * (1 - t), m.angleTo(b), 1e-12)
            // It moves about the same axis: equals the direct construction.
            assertEquals(0.0, m.angleTo(Quaternion.fromAxisAngle(axis, 1.2 * t) * a), 1e-12)
        }
    }

    @Test
    fun slerpTakesTheShortWayWhenSignsDiffer() {
        val a = Quaternion.fromAxisAngle(V3.UP, 10 * Angles.DEG_TO_RAD)
        val b = Quaternion.fromAxisAngle(V3.UP, 30 * Angles.DEG_TO_RAD)
        val minusB = Quaternion(-b.w, -b.x, -b.y, -b.z) // same rotation, opposite hemisphere
        assertTrue("precondition: opposite hemispheres", (a dot minusB) < 0)
        val mid = a.slerp(minusB, 0.5)
        // Short way: half-way is 20 degrees. The long way round would pass through 200 degrees.
        assertEquals(0.0, mid.angleTo(Quaternion.fromAxisAngle(V3.UP, 20 * Angles.DEG_TO_RAD)), 1e-12)
        assertVector("heading at the midpoint", SkyDirections.toWorld(360.0 - 20.0, 0.0), mid.rotate(V3.NORTH), 1e-12)
    }

    @Test
    fun slerpOfIdenticalOrNearlyIdenticalQuaternionsIsFinite() {
        val a = Quaternion.fromAxisAngle(V3(1.0, 2.0, 3.0), 1.0)
        for (t in doubleArrayOf(0.0, 0.3, 1.0)) {
            val same = a.slerp(a, t)
            assertTrue(same.isFinite)
            assertEquals(0.0, same.angleTo(a), 1e-15)
        }
        val nearly = Quaternion.fromAxisAngle(V3.UP, 1e-9) * a
        val m = a.slerp(nearly, 0.5)
        assertTrue(m.isFinite)
        assertEquals(0.5e-9, a.angleTo(m), 1e-12)
        val negated = Quaternion(-a.w, -a.x, -a.y, -a.z)
        assertTrue(a.slerp(negated, 0.5).isFinite)
        assertEquals(0.0, a.slerp(negated, 0.5).angleTo(a), 1e-15)
    }

    @Test
    fun angleToMeasuresTheRotationBetweenOrientations() {
        val a = Quaternion.fromAxisAngle(V3(1.0, 0.0, 0.0), 0.4)
        assertEquals(0.0, a.angleTo(a), 0.0)
        val b = Quaternion.fromAxisAngle(V3(0.0, 1.0, 0.0), 2.5) * a
        assertEquals(2.5, a.angleTo(b), 1e-14)
        assertEquals(2.5, b.angleTo(a), 1e-14)
        // Tiny angles keep their precision (acos(|dot|) would return 0 here).
        val tiny = Quaternion.fromAxisAngle(V3(0.0, 1.0, 0.0), 1e-10) * a
        assertEquals(1e-10, a.angleTo(tiny), 1e-16)
        assertFalse(a.angleTo(tiny) == 0.0)
    }

    @Test
    fun axisAngleRejectsAZeroAxis() {
        try {
            Quaternion.fromAxisAngle(V3.ZERO, 1.0)
            throw AssertionError("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            // good
        }
    }

    @Test
    fun axisAngleComponents() {
        val q = Quaternion.fromAxisAngle(V3(0.0, 3.0, 4.0), 2 * PI / 3) // unit axis (0, .6, .8), 120 degrees
        assertEquals(cos(PI / 3), q.w, 1e-15)
        assertEquals(0.0, q.x, 0.0)
        assertEquals(0.6 * sin(PI / 3), q.y, 1e-15)
        assertEquals(0.8 * sin(PI / 3), q.z, 1e-15)
    }
}
