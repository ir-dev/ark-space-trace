package ark.spacetrace.orbit

import ark.spacetrace.orbit.sgp4.Sgp4Scratch
import java.time.Instant
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Settings of a pass search.
 *
 * @property windowHours length of the search window [h]; clamped to 1..72.
 * @property horizonDeg elevation [deg] of the horizon the object must clear. The default 0 is a
 *   FLAT, geometric horizon: no hills, no buildings, no atmospheric refraction.
 * @property visibleMinElevationDeg elevation [deg] from which a pass is called comfortably visible.
 * @property darkSunElevationDeg the sky counts as dark while the Sun's elevation is at or below
 *   this value [deg] (default: end of civil twilight, -6).
 * @property maxPasses stop after this many passes (at least 1).
 * @property maxPropagations upper bound on SGP4 evaluations for one search (at least 1).
 */
data class PassSearchConfig(
    val windowHours: Double = 48.0,
    val horizonDeg: Double = 0.0,
    val visibleMinElevationDeg: Double = 10.0,
    val darkSunElevationDeg: Double = -6.0,
    val maxPasses: Int = 30,
    val maxPropagations: Int = 200_000,
)

/** The object's place in the observer's sky at one moment of a pass (conventions as [LookAngles]). */
data class PassPoint(val at: Instant, val azimuthDeg: Double, val elevationDeg: Double, val rangeKm: Double)

/** A closed time interval, UTC. */
data class IlluminatedInterval(val start: Instant, val end: Instant)

/** Naked-eye outlook of a pass. A geometric statement only: brightness and weather are not modelled. */
enum class PassVisibility {
    /** At some moment the object is sunlit, the observer's sky is dark, and the object is at or above the visible elevation. */
    LIKELY_VISIBLE,
    /** The object is in the Earth's shadow for the whole pass. */
    NOT_SUNLIT,
    /** The object is sunlit at some time, but never while the observer's sky is dark. */
    SKY_TOO_BRIGHT,
    /** Sunlit under a dark sky at some time, but only below the visible elevation. */
    LOW_ONLY,
    /** Illumination could not be determined. */
    UNKNOWN,
}

/**
 * One pass: a continuous stay above the horizon inside the search window.
 *
 * @property rise crossing of the horizon upwards; `null` when the object was already above the
 *   horizon at the window start ([inProgressAtStart]).
 * @property culmination the highest point reached INSIDE the window (for a pass cut by a window
 *   edge this can be the edge itself).
 * @property set crossing of the horizon downwards; `null` when the object is still above the
 *   horizon at the window end ([continuesPastWindow]).
 * @property sunlitIntervals times within the pass when the centre of the Sun is visible from the
 *   object (boundary = middle of the penumbra, see [Shadow.sunCentreMarginRad]).
 * @property visibleIntervals times within the pass when the object is sunlit AND the observer's
 *   sky is dark AND the elevation is at least the visible elevation.
 */
data class Pass(
    val rise: PassPoint?,
    val culmination: PassPoint,
    val set: PassPoint?,
    val inProgressAtStart: Boolean,
    val continuesPastWindow: Boolean,
    val sunlitIntervals: List<IlluminatedInterval>,
    val visibleIntervals: List<IlluminatedInterval>,
    val visibility: PassVisibility,
)

/** Why a search covered less than the requested window. */
enum class PassTruncation {
    /** The window was cut at the last instant the elements are supported for ([PropagationBounds]). */
    BOUNDS_CLIPPED,
    /** [PassSearchConfig.maxPasses] passes were found. */
    MAX_PASSES,
    /** [PassSearchConfig.maxPropagations] was reached. */
    MAX_PROPAGATIONS,
    /** SGP4 stopped producing states inside the window (for example the object decays). */
    PROPAGATION_ERROR,
}

