package ark.spacetrace.sky

import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.Eligibility
import ark.spacetrace.orbit.BrightStars
import ark.spacetrace.orbit.EpochSpan
import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.orbit.MoonModel
import ark.spacetrace.orbit.ObjectStateResult
import ark.spacetrace.orbit.OrbitFacts
import ark.spacetrace.orbit.OrbitSummary
import ark.spacetrace.orbit.PassPredictor
import ark.spacetrace.orbit.PassSearchConfig
import ark.spacetrace.orbit.PassSearchResult
import ark.spacetrace.orbit.PropagationBounds
import ark.spacetrace.orbit.Sgp4Init
import ark.spacetrace.orbit.Sgp4Propagator
import ark.spacetrace.orbit.Shadow
import ark.spacetrace.orbit.SkyDarkness
import ark.spacetrace.orbit.StateCalculator
import ark.spacetrace.orbit.SunModel
import ark.spacetrace.orbit.Vec3
import ark.spacetrace.pose.Angles
import java.time.Instant
import java.util.Collections
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * What is in the sky: holds one SGP4 propagator per usable catalogue object and answers, for an
 * observer and a time, where each object is and how it stands for a naked-eye observer.
 *
 * Every position comes from `:orbit-core`'s tested pipeline ([StateCalculator.compute]); this class
 * adds no astronomy of its own beyond the visibility states of [SkyVisibility].
 *
 * Thread-safe after construction (propagators are immutable). Never throws for bad data: it
 * reports. An object that cannot be propagated is listed in [skipped]; one that has no state at a
 * requested time is listed in [SkySnapshot.failed].
 *
 * @param objects the catalogue. When a catalogue number appears more than once the first
 *   occurrence is used.
 * @property config thresholds of the visibility states, also used for pass searches.
 */
class SkyEngine(objects: List<CatalogObject>, val config: SkyConfig = SkyConfig()) {

    private class Entry(val id: Long, val propagator: Sgp4Propagator)

    private val entries: List<Entry>
    private val byId: Map<Long, Entry>

    /** Objects with a working propagator, in catalogue order. */
    val ids: Set<Long>

    /**
     * Objects without a propagator, and why. Checked in this order: the catalogue's eligibility
     * ([SkySkipReason.NOT_ELIGIBLE], or [SkySkipReason.NO_ELEMENTS] when that is the catalogue's
     * reason), a missing element set, the epoch text, `Sgp4Propagator.create`.
     */
    val skipped: Map<Long, SkySkipReason>

    /** `max(visibleMinElevationDeg, horizonDeg)`, as `PassPredictor` applies it. */
    private val visibleMinDeg: Double = max(config.visibleMinElevationDeg, config.horizonDeg)

    init {
        val usable = ArrayList<Entry>()
        val index = LinkedHashMap<Long, Entry>()
        val refused = LinkedHashMap<Long, SkySkipReason>()
        for (o in objects) {
            if (index.containsKey(o.id) || refused.containsKey(o.id)) continue
            val propagator = try {
                buildPropagator(o, refused)
            } catch (_: RuntimeException) {
                // orbit-core reports bad elements instead of throwing; this is a last line of
                // defence so that one unexpected record can never stop the whole catalogue
                refused[o.id] = SkySkipReason.REJECTED_ELEMENTS
                null
            } ?: continue
            val entry = Entry(o.id, propagator)
            usable.add(entry)
            index[o.id] = entry
        }
        entries = usable
        byId = index
        ids = Collections.unmodifiableSet(index.keys)
        skipped = Collections.unmodifiableMap(refused)
    }

    /** The propagator of [o]; or `null`, with the reason written to [refused]. */
    private fun buildPropagator(o: CatalogObject, refused: MutableMap<Long, SkySkipReason>): Sgp4Propagator? {
        val reason = when {
            o.eligibility == Eligibility.NO_ELEMENTS -> SkySkipReason.NO_ELEMENTS
            o.eligibility != Eligibility.ELIGIBLE -> SkySkipReason.NOT_ELIGIBLE
            else -> {
                val record = o.elements
                val elements = record?.let { GpConvert.toElements(it) }
                when {
                    record == null -> SkySkipReason.NO_ELEMENTS
                    elements == null -> SkySkipReason.BAD_EPOCH
                    else -> when (val init = Sgp4Propagator.create(elements)) {
                        is Sgp4Init.Ok -> return init.propagator
                        is Sgp4Init.Rejected -> SkySkipReason.REJECTED_ELEMENTS
                    }
                }
            }
        }
        refused[o.id] = reason
        return null
    }

