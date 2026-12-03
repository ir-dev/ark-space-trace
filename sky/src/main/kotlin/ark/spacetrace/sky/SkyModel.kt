package ark.spacetrace.sky

import ark.spacetrace.orbit.EpochSpan
import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.orbit.Pass
import java.time.Instant

/** Why the engine holds no propagator for a catalogue object. */
enum class SkySkipReason {
    /** The catalogue marks the object as not computable (decayed, not in Earth orbit, unsupported theory, invalid elements). */
    NOT_ELIGIBLE,
    /** No element set: the catalogue says so, or an object marked eligible carries none. */
    NO_ELEMENTS,
    /** The element set's EPOCH text is not an OMM epoch. */
    BAD_EPOCH,
    /** `Sgp4Propagator.create` refused the elements (static checks or SGP4 initialisation). */
    REJECTED_ELEMENTS,
}

/** Why an object that has a propagator has no state at the requested time. */
enum class SkyFailure {
    /** The time is too far from the element epoch (`PropagationBounds`: 14 days near-Earth, 60 days deep-space). */
    OUT_OF_BOUNDS,
    /** SGP4 gave no state (for example the object has decayed) or a number was not finite. */
    PROPAGATION_FAILED,
}

/**
 * Where an object stands for a naked-eye observer. Above-horizon states. "Potentially visible" is
 * geometric only: brightness, weather, terrain are NOT modelled.
 *
 * The states are exclusive and tested in this order: below the horizon, illumination unknown, not
 * sunlit, sky not dark, too low, potentially visible.
 */
enum class SkyVisibility {
    /** Elevation at or below [SkyConfig.horizonDeg]. */
    BELOW_HORIZON,
    /** Elevation >= [SkyConfig.visibleMinElevationDeg], object sunlit, observer's sky dark (Sun elevation <= [SkyConfig.darkSunElevationDeg]). */
    POTENTIALLY_VISIBLE,
    /** Above the horizon and sunlit, but the observer's sky is not dark. */
    ABOVE_HORIZON_BRIGHT_SKY,
    /** Above the horizon, sunlit, dark sky, but below [SkyConfig.visibleMinElevationDeg]. */
    ABOVE_HORIZON_LOW,
    /** Above the horizon, in the Earth's shadow. */
    NOT_SUNLIT,
    /** Above the horizon, illumination not computable. */
    UNKNOWN,
}

/**
 * How bright the observer's sky is, from the Sun's elevation alone. DAY: Sun elevation > 0;
 * TWILIGHT: [SkyConfig.darkSunElevationDeg] < Sun elevation <= 0; DARK: Sun elevation <=
 * [SkyConfig.darkSunElevationDeg]. Geometric, no refraction.
 */
enum class SkyLight { DAY, TWILIGHT, DARK }

/**
 * Thresholds of the visibility states. The same three numbers are handed to `PassPredictor`, so a
 * pass list and a sky snapshot made by one [SkyEngine] use one definition.
 *
 * @property visibleMinElevationDeg elevation [deg] from which a sunlit object under a dark sky is
 *   called potentially visible. A value below [horizonDeg] acts as [horizonDeg].
 * @property darkSunElevationDeg the sky counts as dark while the Sun's geometric elevation [deg]
 *   is at or below this value (default: end of civil twilight).
 * @property horizonDeg flat geometric horizon [deg]; "above horizon" means elevation > horizonDeg.
 * @property trackMaxSeparationDeg largest angle [deg] between neighbouring points of a sampled
 *   path ([SkyEngine.track], [SkyEngine.passTrack]) before extra samples are added between them;
 *   0 switches that off, leaving the plain time grid.
 * @throws IllegalArgumentException for a non-finite value, a horizon outside (-90, 90) or a
 *   negative [trackMaxSeparationDeg].
 */
data class SkyConfig(
    val visibleMinElevationDeg: Double = 10.0,
    val darkSunElevationDeg: Double = -6.0,
    val horizonDeg: Double = 0.0,
    val trackMaxSeparationDeg: Double = 5.0,
) {
    init {
        require(visibleMinElevationDeg.isFinite() && darkSunElevationDeg.isFinite() && horizonDeg.isFinite() && trackMaxSeparationDeg.isFinite()) {
            "SkyConfig angles must be finite"
        }
        require(horizonDeg > -90.0 && horizonDeg < 90.0) { "horizonDeg must be inside (-90, 90)" }
        require(trackMaxSeparationDeg >= 0.0) { "trackMaxSeparationDeg must not be negative" }
    }
}

