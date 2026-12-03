package ark.spacetrace.orbit

import java.time.Instant

/**
 * Everything the user interface needs about one object at one instant.
 *
 * @property at the instant (UTC).
 * @property positionTemeKm position, TEME [km].
 * @property velocityTemeKmS velocity, TEME (inertial) [km/s].
 * @property positionEcefKm position, Earth-fixed (PEF used as ITRF, polar motion neglected) [km].
 * @property velocityEcefKmS velocity relative to the rotating Earth, same frame [km/s].
 * @property subPoint WGS-84 geodetic latitude and longitude of the point below the object, and the
 *   object's height above the WGS-84 ellipsoid [km] (its geodetic altitude).
 * @property geocentricRadiusKm distance from the Earth's centre [km].
 * @property inertialSpeedKmS speed in TEME [km/s] (not the speed over the ground).
 * @property illumination conical Earth-shadow state, see [Shadow].
 * @property look azimuth/elevation/range/range-rate for the observer; `null` when none was given.
 * @property span freshness of the elements at [at]; never [EpochSpan.UNSUPPORTED] in a state.
 */
data class ObjectState(
    val at: Instant,
    val positionTemeKm: Vec3,
    val velocityTemeKmS: Vec3,
    val positionEcefKm: Vec3,
    val subPoint: Geodetic,
    val geocentricRadiusKm: Double,
    val inertialSpeedKmS: Double,
    val illumination: Illumination,
    val look: LookAngles?,
    val span: EpochSpan,
    val velocityEcefKmS: Vec3 = Vec3.ZERO,
)

/** Result of [StateCalculator.compute]. */
sealed interface ObjectStateResult {
    data class Ok(val state: ObjectState) : ObjectStateResult

    /** [at] is too far from the element epoch ([span] is [EpochSpan.UNSUPPORTED]); nothing was computed. */
    data class OutOfBounds(val at: Instant, val span: EpochSpan) : ObjectStateResult

    /** SGP4 produced no state (for example [Sgp4Error.DECAYED]). */
    data class PropagationFailed(val at: Instant, val error: Sgp4Error, val span: EpochSpan) : ObjectStateResult

    /** The observer is not a valid WGS-84 position (non-finite, or latitude outside -90..90). */
    data class InvalidObserver(val at: Instant) : ObjectStateResult
}

/** One-stop computation of an [ObjectState]. */
object StateCalculator {
    /**
     * State of the object of [p] at [at], and where it is in the sky of [observer] if one is given.
     *
     * Pipeline: SGP4 (TEME) -> R3(GMST) -> Earth-fixed -> WGS-84 sub-point; observer -> ENU ->
     * azimuth/elevation/range; Sun model -> conical shadow. Times outside [PropagationBounds] are
     * refused with [ObjectStateResult.OutOfBounds].
     */
    fun compute(p: Sgp4Propagator, at: Instant, observer: Geodetic?): ObjectStateResult {
        if (observer != null && !observer.isValid()) return ObjectStateResult.InvalidObserver(at)
        val span = PropagationBounds.classify(p.isDeepSpace, p.elements.epoch, at)
        if (span == EpochSpan.UNSUPPORTED) return ObjectStateResult.OutOfBounds(at, span)
        val state = when (val s = p.propagate(at)) {
            is StateResult.Failed -> return ObjectStateResult.PropagationFailed(at, s.error, span)
            is StateResult.Ok -> s
        }
        val (rEcef, vEcef) = Frames.temeToEcef(state.positionTemeKm, state.velocityTemeKmS, at)
        val sub = Frames.ecefToGeodetic(rEcef)
        val look = observer?.let { Topocentric.look(it, rEcef, vEcef) }
        val illumination = Shadow.illumination(state.positionTemeKm, SunModel.positionEciKm(at))
        val result = ObjectState(
            at = at,
            positionTemeKm = state.positionTemeKm,
            velocityTemeKmS = state.velocityTemeKmS,
            positionEcefKm = rEcef,
            subPoint = sub,
            geocentricRadiusKm = state.positionTemeKm.norm(),
            inertialSpeedKmS = state.velocityTemeKmS.norm(),
            illumination = illumination,
            look = look,
            span = span,
            velocityEcefKmS = vEcef,
        )
        val finite = rEcef.isFinite() && vEcef.isFinite() && sub.isValid() &&
            (look == null || (look.azimuthDeg.isFinite() && look.elevationDeg.isFinite() && look.rangeKm.isFinite() && look.rangeRateKmS.isFinite()))
        return if (finite) ObjectStateResult.Ok(result) else ObjectStateResult.PropagationFailed(at, Sgp4Error.NON_FINITE, span)
    }
}