sealed interface PassSearchResult {
    /**
     * @property passes passes in time order, complete for [windowStart]..[windowEnd].
     * @property alwaysAboveHorizon the object never went below the horizon in the searched window
     *   (typical for a geostationary satellite); [passes] then holds one pass without rise and set.
     * @property neverAboveHorizon the object never came above the horizon in the searched window.
     * @property truncated the searched window is shorter than requested; see [truncation].
     * @property windowStart start of the searched window.
     * @property windowEnd end of the searched window (earlier than requested when [truncated]).
     * @property truncation why, when [truncated].
     * @property propagationError the SGP4 error, when [truncation] is [PassTruncation.PROPAGATION_ERROR].
     * @property span freshness of the elements at the far end of the searched window (never UNSUPPORTED).
     * @property propagations number of SGP4 evaluations used.
     */
    data class Passes(
        val passes: List<Pass>,
        val alwaysAboveHorizon: Boolean,
        val neverAboveHorizon: Boolean,
        val truncated: Boolean,
        val windowStart: Instant,
        val windowEnd: Instant,
        val truncation: PassTruncation? = null,
        val propagationError: Sgp4Error? = null,
        val span: EpochSpan = EpochSpan.FRESH,
        val propagations: Int = 0,
    ) : PassSearchResult

    /**
     * Nothing could be searched: a propagation error at the window start ([error]), a window that
     * starts outside [PropagationBounds] ([span] = UNSUPPORTED), or invalid input (both `null`).
     */
    data class Failed(val reason: String, val error: Sgp4Error?, val span: EpochSpan?) : PassSearchResult

    /** `isCancelled` returned true. */
    data object Cancelled : PassSearchResult
}

/**
 * Finds the passes of one object over one observer.
 *
 * Method (details and limits in docs/science.md): the elevation above the flat horizon is sampled
 * on a coarse grid whose step is 1/120 of the circular period at perigee height (20 s to 600 s).
 * Sign changes between samples are refined by bisection. Every local maximum of the samples that
 * stays below the horizon (and every local minimum that stays above it) is refined by a
 * golden-section search between its neighbours, so that a pass (or a dip) shorter than the grid
 * step is not missed. Culmination is refined by golden-section search, shadow and visibility
 * transitions by bisection. Refinements stop at brackets of 0.05 s (roots) and 0.1 s (extrema),
 * well inside the 1 s target. The window is swept in time order, so a search that stops early
 * (budget, pass limit, propagation error) still returns every pass before the reported window end.
 * Every time is a UTC [Instant]; nothing depends on a time zone or on local midnight.
 */
object PassPredictor {
    /** Smallest and largest coarse sampling step [s]. */
    const val MIN_STEP_S: Double = 20.0
    const val MAX_STEP_S: Double = 600.0
    /** Fraction of the perigee-height circular period used as the coarse step. */
    const val STEP_FRACTION_OF_PERIOD: Double = 1.0 / 120.0
    /** Final bracket width of the root refinements [s]. */
    const val ROOT_TOLERANCE_S: Double = 0.05
    /** Final bracket width of the extremum refinements [s]. */
    const val EXTREMUM_TOLERANCE_S: Double = 0.1

    fun search(
        p: Sgp4Propagator,
        observer: Geodetic,
        from: Instant,
        config: PassSearchConfig = PassSearchConfig(),
        isCancelled: () -> Boolean = { false },
    ): PassSearchResult {
        if (!observer.isValid()) return PassSearchResult.Failed("observer is not a valid WGS-84 position", null, null)
        if (!config.horizonDeg.isFinite() || abs(config.horizonDeg) >= 90.0 ||
            !config.visibleMinElevationDeg.isFinite() || !config.darkSunElevationDeg.isFinite()
        ) {
            return PassSearchResult.Failed("search configuration has a non-finite or out-of-range angle", null, null)
        }
        if (isCancelled()) return PassSearchResult.Cancelled
        return try {
            Search(p, observer, from, config, isCancelled).run()
        } catch (_: CancelStop) {
            PassSearchResult.Cancelled
        }
    }

    // ---- control flow signals (no stack traces: these are not errors) -------------------------
    private class CancelStop : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private class BudgetStop : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private class PropagationStop(val error: Sgp4Error) : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private class MaxPassesStop : RuntimeException() {
        override fun fillInStackTrace(): Throwable = this
    }

