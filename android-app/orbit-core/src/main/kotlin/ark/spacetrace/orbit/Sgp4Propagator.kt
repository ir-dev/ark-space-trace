package ark.spacetrace.orbit

import ark.spacetrace.orbit.sgp4.ElsetRec
import ark.spacetrace.orbit.sgp4.GravConstType
import ark.spacetrace.orbit.sgp4.Sgp4Funcs
import ark.spacetrace.orbit.sgp4.Sgp4Scratch
import java.time.Instant

/** Result of building a propagator from an element set. */
sealed interface Sgp4Init {
    data class Ok(val propagator: Sgp4Propagator) : Sgp4Init
    data class Rejected(val reason: ElementProblem, val detail: String) : Sgp4Init
}

/** Result of one propagation. */
sealed interface StateResult {
    /** TEME position [km] and velocity [km/s] at [at]. All six numbers are finite. */
    data class Ok(val at: Instant, val positionTemeKm: Vec3, val velocityTemeKmS: Vec3) : StateResult
    data class Failed(val at: Instant, val error: Sgp4Error) : StateResult
}

/**
 * Why SGP4 produced no state. The first six are the error codes of the reference implementation
 * (Vallado et al., SGP4.cpp), [code] 1 to 6.
 */
enum class Sgp4Error(
    /** The reference implementation's `satrec.error` value, or 0 for the two errors that are not reference codes. */
    val code: Int,
) {
    /** 1: mean eccentricity >= 1.0 or < -0.001 after drag. */
    MEAN_ELEMENTS(1),
    /** 2: mean motion <= 0. */
    MEAN_MOTION(2),
    /** 3: perturbed eccentricity < 0 or > 1 (deep space, after lunar-solar periodics). */
    PERTURBED_ELEMENTS(3),
    /** 4: semi-latus rectum < 0. */
    SEMI_LATUS_RECTUM(4),
    /**
     * 5: epoch elements are sub-orbital. Listed for completeness: the 2021 reference code no longer
     * raises it (its check is commented out there), so neither does this port.
     */
    SUBORBITAL_EPOCH(5),
    /** 6: the computed radius is below one Earth radius: the object has decayed. */
    DECAYED(6),
    /** Not a reference code: the arithmetic produced a NaN or an infinity, or the time was not finite. */
    NON_FINITE(0),
    /**
     * Not a reference code: the time is more than [Sgp4Propagator.MAX_ABS_MINUTES] (100 years) from
     * the element epoch. Such a request is refused before any arithmetic: it has no physical meaning
     * for a GP element set, and SGP4's deep-space resonance integrator walks from the epoch in
     * 720-minute steps, so its cost grows with the distance from the epoch.
     */
    TIME_OUT_OF_RANGE(0),
    ;

    companion object {
        /** Maps a reference error code 1..6; any other value gives [NON_FINITE]. */
        fun fromCode(code: Int): Sgp4Error = when (code) {
            1 -> MEAN_ELEMENTS
            2 -> MEAN_MOTION
            3 -> PERTURBED_ELEMENTS
            4 -> SEMI_LATUS_RECTUM
            5 -> SUBORBITAL_EPOCH
            6 -> DECAYED
            else -> NON_FINITE
        }
    }
}

/**
 * SGP4/SDP4 propagator for one GP element set: a faithful port of the official reference code
 * (Vallado, Crawford, Hujsak, Kelso, "Revisiting Spacetrack Report #3", AIAA 2006-6753; see
 * `ark.spacetrace.orbit.sgp4`), initialised directly from numeric OMM fields, never from TLE text.
 *
 * Gravity model: WGS-72, as required to match USSF GP data. Results are TEME (true equator, mean
 * equinox of date) position [km] and velocity [km/s].
 *
 * Immutable after creation and safe for concurrent [propagate] calls from several threads.
 */
