package ark.spacetrace.app.feature.explore

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ark.spacetrace.app.AppContainer
import ark.spacetrace.app.data.CatalogState
import ark.spacetrace.app.data.EarthStyle
import ark.spacetrace.app.feature.sky.SkyWords
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.ObjectType
import ark.spacetrace.orbit.Frames
import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.orbit.OrbitFamily
import ark.spacetrace.orbit.OrbitSummary
import ark.spacetrace.sky.SkyEngine
import ark.spacetrace.sky.scene.OrbitScene
import ark.spacetrace.sky.scene.SceneObject
import ark.spacetrace.sky.scene.SceneScale
import ark.spacetrace.sky.scene.SceneScaling
import ark.spacetrace.sky.scene.SceneStates
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The catalogue as the scene needs it: one entry per object that has a propagator, in the scene's own order. */
internal class ExploreWorld(
    val snapshotId: String,
    val engine: SkyEngine,
    val scene: OrbitScene,
    val objects: Map<Long, CatalogObject>,
    val byIndex: Array<CatalogObject?>,
    val shape: ByteArray,
    val typeKey: Array<String>,
    val region: Array<OrbitRegion>,
    val generatedAt: Instant,
)

/** What the child chose to see. Kept by the view model, so it survives turning the device. */
data class ExploreOptions(
    val types: Set<String> = ALL_TYPES,
    val regions: Set<OrbitRegion> = OrbitRegion.entries.toSet(),
    val scale: SceneScale = SceneScale.OVERVIEW,
    val seeThrough: Boolean = false,
    /** How the globe is painted; never changes where anything is. */
    val earth: EarthStyle = EarthStyle.REAL_DAY,
) {
    companion object {
        val ALL_TYPES: Set<String> = setOf("payload", "rocket_body", "debris", "unknown")
    }
}

data class TourProgress(val tour: Tour, val step: Int) {
    val stop: TourStop get() = tour.stops[step]
    val isLast: Boolean get() = step == tour.stops.lastIndex
}

/** The chosen object at the scene's time. [state] is `null` when it has no position then. */
data class ExploreCard(
    val obj: CatalogObject,
    val at: Instant,
    val hasElements: Boolean,
    val state: SceneObject?,
    val family: OrbitFamily?,
    val summary: OrbitSummary?,
    val epoch: Instant?,
    val sunSynchronous: Boolean,
    val behindEarth: Boolean,
)

/** The scene's time, refreshed a few times a second for the labels. */
data class ExploreNow(
    val at: Instant,
    val wall: Instant,
    val kind: ExploreTimeKind,
    val clock: ExploreClock,
)

/** Counts for the words that describe the picture. */
data class SceneSummary(
    val usable: Int = 0,
    val placed: Int = 0,
    val shown: Int = 0,
    val shownByType: Map<String, Int> = emptyMap(),
    val placedByType: Map<String, Int> = emptyMap(),
    val placedByRegion: Map<OrbitRegion, Int> = emptyMap(),
    val inFront: Int = 0,
    val behindEarth: Int = 0,
    /** False until the first positions have been worked out: the counts above mean nothing before that. */
    val counted: Boolean = false,
)

/** One row of the "What's around Earth" list. */
data class ExploreRow(val obj: CatalogObject, val region: OrbitRegion, val heightKm: Double)

/**
 * State and background work of the Explore screen (brief §12): positions are worked out off the
 * main thread in batches, a newer request cancels the one before it, and nothing runs while the
 * screen is not visible. The renderer reads the results through [shared].
 */
internal class ExploreViewModel(private val c: AppContainer, initialObjectId: Long?) : ViewModel() {
    val shared = ExploreShared()
    val catalog: StateFlow<CatalogState?> = c.catalog.state

    private val _world = MutableStateFlow<ExploreWorld?>(null)
    val world: StateFlow<ExploreWorld?> = _world

    private val _clock = MutableStateFlow<ExploreClock?>(null)
    private val _visible = MutableStateFlow(false)

    private val _selected = MutableStateFlow<Long?>(null)
    val selected: StateFlow<Long?> = _selected

