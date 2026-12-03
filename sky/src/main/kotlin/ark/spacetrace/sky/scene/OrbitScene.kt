package ark.spacetrace.sky.scene

import ark.spacetrace.orbit.Earth
import ark.spacetrace.orbit.EpochSpan
import ark.spacetrace.orbit.Frames
import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.orbit.Illumination
import ark.spacetrace.orbit.ObjectState
import ark.spacetrace.orbit.ObjectStateResult
import ark.spacetrace.orbit.OrbitFacts
import ark.spacetrace.orbit.OrbitFamily
import ark.spacetrace.orbit.OrbitSummary
import ark.spacetrace.orbit.PropagationBounds
import ark.spacetrace.orbit.Sgp4Propagator
import ark.spacetrace.orbit.Shadow
import ark.spacetrace.orbit.StateCalculator
import ark.spacetrace.orbit.SunModel
import ark.spacetrace.orbit.Vec3
import ark.spacetrace.orbit.sgp4.Sgp4Scratch
import ark.spacetrace.sky.SkyEngine
import java.time.Instant
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The whole catalogue at one instant in the Earth-fixed frame, packed for drawing thousands of
 * points without one object per record.
 *
 * Frame: ECEF as `:orbit-core` defines it (PEF = R3(GMST) * TEME, UT1 = UTC, polar motion
 * neglected, docs/science.md §3.2). Units: km and km/s, doubles. Nothing here is scaled for
 * display; `SceneScaling` does that separately.
 *
 * Index `i` is the index of [OrbitScene.id]. An object whose [status] is not [OK] has no position:
 * its six numbers are 0 and it must not be drawn. No value is ever NaN or infinite.
 *
 * The arrays are filled once by [OrbitScene.states] and are read-only afterwards.
 */
class SceneStates internal constructor(
    /** Number of objects, equal to [OrbitScene.size] of the scene that made it. */
    val size: Int,
    /** The instant (UTC) of every position. */
    val at: Instant,
    /** Greenwich mean sidereal time used for the rotation [rad], `Frames.gmstRad(at)`. */
    val gmstRad: Double,
    /** Unit vector from the Earth's centre to the Sun, Earth-fixed. */
    val sunDirectionEcef: Vec3,
) {
    /** x, y, z of object i at `3 i .. 3 i + 2` [km, ECEF]. */
    val positionEcefKm: DoubleArray = DoubleArray(size * 3)

    /** Velocity relative to the rotating Earth at `3 i .. 3 i + 2` [km/s, ECEF]. */
    val velocityEcefKmS: DoubleArray = DoubleArray(size * 3)

    /** [OK], [OUT_OF_BOUNDS] or [FAILED] for each object. */
    val status: ByteArray = ByteArray(size)

    /** `EpochSpan.ordinal` of each object's elements at [at]. */
    val span: ByteArray = ByteArray(size)

    /** [SUNLIT], [IN_SHADOW] or [LIGHT_UNKNOWN]; the criterion of `SkyEngine` and `PassPredictor`. */
    val sunlit: ByteArray = ByteArray(size)

    /** Objects with a position. */
    var okCount: Int = 0
        internal set

    /** Objects left out because [at] is outside the span their elements support. */
    var outOfBoundsCount: Int = 0
        internal set

    /** Objects left out because SGP4 gave no state (for example a decayed object). */
    var failedCount: Int = 0
        internal set

    fun isOk(i: Int): Boolean = status[i] == OK

    /** Position of object [i] [km, ECEF], or `null` when it has none. */
    fun position(i: Int): Vec3? =
        if (status[i] == OK) Vec3(positionEcefKm[3 * i], positionEcefKm[3 * i + 1], positionEcefKm[3 * i + 2]) else null

    /** Earth-relative velocity of object [i] [km/s, ECEF], or `null` when it has none. */
    fun velocity(i: Int): Vec3? =
        if (status[i] == OK) Vec3(velocityEcefKmS[3 * i], velocityEcefKmS[3 * i + 1], velocityEcefKmS[3 * i + 2]) else null

    fun spanOf(i: Int): EpochSpan = SPANS[span[i].toInt()]

    companion object {
        const val OK: Byte = 0
        /** The instant is too far from the element epoch (`PropagationBounds`); nothing was computed. */
        const val OUT_OF_BOUNDS: Byte = 1
        /** SGP4 produced no finite state. */
        const val FAILED: Byte = 2

        const val SUNLIT: Byte = 1
        const val IN_SHADOW: Byte = 0
        const val LIGHT_UNKNOWN: Byte = -1

        private val SPANS = EpochSpan.entries.toTypedArray()
    }
}

