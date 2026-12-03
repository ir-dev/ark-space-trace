package ark.spacetrace.orbit

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/**
 * GP ("general perturbations") mean elements as delivered in an OMM message, already parsed.
 * Field names follow the CCSDS OMM keywords that CelesTrak and Space-Track publish.
 *
 * These are SGP4 *mean* elements in the TEME frame. They are only meaningful when propagated with
 * SGP4 ([Sgp4Propagator]); they are not osculating Keplerian elements.
 *
 * @property catalogId NORAD_CAT_ID. One to nine digits, so a `Long`; it never enters the mathematics.
 * @property epoch EPOCH, UTC. OMM gives microseconds; [Instant] keeps them exactly.
 * @property meanMotionRevPerDay MEAN_MOTION [rev/day] (Kozai mean motion, as in a TLE).
 * @property eccentricity ECCENTRICITY [-], valid range 0 <= e < 1.
 * @property inclinationDeg INCLINATION [deg].
 * @property raanDeg RA_OF_ASC_NODE [deg].
 * @property argOfPericenterDeg ARG_OF_PERICENTER [deg].
 * @property meanAnomalyDeg MEAN_ANOMALY [deg].
 * @property bstar BSTAR [1/Earth radii], the SGP4 drag term.
 * @property meanMotionDot MEAN_MOTION_DOT [rev/day^2]: the TLE "ndot/2" field. Carried, unused by SGP4.
 * @property meanMotionDdot MEAN_MOTION_DDOT [rev/day^3]: the TLE "nddot/6" field. Carried, unused by SGP4.
 * @property meanElementTheory MEAN_ELEMENT_THEORY; only "SGP4" is supported.
 * @property refFrame REF_FRAME; only "TEME" is supported.
 * @property timeSystem TIME_SYSTEM; only "UTC" is supported.
 * @property centerName CENTER_NAME; only "EARTH" is supported.
 * @property ephemerisType EPHEMERIS_TYPE; only 0 (or absent, `null`) is supported.
 */
data class GpElements(
    val catalogId: Long,
    val epoch: Instant,
    val meanMotionRevPerDay: Double,
    val eccentricity: Double,
    val inclinationDeg: Double,
    val raanDeg: Double,
    val argOfPericenterDeg: Double,
    val meanAnomalyDeg: Double,
    val bstar: Double,
    val meanMotionDot: Double,
    val meanMotionDdot: Double,
    val meanElementTheory: String = "SGP4",
    val refFrame: String = "TEME",
    val timeSystem: String = "UTC",
    val centerName: String = "EARTH",
    val ephemerisType: Int? = 0,
)

/** Why an element set cannot be used. */
enum class ElementProblem {
    /** MEAN_ELEMENT_THEORY is not "SGP4" (for example "SGP4-XP"). */
    UNSUPPORTED_THEORY,
    /** REF_FRAME is not "TEME". */
    UNSUPPORTED_FRAME,
    /** TIME_SYSTEM is not "UTC". */
    UNSUPPORTED_TIME_SYSTEM,
    /** CENTER_NAME is not "EARTH". */
    UNSUPPORTED_CENTER,
    /** EPHEMERIS_TYPE is given and is not 0. */
    UNSUPPORTED_EPHEMERIS_TYPE,
    /** ECCENTRICITY is outside 0 <= e < 1. */
    INVALID_ECCENTRICITY,
    /** MEAN_MOTION is not positive. */
    INVALID_MEAN_MOTION,
    /** A numeric field is NaN or infinite. */
    NON_FINITE_FIELD,
    /** SGP4 could not be initialised, or cannot produce a state at the element epoch itself. */
    INIT_FAILED,
}

/** A reason and a human-readable detail (English, for logs; not for children). */
data class ElementRejection(val reason: ElementProblem, val detail: String)

