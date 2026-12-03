package ark.spacetrace.pose

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * World Magnetic Model 2025 (WMM2025), valid 2025.0 to 2030.0.
 *
 * Implemented from section 1.2 "Relevant model equations" of the official technical report
 * (NOAA/NCEI and BGS, *The US/UK World Magnetic Model for 2025-2030*), equation numbers below
 * refer to that report, with the coefficients of the official `WMM.COF` file embedded digit for
 * digit in [Wmm2025Coefficients]. Degree and order 12, Schmidt semi-normalised associated
 * Legendre functions, geodetic to geocentric conversion on the WGS 84 ellipsoid, linear secular
 * variation. Validated against every official test value (see `Wmm2025Test`, docs/pose.md).
 *
 * The app uses [Field.declinationDeg] to turn the compass's magnetic north into true north and
 * [Field.totalNt] as the expected field strength for [CompassCheck].
 *
 * Two places where this code is written differently from the printed equations, with the same
 * result (both are checked by tests against the printed form):
 * * Equations (11) and (16) divide by `cos(latitude')` and so cannot be evaluated at the
 *   geographic poles. Here `P(n,m)`, `P(n,m) / cos` and `dP(n,m)/dlatitude'` are each built by
 *   their own recursion, none of which divides by `cos`; the values are finite everywhere.
 * * Equation (15) is printed with `- hdot sin(m lambda)`; it must read `+`, as in equation (12)
 *   of which it is the time derivative. The official Zdot test values confirm the `+`.
 */
object Wmm2025 {

    /**
     * Magnetic field vector at a point, in the local geodetic frame.
     *
     * @property northNt X: northward component, nT.
     * @property eastNt Y: eastward component, nT.
     * @property downNt Z: downward component, nT (positive in the northern hemisphere).
     * @property horizontalNt H = sqrt(X^2 + Y^2).
     * @property totalNt F = sqrt(H^2 + Z^2).
     * @property inclinationDeg I = atan2(Z, H): dip below horizontal, -90..90, positive down.
     * @property declinationDeg D = atan2(Y, X): angle from true north **clockwise (east positive)**
     *   to magnetic north, -180..180. Check [declinationReliability] before using it.
     */
    data class Field(
        val northNt: Double,
        val eastNt: Double,
        val downNt: Double,
        val horizontalNt: Double,
        val totalNt: Double,
        val inclinationDeg: Double,
        val declinationDeg: Double,
    )

    /** Yearly change of each [Field] element (the model's secular variation; constant over the model's life for X, Y, Z). */
    data class SecularVariation(
        val northNtPerYear: Double,
        val eastNtPerYear: Double,
        val downNtPerYear: Double,
        val horizontalNtPerYear: Double,
        val totalNtPerYear: Double,
        val inclinationDegPerYear: Double,
        val declinationDegPerYear: Double,
    )

    enum class Validity {
        VALID,

        /** Date outside 2025.0 <= t < 2030.0: the field is still computed (linear extrapolation), but flagged. */
        OUTSIDE_MODEL_EPOCH,
    }

    /** Whether a declination from this model is fit to steer a compass by. */
    enum class DeclinationReliability {
        OK,

        /** Horizontal intensity below 6000 nT: the model's "Caution Zone" around a magnetic pole; compass accuracy is degraded. */
        CAUTION_ZONE,

        /** Horizontal intensity below 2000 nT: the model's "Blackout Zone"; "compasses cannot be trusted". */
        BLACKOUT_ZONE,

        /**
         * Within [POLE_GUARD_DEG] of a geographic pole. "North" is not a direction there, so
         * declination is not defined. The number returned by [field] is finite and is measured
         * against the meridian of the longitude that was passed in; it must not be used.
         */
        UNDEFINED_AT_GEOGRAPHIC_POLE,
    }

    const val EPOCH: Double = Wmm2025Coefficients.EPOCH
    const val VALID_FROM: Double = 2025.0
    const val VALID_UNTIL: Double = 2030.0

    /** Blackout Zone / Caution Zone limits on horizontal intensity (report section 1.8). */
    const val BLACKOUT_ZONE_MAX_HORIZONTAL_NT: Double = 2000.0
    const val CAUTION_ZONE_MAX_HORIZONTAL_NT: Double = 6000.0

    /** Latitudes closer than this to +-90 are reported as [DeclinationReliability.UNDEFINED_AT_GEOGRAPHIC_POLE] (0.1 deg ~ 11 km). */
    const val POLE_GUARD_DEG: Double = 0.1