    /** True when [id] has a working propagator. */
    fun has(id: Long): Boolean = byId.containsKey(id)

    /**
     * The sky of [observer] at [at] (UTC).
     *
     * [ids] == null: every usable object, in catalogue order. Otherwise the listed objects in the
     * order given (repeats collapsed); unknown ids are ignored. Out-of-bounds/failed objects go to
     * [SkySnapshot.failed], never into [SkySnapshot.objects]. The Sun's position is computed once
     * for the whole snapshot; the Moon and the 58 bright stars are always included.
     *
     * @throws IllegalArgumentException only for an invalid observer (non-finite, or latitude
     *   outside -90..90).
     */
    fun snapshot(at: Instant, observer: Geodetic, ids: Collection<Long>? = null): SkySnapshot {
        require(observer.isValid()) { "observer is not a valid WGS-84 position" }
        val sunEciKm = SunModel.positionEciKm(at)
        // A valid observer always gives a finite elevation. Should it ever not, the sky is treated
        // as daylight: nothing is then called potentially visible.
        val sunElevationDeg = SkyDarkness.sunElevationDeg(observer, at).let { if (it.isFinite()) it else 90.0 }
        val light = when {
            sunElevationDeg > 0.0 -> SkyLight.DAY
            sunElevationDeg > config.darkSunElevationDeg -> SkyLight.TWILIGHT
            else -> SkyLight.DARK
        }
        val dark = sunElevationDeg <= config.darkSunElevationDeg

        val selected: Collection<Entry> = if (ids == null) entries else LinkedHashSet(ids).mapNotNull { byId[it] }
        val states = ArrayList<SkyObjectState>(selected.size)
        val failed = LinkedHashMap<Long, SkyFailure>()
        for (e in selected) {
            objectState(e, at, observer, sunEciKm, dark, failed)?.let { states.add(it) }
        }
        return SkySnapshot(
            at = at,
            observer = observer,
            objects = states,
            failed = failed,
            sunElevationDeg = sunElevationDeg,
            light = light,
            moon = moon(at, observer, sunEciKm),
            stars = stars(at, observer),
        )
    }

    /** The state of [e]; or `null`, with the reason written to [failed]. */
    private fun objectState(
        e: Entry, at: Instant, observer: Geodetic, sunEciKm: Vec3, dark: Boolean, failed: MutableMap<Long, SkyFailure>,
    ): SkyObjectState? {
        val state = when (val r = StateCalculator.compute(e.propagator, at, observer)) {
            is ObjectStateResult.Ok -> r.state
            is ObjectStateResult.OutOfBounds -> null.also { failed[e.id] = SkyFailure.OUT_OF_BOUNDS }
            is ObjectStateResult.PropagationFailed -> null.also { failed[e.id] = SkyFailure.PROPAGATION_FAILED }
            // not reachable: the caller has checked the observer
            is ObjectStateResult.InvalidObserver -> null.also { failed[e.id] = SkyFailure.PROPAGATION_FAILED }
        } ?: return null
        val look = state.look
        val altitudeKm = state.subPoint.heightKm
        if (look == null || !look.azimuthDeg.isFinite() || !look.elevationDeg.isFinite() || !look.rangeKm.isFinite() ||
            !look.rangeRateKmS.isFinite() || !altitudeKm.isFinite() || !state.inertialSpeedKmS.isFinite()
        ) {
            failed[e.id] = SkyFailure.PROPAGATION_FAILED
            return null
        }
        val sunlit = sunlit(state.positionTemeKm, sunEciKm)
        val visibility = when {
            !(look.elevationDeg > config.horizonDeg) -> SkyVisibility.BELOW_HORIZON
            sunlit == null -> SkyVisibility.UNKNOWN
            !sunlit -> SkyVisibility.NOT_SUNLIT
            !dark -> SkyVisibility.ABOVE_HORIZON_BRIGHT_SKY
            look.elevationDeg < visibleMinDeg -> SkyVisibility.ABOVE_HORIZON_LOW
            else -> SkyVisibility.POTENTIALLY_VISIBLE
        }
        return SkyObjectState(
            id = e.id,
            at = at,
            azimuthDeg = look.azimuthDeg,
            elevationDeg = look.elevationDeg,
            rangeKm = look.rangeKm,
            rangeRateKmS = look.rangeRateKmS,
            altitudeKm = altitudeKm,
            inertialSpeedKmS = state.inertialSpeedKmS,
            visibility = visibility,
            sunlit = sunlit,
            span = state.span,
        )
    }