/** Checks an element set without building a propagator. */
object GpValidation {
    /**
     * Returns `null` when [e] passes every static check, else the first problem found. The order is:
     * theory, frame, time system, centre, ephemeris type, non-finite fields, eccentricity, mean motion.
     * [Sgp4Propagator.create] runs this and then also checks that SGP4 initialises.
     */
    fun check(e: GpElements): ElementRejection? {
        if (!e.meanElementTheory.trim().equals("SGP4", ignoreCase = true)) {
            return ElementRejection(
                ElementProblem.UNSUPPORTED_THEORY,
                "MEAN_ELEMENT_THEORY '${e.meanElementTheory}' is not supported; only SGP4 is",
            )
        }
        if (!e.refFrame.trim().equals("TEME", ignoreCase = true)) {
            return ElementRejection(ElementProblem.UNSUPPORTED_FRAME, "REF_FRAME '${e.refFrame}' is not supported; only TEME is")
        }
        if (!e.timeSystem.trim().equals("UTC", ignoreCase = true)) {
            return ElementRejection(
                ElementProblem.UNSUPPORTED_TIME_SYSTEM,
                "TIME_SYSTEM '${e.timeSystem}' is not supported; only UTC is",
            )
        }
        if (!e.centerName.trim().equals("EARTH", ignoreCase = true)) {
            return ElementRejection(ElementProblem.UNSUPPORTED_CENTER, "CENTER_NAME '${e.centerName}' is not supported; only EARTH is")
        }
        if (e.ephemerisType != null && e.ephemerisType != 0) {
            return ElementRejection(
                ElementProblem.UNSUPPORTED_EPHEMERIS_TYPE,
                "EPHEMERIS_TYPE ${e.ephemerisType} is not supported; only 0 (SGP4) is",
            )
        }
        val fields = arrayOf(
            "MEAN_MOTION" to e.meanMotionRevPerDay,
            "ECCENTRICITY" to e.eccentricity,
            "INCLINATION" to e.inclinationDeg,
            "RA_OF_ASC_NODE" to e.raanDeg,
            "ARG_OF_PERICENTER" to e.argOfPericenterDeg,
            "MEAN_ANOMALY" to e.meanAnomalyDeg,
            "BSTAR" to e.bstar,
            "MEAN_MOTION_DOT" to e.meanMotionDot,
            "MEAN_MOTION_DDOT" to e.meanMotionDdot,
        )
        for ((name, value) in fields) {
            if (!value.isFinite()) return ElementRejection(ElementProblem.NON_FINITE_FIELD, "$name is not a finite number")
        }
        if (e.eccentricity < 0.0 || e.eccentricity >= 1.0) {
            return ElementRejection(ElementProblem.INVALID_ECCENTRICITY, "ECCENTRICITY ${e.eccentricity} is outside 0 <= e < 1")
        }
        if (e.meanMotionRevPerDay <= 0.0) {
            return ElementRejection(ElementProblem.INVALID_MEAN_MOTION, "MEAN_MOTION ${e.meanMotionRevPerDay} rev/day is not positive")
        }
        return null
    }
}

/** OMM time fields. */
object OmmTime {
    /**
     * Parses an OMM EPOCH such as `2026-12-02T10:15:42.123456`: ISO-8601 calendar date and time of
     * day in UTC, without a zone, with 0 to 9 fractional digits. The fraction is read as decimal
     * text, so microseconds are kept exactly. A trailing `Z` is accepted.
     *
     * @throws IllegalArgumentException when [text] is not such a time (including second 60: GP
     *   epochs never fall on a leap second, and [Instant] has no place for one).
     */
    fun parseEpoch(text: String): Instant =
        parseEpochOrNull(text) ?: throw IllegalArgumentException("Not an OMM epoch (expected yyyy-MM-ddTHH:mm:ss[.ffffff] in UTC): '$text'")

    /** As [parseEpoch], but returns `null` instead of throwing. */
    fun parseEpochOrNull(text: String): Instant? {
        var s = text.trim()
        if (s.endsWith("Z") || s.endsWith("z")) s = s.substring(0, s.length - 1)
        return try {
            LocalDateTime.parse(s).toInstant(ZoneOffset.UTC)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
