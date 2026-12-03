package ark.spacetrace.pose

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Azimuth/elevation <-> unit vectors in the world frame (local ENU, true north).
 *
 * * **Azimuth**: degrees from true north, clockwise seen from above (east = 90), in `[0, 360)`.
 * * **Elevation**: degrees above the local horizontal plane, `-90..+90` (zenith = +90).
 *
 * `toWorld(az, el) = (cos el * sin az, cos el * cos az, sin el)` in (East, North, Up).
 */
object SkyDirections {

    /** Unit vector (East, North, Up) for a sky direction. */
    fun toWorld(azimuthDeg: Double, elevationDeg: Double): V3 {
        val az = azimuthDeg * Angles.DEG_TO_RAD
        val el = elevationDeg * Angles.DEG_TO_RAD
        val c = cos(el)
        return V3(c * sin(az), c * cos(az), sin(el))
    }

    /**
     * Azimuth `[0, 360)` and elevation `[-90, 90]` of a world vector of any non-zero length.
     * Exactly at the zenith or nadir the azimuth is meaningless and is returned as 0.
     * A zero-length or non-finite vector gives `(NaN, NaN)`.
     */
    fun toAzEl(world: V3): Pair<Double, Double> {
        val n = world.norm()
        if (!(n.isFinite() && n > 0.0)) return Pair(Double.NaN, Double.NaN)
        val az = Angles.normalizeAzimuth(atan2(world.x, world.y) * Angles.RAD_TO_DEG)
        val el = asin((world.z / n).coerceIn(-1.0, 1.0)) * Angles.RAD_TO_DEG
        return Pair(az, el)
    }
}
