package ark.spacetrace.orbit

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Broad orbit families for labelling. Thresholds are conventions chosen for this app and are
 * documented on [OrbitFacts.family] and in docs/science.md.
 */
enum class OrbitFamily {
    /** Low Earth orbit: near-circular, mean altitude up to 2000 km. */
    LEO,
    /** Medium Earth orbit: near-circular, between LEO and the geosynchronous band. */
    MEO,
    /** Geostationary: geosynchronous period, near-circular AND near-equatorial; hangs at one place in the sky. */
    GEO,
    /**
     * Geosynchronous but NOT geostationary: one revolution per sidereal day, but inclined and/or
     * slightly eccentric, so it traces a daily figure in the sky instead of standing still.
     */
    GSO_INCLINED,
    /** Highly eccentric orbit (e >= 0.25), e.g. Molniya, GTO. */
    HEO,
    /** Anything else (e.g. near-circular orbits above the geosynchronous band), or invalid elements. */
    UNKNOWN,
}

/** Orbit facts derived from the mean elements. `null`-free only for valid elements, see each function. */
data class OrbitSummary(
    val family: OrbitFamily,
    /** Period [minutes], see [OrbitFacts.periodMinutes]. */
    val periodMinutes: Double,
    /** Perigee altitude [km] above a 6378.135 km sphere, see [OrbitFacts.perigeeApogeeKm]. */
    val perigeeAltitudeKm: Double,
    /** Apogee altitude [km] above a 6378.135 km sphere. */
    val apogeeAltitudeKm: Double,
    /** Semi-major axis [km] of SGP4's mean orbit. */
    val semiMajorAxisKm: Double,
    /** True when SGP4 treats the object with its deep-space branch (period >= 225 min). */
    val isDeepSpace: Boolean,
)

/**
 * Orbit facts derived from GP mean elements alone (no propagation).
 *
 * All quantities use SGP4's own definitions: the mean motion is first "un-Kozai'd" exactly as the
 * reference code's `initl` does, and lengths use the WGS-72 constants SGP4 runs on. These are
 * properties of the MEAN orbit; the instantaneous altitude of the object differs by up to a few
 * tens of km (use [ObjectState] for that).
 */
object OrbitFacts {
    // WGS-72, as getgravconst(wgs72) in the reference code
    private const val MU = 398600.8           // km^3/s^2
    private const val RE = 6378.135           // km
    private const val J2 = 0.001082616
    private const val PI = 3.14159265358979323846
    private const val XPDOTP = 1440.0 / (2.0 * PI)

    /** Semi-major-axis altitude at or below which an orbit is LEO [km]. */
    const val LEO_MAX_ALTITUDE_KM: Double = 2000.0
    /** Eccentricity at or above which an orbit is HEO. */
    const val HEO_MIN_ECCENTRICITY: Double = 0.25
    /** Half-width of the geosynchronous period band, as a fraction of the sidereal day (1 %). */
    const val GEOSYNC_PERIOD_TOLERANCE: Double = 0.01
    /** Largest eccentricity still called geostationary. */
    const val GEO_MAX_ECCENTRICITY: Double = 0.02
    /** Largest inclination still called geostationary [deg]. */
    const val GEO_MAX_INCLINATION_DEG: Double = 3.0
    /** Period at which SGP4 switches to its deep-space branch [minutes]. */
    const val DEEP_SPACE_PERIOD_MINUTES: Double = 225.0

    /**
     * Un-Kozai'd (Brouwer) mean motion [rad/min], the same statements as `initl` in the reference
     * code. `null` when the elements are not valid.
     */
    internal fun noUnkozaiRadPerMin(e: GpElements): Double? {
        if (GpValidation.check(e) != null) return null
        val xke = 60.0 / sqrt(RE * RE * RE / MU)
        val noKozai = e.meanMotionRevPerDay / XPDOTP
        val ecco = e.eccentricity
        val eccsq = ecco * ecco
        val omeosq = 1.0 - eccsq
        val rteosq = sqrt(omeosq)
        val cosio = cos(e.inclinationDeg * (PI / 180.0))
        val cosio2 = cosio * cosio
        val ak = (xke / noKozai).pow(2.0 / 3.0)
        val d1 = 0.75 * J2 * (3.0 * cosio2 - 1.0) / (rteosq * omeosq)
        var del = d1 / (ak * ak)
        val adel = ak * (1.0 - del * del - del * (1.0 / 3.0 + 134.0 * del * del / 81.0))
        del = d1 / (adel * adel)
        val n = noKozai / (1.0 + del)
        return if (n.isFinite() && n > 0.0) n else null
    }