    private val _options = MutableStateFlow(ExploreOptions())
    val options: StateFlow<ExploreOptions> = _options

    private val _tour = MutableStateFlow<TourProgress?>(null)
    val tour: StateFlow<TourProgress?> = _tour

    private val _tours = MutableStateFlow<List<Tour>>(emptyList())
    val tours: StateFlow<List<Tour>> = _tours

    private val _card = MutableStateFlow<ExploreCard?>(null)
    val card: StateFlow<ExploreCard?> = _card

    private val _now = MutableStateFlow<ExploreNow?>(null)
    val now: StateFlow<ExploreNow?> = _now

    private val _following = MutableStateFlow(false)
    val following: StateFlow<Boolean> = _following

    private val _summary = MutableStateFlow(SceneSummary())
    val summary: StateFlow<SceneSummary> = _summary

    /** A short message about time ("That is as far as the orbit data reach"). */
    private val _note = MutableStateFlow<String?>(null)
    val note: StateFlow<String?> = _note

    /** False with reduced motion: the camera cuts instead of gliding. Set by the screen. */
    @Volatile var animate: Boolean = true

    private val pendingInitial: Long? = initialObjectId
    private var initialDone = false
    private var scaleBeforeTour: SceneScale? = null

    init {
        viewModelScope.launch {
            c.catalog.load()
            c.catalog.state.filterNotNull().collectLatest { st ->
                val engine = c.skyEngine(st)
                val w = withContext(Dispatchers.Default) { buildWorld(st, engine) }
                shared.batches = null
                shared.lines = null
                shared.look = null
                shared.scene = w.scene
                val clock = withContext(Dispatchers.Default) { startClock(w) }
                _world.value = w
                setClock(clock)
                if (!initialDone) {
                    initialDone = true
                    shared.camera.reset(homeLongitude(), animate = false)
                    pendingInitial?.let { id -> if (w.objects.containsKey(id)) { select(id); lookAbove(id, w, clock) } }
                }
                refreshTours()
            }
        }
        viewModelScope.launch { lookLoop() }
        viewModelScope.launch { batchLoop() }
        viewModelScope.launch(Dispatchers.Default) { cardLoop() }
    }

    private fun buildWorld(st: CatalogState, engine: SkyEngine): ExploreWorld {
        val scene = OrbitScene(engine)
        val n = scene.size
        val byIndex = arrayOfNulls<CatalogObject>(n)
        val shape = ByteArray(n)
        val typeKey = Array(n) { "unknown" }
        val region = Array(n) { OrbitRegion.OTHER }
        for (i in 0 until n) {
            val o = st.byId[scene.id(i)]
            byIndex[i] = o
            val type = o?.type ?: ObjectType.UNKNOWN
            shape[i] = shapeOf(type)
            typeKey[i] = SkyWords.filterKey(type)
            region[i] = regionOf(scene.family(i))
        }
        val made = runCatching { Instant.parse(st.manifest.generatedAt) }.getOrDefault(Instant.now())
        return ExploreWorld(st.manifest.snapshotId, engine, scene, st.byId, byIndex, shape, typeKey, region, made)
    }

    // ---------------------------------------------------------------------------------- time

    private fun elapsed() = SystemClock.elapsedRealtimeNanos()

    /**
     * The Sky screen's rule: when the orbit data still support the real time for at least half of
     * the objects the scene starts at "Now"; otherwise it replays the data's own day, labelled.
     */
    private fun startClock(w: ExploreWorld): ExploreClock {
        val wall = Instant.now()
        val nowSupported = w.engine.supportedFraction(wall) >= 0.5
        val base = if (nowSupported) wall else w.generatedAt
        val window = w.scene.supportedWindow(base)
        return ExploreClock.start(nowSupported, base, window?.from, window?.to, elapsed())
    }

    private fun setClock(clock: ExploreClock) {
        shared.clock = clock
        _clock.value = clock
        publishNow(clock)
    }

    private fun publishNow(clock: ExploreClock) {
        val wall = Instant.now()
        val at = clock.at(elapsed(), wall)
        _now.value = ExploreNow(at, wall, clock.kind(at, wall), clock)
    }

