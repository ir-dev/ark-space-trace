package ark.spacetrace.ingest

import ark.spacetrace.catalog.GpRecord

/**
 * Decides whether an element set may be published as propagation-eligible. Returns null when it
 * is, or the reason it is not. (Interim field checks; replaced by an SGP4 initialise-and-propagate
 * check through :orbit-core once that module lands — see docs/progress.md.)
 */
object EligibilityCheck {
    fun check(r: GpRecord): String? = when {
        !(r.eccentricity >= 0.0 && r.eccentricity < 1.0) -> "eccentricity ${r.eccentricity} outside [0,1)"
        !(r.meanMotion > 0.0) -> "mean motion ${r.meanMotion} not positive"
        else -> null
    }
}
