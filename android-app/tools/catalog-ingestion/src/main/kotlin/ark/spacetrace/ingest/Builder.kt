package ark.spacetrace.ingest

import ark.spacetrace.catalog.CatalogMerger
import ark.spacetrace.catalog.CelestrakCsv
import ark.spacetrace.catalog.GpRecord
import ark.spacetrace.catalog.SatcatRecord
import ark.spacetrace.catalog.SnapshotBuilder
import ark.spacetrace.catalog.SnapshotCodec
import ark.spacetrace.catalog.SnapshotKind
import ark.spacetrace.catalog.SnapshotManifest
import ark.spacetrace.catalog.SnapshotValidator
import ark.spacetrace.catalog.SourceInfo
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

object IngestJson {
    val json = Json { ignoreUnknownKeys = true }
    val pretty = Json { prettyPrint = true; encodeDefaults = true }
}

const val ATTRIBUTION =
    "Orbital data: CelesTrak (celestrak.org), from US Space Force data published via Space-Track.org. " +
        "Positions are predictions from these data, not live tracking."

const val TERMS =
    "Space-Track.org gives blanket approval to redistribute basic SSA data (GP/OMM elements, SATCAT) with " +
        "appropriate citation; CelesTrak states no separate licence. Read 2026-12-02; see docs/data.md."

/** One raw input file and where it came from. */
data class RawInput(val kind: String, val group: String, val text: String, val url: String, val retrievedAt: Instant)

class BuildRefused(message: String) : Exception(message)

/**
 * Turns raw GP + SATCAT CSV files into a validated snapshot. Refuses (keeping the last published
 * snapshot) when a file has missing columns, when too many rows are unreadable, or when the result
 * would be implausibly small compared with the previous one.
 */
