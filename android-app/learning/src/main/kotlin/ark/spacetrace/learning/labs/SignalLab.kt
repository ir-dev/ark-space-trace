package ark.spacetrace.learning.labs

import kotlin.math.atan2
import kotlin.math.hypot

/**
 * The picture of the signal lab: a slice through Earth with a ground station on the surface, a
 * satellite, and optionally a relay satellite.
 *
 * Angles are measured at Earth's centre, clockwise from the top of the diagram (0° = top), so a
 * thing at angle a and distance d from the centre is at (d·sin a, d·cos a).
 *
 * @property minElevationDeg the "elevation mask": the station only uses things at least this many
 *   degrees above its horizon.
 */
data class SignalLabState(
    val stationAngleDeg: Double,
    val satelliteAngleDeg: Double,
    val satelliteAltitudeKm: Double,
    val relayEnabled: Boolean = false,
    val relayAngleDeg: Double = 0.0,
    val relayAltitudeKm: Double = 35_786.0,
    val minElevationDeg: Double = 5.0,
)

enum class LinkPath { DIRECT, VIA_RELAY, BLOCKED }

/** Explanation keys for the signal lab. */
enum class SignalExplanation(override val english: String) : LabExplanation {
    DIRECT_LINK("The link is clear. The ground station has a straight line to the satellite, with nothing in the way."),
    VIA_RELAY("The direct link is blocked, but the relay satellite can see both ends. It passes the message along."),
    BLOCKED_BY_EARTH("The link is blocked. Earth is in the way, and radio cannot pass through Earth."),
    BLOCKED_TOO_LOW("The link is blocked for now. The satellite is above the horizon but too low in the sky to use."),
    RELAY_TOO_LOW_FOR_STATION("The link is blocked. The ground station cannot see the relay satellite well enough, so the relay cannot help."),
    RELAY_CANNOT_SEE_SATELLITE("The link is blocked. Earth is between the relay and the satellite, so the relay cannot pass the message on."),
}

/**
 * @property path how the signal gets from the station to the satellite, if at all. A direct link is
 *   always preferred; the relay is used only when the direct link is not available.
 * @property satelliteElevationDeg the satellite's angle above the station's local horizon,
 *   −90..90. Negative means it is below the horizon, behind Earth.
 * @property directRangeKm straight-line distance from the station to the satellite (through Earth
 *   if it is blocked).
 * @property relayElevationDeg the relay's angle above the station's horizon; null if no relay.
 * @property relayToSatelliteClear whether the straight line from the relay to the satellite misses
 *   Earth; null if no relay.
 * @property stationPoint, satellitePoint, relayPoint where to draw each thing, km from Earth's centre.
 * @property pathLengthKm length of the path the signal takes; null when [path] is BLOCKED.
 * @property signalDelayMs one-way travel time of the radio signal along that path, milliseconds
 *   ([pathLengthKm] ÷ the speed of light); null when BLOCKED.
 */
data class SignalLabResult(
    val path: LinkPath,
    val satelliteElevationDeg: Double,
    val directRangeKm: Double,
    val relayElevationDeg: Double?,
    val relayToSatelliteClear: Boolean?,
    val stationPoint: P2,
    val satellitePoint: P2,
    val relayPoint: P2?,
    val pathLengthKm: Double?,
    val signalDelayMs: Double?,
    val explanation: SignalExplanation,
) {
    /** Default English explanation of this arrangement. */
    fun explain(): String = explanation.english
}

/**
 * SIGNAL LAB. Radio needs a clear line of sight: Earth blocks it. A relay satellite that can see
 * both ends can pass the signal on.
 *
 * **Model.** A flat slice through Earth's centre. Earth is a circle of radius
 * R = [LabConstants.EARTH_RADIUS_KM] = 6371.0 km. The station sits on the circle; satellites sit at
 * R + altitude. Nothing moves: this is geometry only (μ is not used).
 *
 * **Elevation.** With S the station, P the other point, ẑ = S/|S| the station's "straight up" and
 * d = P − S, the elevation is atan2(d·ẑ, |d × ẑ|): 90° straight overhead, 0° on the horizon,
 * negative below it.
 *
 * **Direct link** when the satellite's elevation is at least the elevation mask.
 * **Relay link** when the direct link is not available, a relay is enabled, the relay's elevation at
 * the station is at least the mask, and the straight segment from relay to satellite does not pass
 * through Earth.
 *
 * **Grazing.** A line that only just touches the surface counts as clear, in both tests, so that
 * "exactly on the horizon" with a 0° mask is a link. To keep that decision steady against
 * rounding, the tests allow [ELEVATION_TOLERANCE_DEG] and [GRAZING_TOLERANCE_KM]. These are
 * rounding guards, not a physical clearance.
 */
