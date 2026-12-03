package ark.spacetrace.orbit.sgp4

import ark.spacetrace.orbit.ElementProblem
import ark.spacetrace.orbit.Fixtures
import ark.spacetrace.orbit.OmmTime
import ark.spacetrace.orbit.Sgp4Error
import ark.spacetrace.orbit.Sgp4Init
import ark.spacetrace.orbit.Sgp4Propagator
import ark.spacetrace.orbit.StateResult
import ark.spacetrace.orbit.TestSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The production route (numeric GP/OMM fields -> [Sgp4Propagator.create]) against the reference
 * route (TLE text -> twoline2rv -> sgp4init), for every case of the official verification file.
 */
class OmmPathTest {
    private val section = "omm-path"

    @Test
    fun ommRouteReproducesTheTleRouteForEveryVerificationCase() {
        var nearRows = 0
        var deepRows = 0
        var nearMaxDr = 0.0
        var nearMaxDv = 0.0
        var deepMaxDr = 0.0
        var deepMaxDv = 0.0
        var deepWhere = ""
        var errorRows = 0
        var rejected = 0
        var maxEpochDiffDays = 0.0
        val ro = DoubleArray(3)
        val vo = DoubleArray(3)
        for (c in VerificationCases.afspc) {
            val omm = VerificationCases.toOmm(c)
            // the epoch the OMM route hands to sgp4init, against the one twoline2rv derived from the TLE
            maxEpochDiffDays = max(maxEpochDiffDays, abs(Sgp4Propagator.epochDaysSince1950(omm.epoch) - c.epoch1950))
            val init = Sgp4Propagator.create(omm, 'a')
            if (c.initError != 0) {
                // the reference code cannot produce a state at the epoch itself: the element set is refused
                assertTrue("case ${c.satnumText}", init is Sgp4Init.Rejected)
                assertEquals(ElementProblem.INIT_FAILED, (init as Sgp4Init.Rejected).reason)
                rejected++
                continue
            }
            val p = (init as Sgp4Init.Ok).propagator
            assertEquals(c.satrec.method == 'd', p.isDeepSpace)
            assertEquals(c.satrec.irez, p.resonance)
            for (t in listOf(0.0) + VerificationCases.driverTimes(c)) {
                val code = Sgp4Funcs.sgp4(c.satrec, t, ro, 0, vo, 0, Sgp4Scratch())
                val viaOmm = p.propagateMinutes(t)
                if (code != 0) {
                    assertTrue("case ${c.satnumText} t=$t", viaOmm is StateResult.Failed)
                    assertEquals(Sgp4Error.fromCode(code), (viaOmm as StateResult.Failed).error)
                    assertEquals(code, viaOmm.error.code)
                    errorRows++
                    break // the reference driver stops a case at its first error
                }
                val s = viaOmm as StateResult.Ok
                val dr = sqrt(sq(s.positionTemeKm.x - ro[0]) + sq(s.positionTemeKm.y - ro[1]) + sq(s.positionTemeKm.z - ro[2]))
                val dv = sqrt(sq(s.velocityTemeKmS.x - vo[0]) + sq(s.velocityTemeKmS.y - vo[1]) + sq(s.velocityTemeKmS.z - vo[2]))
                if (p.isDeepSpace) {
                    deepRows++
                    if (dr > deepMaxDr) {
                        deepMaxDr = dr
                        deepWhere = "sat ${c.satnumText} t=$t min"
                    }
                    deepMaxDv = max(deepMaxDv, dv)
                } else {
                    nearRows++
                    nearMaxDr = max(nearMaxDr, dr)
                    nearMaxDv = max(nearMaxDv, dv)
                }
            }
        }
        TestSupport.report(
            section,
            "OMM route vs TLE route, ${VerificationCases.afspc.size} cases: near-Earth $nearRows states max |dr| = %.3e km, max |dv| = %.3e km/s; ".format(nearMaxDr, nearMaxDv) +
                "deep-space $deepRows states max |dr| = %.3e km (%s), max |dv| = %.3e km/s; ".format(deepMaxDr, deepWhere, deepMaxDv) +
                "$errorRows error rows with identical codes; $rejected case refused at initialisation; " +
                "max |epoch difference| = %.3e days (%.1f microseconds)".format(maxEpochDiffDays, maxEpochDiffDays * 86400.0e6),
        )
        assertEquals(33, VerificationCases.afspc.size)
        assertEquals(1, rejected)
        assertTrue("error cases must be exercised", errorRows >= 6)
        // Near-Earth SGP4 never uses the epoch: the two routes must agree to the last bit.
        assertEquals(0.0, nearMaxDr, 0.0)
        assertEquals(0.0, nearMaxDv, 0.0)
        // Deep space uses the epoch (lunar-solar terms, sidereal time). twoline2rv builds it as a Julian
        // date in two doubles and adds them, which keeps about 40 microseconds; the OMM route keeps the
        // microsecond. That is the only difference between the routes.
        assertTrue("epoch difference $maxEpochDiffDays days", maxEpochDiffDays < 1.0e-9)
        assertTrue("deep-space position difference $deepMaxDr km at $deepWhere", deepMaxDr < 1.0e-5)
        assertTrue("deep-space velocity difference $deepMaxDv km/s", deepMaxDv < 1.0e-8)
    }

