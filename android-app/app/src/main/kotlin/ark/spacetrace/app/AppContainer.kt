package ark.spacetrace.app

import android.content.Context
import ark.spacetrace.app.data.CatalogRepository
import ark.spacetrace.app.data.CatalogState
import ark.spacetrace.app.data.CityRepository
import ark.spacetrace.app.data.ContentRepository
import ark.spacetrace.app.data.EarthTodayRepository
import ark.spacetrace.app.data.SettingsRepository
import ark.spacetrace.app.feature.journal.JournalDatabase
import ark.spacetrace.app.speech.Narrator
import java.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import ark.spacetrace.sky.SkyEngine

/**
 * Manual dependency injection: one container per process, created by [ArkApp]. The app is small
 * enough that a framework would add more than it saves (docs/architecture.md).
 */
class AppContainer(context: Context, val clock: Clock = Clock.systemUTC()) {
    private val app = context.applicationContext
    val settings by lazy { SettingsRepository(app) }
    val cities by lazy { CityRepository(app.assets) }
    val content by lazy { ContentRepository(app.assets) }
    val catalog by lazy { CatalogRepository(app, BuildConfig.VERSION_CODE, BuildConfig.SNAPSHOT_BASE_URL) }
    /** Real pictures of the whole Earth; downloads happen only when a grown-up has switched them on. */
    val earthToday by lazy { EarthTodayRepository(app) { settings.settings.first().realEarthPictures } }
    val journalDb by lazy { JournalDatabase.open(app) }
    val narrator by lazy { Narrator(app) }

    private val engineLock = Mutex()
    @Volatile private var engineCache: Pair<String, SkyEngine>? = null

    /**
     * The sky engine for a catalogue snapshot: one propagator per object, built once per snapshot
     * off the main thread and shared by Home and Sky. A new snapshot replaces it.
     */
    suspend fun skyEngine(state: CatalogState): SkyEngine = engineLock.withLock {
        engineCache?.takeIf { it.first == state.manifest.snapshotId }?.second
            ?: withContext(Dispatchers.Default) { SkyEngine(state.objects) }.also { engineCache = state.manifest.snapshotId to it }
    }

    /** The city list, read off the main thread (7342 places). */
    suspend fun cityRepo(): CityRepository = withContext(Dispatchers.IO) { cities }

    /**
     * Reads the bundled files in the background right after start, so the first screens find them
     * ready. Failures are kept by each repository and shown where they matter; nothing throws here.
     */
    fun prewarm(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            runCatching { cities }
            runCatching { content.load() }
            catalog.load()
            runCatching { earthToday.load() }
            runCatching { cities.warmSearch() }
        }
    }
}