    /**
     * `PassPredictor`'s criterion: the centre of the Sun is visible from the object, i.e. the
     * Sun-centre margin is not negative (its `sunlitIntervals` are the times with margin >= 0).
     */
    private fun sunlit(satTemeKm: Vec3, sunEciKm: Vec3): Boolean? =
        Shadow.sunCentreMarginRad(satTemeKm, sunEciKm)?.let { if (it.isNaN()) null else it >= 0.0 }

    private fun moon(at: Instant, observer: Geodetic, sunEciKm: Vec3): MoonInSky? {
        val moonEciKm = MoonModel.positionEciKm(at)
        val look = MoonModel.look(observer, at)
        val fraction = MoonPhase.illuminatedFraction(sunEciKm, moonEciKm) ?: return null
        val waxing = MoonPhase.waxing(sunEciKm, moonEciKm, at) ?: return null
        if (!look.azimuthDeg.isFinite() || !look.elevationDeg.isFinite() || !fraction.isFinite()) return null
        return MoonInSky(look.azimuthDeg, look.elevationDeg, fraction, waxing)
    }

    private fun stars(at: Instant, observer: Geodetic): List<StarInSky> {
        val out = ArrayList<StarInSky>(BrightStars.stars.size)
        for (star in BrightStars.stars) {
            val d = BrightStars.direction(star, observer, at) ?: continue
            if (!d.azimuthDeg.isFinite() || !d.elevationDeg.isFinite() || !star.vMag.isFinite()) continue
            out.add(StarInSky(star.name, star.vMag, d.azimuthDeg, d.elevationDeg))
        }
        return out
    }

    /**
     * Sampled sky path of [id] between [from] and [to] (both ends included): one sample at
     * `from + k * stepSeconds` and one at [to]. Samples that fail or are out of bounds are
     * omitted, so the list can be shorter than the grid and can be empty.
     *
     * Limits:
     *  - at most [MAX_TRACK_SAMPLES] grid samples: when the interval needs more, the step is
     *    widened to `(to - from) / (MAX_TRACK_SAMPLES - 1)` so that the whole interval is still
     *    covered;
     *  - where two neighbouring samples are more than [SkyConfig.trackMaxSeparationDeg] apart in
     *    the sky (a low satellite passing overhead moves about 1 deg/s), samples are added
     *    half-way, repeatedly, until they are closer, a new sample would be less than
     *    [MIN_REFINE_SECONDS] from its neighbours, or the list holds [MAX_TRACK_POINTS] points.
     *    This keeps a drawn path smooth and keeps [SkyChart.polyline] from reading a fast stretch
     *    as a gap. The grid samples are always all present; the added ones lie between them.
     *
     * Empty for an unknown id, an invalid observer, `to` before `from`, or a step that is not a
     * positive finite number.
     *
     * @param stepSeconds grid step [s].
     */
    fun track(id: Long, observer: Geodetic, from: Instant, to: Instant, stepSeconds: Double = 20.0): List<TrackPoint> {
        val maxSeparationDeg = config.trackMaxSeparationDeg
        val e = byId[id] ?: return emptyList()
        if (!observer.isValid() || !stepSeconds.isFinite() || stepSeconds <= 0.0) return emptyList()
        val duration = secondsBetween(from, to)
        if (!duration.isFinite() || duration < 0.0) return emptyList()

        var intervals = ceil(duration / stepSeconds - 1.0e-9).toLong().coerceAtLeast(0L)
        var step = stepSeconds
        if (intervals > MAX_TRACK_SAMPLES - 1) {
            intervals = (MAX_TRACK_SAMPLES - 1).toLong()
            step = duration / intervals
        }
        val grid = ArrayList<TrackPoint>(intervals.toInt() + 1)
        for (k in 0..intervals.toInt()) {
            val at = if (k.toLong() == intervals) to else plusSeconds(from, k * step)
            sample(e, observer, at)?.let { grid.add(it) }
        }
        if (!(maxSeparationDeg > 0.0) || grid.size < 2) return grid

        val out = ArrayList<TrackPoint>(grid.size + 16)
        out.add(grid[0])
        for (i in 1 until grid.size) {
            refine(e, observer, grid[i - 1], grid[i], maxSeparationDeg, grid.size - i, out)
            out.add(grid[i])
        }
        return out
    }

