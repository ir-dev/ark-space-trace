package ark.spacetrace.app.feature.sky

import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ark.spacetrace.app.AppContainer
import ark.spacetrace.app.data.CatalogState
import ark.spacetrace.app.data.City
import ark.spacetrace.app.data.DataMode
import ark.spacetrace.app.feature.journal.EntryKind
import ark.spacetrace.app.feature.journal.Favourite
import ark.spacetrace.app.feature.journal.JournalEntry
import ark.spacetrace.app.feature.journal.ObservationStatus
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.orbit.Pass
import ark.spacetrace.orbit.PassSearchResult
import ark.spacetrace.pose.Wmm2025
import ark.spacetrace.sky.MoonInSky
import ark.spacetrace.sky.PassTrack
import ark.spacetrace.sky.SkyEngine
import ark.spacetrace.sky.SkyFailure
import ark.spacetrace.sky.SkyLight
import ark.spacetrace.sky.SkyObjectState
import ark.spacetrace.sky.SkySnapshot
import ark.spacetrace.sky.StarInSky
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** The observing point: a city centre from the bundled list (no device location, brief §3). */
data class SkyObserver(val city: City, val geodetic: Geodetic, val zone: ZoneId, val declinationDeg: Double, val declinationNote: String?, val expectedFieldNt: Double)

/** One drawable moment of the sky. Below-horizon objects are not kept, except the selected one. */
data class SkyFrame(
    val at: Instant,
    val kind: SkyTimeKind,
    val above: List<SkyObjectState>,
    val selected: SkyObjectState?,
    val selectedFailure: SkyFailure?,
    val moon: MoonInSky?,
    val stars: List<StarInSky>,
    val light: SkyLight,
    val failedCount: Int,
    /** Height of the Sun [deg], for the colours of the drawn sky. Its direction is never kept. */
    val sunElevationDeg: Double = SkyColours.UNKNOWN_SUN_DEG,
)

sealed interface PassInfo {
    data object None : PassInfo
    data object Searching : PassInfo
    /** [track] is the pass in progress or the next one; [upcoming] the passes of the search window, in order. */
    data class Ready(val track: PassTrack?, val upcoming: List<Pass>, val windowHours: Int, val computedFor: Instant, val note: String?) : PassInfo
}

private const val TAG = "ArkSky"

class SkyViewModel(private val c: AppContainer) : ViewModel() {
    val catalog: StateFlow<CatalogState?> = c.catalog.state

    private val _engine = MutableStateFlow<SkyEngine?>(null)
    val engine: StateFlow<SkyEngine?> = _engine

    private val _observer = MutableStateFlow<SkyObserver?>(null)
    val observer: StateFlow<SkyObserver?> = _observer

    private val _time = MutableStateFlow<SkyTime?>(null)
    val time: StateFlow<SkyTime?> = _time

    private val _visible = MutableStateFlow(false)
    private val _selected = MutableStateFlow<Long?>(null)
    val selected: StateFlow<Long?> = _selected

    private val _frame = MutableStateFlow<SkyFrame?>(null)
    val frame: StateFlow<SkyFrame?> = _frame

    private val _pass = MutableStateFlow<PassInfo>(PassInfo.None)
    val pass: StateFlow<PassInfo> = _pass

    private val _passWindowHours = MutableStateFlow(48)

