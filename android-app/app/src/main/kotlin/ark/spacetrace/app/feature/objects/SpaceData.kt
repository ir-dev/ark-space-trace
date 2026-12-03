package ark.spacetrace.app.feature.objects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import ark.spacetrace.app.container
import ark.spacetrace.app.data.CatalogState
import ark.spacetrace.app.data.City
import ark.spacetrace.app.data.DataMode
import ark.spacetrace.app.data.Settings
import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.sky.SkyEngine
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the object, passes and search screens need: the catalogue, its sky engine, the chosen city,
 * and which moment "now" means. The rule is the Sky screen's (SkyViewModel.defaultTime): when most
 * element sets no longer support the present, the screens show the data's own day as a labelled
 * replay instead of stretching old elements (brief §8, historical/future bounds).
 */
data class SpaceData(
    val state: CatalogState?,
    val engine: SkyEngine?,
    val city: City?,
    /** A city is chosen but the bundled list is still being read: say nothing about it yet. */
    val cityLoading: Boolean,
    /** null while not yet known. */
    val nowSupported: Boolean?,
    val loadError: String?,
) {
    val demo: Boolean get() = state?.mode == DataMode.DEMO
    val replayStart: Instant? get() = state?.let { runCatching { Instant.parse(it.manifest.generatedAt) }.getOrNull() }

    /** The moment the screens describe: now, or the start of the replay day. */
    fun moment(now: Instant = Instant.now()): Instant = if (nowSupported == false) replayStart ?: now else now
    val isReplay: Boolean get() = nowSupported == false

    val observer: Geodetic? get() = city?.let { Geodetic(it.lat, it.lon, 0.0) }
    val zone: ZoneId get() = city?.let { runCatching { ZoneId.of(it.tz) }.getOrNull() } ?: ZoneId.systemDefault()

    /** One attribution line from the snapshot's sources (brief: credit sources everywhere data appear). */
    val attribution: String? get() = state?.manifest?.attribution?.takeIf { it.isNotBlank() }

    /** The data tag shown on these screens, matching Home and Sky. */
    val dataTag: String? get() = when {
        state == null -> null
        demo && isReplay -> "Demo data · Replay"
        demo -> "Demo data"
        isReplay -> "Replay"
        else -> "Downloaded data"
    }
}

@Composable
fun rememberSpaceData(settings: Settings): SpaceData {
    val c = LocalContext.current.container
    LaunchedEffect(Unit) { c.catalog.load() }
    val state by c.catalog.state.collectAsState()
    val loadError by c.catalog.loadError.collectAsState()
    val engine by produceState<SkyEngine?>(null, state?.manifest?.snapshotId) {
        val st = state ?: return@produceState
        value = runCatching { c.skyEngine(st) }.getOrNull()
    }
    val nowSupported by produceState<Boolean?>(null, engine) {
        val e = engine ?: return@produceState
        value = withContext(Dispatchers.Default) { e.supportedFraction(Instant.now()) >= 0.5 }
    }
    val city by produceState<City?>(null, settings.cityId) { value = c.cityRepo().byId(settings.cityId) }
    return SpaceData(state, engine, city, settings.cityId != null && city == null, nowSupported, loadError)
}