class SnapshotJob(
    /** Eligibility check from :orbit-core (does SGP4 initialise and propagate at the epoch?). */
    private val elementCheck: (GpRecord) -> String?,
    private val log: (String) -> Unit = ::println,
    private val maxBadRowFraction: Double = 0.01,
) {
    fun build(inputs: List<RawInput>, kind: SnapshotKind, generatedAt: Instant, snapshotId: String? = null): Pair<SnapshotManifest, ByteArray> {
        if (inputs.none { it.kind == "gp" }) throw BuildRefused("no GP input files")
        val gp = LinkedHashMap<Long, Pair<GpRecord, MutableSet<String>>>()
        val sat = LinkedHashMap<Long, Pair<SatcatRecord, MutableSet<String>>>()
        for (input in inputs.sortedWith(compareBy({ it.kind }, { it.group }))) {
            when (input.kind) {
                "gp" -> {
                    val r = CelestrakCsv.parseGp(input.text, "${input.kind}-${input.group}")
                    checkProblems(input, r.records.size, r.problems.size, r.problems.take(5).map { it.toString() })
                    for (rec in r.records) {
                        val existing = gp[rec.catalogId]
                        if (existing == null) gp[rec.catalogId] = rec to mutableSetOf(input.group)
                        else {
                            // Same object in two groups: keep the newer element set, remember both groups.
                            existing.second += input.group
                            if (rec.epoch > existing.first.epoch) gp[rec.catalogId] = rec to existing.second
                        }
                    }
                }
                "satcat" -> {
                    val r = CelestrakCsv.parseSatcat(input.text, "${input.kind}-${input.group}")
                    checkProblems(input, r.records.size, r.problems.size, r.problems.take(5).map { it.toString() })
                    for (rec in r.records) {
                        val existing = sat[rec.catalogId]
                        if (existing == null) sat[rec.catalogId] = rec to mutableSetOf(input.group) else existing.second += input.group
                    }
                }
                else -> throw BuildRefused("unknown input kind ${input.kind}")
            }
        }
        val date = generatedAt.atOffset(ZoneOffset.UTC).toLocalDate()
        val objects = CatalogMerger(elementCheck = elementCheck).merge(
            gp.mapValues { it.value.first to it.value.second.toSet() },
            sat.mapValues { it.value.first to it.value.second.toSet() },
            date,
        )
        val sources = listOf("gp" to "CelesTrak GP (OMM CSV)", "satcat" to "CelesTrak SATCAT (CSV)").mapNotNull { (k, name) ->
            val files = inputs.filter { it.kind == k }
            if (files.isEmpty()) null else SourceInfo(
                id = if (k == "gp") CatalogMerger.SOURCE_GP else CatalogMerger.SOURCE_SATCAT,
                name = name,
                urls = files.map { it.url }.sorted(),
                retrievedAt = files.maxOf { it.retrievedAt }.toString(),
                attribution = "CelesTrak (celestrak.org); data originate from the US Space Force via Space-Track.org",
                terms = TERMS,
                groups = files.map { it.group }.sorted(),
                recordCount = if (k == "gp") gp.size else sat.size,
            )
        }
        val id = snapshotId ?: (DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmm'Z'").withZone(ZoneOffset.UTC).format(generatedAt) + "-" + kind.name.lowercase())
        val built = SnapshotBuilder.build(id, kind, generatedAt, sources, ATTRIBUTION, objects)
        // Validate exactly what will be published, the same way the app will.
        SnapshotValidator.checkManifest(built.first, appVersionCode = Int.MAX_VALUE)
        SnapshotValidator.checkPayload(built.first, built.second)
        log("built ${built.first.snapshotId}: ${built.first.counts} (${built.second.size} bytes gzip)")
        return built
    }

    private fun checkProblems(input: RawInput, good: Int, bad: Int, examples: List<String>) {
        if (good == 0 && bad > 0) throw BuildRefused("${input.kind}-${input.group}: no readable rows: $examples")
        if (good + bad > 0 && bad.toDouble() / (good + bad) > maxBadRowFraction) {
            throw BuildRefused("${input.kind}-${input.group}: $bad of ${good + bad} rows unreadable (limit ${maxBadRowFraction * 100}%): $examples")
        }
        if (bad > 0) log("warning ${input.kind}-${input.group}: skipped $bad unreadable rows, e.g. $examples")
    }
}

/**
 * Publishes into a static web root: the payload first (immutable, content-named), then the
 * manifest through a temporary file and an atomic rename, so a device never sees a manifest whose
 * payload is missing. The previous [keepPayloads] payloads stay, so a device that read the old
 * manifest a moment ago can still finish its download.
 */
class Publisher(private val webRoot: File, private val keepPayloads: Int = 3, private val log: (String) -> Unit = ::println) {

    fun publish(manifest: SnapshotManifest, payload: ByteArray, minRecordFractionOfPrevious: Double = 0.5) {
        webRoot.mkdirs()
        val manifestFile = File(webRoot, "manifest.json")
        val previous = if (manifestFile.isFile) runCatching { SnapshotCodec.decodeManifest(manifestFile.readBytes()) }.getOrNull() else null
        if (previous != null && previous.kind == manifest.kind &&
            manifest.payload.recordCount < previous.payload.recordCount * minRecordFractionOfPrevious) {
            throw BuildRefused("new snapshot has ${manifest.payload.recordCount} records, previous ${previous.payload.recordCount}: " +
                "refusing to publish a sudden drop (keep last good). Check the inputs.")
        }
        val payloadFile = File(webRoot, manifest.payload.path)
        if (!payloadFile.isFile) writeAtomically(payloadFile, payload)
        writeAtomically(manifestFile, SnapshotCodec.encodeManifest(manifest))
        val payloads = webRoot.listFiles { f -> f.name.matches(Regex("catalog-[0-9a-f]{16}\\.json\\.gz")) }.orEmpty()
            .sortedByDescending { it.lastModified() }
        payloads.drop(keepPayloads).filter { it.name != manifest.payload.path }.forEach { it.delete(); log("removed old ${it.name}") }
        log("published ${manifest.snapshotId} → ${webRoot.path}")
    }

    private fun writeAtomically(f: File, bytes: ByteArray) {
        val tmp = File(f.parentFile, ".${f.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) throw IOException("could not move $tmp to $f")
    }
}
