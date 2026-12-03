package ark.spacetrace.sky

import ark.spacetrace.pose.Angles
import kotlin.math.floor

/**
 * The eight compass points, clockwise from north.
 *
 * @property short abbreviation, e.g. "NE".
 * @property words English name, e.g. "North-East".
 */
enum class CompassPoint(val short: String, val words: String) {
    N("N", "North"),
    NE("NE", "North-East"),
    E("E", "East"),
    SE("SE", "South-East"),
    S("S", "South"),
    SW("SW", "South-West"),
    W("W", "West"),
    NW("NW", "North-West"),
}

/** Azimuth to words. */
object Compass {
    /**
     * 8 sectors of 45° centred on each point; N covers [337.5, 22.5). Any finite input is
     * normalised.
     *
     * Each sector includes its lower (counter-clockwise) boundary: 22.5 is NE, 337.5 is N.
     * A non-finite azimuth has no direction and returns [CompassPoint.N].
     *
     * @param azimuthDeg azimuth [deg] from north, clockwise.
     */
    fun point(azimuthDeg: Double): CompassPoint {
        if (!azimuthDeg.isFinite()) return CompassPoint.N
        val az = Angles.normalizeAzimuth(azimuthDeg)
        val sector = floor((az + 22.5) / 45.0).toInt() % 8
        return CompassPoint.entries[sector]
    }
}
