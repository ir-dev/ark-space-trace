package ark.spacetrace.orbit

import ark.spacetrace.orbit.sgp4.Sgp4Funcs
import java.time.Instant
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Earth constants for OBSERVER geodesy: the WGS-84 ellipsoid, which is what GPS/Android locations
 * and maps use.
 *
 * The PROPAGATOR does not use these. SGP4 runs on WGS-72 constants internally (radius 6378.135 km,
 * mu 398600.8 km^3/s^2, J2..J4), because GP elements are fitted with them; mixing in WGS-84 there
 * would bias every position. The two meet only at the TEME state vector in km.
 */
object Earth {
    /** WGS-84 semi-major axis (equatorial radius) [km]. */
    const val WGS84_A_KM: Double = 6378.137
    /** WGS-84 flattening, 1/298.257223563. */
    const val WGS84_F: Double = 1.0 / 298.257223563
    /** WGS-84 semi-minor axis (polar radius) [km], a(1-f) = 6356.7523142. */
    const val WGS84_B_KM: Double = WGS84_A_KM * (1.0 - WGS84_F)
    /** WGS-84 first eccentricity squared, f(2-f). */
    const val WGS84_E2: Double = WGS84_F * (2.0 - WGS84_F)
    /**
     * Earth rotation rate [rad/s] with respect to inertial space (Vallado, `thetasa` with length of
     * day excess taken as 0).
     */
    const val ROTATION_RATE_RAD_S: Double = 7.29211514670698e-05
    /** Equatorial radius SGP4 uses internally (WGS-72) [km]. For reference only. */
    const val SGP4_WGS72_RADIUS_KM: Double = 6378.135
    /** Radius of the Sun's photosphere [km] (IAU 2015 nominal solar radius 695 700 km). */
    const val SUN_RADIUS_KM: Double = 695700.0
    /** Astronomical unit [km] (IAU 2012, exact). */
    const val AU_KM: Double = 149597870.7
    /** Length of the sidereal day [minutes] (86164.0905 s). */
    const val SIDEREAL_DAY_MINUTES: Double = 86164.0905 / 60.0
}

/**
 * A point given by WGS-84 geodetic coordinates.
 *
 * @property latitudeDeg geodetic latitude [deg], north positive, -90..+90.
 * @property longitudeDeg longitude [deg], east positive. Any finite value is accepted as input;
 *   outputs of this module are in (-180, +180].
 * @property heightKm height above the WGS-84 ellipsoid [km] (not above mean sea level: the geoid
 *   undulation, up to about 0.1 km, is neglected).
 */
data class Geodetic(val latitudeDeg: Double, val longitudeDeg: Double, val heightKm: Double) {
    /** True when all fields are finite and the latitude is within -90..+90. */
    fun isValid(): Boolean =
        latitudeDeg.isFinite() && longitudeDeg.isFinite() && heightKm.isFinite() && abs(latitudeDeg) <= 90.0
}

/**
 * Time scales and reference frames.
 *
 * Frames used in this module:
 *  - TEME: true equator, mean equinox of date; the inertial-like frame SGP4 works in.
 *  - ECEF: Earth-fixed. Computed here as PEF (pseudo Earth fixed) = R3(GMST) * TEME and used as an
 *    approximation of ITRF: polar motion (< 0.5 arcsec, < 15 m at the surface) is neglected.
 *  - ENU: local east/north/up at a WGS-84 observer ([Topocentric]).
 *
 * Time: every [Instant] is UTC. UT1 is taken equal to UTC (|UT1-UTC| < 0.9 s by definition of
 * UTC), which rotates the Earth by up to 13.5 arcsec, i.e. up to 0.42 km at the equator. See
 * docs/science.md.
 */
object Frames {
    private const val TWO_PI = 2.0 * Math.PI
    private const val DEG = Math.PI / 180.0

    /** Unix day number of J2000.0 (2000-01-01T12:00), as a count of days since 1970-01-01T00:00. */
    private const val J2000_UNIX_DAYS = 10957.5
    private const val JD_UNIX_EPOCH = 2440587.5

    /**
     * Greenwich mean sidereal time [rad], 0..2*pi, IAU-82 model, from a UT1 Julian date: the
     * `gstime` function of the SGP4 reference code (Vallado 2013, eq. 3-45).
     *
     * A Julian date in one double resolves only about 40 microseconds; the frame conversions of
     * this module use [gmstRad] of an [Instant] instead, which does not lose that.
     */
    fun gmstRad(jdUt1: Double): Double = Sgp4Funcs.gstime_SGP4(jdUt1)

    /**
     * Greenwich mean sidereal time [rad], 0..2*pi, IAU-82, at [at], taking UT1 = UTC. Same
     * polynomial as [gmstRad] of a Julian date, evaluated from days since J2000 so that no
     * precision is lost in the date.
     */
    fun gmstRad(at: Instant): Double = gmstRadFromDaysSinceJ2000(daysSinceJ2000(at))

    /** [gmstRad] for a UT1 (= UTC) time given as days of 86400 s since J2000.0. */
    internal fun gmstRadFromDaysSinceJ2000(days: Double): Double {
        val tut1 = days / 36525.0
        var temp = -6.2e-6 * tut1 * tut1 * tut1 + 0.093104 * tut1 * tut1 +
            (876600.0 * 3600 + 8640184.812866) * tut1 + 67310.54841 // sec
        temp = (temp * DEG / 240.0) % TWO_PI
        if (temp < 0.0) temp += TWO_PI
        return temp
    }