    // WGS 84 ellipsoid, equation (8), and the geomagnetic reference radius of equation (4).
    private const val WGS84_A_M = 6378137.0
    private const val WGS84_INV_F = 298.257223563
    private const val REFERENCE_RADIUS_M = 6371200.0

    private const val N_MAX = Wmm2025Coefficients.MAX_DEGREE

    /**
     * The model field at a geodetic position and date.
     *
     * @param latitudeDeg geodetic latitude, -90..90 (WGS 84).
     * @param longitudeDeg longitude, east positive; any value (wrapped by the trigonometry).
     * @param heightKmAboveEllipsoid height above the WGS 84 ellipsoid in km. Height above sea
     *   level is close enough ("of the order of 1 nT or less"). The model is specified from 1 km
     *   below to 850 km above the ellipsoid; other heights are computed without a flag.
     * @param decimalYear date as a decimal year, e.g. from [decimalYear].
     * @throws IllegalArgumentException when an argument is not finite or the latitude is outside -90..90.
     */
    fun field(
        latitudeDeg: Double,
        longitudeDeg: Double,
        heightKmAboveEllipsoid: Double,
        decimalYear: Double,
    ): Pair<Field, Validity> {
        val geometry = Geometry.of(latitudeDeg, longitudeDeg, heightKmAboveEllipsoid)
        require(decimalYear.isFinite()) { "decimalYear must be finite" }
        val dt = decimalYear - EPOCH
        val c = Wmm2025Coefficients
        // Equation (9): coefficients at the requested date.
        val g = DoubleArray(c.G.size) { c.G[it] + dt * c.G_DOT[it] }
        val h = DoubleArray(c.H.size) { c.H[it] + dt * c.H_DOT[it] }
        val v = geometry.synthesize(g, h)
        val validity = if (decimalYear >= VALID_FROM && decimalYear < VALID_UNTIL) Validity.VALID else Validity.OUTSIDE_MODEL_EPOCH
        return Pair(elements(v), validity)
    }

    /**
     * Yearly change of the field elements at a position and date, equations (13)-(15), (18), (20).
     * Where the horizontal (or total) intensity is exactly zero the angular rates have no meaning
     * and are returned as 0.
     */
    fun secularVariation(
        latitudeDeg: Double,
        longitudeDeg: Double,
        heightKmAboveEllipsoid: Double,
        decimalYear: Double,
    ): SecularVariation {
        val f = field(latitudeDeg, longitudeDeg, heightKmAboveEllipsoid, decimalYear).first
        val geometry = Geometry.of(latitudeDeg, longitudeDeg, heightKmAboveEllipsoid)
        val d = geometry.synthesize(Wmm2025Coefficients.G_DOT, Wmm2025Coefficients.H_DOT)
        val x = f.northNt
        val y = f.eastNt
        val z = f.downNt
        val hh = f.horizontalNt
        val ff = f.totalNt
        // Equation (20).
        val hDot = if (hh > 0.0) (x * d.x + y * d.y) / hh else 0.0
        val fDot = if (ff > 0.0) (x * d.x + y * d.y + z * d.z) / ff else 0.0
        val iDot = if (ff > 0.0) (hh * d.z - z * hDot) / (ff * ff) else 0.0
        val dDot = if (hh > 0.0) (x * d.y - y * d.x) / (hh * hh) else 0.0
        return SecularVariation(d.x, d.y, d.z, hDot, fDot, iDot * Angles.RAD_TO_DEG, dDot * Angles.RAD_TO_DEG)
    }

    /** Decimal year of a UTC instant: year + (time since 1 January 00:00 UTC) / (length of that year). */
    fun decimalYear(at: Instant): Double {
        val year = at.atOffset(ZoneOffset.UTC).year
        val start = LocalDate.of(year, 1, 1).atStartOfDay().toInstant(ZoneOffset.UTC)
        val end = LocalDate.of(year + 1, 1, 1).atStartOfDay().toInstant(ZoneOffset.UTC)
        val elapsed = (at.epochSecond - start.epochSecond) + at.nano / 1e9
        return year + elapsed / (end.epochSecond - start.epochSecond).toDouble()
    }