object SignalLab {
    /** Heights of the satellite and the relay are clamped to this range. */
    val altitudeRangeKm: ClosedFloatingPointRange<Double> = 100.0..40_000.0
    val minElevationRangeDeg: ClosedFloatingPointRange<Double> = 0.0..90.0

    /** A segment may pass this far (1e-6 km = 1 mm) inside the surface and still count as grazing. */
    const val GRAZING_TOLERANCE_KM: Double = 1e-6

    /** An elevation this far (1e-9°) under the mask still counts as reaching it. */
    const val ELEVATION_TOLERANCE_DEG: Double = 1e-9

    private val DEFAULT = SignalLabState(
        stationAngleDeg = 0.0, satelliteAngleDeg = 10.0, satelliteAltitudeKm = 550.0,
        relayEnabled = false, relayAngleDeg = 60.0, relayAltitudeKm = 35_786.0, minElevationDeg = 0.0,
    )

    /**
     * Ready-made pictures. All three use a 0° elevation mask, so a link depends only on whether the
     * straight line clears Earth, and all three keep the relay in the same place (geostationary
     * height, 60° round from the station) whether it is switched on or not:
     *  - `default`: a satellite at 550 km, 10° round from the station: about 20° up, a clear link;
     *  - `blocked`: the same satellite 120° round, on the far side of Earth, relay off: blocked;
     *  - `relay`: as `blocked` with the relay switched on: the link goes through the relay.
     *
     * So switching the relay on in `blocked` gives `relay`, and switching it off in `relay` gives
     * `blocked`. From its place the relay can reach a 550 km satellite anywhere from about 44° on
     * one side of the station to about 164° on the other.
     */
    val presets: Map<String, SignalLabState> = linkedMapOf(
        "default" to DEFAULT,
        "blocked" to DEFAULT.copy(satelliteAngleDeg = 120.0),
        "relay" to DEFAULT.copy(satelliteAngleDeg = 120.0, relayEnabled = true),
    )

    /**
     * The state the lab will really use: angles folded into 0..360, heights clamped to
     * [altitudeRangeKm], the mask to [minElevationRangeDeg]; `NaN` → the `default` preset's value.
     */
    fun sanitize(s: SignalLabState): SignalLabState = SignalLabState(
        stationAngleDeg = normalizeDeg(s.stationAngleDeg, DEFAULT.stationAngleDeg),
        satelliteAngleDeg = normalizeDeg(s.satelliteAngleDeg, DEFAULT.satelliteAngleDeg),
        satelliteAltitudeKm = sanitize(s.satelliteAltitudeKm, altitudeRangeKm, DEFAULT.satelliteAltitudeKm),
        relayEnabled = s.relayEnabled,
        relayAngleDeg = normalizeDeg(s.relayAngleDeg, DEFAULT.relayAngleDeg),
        relayAltitudeKm = sanitize(s.relayAltitudeKm, altitudeRangeKm, DEFAULT.relayAltitudeKm),
        minElevationDeg = sanitize(s.minElevationDeg, minElevationRangeDeg, DEFAULT.minElevationDeg),
    )

