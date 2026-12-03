package ark.spacetrace.orbit

import java.time.Instant
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shared conventions of the low-precision Sun and Moon models.
 *
 * Time argument: Terrestrial Time, taken as UTC + 69.184 s (32.184 s + 37 leap seconds, the value
 * since 2017-01-01). Before 2017 the true offset was up to a few seconds smaller, which moves the
 * Moon by under 0.001 deg and the Sun by far less.
 *
 * Frame of the returned vectors: geocentric, mean equator and mean equinox OF DATE ("MOD"). This
 * module uses them together with TEME satellite vectors as if they were TEME. The two frames
 * differ only by nutation in obliquity and a part of the nutation in longitude, at most about
 * 0.004 deg, which is below the accuracy of the Sun model itself (see docs/science.md).
 */
internal object Ephem {
    const val DEG = Math.PI / 180.0
    const val TT_MINUS_UTC_S = 69.184

    /** Julian centuries of TT from J2000.0. */
    fun centuriesTt(at: Instant): Double = Frames.centuriesSinceJ2000(at, TT_MINUS_UTC_S)

    /** Mean obliquity of the ecliptic [rad], as used by both models (Vallado, Algorithms 29 and 31). */
    fun obliquityRad(t: Double): Double = (23.439291 - 0.0130042 * t) * DEG

    fun look(observer: Geodetic, eciKm: Vec3, at: Instant): LookAngles {
        val ecef = Frames.temeToEcef(eciKm, at)
        // The body's inertial velocity is negligible next to the Earth's rotation here: in the
        // Earth-fixed frame it moves with -omega x r.
        val w = Earth.ROTATION_RATE_RAD_S
        return Topocentric.look(observer, ecef, Vec3(w * ecef.y, -w * ecef.x, 0.0))
    }
}

/**
 * Geocentric position of the Sun: the low-precision formulae of the Astronomical Almanac as given
 * by Vallado, "Fundamentals of Astrodynamics and Applications", 4th ed. (2013), Algorithm 29.
 *
 * Stated accuracy of the published model: 0.01 deg in direction between 1950 and 2050. Measured
 * against JPL DE421 (via Skyfield) for 2000-2040: see docs/science.md.
 */
object SunModel {
    /**
     * Sun position [km], geocentric, mean equator and equinox of date; used as TEME-compatible
     * (see docs/science.md for the bound on that approximation). The direction is the apparent
     * one (the model's mean longitude already contains the constant of aberration).
     */
    fun positionEciKm(at: Instant): Vec3 = positionEciKmAtTt(Ephem.centuriesTt(at))

    /** [positionEciKm] for a time given in Julian centuries of TT from J2000.0. */
    internal fun positionEciKmAtTt(t: Double): Vec3 {
        // Vallado Algorithm 29 (sun): mean longitude, mean anomaly, ecliptic longitude, distance.
        val meanLongDeg = (280.460 + 36000.77 * t) % 360.0
        val meanAnomaly = ((357.5277233 + 35999.05034 * t) % 360.0) * Ephem.DEG
        val eclLong = (meanLongDeg + 1.914666471 * sin(meanAnomaly) + 0.019994643 * sin(2.0 * meanAnomaly)) * Ephem.DEG
        val obliquity = Ephem.obliquityRad(t)
        val magrAu = 1.000140612 - 0.016708617 * cos(meanAnomaly) - 0.000139589 * cos(2.0 * meanAnomaly)
        val r = magrAu * Earth.AU_KM
        return Vec3(r * cos(eclLong), r * cos(obliquity) * sin(eclLong), r * sin(obliquity) * sin(eclLong))
    }

    /**
     * Sun as seen from [observer] at [at]: azimuth, geometric elevation (no refraction), distance.
     *
     * @throws IllegalArgumentException when [observer] is not [Geodetic.isValid].
     */
    fun look(observer: Geodetic, at: Instant): LookAngles {
        require(observer.isValid()) { "observer is not a valid WGS-84 position" }
        return Ephem.look(observer, positionEciKm(at), at)
    }
}

/**
 * Geocentric position of the Moon: the low-precision formulae of the Astronomical Almanac as given
 * by Vallado (2013), Algorithm 31.
 *
 * Stated accuracy of the published model: 0.3 deg in ecliptic longitude, 0.2 deg in latitude,
 * 0.003 deg in horizontal parallax (about 0.2 Earth radii in distance). Measured against JPL
 * DE421: see docs/science.md. Good for drawing the Moon on a sky chart; not for eclipses or
 * occultations.
 */
object MoonModel {
    /** Moon position [km], geocentric, mean equator and equinox of date; used as TEME-compatible. */
    fun positionEciKm(at: Instant): Vec3 {
        val t = Ephem.centuriesTt(at)
        val d = Ephem.DEG
        val eclLong = (218.32 + 481267.8813 * t +
            6.29 * sin((134.9 + 477198.85 * t) * d) -
            1.27 * sin((259.2 - 413335.38 * t) * d) +
            0.66 * sin((235.7 + 890534.23 * t) * d) +
            0.21 * sin((269.9 + 954397.70 * t) * d) -
            0.19 * sin((357.5 + 35999.05 * t) * d) -
            0.11 * sin((186.6 + 966404.05 * t) * d)) * d
        val eclLat = (5.13 * sin((93.3 + 483202.03 * t) * d) +
            0.28 * sin((228.2 + 960400.87 * t) * d) -
            0.28 * sin((318.3 + 6003.18 * t) * d) -
            0.17 * sin((217.6 - 407332.20 * t) * d)) * d
        val hzParal = (0.9508 +
            0.0518 * cos((134.9 + 477198.85 * t) * d) +
            0.0095 * cos((259.2 - 413335.38 * t) * d) +
            0.0078 * cos((235.7 + 890534.23 * t) * d) +
            0.0028 * cos((269.9 + 954397.70 * t) * d)) * d
        val obliquity = Ephem.obliquityRad(t)
        // ------------ find the geocentric direction cosines ----------
        val l = cos(eclLat) * cos(eclLong)
        val m = cos(obliquity) * cos(eclLat) * sin(eclLong) - sin(obliquity) * sin(eclLat)
        val n = sin(obliquity) * cos(eclLat) * sin(eclLong) + cos(obliquity) * sin(eclLat)
        val r = Earth.WGS84_A_KM / sin(hzParal)
        return Vec3(r * l, r * m, r * n)
    }

