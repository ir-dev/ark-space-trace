package ark.spacetrace.catalog

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The static snapshot contract (docs/data.md, "Snapshot endpoint"):
 *
 *   <base>/manifest.json            small, fetched first, describes the current snapshot
 *   <base>/<payload.path>           gzip JSON [CatalogPayload], immutable, content-named
 *
 * The device never sends its observing city or anything else: it GETs two static files.
 * A SHA-256 in the manifest detects corruption and partial downloads. It is not authentication:
 * that comes from HTTPS to a trusted origin.
 */
object SnapshotFormat {
    const val FORMAT = "ark-space-trace-snapshot"
    /** Payload schema this code writes. */
    const val SCHEMA_VERSION = 1
    /** Payload schemas this code can read. */
    val READABLE_SCHEMAS = 1..1
    const val MAX_MANIFEST_BYTES = 64 * 1024
    const val MAX_PAYLOAD_COMPRESSED_BYTES = 25L * 1024 * 1024
    const val MAX_PAYLOAD_UNCOMPRESSED_BYTES = 150L * 1024 * 1024
    const val MAX_RECORDS = 200_000

    val json = Json {
        ignoreUnknownKeys = true      // newer minor additions do not break older apps
        explicitNulls = false
        encodeDefaults = false
        prettyPrint = false
    }
    val prettyJson = Json(json) { prettyPrint = true; encodeDefaults = true }
}

@Serializable
enum class SnapshotKind {
    /** Built by the scheduled ingestion job from the live sources. */
    @SerialName("production") PRODUCTION,
    /** Bundled in the app: a fixed-epoch sample, always labelled "Demo data" and shown as replay. */
    @SerialName("demo") DEMO,
    /** Test fixture, never served to devices. */
    @SerialName("fixture") FIXTURE,
}

@Serializable
data class SourceInfo(
    val id: String,
    val name: String,
    val urls: List<String>,
    val retrievedAt: String,
    val attribution: String,
    val terms: String,
    val groups: List<String> = emptyList(),
    val recordCount: Int,
)

@Serializable
data class PayloadFile(
    val path: String,
    val sha256: String,
    val compressedBytes: Long,
    val uncompressedBytes: Long,
    val recordCount: Int,
    /**
     * SHA-256 of the uncompressed JSON. Lets a reader that receives the payload already unpacked
     * verify it: the Android build tools unpack `.gz` assets when they package the bundled demo
     * snapshot. Optional in schema 1 (older manifests lack it).
     */
    val contentSha256: String? = null,
)

@Serializable
data class SnapshotCounts(
    val total: Int,
    val eligible: Int,
    val payloads: Int,
    val rocketBodies: Int,
    val debris: Int,
    val unknownType: Int,
)

@Serializable
data class SnapshotManifest(
    val format: String = SnapshotFormat.FORMAT,
    val schemaVersion: Int = SnapshotFormat.SCHEMA_VERSION,
    val snapshotId: String,
    val kind: SnapshotKind,
    /** UTC instant the job finished building the snapshot. */
    val generatedAt: String,
    /** Oldest app build (versionCode) that may install this snapshot. */
    val minAppVersionCode: Int = 1,
    val sources: List<SourceInfo>,
    /** Short credit line the app shows wherever data appear. */
    val attribution: String,
    val payload: PayloadFile,
    val counts: SnapshotCounts,
    val oldestElementEpoch: String? = null,
    val newestElementEpoch: String? = null,
)

@Serializable
data class CatalogPayload(
    val schemaVersion: Int = SnapshotFormat.SCHEMA_VERSION,
    val snapshotId: String,
    val objects: List<CatalogObject>,
)

/** Why a snapshot was refused. Shown to parents in plain words; never reported as success. */
sealed class SnapshotProblem(val message: String) {
    class Malformed(detail: String) : SnapshotProblem("The data file could not be read: $detail")
    class WrongFormat(found: String) : SnapshotProblem("Not an Ark Space Trace snapshot (format '$found').")
    class UnsupportedSchema(found: Int) : SnapshotProblem("Snapshot schema $found is not supported by this app version.")
    class AppTooOld(required: Int) : SnapshotProblem("This snapshot needs a newer app (version code $required).")
    class TooLarge(what: String, bytes: Long, limit: Long) : SnapshotProblem("$what is $bytes bytes, above the limit of $limit.")
    class ChecksumMismatch(expected: String, actual: String) : SnapshotProblem("Checksum mismatch (expected $expected, got $actual): the download is damaged or incomplete.")
    class Inconsistent(detail: String) : SnapshotProblem("The snapshot is inconsistent: $detail")
}