    fun currentInstant(): Instant? = _clock.value?.at(elapsed(), Instant.now())

    /** "Now" (or the start of the replay when the data are too old for now). */
    fun backToNow() {
        val w = _world.value ?: return
        _note.value = null
        viewModelScope.launch { setClock(withContext(Dispatchers.Default) { startClock(w) }) }
    }

    fun setSpeed(speed: Double) {
        val clock = _clock.value ?: return
        _note.value = null
        setClock(clock.withSpeed(speed, elapsed(), Instant.now()))
    }

    /** Jumps to [minutes] after the base time (now, or the start of the replay). */
    fun setOffsetMinutes(minutes: Long) {
        val clock = _clock.value ?: return
        _note.value = null
        setClock(clock.jumpTo(clock.base(Instant.now()).plusSeconds(minutes * 60), elapsed()))
    }

    fun clearNote() { _note.value = null }

    // ------------------------------------------------------------------------------ choices

    /** Called from onResume/onPause: no propagation runs while the screen is not visible. */
    fun setVisible(v: Boolean) { _visible.value = v }

    fun select(id: Long?) {
        _selected.value = id
        if (id == null) {
            if (shared.camera.isFollowing) shared.camera.backToEarth(animate)
            _following.value = false
            _card.value = null
            shared.lines = null
        } else if (shared.camera.isFollowing) {
            shared.camera.follow(animate)
        }
    }

    fun toggleType(key: String) = _options.value.let { o -> _options.value = o.copy(types = if (key in o.types) o.types - key else o.types + key) }

    fun toggleRegion(r: OrbitRegion) = _options.value.let { o -> _options.value = o.copy(regions = if (r in o.regions) o.regions - r else o.regions + r) }

    fun showEverything() { _options.value = _options.value.copy(types = ExploreOptions.ALL_TYPES, regions = OrbitRegion.entries.toSet()) }

    fun setScale(scale: SceneScale) {
        if (_options.value.scale == scale) return
        _options.value = _options.value.copy(scale = scale)
        shared.camera.setScale(scale, animate)
    }

    fun setSeeThrough(on: Boolean) { _options.value = _options.value.copy(seeThrough = on) }

    fun setEarthStyle(style: EarthStyle) {
        _options.value = _options.value.copy(earth = style)
        touched() // the change is a short fade: draw every frame of it
    }

    // ------------------------------------------------------------------------------- camera

    private fun touched() { shared.touchedUntilNanos = System.nanoTime() + 400_000_000L }

    fun turn(dLonDeg: Double, dLatDeg: Double) { shared.camera.turnBy(dLonDeg, dLatDeg); touched() }
    fun drag(dxPx: Float, dyPx: Float, minViewportPx: Int) { shared.camera.dragBy(dxPx, dyPx, minViewportPx); touched() }
    fun zoom(factor: Double) { shared.camera.zoomBy(factor); touched() }

    /** Back to the starting view of the whole Earth; stops following. */
    fun resetView() {
        shared.camera.reset(homeLongitude(), animate)
        _following.value = false
    }

    /** Stops following and looks at the whole Earth again from where the camera is. */
    fun backToEarth() {
        shared.camera.backToEarth(animate)
        _following.value = false
    }

    fun setFollowing(on: Boolean) {
        if (on && _selected.value != null) {
            shared.camera.follow(animate)
            _following.value = true
        } else if (!on) backToEarth()
    }

    /** The side of the Earth the phone's own time zone is on: 15° of longitude for each hour from UTC. No location is used. */
    private fun homeLongitude(): Double = ZoneId.systemDefault().rules.getOffset(Instant.now()).totalSeconds / 240.0

    private fun subPoint(id: Long?, w: ExploreWorld, clock: ExploreClock): Geodetic? =
        id?.let { w.scene.objectState(it, clock.at(elapsed(), Instant.now()))?.subPoint }

    private fun lookAbove(id: Long, w: ExploreWorld, clock: ExploreClock) {
        val below = subPoint(id, w, clock) ?: return
        shared.camera.lookAtEarth(below.longitudeDeg, below.latitudeDeg.coerceIn(-55.0, 55.0), null, animate = false)
    }

