package ark.spacetrace.pose

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Rotation as a quaternion `w + xi + yj + zk` (Hamilton convention, scalar first).
 *
 * A unit quaternion `q` is used as an **active rotation**: `q.rotate(v)` is `q v q*`. Throughout
 * this module an orientation quaternion means **device-to-world**: it takes a vector written in the
 * device frame and returns the same physical vector written in the world (ENU) frame. That is the
 * meaning of Android's rotation matrix `R` ("[0 0 g] = R * gravity") and of its rotation vector.
 *
 * `a * b` applies `b` first, then `a`. `q` and `-q` are the same rotation.
 */
data class Quaternion(val w: Double, val x: Double, val y: Double, val z: Double) {

    /** Hamilton product: the rotation "first [o], then this". */
    operator fun times(o: Quaternion): Quaternion = Quaternion(
        w * o.w - x * o.x - y * o.y - z * o.z,
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
    )

    /** The inverse rotation, for a unit quaternion. */
    fun conjugate(): Quaternion = Quaternion(w, -x, -y, -z)

    fun norm(): Double = sqrt(w * w + x * x + y * y + z * z)

    /** Scaled to unit length. A zero or non-finite quaternion yields NaN components, never a made-up rotation. */
    fun normalized(): Quaternion {
        val n = norm()
        return Quaternion(w / n, x / n, y / n, z / n)
    }

    infix fun dot(o: Quaternion): Double = w * o.w + x * o.x + y * o.y + z * o.z

    val isFinite: Boolean get() = w.isFinite() && x.isFinite() && y.isFinite() && z.isFinite()

    /** Rotate [v] by this (unit) quaternion: device-frame vector in, world-frame vector out. */
    fun rotate(v: V3): V3 {
        // v' = v + 2w (u x v) + 2 u x (u x v), with u the vector part.
        val u = V3(x, y, z)
        val t = (u cross v) * 2.0
        return v + t * w + (u cross t)
    }

    /** Angle (radians, 0..pi) of the rotation that takes this orientation to [o]; `q` and `-q` count as equal. */
    fun angleTo(o: Quaternion): Double {
        val d = this.conjugate() * o
        // atan2 keeps full precision for tiny angles, where acos(|dot|) loses half the digits.
        return 2.0 * atan2(sqrt(d.x * d.x + d.y * d.y + d.z * d.z), abs(d.w))
    }

    /**
     * Spherical linear interpolation from this (t = 0) to [to] (t = 1) along the **shortest** arc:
     * when the two quaternions lie in opposite hemispheres [to] is negated first, so the result
     * never takes the long way round because a sensor flipped the sign of `q`.
     * Constant angular speed in `t`; identical inputs return that input (no 0/0).
     */
    fun slerp(to: Quaternion, t: Double): Quaternion {
        var d = this dot to
        var b = to
        if (d < 0.0) {
            d = -d
            b = Quaternion(-to.w, -to.x, -to.y, -to.z)
        }
        val wa: Double
        val wb: Double
        if (d > 1.0 - 1e-10) {
            // Angle below ~1e-3 degrees: theta/sin(theta) is lost to rounding, and the chord is the arc.
            wa = 1.0 - t
            wb = t
        } else {
            val theta = acos(d)
            val s = sin(theta)
            wa = sin((1.0 - t) * theta) / s
            wb = sin(t * theta) / s
        }
        return Quaternion(
            wa * w + wb * b.w,
            wa * x + wb * b.x,
            wa * y + wb * b.y,
            wa * z + wb * b.z,
        ).normalized()
    }

    /**
     * Row-major 3x3 rotation matrix `R` with `R * v == rotate(v)`:
     * `[R0 R1 R2; R3 R4 R5; R6 R7 R8]`, the layout of `SensorManager.getRotationMatrixFromVector`.
     * Column `k` is device axis `k` written in world coordinates.
     */
    fun toRotationMatrix(): DoubleArray {
        val xx = 2 * x * x
        val yy = 2 * y * y
        val zz = 2 * z * z
        val xy = 2 * x * y
        val zw = 2 * z * w
        val xz = 2 * x * z
        val yw = 2 * y * w
        val yz = 2 * y * z
        val xw = 2 * x * w
        return doubleArrayOf(
            1 - yy - zz, xy - zw, xz + yw,
            xy + zw, 1 - xx - zz, yz - xw,
            xz - yw, yz + xw, 1 - xx - yy,
        )
    }

