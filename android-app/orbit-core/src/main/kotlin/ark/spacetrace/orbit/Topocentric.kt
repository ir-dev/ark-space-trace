package ark.spacetrace.orbit

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Where a target is, as seen from an observer on the ground.
 *
 * @property azimuthDeg azimuth [deg] from TRUE north (not magnetic), clockwise through east,
 *   normalised to [0, 360). At the exact zenith or nadir the azimuth has no meaning and is 0.
 * @property elevationDeg geometric elevation [deg] above the observer's WGS-84 horizontal plane,
 *   -90..+90. No atmospheric refraction, no terrain.
 * @property rangeKm straight-line distance observer -> target [km].
 * @property rangeRateKmS rate of change of [rangeKm] [km/s]; negative while approaching.
 */
data class LookAngles(val azimuthDeg: Double, val elevationDeg: Double, val rangeKm: Double, val rangeRateKmS: Double)

/** A direction in the observer's sky, for things with no usable distance (stars). Same conventions as [LookAngles]. */
data class SkyDirection(val azimuthDeg: Double, val elevationDeg: Double)

/** Observer-centred geometry on the WGS-84 ellipsoid. */
object Topocentric {
    private const val DEG = Math.PI / 180.0

    /**
     * Vector observer -> target in the observer's local East, North, Up axes [km]. "Up" is the
     * WGS-84 ellipsoid normal at the observer (geodetic vertical).
     */
    fun enu(observer: Geodetic, targetEcefKm: Vec3): Vec3 =
        rotateToEnu(observer, targetEcefKm - Frames.geodeticToEcef(observer))

    /** Rotates an ECEF vector (a difference of positions, a velocity, or a direction) into the observer's ENU axes. */
    fun rotateToEnu(observer: Geodetic, vEcef: Vec3): Vec3 {
        val lat = observer.latitudeDeg * DEG
        val lon = observer.longitudeDeg * DEG
        val sinLat = sin(lat)
        val cosLat = cos(lat)
        val sinLon = sin(lon)
        val cosLon = cos(lon)
        val e = -sinLon * vEcef.x + cosLon * vEcef.y
        val n = -sinLat * cosLon * vEcef.x - sinLat * sinLon * vEcef.y + cosLat * vEcef.z
        val u = cosLat * cosLon * vEcef.x + cosLat * sinLon * vEcef.y + sinLat * vEcef.z
        return Vec3(e, n, u)
    }

    /** Azimuth [deg, 0..360) and elevation [deg] of an ENU vector of any length. */
    fun direction(enu: Vec3): SkyDirection {
        val horizontal = hypot(enu.x, enu.y)
        val el = atan2(enu.z, horizontal) / DEG + 0.0 // "+ 0.0" turns a negative zero into 0.0
        var az = if (horizontal > 0.0) atan2(enu.x, enu.y) / DEG else 0.0
        if (az < 0.0) az += 360.0
        if (az >= 360.0) az = 0.0
        return SkyDirection(az, el)
    }

    /**
     * Azimuth, elevation, range and range rate of a target given by its ECEF position [km] and its
     * ECEF (Earth-fixed) velocity [km/s], as [Frames.temeToEcef] returns them. The observer is at
     * rest in ECEF, so the range rate is the line-of-sight component of that velocity.
     */
    fun look(observer: Geodetic, targetEcefKm: Vec3, targetVelEcefKmS: Vec3): LookAngles {
        val rho = targetEcefKm - Frames.geodeticToEcef(observer)
        val enu = rotateToEnu(observer, rho)
        val d = direction(enu)
        val range = rho.norm()
        val rangeRate = if (range > 0.0) (rho dot targetVelEcefKmS) / range else 0.0
        return LookAngles(d.azimuthDeg, d.elevationDeg, range, rangeRate)
    }
}