    /** Works out the link for one arrangement. The state is first passed through [sanitize]. */
    fun evaluate(s: SignalLabState): SignalLabResult {
        val c = sanitize(s)
        val station = polarPoint(R_EARTH, c.stationAngleDeg)
        val satellite = polarPoint(R_EARTH + c.satelliteAltitudeKm, c.satelliteAngleDeg)
        val satElevation = elevationDeg(station, satellite)
        val directRange = distance(station, satellite)
        val directOk = satElevation >= c.minElevationDeg - ELEVATION_TOLERANCE_DEG

        var relay: P2? = null
        var relayElevation: Double? = null
        var relayClear: Boolean? = null
        if (c.relayEnabled) {
            relay = polarPoint(R_EARTH + c.relayAltitudeKm, c.relayAngleDeg)
            relayElevation = elevationDeg(station, relay)
            relayClear = segmentClearsEarth(relay, satellite)
        }
        val relaySeen = relayElevation != null && relayElevation >= c.minElevationDeg - ELEVATION_TOLERANCE_DEG

        val path = when {
            directOk -> LinkPath.DIRECT
            relay != null && relaySeen && relayClear == true -> LinkPath.VIA_RELAY
            else -> LinkPath.BLOCKED
        }
        val length = when (path) {
            LinkPath.DIRECT -> directRange
            LinkPath.VIA_RELAY -> distance(station, relay!!) + distance(relay, satellite)
            LinkPath.BLOCKED -> null
        }
        val explanation = when {
            path == LinkPath.DIRECT -> SignalExplanation.DIRECT_LINK
            path == LinkPath.VIA_RELAY -> SignalExplanation.VIA_RELAY
            relay != null && !relaySeen -> SignalExplanation.RELAY_TOO_LOW_FOR_STATION
            relay != null -> SignalExplanation.RELAY_CANNOT_SEE_SATELLITE
            satElevation < 0.0 -> SignalExplanation.BLOCKED_BY_EARTH
            else -> SignalExplanation.BLOCKED_TOO_LOW
        }
        return SignalLabResult(
            path = path,
            satelliteElevationDeg = satElevation,
            directRangeKm = directRange,
            relayElevationDeg = relayElevation,
            relayToSatelliteClear = relayClear,
            stationPoint = station,
            satellitePoint = satellite,
            relayPoint = relay,
            pathLengthKm = length,
            signalDelayMs = length?.let { it / LabConstants.SPEED_OF_LIGHT_KM_S * 1000.0 },
            explanation = explanation,
        )
    }

    /** What the model leaves out. Each line is safe to show beside the lab. */
    val limits: List<String> = listOf(
        "This is a flat slice through Earth. Real satellites and stations are spread over a whole globe.",
        "Nothing moves by itself here. A real low satellite crosses a ground station's sky in minutes.",
        "Antennas are not modelled. A real dish must point at the satellite and be big enough to hear it.",
        "There is no air or weather. Rain and the atmosphere weaken real signals, most of all near the horizon.",
        "In the examples a link works as soon as the straight line clears Earth.",
        "Real ground stations usually wait until the satellite is a little higher. Hills and buildings can block their view too.",
        "The link is radio, not visible light. Radio also travels at the speed of light.",
        "A link is simply on or off here. Real links get weaker with distance.",
    )

    // ---- internals ------------------------------------------------------------------------

    private fun distance(a: P2, b: P2): Double = hypot(b.x - a.x, b.y - a.y)

    /** Elevation of [target] above the local horizon of the surface point [station], degrees. */
    private fun elevationDeg(station: P2, target: P2): Double {
        val norm = hypot(station.x, station.y)
        val ux = station.x / norm
        val uy = station.y / norm
        val dx = target.x - station.x
        val dy = target.y - station.y
        val up = dx * ux + dy * uy
        val along = kotlin.math.abs(dx * uy - dy * ux)
        if (up == 0.0 && along == 0.0) return 90.0     // cannot happen for altitudes ≥ 100 km
        return atan2(up, along).toDeg()
    }

    /** True when the closest point of the segment a–b to Earth's centre is not inside Earth. */
    private fun segmentClearsEarth(a: P2, b: P2): Boolean {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        val t = if (len2 <= 0.0) 0.0 else (-(a.x * dx + a.y * dy) / len2).coerceIn(0.0, 1.0)
        val closest = hypot(a.x + t * dx, a.y + t * dy)
        return closest >= R_EARTH - GRAZING_TOLERANCE_KM
    }
}
