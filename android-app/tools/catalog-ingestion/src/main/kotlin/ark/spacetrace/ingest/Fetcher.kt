package ark.spacetrace.ingest

import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.nio.channels.FileLock
import java.time.Duration
import java.time.Instant
import java.util.zip.GZIPInputStream

/** What the job downloads. Groups are CelesTrak GROUP names; see docs/data.md for the choice. */
@Serializable
data class IngestConfig(
    val gpUrlTemplate: String = "https://celestrak.org/NORAD/elements/gp.php?GROUP={group}&FORMAT=csv",
    val satcatUrlTemplate: String = "https://celestrak.org/satcat/records.php?GROUP={group}&FORMAT=csv",
    // "stations" is not listed: its members are in "active" and CelesTrak asks users not to download
    // overlapping groups. "visual" adds bright rocket bodies; the debris groups add tracked fragments.
    val groups: List<String> = listOf("active", "visual", "last-30-days", "cosmos-2251-debris", "iridium-33-debris", "fengyun-1c-debris"),
    /** CelesTrak updates GP data every 2 hours and enforces one download per update. */
    val gpMinIntervalMinutes: Long = 120,
    /** SATCAT "updates manually once or twice a day". */
    val satcatMinIntervalMinutes: Long = 720,
    val userAgent: String = "ArkSpaceTrace-catalog-ingestion/1.0",
    val maxBytesPerFile: Long = 60L * 1024 * 1024,
    /** Random delay before the first request so scheduled runs do not all hit the top of the hour. */
    val startJitterSeconds: Long = 0,
)

@Serializable
data class ResourceState(
    val url: String,
    val lastFetchedAt: String? = null,
    val lastStatus: Int? = null,
    val file: String? = null,
)

@Serializable
data class FetchState(
    val resources: Map<String, ResourceState> = emptyMap(),
    /** No request at all before this instant (set after 5xx/403 answers). */
    val blockedUntil: String? = null,
    /** Set after an answer that retrying cannot fix (301/404): a person must look first. */
    val needsHuman: String? = null,
)

/** One HTTP GET. Injected so tests can drive every answer without a network. */
fun interface Http {
    fun get(url: String, userAgent: String, maxBytes: Long): HttpResult
}

data class HttpResult(val status: Int, val body: ByteArray?)

class StopQuerying(message: String) : Exception(message)

/**
 * Downloads raw CSV files while honouring CelesTrak's usage policy (read 2026-12-02):
 * - at most one download per resource per update interval (GP 2 h, SATCAT 12 h);
 * - compressed transfer (gzip);
 * - any answer other than HTTP 200 stops ALL further queries in this run and is reported for a
 *   human: 5xx → no requests for 15 minutes; 403 → none for 2 hours; 301/404 → none until a person
 *   clears `needsHuman` in the state file (retrying cannot fix them);
 * - only one run at a time (file lock), so scheduled runs never overlap.
 */
