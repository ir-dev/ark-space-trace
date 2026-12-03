package ark.spacetrace.catalog

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The device's snapshot cache, in one directory:
 *
 *   snapshots/<snapshotId>/manifest.json + <payload file>   each one complete, never edited in place
 *   current                                                  the id of the snapshot in use
 *   previous                                                 the id of the one before (last known good)
 *
 * Installing writes a new folder under a temporary name, syncs it, renames it into place, then
 * swaps the `current` pointer with an atomic rename. A crash at any point leaves the old snapshot
 * in use. Loading re-checks the checksum; if the current snapshot is damaged the previous one is
 * used, and failing that the caller falls back to the bundled demo data.
 */
class SnapshotStore(private val root: File) {

    data class Loaded(val manifest: SnapshotManifest, val payload: CatalogPayload)

    private val snapshotsDir get() = File(root, "snapshots")
    private val currentFile get() = File(root, "current")
    private val previousFile get() = File(root, "previous")

    fun currentId(): String? = readPointer(currentFile)

    /** Validates and installs. Throws [SnapshotException] (nothing changes) when the input is bad. */
    @Synchronized
    fun install(manifest: SnapshotManifest, payloadBytes: ByteArray, appVersionCode: Int) {
        SnapshotValidator.checkManifest(manifest, appVersionCode)
        SnapshotValidator.checkPayload(manifest, payloadBytes)
        snapshotsDir.mkdirs()
        val finalDir = File(snapshotsDir, manifest.snapshotId)
        if (!finalDir.isDirectory) {
            val staging = File(snapshotsDir, ".staging-${manifest.snapshotId}-${System.nanoTime()}")
            try {
                staging.mkdirs()
                writeSynced(File(staging, "manifest.json"), SnapshotCodec.encodeManifest(manifest))
                writeSynced(File(staging, manifest.payload.path), payloadBytes)
                Files.move(staging.toPath(), finalDir.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally {
                if (staging.exists()) staging.deleteRecursively()
            }
        }
        val old = currentId()
        if (old != manifest.snapshotId) {
            if (old != null) writePointer(previousFile, old)
            writePointer(currentFile, manifest.snapshotId)
        }
        pruneExcept(setOfNotNull(currentId(), readPointer(previousFile)))
    }

    /** The newest snapshot that still passes validation, or null. Damaged ones are skipped. */
    fun loadBest(appVersionCode: Int): Pair<Loaded?, List<SnapshotProblem>> {
        val problems = ArrayList<SnapshotProblem>()
        for (id in listOfNotNull(currentId(), readPointer(previousFile)).distinct()) {
            try {
                return load(id, appVersionCode) to problems
            } catch (e: SnapshotException) {
                problems += e.problem
            } catch (e: IOException) {
                problems += SnapshotProblem.Malformed("snapshot $id: ${e.message}")
            }
        }
        return null to problems
    }

    fun load(id: String, appVersionCode: Int): Loaded {
        val dir = File(snapshotsDir, id)
        val manifest = SnapshotCodec.decodeManifest(File(dir, "manifest.json").readBytes())
        SnapshotValidator.checkManifest(manifest, appVersionCode)
        val payload = SnapshotValidator.checkPayload(manifest, File(dir, manifest.payload.path).readBytes())
        return Loaded(manifest, payload)
    }

    /** Removes every downloaded snapshot (parent "reset downloaded data"). Bundled demo data stay. */
    @Synchronized
    fun clear() {
        currentFile.delete()
        previousFile.delete()
        snapshotsDir.deleteRecursively()
    }

    private fun pruneExcept(keep: Set<String>) {
        snapshotsDir.listFiles()?.forEach { f ->
            if (f.isDirectory && f.name !in keep) f.deleteRecursively()
        }
    }

    private fun readPointer(f: File): String? =
        runCatching { f.readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun writePointer(f: File, value: String) {
        root.mkdirs()
        val tmp = File(root, ".${f.name}.tmp")
        writeSynced(tmp, value.toByteArray())
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun writeSynced(f: File, bytes: ByteArray) {
        FileOutputStream(f).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
    }
}

/**
 * One device refresh: fetch the manifest, and the payload only when the snapshot is new.
 * [fetch] does the HTTPS GET (injected, so tests drive every failure). The outcome is reported
 * exactly: a failed download is never "up to date" and never "updated".
 */
class SnapshotUpdater(
    private val store: SnapshotStore,
    private val baseUrl: String,
    private val appVersionCode: Int,
    private val fetch: (url: String, maxBytes: Long) -> ByteArray,
) {
    sealed class Outcome {
        data class Installed(val snapshotId: String, val records: Int) : Outcome()
        data class AlreadyCurrent(val snapshotId: String) : Outcome()
        data class Failed(val problem: String, val keptSnapshotId: String?) : Outcome()
        data object NotConfigured : Outcome()
    }

    fun refresh(): Outcome {
        if (baseUrl.isBlank()) return Outcome.NotConfigured
        val base = baseUrl.trimEnd('/')
        val kept = store.currentId()
        return try {
            val manifest = SnapshotCodec.decodeManifest(fetch("$base/manifest.json", SnapshotFormat.MAX_MANIFEST_BYTES.toLong()))
            SnapshotValidator.checkManifest(manifest, appVersionCode)
            if (manifest.kind != SnapshotKind.PRODUCTION) {
                return Outcome.Failed("The server offered a ${manifest.kind.name.lowercase()} snapshot, not a production one.", kept)
            }
            if (manifest.snapshotId == kept) return Outcome.AlreadyCurrent(kept)
            val payload = fetch("$base/${manifest.payload.path}", manifest.payload.compressedBytes)
            store.install(manifest, payload, appVersionCode)
            Outcome.Installed(manifest.snapshotId, manifest.payload.recordCount)
        } catch (e: SnapshotException) {
            Outcome.Failed(e.problem.message, kept)
        } catch (e: IOException) {
            Outcome.Failed("Download failed: ${e.message ?: e.javaClass.simpleName}", kept)
        }
    }
}
