package ark.spacetrace.sky

import ark.spacetrace.orbit.MoonModel
import ark.spacetrace.orbit.SunModel
import ark.spacetrace.orbit.Vec3
import java.time.Instant
import kotlin.math.cos
import kotlin.math.sin

/**
 * Phase of the Moon from the geocentric Sun and Moon vectors of `:orbit-core`
 * ([SunModel.positionEciKm], [MoonModel.positionEciKm]; both in the mean equator and equinox of
 * date, so they can be combined directly).
 *
 * Illuminated fraction. With `S` and `M` the geocentric positions of the Sun and the Moon, the
 * phase angle `i` is the angle AT THE MOON between the directions to the Sun (`S - M`) and to the
 * Earth (`-M`):
 *
 *     cos i = ((S - M) . (-M)) / (|S - M| |M|)          k = (1 + cos i) / 2
 *
 * `k` is the lit share of the disc (Meeus, "Astronomical Algorithms", 2nd ed., eq. 48.1). It is
 * geocentric: from a place on the surface the phase angle differs by up to the Moon's parallax
 * (about 1 deg), the fraction therefore by less than 0.01.
 *
 * Waxing. The Moon is waxing while its ecliptic longitude is 0..180 deg ahead (east) of the Sun's.
 * With `P` the north pole of the ecliptic of date, that is `(S x M) . P > 0`. In the equatorial
 * frame of date `P = (0, -sin eps, cos eps)`, `eps` = mean obliquity, the same expression
 * `:orbit-core` uses (23.439291 deg - 0.0130042 deg T; Vallado 2013, Algorithm 29).
 *
 * Accuracy follows the Moon model (0.3 deg in longitude): the fraction is good to about 0.003 and
 * the instant of new or full moon to about 40 minutes. Measured values are in docs/sky.md.
 */
internal object MoonPhase {
    private const val DEG = Math.PI / 180.0
    private const val J2000_UNIX_S = 946_728_000L // 2000-01-01T12:00:00Z
    private const val TT_MINUS_UTC_S = 69.184     // as orbit-core (32.184 s + 37 leap seconds)

    /** Lit share of the Moon's disc, 0..1, or `null` when the vectors are not usable. */
    fun illuminatedFraction(sunEciKm: Vec3, moonEciKm: Vec3): Double? {
        if (!sunEciKm.isFinite() || !moonEciKm.isFinite()) return null
        val moonToSun = sunEciKm - moonEciKm
        val moonToEarth = -moonEciKm
        val denominator = moonToSun.norm() * moonToEarth.norm()
        if (!(denominator > 0.0) || !denominator.isFinite()) return null
        val cosPhase = ((moonToSun dot moonToEarth) / denominator).coerceIn(-1.0, 1.0)
        return (0.5 * (1.0 + cosPhase)).coerceIn(0.0, 1.0)
    }

    /** True while the Moon is east of the Sun in ecliptic longitude (new -> full); `null` when not computable. */
    fun waxing(sunEciKm: Vec3, moonEciKm: Vec3, at: Instant): Boolean? {
        if (!sunEciKm.isFinite() || !moonEciKm.isFinite()) return null
        val side = (sunEciKm cross moonEciKm) dot eclipticPoleOfDate(at)
        return if (side.isFinite()) side > 0.0 else null
    }

    /** Unit vector to the north pole of the ecliptic, in the mean equator and equinox of date. */
    fun eclipticPoleOfDate(at: Instant): Vec3 {
        val seconds = (at.epochSecond - J2000_UNIX_S).toDouble() + at.nano * 1.0e-9 + TT_MINUS_UTC_S
        val t = seconds / 86400.0 / 36525.0 // Julian centuries of TT from J2000.0
        val obliquity = (23.439291 - 0.0130042 * t) * DEG
        return Vec3(0.0, -sin(obliquity), cos(obliquity))
    }

    /** (illuminated fraction, waxing) at [at], or `null` when not computable. */
    fun at(at: Instant): Pair<Double, Boolean>? {
        val sun = SunModel.positionEciKm(at)
        val moon = MoonModel.positionEciKm(at)
        val k = illuminatedFraction(sun, moon) ?: return null
        val w = waxing(sun, moon, at) ?: return null
        return Pair(k, w)
    }
}
