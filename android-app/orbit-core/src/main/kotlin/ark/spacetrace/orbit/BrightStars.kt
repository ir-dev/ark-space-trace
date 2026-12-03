package ark.spacetrace.orbit

import java.time.Instant
import kotlin.math.cos
import kotlin.math.sin

/**
 * A star of the bright-star table.
 *
 * @property name proper name (IAU-approved where one exists).
 * @property raJ2000Deg right ascension [deg], equinox and epoch J2000.0 (FK5).
 * @property decJ2000Deg declination [deg], equinox and epoch J2000.0 (FK5).
 * @property vMag visual magnitude V of this catalogue entry (smaller = brighter). For Rigil
 *   Kentaurus, Acrux and Castor this is the brighter component of a close pair.
 * @property pmRaCosDecMasPerYr proper motion in right ascension times cos(dec) [mas/yr].
 * @property pmDecMasPerYr proper motion in declination [mas/yr].
 * @property hr Harvard Revised (Bright Star Catalogue) number, 0 if not from the catalogue.
 * @property designation Bayer designation as printed in the catalogue, e.g. "Alp CMa".
 */
data class Star(
    val name: String,
    val raJ2000Deg: Double,
    val decJ2000Deg: Double,
    val vMag: Double,
    val pmRaCosDecMasPerYr: Double = 0.0,
    val pmDecMasPerYr: Double = 0.0,
    val hr: Int = 0,
    val designation: String = "",
)

/**
 * The brightest stars, for orientation on the sky chart and for aligning a phone compass by hand.
 *
 * Data: Yale Bright Star Catalogue, 5th revised edition (Hoffleit & Warren 1991, CDS V/50); see
 * docs/science.md for provenance, selection and licence note.
 *
 * Model: catalogue J2000 position + linear proper motion -> IAU 1976 precession to the mean
 * equator and equinox of date -> rotated to the Earth-fixed frame with GMST (as for TEME) ->
 * observer's azimuth/elevation. Neglected: nutation (below 0.004 deg after the GMST step), annual
 * aberration (up to 0.0057 deg), parallax, refraction. Measured against Skyfield: docs/science.md.
 */
object BrightStars {
    /** The 58 stars with V <= 2.10, brightest first. */
    val stars: List<Star> = BRIGHT_STAR_DATA

    private const val DEG = Math.PI / 180.0
    private const val ARCSEC = DEG / 3600.0

    /**
     * Unit vector towards [star] in the mean equator and equinox of date at [at] (used as
     * TEME-compatible, like [SunModel.positionEciKm]).
     */
    fun directionOfDate(star: Star, at: Instant): Vec3 {
        val t = Frames.centuriesSinceJ2000(at, Ephem.TT_MINUS_UTC_S)
        val years = t * 100.0
        // linear proper motion from epoch J2000.0
        val dec = (star.decJ2000Deg + star.pmDecMasPerYr * years / 3.6e6) * DEG
        val cosDec0 = cos(star.decJ2000Deg * DEG)
        val dRaDeg = if (cosDec0 > 1.0e-6) star.pmRaCosDecMasPerYr * years / 3.6e6 / cosDec0 else 0.0
        val ra = (star.raJ2000Deg + dRaDeg) * DEG
        val x = cos(dec) * cos(ra)
        val y = cos(dec) * sin(ra)
        val z = sin(dec)
        // IAU 1976 precession angles (Lieske et al. 1977), arcseconds, T from J2000.0
        val zeta = (2306.2181 * t + 0.30188 * t * t + 0.017998 * t * t * t) * ARCSEC
        val zz = (2306.2181 * t + 1.09468 * t * t + 0.018203 * t * t * t) * ARCSEC
        val theta = (2004.3109 * t - 0.42665 * t * t - 0.041833 * t * t * t) * ARCSEC
        // r_mod = R3(-z) R2(theta) R3(-zeta) r_j2000
        val cz = cos(zeta)
        val sz = sin(zeta)
        val x1 = cz * x - sz * y
        val y1 = sz * x + cz * y
        val ct = cos(theta)
        val st = sin(theta)
        val x2 = ct * x1 - st * z
        val z2 = st * x1 + ct * z
        val c3 = cos(zz)
        val s3 = sin(zz)
        return Vec3(c3 * x2 - s3 * y1, s3 * x2 + c3 * y1, z2)
    }

    /**
     * Azimuth (from true north, clockwise) and geometric elevation of [star] for [observer] at
     * [at]; the elevation is negative when the star is below the horizon. `null` when the observer
     * or the star's coordinates are not valid finite numbers.
     */
    fun direction(star: Star, observer: Geodetic, at: Instant): SkyDirection? {
        if (!observer.isValid()) return null
        if (!star.raJ2000Deg.isFinite() || !star.decJ2000Deg.isFinite() || kotlin.math.abs(star.decJ2000Deg) > 90.0) return null
        if (!star.pmRaCosDecMasPerYr.isFinite() || !star.pmDecMasPerYr.isFinite()) return null
        val ecef = Frames.temeToEcef(directionOfDate(star, at), at)
        return Topocentric.direction(Topocentric.rotateToEnu(observer, ecef))
    }

    /**
     * As [direction], in the shape of [LookAngles]. A star has no usable distance here:
     * [LookAngles.rangeKm] and [LookAngles.rangeRateKmS] are set to 0.0 and mean "not applicable".
     * Returns `null` under the same conditions as [direction]; stars below the horizon are
     * returned too (negative elevation).
     */
    fun look(star: Star, observer: Geodetic, at: Instant): LookAngles? {
        val d = direction(star, observer, at) ?: return null
        return LookAngles(d.azimuthDeg, d.elevationDeg, 0.0, 0.0)
    }
}