    /** What a tap at ([x], [y]) hit: catalogue numbers, nearest first. One is selected at once; several are offered as a list. */
    fun tap(x: Float, y: Float, radiusPx: Float, tiePx: Float): List<Long> {
        val hits = shared.pick(x, y, radiusPx, tiePx)
        if (hits.size == 1) select(hits[0])
        return hits
    }

    // -------------------------------------------------------------------------------- tours

    /** Chooses the tours' examples again for the scene's time now (an example must have a position to be shown). */
    fun refreshTours() {
        val w = _world.value ?: return
        val at = currentInstant() ?: return
        viewModelScope.launch {
            _tours.value = withContext(Dispatchers.Default) {
                val states = w.scene.states(at) ?: return@withContext emptyList()
                ExploreTours.build(w.scene, w.objects, states)
            }
        }
    }

    fun startTour(tour: Tour) {
        if (tour.stops.isEmpty()) return
        if (_tour.value == null) scaleBeforeTour = _options.value.scale
        _tour.value = TourProgress(tour, 0)
        applyStop(tour.stops[0])
    }

    fun tourStep(delta: Int) {
        val t = _tour.value ?: return
        val next = (t.step + delta).coerceIn(0, t.tour.stops.lastIndex)
        if (next == t.step) return
        _tour.value = t.copy(step = next)
        applyStop(t.tour.stops[next])
    }

    /** The next tour that has something to show, after the one running; `null` when it was the last. */
    fun nextTour(): Tour? {
        val current = _tour.value?.tour ?: return null
        val list = _tours.value
        val i = list.indexOfFirst { it.key == current.key }
        return list.drop(i + 1).firstOrNull { it.stops.isNotEmpty() }
    }

    fun endTour() {
        _tour.value = null
        scaleBeforeTour?.let { setScale(it) }
        scaleBeforeTour = null
    }

    private fun applyStop(stop: TourStop) {
        val w = _world.value ?: return
        val clock = _clock.value ?: return
        stop.scale?.let { setScale(it) }
        _selected.value = stop.exampleId
        if (stop.exampleId == null) {
            _card.value = null
            shared.lines = null
        }
        val camera = shared.camera
        val below = subPoint(stop.exampleId, w, clock)
        when (val view = stop.view) {
            is TourView.Follow -> if (stop.exampleId != null) {
                camera.follow(animate, view.pitchDeg, view.distance)
                _following.value = true
            }
            is TourView.AboveExample -> {
                val lon = below?.longitudeDeg ?: camera.above().first
                val lat = (below?.latitudeDeg ?: 20.0).coerceIn(-view.maxLatitudeDeg, view.maxLatitudeDeg)
                camera.lookAtEarth(lon, lat, view.distance, animate)
                _following.value = false
            }
            is TourView.Earth -> {
                camera.lookAtEarth(below?.longitudeDeg ?: camera.above().first, view.latitudeDeg, view.distance, animate)
                _following.value = false
            }
        }
    }

    // ------------------------------------------------------------------------------ the loops

    /** Filters, selection and tour → what the renderer draws. Recomputed only when one of them changes. */
    private suspend fun lookLoop() {
        combine(_world, _options, _selected, _tour) { w, o, s, t -> LookInputs(w, o, s, t) }.collectLatest { (w, o, sel, tour) ->
            if (w == null) return@collectLatest
            val look = withContext(Dispatchers.Default) {
                val n = w.scene.size
                val emphasisIds = tour?.stop?.emphasis.orEmpty()
                val emphasis = if (tour != null && emphasisIds.isNotEmpty()) BooleanArray(n) { w.scene.id(it) in emphasisIds } else null
                val shown = BooleanArray(n) { i -> (w.typeKey[i] in o.types && w.region[i] in o.regions) || emphasis?.get(i) == true }
                SceneLook(o.scale, shown, w.shape, emphasis, sel?.let { w.scene.indexOf(it) } ?: -1, o.seeThrough)
            }
            shared.look = look
        }
    }

