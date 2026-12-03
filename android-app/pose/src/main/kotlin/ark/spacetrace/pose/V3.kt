package ark.spacetrace.pose

import kotlin.math.sqrt

/**
 * A 3-vector of doubles. The frame it lives in is always stated by whoever holds it:
 *
 * * **device frame** (Android sensor frame): X to the right of the screen and Y up along the
 *   screen when the device is held in its *natural* orientation, Z out of the screen towards the
 *   person looking at it;
 * * **world frame** (local ENU): X = East, Y = North, Z = Up. North is *magnetic* north straight
 *   out of the rotation-vector sensor and *true* north after [DeviceOrientation.toTrueNorth].
 *
 * See `docs/pose.md` for the quoted Android definitions.
 */
data class V3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: V3): V3 = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3): V3 = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Double): V3 = V3(x * s, y * s, z * s)
    operator fun unaryMinus(): V3 = V3(-x, -y, -z)

    infix fun dot(o: V3): Double = x * o.x + y * o.y + z * o.z

    /** Right-handed cross product: `EAST cross NORTH == UP`. */
    infix fun cross(o: V3): V3 = V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)

    fun norm(): Double = sqrt(x * x + y * y + z * z)

    /**
     * This vector scaled to length 1. A zero-length or non-finite vector has no direction: the
     * result then contains NaN (plain floating-point behaviour, never a made-up direction). Use
     * [unitOrNull] where that can happen.
     */
    fun unit(): V3 {
        val n = norm()
        return V3(x / n, y / n, z / n)
    }

    /** [unit], or null when the vector is shorter than [minNorm] or not finite. */
    fun unitOrNull(minNorm: Double = 1e-12): V3? {
        val n = norm()
        return if (n.isFinite() && n >= minNorm) V3(x / n, y / n, z / n) else null
    }

    val isFinite: Boolean get() = x.isFinite() && y.isFinite() && z.isFinite()

    companion object {
        val ZERO = V3(0.0, 0.0, 0.0)
        val X = V3(1.0, 0.0, 0.0)
        val Y = V3(0.0, 1.0, 0.0)
        val Z = V3(0.0, 0.0, 1.0)

        /** World-frame axes (ENU). */
        val EAST = X
        val NORTH = Y
        val UP = Z
    }
}