    /**
     * Adds to [out] the samples needed strictly between [a] and [b] (in time order), leaving room
     * for the [reserved] grid points still to come.
     */
    private fun refine(e: Entry, observer: Geodetic, a: TrackPoint, b: TrackPoint, maxSeparationDeg: Double, reserved: Int, out: MutableList<TrackPoint>) {
        if (out.size + reserved >= MAX_TRACK_POINTS) return
        val gap = secondsBetween(a.at, b.at)
        if (gap < 2.0 * MIN_REFINE_SECONDS) return
        if (Angles.separationDeg(a.azimuthDeg, a.elevationDeg, b.azimuthDeg, b.elevationDeg) <= maxSeparationDeg) return
        val mid = sample(e, observer, plusSeconds(a.at, 0.5 * gap)) ?: return
        refine(e, observer, a, mid, maxSeparationDeg, reserved + 1, out)
        if (out.size + reserved < MAX_TRACK_POINTS) {
            out.add(mid)
            refine(e, observer, mid, b, maxSeparationDeg, reserved, out)
        }
    }

    private fun sample(e: Entry, observer: Geodetic, at: Instant): TrackPoint? {
        val state = (StateCalculator.compute(e.propagator, at, observer) as? ObjectStateResult.Ok)?.state ?: return null
        val look = state.look ?: return null
        if (!look.azimuthDeg.isFinite() || !look.elevationDeg.isFinite()) return null
        return TrackPoint(at, look.azimuthDeg, look.elevationDeg, sunlit(state.positionTemeKm, SunModel.positionEciKm(at)))
    }

    /**
     * Passes of [id] over [observer] in the [windowHours] after [from], by `PassPredictor`, with
     * this engine's [config] for the horizon, the visible elevation and the dark-sky limit.
     * `PassPredictor` clamps the window to 1..72 h. `null` for an unknown id; every other problem
     * is a [PassSearchResult.Failed].
     */
    fun passes(
        id: Long,
        observer: Geodetic,
        from: Instant,
        windowHours: Double = 48.0,
        isCancelled: () -> Boolean = { false },
    ): PassSearchResult? {
        val e = byId[id] ?: return null
        return PassPredictor.search(e.propagator, observer, from, searchConfig(windowHours, PassSearchConfig().maxPasses), isCancelled)
    }

    private fun searchConfig(windowHours: Double, maxPasses: Int) = PassSearchConfig(
        windowHours = windowHours,
        horizonDeg = config.horizonDeg,
        visibleMinElevationDeg = config.visibleMinElevationDeg,
        darkSunElevationDeg = config.darkSunElevationDeg,
        maxPasses = maxPasses,
    )

    /**
     * The pass above the horizon at [at], else the next one that begins within [searchHours]; with
     * its path from `max(rise, at - backMinutes)` to the set (or to the end of the searched window
     * for a pass that outlasts it), sampled as [track] does with [stepSeconds].
     *
     * So that a pass already in progress is described whole (its real rise and highest point, not
     * the edge of the search), the search starts one orbital period before [at], at most
     * [MAX_LOOK_BACK_HOURS] and never before the first instant the elements support. A pass that
     * began before that start has `rise == null`; its path then starts at `at - backMinutes`.
     * The search window is `PassPredictor`'s, so look-back plus [searchHours] is capped at 72 h.
     *
     * [backMinutes] is likewise capped at [MAX_LOOK_BACK_HOURS].
     *
     * `null` when there is no such pass, for an unknown id, an invalid observer or argument
     * (non-finite, `searchHours <= 0`, `backMinutes < 0`, `stepSeconds <= 0`), when [at] is outside
     * the time span the elements support, when the search fails, or when it is cancelled.
     */
    fun passTrack(
        id: Long,
        observer: Geodetic,
        at: Instant,
        searchHours: Double = 24.0,
        backMinutes: Double = 3.0,
        stepSeconds: Double = 10.0,
        isCancelled: () -> Boolean = { false },
    ): PassTrack? {
        val e = byId[id] ?: return null
        if (!observer.isValid()) return null
        if (!searchHours.isFinite() || searchHours <= 0.0 || !backMinutes.isFinite() || backMinutes < 0.0) return null
        if (!stepSeconds.isFinite() || stepSeconds <= 0.0) return null
        val p = e.propagator
        val supported = PropagationBounds.supportedRange(p.elements) ?: return null
        if (at.isBefore(supported.first) || at.isAfter(supported.second)) return null

        val backSeconds = min(backMinutes * 60.0, MAX_LOOK_BACK_HOURS * 3600.0)
        val lookBackSeconds = min(max(backSeconds, min(p.periodMinutes * 60.0, MAX_LOOK_BACK_HOURS * 3600.0)), secondsBetween(supported.first, at))
        val searchFrom = if (lookBackSeconds > 0.0) plusSeconds(at, -lookBackSeconds) else at
        val windowHours = searchHours + secondsBetween(searchFrom, at) / 3600.0
        val result = PassPredictor.search(p, observer, searchFrom, searchConfig(windowHours, PASS_TRACK_MAX_PASSES), isCancelled)
            as? PassSearchResult.Passes ?: return null

        val latestStart = plusSeconds(at, searchHours * 3600.0)
        for (pass in result.passes) {
            val start = pass.rise?.at ?: result.windowStart
            val end = pass.set?.at ?: result.windowEnd
            if (end.isBefore(at)) continue          // already over
            if (start.isAfter(latestStart)) break   // PassPredictor never searches less than 1 h
            val earliest = plusSeconds(at, -backSeconds)
            val pathStart = if (start.isBefore(earliest)) earliest else start
            val points = track(id, observer, pathStart, end, stepSeconds)
            if (points.isEmpty()) return null
            return PassTrack(pass, points, inProgress = !start.isAfter(at))
        }
        return null
    }