    /**
     * Positions of the whole catalogue, in pairs of batches the renderer moves between. One batch
     * every two seconds at real speed, more often when time runs faster (the time between two
     * batches stays at or below 150 s of scene time, where the interpolation is good to about
     * 20 m, see docs/explore.md). A change of clock, catalogue or visibility cancels the work in
     * hand and starts again.
     */
    private suspend fun batchLoop() {
        combine(_world, _clock, _visible) { w, clock, v -> Triple(w, clock, v) }.collectLatest { (w, clock, visible) ->
            if (w == null || clock == null || !visible) return@collectLatest
            withContext(Dispatchers.Default) {
                val context = coroutineContext
                val cancelled = { !context.isActive }
                val speed = if (clock.following) 1.0 else clock.speed
                val start = clock.at(elapsed(), Instant.now())
                if (speed == 0.0) {
                    val b = w.scene.states(start, cancelled) ?: return@withContext
                    publish(Batches(clock, null, b))
                    awaitCancellation() // paused: nothing moves until the clock changes
                }
                val realStep = when {
                    speed <= 1.0 -> 2.0
                    speed <= 60.0 -> 0.5
                    else -> 0.25
                }
                val span = speed * realStep
                var b = w.scene.states(start, cancelled) ?: return@withContext
                var next = w.scene.states(plusSeconds(start, span), cancelled) ?: return@withContext
                publish(Batches(clock, b, next))
                b = next
                while (context.isActive) {
                    val remaining = secondsBetween(clock.at(elapsed(), Instant.now()), b.at)
                    val lead = BATCH_LEAD * span
                    if (remaining > lead) {
                        delay((((remaining - lead) / speed) * 1000.0).toLong().coerceIn(2L, 1000L))
                        continue
                    }
                    next = w.scene.states(plusSeconds(b.at, span), cancelled) ?: return@withContext
                    publish(Batches(clock, b, next))
                    b = next
                    delay(2L)
                }
            }
        }
    }

    private fun publish(batches: Batches) {
        shared.batches = batches
        latest = batches.b
    }

    @Volatile private var latest: SceneStates? = null

    /** The chosen object's card and lines, the time label and the counts, a few times a second. */
    private suspend fun cardLoop() {
        combine(_world, _selected, _visible) { w, s, v -> Triple(w, s, v) }.collectLatest { (w, id, visible) ->
            if (w == null || !visible) return@collectLatest
            var tick = 0
            while (coroutineContext.isActive) {
                val clock = _clock.value
                if (clock != null) {
                    val wall = Instant.now()
                    val el = elapsed()
                    val at = clock.at(el, wall)
                    _now.value = ExploreNow(at, wall, clock.kind(at, wall), clock)
                    if (clock.atEnd(el, wall)) {
                        setClock(clock.withSpeed(0.0, el, wall))
                        _note.value = "That is as far as the orbit data reach, so time is paused here."
                    }
                    val obj = id?.let { w.objects[it] }
                    if (obj != null) {
                        val index = w.scene.indexOf(obj.id)
                        val state = if (index >= 0) w.scene.objectState(obj.id, at) else null
                        _card.value = ExploreCard(
                            obj = obj,
                            at = at,
                            hasElements = index >= 0,
                            state = state,
                            family = if (index >= 0) w.scene.family(index) else null,
                            summary = if (index >= 0) w.scene.summary(index) else null,
                            epoch = if (index >= 0) w.scene.epoch(index) else null,
                            sunSynchronous = index >= 0 && regionOf(w.scene.family(index)) == OrbitRegion.LOW && w.scene.isSunSynchronous(index),
                            behindEarth = shared.selectedBehindEarth,
                        )
                        if (index >= 0) refreshLines(w, obj.id, index, at)
                    }
                    if (tick++ % 4 == 0) _summary.value = summarise(w)
                }
                delay(CARD_MS)
            }
        }
    }

