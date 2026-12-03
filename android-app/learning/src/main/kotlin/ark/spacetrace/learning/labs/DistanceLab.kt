package ark.spacetrace.learning.labs

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * @property satelliteAltitudeKm the satellite's height above the ground.
 * @property observerOffsetKm how far the observer is from the point directly below the satellite,
 *   measured along the curved ground. Positive is clockwise on the diagram (towards +x), negative
 *   the other way.
 */
data class DistanceLabState(val satelliteAltitudeKm: Double, val observerOffsetKm: Double)

/** Explanation keys for the distance lab. */
enum class DistanceExplanation(override val english: String) : LabExplanation {
    DIRECTLY_OVERHEAD("The satellite is straight overhead, so its distance from you is the same as its height."),
    HIGH_IN_THE_SKY("The satellite is high in your sky. It is farther from you than its height, but not by much."),
    PARTWAY_UP("The satellite is partway up your sky. You see it on a slant, so it is farther than its height."),
    LOW_IN_THE_SKY("The satellite is low in your sky. You look at it on a long slant, so it is farther than its height."),
    BELOW_THE_HORIZON("The satellite is below your horizon. Earth's curve hides it from where you stand."),
}

/**
 * @property altitudeKm the satellite's height above the ground (after clamping).
 * @property slantRangeKm straight-line distance from the observer to the satellite. When the
 *   satellite is below the horizon this line passes through Earth.
 * @property elevationDeg the satellite's angle above the observer's horizon, −90..90.
 * @property aboveHorizon true when the observer is no farther than [horizonOffsetKm] from the point
 *   below the satellite.
 * @property horizonOffsetKm the farthest ground distance from which the satellite is still in view
 *   (it is exactly on the horizon, 0°, there).
 * @property observerPoint, satellitePoint where to draw them, km from Earth's centre; the
 *   satellite is at the top, at (0, R + altitude).
 */
data class DistanceLabResult(
    val altitudeKm: Double,
    val slantRangeKm: Double,
    val elevationDeg: Double,
    val aboveHorizon: Boolean,
    val horizonOffsetKm: Double,
    val observerPoint: P2,
    val satellitePoint: P2,
    val explanation: DistanceExplanation,
) {
    /** Default English explanation of this view (no numbers). */
    fun explain(): String = explanation.english

    /**
     * The two numbers of the lab in words, in whole kilometres: the satellite's altitude and its
     * distance from the observing point. Example: "The satellite is 400 km above the ground. It is
     * 1105 km from the observing point."
     */
    fun describe(): String {
        val altitude = altitudeKm.roundToInt()
        val distance = slantRangeKm.roundToInt()
        return if (aboveHorizon) {
            "The satellite is $altitude km above the ground. It is $distance km from the observing point."
        } else {
            "The satellite is $altitude km above the ground. It is $distance km from the observing point, " +
                "measured straight through Earth."
        }
    }
}

/**
 * DISTANCE LAB. A satellite's height is not how far it is from you. Only when it is straight
 * overhead are the two the same; anywhere else you see it along a longer slant.
 *
 * **Model.** A slice through a spherical Earth of radius R = [LabConstants.EARTH_RADIUS_KM] =
 * 6371.0 km (μ is not used: nothing moves). The satellite is at radius r = R + h. An observer a
 * ground distance s from the point below it is at the centre angle γ = s/R. Then
 *
 *     slant range   d = √(R² + r² − 2Rr·cos γ) = √(h² + 4Rr·sin²(γ/2))    (law of cosines)
 *     elevation     E = atan2(r·cos γ − R, r·sin γ)
 *     horizon       γ_h = acos(R/r),  s_h = R·γ_h      (where E = 0)
 *
 * The second form of d is used because it keeps its digits when γ is tiny.
 */
object DistanceLab {
    val altitudeRangeKm: ClosedFloatingPointRange<Double> = 100.0..40_000.0

    /** Half-way round Earth, π·R ≈ 20 015 km: the offset is clamped to ± this. */
    val maxOffsetKm: Double = PI * R_EARTH