class SnapshotException(val problem: SnapshotProblem) : Exception(problem.message)

object SnapshotCodec {

    fun encodeManifest(m: SnapshotManifest): ByteArray = SnapshotFormat.prettyJson.encodeToString(SnapshotManifest.serializer(), m).toByteArray()

    fun decodeManifest(bytes: ByteArray): SnapshotManifest {
        if (bytes.size > SnapshotFormat.MAX_MANIFEST_BYTES) {
            throw SnapshotException(SnapshotProblem.TooLarge("The manifest", bytes.size.toLong(), SnapshotFormat.MAX_MANIFEST_BYTES.toLong()))
        }
        return try {
            SnapshotFormat.json.decodeFromString(SnapshotManifest.serializer(), bytes.decodeToString())
        } catch (e: Exception) {
            throw SnapshotException(SnapshotProblem.Malformed("manifest: ${e.message?.take(200)}"))
        }
    }

    /** gzip(JSON). Deterministic for the same payload (no timestamp in the gzip header). */
    fun encodePayload(p: CatalogPayload): ByteArray {
        val raw = SnapshotFormat.json.encodeToString(CatalogPayload.serializer(), p).toByteArray()
        val out = ByteArrayOutputStream(raw.size / 4)
        GZIPOutputStream(out).use { it.write(raw) }
        return out.toByteArray()
    }

    fun payloadJson(p: CatalogPayload): ByteArray =
        SnapshotFormat.json.encodeToString(CatalogPayload.serializer(), p).toByteArray()

    fun uncompressedSize(p: CatalogPayload): Long = payloadJson(p).size.toLong()

    /** Unpacks gzip with a size limit, so a small "zip bomb" cannot fill the device's memory. */
    fun gunzip(compressed: ByteArray, maxUncompressed: Long = SnapshotFormat.MAX_PAYLOAD_UNCOMPRESSED_BYTES): ByteArray = try {
        LimitedInputStream(GZIPInputStream(ByteArrayInputStream(compressed)), maxUncompressed).use { it.readBytes() }
    } catch (e: LimitExceeded) {
        throw SnapshotException(SnapshotProblem.TooLarge("The uncompressed catalogue", e.read, maxUncompressed))
    } catch (e: IOException) {
        throw SnapshotException(SnapshotProblem.Malformed("payload is not valid gzip: ${e.message?.take(200)}"))
    }

    fun decodePayloadJson(json: ByteArray): CatalogPayload = try {
        SnapshotFormat.json.decodeFromString(CatalogPayload.serializer(), json.decodeToString())
    } catch (e: Exception) {
        throw SnapshotException(SnapshotProblem.Malformed("payload: ${e.message?.take(200)}"))
    }

    fun decodePayload(compressed: ByteArray, maxUncompressed: Long = SnapshotFormat.MAX_PAYLOAD_UNCOMPRESSED_BYTES): CatalogPayload =
        decodePayloadJson(gunzip(compressed, maxUncompressed))

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class LimitExceeded(val read: Long) : IOException("limit exceeded")

    private class LimitedInputStream(input: InputStream, private val limit: Long) : FilterInputStream(input) {
        private var count = 0L
        override fun read(): Int {
            val b = super.read()
            if (b >= 0 && ++count > limit) throw LimitExceeded(count)
            return b
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) { count += n; if (count > limit) throw LimitExceeded(count) }
            return n
        }
    }
}

/**
 * Checks a manifest + payload pair before anything is installed or published. Used by the
 * ingestion job before upload and by the app before it replaces its last good snapshot.
 */
object SnapshotValidator {

    private val SAFE_ID = Regex("^[A-Za-z0-9._-]{1,80}$")
    private val SAFE_PATH = Regex("^[A-Za-z0-9._-]{1,120}\\.json\\.gz$")

