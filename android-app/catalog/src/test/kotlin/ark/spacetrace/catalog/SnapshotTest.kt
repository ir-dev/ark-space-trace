package ark.spacetrace.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.Instant
import java.time.LocalDate

class SnapshotTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun resource(name: String) = javaClass.getResource("/celestrak/$name")!!.readText()

    private val sources = listOf(
        SourceInfo("celestrak-gp", "CelesTrak GP", listOf("https://celestrak.org/NORAD/elements/gp.php?GROUP=stations&FORMAT=csv"),
            "2026-12-02T16:40:00Z", "CelesTrak", "test", listOf("stations"), 18),
        SourceInfo("celestrak-satcat", "CelesTrak SATCAT", listOf("https://celestrak.org/satcat/records.php?GROUP=stations&FORMAT=csv"),
            "2026-12-02T16:40:00Z", "CelesTrak", "test", listOf("stations"), 18),
    )

    private fun merged(): List<CatalogObject> {
        val gp = CelestrakCsv.parseGp(resource("gp-stations.csv"), "gp").records.associate { it.catalogId to (it to setOf("stations")) } +
            CelestrakCsv.parseGp(resource("gp-iridium-33-debris.csv"), "gp").records.associate { it.catalogId to (it to setOf("iridium-33-debris")) }
        val sat = CelestrakCsv.parseSatcat(resource("satcat-stations.csv"), "s").records.associate { it.catalogId to (it to setOf("stations")) } +
            CelestrakCsv.parseSatcat(resource("satcat-iridium-33-debris.csv"), "s").records.associate { it.catalogId to (it to setOf("iridium-33-debris")) }
        return CatalogMerger().merge(gp, sat, LocalDate.of(2026, 12, 2))
    }

    private fun build(objects: List<CatalogObject> = merged(), id: String = "2026-12-02T1640Z-test", kind: SnapshotKind = SnapshotKind.PRODUCTION) =
        SnapshotBuilder.build(id, kind, Instant.parse("2026-12-02T16:45:00Z"), sources, "Orbital data: CelesTrak", objects)

    @Test
    fun `merge keeps type and status independent and never infers them`() {
        val objs = merged().associateBy { it.id }
        val iss = objs.getValue(25544)
        assertEquals(ObjectType.PAYLOAD, iss.type)
        assertEquals(OpsStatus.OPERATIONAL, iss.opsStatus)
        assertEquals(Eligibility.ELIGIBLE, iss.eligibility)
        assertEquals("celestrak-satcat", iss.provenance.sourceOf("type"))
        assertEquals("celestrak-gp", iss.provenance.sourceOf("elements"))
        // Docked module: same orbit as the ISS, still its own catalogue object.
        assertEquals(25544L, objs.getValue(36086).dockedTo)
        // Debris fragments: decayed ones are searchable but never propagated.
        val decayed = objs.values.filter { it.type == ObjectType.DEBRIS && it.decayDate != null }
        assertTrue(decayed.isNotEmpty())
        assertTrue(decayed.all { it.eligibility == Eligibility.DECAYED && it.elements == null })
        val tracked = objs.values.filter { it.type == ObjectType.DEBRIS && it.eligibility == Eligibility.ELIGIBLE }
        assertTrue(tracked.size > 50)
    }

    @Test
    fun `objects with elements but no catalogue record keep type and status NOT_PROVIDED`() {
        val gp = GpRecord(99999L, "MYSTERY", "2026-001A", "2026-12-01T00:00:00", 15.0, 0.001, 51.0, 1.0, 2.0, 3.0, 0.0001, 0.0, 0.0)
        val o = CatalogMerger().mergeOne(99999L, gp, null, setOf("active"), LocalDate.of(2026, 12, 2))
        assertEquals(ObjectType.NOT_PROVIDED, o.type)
        assertEquals(OpsStatus.NOT_PROVIDED, o.opsStatus)
        assertEquals(Eligibility.ELIGIBLE, o.eligibility)
    }

    @Test
    fun `a nonoperational payload stays a payload`() {
        val sat = SatcatRecord(11111L, "OLD SAT", "1990-001A", "PAY", "-")
        val o = CatalogMerger().mergeOne(11111L, null, sat, emptySet(), LocalDate.of(2026, 12, 2))
        assertEquals(ObjectType.PAYLOAD, o.type)
        assertEquals(OpsStatus.NONOPERATIONAL, o.opsStatus)
        assertFalse(o.opsStatus.isActive)
        assertEquals(Eligibility.NO_ELEMENTS, o.eligibility)
    }

    @Test
    fun `name disagreement is recorded as a conflict, not overwritten`() {
        val gp = GpRecord(22222L, "GP NAME", "2000-001A", "2026-12-01T00:00:00", 15.0, 0.001, 51.0, 1.0, 2.0, 3.0, 0.0001, 0.0, 0.0)
        val sat = SatcatRecord(22222L, "SATCAT NAME", "2000-001B", "PAY", "+")
        val o = CatalogMerger().mergeOne(22222L, gp, sat, emptySet(), LocalDate.of(2026, 12, 2))
        assertEquals("SATCAT NAME", o.name)
        assertEquals(listOf("GP NAME"), o.altNames)
        assertEquals(setOf("name", "intlDes"), o.conflicts.map { it.field }.toSet())
    }

    @Test
    fun `unsupported mean element theory and failing elements are not eligible`() {
        val gp = GpRecord(33333L, "X", null, "2026-12-01T00:00:00", 15.0, 0.001, 51.0, 1.0, 2.0, 3.0, 0.0001, 0.0, 0.0, meanElementTheory = "SGP4-XP")
        val d = LocalDate.of(2026, 12, 2)
        assertEquals(Eligibility.UNSUPPORTED_THEORY, CatalogMerger().mergeOne(33333L, gp, null, emptySet(), d).eligibility)
        val bad = gp.copy(meanElementTheory = "SGP4")
        assertEquals(Eligibility.INVALID_ELEMENTS, CatalogMerger(elementCheck = { "decayed" }).mergeOne(33333L, bad, null, emptySet(), d).eligibility)
    }

    @Test
    fun `snapshot round trip keeps attribution, provenance and every record`() {
        val (manifest, bytes) = build()
        SnapshotValidator.checkManifest(manifest, appVersionCode = 1)
        val payload = SnapshotValidator.checkPayload(SnapshotCodec.decodeManifest(SnapshotCodec.encodeManifest(manifest)), bytes)
        assertEquals(manifest.payload.recordCount, payload.objects.size)
        assertEquals(sources, manifest.sources)
        assertEquals("Orbital data: CelesTrak", manifest.attribution)
        assertEquals("celestrak-gp", payload.objects.first { it.id == 25544L }.provenance.sourceOf("elements"))
        assertEquals(merged(), payload.objects)
        assertTrue(manifest.payload.path.matches(Regex("catalog-[0-9a-f]{16}\\.json\\.gz")))
    }

    @Test
    fun `damaged, partial, oversized and malformed inputs are refused`() {
        val (manifest, bytes) = build()
        expectProblem<SnapshotProblem.ChecksumMismatch> { SnapshotValidator.checkPayload(manifest, bytes.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }) }
        expectProblem<SnapshotProblem.Inconsistent> { SnapshotValidator.checkPayload(manifest, bytes.copyOf(bytes.size - 100)) }
        expectProblem<SnapshotProblem.TooLarge> { SnapshotCodec.decodeManifest(ByteArray(SnapshotFormat.MAX_MANIFEST_BYTES + 1)) }
        expectProblem<SnapshotProblem.Malformed> { SnapshotCodec.decodeManifest("{not json".toByteArray()) }
        expectProblem<SnapshotProblem.Malformed> { SnapshotCodec.decodePayload("plain text".toByteArray()) }
        expectProblem<SnapshotProblem.TooLarge> { SnapshotCodec.decodePayload(bytes, maxUncompressed = 1000) }
        expectProblem<SnapshotProblem.UnsupportedSchema> { SnapshotValidator.checkManifest(manifest.copy(schemaVersion = 99), 1) }
        expectProblem<SnapshotProblem.AppTooOld> { SnapshotValidator.checkManifest(manifest.copy(minAppVersionCode = 50), 1) }
        expectProblem<SnapshotProblem.WrongFormat> { SnapshotValidator.checkManifest(manifest.copy(format = "other"), 1) }
        expectProblem<SnapshotProblem.Inconsistent> { SnapshotValidator.checkManifest(manifest.copy(payload = manifest.payload.copy(path = "../etc/passwd.json.gz")), 1) }
        expectProblem<SnapshotProblem.Inconsistent> { SnapshotValidator.checkManifest(manifest.copy(attribution = " "), 1) }
    }

    @Test
    fun `an unpacked payload is verified by its content checksum`() {
        // The Android build tools unpack `.gz` assets, so the bundled demo arrives as plain JSON.
        val (manifest, bytes) = build()
        val json = SnapshotCodec.gunzip(bytes)
        assertEquals(manifest.payload.contentSha256, SnapshotCodec.sha256Hex(json))
        assertEquals(merged(), SnapshotValidator.checkUnpackedPayload(manifest, json).objects)
        val text = json.decodeToString()
        assertTrue("ZARYA" in text)
        val damaged = text.replaceFirst("ZARYA", "ZARYB").toByteArray()   // same length, one letter changed
        expectProblem<SnapshotProblem.ChecksumMismatch> { SnapshotValidator.checkUnpackedPayload(manifest, damaged) }
        expectProblem<SnapshotProblem.Inconsistent> { SnapshotValidator.checkUnpackedPayload(manifest, json.copyOf(json.size - 1)) }
        // Without a content checksum there is nothing to verify an unpacked file against.
        expectProblem<SnapshotProblem.Inconsistent> { SnapshotValidator.checkUnpackedPayload(manifest.copy(payload = manifest.payload.copy(contentSha256 = null)), json) }
        expectProblem<SnapshotProblem.Inconsistent> { SnapshotValidator.checkManifest(manifest.copy(payload = manifest.payload.copy(contentSha256 = "xyz")), 1) }
    }

    @Test
    fun `duplicate ids and count mismatches are refused`() {
        val objs = merged()
        val (m1, b1) = build(objs + objs.first())
        expectProblem<SnapshotProblem.Inconsistent> { SnapshotValidator.checkPayload(m1, b1) }
        val (m2, b2) = build()
        expectProblem<SnapshotProblem.Inconsistent> {
            SnapshotValidator.checkPayload(m2.copy(counts = m2.counts.copy(eligible = 0)), b2)
        }
    }

    @Test
    fun `store installs atomically and falls back to the last good snapshot`() {
        val store = SnapshotStore(tmp.newFolder("cache"))
        val (m1, b1) = build(id = "snap-1")
        store.install(m1, b1, 1)
        assertEquals("snap-1", store.currentId())
        val (m2, b2) = build(merged().take(20), id = "snap-2")
        store.install(m2, b2, 1)
        assertEquals("snap-2", store.currentId())
        assertEquals(20, store.loadBest(1).first!!.payload.objects.size)

        // A bad download changes nothing.
        try { store.install(m2.copy(snapshotId = "snap-3"), b2.copyOf(b2.size - 1), 1); fail() } catch (_: SnapshotException) {}
        assertEquals("snap-2", store.currentId())

        // Damage the current snapshot on disk: loading falls back to the previous good one.
        val dir = tmp.root.resolve("cache/snapshots/snap-2")
        dir.resolve(m2.payload.path).writeBytes(byteArrayOf(1, 2, 3))
        val (loaded, problems) = store.loadBest(1)
        assertEquals("snap-1", loaded!!.manifest.snapshotId)
        assertEquals(1, problems.size)

        store.clear()
        assertNull(store.currentId())
        assertNull(store.loadBest(1).first)
    }

    @Test
    fun `updater reports exactly what happened`() {
        val store = SnapshotStore(tmp.newFolder("cache2"))
        val (m, b) = build(id = "snap-a")
        val files = mutableMapOf("https://x.test/manifest.json" to SnapshotCodec.encodeManifest(m), "https://x.test/${m.payload.path}" to b)
        val fetch: (String, Long) -> ByteArray = { url, _ -> files[url] ?: throw IOException("HTTP 404 for $url") }

        assertEquals(SnapshotUpdater.Outcome.NotConfigured, SnapshotUpdater(store, "", 1, fetch).refresh())
        assertEquals(SnapshotUpdater.Outcome.Installed("snap-a", m.payload.recordCount), SnapshotUpdater(store, "https://x.test/", 1, fetch).refresh())
        assertEquals(SnapshotUpdater.Outcome.AlreadyCurrent("snap-a"), SnapshotUpdater(store, "https://x.test", 1, fetch).refresh())

        // Offline: a failure, and the installed snapshot stays.
        val offline = SnapshotUpdater(store, "https://x.test", 1) { _, _ -> throw IOException("Unable to resolve host") }.refresh()
        assertTrue(offline is SnapshotUpdater.Outcome.Failed)
        assertEquals("snap-a", (offline as SnapshotUpdater.Outcome.Failed).keptSnapshotId)

        // New manifest whose payload is truncated in transit: refused, old one kept.
        val (m2, b2) = build(merged().take(5), id = "snap-b")
        files["https://x.test/manifest.json"] = SnapshotCodec.encodeManifest(m2)
        files["https://x.test/${m2.payload.path}"] = b2.copyOf(b2.size - 10)
        assertTrue(SnapshotUpdater(store, "https://x.test", 1, fetch).refresh() is SnapshotUpdater.Outcome.Failed)
        assertEquals("snap-a", store.currentId())

        // A demo snapshot offered by a server is not installed as live data.
        val (m3, b3) = build(merged().take(5), id = "snap-demo", kind = SnapshotKind.DEMO)
        files["https://x.test/manifest.json"] = SnapshotCodec.encodeManifest(m3)
        files["https://x.test/${m3.payload.path}"] = b3
        assertTrue(SnapshotUpdater(store, "https://x.test", 1, fetch).refresh() is SnapshotUpdater.Outcome.Failed)
    }

    @Test
    fun `search finds by number, name, word, designator and ignores accents`() {
        val s = CatalogSearch(merged() + CatalogObject(id = 270000123L, name = "Évora Test (synthetic)", type = ObjectType.PAYLOAD, opsStatus = OpsStatus.OPERATIONAL, eligibility = Eligibility.NO_ELEMENTS))
        assertEquals(25544L, s.search("25544").first().id)
        assertEquals(25544L, s.search("iss").first().id)
        assertEquals(25544L, s.search("zarya").first().id)
        assertEquals(25544L, s.search("1998-067a").first().id)
        assertEquals(270000123L, s.search("evora").single().id)
        assertEquals(270000123L, s.search("270000123").first().id)
        assertTrue(s.search("   ").isEmpty())
        assertNotNull(s.byId(25544L))
    }

    private inline fun <reified P : SnapshotProblem> expectProblem(block: () -> Unit) {
        try {
            block()
            fail("expected ${P::class.simpleName}")
        } catch (e: SnapshotException) {
            assertTrue("expected ${P::class.simpleName}, got ${e.problem::class.simpleName}: ${e.problem.message}", e.problem is P)
        }
    }
}