    /** Freshness of [id]'s elements at [at] (`PropagationBounds`), or `null` for an unknown id. */
    fun span(id: Long, at: Instant): EpochSpan? {
        val p = byId[id]?.propagator ?: return null
        return PropagationBounds.classify(p.isDeepSpace, p.elements.epoch, at)
    }

    /** Orbit facts of [id]'s mean elements (`OrbitFacts.summary`), or `null` for an unknown id. */
    fun orbitSummary(id: Long): OrbitSummary? = byId[id]?.let { OrbitFacts.summary(it.propagator.elements) }

    /** Epoch (UTC) of [id]'s element set, or `null` for an unknown id. */
    fun elementEpoch(id: Long): Instant? = byId[id]?.propagator?.elements?.epoch

    /**
     * The propagator this engine holds for [id], or `null` for an unknown id. It is immutable and
     * safe to share between threads, so other views of the same catalogue (the 3D scene,
     * `scene.OrbitScene`) use it instead of building a second propagator per object.
     */
    fun propagator(id: Long): Sgp4Propagator? = byId[id]?.propagator

    /**
     * Share (0..1) of usable objects whose elements still support [at] (span != UNSUPPORTED). The
     * UI uses it to choose "Now" vs "Replay". 0.0 when the engine holds no usable object.
     */
    fun supportedFraction(at: Instant): Double {
        if (entries.isEmpty()) return 0.0
        var supported = 0
        for (e in entries) {
            val p = e.propagator
            if (PropagationBounds.classify(p.isDeepSpace, p.elements.epoch, at) != EpochSpan.UNSUPPORTED) supported++
        }
        return supported.toDouble() / entries.size
    }

    companion object {
        /** Largest number of grid samples [track] takes; a longer interval is sampled more coarsely. */
        const val MAX_TRACK_SAMPLES: Int = 1441

        /** Largest number of points [track] returns, grid samples and added ones together. */
        const val MAX_TRACK_POINTS: Int = 2 * MAX_TRACK_SAMPLES

        /** [track] adds no sample closer than this to its neighbours [s]. */
        const val MIN_REFINE_SECONDS: Double = 0.25

        /** [passTrack] looks back at most this far for the rise of a pass in progress [h]. */
        const val MAX_LOOK_BACK_HOURS: Double = 6.0

        private const val PASS_TRACK_MAX_PASSES = 64

        private fun secondsBetween(a: Instant, b: Instant): Double =
            (b.epochSecond - a.epochSecond).toDouble() + (b.nano - a.nano) * 1.0e-9

        /** [at] plus [seconds] (any sign), to the nanosecond; [at] itself when the result cannot be held. */
        private fun plusSeconds(at: Instant, seconds: Double): Instant {
            if (!seconds.isFinite()) return at
            val whole = floor(seconds)
            return try {
                at.plusSeconds(whole.toLong()).plusNanos(Math.round((seconds - whole) * 1.0e9))
            } catch (_: RuntimeException) {
                at
            }
        }
    }
}
