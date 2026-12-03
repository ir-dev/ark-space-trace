package ark.spacetrace.sky

import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.Eligibility
import ark.spacetrace.catalog.GpRecord
import ark.spacetrace.catalog.ObjectType
import ark.spacetrace.catalog.OpsStatus
import ark.spacetrace.catalog.SnapshotCodec
import ark.spacetrace.catalog.SnapshotManifest
import ark.spacetrace.catalog.SnapshotValidator
import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.orbit.GpElements
import ark.spacetrace.orbit.Sgp4Init
import ark.spacetrace.orbit.Sgp4Propagator
import java.io.File
import java.time.Instant

/** The bundled demo snapshot (real CelesTrak GP + SATCAT rows of 2026-12-02), read as the app reads it. */
internal object Demo {
    private val dir: File = File(
        System.getProperty("ark.demoDir") ?: error("system property ark.demoDir is not set (run through Gradle: ./gradlew :sky:test)"),
    )
    val manifest: SnapshotManifest = SnapshotCodec.decodeManifest(File(dir, "manifest.json").readBytes())

    /** All 980 catalogue objects, checksum-verified against the manifest. */
    val objects: List<CatalogObject> =
        SnapshotValidator.checkPayload(manifest, File(dir, manifest.payload.path).readBytes()).objects
    val byId: Map<Long, CatalogObject> = objects.associateBy { it.id }

    /** When the snapshot was built: all its elements are fresh around this time. */
    val generatedAt: Instant = Instant.parse(manifest.generatedAt)
    val engine: SkyEngine = SkyEngine(objects)

    const val ISS = 25544L
    const val CSS = 48274L
    const val HST = 20580L

    /** The two stations, Hubble and the first nine other objects of CelesTrak's "visual" group. */
    val brightIds: List<Long> = listOf(ISS, CSS, HST) +
        objects.filter { "visual" in it.groups && engine.has(it.id) }.map { it.id }.filter { it != ISS && it != CSS && it != HST }.take(9)

    fun record(id: Long): GpRecord = byId.getValue(id).elements ?: error("object $id has no elements")

    fun propagator(id: Long): Sgp4Propagator = propagator(GpConvert.toElements(record(id)) ?: error("bad epoch for $id"))

    fun propagator(e: GpElements): Sgp4Propagator = when (val init = Sgp4Propagator.create(e)) {
        is Sgp4Init.Ok -> init.propagator
        is Sgp4Init.Rejected -> throw AssertionError("elements rejected: ${init.reason} ${init.detail}")
    }
}

internal object Cities {
    val LONDON = Geodetic(51.5074, -0.1278, 0.0)
    val CHENNAI = Geodetic(13.0827, 80.2707, 0.0)
    val SYDNEY = Geodetic(-33.8688, 151.2093, 0.0)
    val NEW_YORK = Geodetic(40.7128, -74.0060, 0.0)
    val REYKJAVIK = Geodetic(64.1466, -21.9426, 0.0)
    val QUITO = Geodetic(-0.1807, -78.4678, 2.85)
    val all = listOf(LONDON, CHENNAI, SYDNEY, NEW_YORK, REYKJAVIK, QUITO)
}

/** A minimal catalogue object around an element set, for robustness tests. */
internal fun catalogObject(
    id: Long,
    elements: GpRecord?,
    eligibility: Eligibility = Eligibility.ELIGIBLE,
): CatalogObject = CatalogObject(
    id = id,
    name = "TEST $id",
    type = ObjectType.PAYLOAD,
    opsStatus = OpsStatus.UNKNOWN,
    elements = elements,
    eligibility = eligibility,
)

internal fun secondsBetween(a: Instant, b: Instant): Double =
    (b.epochSecond - a.epochSecond).toDouble() + (b.nano - a.nano) * 1.0e-9

internal fun Instant.plusSecondsD(seconds: Double): Instant = plusNanos(Math.round(seconds * 1.0e9))