    /** Validates the manifest alone (before downloading the payload). */
    fun checkManifest(m: SnapshotManifest, appVersionCode: Int) {
        if (m.format != SnapshotFormat.FORMAT) throw SnapshotException(SnapshotProblem.WrongFormat(m.format))
        if (m.schemaVersion !in SnapshotFormat.READABLE_SCHEMAS) throw SnapshotException(SnapshotProblem.UnsupportedSchema(m.schemaVersion))
        if (m.minAppVersionCode > appVersionCode) throw SnapshotException(SnapshotProblem.AppTooOld(m.minAppVersionCode))
        if (!SAFE_ID.matches(m.snapshotId)) throw inconsistent("snapshot id '${m.snapshotId}' has unexpected characters")
        if (!SAFE_PATH.matches(m.payload.path)) throw inconsistent("payload path '${m.payload.path}' is not a plain file name")
        if (!Regex("^[0-9a-f]{64}$").matches(m.payload.sha256)) throw inconsistent("payload sha256 is not 64 hex digits")
        m.payload.contentSha256?.let { if (!Regex("^[0-9a-f]{64}$").matches(it)) throw inconsistent("payload contentSha256 is not 64 hex digits") }
        if (m.payload.compressedBytes !in 1..SnapshotFormat.MAX_PAYLOAD_COMPRESSED_BYTES) {
            throw SnapshotException(SnapshotProblem.TooLarge("The catalogue download", m.payload.compressedBytes, SnapshotFormat.MAX_PAYLOAD_COMPRESSED_BYTES))
        }
        if (m.payload.uncompressedBytes > SnapshotFormat.MAX_PAYLOAD_UNCOMPRESSED_BYTES) {
            throw SnapshotException(SnapshotProblem.TooLarge("The uncompressed catalogue", m.payload.uncompressedBytes, SnapshotFormat.MAX_PAYLOAD_UNCOMPRESSED_BYTES))
        }
        if (m.payload.recordCount !in 0..SnapshotFormat.MAX_RECORDS) throw inconsistent("record count ${m.payload.recordCount} out of range")
        if (m.sources.isEmpty()) throw inconsistent("no sources listed")
        if (m.attribution.isBlank()) throw inconsistent("no attribution")
        runCatching { Instant.parse(m.generatedAt) }.getOrElse { throw inconsistent("generatedAt '${m.generatedAt}' is not an ISO instant") }
    }

    /** Validates payload bytes against a manifest and returns the decoded payload. */
    fun checkPayload(m: SnapshotManifest, compressed: ByteArray): CatalogPayload {
        if (compressed.size.toLong() != m.payload.compressedBytes) {
            throw inconsistent("download has ${compressed.size} bytes, manifest says ${m.payload.compressedBytes} (incomplete download?)")
        }
        val actual = SnapshotCodec.sha256Hex(compressed)
        if (actual != m.payload.sha256) throw SnapshotException(SnapshotProblem.ChecksumMismatch(m.payload.sha256, actual))
        return checkPayloadJson(m, SnapshotCodec.gunzip(compressed))
    }

    /**
     * Validates an already-unpacked payload (the bundled demo snapshot, which the Android build
     * tools store unpacked). Needs [PayloadFile.contentSha256]; a manifest without it is refused.
     */
    fun checkPayloadJson(m: SnapshotManifest, json: ByteArray): CatalogPayload {
        if (json.size.toLong() != m.payload.uncompressedBytes) {
            throw inconsistent("payload has ${json.size} bytes unpacked, manifest says ${m.payload.uncompressedBytes}")
        }
        val expected = m.payload.contentSha256
        val actual = SnapshotCodec.sha256Hex(json)
        if (expected != null && actual != expected) throw SnapshotException(SnapshotProblem.ChecksumMismatch(expected, actual))
        val payload = SnapshotCodec.decodePayloadJson(json)
        checkPayloadContent(m, payload)
        return payload
    }

    /** Same as [checkPayloadJson] but insists on the content checksum (no compressed checksum to fall back on). */
    fun checkUnpackedPayload(m: SnapshotManifest, json: ByteArray): CatalogPayload {
        if (m.payload.contentSha256 == null) throw inconsistent("manifest has no contentSha256, so an unpacked payload cannot be verified")
        return checkPayloadJson(m, json)
    }