    private class Search(
        private val p: Sgp4Propagator,
        private val observer: Geodetic,
        private val from: Instant,
        private val cfg: PassSearchConfig,
        private val isCancelled: () -> Boolean,
    ) {
        private val deg = Math.PI / 180.0
        private val scratch = Sgp4Scratch()
        private val out = DoubleArray(3)
        private val minutes0 = p.minutesSinceEpoch(from)
        private val days0 = Frames.daysSinceJ2000(from)
        private val obsEcef = Frames.geodeticToEcef(observer)
        private val sinLat = sin(observer.latitudeDeg * deg)
        private val cosLat = cos(observer.latitudeDeg * deg)
        private val sinLon = sin(observer.longitudeDeg * deg)
        private val cosLon = cos(observer.longitudeDeg * deg)
        private val maxPropagations = max(1, cfg.maxPropagations)
        private val maxPasses = max(1, cfg.maxPasses)
        private val visibleMinDeg = max(cfg.visibleMinElevationDeg, cfg.horizonDeg)
        var propagations = 0

        // results of the last eval()
        private var elDeg = 0.0
        private var azDeg = 0.0
        private var rangeKm = 0.0
        private var marginRad = 0.0   // Sun-centre margin; NaN when not computable (internal only)

        private fun instantAt(tSec: Double): Instant = from.plusNanos(Math.round(tSec * 1.0e9))

        /** Propagates to [tSec] seconds after the window start and fills elDeg/azDeg/rangeKm (+ marginRad). */
        private fun eval(tSec: Double, withSun: Boolean = false) {
            if (propagations >= maxPropagations) throw BudgetStop()
            propagations++
            if ((propagations and 15) == 0 && isCancelled()) throw CancelStop()
            val err = p.propagateInto(minutes0 + tSec / 60.0, out, 0, false, scratch)
            if (err != null) throw PropagationStop(err)
            val days = days0 + tSec / 86400.0
            val g = Frames.gmstRadFromDaysSinceJ2000(days)
            val c = cos(g)
            val s = sin(g)
            val dx = c * out[0] + s * out[1] - obsEcef.x
            val dy = -s * out[0] + c * out[1] - obsEcef.y
            val dz = out[2] - obsEcef.z
            val e = -sinLon * dx + cosLon * dy
            val n = -sinLat * cosLon * dx - sinLat * sinLon * dy + cosLat * dz
            val u = cosLat * cosLon * dx + cosLat * sinLon * dy + sinLat * dz
            val horizontal = hypot(e, n)
            elDeg = atan2(u, horizontal) / deg
            var az = if (horizontal > 0.0) atan2(e, n) / deg else 0.0
            if (az < 0.0) az += 360.0
            if (az >= 360.0) az = 0.0
            azDeg = az
            rangeKm = sqrt(dx * dx + dy * dy + dz * dz)
            if (withSun) {
                val sun = SunModel.positionEciKmAtTt((days + Ephem.TT_MINUS_UTC_S / 86400.0) / 36525.0)
                marginRad = Shadow.sunCentreMarginRad(Vec3(out[0], out[1], out[2]), sun) ?: Double.NaN
            }
        }

        /** Elevation above the configured horizon [deg] at [tSec]. */
        private fun above(tSec: Double): Double {
            eval(tSec)
            return elDeg - cfg.horizonDeg
        }

        private fun sunElevationDeg(tSec: Double): Double {
            val days = days0 + tSec / 86400.0
            val sun = SunModel.positionEciKmAtTt((days + Ephem.TT_MINUS_UTC_S / 86400.0) / 36525.0)
            val g = Frames.gmstRadFromDaysSinceJ2000(days)
            val c = cos(g)
            val s = sin(g)
            val dx = c * sun.x + s * sun.y - obsEcef.x
            val dy = -s * sun.x + c * sun.y - obsEcef.y
            val dz = sun.z - obsEcef.z
            val e = -sinLon * dx + cosLon * dy
            val n = -sinLat * cosLon * dx - sinLat * sinLon * dy + cosLat * dz
            val u = cosLat * cosLon * dx + cosLat * sinLon * dy + sinLat * dz
            return atan2(u, hypot(e, n)) / deg
        }

        /** Root of [f] in [lo, hi], given that f(lo) and f(hi) differ in sign ([loNegative] = f(lo) < 0). */
        private inline fun bisect(lo0: Double, hi0: Double, loNegative: Boolean, f: (Double) -> Double): Double {
            var lo = lo0
            var hi = hi0
            while (hi - lo > ROOT_TOLERANCE_S) {
                val mid = 0.5 * (lo + hi)
                val negative = f(mid) < 0.0
                if (negative == loNegative) lo = mid else hi = mid
            }
            return 0.5 * (lo + hi)
        }

        /** Golden-section search for the maximum of sign * above(t) in [a, b]; returns the time. */
        private fun goldenMax(a0: Double, b0: Double, sign: Double): Double {
            val invPhi = 0.6180339887498949
            var a = a0
            var b = b0
            var c = b - invPhi * (b - a)
            var d = a + invPhi * (b - a)
            var fc = sign * above(c)
            var fd = sign * above(d)
            while (b - a > EXTREMUM_TOLERANCE_S) {
                if (fc > fd) {
                    b = d
                    d = c
                    fd = fc
                    c = b - invPhi * (b - a)
                    fc = sign * above(c)
                } else {
                    a = c
                    c = d
                    fc = fd
                    d = a + invPhi * (b - a)
                    fd = sign * above(d)
                }
            }
            return 0.5 * (a + b)
        }

        fun run(): PassSearchResult {
            // ---- window and propagation bounds ------------------------------------------------
            val epoch = p.elements.epoch
            val startSpan = PropagationBounds.classify(p.isDeepSpace, epoch, from)
            if (startSpan == EpochSpan.UNSUPPORTED) {
                return PassSearchResult.Failed(
                    "the window starts more than ${PropagationBounds.maxSupportedDays(p.isDeepSpace)} days from the element epoch",
                    null, EpochSpan.UNSUPPORTED,
                )
            }
            val hours = if (cfg.windowHours.isFinite()) min(72.0, max(1.0, cfg.windowHours)) else 48.0
            var window = hours * 3600.0
            var boundsTruncation: PassTruncation? = null
            val limitSec = PropagationBounds.maxSupportedDays(p.isDeepSpace) * 86400.0
            val secondsToLimit = limitSec - minutes0 * 60.0 // time left until epoch + limit
            if (window > secondsToLimit) {
                window = max(0.0, secondsToLimit)
                boundsTruncation = PassTruncation.BOUNDS_CLIPPED
            }
            if (window < 1.0) return finish(ArrayList(), 0.0, PassTruncation.BOUNDS_CLIPPED, null, false)

            // ---- coarse grid --------------------------------------------------------------------
            // t_k = min(k * step, window) for k = 0..n; t_(-1) = -step and t_(n+1) = window + step are
            // padding samples just outside the window, used only to recognise an extremum at an edge.
            val step = coarseStepSeconds()
            val n = max(1, ceil(window / step - 1.0e-9).toInt())
            fun timeOf(k: Int): Double = when {
                k < 0 -> -step
                k <= n -> min(k * step, window)
                else -> window + step
            }

            val first: Double
            try {
                first = above(0.0)
            } catch (stop: PropagationStop) {
                return PassSearchResult.Failed("SGP4 gives no state at the window start: ${stop.error}", stop.error, startSpan)
            } catch (_: BudgetStop) {
                return finish(ArrayList(), 0.0, PassTruncation.MAX_PROPAGATIONS, null, false)
            }
            var fPrev2 = try {
                above(-step)
            } catch (_: PropagationStop) {
                Double.NaN // no edge check at the window start
            } catch (_: BudgetStop) {
                Double.NaN
            }
            var fPrev = first

            // ---- chronological sweep: every root is handled as soon as it is known --------------
            val passes = ArrayList<Pass>()
            var isAbove = first >= 0.0
            var segStart = 0.0
            var openStart = isAbove
            var lastSet = 0.0   // set time of the last pass built
            var done = 0.0      // the sweep is complete up to this time
            var hardStop: PassTruncation? = null
            var stopError: Sgp4Error? = null

            fun onRoot(t: Double, rising: Boolean) {
                if (rising && !isAbove) {
                    if (passes.size >= maxPasses) throw MaxPassesStop()
                    isAbove = true
                    segStart = t
                    openStart = false
                } else if (!rising && isAbove) {
                    passes.add(buildPass(segStart, t, openStart, false, step)) // on a stop the segment stays open
                    isAbove = false
                    lastSet = t
                }
            }

            try {
                var k = 1
                while (k <= n + 1) {
                    val tk = timeOf(k)
                    val t0 = timeOf(k - 1)
                    val tm = timeOf(k - 2)
                    val fk = if (k <= n) {
                        above(tk)
                    } else {
                        try {
                            above(tk)
                        } catch (_: PropagationStop) {
                            Double.NaN // no edge check at the window end
                        }
                    }
                    // (1) a local extremum at sample k-1 that does not cross the horizon on the grid:
                    //     look between the samples for a short pass (or a short dip below the horizon)
                    if (!fPrev2.isNaN() && !fk.isNaN() && tk > tm) {
                        if (fPrev2 < 0.0 && fPrev < 0.0 && fk < 0.0 && fPrev > fPrev2 && fPrev >= fk) {
                            val tPeak = goldenMax(tm, tk, 1.0)
                            if (tPeak > 0.0 && tPeak < window && above(tPeak) > 0.0) {
                                val lo = if (tPeak > t0) t0 else tm
                                val hi = if (tPeak < t0) t0 else tk
                                val rise = bisect(lo, tPeak, true) { above(it) }
                                val set = bisect(tPeak, hi, false) { above(it) }
                                if (rise >= 0.0 && set <= window) {
                                    onRoot(rise, true)
                                    onRoot(set, false)
                                }
                            }
                        } else if (fPrev2 >= 0.0 && fPrev >= 0.0 && fk >= 0.0 && fPrev < fPrev2 && fPrev <= fk) {
                            val tDip = goldenMax(tm, tk, -1.0)
                            if (tDip > 0.0 && tDip < window && above(tDip) < 0.0) {
                                val lo = if (tDip > t0) t0 else tm
                                val hi = if (tDip < t0) t0 else tk
                                val set = bisect(lo, tDip, false) { above(it) }
                                val rise = bisect(tDip, hi, true) { above(it) }
                                if (set >= 0.0 && rise <= window) {
                                    onRoot(set, false)
                                    onRoot(rise, true)
                                }
                            }
                        }
                    }
                    // (2) a horizon crossing between samples k-1 and k
                    if (k <= n && (fPrev < 0.0) != (fk < 0.0)) {
                        onRoot(bisect(t0, tk, fPrev < 0.0) { above(it) }, fPrev < 0.0)
                    }
                    done = if (k <= n) t0 else window
                    fPrev2 = fPrev
                    fPrev = fk
                    k++
                }
            } catch (stop: PropagationStop) {
                hardStop = PassTruncation.PROPAGATION_ERROR
                stopError = stop.error
            } catch (_: BudgetStop) {
                hardStop = PassTruncation.MAX_PROPAGATIONS
            } catch (_: MaxPassesStop) {
                hardStop = PassTruncation.MAX_PASSES
            }

            // ---- close the search ---------------------------------------------------------------
            if (hardStop == PassTruncation.MAX_PASSES) {
                return finish(passes, lastSet, hardStop, null, false)
            }
            if (hardStop != null) {
                var searchedEnd = max(done, lastSet)
                if (isAbove) {
                    // a pass is under way where the search stopped: report it up to `done` if it can
                    // still be described, otherwise end the searched window where it begins
                    var built = false
                    if (done > segStart + 1.0 && passes.size < maxPasses) {
                        try {
                            passes.add(buildPass(segStart, done, openStart, true, step))
                            built = true
                        } catch (_: PropagationStop) {
                        } catch (_: BudgetStop) {
                        }
                    }
                    searchedEnd = if (built) done else segStart
                }
                return finish(passes, searchedEnd, hardStop, stopError, false)
            }
            var always = false
            if (isAbove) {
                if (passes.size >= maxPasses) return finish(passes, lastSet, PassTruncation.MAX_PASSES, null, false)
                try {
                    passes.add(buildPass(segStart, window, openStart, true, step))
                    always = openStart && passes.size == 1
                } catch (stop: PropagationStop) {
                    return finish(passes, segStart, PassTruncation.PROPAGATION_ERROR, stop.error, false)
                } catch (_: BudgetStop) {
                    return finish(passes, segStart, PassTruncation.MAX_PROPAGATIONS, null, false)
                }
            }
            return finish(passes, window, boundsTruncation, null, always)
        }

        private fun finish(
            passes: List<Pass>, searchedEnd: Double, truncation: PassTruncation?, error: Sgp4Error?, always: Boolean,
        ): PassSearchResult {
            val end = instantAt(searchedEnd)
            val spanEnd = PropagationBounds.classify(p.isDeepSpace, p.elements.epoch, end)
            val spanStart = PropagationBounds.classify(p.isDeepSpace, p.elements.epoch, from)
            var span = if (spanEnd.ordinal > spanStart.ordinal) spanEnd else spanStart
            if (span == EpochSpan.UNSUPPORTED) span = EpochSpan.STALE // rounding at the clipped edge
            return PassSearchResult.Passes(
                passes = passes,
                alwaysAboveHorizon = always,
                neverAboveHorizon = passes.isEmpty() && searchedEnd > 0.0,
                truncated = truncation != null,
                windowStart = from,
                windowEnd = end,
                truncation = truncation,
                propagationError = error,
                span = span,
                propagations = propagations,
            )
        }

        /** Coarse step: a fixed fraction of the period of a circular orbit at perigee height, clamped. */
        private fun coarseStepSeconds(): Double {
            val s = OrbitFacts.summary(p.elements)
            val perigeeRadiusKm = if (s != null) max(Earth.SGP4_WGS72_RADIUS_KM, s.perigeeAltitudeKm + Earth.SGP4_WGS72_RADIUS_KM) else Earth.SGP4_WGS72_RADIUS_KM
            val mu = 398600.8
            val periodAtPerigeeS = 2.0 * Math.PI * sqrt(perigeeRadiusKm * perigeeRadiusKm * perigeeRadiusKm / mu)
            return min(MAX_STEP_S, max(MIN_STEP_S, periodAtPerigeeS * STEP_FRACTION_OF_PERIOD))
        }

        private fun pointAt(tSec: Double): PassPoint {
            eval(tSec)
            return PassPoint(instantAt(tSec), azDeg, elDeg, rangeKm)
        }

        private fun buildPass(s: Double, e: Double, openStart: Boolean, openEnd: Boolean, step: Double): Pass {
            val rise = if (openStart) null else pointAt(s)
            val set = if (openEnd) null else pointAt(e)

            // ---- fine grid over the pass --------------------------------------------------------
            val sub = min(step, 60.0)
            val m = max(8, ceil((e - s) / sub).toInt())
            var times = DoubleArray(m + 1) { s + (e - s) * it / m }
            var el = DoubleArray(m + 1)
            var margin = DoubleArray(m + 1)
            var best = 0
            for (j in 0..m) {
                eval(times[j], withSun = true)
                el[j] = elDeg
                margin[j] = marginRad
                if (el[j] > el[best]) best = j
            }
            // ---- culmination --------------------------------------------------------------------
            val a = times[max(0, best - 1)]
            val b = times[min(m, best + 1)]
            val tc = if (b - a > EXTREMUM_TOLERANCE_S) goldenMax(a, b, 1.0) else 0.5 * (a + b)
            eval(tc, withSun = true)
            var tCulm = tc
            var culmEl = elDeg
            var culmMargin = marginRad
            var culmination = PassPoint(instantAt(tc), azDeg, elDeg, rangeKm)
            if (el[best] > culmEl) {
                // flat or edge maximum: keep the best grid sample
                tCulm = times[best]
                eval(tCulm, withSun = true)
                culmEl = elDeg
                culmMargin = marginRad
                culmination = PassPoint(instantAt(tCulm), azDeg, elDeg, rangeKm)
            }
            // insert the culmination into the grid so a short stay above the visible elevation is seen
            if (times.none { abs(it - tCulm) < 1.0e-6 }) {
                val idx = times.indexOfFirst { it > tCulm }.let { if (it < 0) times.size else it }
                times = insert(times, idx, tCulm)
                el = insert(el, idx, culmEl)
                margin = insert(margin, idx, culmMargin)
            }

            // ---- intervals ----------------------------------------------------------------------
            val unknownSun = margin.any { it.isNaN() }
            val sunlit = if (unknownSun) ArrayList<DoubleArray>() else intervals(times, margin) { tt ->
                eval(tt, withSun = true)
                if (marginRad.isNaN()) throw PropagationStop(Sgp4Error.NON_FINITE)
                marginRad
            }
            // The whole pass is above the horizon by construction (its end points are crossings located
            // to within the root tolerance), so a visible elevation at or below the horizon excludes nothing.
            val high = if (visibleMinDeg <= cfg.horizonDeg) {
                arrayListOf(doubleArrayOf(times[0], times[times.size - 1]))
            } else {
                intervals(times, DoubleArray(times.size) { el[it] - visibleMinDeg }) { tt ->
                    eval(tt)
                    elDeg - visibleMinDeg
                }
            }
            val dark = intervals(times, DoubleArray(times.size) { cfg.darkSunElevationDeg - sunElevationDeg(times[it]) }) { tt ->
                cfg.darkSunElevationDeg - sunElevationDeg(tt)
            }
            val sunlitDark = intersect(sunlit, dark)
            val visible = intersect(sunlitDark, high)
            val visibility = when {
                unknownSun -> PassVisibility.UNKNOWN
                sunlit.isEmpty() -> PassVisibility.NOT_SUNLIT
                sunlitDark.isEmpty() -> PassVisibility.SKY_TOO_BRIGHT
                visible.isEmpty() -> PassVisibility.LOW_ONLY
                else -> PassVisibility.LIKELY_VISIBLE
            }
            return Pass(
                rise = rise,
                culmination = culmination,
                set = set,
                inProgressAtStart = openStart,
                continuesPastWindow = openEnd,
                sunlitIntervals = sunlit.map { IlluminatedInterval(instantAt(it[0]), instantAt(it[1])) },
                visibleIntervals = visible.map { IlluminatedInterval(instantAt(it[0]), instantAt(it[1])) },
                visibility = visibility,
            )
        }

        private fun insert(a: DoubleArray, idx: Int, v: Double): DoubleArray {
            val r = DoubleArray(a.size + 1)
            System.arraycopy(a, 0, r, 0, idx)
            r[idx] = v
            System.arraycopy(a, idx, r, idx + 1, a.size - idx)
            return r
        }

        /**
         * Intervals [start, end] (seconds) on which g >= 0, given samples g(times[j]) = values[j];
         * each sign change between neighbouring samples is refined with [g] by bisection.
         */
        private inline fun intervals(times: DoubleArray, values: DoubleArray, g: (Double) -> Double): ArrayList<DoubleArray> {
            val result = ArrayList<DoubleArray>()
            var on = values[0] >= 0.0
            var start = times[0]
            for (j in 0 until times.size - 1) {
                val va = values[j] >= 0.0
                val vb = values[j + 1] >= 0.0
                if (va != vb) {
                    val root = bisect(times[j], times[j + 1], !va, g)
                    if (on) {
                        result.add(doubleArrayOf(start, root))
                        on = false
                    } else {
                        start = root
                        on = true
                    }
                }
            }
            if (on) result.add(doubleArrayOf(start, times[times.size - 1]))
            return result
        }

        private fun intersect(a: List<DoubleArray>, b: List<DoubleArray>): ArrayList<DoubleArray> {
            val result = ArrayList<DoubleArray>()
            var i = 0
            var j = 0
            while (i < a.size && j < b.size) {
                val lo = max(a[i][0], b[j][0])
                val hi = min(a[i][1], b[j][1])
                if (hi > lo) result.add(doubleArrayOf(lo, hi))
                if (a[i][1] < b[j][1]) i++ else j++
            }
            return result
        }
    }
}
