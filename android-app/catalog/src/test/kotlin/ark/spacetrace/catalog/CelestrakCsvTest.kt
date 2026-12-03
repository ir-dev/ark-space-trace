package ark.spacetrace.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CelestrakCsvTest {

    private fun resource(name: String) = javaClass.getResource("/celestrak/$name")!!.readText()

    private val header = "OBJECT_NAME,OBJECT_ID,EPOCH,MEAN_MOTION,ECCENTRICITY,INCLINATION,RA_OF_ASC_NODE," +
        "ARG_OF_PERICENTER,MEAN_ANOMALY,EPHEMERIS_TYPE,CLASSIFICATION_TYPE,NORAD_CAT_ID,ELEMENT_SET_NO,REV_AT_EPOCH,BSTAR," +
        "MEAN_MOTION_DOT,MEAN_MOTION_DDOT"

    @Test
    fun `real CelesTrak stations file parses completely with exact values`() {
        val r = CelestrakCsv.parseGp(resource("gp-stations.csv"), "fixture")
        assertTrue(r.problems.toString(), r.problems.isEmpty())
        assertEquals(18, r.records.size)
        val iss = r.records.first { it.catalogId == 25544L }
        assertEquals("ISS (ZARYA)", iss.objectName)
        assertEquals("1998-067A", iss.objectId)
        // Microseconds are kept as text; nothing is rounded on the way in.
        assertEquals("2026-12-02T00:55:31.426752", iss.epoch)
        assertEquals(15.49681516, iss.meanMotion, 0.0)
        assertEquals(0.00073802, iss.eccentricity, 0.0)        // written ".00073802" in the file
        assertEquals(0.10957872e-3, iss.bstar, 0.0)            // written ".10957872E-3"
        assertEquals(0.5736e-4, iss.meanMotionDot, 0.0)
        assertEquals(0, iss.ephemerisType)
        assertEquals("SGP4", iss.meanElementTheory)
    }

    @Test
    fun `nine digit catalogue numbers survive and ten digits are refused`() {
        val nine = "TEST OBJECT (SYNTHETIC),2026-999A,2026-12-01T00:00:00.000000,15.5,.0001,51.6,10,20,30,0,U,270000123,999,1,.0001,.00001,0"
        val ten = "TOO LONG (SYNTHETIC),2026-999B,2026-12-01T00:00:00.000000,15.5,.0001,51.6,10,20,30,0,U,2700001234,999,1,.0001,.00001,0"
        val r = CelestrakCsv.parseGp("$header\n$nine\n$ten\n", "t")
        assertEquals(listOf(270_000_123L), r.records.map { it.catalogId })
        assertEquals(1, r.problems.size)
        assertTrue(r.problems[0].message.contains("NORAD_CAT_ID"))
    }

    @Test
    fun `malformed rows become problems and are never half filled`() {
        val rows = listOf(
            "NO EPOCH,2026-001A,,15.5,.0001,51.6,10,20,30,0,U,70001,999,1,.0001,.00001,0",
            "BAD EPOCH,2026-001B,02/12/2026,15.5,.0001,51.6,10,20,30,0,U,70002,999,1,.0001,.00001,0",
            "BAD NUMBER,2026-001C,2026-12-01T00:00:00,abc,.0001,51.6,10,20,30,0,U,70003,999,1,.0001,.00001,0",
            "INFINITE,2026-001D,2026-12-01T00:00:00,Infinity,.0001,51.6,10,20,30,0,U,70004,999,1,.0001,.00001,0",
            "MISSING ID,2026-001E,2026-12-01T00:00:00,15.5,.0001,51.6,10,20,30,0,U,,999,1,.0001,.00001,0",
            "GOOD,2026-001F,2026-12-01T00:00:00.5,15.5,.0001,51.6,10,20,30,0,U,70006,999,1,.0001,.00001,0",
        )
        val r = CelestrakCsv.parseGp(header + "\n" + rows.joinToString("\n"), "t")
        assertEquals(listOf(70006L), r.records.map { it.catalogId })
        assertEquals(5, r.problems.size)
        assertEquals(listOf(2, 3, 4, 5, 6), r.problems.map { it.line })
    }

    @Test
    fun `a file without required columns is refused as a whole`() {
        val r = CelestrakCsv.parseGp("OBJECT_NAME,NORAD_CAT_ID\nISS,25544\n", "t")
        assertTrue(r.records.isEmpty())
        assertTrue(r.problems.single().message.startsWith("missing columns"))
    }

    @Test
    fun `columns are found by name so a reordered file still parses`() {
        val cols = header.split(",")
        val values = "ISS (ZARYA),1998-067A,2026-12-02T00:55:31.426752,15.49681516,.00073802,51.6312,189.4115,86.5380,273.6453,0,U,25544,999,59777,.10957872E-3,.5736E-4,0".split(",")
        val reversed = cols.reversed().joinToString(",") + "\n" + values.reversed().joinToString(",")
        val r = CelestrakCsv.parseGp(reversed, "t")
        assertEquals(25544L, r.records.single().catalogId)
        assertEquals(51.6312, r.records.single().inclination, 0.0)
    }

    @Test
    fun `quoted fields with commas are read correctly`() {
        val row = "\"NAME, WITH COMMA\",2026-001A,2026-12-01T00:00:00,15.5,.0001,51.6,10,20,30,0,U,70001,999,1,.0001,.00001,0"
        assertEquals("NAME, WITH COMMA", CelestrakCsv.parseGp("$header\n$row", "t").records.single().objectName)
    }

    @Test
    fun `satcat keeps type and status codes verbatim and reads docking`() {
        val r = CelestrakCsv.parseSatcat(resource("satcat-stations.csv"), "fixture")
        assertTrue(r.problems.isEmpty())
        val poisk = r.records.first { it.catalogId == 36086L }
        assertEquals("PAY", poisk.objectType)
        assertEquals("+", poisk.opsStatusCode)
        assertEquals("25544", poisk.orbitCenter)
        assertEquals("DOC", poisk.orbitType)
        val debris = CelestrakCsv.parseSatcat(resource("satcat-iridium-33-debris.csv"), "fixture")
        assertTrue(debris.problems.isEmpty())
        // Many fragments have decayed: SATCAT keeps them, with a decay date and no current elements.
        assertTrue(debris.records.count { it.decayDate != null } > 100)
        assertNull(debris.records.first { it.decayDate == null }.decayDate)
    }
}