/**
 * The Sun as the Earth sees it at one instant.
 *
 * @property directionEcef unit vector from the Earth's centre to the Sun, Earth-fixed.
 * @property subsolarLatitudeDeg geodetic latitude [deg] of the place with the Sun straight overhead
 *   (equal to the Sun's declination: the ellipsoid normal there points at the Sun).
 * @property subsolarLongitudeDeg its longitude [deg], east positive, (-180, 180].
 * @property distanceKm distance Earth centre -> Sun [km].
 */
data class SunAtEarth(
    val at: Instant,
    val directionEcef: Vec3,
    val subsolarLatitudeDeg: Double,
    val subsolarLongitudeDeg: Double,
    val distanceKm: Double,
)

/**
 * One object at one instant, with the numbers a card shows. All from `StateCalculator.compute`.
 *
 * @property positionEcefKm Earth-fixed position [km].
 * @property velocityEcefKmS velocity relative to the rotating Earth [km/s].
 * @property subPoint WGS-84 latitude and longitude of the point below the object and the object's
 *   height above the ellipsoid [km].
 * @property geocentricRadiusKm distance from the Earth's centre [km].
 * @property inertialSpeedKmS speed in the inertial (TEME) frame [km/s]: the orbital speed.
 * @property span freshness of the elements at [at]; never `UNSUPPORTED` here.
 */
data class SceneObject(
    val id: Long,
    val at: Instant,
    val positionEcefKm: Vec3,
    val velocityEcefKmS: Vec3,
    val subPoint: Geodetic,
    val geocentricRadiusKm: Double,
    val inertialSpeedKmS: Double,
    val illumination: Illumination,
    val span: EpochSpan,
)

/**
 * A point of a ground track.
 *
 * @property latitudeDeg WGS-84 geodetic latitude [deg].
 * @property longitudeDeg longitude [deg], [-180, 180]; exactly -180 or +180 only where a track was
 *   cut at the dateline.
 * @property heightKm the object's height above the ellipsoid at that moment [km].
 */
data class GroundPoint(val at: Instant, val latitudeDeg: Double, val longitudeDeg: Double, val heightKm: Double)

/**
 * Where an object passes over the ground: its sub-points from [from] to [to], in time order.
 *
 * [segments] are cut wherever the track crosses the 180th meridian, so each one can be drawn on a
 * flat map without a line across the whole map. At a cut both pieces get a point on the meridian
 * itself (longitude +180 on one side, -180 on the other, same latitude and time), so on a globe
 * the pieces join without a gap. A segment also ends where a sample could not be computed.
 *
 * @property centre the instant the track was made for (the object is over the track at [centre]).
 * @property periodMinutes orbital period used for the span [min].
 */
data class GroundTrack(
    val id: Long,
    val centre: Instant,
    val periodMinutes: Double,
    val from: Instant,
    val to: Instant,
    val segments: List<List<GroundPoint>>,
) {
    val pointCount: Int get() = segments.sumOf { it.size }
}

/**
 * One revolution of an object's path through space, centred on [centre]: samples of its TEME
 * (inertial) position from half a period before to half a period after.
 *
 * In the Earth-fixed frame the same path looks different at every moment, because the Earth turns
 * under it. [toEcefKm] gives the path as it stands for one instant: every sample rotated by the
 * SAME angle GMST(at). That is the ring the object is travelling along "now"; the object sits on
 * it at the sample whose offset is `at - centre`. It is not the trail the object leaves over the
 * ground (that is [GroundTrack]).
 *
 * @property offsetsSeconds time of each sample relative to [centre] [s], increasing.
 * @property positionsTemeKm x, y, z of sample k at `3 k .. 3 k + 2` [km, TEME].
 */