/**
 * One object in the observer's sky at one instant. Angles are topocentric and geometric (no
 * refraction, no light-time), for an observer on the WGS-84 ellipsoid.
 *
 * @property id catalogue number.
 * @property at the instant (UTC).
 * @property azimuthDeg azimuth [deg] from TRUE north, clockwise through east, [0, 360).
 * @property elevationDeg elevation [deg] above the observer's horizontal plane, -90..+90.
 * @property rangeKm straight-line distance observer (the observing city's centre) -> object [km].
 * @property rangeRateKmS rate of change of [rangeKm] [km/s]; negative while approaching.
 * @property altitudeKm the object's geodetic height above the WGS-84 ellipsoid [km].
 * @property inertialSpeedKmS speed in the TEME (inertial) frame [km/s]; not the speed over the ground.
 * @property visibility see [SkyVisibility].
 * @property sunlit whether the centre of the Sun is visible from the object (`null` = unknown).
 *   Same criterion as `PassPredictor`: `Shadow.sunCentreMarginRad >= 0`, the middle of the penumbra.
 * @property span freshness of the elements at [at]; never `UNSUPPORTED` here.
 */
data class SkyObjectState(
    val id: Long,
    val at: Instant,
    val azimuthDeg: Double,
    val elevationDeg: Double,
    val rangeKm: Double,
    val rangeRateKmS: Double,
    val altitudeKm: Double,
    val inertialSpeedKmS: Double,
    val visibility: SkyVisibility,
    val sunlit: Boolean?,
    val span: EpochSpan,
)

/**
 * The Moon for the observer.
 *
 * @property azimuthDeg topocentric azimuth [deg] from true north, clockwise, [0, 360).
 * @property elevationDeg topocentric geometric elevation [deg] (parallax included, refraction not).
 * @property illuminatedFraction lit share of the Moon's disc, 0 (new) .. 1 (full), geocentric.
 * @property waxing true from new moon to full moon (the Moon is east of the Sun in ecliptic longitude).
 */
data class MoonInSky(val azimuthDeg: Double, val elevationDeg: Double, val illuminatedFraction: Double, val waxing: Boolean)

/**
 * A bright star for the observer.
 *
 * @property name proper name, from `BrightStars`.
 * @property vMag visual magnitude (smaller = brighter).
 * @property azimuthDeg azimuth [deg] from true north, clockwise, [0, 360).
 * @property elevationDeg geometric elevation [deg]; negative below the horizon.
 */
data class StarInSky(val name: String, val vMag: Double, val azimuthDeg: Double, val elevationDeg: Double)

/**
 * The sky of one observer at one instant.
 *
 * The Sun is deliberately absent as a drawable object (child safety: nothing in the app points at
 * the Sun). Only its elevation is given, for day/night.
 *
 * @property at the instant (UTC).
 * @property observer the WGS-84 position everything is computed for.
 * @property objects every object computed, including those below the horizon.
 * @property failed objects that have a propagator but no state at [at].
 * @property sunElevationDeg geometric elevation of the Sun's centre [deg], no refraction.
 * @property light day / twilight / dark from [sunElevationDeg].
 * @property moon `null` only if not computable.
 * @property stars all bright stars, below-horizon ones included, brightest first.
 */
data class SkySnapshot(
    val at: Instant,
    val observer: Geodetic,
    val objects: List<SkyObjectState>,
    val failed: Map<Long, SkyFailure>,
    val sunElevationDeg: Double,
    val light: SkyLight,
    val moon: MoonInSky?,
    val stars: List<StarInSky>,
)

/**
 * One sample of an object's path across the sky.
 *
 * @property at the instant (UTC).
 * @property azimuthDeg azimuth [deg] from true north, clockwise, [0, 360).
 * @property elevationDeg geometric elevation [deg].
 * @property sunlit as [SkyObjectState.sunlit].
 */
data class TrackPoint(val at: Instant, val azimuthDeg: Double, val elevationDeg: Double, val sunlit: Boolean?)

/**
 * The pass in progress at, or the next one after, a given time, with a sampled path for drawing.
 *
 * @property pass the pass as `PassPredictor` describes it (rise, culmination, set, intervals).
 * @property points the path, in time order; see [SkyEngine.passTrack] for where it starts and ends.
 * @property inProgress true when the object is above the horizon at the requested time (the pass
 *   began at or before it); false for a pass still to come.
 */
data class PassTrack(val pass: Pass, val points: List<TrackPoint>, val inProgress: Boolean = false)