    /**
     * Moon as seen from [observer] at [at] (topocentric, so the Moon's parallax of up to 1 deg is
     * included): azimuth, geometric elevation (no refraction), distance.
     *
     * @throws IllegalArgumentException when [observer] is not [Geodetic.isValid].
     */
    fun look(observer: Geodetic, at: Instant): LookAngles {
        require(observer.isValid()) { "observer is not a valid WGS-84 position" }
        return Ephem.look(observer, positionEciKm(at), at)
    }
}

/** Whether a satellite is lit by the Sun. */
enum class Illumination {
    /** The whole solar disc is visible from the satellite. */
    SUNLIT,
    /** The Earth covers part of the solar disc. */
    PENUMBRA,
    /** The Earth covers the whole solar disc. */
    UMBRA,
    /** Not computable (non-finite input, or a position inside the Earth). */
    UNKNOWN,
}

/**
 * Earth shadow, conical model: the Sun is a disc of radius [Earth.SUN_RADIUS_KM], the Earth a
 * sphere of radius [Earth.WGS84_A_KM] without atmosphere. Seen from the satellite, with
 * a = angular radius of the Sun, b = angular radius of the Earth and c = angle between their
 * centres:  c >= a + b sunlit,  c <= b - a umbra,  otherwise penumbra
 * (Montenbruck & Gill, "Satellite Orbits", 2000, section 3.4.2).
 *
 * Neglected: the Earth's flattening (the polar radius is 21 km smaller) and the atmosphere
 * (refraction and extinction). Both move a shadow boundary by up to a few tens of km, a few
 * seconds for a low orbit; see docs/science.md.
 */
object Shadow {
    /**
     * Illumination of a satellite at [satEciKm], with the Sun at [sunEciKm]; both geocentric, in
     * the same inertial frame of date (TEME satellite vector with [SunModel.positionEciKm]).
     */
    fun illumination(satEciKm: Vec3, sunEciKm: Vec3): Illumination {
        val g = geometry(satEciKm, sunEciKm) ?: return Illumination.UNKNOWN
        return when {
            g.separationRad >= g.sunRadiusRad + g.earthRadiusRad -> Illumination.SUNLIT
            g.separationRad <= g.earthRadiusRad - g.sunRadiusRad -> Illumination.UMBRA
            else -> Illumination.PENUMBRA
        }
    }

    /**
     * Angle [rad] by which the CENTRE of the Sun stands clear of the Earth's limb, seen from the
     * satellite: positive when the centre is visible, negative when the Earth hides it. Its zero
     * is the middle of the penumbra, and is the moment this module reports as "enters/leaves the
     * shadow" (the same criterion as Skyfield's `is_sunlit`). `null` when not computable.
     */
    fun sunCentreMarginRad(satEciKm: Vec3, sunEciKm: Vec3): Double? {
        val g = geometry(satEciKm, sunEciKm) ?: return null
        return g.separationRad - g.earthRadiusRad
    }

    /** Apparent angular radii of Sun and Earth and the angle between their centres, seen from the satellite [rad]. */
    data class Geometry(val sunRadiusRad: Double, val earthRadiusRad: Double, val separationRad: Double)

    fun geometry(satEciKm: Vec3, sunEciKm: Vec3): Geometry? {
        if (!satEciKm.isFinite() || !sunEciKm.isFinite()) return null
        val r = satEciKm.norm()
        val toSun = sunEciKm - satEciKm
        val ds = toSun.norm()
        if (!(r > Earth.WGS84_A_KM) || !(ds > Earth.SUN_RADIUS_KM)) return null
        val a = asin(Earth.SUN_RADIUS_KM / ds)
        val b = asin(Earth.WGS84_A_KM / r)
        val toEarth = -satEciKm
        // angle between the directions to the Sun and to the Earth's centre, stable for all angles
        val cr = toSun cross toEarth
        val c = atan2(cr.norm(), toSun dot toEarth)
        return Geometry(a, b, c)
    }
}

/** How dark the observer's sky is, expressed by the Sun's elevation. */
object SkyDarkness {
    /** Sun elevation below which the sky is dark enough for bright satellites: end of civil twilight. */
    const val CIVIL_TWILIGHT_DEG: Double = -6.0
    const val NAUTICAL_TWILIGHT_DEG: Double = -12.0
    const val ASTRONOMICAL_TWILIGHT_DEG: Double = -18.0

    /**
     * Geometric elevation of the Sun's centre [deg] at [observer] and [at]; negative below the
     * horizon. No refraction (which lifts the Sun by about 0.6 deg at the horizon only).
     *
     * @throws IllegalArgumentException when [observer] is not [Geodetic.isValid].
     */
    fun sunElevationDeg(observer: Geodetic, at: Instant): Double = SunModel.look(observer, at).elevationDeg
}