class OrbitPath internal constructor(
    val id: Long,
    val centre: Instant,
    val periodMinutes: Double,
    val offsetsSeconds: DoubleArray,
    val positionsTemeKm: DoubleArray,
) {
    val size: Int get() = offsetsSeconds.size

    /** The path in the Earth-fixed frame of [at] [km]: `R3(GMST(at))` applied to every sample. */
    fun toEcefKm(at: Instant, out: DoubleArray = DoubleArray(size * 3)): DoubleArray {
        require(out.size >= size * 3) { "out needs ${size * 3} doubles" }
        val g = Frames.gmstRad(at)
        val c = cos(g)
        val s = sin(g)
        for (k in 0 until size) {
            val x = positionsTemeKm[3 * k]
            val y = positionsTemeKm[3 * k + 1]
            out[3 * k] = c * x + s * y
            out[3 * k + 1] = -s * x + c * y
            out[3 * k + 2] = positionsTemeKm[3 * k + 2]
        }
        return out
    }
}

/** A closed interval of time. */
data class TimeWindow(val from: Instant, val to: Instant) {
    operator fun contains(t: Instant): Boolean = !t.isBefore(from) && !t.isAfter(to)
}

/**
 * The catalogue as a scene around the Earth: Earth-fixed positions of every usable object at an
 * instant, and for one chosen object its ground track and its path through space.
 *
 * It adds no orbit mechanics of its own. Positions come from the propagators [SkyEngine] already
 * holds (one per object, shared, never rebuilt) through `Sgp4Propagator.propagateInto`, are turned
 * Earth-fixed with `Frames.gmstRad` exactly as `Frames.temeToEcef` does, and are refused outside
 * `PropagationBounds` exactly as `StateCalculator` refuses them. The tests compare every number
 * with `StateCalculator`.
 *
 * Thread-safe: the class is immutable and every call works on its own buffers.
 */
class OrbitScene(private val engine: SkyEngine) {

    private val idArray: LongArray = engine.ids.toLongArray()
    private val props: Array<Sgp4Propagator> = Array(idArray.size) { requireNotNull(engine.propagator(idArray[it])) }
    private val indexById: HashMap<Long, Int> = HashMap<Long, Int>(idArray.size * 2).also { m -> idArray.forEachIndexed { i, id -> m[id] = i } }
    private val summaries: Array<OrbitSummary?> = Array(idArray.size) { OrbitFacts.summary(props[it].elements) }

    /** Number of usable objects (those with a propagator), in catalogue order. */
    val size: Int get() = idArray.size

    /** Catalogue number of object [index]. */
    fun id(index: Int): Long = idArray[index]

    /** Index of [id], or -1 when the scene does not hold it. */
    fun indexOf(id: Long): Int = indexById[id] ?: -1

    /** Orbit facts of object [index]'s mean elements; `null` only if the elements were invalid. */
    fun summary(index: Int): OrbitSummary? = summaries[index]

    /** Orbit family of object [index] (`OrbitFacts.family`). */
    fun family(index: Int): OrbitFamily = summaries[index]?.family ?: OrbitFamily.UNKNOWN

    /** Inclination of object [index]'s mean orbit [deg]. */
    fun inclinationDeg(index: Int): Double = props[index].elements.inclinationDeg

    /** Epoch (UTC) of object [index]'s element set. */
    fun epoch(index: Int): Instant = props[index].elements.epoch