class Fetcher(
    private val config: IngestConfig,
    private val workDir: File,
    private val http: Http,
    private val now: () -> Instant = Instant::now,
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val random: () -> Double = Math::random,
    private val log: (String) -> Unit = ::println,
) {
    data class Fetched(val kind: String, val group: String, val file: File, val retrievedAt: Instant, val url: String, val fresh: Boolean)

    private val stateFile = File(workDir, "state.json")

    fun fetchAll(): List<Fetched> {
        workDir.mkdirs()
        val lockFile = RandomAccessFile(File(workDir, ".lock"), "rw")
        val lock: FileLock = lockFile.channel.tryLock() ?: run {
            lockFile.close()
            throw StopQuerying("Another ingestion run holds the lock in $workDir; not starting a second one.")
        }
        try {
            var state = loadState()
            state.needsHuman?.let { throw StopQuerying("Stopped earlier and needs a person to look first: $it (clear needsHuman in ${stateFile.path})") }
            state.blockedUntil?.let {
                if (now().isBefore(Instant.parse(it))) throw StopQuerying("Backing off until $it after an earlier error; no request sent.")
            }
            if (config.startJitterSeconds > 0) sleep((random() * config.startJitterSeconds * 1000).toLong())

            val results = ArrayList<Fetched>()
            for (group in config.groups) {
                for ((kind, template, minInterval) in listOf(
                    Triple("gp", config.gpUrlTemplate, config.gpMinIntervalMinutes),
                    Triple("satcat", config.satcatUrlTemplate, config.satcatMinIntervalMinutes),
                )) {
                    val url = template.replace("{group}", group)
                    val key = "$kind:$group"
                    val prev = state.resources[key]
                    val prevFile = prev?.file?.let { File(workDir, it) }
                    val prevAt = prev?.lastFetchedAt?.let(Instant::parse)
                    if (prevAt != null && prevFile != null && prevFile.isFile &&
                        Duration.between(prevAt, now()) < Duration.ofMinutes(minInterval)) {
                        log("reuse  $key (fetched $prevAt, interval ${minInterval}m)")
                        results += Fetched(kind, group, prevFile, prevAt, url, fresh = false)
                        continue
                    }
                    val at = now()
                    val r = try {
                        http.get(url, config.userAgent, config.maxBytesPerFile)
                    } catch (e: IOException) {
                        state = state.copy(blockedUntil = at.plus(Duration.ofMinutes(15)).toString())
                        saveState(state)
                        throw StopQuerying("Network error for $url: ${e.message}. Stopped; next attempt after ${state.blockedUntil}.")
                    }
                    if (r.status != 200 || r.body == null) {
                        state = when (r.status) {
                            in 500..599 -> state.copy(blockedUntil = at.plus(Duration.ofMinutes(15)).toString())
                            403 -> state.copy(blockedUntil = at.plus(Duration.ofHours(2)).toString())
                            else -> state.copy(needsHuman = "HTTP ${r.status} for $url at $at")
                        }
                        state = state.copy(resources = state.resources + (key to ResourceState(url, prev?.lastFetchedAt, r.status, prev?.file)))
                        saveState(state)
                        throw StopQuerying("HTTP ${r.status} for $url. All queries stopped for this run (CelesTrak policy). State: ${stateFile.path}")
                    }
                    val rel = "raw/$kind-$group.csv"
                    val f = File(workDir, rel)
                    f.parentFile.mkdirs()
                    val tmp = File(f.parentFile, ".${f.name}.tmp")
                    tmp.writeBytes(r.body)
                    if (!tmp.renameTo(f)) throw IOException("could not move $tmp to $f")
                    state = state.copy(resources = state.resources + (key to ResourceState(url, at.toString(), 200, rel)))
                    saveState(state)
                    log("fetch  $key ${r.body.size} bytes")
                    results += Fetched(kind, group, f, at, url, fresh = true)
                }
            }
            return results
        } finally {
            lock.release()
            lockFile.close()
        }
    }

    private fun loadState(): FetchState =
        if (stateFile.isFile) IngestJson.json.decodeFromString(FetchState.serializer(), stateFile.readText()) else FetchState()

    private fun saveState(s: FetchState) {
        val tmp = File(workDir, ".state.json.tmp")
        tmp.writeText(IngestJson.pretty.encodeToString(FetchState.serializer(), s))
        if (!tmp.renameTo(stateFile)) throw IOException("could not write ${stateFile.path}")
    }
}

/** HTTPS GET with gzip, a size cap and a check that the whole body arrived. */
object UrlHttp : Http {
    override fun get(url: String, userAgent: String, maxBytes: Long): HttpResult {
        val uri = URI(url)
        require(uri.scheme == "https") { "only https URLs are fetched: $url" }
        val c = uri.toURL().openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false   // a 301 is reported, not silently followed
        c.connectTimeout = 30_000
        c.readTimeout = 120_000
        c.setRequestProperty("User-Agent", userAgent)
        c.setRequestProperty("Accept-Encoding", "gzip")
        try {
            val status = c.responseCode
            if (status != 200) return HttpResult(status, null)
            val declared = c.contentLengthLong
            val raw = c.inputStream.use { it.readNBytes((maxBytes + 1).toInt()) }
            if (declared >= 0 && raw.size.toLong() != declared) throw IOException("incomplete body: ${raw.size} of $declared bytes")
            val body = if ("gzip".equals(c.contentEncoding, ignoreCase = true)) {
                GZIPInputStream(raw.inputStream()).use { it.readNBytes((maxBytes + 1).toInt()) }
            } else raw
            if (body.size > maxBytes) throw IOException("body larger than $maxBytes bytes")
            return HttpResult(200, body)
        } finally {
            c.disconnect()
        }
    }
}