    /**
     * At or above this elevation the satellite is described as "high in the sky". There the slant
     * range is at most 1/sin 60° ≈ 1.155 times the height, whatever the height.
     */
    const val HIGH_ELEVATION_DEG: Double = 60.0

    /** Below this elevation (and above the horizon) the satellite is described as "low in the sky". */
    const val LOW_ELEVATION_DEG: Double = 20.0

    private val DEFAULT = DistanceLabState(satelliteAltitudeKm = 400.0, observerOffsetKm = 1000.0)

    /**
     * Ready-made views of a satellite 400 km up:
     *  - `default`: the observer 1000 km away along the ground (about 17° up, about 1100 km away);
     *  - `overhead`: the observer directly below (90° up, 400 km away);
     *  - `low`: the observer 2000 km away (about 2° up, about 2100 km away).
     */
    val presets: Map<String, DistanceLabState> = linkedMapOf(
        "default" to DEFAULT,
        "overhead" to DistanceLabState(400.0, 0.0),
        "low" to DistanceLabState(400.0, 2000.0),
    )

    /**
     * The state the lab will really use: height clamped to [altitudeRangeKm], offset to
     * ±[maxOffsetKm]; `NaN` → the `default` preset's value.
     */
    fun sanitize(s: DistanceLabState): DistanceLabState = DistanceLabState(
        satelliteAltitudeKm = sanitize(s.satelliteAltitudeKm, altitudeRangeKm, DEFAULT.satelliteAltitudeKm),
        observerOffsetKm = sanitize(s.observerOffsetKm, -maxOffsetKm..maxOffsetKm, DEFAULT.observerOffsetKm),
    )

    /** Works out the view for one arrangement. The state is first passed through [sanitize]. */
    fun evaluate(s: DistanceLabState): DistanceLabResult {
        val c = sanitize(s)
        val h = c.satelliteAltitudeKm
        val r = R_EARTH + h
        val gamma = c.observerOffsetKm / R_EARTH                 // signed centre angle, rad
        val halfSin = sin(gamma / 2.0)
        val slant = sqrt(h * h + 4.0 * R_EARTH * r * halfSin * halfSin)
        val elevation = atan2(r * cos(gamma) - R_EARTH, r * abs(sin(gamma))).toDeg()
        val horizonOffset = R_EARTH * acos(R_EARTH / r)
        val above = abs(c.observerOffsetKm) <= horizonOffset
        val explanation = when {
            !above -> DistanceExplanation.BELOW_THE_HORIZON
            c.observerOffsetKm == 0.0 -> DistanceExplanation.DIRECTLY_OVERHEAD
            elevation >= HIGH_ELEVATION_DEG -> DistanceExplanation.HIGH_IN_THE_SKY
            elevation >= LOW_ELEVATION_DEG -> DistanceExplanation.PARTWAY_UP
            else -> DistanceExplanation.LOW_IN_THE_SKY
        }
        return DistanceLabResult(
            altitudeKm = h,
            slantRangeKm = slant,
            elevationDeg = elevation,
            aboveHorizon = above,
            horizonOffsetKm = horizonOffset,
            observerPoint = P2(R_EARTH * sin(gamma), R_EARTH * cos(gamma)),
            satellitePoint = P2(0.0, r),
            explanation = explanation,
        )
    }

    /** What the model leaves out. Each line is safe to show beside the lab. */
    val limits: List<String> = listOf(
        "Earth is a perfect ball here. The real Earth is very slightly squashed.",
        "The horizon is flat and clear, with no hills, buildings or trees, and your eyes are at ground level.",
        "Air is left out. Real air bends light a little, so things near the horizon look slightly higher.",
        "The numbers are worked out for a real-sized Earth, but the drawing is not to scale.",
        "The observer is one exact spot. A city is many kilometres wide, so a city centre is only approximate.",
        "The satellite stands still here. A real low satellite moves across the sky in minutes.",
    )
}
