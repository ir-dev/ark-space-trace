package ark.spacetrace.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Orbit families and derived facts. */
class OrbitFactsTest {
    private val base = Fixtures.syntheticLeo()

    @Test
    fun familiesOfTheFixtureOrbits() {
        assertEquals(OrbitFamily.LEO, OrbitFacts.family(Fixtures.elements("ISS_LIKE")))
        assertEquals(OrbitFamily.LEO, OrbitFacts.family(Fixtures.elements("POLAR_LEO")))
        assertEquals(OrbitFamily.LEO, OrbitFacts.family(Fixtures.elements("LEO_06251")))
        assertEquals(OrbitFamily.GEO, OrbitFacts.family(Fixtures.elements("GEO_28626")))
        assertEquals(OrbitFamily.HEO, OrbitFacts.family(Fixtures.elements("MOLNIYA_08195")))
    }

    @Test
    fun geostationaryIsNarrowerThanGeosynchronous() {
        val geo = Fixtures.elements("GEO_28626")
        // the same period, but inclined: it draws a figure of eight in the sky and must not be called stationary
        assertEquals(OrbitFamily.GSO_INCLINED, OrbitFacts.family(geo.copy(inclinationDeg = 30.0)))
        assertEquals(OrbitFamily.GSO_INCLINED, OrbitFacts.family(geo.copy(inclinationDeg = 3.01)))
        assertEquals(OrbitFamily.GEO, OrbitFacts.family(geo.copy(inclinationDeg = 2.99)))
        // or slightly eccentric: it swings east-west every day
        assertEquals(OrbitFamily.GSO_INCLINED, OrbitFacts.family(geo.copy(eccentricity = 0.05)))
        assertEquals(OrbitFamily.GEO, OrbitFacts.family(geo.copy(eccentricity = 0.019)))
        // a very eccentric one-day orbit is HEO
        assertEquals(OrbitFamily.HEO, OrbitFacts.family(geo.copy(eccentricity = 0.3)))
        // retrograde "equatorial" (inclination 179 deg) is not stationary either
        assertEquals(OrbitFamily.GSO_INCLINED, OrbitFacts.family(geo.copy(inclinationDeg = 179.0)))
        // outside the 1 % period band it is not geosynchronous at all
        assertEquals(OrbitFamily.MEO, OrbitFacts.family(geo.copy(meanMotionRevPerDay = 1.0027 * 1.02)))
        assertEquals(OrbitFamily.UNKNOWN, OrbitFacts.family(geo.copy(meanMotionRevPerDay = 1.0027 / 1.02)))
        assertEquals(OrbitFamily.GEO, OrbitFacts.family(geo.copy(meanMotionRevPerDay = 1.0027 * 1.005)))
    }

    @Test
    fun otherFamilies() {
        // GPS-like: 2 revolutions per sidereal day, 20200 km
        val gps = base.copy(meanMotionRevPerDay = 2.00563, eccentricity = 0.01, inclinationDeg = 55.0)
        assertEquals(OrbitFamily.MEO, OrbitFacts.family(gps))
        val s = OrbitFacts.summary(gps)!!
        assertEquals(20182.0, s.perigeeAltitudeKm + (s.apogeeAltitudeKm - s.perigeeAltitudeKm) / 2.0, 30.0)
        assertTrue(s.isDeepSpace)
        // geostationary transfer orbit: HEO
        assertEquals(OrbitFamily.HEO, OrbitFacts.family(base.copy(meanMotionRevPerDay = 2.27, eccentricity = 0.73, inclinationDeg = 7.0)))
        // the LEO limit is 2000 km of mean altitude: n = 11.25 rev/day is ~2000 km
        assertEquals(OrbitFamily.LEO, OrbitFacts.family(base.copy(meanMotionRevPerDay = 11.5)))
        assertEquals(OrbitFamily.MEO, OrbitFacts.family(base.copy(meanMotionRevPerDay = 11.0)))
        assertEquals(OrbitFamily.HEO, OrbitFacts.family(base.copy(eccentricity = 0.25, meanMotionRevPerDay = 8.0)))
        assertEquals(OrbitFamily.LEO, OrbitFacts.family(base.copy(eccentricity = 0.2499, meanMotionRevPerDay = 11.5)))
    }