    @Test
    fun nineDigitCatalogueNumbersAreAcceptedAndNeverTruncated() {
        val base = VerificationCases.bySatnum(5)
        val ids = listOf(5L, 99_999L, 100_000L, 270_000_123L, 999_999_999L)
        val reference = (Sgp4Propagator.create(VerificationCases.toOmm(base)) as Sgp4Init.Ok).propagator
        for (id in ids) {
            val init = Sgp4Propagator.create(VerificationCases.toOmm(base, catalogId = id))
            assertTrue("id $id", init is Sgp4Init.Ok)
            val p = (init as Sgp4Init.Ok).propagator
            assertEquals(id, p.elements.catalogId)
            // the number is an identifier only: it never enters the mathematics
            for (t in listOf(0.0, 360.0, 4320.0)) {
                assertEquals(reference.propagateMinutes(t), p.propagateMinutes(t))
            }
        }
        // ... and a deep-space object with a 9-digit number
        val deep = Sgp4Propagator.create(VerificationCases.toOmm(VerificationCases.bySatnum(8195), catalogId = 270_000_123L)) as Sgp4Init.Ok
        assertEquals(270_000_123L, deep.propagator.elements.catalogId)
        assertTrue(deep.propagator.isDeepSpace)
        assertTrue(deep.propagator.propagateMinutes(120.0) is StateResult.Ok)
        // the reference record itself stores the full number (the C++ `satnum` is a 5/6-character field)
        val satrec = ElsetRec()
        Sgp4Funcs.sgp4init(
            GravConstType.WGS72, 'a', 270_000_123L, base.epoch1950, base.bstar, 0.0, 0.0, base.eccentricity,
            Math.toRadians(base.argOfPericenterDeg), Math.toRadians(base.inclinationDeg), Math.toRadians(base.meanAnomalyDeg),
            base.meanMotionRevPerDay / (1440.0 / (2.0 * Math.PI)), Math.toRadians(base.raanDeg), satrec,
        )
        assertEquals(270_000_123L, satrec.satnum)
    }

    @Test
    fun opsModeIsSelectableAndDefaultsToAfspc() {
        val omm = VerificationCases.toOmm(VerificationCases.bySatnum(8195))
        val a = (Sgp4Propagator.create(omm) as Sgp4Init.Ok).propagator
        val i = (Sgp4Propagator.create(omm, 'i') as Sgp4Init.Ok).propagator
        assertEquals('a', a.opsMode)
        assertEquals('i', i.opsMode)
        try {
            Sgp4Propagator.create(omm, 'x')
            fail("opsMode 'x' must be refused")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test
    fun ommEpochTextIsParsedExactly() {
        assertEquals(Instant.parse("2026-12-02T10:15:42.123456Z"), OmmTime.parseEpoch("2026-12-02T10:15:42.123456"))
        assertEquals(123_456_000, OmmTime.parseEpoch("2026-12-02T10:15:42.123456").nano)
        assertEquals(Instant.parse("2026-12-02T10:15:42Z"), OmmTime.parseEpoch("2026-12-02T10:15:42"))
        assertEquals(Instant.parse("2026-12-02T10:15:42.5Z"), OmmTime.parseEpoch(" 2026-12-02T10:15:42.5Z "))
        assertEquals(123_456_789, OmmTime.parseEpoch("2026-12-02T10:15:42.123456789").nano)
        assertEquals(Instant.parse("1957-10-04T19:28:34Z"), OmmTime.parseEpoch("1957-10-04T19:28:34.000000"))
        for (bad in listOf("", "2026-12-02", "2026-13-02T10:15:42", "2026-12-02T10:15:60", "2026-12-02 10:15:42", "garbage", "2026-12-02T10:15:42+01:00")) {
            assertNull("'$bad'", OmmTime.parseEpochOrNull(bad))
            try {
                OmmTime.parseEpoch(bad)
                fail("'$bad' must be refused")
            } catch (_: IllegalArgumentException) {
            }
        }
        assertNotNull(OmmTime.parseEpochOrNull("2024-02-29T23:59:59.999999"))
    }

    @Test
    fun sgp4EpochArgumentCountsDaysFrom1950January0() {
        assertEquals(1.0, Sgp4Propagator.epochDaysSince1950(Instant.parse("1950-01-01T00:00:00Z")), 0.0)
        assertEquals(0.5, Sgp4Propagator.epochDaysSince1950(Instant.parse("1949-12-31T12:00:00Z")), 0.0)
        assertEquals(7306.0, Sgp4Propagator.epochDaysSince1950(Instant.parse("1970-01-01T00:00:00Z")), 0.0)
        // before 1970 the day arithmetic must still floor correctly
        assertEquals(2834.25, Sgp4Propagator.epochDaysSince1950(Instant.parse("1957-10-04T06:00:00Z")), 0.0)
        // minutes since epoch, both signs, microsecond exact
        val p = Fixtures.propagator("ISS_LIKE")
        assertEquals(0.0, p.minutesSinceEpoch(p.elements.epoch), 0.0)
        assertEquals(1.5, p.minutesSinceEpoch(p.elements.epoch.plusSeconds(90)), 1.0e-12)
        assertEquals(-1440.0, p.minutesSinceEpoch(p.elements.epoch.minusSeconds(86400)), 1.0e-9)
        assertEquals(1.0e-6 / 60.0, p.minutesSinceEpoch(p.elements.epoch.plusNanos(1000)), 1.0e-15)
    }

    private fun sq(x: Double) = x * x
}