    companion object {
        val IDENTITY = Quaternion(1.0, 0.0, 0.0, 0.0)

        /**
         * A unit quaternion may be off unit length by this much in an incoming rotation vector
         * before it is called invalid. Float rounding gives about 1e-7; 0.1 leaves room for sloppy
         * drivers while still rejecting garbage such as an all-zero or an un-normalised reading.
         */
        const val ROTATION_VECTOR_NORM_TOLERANCE: Double = 0.1

        /**
         * Right-handed rotation by [angleRad] about [axis] (any non-zero length): with the thumb
         * along the axis, the fingers curl in the direction of positive rotation.
         * @throws IllegalArgumentException for a zero or non-finite axis or a non-finite angle.
         */
        fun fromAxisAngle(axis: V3, angleRad: Double): Quaternion {
            val u = axis.unitOrNull()
            require(u != null && angleRad.isFinite()) { "axis must be non-zero and finite, angle finite" }
            val s = sin(angleRad / 2.0)
            return Quaternion(cos(angleRad / 2.0), u.x * s, u.y * s, u.z * s)
        }

        /**
         * Android `Sensor.TYPE_ROTATION_VECTOR` values to the device-to-world rotation, where world
         * is ENU with **magnetic** north (X ~ East, Y = magnetic north, Z = up).
         *
         * `values[0..2]` are `axis * sin(theta/2)`; `values[3]` is `cos(theta/2)` and was optional
         * before API 18, in which case it is rebuilt as `sqrt(max(0, 1 - x^2 - y^2 - z^2))` exactly
         * as `SensorManager.getQuaternionFromVector` does. `values[4]` (estimated heading accuracy)
         * is ignored here; see [headingAccuracyDeg].
         *
         * The result is normalised. Returns **null** when fewer than three values are present, when
         * any of the used values is not finite, or when the quaternion is further than
         * [ROTATION_VECTOR_NORM_TOLERANCE] from unit length (which includes an all-zero reading).
         *
         * Do **not** pass `TYPE_GAME_ROTATION_VECTOR` values and then read an azimuth from the
         * result: that sensor has no north reference (its Y axis points "to some other reference"
         * that drifts), so only its relative rotation is meaningful.
         */
        fun fromRotationVector(values: FloatArray): Quaternion? {
            if (values.size < 3) return null
            val x = values[0].toDouble()
            val y = values[1].toDouble()
            val z = values[2].toDouble()
            if (!(x.isFinite() && y.isFinite() && z.isFinite())) return null
            val vv = x * x + y * y + z * z
            val w: Double
            if (values.size >= 4) {
                w = values[3].toDouble()
                if (!w.isFinite()) return null
            } else {
                if (sqrt(vv) > 1.0 + ROTATION_VECTOR_NORM_TOLERANCE) return null
                w = sqrt(maxOf(0.0, 1.0 - vv))
            }
            val n = sqrt(vv + w * w)
            if (abs(n - 1.0) > ROTATION_VECTOR_NORM_TOLERANCE) return null
            return Quaternion(w / n, x / n, y / n, z / n)
        }

        /**
         * The sensor's own estimate of heading accuracy from `values[4]` of a rotation-vector event
         * (radians on the wire, degrees here), or null when absent, negative (-1 = unavailable) or
         * not finite. It is a self-assessment by the fusion filter, not a measurement of the error.
         */
        fun headingAccuracyDeg(values: FloatArray): Double? {
            if (values.size < 5) return null
            val a = values[4].toDouble()
            return if (a.isFinite() && a >= 0.0) a * Angles.RAD_TO_DEG else null
        }
    }
}
