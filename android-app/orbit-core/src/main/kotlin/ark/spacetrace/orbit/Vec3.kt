package ark.spacetrace.orbit

import kotlin.math.sqrt

/**
 * A plain 3-vector in double precision. The unit and the frame are those of the value it is used
 * for; every API in this module names both (for example `positionTemeKm`).
 */
data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Vec3): Vec3 = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3): Vec3 = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Double): Vec3 = Vec3(x * s, y * s, z * s)
    operator fun unaryMinus(): Vec3 = Vec3(-x, -y, -z)
    infix fun dot(o: Vec3): Double = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3): Vec3 = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)

    /** Euclidean length, in the unit of the components. */
    fun norm(): Double = sqrt(x * x + y * y + z * z)

    /**
     * The vector scaled to length 1. A zero (or non-finite) vector has no direction: it is
     * returned as [ZERO] rather than as NaN components.
     */
    fun unit(): Vec3 {
        val n = norm()
        return if (n > 0.0 && n.isFinite()) Vec3(x / n, y / n, z / n) else ZERO
    }

    /** True when all three components are finite numbers. */
    fun isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()

    companion object {
        val ZERO = Vec3(0.0, 0.0, 0.0)
    }
}