    fun checkPayloadContent(m: SnapshotManifest, p: CatalogPayload) {
        if (p.schemaVersion !in SnapshotFormat.READABLE_SCHEMAS) throw SnapshotException(SnapshotProblem.UnsupportedSchema(p.schemaVersion))
        if (p.snapshotId != m.snapshotId) throw inconsistent("payload belongs to snapshot ${p.snapshotId}, manifest to ${m.snapshotId}")
        if (p.objects.size != m.payload.recordCount) throw inconsistent("payload has ${p.objects.size} records, manifest says ${m.payload.recordCount}")
        val seen = HashSet<Long>(p.objects.size * 2)
        for (o in p.objects) {
            if (o.id <= 0 || o.id > CelestrakCsv.MAX_CATALOG_ID) throw inconsistent("catalogue number ${o.id} out of range")
            if (!seen.add(o.id)) throw inconsistent("catalogue number ${o.id} appears twice")
            if (o.name.isBlank()) throw inconsistent("object ${o.id} has no name")
            if (o.eligibility == Eligibility.ELIGIBLE && o.elements == null) throw inconsistent("object ${o.id} is marked eligible without elements")
            val e = o.elements
            if (e != null) {
                if (e.catalogId != o.id) throw inconsistent("object ${o.id} carries elements of ${e.catalogId}")
                val numbers = doubleArrayOf(e.meanMotion, e.eccentricity, e.inclination, e.raOfAscNode, e.argOfPericenter, e.meanAnomaly, e.bstar, e.meanMotionDot, e.meanMotionDdot)
                if (numbers.any { !it.isFinite() }) throw inconsistent("object ${o.id} has non-finite elements")
            }
            val known = m.sources.map { it.id }.toSet() + Provenance.DERIVED
            val cited = listOfNotNull(o.provenance.record, o.provenance.elements) + o.provenance.overrides.values
            cited.firstOrNull { it !in known }?.let { throw inconsistent("object ${o.id} cites an unknown source '$it'") }
            if (o.provenance.sourceOf("name") == null) throw inconsistent("object ${o.id} does not say where its name came from")
            if (o.elements != null && o.provenance.elements == null) throw inconsistent("object ${o.id} has elements without a source")
        }
        val c = m.counts
        if (c.total != p.objects.size || c.eligible != p.objects.count { it.eligibility == Eligibility.ELIGIBLE }) {
            throw inconsistent("counts in the manifest do not match the payload")
        }
    }

    private fun inconsistent(detail: String) = SnapshotException(SnapshotProblem.Inconsistent(detail))
}

object SnapshotBuilder {
    /** Builds a manifest + payload pair. [payloadName] defaults to a content-addressed file name. */
    fun build(
        snapshotId: String,
        kind: SnapshotKind,
        generatedAt: Instant,
        sources: List<SourceInfo>,
        attribution: String,
        objects: List<CatalogObject>,
        minAppVersionCode: Int = 1,
    ): Pair<SnapshotManifest, ByteArray> {
        val payload = CatalogPayload(snapshotId = snapshotId, objects = objects)
        val json = SnapshotCodec.payloadJson(payload)
        val bytes = SnapshotCodec.encodePayload(payload)
        val sha = SnapshotCodec.sha256Hex(bytes)
        val epochs = objects.mapNotNull { it.elements?.epoch }.sorted()
        val manifest = SnapshotManifest(
            snapshotId = snapshotId,
            kind = kind,
            generatedAt = generatedAt.toString(),
            minAppVersionCode = minAppVersionCode,
            sources = sources,
            attribution = attribution,
            payload = PayloadFile(
                path = "catalog-${sha.take(16)}.json.gz",
                sha256 = sha,
                compressedBytes = bytes.size.toLong(),
                uncompressedBytes = json.size.toLong(),
                recordCount = objects.size,
                contentSha256 = SnapshotCodec.sha256Hex(json),
            ),
            counts = SnapshotCounts(
                total = objects.size,
                eligible = objects.count { it.eligibility == Eligibility.ELIGIBLE },
                payloads = objects.count { it.type == ObjectType.PAYLOAD },
                rocketBodies = objects.count { it.type == ObjectType.ROCKET_BODY },
                debris = objects.count { it.type == ObjectType.DEBRIS },
                unknownType = objects.count { it.type == ObjectType.UNKNOWN || it.type == ObjectType.NOT_PROVIDED },
            ),
            oldestElementEpoch = epochs.firstOrNull(),
            newestElementEpoch = epochs.lastOrNull(),
        )
        return manifest to bytes
    }
}
