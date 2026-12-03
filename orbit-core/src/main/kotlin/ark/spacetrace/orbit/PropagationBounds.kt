package ark.spacetrace.orbit

import java.time.Duration
import java.time.Instant

/**
 * How far from the element epoch a time is. This is a FRESHNESS signal for the user interface,
 * NOT an error estimate: GP element sets carry no covariance, and how fast a prediction degrades
 * depends on the object (drag, manoeuvres), which the age alone cannot tell.
 */
enum class EpochSpan {
    /** Within the span the elements are normally used for. */
    FRESH,
    /** Usable; the app should prefer newer elements. */
    AGING,
    /** Allowed with a visible warning; positions may be off by many kilometres, pass times by minutes. */
    STALE,
    /** Too far from the epoch (or invalid elements): the app refuses to show a position. */
    UNSUPPORTED,
}

/**
 * Limits on |time - epoch|, past and future treated alike. Boundaries are inclusive
 * (exactly 3 days is still FRESH for a near-Earth object).
 *
 *     near-Earth (period < 225 min):  <= 3 d FRESH,  <= 7 d AGING,  <= 14 d STALE,  beyond UNSUPPORTED
 *     deep-space (period >= 225 min): <= 14 d FRESH, <= 30 d AGING, <= 60 d STALE,  beyond UNSUPPORTED
 *
 * The rationale is in docs/science.md ("Propagation bounds").
 */
object PropagationBounds {
    const val NEAR_FRESH_DAYS: Double = 3.0
    const val NEAR_AGING_DAYS: Double = 7.0
    const val NEAR_STALE_DAYS: Double = 14.0
    const val DEEP_FRESH_DAYS: Double = 14.0
    const val DEEP_AGING_DAYS: Double = 30.0
    const val DEEP_STALE_DAYS: Double = 60.0

    /** Classifies [at] for [elements]; [EpochSpan.UNSUPPORTED] when the elements are invalid. */
    fun classify(elements: GpElements, at: Instant): EpochSpan {
        val deep = isDeepSpace(elements) ?: return EpochSpan.UNSUPPORTED
        return classify(deep, elements.epoch, at)
    }

    /** As [classify], for a known orbit regime. */
    fun classify(isDeepSpace: Boolean, epoch: Instant, at: Instant): EpochSpan {
        val days = absDays(epoch, at)
        return if (isDeepSpace) {
            when {
                days <= DEEP_FRESH_DAYS -> EpochSpan.FRESH
                days <= DEEP_AGING_DAYS -> EpochSpan.AGING
                days <= DEEP_STALE_DAYS -> EpochSpan.STALE
                else -> EpochSpan.UNSUPPORTED
            }
        } else {
            when {
                days <= NEAR_FRESH_DAYS -> EpochSpan.FRESH
                days <= NEAR_AGING_DAYS -> EpochSpan.AGING
                days <= NEAR_STALE_DAYS -> EpochSpan.STALE
                else -> EpochSpan.UNSUPPORTED
            }
        }
    }

    /** The largest supported |time - epoch| [days] for the orbit regime: the STALE limit. */
    fun maxSupportedDays(isDeepSpace: Boolean): Double = if (isDeepSpace) DEEP_STALE_DAYS else NEAR_STALE_DAYS

    /** First and last instant that are not [EpochSpan.UNSUPPORTED] for [elements], or `null` for invalid elements. */
    fun supportedRange(elements: GpElements): Pair<Instant, Instant>? {
        val deep = isDeepSpace(elements) ?: return null
        val limit = Duration.ofSeconds((maxSupportedDays(deep) * 86400.0).toLong())
        return Pair(elements.epoch.minus(limit), elements.epoch.plus(limit))
    }

    /** SGP4's regime for [elements] (period >= 225 min), or `null` for invalid elements. */
    fun isDeepSpace(elements: GpElements): Boolean? = OrbitFacts.summary(elements)?.isDeepSpace

    private fun absDays(epoch: Instant, at: Instant): Double {
        val dSec = at.epochSecond - epoch.epochSecond
        val dNano = at.nano - epoch.nano
        return kotlin.math.abs(dSec.toDouble() + dNano * 1.0e-9) / 86400.0
    }
}