    /**
     * Every object at [at]. Objects whose elements do not support [at] are marked
     * [SceneStates.OUT_OF_BOUNDS], objects SGP4 has no state for [SceneStates.FAILED]; neither gets
     * a position.
     *
     * [isCancelled] is asked every 32 objects; when it answers true the work stops and the result
     * is `null`.
     */
    fun states(at: Instant, isCancelled: () -> Boolean = { false }): SceneStates? {
        val n = props.size
        val g = Frames.gmstRad(at)
        val c = cos(g)
        val s = sin(g)
        val sunEci = SunModel.positionEciKm(at)
        val out = SceneStates(n, at, g, Frames.temeToEcef(sunEci, at).unit())
        val w = Earth.ROTATION_RATE_RAD_S
        val buf = DoubleArray(6)
        val scratch = Sgp4Scratch()
        var ok = 0
        var outOfBounds = 0
        var failed = 0
        for (i in 0 until n) {
            if (i and 31 == 0 && isCancelled()) return null
            val p = props[i]
            val span = PropagationBounds.classify(p.isDeepSpace, p.elements.epoch, at)
            out.span[i] = span.ordinal.toByte()
            out.sunlit[i] = SceneStates.LIGHT_UNKNOWN
            if (span == EpochSpan.UNSUPPORTED) {
                out.status[i] = SceneStates.OUT_OF_BOUNDS
                outOfBounds++
                continue
            }
            if (p.propagateInto(p.minutesSinceEpoch(at), buf, 0, withVelocity = true, scratch = scratch) != null) {
                out.status[i] = SceneStates.FAILED
                failed++
                continue
            }
            // r_ecef = R3(GMST) r_teme ; v_ecef = R3(GMST) v_teme - omega x r_ecef (Frames.temeToEcef)
            val rx = c * buf[0] + s * buf[1]
            val ry = -s * buf[0] + c * buf[1]
            val rz = buf[2]
            val vx = c * buf[3] + s * buf[4] + w * ry
            val vy = -s * buf[3] + c * buf[4] - w * rx
            val vz = buf[5]
            if (!(rx.isFinite() && ry.isFinite() && rz.isFinite() && vx.isFinite() && vy.isFinite() && vz.isFinite())) {
                out.status[i] = SceneStates.FAILED
                failed++
                continue
            }
            out.status[i] = SceneStates.OK
            out.positionEcefKm[3 * i] = rx
            out.positionEcefKm[3 * i + 1] = ry
            out.positionEcefKm[3 * i + 2] = rz
            out.velocityEcefKmS[3 * i] = vx
            out.velocityEcefKmS[3 * i + 1] = vy
            out.velocityEcefKmS[3 * i + 2] = vz
            val margin = Shadow.sunCentreMarginRad(Vec3(buf[0], buf[1], buf[2]), sunEci)
            out.sunlit[i] = when {
                margin == null || margin.isNaN() -> SceneStates.LIGHT_UNKNOWN
                margin >= 0.0 -> SceneStates.SUNLIT
                else -> SceneStates.IN_SHADOW
            }
            ok++
        }
        out.okCount = ok
        out.outOfBoundsCount = outOfBounds
        out.failedCount = failed
        return out
    }

    /**
     * Earth-fixed position [km] of object [index] at [at], written to `out[0..2]`: the same
     * numbers [states] gives, for one object, without allocating (pass a [scratch] per thread).
     * False, with [out] untouched, when the object has no position at [at].
     */
    fun positionEcefKm(index: Int, at: Instant, out: DoubleArray, scratch: Sgp4Scratch? = null): Boolean {
        require(out.size >= 3) { "out needs 3 doubles" }
        val p = props[index]
        if (PropagationBounds.classify(p.isDeepSpace, p.elements.epoch, at) == EpochSpan.UNSUPPORTED) return false
        val x0 = out[0]
        val y0 = out[1]
        val z0 = out[2]
        if (p.propagateInto(p.minutesSinceEpoch(at), out, 0, withVelocity = false, scratch = scratch) != null) return false
        val g = Frames.gmstRad(at)
        val c = cos(g)
        val s = sin(g)
        val rx = c * out[0] + s * out[1]
        val ry = -s * out[0] + c * out[1]
        if (!(rx.isFinite() && ry.isFinite() && out[2].isFinite())) {
            out[0] = x0; out[1] = y0; out[2] = z0
            return false
        }
        out[0] = rx
        out[1] = ry
        return true
    }

    /** Object [id] at [at] with everything a card shows, or `null` when it has no state then (or is unknown). */
    fun objectState(id: Long, at: Instant): SceneObject? {
        val i = indexById[id] ?: return null
        val s = sample(props[i], at) ?: return null
        return SceneObject(id, at, s.positionEcefKm, s.velocityEcefKmS, s.subPoint, s.geocentricRadiusKm, s.inertialSpeedKmS, s.illumination, s.span)
    }

    private fun sample(p: Sgp4Propagator, at: Instant): ObjectState? =
        (StateCalculator.compute(p, at, null) as? ObjectStateResult.Ok)?.state

