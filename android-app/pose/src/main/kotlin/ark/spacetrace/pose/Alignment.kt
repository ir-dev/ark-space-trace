package ark.spacetrace.pose

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Manual alignment: the person centres a known object (the Moon, a bright star or planet; its
 * azimuth/elevation come from the caller's ephemeris) in the view and taps "Align". The difference
 * between where the object is and where the sensors say the view centre points is stored and
 * applied from then on.
 *
 * * [headingOffsetDeg] is **added to every azimuth** (a rotation about world Up): positive means
 *   the sensors read too far counter-clockwise (too small an azimuth). This absorbs compass error
 *   and any error in the declination used.
 * * [elevationOffsetDeg] is **added to the elevation of the optical axis** by tipping the whole
 *   view about its level horizontal axis (perpendicular to the optical axis' azimuth); 0 unless
 *   alignment was asked to include elevation. Roll is not corrected.
 *
 * `Alignment()` is "no correction" (reset). Both numbers are plain doubles to persist as they
 * are. An alignment is only as good as the moment it was taken: it stays valid while the compass
 * error is constant, and is wrong again as soon as the magnetic surroundings change.
 */
data class Alignment(val headingOffsetDeg: Double = 0.0, val elevationOffsetDeg: Double = 0.0) {

    /** True when there is nothing to apply. */
    val isIdentity: Boolean get() = headingOffsetDeg == 0.0 && elevationOffsetDeg == 0.0

    /**
     * Apply the correction to a device-to-world (true-north) rotation. Offsets that are not finite
     * are treated as 0. When the optical axis is vertical the elevation tip has no defined axis
     * and is skipped.
     */
    fun apply(deviceToWorld: Quaternion): Quaternion {
        val heading = if (headingOffsetDeg.isFinite()) headingOffsetDeg else 0.0
        val elevation = if (elevationOffsetDeg.isFinite()) elevationOffsetDeg else 0.0
        var q = deviceToWorld
        if (heading != 0.0) q = DeviceOrientation.rotateHeading(q, heading)
        if (elevation != 0.0) {
            val tip = elevationTip(q.rotate(DeviceOrientation.BACK_CAMERA_AXIS), elevation)
            if (tip != null) q = (tip * q).normalized()
        }
        return q
    }

    /** Offsets add: `first + second` is the alignment after refining `first` by `second`. */
    operator fun plus(o: Alignment): Alignment = Alignment(
        Angles.wrap180(headingOffsetDeg + o.headingOffsetDeg),
        elevationOffsetDeg + o.elevationOffsetDeg,
    )

    companion object {
        /**
         * Above this elevation (of the reference or of the view centre) a heading alignment is
         * refused by [canAlignOn]: a pointing error of `e` degrees on the sky turns into
         * `e / cos(elevation)` degrees of heading, 3.9 x at 75 degrees and unbounded at the zenith.
         */
        const val MAX_REFERENCE_ELEVATION_DEG: Double = 75.0

        /**
         * The alignment that makes the view centre of [currentBasis] read the reference's azimuth
         * (and, with [includeElevation], its elevation).
         *
         * [currentBasis] must be the basis **before any alignment is applied** for the result to
         * replace the stored alignment. If it already includes the stored alignment, the result is
         * a refinement: store `stored + result`.
         *
         * The heading offset is `reference azimuth - view-centre azimuth` wrapped to `(-180, 180]`.
         * Check [canAlignOn] first; near the zenith the result is numerically defined but useless.
         */
        fun fromReference(
            currentBasis: ViewBasis,
            referenceAzDeg: Double,
            referenceElDeg: Double,
            includeElevation: Boolean = false,
        ): Alignment {
            val (az, el) = SkyDirections.toAzEl(currentBasis.forward)
            val heading = Angles.wrap180(referenceAzDeg - az)
            val elevation = if (includeElevation) referenceElDeg - el else 0.0
            return Alignment(heading, elevation)
        }

        /** Whether a reference at [referenceElDeg] seen with [currentBasis] gives a usable heading alignment. */
        fun canAlignOn(currentBasis: ViewBasis, referenceElDeg: Double): Boolean {
            val (_, el) = SkyDirections.toAzEl(currentBasis.forward)
            return el.isFinite() && referenceElDeg.isFinite() &&
                abs(el) <= MAX_REFERENCE_ELEVATION_DEG && abs(referenceElDeg) <= MAX_REFERENCE_ELEVATION_DEG
        }

        /** Rotation that raises the elevation of [forward] by [elevationDeg] without changing its azimuth; null if vertical. */
        private fun elevationTip(forward: V3, elevationDeg: Double): Quaternion? {
            val horizontal = sqrt(forward.x * forward.x + forward.y * forward.y)
            if (!(horizontal > 1e-9)) return null
            // Level-right axis = unit(forward x Up); a right-handed turn about it lifts forward towards Up.
            val levelRight = V3(forward.y / horizontal, -forward.x / horizontal, 0.0)
            return Quaternion.fromAxisAngle(levelRight, elevationDeg * Angles.DEG_TO_RAD)
        }
    }
}
