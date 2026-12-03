package ark.spacetrace.app.data

import android.content.Context
import android.util.Log
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.CatalogSearch
import ark.spacetrace.catalog.SnapshotCodec
import ark.spacetrace.catalog.SnapshotKind
import ark.spacetrace.catalog.SnapshotManifest
import ark.spacetrace.catalog.SnapshotStore
import ark.spacetrace.catalog.SnapshotUpdater
import ark.spacetrace.catalog.SnapshotValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.time.Instant

/** Where the objects on screen come from. Demo data are always labelled and shown as replay. */
enum class DataMode { DEMO, LIVE }

data class CatalogState(
    val mode: DataMode,
    val manifest: SnapshotManifest,
    val objects: List<CatalogObject>,
    val search: CatalogSearch,
    /** Problems met while loading downloaded data (shown in the parent area, never as an error screen). */
    val loadProblems: List<String> = emptyList(),
) {
    val byId: Map<Long, CatalogObject> = objects.associateBy { it.id }
}

@Serializable
data class SyncStatus(
    val lastAttemptAt: String? = null,
    val lastOutcome: String? = null,
    val lastSuccessAt: String? = null,
    val ok: Boolean? = null,
)

/**
 * Owns the catalogue: the bundled demo snapshot (assets/demo) and downloaded snapshots
 * (files/catalog, see [SnapshotStore]). The newest valid downloaded snapshot wins; when there is
 * none, or it is damaged, the demo snapshot is used and labelled as such.
 */
private const val TAG = "ArkCatalog"