    /**
     * The ground track of [id] from [orbitsEachSide] periods before [at] to as long after, sampled
     * [stepsPerOrbit] times per period. Where neighbouring sub-points are more than
     * [MAX_TRACK_STEP_DEG] apart (seen from the Earth's centre: the fast part of a long oval orbit)
     * samples are added half-way until they are closer, or [MAX_TRACK_POINTS] is reached.
     *
     * Samples the elements do not support are left out (a track near the end of the supported
     * span is shorter). `null` for an unknown id, arguments that are not positive finite numbers,
     * or when fewer than two samples exist.
     */
    fun groundTrack(id: Long, at: Instant, orbitsEachSide: Double = 1.0, stepsPerOrbit: Int = 180): GroundTrack? {
        val i = indexById[id] ?: return null
        if (!orbitsEachSide.isFinite() || orbitsEachSide <= 0.0 || stepsPerOrbit < 4) return null
        val p = props[i]
        val periodSeconds = p.periodMinutes * 60.0
        if (!periodSeconds.isFinite() || periodSeconds <= 0.0) return null
        val half = orbitsEachSide * periodSeconds
        val steps = ceil(2.0 * orbitsEachSide * stepsPerOrbit - 1.0e-9).toInt().coerceIn(2, MAX_TRACK_POINTS / 2)
        val runs = sampleRuns(p, at, -half, half, steps, MAX_TRACK_STEP_DEG) { it.positionEcefKm }
        val segments = ArrayList<List<GroundPoint>>()
        for (run in runs) {
            val points = run.map { (offset, st) -> GroundPoint(plusSeconds(at, offset), st.subPoint.latitudeDeg, st.subPoint.longitudeDeg, st.subPoint.heightKm) }
            segments.addAll(splitAtDateline(points))
        }
        if (segments.sumOf { it.size } < 2) return null
        return GroundTrack(id, at, p.periodMinutes, segments.first().first().at, segments.last().last().at, segments)
    }

    /**
     * One revolution of [id]'s path through space around [at] (see [OrbitPath]), [samples] steps
     * per period, refined like [groundTrack] where the object sweeps more than
     * [MAX_PATH_STEP_DEG] between samples. When a part of the revolution is outside the span the
     * elements support, the path is the supported stretch that contains [at].
     *
     * `null` for an unknown id, fewer than 8 [samples], or when the object has no state at [at].
     */
    fun orbitPath(id: Long, at: Instant, samples: Int = 180): OrbitPath? {
        val i = indexById[id] ?: return null
        if (samples < 8) return null
        val p = props[i]
        val periodSeconds = p.periodMinutes * 60.0
        if (!periodSeconds.isFinite() || periodSeconds <= 0.0) return null
        val runs = sampleRuns(p, at, -0.5 * periodSeconds, 0.5 * periodSeconds, samples.coerceAtMost(MAX_TRACK_POINTS / 2), MAX_PATH_STEP_DEG) { it.positionTemeKm }
        val run = runs.firstOrNull { r -> r.first().first <= 0.0 && r.last().first >= 0.0 } ?: return null
        if (run.size < 2) return null
        val offsets = DoubleArray(run.size)
        val xyz = DoubleArray(run.size * 3)
        run.forEachIndexed { k, (offset, st) ->
            offsets[k] = offset
            xyz[3 * k] = st.positionTemeKm.x
            xyz[3 * k + 1] = st.positionTemeKm.y
            xyz[3 * k + 2] = st.positionTemeKm.z
        }
        return OrbitPath(id, at, p.periodMinutes, offsets, xyz)
    }

    /**
     * States of [p] at `at + from .. at + to` [s] on a grid of [steps] intervals (the grid always
     * contains offset 0 when 0 is a multiple of the step, which it is for the symmetric spans used
     * here), refined where the direction given by [direction] turns by more than [maxStepDeg]
     * between neighbours. Split into runs of consecutive computable samples.
     */
    private fun sampleRuns(
        p: Sgp4Propagator,
        at: Instant,
        from: Double,
        to: Double,
        steps: Int,
        maxStepDeg: Double,
        direction: (ObjectState) -> Vec3,
    ): List<List<Pair<Double, ObjectState>>> {
        val runs = ArrayList<List<Pair<Double, ObjectState>>>()
        var run = ArrayList<Pair<Double, ObjectState>>()
        var total = 0
        val cosMax = cos(Math.toRadians(maxStepDeg))

        fun refine(a: Pair<Double, ObjectState>, b: Pair<Double, ObjectState>, depth: Int) {
            if (depth >= MAX_REFINE_DEPTH || total >= MAX_TRACK_POINTS) return
            if (b.first - a.first < 2.0 * MIN_REFINE_SECONDS) return
            val da = direction(a.second).unit()
            val db = direction(b.second).unit()
            if ((da dot db) >= cosMax) return
            val offset = 0.5 * (a.first + b.first)
            val mid = sample(p, plusSeconds(at, offset)) ?: return
            val m = Pair(offset, mid)
            refine(a, m, depth + 1)
            run.add(m)
            total++
            refine(m, b, depth + 1)
        }

        for (k in 0..steps) {
            // symmetric spans: build the offset from the middle so that offset 0 is exact
            val offset = if (2 * k == steps) 0.5 * (from + to) else from + (to - from) * k / steps
            val st = sample(p, plusSeconds(at, offset))
            if (st == null) {
                if (run.isNotEmpty()) { runs.add(run); run = ArrayList() }
                continue
            }
            val point = Pair(offset, st)
            if (run.isNotEmpty()) refine(run.last(), point, 0)
            run.add(point)
            total++
        }
        if (run.isNotEmpty()) runs.add(run)
        return runs
    }