    /** Whether [field]'s declination at [latitudeDeg] is usable; the pole test comes first, then the model's zones. */
    fun declinationReliability(latitudeDeg: Double, field: Field): DeclinationReliability = when {
        abs(latitudeDeg) > 90.0 - POLE_GUARD_DEG -> DeclinationReliability.UNDEFINED_AT_GEOGRAPHIC_POLE
        field.horizontalNt < BLACKOUT_ZONE_MAX_HORIZONTAL_NT -> DeclinationReliability.BLACKOUT_ZONE
        field.horizontalNt < CAUTION_ZONE_MAX_HORIZONTAL_NT -> DeclinationReliability.CAUTION_ZONE
        else -> DeclinationReliability.OK
    }

    /**
     * The model's own one-sigma declination uncertainty in degrees for a horizontal intensity,
     * equation (43): `sqrt(0.26^2 + (5417 / H)^2)`. About 0.3 degrees over most of the inhabited
     * world, growing without bound towards the magnetic poles. It covers what the model leaves
     * out (crustal and disturbance fields), not anything a phone adds.
     */
    fun declinationUncertaintyDeg(horizontalNt: Double): Double {
        val r = 5417.0 / horizontalNt
        return sqrt(0.26 * 0.26 + r * r)
    }

    /** Equation (19). atan2 is 0 for (0, 0), so nothing here can produce NaN from finite input. */
    private fun elements(v: V3): Field {
        val hh = sqrt(v.x * v.x + v.y * v.y)
        val ff = sqrt(hh * hh + v.z * v.z)
        return Field(
            northNt = v.x,
            eastNt = v.y,
            downNt = v.z,
            horizontalNt = hh,
            totalNt = ff,
            inclinationDeg = atan2(v.z, hh) * Angles.RAD_TO_DEG,
            declinationDeg = atan2(v.y, v.x) * Angles.RAD_TO_DEG,
        )
    }

    /** Everything about a position that does not depend on the coefficients. */
    private class Geometry(
        val lonRad: Double,
        /** a / r. */
        val radiusRatio: Double,
        /** cos and sin of (geocentric latitude - geodetic latitude), for equation (17). */
        val cosPsi: Double,
        val sinPsi: Double,
        val legendre: SchmidtLegendre,
    ) {
        /**
         * Equations (10)-(12) followed by the rotation (17): (X, Y, Z) in nT for coefficient
         * arrays laid out like [Wmm2025Coefficients]. Called with (g, h) for the field and with
         * (gdot, hdot) for the secular variation, equations (13)-(15) and (18).
         */
        fun synthesize(g: DoubleArray, h: DoubleArray): V3 {
            val nn = Wmm2025Coefficients.N
            val mm = Wmm2025Coefficients.M
            val cosM = DoubleArray(N_MAX + 1) { cos(it * lonRad) }
            val sinM = DoubleArray(N_MAX + 1) { sin(it * lonRad) }
            // (a/r)^(n+2)
            val rr = DoubleArray(N_MAX + 1)
            rr[0] = radiusRatio * radiusRatio
            for (n in 1..N_MAX) rr[n] = rr[n - 1] * radiusRatio

            var xp = 0.0
            var yp = 0.0
            var zp = 0.0
            for (i in g.indices) {
                val n = nn[i]
                val m = mm[i]
                val k = SchmidtLegendre.index(n, m)
                val gc = g[i] * cosM[m] + h[i] * sinM[m]
                xp -= rr[n] * gc * legendre.dP[k]
                yp += rr[n] * m * (g[i] * sinM[m] - h[i] * cosM[m]) * legendre.pOverCos[k]
                zp -= (n + 1) * rr[n] * gc * legendre.p[k]
            }
            return V3(
                xp * cosPsi - zp * sinPsi,
                yp,
                xp * sinPsi + zp * cosPsi,
            )
        }

        companion object {
            fun of(latitudeDeg: Double, longitudeDeg: Double, heightKm: Double): Geometry {
                require(latitudeDeg.isFinite() && longitudeDeg.isFinite() && heightKm.isFinite()) { "position must be finite" }
                require(latitudeDeg >= -90.0 && latitudeDeg <= 90.0) { "latitude must be within -90..90, was $latitudeDeg" }
                val phi = latitudeDeg * Angles.DEG_TO_RAD
                val sinPhi = sin(phi)
                // cos(pi/2) evaluates to 6e-17, not 0: put the pole exactly on the axis.
                val cosPhi = if (abs(latitudeDeg) == 90.0) 0.0 else cos(phi)
                val hM = heightKm * 1000.0
                // Equations (7) and (8).
                val f = 1.0 / WGS84_INV_F
                val e2 = f * (2.0 - f)
                val rc = WGS84_A_M / sqrt(1.0 - e2 * sinPhi * sinPhi)
                val p = (rc + hM) * cosPhi
                val z = (rc * (1.0 - e2) + hM) * sinPhi
                val r = sqrt(p * p + z * z)
                val sinPhiC = z / r // sin of the geocentric latitude phi'
                val cosPhiC = p / r // cos of phi', >= 0
                return Geometry(
                    lonRad = longitudeDeg * Angles.DEG_TO_RAD,
                    radiusRatio = REFERENCE_RADIUS_M / r,
                    // cos(phi' - phi), sin(phi' - phi) by the angle-difference formulas: no asin needed.
                    cosPsi = cosPhiC * cosPhi + sinPhiC * sinPhi,
                    sinPsi = sinPhiC * cosPhi - cosPhiC * sinPhi,
                    legendre = SchmidtLegendre(sinPhiC, cosPhiC, N_MAX),
                )
            }
        }
    }
}

