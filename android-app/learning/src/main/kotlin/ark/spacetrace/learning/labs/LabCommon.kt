package ark.spacetrace.learning.labs

import kotlin.math.PI

/**
 * A point on a lab diagram, in kilometres.
 *
 * In the Earth-centred labs (orbit, signal, distance) the origin is Earth's centre. `y` is
 * mathematical "up" (it grows upwards); a screen whose y grows downwards must flip it when drawing.
 * In the navigation lab the same type is a point on a flat map.
 */
data class P2(val x: Double, val y: Double)

/**
 * The constants every learning lab shares.
 *
 * The labs are a small teaching model and are deliberately separate from the app's real-object
 * tracking engine: nothing here is used to predict where a real satellite is.
 *
 * Internal units are kilometres, seconds, watts and watt-hours. Minutes and degrees appear only in
 * public names that say so (`...Minutes`, `...Deg`).
 */
object LabConstants {
    /** Mean Earth radius R = 6371.0 km. Earth is treated as a perfect sphere of this radius. */
    const val EARTH_RADIUS_KM: Double = 6371.0

    /** Earth's gravitational parameter μ = GM = 398600.4418 km³/s². */
    const val EARTH_MU_KM3_S2: Double = 398600.4418

    /** Speed of light in vacuum, 299792.458 km/s (exact by definition). Radio travels at this speed. */
    const val SPEED_OF_LIGHT_KM_S: Double = 299_792.458
}

/**
 * An explanation key. The app maps each key to its own child-friendly, translated text;
 * [english] is the default wording (short sentences, at most 20 words each).
 */
interface LabExplanation {
    val english: String
}

internal const val R_EARTH = LabConstants.EARTH_RADIUS_KM
internal const val MU_EARTH = LabConstants.EARTH_MU_KM3_S2

internal fun Double.toRad(): Double = this * PI / 180.0
internal fun Double.toDeg(): Double = this * 180.0 / PI

/**
 * The one input rule of every lab: a finite value is clamped into [range]; `+Infinity` and
 * `-Infinity` clamp to the nearest end; `NaN` (no usable value) becomes [fallback].
 * So a lab never computes with a number outside its documented range.
 */
internal fun sanitize(value: Double, range: ClosedFloatingPointRange<Double>, fallback: Double): Double =
    if (value.isNaN()) fallback.coerceIn(range.start, range.endInclusive)
    else value.coerceIn(range.start, range.endInclusive)

/** An angle in degrees folded into [0, 360). `NaN` or infinite becomes [fallback] (also folded). */
internal fun normalizeDeg(angleDeg: Double, fallback: Double = 0.0): Double {
    val a = if (angleDeg.isFinite()) angleDeg else fallback
    val m = a % 360.0
    val r = if (m < 0.0) m + 360.0 else m
    return if (r >= 360.0) 0.0 else r
}

/** The point at [angleDeg] clockwise from the top (+y) at distance [radiusKm] from Earth's centre. */
internal fun polarPoint(radiusKm: Double, angleDeg: Double): P2 {
    val a = angleDeg.toRad()
    return P2(radiusKm * kotlin.math.sin(a), radiusKm * kotlin.math.cos(a))
}