    /**
     * The longest stretch of time around [around] during which at least [minFraction] of the
     * objects have elements that support it (`PropagationBounds`: 14 days from the epoch for a
     * near-Earth object, 60 days for a deep-space one). `null` when [around] itself is not such a
     * time, or the scene is empty.
     *
     * A time control kept inside this window never asks for a moment at which most of the
     * catalogue would have to be left out.
     */
    fun supportedWindow(around: Instant, minFraction: Double = 0.5): TimeWindow? {
        val n = props.size
        if (n == 0 || !(minFraction > 0.0) || minFraction > 1.0) return null
        val need = ceil(minFraction * n - 1.0e-9).toInt().coerceAtLeast(1)
        val starts = ArrayList<Instant>(n)
        val ends = ArrayList<Instant>(n)
        var active = 0
        for (p in props) {
            val r = PropagationBounds.supportedRange(p.elements) ?: continue
            starts.add(r.first)
            ends.add(r.second)
            if (!around.isBefore(r.first) && !around.isAfter(r.second)) active++
        }
        if (active < need) return null

        // Walk forward from `around`: an interval that ends takes one away (just after its end),
        // an interval that starts later adds one (at its start).
        val laterStarts = starts.filter { it.isAfter(around) }.sorted()
        val laterEnds = ends.filter { !it.isBefore(around) }.sorted()
        var count = active
        var to = laterEnds.lastOrNull() ?: around
        var si = 0
        for (end in laterEnds) {
            while (si < laterStarts.size && !laterStarts[si].isAfter(end)) { count++; si++ }
            count--
            if (count < need) { to = end; break }
        }
        // Walk backward: an interval that starts takes one away (just before its start), an
        // interval that ended earlier adds one (at its end).
        val earlierEnds = ends.filter { it.isBefore(around) }.sortedDescending()
        val earlierStarts = starts.filter { !it.isAfter(around) }.sortedDescending()
        count = active
        var from = earlierStarts.lastOrNull() ?: around
        var ei = 0
        for (start in earlierStarts) {
            while (ei < earlierEnds.size && !earlierEnds[ei].isBefore(start)) { count++; ei++ }
            count--
            if (count < need) { from = start; break }
        }
        return TimeWindow(from, to)
    }

    /**
     * How fast the plane of object [index]'s mean orbit turns around the Earth's axis [deg/day,
     * positive eastward], from the J2 term alone:
     *
     *     dOmega/dt = -3/2 J2 (Re / p)^2 n cos i,   p = a (1 - e^2),   n = sqrt(mu / a^3)
     *
     * with SGP4's WGS-72 constants and the mean semi-major axis of `OrbitFacts`. `null` for
     * invalid elements.
     */
    fun nodalPrecessionDegPerDay(index: Int): Double? {
        val s = summaries[index] ?: return null
        val e = props[index].elements
        val a = s.semiMajorAxisKm
        val p = a * (1.0 - e.eccentricity * e.eccentricity)
        if (!(a > 0.0) || !(p > 0.0)) return null
        val n = sqrt(MU_KM3_S2 / (a * a * a)) // rad/s
        val rate = -1.5 * J2 * (RE_KM / p) * (RE_KM / p) * n * cos(Math.toRadians(e.inclinationDeg)) // rad/s
        return Math.toDegrees(rate) * 86400.0
    }