    /** The chosen object's orbit and ground track: worked out when it is chosen and again once the scene's time has moved an eighth of a lap. */
    private fun refreshLines(w: ExploreWorld, id: Long, index: Int, at: Instant) {
        val current = shared.lines
        if (current != null && current.index == index && abs(secondsBetween(current.centre, at)) < current.periodSeconds / 8.0) return
        val track = w.scene.groundTrack(id, at)
        val path = w.scene.orbitPath(id, at)
        val count = track?.pointCount ?: 0
        val xyz = FloatArray(3 * count)
        val seconds = FloatArray(count)
        val breaks = BooleanArray(count)
        var k = 0
        track?.segments?.forEach { piece ->
            piece.forEachIndexed { j, point ->
                val p = SceneScaling.surfacePoint(point.latitudeDeg, point.longitudeDeg, TRACK_LIFT)
                xyz[3 * k] = p.x.toFloat()
                xyz[3 * k + 1] = p.y.toFloat()
                xyz[3 * k + 2] = p.z.toFloat()
                seconds[k] = secondsBetween(at, point.at).toFloat()
                breaks[k] = j == 0
                k++
            }
        }
        val period = (track?.periodMinutes ?: path?.periodMinutes ?: w.scene.summary(index)?.periodMinutes ?: 90.0) * 60.0
        shared.lines = SceneLines(index, at, period, path, xyz, seconds, breaks)
    }

    private fun summarise(w: ExploreWorld): SceneSummary {
        val states = latest ?: return SceneSummary(usable = w.scene.size)
        val look = shared.look
        val n = w.scene.size
        if (states.size != n) return SceneSummary(usable = n)
        var placed = 0
        var shown = 0
        val shownByType = HashMap<String, Int>()
        val placedByType = HashMap<String, Int>()
        val placedByRegion = HashMap<OrbitRegion, Int>()
        for (i in 0 until n) {
            if (!states.isOk(i)) continue
            placed++
            placedByType.merge(w.typeKey[i], 1, Int::plus)
            placedByRegion.merge(w.region[i], 1, Int::plus)
            if (look != null && look.shown.size == n && look.shown[i]) {
                shown++
                shownByType.merge(w.typeKey[i], 1, Int::plus)
            }
        }
        val behind = shared.markersBehindEarth
        return SceneSummary(n, placed, shown, shownByType, placedByType, placedByRegion, inFront = (shared.markersDrawn - behind).coerceAtLeast(0), behindEarth = behind, counted = true)
    }

    /** Everything shown with the filters in use, lowest first, for the accessible list. */
    suspend fun listRows(): List<ExploreRow> = withContext(Dispatchers.Default) {
        val w = _world.value ?: return@withContext emptyList()
        val states = latest ?: return@withContext emptyList()
        val look = shared.look ?: return@withContext emptyList()
        val n = w.scene.size
        if (states.size != n || look.shown.size != n) return@withContext emptyList()
        val rows = ArrayList<ExploreRow>()
        for (i in 0 until n) {
            if (!states.isOk(i) || !look.shown[i]) continue
            val o = w.byIndex[i] ?: continue
            val position = states.position(i) ?: continue
            rows += ExploreRow(o, w.region[i], Frames.ecefToGeodetic(position).heightKm)
        }
        rows.sortBy { it.heightKm }
        rows
    }

    private data class LookInputs(val w: ExploreWorld?, val o: ExploreOptions, val s: Long?, val t: TourProgress?)

    companion object {
        const val CARD_MS = 250L

        /** The next batch is worked out when the scene's time is this share of a batch span short of the newest one. */
        const val BATCH_LEAD = 0.2

        /** The ground track floats this far above the surface [Earth radii], about 25 km (the renderer's globe is faceted). */
        const val TRACK_LIFT = 0.004

        fun shapeOf(t: ObjectType): Byte = when (t) {
            ObjectType.PAYLOAD -> 0
            ObjectType.ROCKET_BODY -> 1
            ObjectType.DEBRIS -> 2
            ObjectType.UNKNOWN, ObjectType.NOT_PROVIDED -> 3
        }

        fun plusSeconds(at: Instant, seconds: Double): Instant {
            val whole = floor(seconds)
            return at.plusSeconds(whole.toLong()).plusNanos(((seconds - whole) * 1.0e9).toLong())
        }
    }
}