class Sgp4Propagator private constructor(
    /** The element set this propagator was built from. */
    val elements: GpElements,
    private val satrec: ElsetRec,
    /** The operation mode it was built with: 'a' (AFSPC, default) or 'i' (improved). */
    val opsMode: Char,
) {
    /** True when SGP4 uses its deep-space (SDP4) branch: period >= 225 minutes. */
    val isDeepSpace: Boolean = satrec.method == 'd'

    /**
     * Orbital period [minutes] as SGP4 defines it: 2*pi / n0'', with n0'' the un-Kozai'd (Brouwer)
     * mean motion. It differs from 1440 / MEAN_MOTION by less than 0.2 %.
     */
    val periodMinutes: Double = 2.0 * Math.PI / satrec.no_unkozai

    /**
     * Resonance class SGP4 chose: 0 none, 1 one-day (geosynchronous), 2 half-day (Molniya-like,
     * e >= 0.5). Informational.
     */
    val resonance: Int = satrec.irez

    /** Minutes from the element epoch to [at] (negative before the epoch). */
    fun minutesSinceEpoch(at: Instant): Double {
        val e = elements.epoch
        val dSec = at.epochSecond - e.epochSecond
        val dNano = at.nano - e.nano
        return (dSec.toDouble() + dNano * 1.0e-9) / 60.0
    }

    /** TEME state at [at] (UTC). */
    fun propagate(at: Instant): StateResult = propagateAt(at, minutesSinceEpoch(at))

    /**
     * TEME state at [minutesSinceEpoch] minutes after the element epoch (negative = before).
     * The result's `at` is the epoch plus that many minutes, rounded to the nanosecond.
     */
    fun propagateMinutes(minutesSinceEpoch: Double): StateResult {
        val at = if (minutesSinceEpoch.isFinite() && kotlin.math.abs(minutesSinceEpoch) < MAX_MINUTES) {
            elements.epoch.plusNanos(Math.round(minutesSinceEpoch * 6.0e10))
        } else {
            elements.epoch
        }
        return propagateAt(at, minutesSinceEpoch)
    }

    private fun propagateAt(at: Instant, minutes: Double): StateResult {
        val out = DoubleArray(6)
        val err = propagateInto(minutes, out, 0, withVelocity = true)
        if (err != null) return StateResult.Failed(at, err)
        return StateResult.Ok(at, Vec3(out[0], out[1], out[2]), Vec3(out[3], out[4], out[5]))
    }

    /**
     * Bulk path: writes the TEME position [km] to `out[offset..offset+2]` and, when [withVelocity],
     * the TEME velocity [km/s] to `out[offset+3..offset+5]`.
     *
     * Returns `null` on success. On an error nothing is written and the error is returned (times
     * farther than [MAX_ABS_MINUTES] from the epoch give [Sgp4Error.TIME_OUT_OF_RANGE]); the
     * caller must check it. Allocation-free for near-Earth objects; for deep-space objects pass a
     * [scratch] (one per thread, reusable across propagators) to stay allocation-free.
     *
     * @param minutesSinceEpoch minutes after the element epoch, see [minutesSinceEpoch].
     */
    fun propagateInto(
        minutesSinceEpoch: Double,
        out: DoubleArray,
        offset: Int,
        withVelocity: Boolean = false,
        scratch: Sgp4Scratch? = null,
    ): Sgp4Error? {
        if (!minutesSinceEpoch.isFinite()) return Sgp4Error.NON_FINITE
        if (kotlin.math.abs(minutesSinceEpoch) > MAX_ABS_MINUTES) return Sgp4Error.TIME_OUT_OF_RANGE
        val need = if (withVelocity) 6 else 3
        require(offset >= 0 && offset + need <= out.size) { "out needs $need doubles from offset $offset" }
        // The kernel writes only when its error code is 0, but extreme inputs could still yield a
        // NaN on that path: check, and put the caller's values back if so.
        val s0 = out[offset]
        val s1 = out[offset + 1]
        val s2 = out[offset + 2]
        val s3 = if (withVelocity) out[offset + 3] else 0.0
        val s4 = if (withVelocity) out[offset + 4] else 0.0
        val s5 = if (withVelocity) out[offset + 5] else 0.0
        val code = Sgp4Funcs.sgp4(satrec, minutesSinceEpoch, out, offset, if (withVelocity) out else null, offset + 3, scratch)
        if (code != 0) return Sgp4Error.fromCode(code)
        var finite = out[offset].isFinite() && out[offset + 1].isFinite() && out[offset + 2].isFinite()
        if (finite && withVelocity) {
            finite = out[offset + 3].isFinite() && out[offset + 4].isFinite() && out[offset + 5].isFinite()
        }
        if (!finite) {
            out[offset] = s0
            out[offset + 1] = s1
            out[offset + 2] = s2
            if (withVelocity) {
                out[offset + 3] = s3
                out[offset + 4] = s4
                out[offset + 5] = s5
            }
            return Sgp4Error.NON_FINITE
        }
        return null
    }

    companion object {
        private const val MAX_MINUTES = 1.0e11 // ~190 000 years: keeps Instant arithmetic in range

        /**
         * Largest |time - epoch| [minutes] this class evaluates: 100 Julian years. Beyond it every
         * propagation returns [Sgp4Error.TIME_OUT_OF_RANGE]. This is a guard against runaway input,
         * far outside the days-to-weeks span GP elements are meaningful for ([PropagationBounds]).
         */
        const val MAX_ABS_MINUTES: Double = 100.0 * 365.25 * 1440.0

        private const val PI = 3.14159265358979323846
        // Unit conversions exactly as twoline2rv in the reference code.
        private const val DEG2RAD = PI / 180.0         //   0.0174532925199433
        private const val XPDOTP = 1440.0 / (2.0 * PI) // 229.1831180523293

        /** Days from 1949 December 31 00:00 UT ("1950 January 0.0", SGP4's time origin) to 1970-01-01. */
        private const val DAYS_1950_TO_UNIX = 7306L

        /**
         * SGP4 epoch argument: days since 1949 December 31 00:00 UTC. Whole days and the day
         * fraction are combined in one double of magnitude ~3e4, which resolves 0.3 microseconds.
         */
        internal fun epochDaysSince1950(epoch: Instant): Double {
            val days = Math.floorDiv(epoch.epochSecond, 86400L) + DAYS_1950_TO_UNIX
            val secOfDay = Math.floorMod(epoch.epochSecond, 86400L)
            return days.toDouble() + (secOfDay.toDouble() + epoch.nano * 1.0e-9) / 86400.0
        }

        /**
         * Validates [elements] and initialises SGP4 from the numeric fields (WGS-72).
         *
         * @param opsMode 'a' = AFSPC mode (default, recommended by CelesTrak to match USSF data),
         *   'i' = "improved" mode of the reference code.
         * @throws IllegalArgumentException for any other [opsMode] (a programming error, not a data error).
         */
        fun create(elements: GpElements, opsMode: Char = 'a'): Sgp4Init {
            require(opsMode == 'a' || opsMode == 'i') { "opsMode must be 'a' or 'i'" }
            GpValidation.check(elements)?.let { return Sgp4Init.Rejected(it.reason, it.detail) }

            val satrec = ElsetRec()
            // ---- find no, ndot, nddot ----  (as twoline2rv; ndot and nddot are stored, not used)
            val noKozai = elements.meanMotionRevPerDay / XPDOTP //* rad/min
            val ndot = elements.meanMotionDot / (XPDOTP * 1440.0) //* ? * minperday
            val nddot = elements.meanMotionDdot / (XPDOTP * 1440.0 * 1440)
            // ---- find standard orbital elements ----
            val inclo = elements.inclinationDeg * DEG2RAD
            val nodeo = elements.raanDeg * DEG2RAD
            val argpo = elements.argOfPericenterDeg * DEG2RAD
            val mo = elements.meanAnomalyDeg * DEG2RAD

            val initCode = Sgp4Funcs.sgp4init(
                GravConstType.WGS72, opsMode, elements.catalogId, epochDaysSince1950(elements.epoch),
                elements.bstar, ndot, nddot, elements.eccentricity, argpo, inclo, mo, noKozai, nodeo, satrec,
            )
            if (!satrec.no_unkozai.isFinite() || satrec.no_unkozai <= 0.0 || !satrec.a.isFinite()) {
                return Sgp4Init.Rejected(ElementProblem.INIT_FAILED, "SGP4 initialisation gave no usable mean motion")
            }
            if (initCode != 0) {
                return Sgp4Init.Rejected(
                    ElementProblem.INIT_FAILED,
                    "SGP4 cannot produce a state at the element epoch: ${Sgp4Error.fromCode(initCode)} (code $initCode)",
                )
            }
            val p = Sgp4Propagator(elements, satrec, opsMode)
            // One more guard: the state at epoch must be finite.
            if (p.propagateMinutes(0.0) !is StateResult.Ok) {
                return Sgp4Init.Rejected(ElementProblem.INIT_FAILED, "SGP4 state at the element epoch is not finite")
            }
            return Sgp4Init.Ok(p)
        }
    }
}