/**
 * Schmidt semi-normalised associated Legendre functions `P(n,m)(sin lat)` of equation (5) of the
 * WMM2025 report, for `0 <= m <= n <= maxDegree`, together with `P(n,m) / cos(lat)` (m >= 1) and
 * the latitude derivative `dP(n,m)/dlat`.
 *
 * Built by the standard recursions in `s = sin(lat)`, `c = cos(lat)`:
 * ```
 * P(0,0) = 1,  P(1,1) = c,  P(m,m) = sqrt((2m-1)/(2m)) * c * P(m-1,m-1)            (m >= 2)
 * P(n,m) = ((2n-1) * s * P(n-1,m) - sqrt((n-1)^2 - m^2) * P(n-2,m)) / sqrt(n^2 - m^2)   (n > m)
 * ```
 * Every `P(n,m)` with `m >= 1` carries a factor `c`; dividing the *seed* `P(1,1)` by `c` (giving 1)
 * and running the same recursions yields `P(n,m) / c` with no division, and differentiating the
 * recursions term by term (`ds/dlat = c`, `dc/dlat = -s`) yields the derivative. Nothing here is
 * singular at the poles. `SchmidtLegendreTest` checks all three against the defining equations
 * (5), (6) and (16) of the report.
 */
internal class SchmidtLegendre(sinLat: Double, cosLat: Double, val maxDegree: Int) {
    val p = DoubleArray(size(maxDegree))
    val pOverCos = DoubleArray(size(maxDegree))
    val dP = DoubleArray(size(maxDegree))

    init {
        val s = sinLat
        val c = cosLat
        p[index(0, 0)] = 1.0
        for (m in 0..maxDegree) {
            if (m == 1) {
                p[index(1, 1)] = c
                pOverCos[index(1, 1)] = 1.0
                dP[index(1, 1)] = -s
            } else if (m >= 2) {
                val k = sqrt((2.0 * m - 1.0) / (2.0 * m))
                val prev = index(m - 1, m - 1)
                p[index(m, m)] = k * c * p[prev]
                pOverCos[index(m, m)] = k * c * pOverCos[prev]
                dP[index(m, m)] = k * (c * dP[prev] - s * p[prev])
            }
            for (n in m + 1..maxDegree) {
                val a = (2.0 * n - 1.0)
                val b = sqrt(((n - 1.0) * (n - 1.0) - m.toDouble() * m))
                val d = sqrt((n.toDouble() * n - m.toDouble() * m))
                val i1 = index(n - 1, m)
                val has2 = n - 2 >= m
                val i2 = if (has2) index(n - 2, m) else 0
                val p2 = if (has2) p[i2] else 0.0
                val q2 = if (has2) pOverCos[i2] else 0.0
                val d2 = if (has2) dP[i2] else 0.0
                p[index(n, m)] = (a * s * p[i1] - b * p2) / d
                pOverCos[index(n, m)] = (a * s * pOverCos[i1] - b * q2) / d
                dP[index(n, m)] = (a * (s * dP[i1] + c * p[i1]) - b * d2) / d
            }
        }
    }

    companion object {
        /** Position of (n, m) in a triangular array that starts at (0, 0). */
        fun index(n: Int, m: Int): Int = n * (n + 1) / 2 + m
        fun size(maxDegree: Int): Int = (maxDegree + 1) * (maxDegree + 2) / 2
    }
}