    val favourites: StateFlow<Set<Long>> = c.journalDb.dao().favourites().map { list -> list.map { it.objectId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** A short message after saving to the journal ("Saved to your journal"). */
    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast

    init {
        viewModelScope.launch {
            c.catalog.load()
            c.catalog.state.filterNotNull().collectLatest { st ->
                val e = c.skyEngine(st)
                _engine.value = e
                if (_time.value == null) _time.value = defaultTime(e, st)
            }
        }
        viewModelScope.launch { frameLoop() }
        viewModelScope.launch { passLoop() }
    }

    // ---------------------------------------------------------------------------------- inputs

    fun setCity(city: City?) {
        if (city == null) { _observer.value = null; return }
        if (_observer.value?.city?.id == city.id) return
        val geo = Geodetic(city.lat, city.lon, 0.0)
        val zone = runCatching { ZoneId.of(city.tz) }.getOrDefault(ZoneId.systemDefault())
        // Declination for the city, once per city (docs/pose.md §2). Errors leave magnetic north.
        val field = runCatching { Wmm2025.field(city.lat, city.lon, 0.0, Wmm2025.decimalYear(Instant.now())) }.getOrNull()
        val decl = field?.first?.declinationDeg?.takeIf { it.isFinite() } ?: 0.0
        val reliability = field?.let { Wmm2025.declinationReliability(city.lat, it.first) }
        val note = when {
            field == null -> "The compass correction for this city could not be worked out."
            field.second != Wmm2025.Validity.VALID -> "The compass correction model is out of date."
            reliability != null && reliability != Wmm2025.DeclinationReliability.OK -> "Compasses are unreliable this close to a magnetic pole. Line up the sky by hand."
            else -> null
        }
        _observer.value = SkyObserver(city, geo, zone, decl, note, field?.first?.totalNt ?: 0.0)
    }

    fun setPassWindowHours(h: Int) { _passWindowHours.value = h.coerceIn(24, 72) }

    /** Called from onResume/onPause: no propagation runs while the screen is not visible (brief §12). */
    fun setVisible(v: Boolean) { _visible.value = v }

    fun select(id: Long?) { _selected.value = id }

    // ------------------------------------------------------------------------------------ time

    private fun elapsed() = SystemClock.elapsedRealtimeNanos()

    private fun defaultTime(e: SkyEngine, st: CatalogState): SkyTime {
        val now = Instant.now()
        // Bounded propagation: if most elements no longer support "now", show their own day as a
        // labelled replay instead of stretching them (brief §8, historical/future bounds).
        return if (e.supportedFraction(now) >= 0.5) SkyTime.now(elapsed(), now)
        else SkyTime.replay(replayStart(st), elapsed())
    }

    private fun replayStart(st: CatalogState): Instant =
        runCatching { Instant.parse(st.manifest.generatedAt) }.getOrDefault(Instant.now())

    /** True when "now" is too far from the data for most objects (old demo data): only replay makes sense. */
    fun nowSupported(): Boolean = _engine.value?.supportedFraction(Instant.now())?.let { it >= 0.5 } ?: false

    fun backToNow() {
        val e = _engine.value ?: return
        val st = catalog.value ?: return
        _time.value = if (nowSupported()) SkyTime.now(elapsed(), Instant.now()) else SkyTime.replay(replayStart(st), elapsed())
    }

    /** Jump to [minutes] after the base time (now, or the start of the replay), keeping the current speed. */
    fun setOffsetMinutes(minutes: Long) {
        val t = _time.value ?: return
        val base = t.replayOf ?: Instant.now()
        val speed = if (t.following) 1.0 else t.speed
        _time.value = if (minutes == 0L && t.replayOf == null && speed == 1.0) SkyTime.now(elapsed(), Instant.now())
        else SkyTime(false, base.plus(Duration.ofMinutes(minutes)), elapsed(), speed, t.replayOf)
    }

    fun offsetMinutes(): Long {
        val t = _time.value ?: return 0
        val at = t.at(elapsed(), Instant.now())
        val base = t.replayOf ?: Instant.now()
        return Duration.between(base, at).toMinutes()
    }

    fun setSpeed(speed: Double) {
        val t = _time.value ?: return
        _time.value = if (speed == 1.0 && t.replayOf == null && t.kind(t.at(elapsed(), Instant.now()), Instant.now()) == SkyTimeKind.NOW) {
            SkyTime.now(elapsed(), Instant.now())
        } else t.reanchor(elapsed(), Instant.now()).copy(speed = speed)
    }

    fun currentInstant(): Instant? = _time.value?.at(elapsed(), Instant.now())

    // ------------------------------------------------------------------------------ the loops

    private suspend fun frameLoop() {
        combine(_engine, _observer, _time, _visible) { e, o, t, v -> FrameInputs(e, o, t, v) }.collectLatest { (e, o, t, visible) ->
            if (e == null || o == null || t == null || !visible) return@collectLatest
            var full: SkySnapshot? = null
            var fullAtElapsed = 0L
            var aboveIds: Set<Long> = emptySet()
            while (coroutineContext.isActive) {
                val wall = Instant.now()
                val now = elapsed()
                val at = t.at(now, wall)
                val kind = t.kind(at, wall)
                // Full sweeps find what is above the horizon; between them only those (and the
                // selection) are recomputed, so motion stays smooth at little cost.
                val fullEveryNanos = (2_000_000_000L / maxOf(1.0, if (t.following) 1.0 else t.speed)).toLong().coerceAtLeast(150_000_000L)
                val needFull = full == null || now - fullAtElapsed >= fullEveryNanos
                val snap = try {
                    withContext(Dispatchers.Default) {
                        if (needFull) e.snapshot(at, o.geodetic) else e.snapshot(at, o.geodetic, aboveIds + listOfNotNull(_selected.value))
                    }
                } catch (ex: IllegalArgumentException) {
                    Log.w(TAG, "snapshot refused", ex)
                    return@collectLatest
                }
                if (needFull) {
                    full = snap
                    fullAtElapsed = now
                    aboveIds = snap.objects.asSequence().filter { it.elevationDeg > ABOVE_MARGIN_DEG }.map { it.id }.toSet()
                }
                val base = full ?: snap
                val sel = _selected.value
                val selState = snap.objects.firstOrNull { it.id == sel }
                _frame.value = SkyFrame(
                    at = at,
                    kind = kind,
                    above = snap.objects.filter { it.elevationDeg > e.config.horizonDeg },
                    selected = selState,
                    selectedFailure = sel?.let { snap.failed[it] },
                    moon = base.moon,
                    stars = base.stars,
                    light = snap.light,
                    failedCount = base.failed.size,
                    sunElevationDeg = snap.sunElevationDeg,
                )
                delay(FRAME_MS)
            }
        }
    }

    private suspend fun passLoop() {
        combine(_engine, _observer, _selected, _visible, _passWindowHours) { e, o, s, v, h -> PassInputs(e, o, s, v, h) }.collectLatest { (e, o, id, visible, hours) ->
            if (e == null || o == null || id == null || !e.has(id)) { _pass.value = PassInfo.None; return@collectLatest }
            if (!visible) return@collectLatest
            while (coroutineContext.isActive) {
                val at = currentInstant() ?: return@collectLatest
                _pass.value = PassInfo.Searching
                val result = withContext(Dispatchers.Default) {
                    val ctx = coroutineContext
                    val cancelled = { !ctx.isActive }
                    val track = e.passTrack(id, o.geodetic, at, searchHours = hours.toDouble(), isCancelled = cancelled)
                    ensureActive()
                    val passes = e.passes(id, o.geodetic, at, windowHours = hours.toDouble(), isCancelled = cancelled)
                    track to passes
                }
                val (track, passes) = result
                val ready = when (passes) {
                    is PassSearchResult.Passes -> PassInfo.Ready(track, passes.passes, hours, at,
                        when {
                            passes.alwaysAboveHorizon -> "It stays above the horizon of your city the whole time."
                            passes.truncated && passes.truncation == ark.spacetrace.orbit.PassTruncation.BOUNDS_CLIPPED ->
                                "The orbit data only reach ${SkyTimeText.dayAndTime(passes.windowEnd, at, o.zone)}, so later passes are not shown."
                            passes.truncated -> "Only part of the time could be searched."
                            else -> null
                        })
                    is PassSearchResult.Failed -> PassInfo.Ready(null, emptyList(), hours, at, "Passes could not be worked out for this time: the orbit data do not reach it.")
                    PassSearchResult.Cancelled, null -> return@collectLatest
                }
                _pass.value = ready
                // Search again when the sky time leaves the pass shown, jumps, or after a while.
                while (coroutineContext.isActive) {
                    delay(1_000)
                    val now = currentInstant() ?: break
                    val end = track?.pass?.set?.at ?: track?.points?.lastOrNull()?.at
                    val moved = Duration.between(at, now)
                    if (end != null && now.isAfter(end)) break
                    if (moved.isNegative && moved.abs() > Duration.ofMinutes(1)) break
                    if (moved > Duration.ofHours(6)) break
                    if (track == null && moved > Duration.ofMinutes(15)) break
                }
            }
        }
    }

    // ------------------------------------------------------------------------- journal actions

    fun toggleFavourite(o: CatalogObject) = viewModelScope.launch {
        val dao = c.journalDb.dao()
        if (o.id in favourites.value) dao.removeFavourite(o.id) else dao.addFavourite(Favourite(o.id, o.name, System.currentTimeMillis()))
    }

    /**
     * Saves what the family explored. [pass] given: a "Predicted pass" entry for its highest point.
     * Neither is a sighting; the journal lets the family change the status themselves later.
     */
    fun saveToJournal(o: CatalogObject, pass: Pass?) = viewModelScope.launch {
        val st = catalog.value
        val obs = _observer.value
        val f = _frame.value
        c.journalDb.dao().insert(
            JournalEntry(
                createdAtMillis = System.currentTimeMillis(),
                kind = EntryKind.OBJECT,
                status = if (pass != null) ObservationStatus.PREDICTED_PASS else ObservationStatus.EXPLORED,
                objectId = o.id,
                objectName = o.name,
                snapshotId = st?.manifest?.snapshotId,
                demoData = st?.mode == DataMode.DEMO,
                cityName = obs?.city?.name,
                predictedAtMillis = (pass?.culmination?.at ?: f?.at)?.toEpochMilli(),
                elementEpoch = o.elements?.epoch,
            ),
        )
        _toast.value = if (pass != null) "Saved the predicted pass to your journal." else "Saved to your journal."
    }

    fun clearToast() { _toast.value = null }

    private data class FrameInputs(val e: SkyEngine?, val o: SkyObserver?, val t: SkyTime?, val v: Boolean)
    private data class PassInputs(val e: SkyEngine?, val o: SkyObserver?, val id: Long?, val v: Boolean, val hours: Int)

    companion object {
        /** Objects a little below the horizon are rechecked between full sweeps, so a rising object appears without delay. */
        const val ABOVE_MARGIN_DEG = -3.0
        const val FRAME_MS = 140L
    }
}