    /** Everything at once, or `null` when [e] is not a valid element set ([GpValidation.check]). Never throws. */
    fun summary(e: GpElements): OrbitSummary? {
        val n = noUnkozaiRadPerMin(e) ?: return null
        val period = 2.0 * PI / n
        val xke = 60.0 / sqrt(RE * RE * RE / MU)
        val aKm = (xke / n).pow(2.0 / 3.0) * RE
        val perigee = aKm * (1.0 - e.eccentricity) - RE
        val apogee = aKm * (1.0 + e.eccentricity) - RE
        if (!period.isFinite() || !aKm.isFinite()) return null
        return OrbitSummary(classify(e, period, aKm), period, perigee, apogee, aKm, period >= DEEP_SPACE_PERIOD_MINUTES)
    }

    private fun classify(e: GpElements, periodMin: Double, aKm: Double): OrbitFamily {
        val sidereal = Earth.SIDEREAL_DAY_MINUTES
        val geosync = abs(periodMin - sidereal) <= GEOSYNC_PERIOD_TOLERANCE * sidereal
        // inclination folded into 0..180
        var inc = abs(e.inclinationDeg) % 360.0
        if (inc > 180.0) inc = 360.0 - inc
        return when {
            geosync && e.eccentricity <= GEO_MAX_ECCENTRICITY && inc <= GEO_MAX_INCLINATION_DEG -> OrbitFamily.GEO
            geosync && e.eccentricity < HEO_MIN_ECCENTRICITY -> OrbitFamily.GSO_INCLINED
            e.eccentricity >= HEO_MIN_ECCENTRICITY -> OrbitFamily.HEO
            aKm - RE <= LEO_MAX_ALTITUDE_KM -> OrbitFamily.LEO
            periodMin < sidereal -> OrbitFamily.MEO
            else -> OrbitFamily.UNKNOWN
        }
    }

    /**
     * Orbit family of [e]; [OrbitFamily.UNKNOWN] for invalid elements. Rules, in this order
     * (P = [periodMinutes], sidereal day = 1436.07 min, e = eccentricity, i = inclination):
     *
     *  1. |P - 1436.07| <= 1 % and e <= 0.02 and i <= 3 deg            -> GEO (geostationary)
     *  2. |P - 1436.07| <= 1 % and e < 0.25                            -> GSO_INCLINED (geosynchronous, not stationary)
     *  3. e >= 0.25                                                    -> HEO
     *  4. semi-major axis - 6378.135 km <= 2000 km                     -> LEO
     *  5. P below the geosynchronous band                              -> MEO
     *  6. otherwise (near-circular, above the band)                    -> UNKNOWN
     */
    fun family(e: GpElements): OrbitFamily = summary(e)?.family ?: OrbitFamily.UNKNOWN

    /**
     * Orbital period [minutes] as SGP4 defines it: 2*pi / n0'' with the un-Kozai'd mean motion
     * (equal to [Sgp4Propagator.periodMinutes]); within 0.2 % of 1440 / MEAN_MOTION.
     *
     * @throws IllegalArgumentException for an invalid element set; use [summary] to avoid exceptions.
     */
    fun periodMinutes(e: GpElements): Double =
        requireNotNull(summary(e)) { "invalid element set: ${GpValidation.check(e)?.detail}" }.periodMinutes

    /**
     * (perigee altitude, apogee altitude) [km] of the mean orbit above a sphere of SGP4's Earth
     * radius 6378.135 km: a(1 -/+ e) - 6378.135. The perigee value can be negative for a decaying
     * or bogus element set.
     *
     * @throws IllegalArgumentException for an invalid element set; use [summary] to avoid exceptions.
     */
    fun perigeeApogeeKm(e: GpElements): Pair<Double, Double> {
        val s = requireNotNull(summary(e)) { "invalid element set: ${GpValidation.check(e)?.detail}" }
        return Pair(s.perigeeAltitudeKm, s.apogeeAltitudeKm)
    }
}
