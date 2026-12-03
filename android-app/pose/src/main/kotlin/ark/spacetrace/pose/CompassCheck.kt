package ark.spacetrace.pose

import kotlin.math.abs

/** How far the compass heading can be trusted, as far as this module can tell. */
enum class CompassQuality {
    /** No sign of trouble. This is **not** a statement of angular accuracy. */
    GOOD,

    /** Field strength somewhat off, or Android reports low accuracy: tell the person to move/recalibrate, offer alignment. */
    QUESTIONABLE,

    /** Field strength far from what the Earth produces here, or Android reports the sensor unreliable: do not show a heading as fact. */
    POOR,

    /** No usable magnetometer reading or no expected value to compare with. */
    UNAVAILABLE,
}

/**
 * Magnetic-interference check: compare the measured field **strength** with the World Magnetic
 * Model's total intensity for this place and date.
 *
 * `ratio = measured (uT) * 1000 / expected (nT)`:
 *
 * | `abs(ratio - 1)` | result |
 * |---|---|
 * | <= [GOOD_RELATIVE_DEVIATION] (15 %) | GOOD |
 * | <= [QUESTIONABLE_RELATIVE_DEVIATION] (30 %) | QUESTIONABLE |
 * | larger | POOR |
 *
 * Then Android's accuracy status (`SensorEvent.accuracy` / `onAccuracyChanged`) can only make the
 * result **worse**, never better:
 * `SENSOR_STATUS_UNRELIABLE` (0) -> POOR; `SENSOR_STATUS_ACCURACY_LOW` (1) -> at best QUESTIONABLE;
 * `SENSOR_STATUS_NO_CONTACT` (-1) -> UNAVAILABLE; MEDIUM (2), HIGH (3), null or unknown values
 * change nothing. "HIGH" only says the calibration routine is satisfied; it is no proof of
 * angular accuracy and is never treated as one.
 *
 * Why these numbers: the model itself is good to ~0.3 % of the field (138 nT global RMS error in
 * F), local geology adds a few hundred nT, and a calibrated phone magnetometer is typically within
 * a few percent, so 15 % is comfortably outside everything except real interference (steel
 * furniture, cars, speakers, magnetic cases) or a badly calibrated sensor. The limits are
 * heuristics to be tuned on real devices.
 *
 * What the check cannot do: a disturbing field at right angles to the Earth's changes the
 * heading without changing the strength much, so GOOD means "no evidence of interference", not
 * "heading is right". A disturbance `b` can turn the heading by up to `asin(b / H)` where `H` is
 * the *horizontal* intensity (smaller than the total); see docs/pose.md for worked numbers.
 */
object CompassCheck {
    const val GOOD_RELATIVE_DEVIATION: Double = 0.15
    const val QUESTIONABLE_RELATIVE_DEVIATION: Double = 0.30

    /** `SensorManager.SENSOR_STATUS_*` values, repeated here because this module has no Android dependency. */
    const val SENSOR_STATUS_NO_CONTACT: Int = -1
    const val SENSOR_STATUS_UNRELIABLE: Int = 0
    const val SENSOR_STATUS_ACCURACY_LOW: Int = 1
    const val SENSOR_STATUS_ACCURACY_MEDIUM: Int = 2
    const val SENSOR_STATUS_ACCURACY_HIGH: Int = 3

    /**
     * @param measuredMicroTesla magnitude of the calibrated `TYPE_MAGNETIC_FIELD` vector (uT), or null if none.
     * @param expectedTotalNt [Wmm2025.Field.totalNt] for the observer (nT).
     * @param androidAccuracy the sensor's `SENSOR_STATUS_*` value, or null if unknown.
     */
    fun assess(measuredMicroTesla: Double?, expectedTotalNt: Double, androidAccuracy: Int?): CompassQuality {
        if (androidAccuracy == SENSOR_STATUS_NO_CONTACT) return CompassQuality.UNAVAILABLE
        if (measuredMicroTesla == null || !measuredMicroTesla.isFinite() || measuredMicroTesla < 0.0) {
            return CompassQuality.UNAVAILABLE
        }
        if (!expectedTotalNt.isFinite() || expectedTotalNt <= 0.0) return CompassQuality.UNAVAILABLE

        val deviation = abs(measuredMicroTesla * 1000.0 / expectedTotalNt - 1.0)
        val byStrength = when {
            deviation <= GOOD_RELATIVE_DEVIATION -> CompassQuality.GOOD
            deviation <= QUESTIONABLE_RELATIVE_DEVIATION -> CompassQuality.QUESTIONABLE
            else -> CompassQuality.POOR
        }
        val cap = when (androidAccuracy) {
            SENSOR_STATUS_UNRELIABLE -> CompassQuality.POOR
            SENSOR_STATUS_ACCURACY_LOW -> CompassQuality.QUESTIONABLE
            else -> CompassQuality.GOOD
        }
        return if (byStrength.ordinal >= cap.ordinal) byStrength else cap
    }
}
