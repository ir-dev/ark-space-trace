package ark.spacetrace.pose

import org.junit.Assert.assertEquals
import kotlin.math.sqrt

/** Shared helpers for the pose tests. */
object TestSupport {

    /**
     * The device-to-world rotation for a device whose X, Y and Z axes point along the given world
     * (East, North, Up) vectors. This is the *definition* of the orientation: the three vectors are
     * the columns of Android's rotation matrix R. They must be orthonormal and right-handed
     * (`x cross y == z`), which is asserted, so a pose that is described wrongly fails loudly.
     *
     * The matrix is converted to a quaternion by the standard trace method, independently of
     * [Quaternion.fromAxisAngle] and of the composition order of [Quaternion.times].
     */
    fun poseFromAxes(xWorld: V3, yWorld: V3, zWorld: V3): Quaternion {
        assertEquals("X axis must be unit", 1.0, xWorld.norm(), 1e-12)
        assertEquals("Y axis must be unit", 1.0, yWorld.norm(), 1e-12)
        assertEquals("X and Y must be perpendicular", 0.0, xWorld dot yWorld, 1e-12)
        assertEquals("axes must be right-handed (X x Y = Z)", 0.0, ((xWorld cross yWorld) - zWorld).norm(), 1e-12)

        val m00 = xWorld.x; val m01 = yWorld.x; val m02 = zWorld.x
        val m10 = xWorld.y; val m11 = yWorld.y; val m12 = zWorld.y
        val m20 = xWorld.z; val m21 = yWorld.z; val m22 = zWorld.z
        val trace = m00 + m11 + m22
        val q = when {
            trace > 0 -> {
                val s = sqrt(trace + 1.0) * 2
                Quaternion(s / 4, (m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s)
            }
            m00 > m11 && m00 > m22 -> {
                val s = sqrt(1.0 + m00 - m11 - m22) * 2
                Quaternion((m21 - m12) / s, s / 4, (m01 + m10) / s, (m02 + m20) / s)
            }
            m11 > m22 -> {
                val s = sqrt(1.0 + m11 - m00 - m22) * 2
                Quaternion((m02 - m20) / s, (m01 + m10) / s, s / 4, (m12 + m21) / s)
            }
            else -> {
                val s = sqrt(1.0 + m22 - m00 - m11) * 2
                Quaternion((m10 - m01) / s, (m02 + m20) / s, (m12 + m21) / s, s / 4)
            }
        }
        return q.normalized()
    }

    /** What the rotation-vector sensor would put in `SensorEvent.values` for this orientation (x, y, z, w as floats). */
    fun toRotationVector(q: Quaternion, components: Int = 4): FloatArray {
        // Android rebuilds w as a non-negative root when only three values are sent, so the
        // three-value form must describe the representative with w >= 0.
        val p = if (q.w < 0) Quaternion(-q.w, -q.x, -q.y, -q.z) else q
        val all = floatArrayOf(p.x.toFloat(), p.y.toFloat(), p.z.toFloat(), p.w.toFloat(), -1f)
        return all.copyOf(components)
    }

    fun assertVector(message: String, expected: V3, actual: V3, tolerance: Double) {
        val d = (expected - actual).norm()
        if (!(d <= tolerance)) throw AssertionError("$message: expected $expected but was $actual (|difference| = $d > $tolerance)")
    }

    /** Assert two azimuths are equal modulo 360. */
    fun assertAzimuth(message: String, expectedDeg: Double, actualDeg: Double, toleranceDeg: Double) {
        val d = Angles.wrap180(actualDeg - expectedDeg)
        if (!(Math.abs(d) <= toleranceDeg)) throw AssertionError("$message: expected azimuth $expectedDeg but was $actualDeg")
    }

    /** A spread of orientations that are not aligned with anything, for convention checks. */
    fun assortedRotations(): List<Quaternion> {
        val out = ArrayList<Quaternion>()
        val rnd = java.util.Random(20261202L)
        repeat(40) {
            val q = Quaternion(rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian())
            out.add(q.normalized())
        }
        return out
    }

    val SOUTH = V3(0.0, -1.0, 0.0)
    val WEST = V3(-1.0, 0.0, 0.0)
    val DOWN = V3(0.0, 0.0, -1.0)
}