    /**
     * True when the orbit plane of object [index] turns eastward at the rate the Sun moves along
     * the ecliptic through the year ([SUN_SYNCHRONOUS_DEG_PER_DAY]), within [toleranceDegPerDay]:
     * a Sun-synchronous orbit, which crosses each latitude at about the same local solar time on
     * every pass. Decided from the elements, never from a name or a catalogue group.
     */
    fun isSunSynchronous(index: Int, toleranceDegPerDay: Double = 0.06): Boolean {
        val rate = nodalPrecessionDegPerDay(index) ?: return false
        return abs(rate - SUN_SYNCHRONOUS_DEG_PER_DAY) <= toleranceDegPerDay
    }

    companion object {
        /** Largest angle [deg], seen from the Earth's centre, between neighbouring ground-track points before one is added between them. */
        const val MAX_TRACK_STEP_DEG: Double = 5.0

        /** The same for [orbitPath]. */
        const val MAX_PATH_STEP_DEG: Double = 4.0

        /** Largest number of points of a ground track or an orbit path. */
        const val MAX_TRACK_POINTS: Int = 1500

        /** No sample is added closer than this to its neighbours [s]. */
        const val MIN_REFINE_SECONDS: Double = 1.0

        private const val MAX_REFINE_DEPTH = 8

        /** Mean eastward motion of the Sun along the ecliptic: 360 deg per tropical year of 365.2422 days. */
        const val SUN_SYNCHRONOUS_DEG_PER_DAY: Double = 360.0 / 365.2422

        // WGS-72, the constants SGP4 mean elements are defined with (OrbitFacts uses the same)
        private const val MU_KM3_S2 = 398600.8
        private const val RE_KM = 6378.135
        private const val J2 = 0.001082616

        /** The Sun for the Earth at [at]: `SunModel.positionEciKm` turned Earth-fixed with `Frames.temeToEcef`. */
        fun sun(at: Instant): SunAtEarth {
            val ecef = Frames.temeToEcef(SunModel.positionEciKm(at), at)
            val d = ecef.norm()
            val u = ecef.unit()
            val lat = Math.toDegrees(asin(u.z.coerceIn(-1.0, 1.0)))
            var lon = Math.toDegrees(atan2(u.y, u.x))
            if (lon <= -180.0) lon += 360.0
            return SunAtEarth(at, u, lat, lon, d)
        }

        /**
         * Cuts a time-ordered list of sub-points wherever two neighbours are more than 180 degrees
         * of longitude apart (the short way round crosses the 180th meridian). Both pieces get a
         * point on the meridian, latitude, height and time interpolated linearly between the two
         * neighbours. Points are otherwise unchanged; an empty list gives no segment.
         */
        internal fun splitAtDateline(points: List<GroundPoint>): List<List<GroundPoint>> {
            if (points.isEmpty()) return emptyList()
            val out = ArrayList<List<GroundPoint>>()
            var current = ArrayList<GroundPoint>()
            current.add(points[0])
            for (k in 1 until points.size) {
                val a = points[k - 1]
                val b = points[k]
                val d = b.longitudeDeg - a.longitudeDeg
                if (abs(d) > 180.0) {
                    val eastward = d < 0.0 // e.g. 179 -> -179: moving east across +180
                    val edgeA = if (eastward) 180.0 else -180.0
                    val bUnwrapped = b.longitudeDeg + if (eastward) 360.0 else -360.0
                    val span = bUnwrapped - a.longitudeDeg
                    val f = if (span != 0.0) ((edgeA - a.longitudeDeg) / span).coerceIn(0.0, 1.0) else 0.5
                    val lat = a.latitudeDeg + f * (b.latitudeDeg - a.latitudeDeg)
                    val h = a.heightKm + f * (b.heightKm - a.heightKm)
                    val t = plusSeconds(a.at, f * secondsBetween(a.at, b.at))
                    current.add(GroundPoint(t, lat, edgeA, h))
                    out.add(current)
                    current = ArrayList()
                    current.add(GroundPoint(t, lat, -edgeA, h))
                }
                current.add(b)
            }
            out.add(current)
            return out
        }

        /** Angle [deg] between two directions from the Earth's centre. */
        internal fun angleDeg(a: Vec3, b: Vec3): Double {
            val c = (a.unit() dot b.unit()).coerceIn(-1.0, 1.0)
            return Math.toDegrees(acos(c))
        }

        internal fun secondsBetween(a: Instant, b: Instant): Double =
            (b.epochSecond - a.epochSecond).toDouble() + (b.nano - a.nano) * 1.0e-9

        internal fun plusSeconds(at: Instant, seconds: Double): Instant {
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