class CatalogRepository(
    private val context: Context,
    private val appVersionCode: Int,
    private val snapshotBaseUrl: String,
) {
    private val store = SnapshotStore(File(context.filesDir, "catalog"))
    private val statusFile = File(context.filesDir, "catalog-sync.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val mutex = Mutex()

    private val _state = MutableStateFlow<CatalogState?>(null)
    val state: StateFlow<CatalogState?> = _state

    private val _sync = MutableStateFlow(readStatus())
    val sync: StateFlow<SyncStatus> = _sync

    val updatesConfigured: Boolean get() = snapshotBaseUrl.isNotBlank()

    /**
     * Set when not even the bundled demo snapshot could be opened (a damaged install). Screens then
     * explain that orbit data are missing; lessons and the journal keep working.
     */
    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError

    /** Loads once; never throws. Returns null only when no data at all could be opened. */
    suspend fun load(): CatalogState? = mutex.withLock {
        _state.value ?: withContext(Dispatchers.IO) {
            val started = System.nanoTime()
            try {
                loadNow().also {
                    _loadError.value = null
                    Log.i(TAG, "catalogue ${it.manifest.snapshotId} (${it.mode}) loaded: ${it.objects.size} objects in ${(System.nanoTime() - started) / 1_000_000} ms")
                }
            } catch (e: Exception) {
                Log.w(TAG, "no catalogue could be opened", e)
                _loadError.value = e.message ?: e.javaClass.simpleName
                null
            }
        }?.also { _state.value = it }
    }

    private fun loadNow(): CatalogState {
        val (downloaded, problems) = store.loadBest(appVersionCode)
        if (downloaded != null) {
            return CatalogState(DataMode.LIVE, downloaded.manifest, downloaded.payload.objects, CatalogSearch(downloaded.payload.objects), problems.map { it.message })
        }
        val demo = loadDemo()
        val t = System.nanoTime()
        val search = CatalogSearch(demo.second)
        Log.d(TAG, "search index built in ${(System.nanoTime() - t) / 1_000_000} ms")
        return CatalogState(DataMode.DEMO, demo.first, demo.second, search, problems.map { it.message })
    }

    /** The bundled demo snapshot, validated like any other (its checksum is in the manifest). */
    fun loadDemo(): Pair<SnapshotManifest, List<CatalogObject>> {
        val t0 = System.nanoTime()
        fun ms() = (System.nanoTime() - t0) / 1_000_000
        val manifest = SnapshotCodec.decodeManifest(context.assets.open("demo/manifest.json").use { it.readBytes() })
        check(manifest.kind == SnapshotKind.DEMO) { "bundled snapshot is not marked demo" }
        SnapshotValidator.checkManifest(manifest, appVersionCode)
        // The Android build tools store `.gz` assets unpacked and without the `.gz` ending, so the
        // bundled payload is normally found under the unpacked name and checked by its content hash.
        val packed = runCatching { context.assets.open("demo/${manifest.payload.path}").use { it.readBytes() } }.getOrNull()
        val payload = if (packed != null) {
            SnapshotValidator.checkPayload(manifest, packed)
        } else {
            val unpacked = context.assets.open("demo/${manifest.payload.path.removeSuffix(".gz")}").use { it.readBytes() }
            Log.d(TAG, "demo payload read: ${unpacked.size} bytes at ${ms()} ms")
            SnapshotValidator.checkUnpackedPayload(manifest, unpacked)
        }
        Log.d(TAG, "demo payload verified and decoded at ${ms()} ms")
        return manifest to payload.objects
    }

    /** One refresh. The outcome is recorded exactly; a failed download never reads as success. */
    suspend fun refresh(): SnapshotUpdater.Outcome = mutex.withLock {
        withContext(Dispatchers.IO) {
            val outcome = SnapshotUpdater(store, snapshotBaseUrl, appVersionCode, ::httpsGet).refresh()
            val now = Instant.now().toString()
            val text = when (outcome) {
                is SnapshotUpdater.Outcome.Installed -> "Updated: ${outcome.records} objects (${outcome.snapshotId})"
                is SnapshotUpdater.Outcome.AlreadyCurrent -> "Already up to date (${outcome.snapshotId})"
                is SnapshotUpdater.Outcome.Failed -> "Update failed: ${outcome.problem}"
                SnapshotUpdater.Outcome.NotConfigured -> "Updates are not set up in this build"
            }
            val ok = outcome is SnapshotUpdater.Outcome.Installed || outcome is SnapshotUpdater.Outcome.AlreadyCurrent
            val status = SyncStatus(now, text, if (ok) now else _sync.value.lastSuccessAt, ok)
            writeStatus(status)
            _sync.value = status
            if (outcome is SnapshotUpdater.Outcome.Installed) runCatching { loadNow() }.onSuccess { _state.value = it; _loadError.value = null }
            outcome
        }
    }

    /** Parent "remove downloaded data": back to the bundled demo snapshot. */
    suspend fun clearDownloads() = mutex.withLock {
        withContext(Dispatchers.IO) {
            store.clear()
            statusFile.delete()
            _sync.value = SyncStatus()
            runCatching { loadNow() }.onSuccess { _state.value = it; _loadError.value = null }
                .onFailure { _state.value = null; _loadError.value = it.message }
        }
    }

    private fun readStatus(): SyncStatus =
        runCatching { json.decodeFromString(SyncStatus.serializer(), statusFile.readText()) }.getOrDefault(SyncStatus())

    private fun writeStatus(s: SyncStatus) {
        val tmp = File(statusFile.parentFile, ".${statusFile.name}.tmp")
        tmp.writeText(json.encodeToString(SyncStatus.serializer(), s))
        tmp.renameTo(statusFile)
    }

    /**
     * Plain HTTPS GET of a static file. Sends no identifiers, cookies, location or settings: the
     * request is the same for every device (docs/privacy.md, "Network requests").
     */
    private fun httpsGet(url: String, maxBytes: Long): ByteArray {
        val uri = URI(url)
        if (uri.scheme != "https") throw IOException("refusing non-HTTPS URL")
        val c = uri.toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        c.instanceFollowRedirects = true
        c.useCaches = false
        c.setRequestProperty("User-Agent", "ArkSpaceTrace-Android")
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            val declared = c.contentLengthLong
            if (declared > maxBytes) throw IOException("file larger than expected ($declared > $maxBytes bytes)")
            val bytes = c.inputStream.use { it.readNBytesCompat(maxBytes + 1) }
            if (bytes.size > maxBytes) throw IOException("file larger than expected")
            if (declared >= 0 && bytes.size.toLong() != declared) throw IOException("incomplete download (${bytes.size} of $declared bytes)")
            return bytes
        } finally {
            c.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
            if (total >= limit) break
        }
        return out.toByteArray()
    }
}
