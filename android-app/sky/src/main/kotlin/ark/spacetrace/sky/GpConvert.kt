package ark.spacetrace.sky

import ark.spacetrace.catalog.GpRecord
import ark.spacetrace.orbit.GpElements
import ark.spacetrace.orbit.OmmTime
import java.time.DateTimeException

/**
 * Turns a provider GP record (`:catalog`) into the element set `:orbit-core` propagates.
 *
 * Nothing is converted or rescaled: both sides use the OMM units, so every number is copied as it
 * is. Only the epoch changes representation, from the provider's text to an [java.time.Instant].
 *
 * | [GpRecord] (OMM keyword)                 | [GpElements]            | unit                         |
 * |------------------------------------------|-------------------------|------------------------------|
 * | `catalogId` (NORAD_CAT_ID)               | `catalogId`             | -                            |
 * | `epoch` (EPOCH, text)                    | `epoch`                 | UTC, parsed by [OmmTime]     |
 * | `meanMotion` (MEAN_MOTION)               | `meanMotionRevPerDay`   | rev/day (Kozai)              |
 * | `eccentricity` (ECCENTRICITY)            | `eccentricity`          | -                            |
 * | `inclination` (INCLINATION)              | `inclinationDeg`        | deg                          |
 * | `raOfAscNode` (RA_OF_ASC_NODE)           | `raanDeg`               | deg                          |
 * | `argOfPericenter` (ARG_OF_PERICENTER)    | `argOfPericenterDeg`    | deg                          |
 * | `meanAnomaly` (MEAN_ANOMALY)             | `meanAnomalyDeg`        | deg                          |
 * | `bstar` (BSTAR)                          | `bstar`                 | 1/Earth radii                |
 * | `meanMotionDot` (MEAN_MOTION_DOT)        | `meanMotionDot`         | rev/day^2 (TLE "ndot/2")     |
 * | `meanMotionDdot` (MEAN_MOTION_DDOT)      | `meanMotionDdot`        | rev/day^3 (TLE "nddot/6")    |
 * | `meanElementTheory`                      | `meanElementTheory`     | text, checked by orbit-core  |
 * | `refFrame`                               | `refFrame`              | text, checked by orbit-core  |
 * | `timeSystem`                             | `timeSystem`            | text, checked by orbit-core  |
 * | `centerName`                             | `centerName`            | text, checked by orbit-core  |
 * | `ephemerisType` (EPHEMERIS_TYPE)         | `ephemerisType`         | `null` = absent              |
 *
 * `objectName`, `objectId`, `classificationType`, `elementSetNo` and `revAtEpoch` do not enter the
 * mathematics and are not carried over.
 */
object GpConvert {
    /**
     * The element set of [r], or `null` when its epoch text is not an OMM epoch
     * (`yyyy-MM-ddTHH:mm:ss[.ffffff]`, UTC, see [OmmTime.parseEpochOrNull]).
     *
     * No value is validated here: an element set with, say, an eccentricity of 2 is returned as it
     * is and refused later by `Sgp4Propagator.create`, which names the reason. Never throws.
     */
    fun toElements(r: GpRecord): GpElements? {
        val epoch = try {
            OmmTime.parseEpochOrNull(r.epoch)
        } catch (_: DateTimeException) {
            null // a date java.time can parse but not hold as an Instant
        } catch (_: ArithmeticException) {
            null
        } ?: return null
        return GpElements(
            catalogId = r.catalogId,
            epoch = epoch,
            meanMotionRevPerDay = r.meanMotion,
            eccentricity = r.eccentricity,
            inclinationDeg = r.inclination,
            raanDeg = r.raOfAscNode,
            argOfPericenterDeg = r.argOfPericenter,
            meanAnomalyDeg = r.meanAnomaly,
            bstar = r.bstar,
            meanMotionDot = r.meanMotionDot,
            meanMotionDdot = r.meanMotionDdot,
            meanElementTheory = r.meanElementTheory,
            refFrame = r.refFrame,
            timeSystem = r.timeSystem,
            centerName = r.centerName,
            ephemerisType = r.ephemerisType,
        )
    }
}
