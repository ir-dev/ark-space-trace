package ark.spacetrace.sky

import ark.spacetrace.catalog.Eligibility
import ark.spacetrace.orbit.GpElements
import ark.spacetrace.orbit.ObjectStateResult
import ark.spacetrace.orbit.OmmTime
import ark.spacetrace.orbit.Sgp4Init
import ark.spacetrace.orbit.Sgp4Propagator
import ark.spacetrace.orbit.StateCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class GpConvertTest {

    @Test
    fun `the ISS row of the demo snapshot becomes exactly these elements`() {
        // values as CelesTrak published them (content/demo, NORAD_CAT_ID 25544)
        val expected = GpElements(
            catalogId = 25544,
            epoch = Instant.parse("2026-12-02T00:55:31.426752Z"),
            meanMotionRevPerDay = 15.49681516,
            eccentricity = 0.00073802,
            inclinationDeg = 51.6312,
            raanDeg = 189.4115,
            argOfPericenterDeg = 86.538,
            meanAnomalyDeg = 273.6453,
            bstar = 0.00010957872,
            meanMotionDot = 5.736e-05,
            meanMotionDdot = 0.0,
            meanElementTheory = "SGP4",
            refFrame = "TEME",
            timeSystem = "UTC",
            centerName = "EARTH",
            ephemerisType = 0,
        )
        assertEquals(expected, GpConvert.toElements(Demo.record(Demo.ISS)))
    }

    @Test
    fun `every eligible demo row converts, keeps its numbers and initialises SGP4`() {
        val eligible = Demo.objects.filter { it.eligibility == Eligibility.ELIGIBLE }
        assertEquals(429, eligible.size)
        for (o in eligible) {
            val r = o.elements!!
            val e = GpConvert.toElements(r)
            assertNotNull("object ${o.id}", e)
            e!!
            assertEquals(r.catalogId, e.catalogId)
            assertEquals(OmmTime.parseEpoch(r.epoch), e.epoch)
            // copied, not converted: the very same doubles
            assertEquals(r.meanMotion, e.meanMotionRevPerDay, 0.0)
            assertEquals(r.eccentricity, e.eccentricity, 0.0)
            assertEquals(r.inclination, e.inclinationDeg, 0.0)
            assertEquals(r.raOfAscNode, e.raanDeg, 0.0)
            assertEquals(r.argOfPericenter, e.argOfPericenterDeg, 0.0)
            assertEquals(r.meanAnomaly, e.meanAnomalyDeg, 0.0)
            assertEquals(r.bstar, e.bstar, 0.0)
            assertEquals(r.meanMotionDot, e.meanMotionDot, 0.0)
            assertEquals(r.meanMotionDdot, e.meanMotionDdot, 0.0)
            assertEquals(r.ephemerisType, e.ephemerisType)
            assertTrue("object ${o.id}", Sgp4Propagator.create(e) is Sgp4Init.Ok)
        }
    }

    @Test
    fun `header fields are carried so that orbit-core can refuse them`() {
        val xp = Demo.record(Demo.ISS).copy(meanElementTheory = "SGP4-XP", refFrame = "GCRF", timeSystem = "TAI", centerName = "MOON", ephemerisType = 4)
        val e = GpConvert.toElements(xp)!!
        assertEquals("SGP4-XP", e.meanElementTheory)
        assertEquals("GCRF", e.refFrame)
        assertEquals("TAI", e.timeSystem)
        assertEquals("MOON", e.centerName)
        assertEquals(4, e.ephemerisType)
        assertNull(GpConvert.toElements(Demo.record(Demo.ISS).copy(ephemerisType = null))!!.ephemerisType)
    }

    @Test
    fun `an epoch that is not an OMM epoch gives null`() {
        val r = Demo.record(Demo.ISS)
        for (bad in listOf("", " ", "yesterday", "2026-13-01T00:00:00", "2026-12-02", "2026-12-02T23:59:60", "26336.03855818", "2026-12-02 00:55:31")) {
            assertNull("'$bad'", GpConvert.toElements(r.copy(epoch = bad)))
        }
        // forms OmmTime accepts: no fraction, nine digits, trailing Z, surrounding blanks
        assertEquals(Instant.parse("2026-12-02T00:55:31Z"), GpConvert.toElements(r.copy(epoch = "2026-12-02T00:55:31"))!!.epoch)
        assertEquals(Instant.parse("2026-12-02T00:55:31.123456789Z"), GpConvert.toElements(r.copy(epoch = " 2026-12-02T00:55:31.123456789Z "))!!.epoch)
    }

    @Test
    fun `the engine's ISS state is StateCalculator's, number for number`() {
        val p = Demo.propagator(Demo.ISS)
        for ((i, city) in Cities.all.withIndex()) {
            val at = Demo.generatedAt.plusSeconds(1234L * i)
            val direct = (StateCalculator.compute(p, at, city) as ObjectStateResult.Ok).state
            val snapshot = Demo.engine.snapshot(at, city, listOf(Demo.ISS))
            assertTrue(snapshot.failed.isEmpty())
            val s = snapshot.objects.single()
            assertEquals(Demo.ISS, s.id)
            assertEquals(at, s.at)
            assertEquals(direct.look!!.azimuthDeg, s.azimuthDeg, 0.0)
            assertEquals(direct.look!!.elevationDeg, s.elevationDeg, 0.0)
            assertEquals(direct.look!!.rangeKm, s.rangeKm, 0.0)
            assertEquals(direct.look!!.rangeRateKmS, s.rangeRateKmS, 0.0)
            assertEquals(direct.subPoint.heightKm, s.altitudeKm, 0.0)
            assertEquals(direct.inertialSpeedKmS, s.inertialSpeedKmS, 0.0)
            assertEquals(direct.span, s.span)
            // sanity of the numbers themselves: the ISS flies at about 400 km and 7.7 km/s
            assertTrue(s.altitudeKm in 380.0..450.0)
            assertTrue(s.inertialSpeedKmS in 7.6..7.7)
        }
    }
}