    @Test
    fun periodAndApsides() {
        val iss = Fixtures.elements("ISS_LIKE")
        val s = OrbitFacts.summary(iss)!!
        // period: within 0.2 % of 1440 / n, and exactly SGP4's own
        assertEquals(1440.0 / iss.meanMotionRevPerDay, s.periodMinutes, 0.002 * s.periodMinutes)
        assertEquals(Fixtures.propagator("ISS_LIKE").periodMinutes, s.periodMinutes, 1.0e-10)
        assertEquals(s.periodMinutes, OrbitFacts.periodMinutes(iss), 0.0)
        assertEquals(Pair(s.perigeeAltitudeKm, s.apogeeAltitudeKm), OrbitFacts.perigeeApogeeKm(iss))
        // an ISS-like orbit: about 410-425 km
        assertTrue("perigee ${s.perigeeAltitudeKm}", s.perigeeAltitudeKm in 395.0..430.0)
        assertTrue("apogee ${s.apogeeAltitudeKm}", s.apogeeAltitudeKm in 400.0..440.0)
        assertEquals(2.0 * s.semiMajorAxisKm * iss.eccentricity, s.apogeeAltitudeKm - s.perigeeAltitudeKm, 1.0e-9)
        assertTrue(!s.isDeepSpace)
        // Kepler's third law with WGS-72 mu, from the un-Kozai'd mean motion
        val n = 2.0 * Math.PI / (s.periodMinutes * 60.0)
        assertEquals(Math.cbrt(398600.8 / (n * n)), s.semiMajorAxisKm, 1.0e-6)
        // Molniya: perigee a few hundred km, apogee near 40 000 km, 12 h
        val m = OrbitFacts.summary(Fixtures.elements("MOLNIYA_08195"))!!
        assertTrue(m.perigeeAltitudeKm in 1500.0..2500.0 && m.apogeeAltitudeKm in 38000.0..39500.0)
        assertEquals(718.0, m.periodMinutes, 1.0)
        // GEO: 35 786 km and one sidereal day
        val g = OrbitFacts.summary(Fixtures.elements("GEO_28626"))!!
        assertEquals(35786.0, g.perigeeAltitudeKm, 10.0)
        assertEquals(Earth.SIDEREAL_DAY_MINUTES, g.periodMinutes, 1.0)
        // the mean altitude of the propagated orbit agrees with the summary to the size of the periodic terms
        val p = Fixtures.propagator("ISS_LIKE")
        var minR = Double.MAX_VALUE
        var maxR = 0.0
        for (i in 0 until 560) {
            val r = (p.propagateMinutes(i * 10.0 / 60.0) as StateResult.Ok).positionTemeKm.norm()
            minR = minOf(minR, r)
            maxR = maxOf(maxR, r)
        }
        assertEquals(s.semiMajorAxisKm, 0.5 * (minR + maxR), 15.0)
    }

    @Test
    fun invalidElementsNeverGiveNumbers() {
        val bad = base.copy(meanMotionRevPerDay = Double.NaN)
        assertNull(OrbitFacts.summary(bad))
        assertEquals(OrbitFamily.UNKNOWN, OrbitFacts.family(bad))
        for (call in listOf<() -> Any>({ OrbitFacts.periodMinutes(bad) }, { OrbitFacts.perigeeApogeeKm(bad) })) {
            try {
                call()
                fail("invalid elements must be refused")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message!!.contains("MEAN_MOTION"))
            }
        }
        assertNull(OrbitFacts.summary(base.copy(meanElementTheory = "SGP4-XP")))
        assertNotNull(OrbitFacts.summary(base))
        // a statically valid but absurd set still gives finite numbers (perigee far below the surface)
        val absurd = OrbitFacts.summary(base.copy(eccentricity = 0.9))!!
        assertTrue(absurd.perigeeAltitudeKm < -5000.0 && absurd.periodMinutes.isFinite())
    }
}