    /**
     * Julian date of [at] counted in UTC days of 86400 s (so it is also the UT1 Julian date under
     * this module's UT1 = UTC convention). Resolution about 40 microseconds.
     */
    fun julianDate(at: Instant): Double =
        JD_UNIX_EPOCH + Math.floorDiv(at.epochSecond, 86400L).toDouble() +
            (Math.floorMod(at.epochSecond, 86400L).toDouble() + at.nano * 1.0e-9) / 86400.0

    /** Days (86400 s) from J2000.0 = 2000-01-01T12:00 to [at]; resolution well below a microsecond. */
    internal fun daysSinceJ2000(at: Instant): Double =
        (Math.floorDiv(at.epochSecond, 86400L).toDouble() - J2000_UNIX_DAYS) +
            (Math.floorMod(at.epochSecond, 86400L).toDouble() + at.nano * 1.0e-9) / 86400.0

    /** Julian centuries of 36525 days from J2000.0 to [at] plus [offsetSeconds]. */
    internal fun centuriesSinceJ2000(at: Instant, offsetSeconds: Double = 0.0): Double =
        (daysSinceJ2000(at) + offsetSeconds / 86400.0) / 36525.0

    /**
     * Rotates a vector from TEME (or from any "of date" equatorial frame, to the accuracy stated in
     * docs/science.md) to ECEF/PEF at [at]: r_ecef = R3(GMST) * r_teme.
     */
    fun temeToEcef(rTemeKm: Vec3, at: Instant): Vec3 {
        val g = gmstRad(at)
        val c = cos(g)
        val s = sin(g)
        return Vec3(c * rTemeKm.x + s * rTemeKm.y, -s * rTemeKm.x + c * rTemeKm.y, rTemeKm.z)
    }

    /**
     * TEME -> Earth-fixed (PEF, used as an ITRF approximation: polar motion neglected) at the SAME
     * instant [at], with UT1 = UTC:
     *
     *     r_ecef = R3(GMST) r_teme                     [km]
     *     v_ecef = R3(GMST) v_teme - omega x r_ecef    [km/s]
     *
     * The second term removes the Earth's rotation (omega = [Earth.ROTATION_RATE_RAD_S] about +z),
     * so v_ecef is the velocity seen by an observer fixed to the ground.
     *
     * @return (position ECEF [km], velocity ECEF [km/s]).
     */
    fun temeToEcef(rTemeKm: Vec3, vTemeKmS: Vec3, at: Instant): Pair<Vec3, Vec3> {
        val g = gmstRad(at)
        val c = cos(g)
        val s = sin(g)
        val rx = c * rTemeKm.x + s * rTemeKm.y
        val ry = -s * rTemeKm.x + c * rTemeKm.y
        val vx = c * vTemeKmS.x + s * vTemeKmS.y
        val vy = -s * vTemeKmS.x + c * vTemeKmS.y
        val w = Earth.ROTATION_RATE_RAD_S
        // omega x r = (0,0,w) x (rx,ry,rz) = (-w ry, w rx, 0)
        return Pair(Vec3(rx, ry, rTemeKm.z), Vec3(vx + w * ry, vy - w * rx, vTemeKmS.z))
    }

    /** WGS-84 geodetic coordinates -> ECEF position [km]. */
    fun geodeticToEcef(g: Geodetic): Vec3 {
        val lat = g.latitudeDeg * DEG
        val lon = g.longitudeDeg * DEG
        val sinLat = sin(lat)
        val cosLat = cos(lat)
        val n = Earth.WGS84_A_KM / sqrt(1.0 - Earth.WGS84_E2 * sinLat * sinLat)
        val p = (n + g.heightKm) * cosLat
        return Vec3(p * cos(lon), p * sin(lon), (n * (1.0 - Earth.WGS84_E2) + g.heightKm) * sinLat)
    }

    /**
     * ECEF position [km] -> WGS-84 geodetic latitude, longitude (-180, 180] and height above the
     * ellipsoid [km].
     *
     * Bowring's iteration on the reduced latitude, written with atan2 so that it is well behaved at
     * the poles and on the equator; the height uses a form that does not divide by cos(latitude).
     * Converges to better than 1e-12 deg and 1e-9 km for every point farther than about 50 km from
     * the Earth's centre. On the polar axis the longitude is undefined and returned as 0.
     *
     * Points closer than 1 km to the Earth's centre (never a satellite) return latitude 0,
     * longitude 0 and height -a, rather than a meaningless direction.
     */
    fun ecefToGeodetic(rEcefKm: Vec3): Geodetic {
        val a = Earth.WGS84_A_KM
        val b = Earth.WGS84_B_KM
        val e2 = Earth.WGS84_E2
        val ep2 = e2 / (1.0 - e2) // second eccentricity squared
        val x = rEcefKm.x
        val y = rEcefKm.y
        val z = rEcefKm.z
        val p = hypot(x, y)
        if (!(p + abs(z) > 1.0)) return Geodetic(0.0, 0.0, -a) // also catches NaN
        val lon = if (p > 0.0) atan2(y, x) else 0.0

        // reduced (parametric) latitude, first guess
        var u = atan2(z * a, p * b)
        var lat = 0.0
        for (i in 0 until 12) {
            val su = sin(u)
            val cu = cos(u)
            val newLat = atan2(z + ep2 * b * su * su * su, p - e2 * a * cu * cu * cu)
            val done = abs(newLat - lat) < 1.0e-15
            lat = newLat
            if (done) break
            u = atan2(b * sin(lat), a * cos(lat))
        }
        val sinLat = sin(lat)
        val cosLat = cos(lat)
        val h = p * cosLat + z * sinLat - a * sqrt(1.0 - e2 * sinLat * sinLat)
        var lonDeg = lon / DEG
        if (lonDeg <= -180.0) lonDeg += 360.0
        return Geodetic(lat / DEG, lonDeg, h)
    }
}
