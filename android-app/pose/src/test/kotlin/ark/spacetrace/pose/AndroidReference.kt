package ark.spacetrace.pose

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Test-only ports of the documented `android.hardware.SensorManager` routines, transcribed from
 * AOSP (`frameworks/base/core/java/android/hardware/SensorManager.java`, branch `main`, read on
 * 2026-12-02; Apache License 2.0). They are the reference the production code is compared with:
 * the production code never calls or copies them.
 *
 * Only the 3x3 (length 9, row-major) matrix form is ported.
 */
object AndroidReference {
    const val AXIS_X = 1
    const val AXIS_Y = 2
    const val AXIS_Z = 3
    const val AXIS_MINUS_X = AXIS_X or 0x80
    const val AXIS_MINUS_Y = AXIS_Y or 0x80
    const val AXIS_MINUS_Z = AXIS_Z or 0x80

    /** `SensorManager.getRotationMatrixFromVector(R, rotationVector)` for `R.length == 9`, float arithmetic as in AOSP. */
    fun getRotationMatrixFromVector(rotationVector: FloatArray): FloatArray {
        val r = FloatArray(9)
        var q0: Float
        val q1 = rotationVector[0]
        val q2 = rotationVector[1]
        val q3 = rotationVector[2]

        if (rotationVector.size >= 4) {
            q0 = rotationVector[3]
        } else {
            q0 = 1 - q1 * q1 - q2 * q2 - q3 * q3
            q0 = if (q0 > 0) sqrt(q0.toDouble()).toFloat() else 0f
        }

        val sqQ1 = 2 * q1 * q1
        val sqQ2 = 2 * q2 * q2
        val sqQ3 = 2 * q3 * q3
        val q1q2 = 2 * q1 * q2
        val q3q0 = 2 * q3 * q0
        val q1q3 = 2 * q1 * q3
        val q2q0 = 2 * q2 * q0
        val q2q3 = 2 * q2 * q3
        val q1q0 = 2 * q1 * q0

        r[0] = 1 - sqQ2 - sqQ3
        r[1] = q1q2 - q3q0
        r[2] = q1q3 + q2q0

        r[3] = q1q2 + q3q0
        r[4] = 1 - sqQ1 - sqQ3
        r[5] = q2q3 - q1q0

        r[6] = q1q3 - q2q0
        r[7] = q2q3 + q1q0
        r[8] = 1 - sqQ1 - sqQ2
        return r
    }

    /** `SensorManager.remapCoordinateSystem(inR, X, Y, outR)` for 3x3 matrices; null where AOSP returns false. */
    fun remapCoordinateSystem(inR: FloatArray, xArg: Int, yArg: Int): FloatArray? {
        val outR = FloatArray(9)
        if ((xArg and 0x7C) != 0 || (yArg and 0x7C) != 0) return null // invalid parameter
        if ((xArg and 0x3) == 0 || (yArg and 0x3) == 0) return null // no axis specified
        if ((xArg and 0x3) == (yArg and 0x3)) return null // same axis specified

        // Z is "the other" axis, its sign is either +/- sign(X)*sign(Y)
        var zArg = xArg xor yArg

        // extract the axis (remove the sign), offset in the range 0 to 2.
        val x = (xArg and 0x3) - 1
        val y = (yArg and 0x3) - 1
        val z = (zArg and 0x3) - 1

        // compute the sign of Z (whether it needs to be inverted)
        val axisY = (z + 1) % 3
        val axisZ = (z + 2) % 3
        if (((x xor axisY) or (y xor axisZ)) != 0) {
            zArg = zArg xor 0x80
        }

        val sx = xArg >= 0x80
        val sy = yArg >= 0x80
        val sz = zArg >= 0x80

        // Perform R * r, in avoiding actual muls and adds.
        for (j in 0 until 3) {
            val offset = j * 3
            for (i in 0 until 3) {
                if (x == i) outR[offset + i] = if (sx) -inR[offset + 0] else inR[offset + 0]
                if (y == i) outR[offset + i] = if (sy) -inR[offset + 1] else inR[offset + 1]
                if (z == i) outR[offset + i] = if (sz) -inR[offset + 2] else inR[offset + 2]
            }
        }
        return outR
    }

    /** `SensorManager.getOrientation(R, values)` for a 3x3 matrix: azimuth, pitch, roll in radians. */
    fun getOrientation(r: FloatArray): FloatArray = floatArrayOf(
        atan2(r[1].toDouble(), r[4].toDouble()).toFloat(),
        asin(-r[7].toDouble()).toFloat(),
        atan2(-r[6].toDouble(), r[8].toDouble()).toFloat(),
    )

    /** Column [k] (0, 1, 2) of a row-major 3x3 matrix: device axis `k` in world coordinates. */
    fun column(r: FloatArray, k: Int): V3 = V3(r[k].toDouble(), r[3 + k].toDouble(), r[6 + k].toDouble())
}
