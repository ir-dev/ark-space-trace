package ark.spacetrace.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs
import kotlin.math.asin

/** Earth-shadow model: closed-form geometry, then transitions against Skyfield's `is_sunlit`. */
class IlluminationTest {
    private val sun = Vec3(Earth.AU_KM, 0.0, 0.0)
    private val a = Earth.WGS84_A_KM

    @Test
    fun sunlitUmbraAndPenumbraByConstruction() {
        assertEquals(Illumination.SUNLIT, Shadow.illumination(Vec3(7000.0, 0.0, 0.0), sun))
        assertEquals(Illumination.SUNLIT, Shadow.illumination(Vec3(0.0, 7000.0, 0.0), sun))
        assertEquals(Illumination.SUNLIT, Shadow.illumination(Vec3(0.0, 0.0, -42164.0), sun))
        assertEquals(Illumination.UMBRA, Shadow.illumination(Vec3(-7000.0, 0.0, 0.0), sun))
        assertEquals(Illumination.UMBRA, Shadow.illumination(Vec3(-42164.0, 0.0, 0.0), sun))
        // 6000 km behind the Earth's centre the two shadow cones have opened by 6000 km * (Rsun -/+ a)/AU:
        // umbra radius about a - 27.6 km = 6350.5 km, penumbra radius about a + 28.2 km = 6406.3 km
        val umbraRadius = a - 6000.0 * (Earth.SUN_RADIUS_KM - a) / Earth.AU_KM
        val penumbraRadius = a + 6000.0 * (Earth.SUN_RADIUS_KM + a) / Earth.AU_KM
        assertEquals(6350.5, umbraRadius, 0.1)
        assertEquals(6406.3, penumbraRadius, 0.1)
        for (side in doubleArrayOf(1.0, -1.0)) {
            assertEquals(Illumination.UMBRA, Shadow.illumination(Vec3(-6000.0, side * (umbraRadius - 2.0), 0.0), sun))
            assertEquals(Illumination.PENUMBRA, Shadow.illumination(Vec3(-6000.0, side * (umbraRadius + 2.0), 0.0), sun))
            assertEquals(Illumination.PENUMBRA, Shadow.illumination(Vec3(-6000.0, 0.0, side * (penumbraRadius - 2.0)), sun))
            assertEquals(Illumination.SUNLIT, Shadow.illumination(Vec3(-6000.0, 0.0, side * (penumbraRadius + 2.0)), sun))
            // the centre of the Sun appears where the line to it grazes the sphere: at distance a from the axis
            assertTrue(Shadow.sunCentreMarginRad(Vec3(-6000.0, side * (a + 2.0), 0.0), sun)!! > 0.0)
            assertTrue(Shadow.sunCentreMarginRad(Vec3(-6000.0, side * (a - 2.0), 0.0), sun)!! < 0.0)
        }
    }

    @Test
    fun theUmbraEndsBehindTheEarth() {
        // The umbra is a cone whose tip lies a * AU / (Rsun - a) = 1.384 million km behind the Earth.
        // Beyond the tip the Earth is too small to cover the Sun: an annular eclipse, i.e. penumbra.
        val tip = a * Earth.AU_KM / (Earth.SUN_RADIUS_KM - a)
        assertEquals(1.384e6, tip, 1.0e3)
        assertEquals(Illumination.UMBRA, Shadow.illumination(Vec3(-(tip - 5000.0), 0.0, 0.0), sun))
        assertEquals(Illumination.PENUMBRA, Shadow.illumination(Vec3(-(tip + 5000.0), 0.0, 0.0), sun))
        assertEquals(Illumination.PENUMBRA, Shadow.illumination(Vec3(-2.0e6, 0.0, 0.0), sun))
    }

    @Test
    fun apparentRadiiAndSeparation() {
        val g = Shadow.geometry(Vec3(0.0, 0.0, 7000.0), sun)!!
        assertEquals(asin(a / 7000.0), g.earthRadiusRad, 1.0e-15)
        assertEquals(Math.toRadians(0.2665), g.sunRadiusRad, 1.0e-5) // the Sun's radius seen from 1 au: 15'59"
        assertEquals(Math.PI / 2.0, g.separationRad, 1.0e-4)
        // margin = separation - Earth radius, and the three states are separated by the Sun's radius around it
        assertEquals(g.separationRad - g.earthRadiusRad, Shadow.sunCentreMarginRad(Vec3(0.0, 0.0, 7000.0), sun)!!, 0.0)
    }

    @Test
    fun uncomputableInputsGiveUnknownNotNaN() {
        val bad = listOf(
            Vec3(6000.0, 0.0, 0.0) to sun,                    // inside the Earth
            Vec3(a, 0.0, 0.0) to sun,                         // on the surface
            Vec3.ZERO to sun,
            Vec3(Double.NaN, 0.0, 7000.0) to sun,
            Vec3(7000.0, 0.0, 0.0) to Vec3(Double.POSITIVE_INFINITY, 0.0, 0.0),
            Vec3(7000.0, 0.0, 0.0) to Vec3(7000.0, 0.0, 100.0), // "Sun" closer than its own radius
        )
        for ((sat, s) in bad) {
            assertEquals(Illumination.UNKNOWN, Shadow.illumination(sat, s))
            assertNull(Shadow.geometry(sat, s))
            assertNull(Shadow.sunCentreMarginRad(sat, s))
        }
    }

    @Test
    fun shadowEntriesAndExitsMatchSkyfieldToTheSecond() {
        // Fixture: Skyfield is_sunlit every second for 20 s either side of each change, first 200 minutes.
        val rows = TestSupport.csv("reference/sunlit_transitions.csv")
        val groups = rows.groupBy { it.getValue("sat") + "#" + it.getValue("transition") }
        var worst = 0.0
        var worstWhere = ""
        var contradictions = 0
        var penumbraSamples = 0
        var entries = 0
        var exits = 0
        for ((key, group) in groups) {
            val p = Fixtures.propagator(group.first().getValue("sat"))
            val epoch = p.elements.epoch
            fun margin(seconds: Double): Double {
                val at = epoch.plusNanos(Math.round(seconds * 1.0e9))
                val s = p.propagate(at) as StateResult.Ok
                return Shadow.sunCentreMarginRad(s.positionTemeKm, SunModel.positionEciKm(at))!!
            }
            // every sample: full sunlight and umbra must never contradict Skyfield
            for (row in group) {
                val at = Fixtures.instant(row.getValue("t_utc"))
                val s = p.propagate(at) as StateResult.Ok
                val ours = Shadow.illumination(s.positionTemeKm, SunModel.positionEciKm(at))
                val lit = row.getValue("sunlit") == "1"
                when (ours) {
                    Illumination.SUNLIT -> if (!lit) contradictions++
                    Illumination.UMBRA -> if (lit) contradictions++
                    Illumination.PENUMBRA -> penumbraSamples++
                    Illumination.UNKNOWN -> throw AssertionError("unknown illumination at $at")
                }
            }
            // the change itself: Skyfield brackets it between two consecutive seconds
            val flipIndex = (0 until group.size - 1).single { group[it].getValue("sunlit") != group[it + 1].getValue("sunlit") }
            val before = group[flipIndex].getValue("seconds_since_epoch").toDouble()
            val entering = group[flipIndex].getValue("sunlit") == "1"
            if (entering) entries++ else exits++
            // our transition: zero of the Sun-centre margin, by bisection over the whole 40 s fixture span
            var lo = group.first().getValue("seconds_since_epoch").toDouble()
            var hi = group.last().getValue("seconds_since_epoch").toDouble()
            assertTrue("$key: our model must change in the same direction", (margin(lo) > 0.0) == entering && (margin(hi) > 0.0) != entering)
            while (hi - lo > 1.0e-3) {
                val mid = 0.5 * (lo + hi)
                if ((margin(mid) > 0.0) == entering) lo = mid else hi = mid
            }
            val ours = 0.5 * (lo + hi)
            // distance from our instant to Skyfield's one-second bracket [before, before + 1]
            val outside = maxOf(0.0, before - ours, ours - (before + 1.0))
            if (outside > worst) {
                worst = outside
                worstWhere = key
            }
            assertTrue("$key: transition at $ours s, Skyfield between $before and ${before + 1.0} s", outside <= 1.0)
        }
        TestSupport.report(
            "illumination",
            "shadow transitions vs Skyfield is_sunlit (1 s sampling): ${groups.size} transitions ($entries entries, $exits exits) on 3 low orbits; " +
                "our mid-penumbra instant lies inside Skyfield's 1 s bracket or at most %.3f s outside it (%s); ".format(worst, worstWhere) +
                "${rows.size} samples: $contradictions contradictions (SUNLIT vs dark, UMBRA vs lit), $penumbraSamples samples in penumbra",
        )
        assertTrue(groups.size >= 12)
        assertTrue(entries >= 5 && exits >= 5)
        assertEquals(0, contradictions)
        assertTrue("penumbra must be seen around every transition", penumbraSamples >= 3 * groups.size)
    }

    @Test
    fun sunlitFlagOfReferenceStatesMatchesSkyfield() {
        val rows = TestSupport.csv("reference/sat_states.csv")
        var compared = 0
        var lit = 0
        var skipped = 0
        for (row in rows) {
            val p = Fixtures.propagator(row.getValue("sat"))
            val at = Fixtures.instant(row.getValue("t_utc"))
            val s = p.propagate(at) as StateResult.Ok
            val margin = Shadow.sunCentreMarginRad(s.positionTemeKm, SunModel.positionEciKm(at))!!
            // within 0.05 deg of the limb the two Sun positions (model vs DE421) may disagree: not a test of the flag
            if (abs(Math.toDegrees(margin)) < 0.05) {
                skipped++
                continue
            }
            compared++
            val expected = row.getValue("sunlit") == "1"
            if (expected) lit++
            assertEquals("${row["sat"]} ${row["t_utc"]}", expected, margin > 0.0)
            val state = Shadow.illumination(s.positionTemeKm, SunModel.positionEciKm(at))
            assertTrue(if (expected) state != Illumination.UMBRA else state != Illumination.SUNLIT)
        }
        TestSupport.report("illumination", "sunlit flag of ${rows.size} reference states vs Skyfield: $compared compared ($lit sunlit, ${compared - lit} in shadow), all equal; $skipped skipped within 0.05 deg of the limb")
        assertTrue(compared >= 40 && lit >= 10 && compared - lit >= 5)
    }

    @Test
    fun aLowOrbitSpendsAboutAThirdOfEachRevolutionInShadowNearEquinox() {
        // ISS_LIKE epoch is 2025-03-18 (two days before the equinox), inclination 51.6 deg: the orbit crosses
        // the shadow every revolution. Sampled every 10 s over one day.
        val p = Fixtures.propagator("ISS_LIKE")
        val counts = HashMap<Illumination, Int>()
        var transitions = 0
        var previous: Illumination? = null
        for (i in 0 until 8640) {
            val at = p.elements.epoch.plusSeconds(i * 10L)
            val state = (StateCalculator.compute(p, at, null) as ObjectStateResult.Ok).state.illumination
            counts.merge(state, 1, Int::plus)
            val before = previous
            if (before != null && (before == Illumination.UMBRA) != (state == Illumination.UMBRA)) transitions++
            previous = state
        }
        val umbraFraction = counts.getOrDefault(Illumination.UMBRA, 0) / 8640.0
        TestSupport.report("illumination", "ISS-like orbit, 24 h at 10 s: $counts, umbra fraction %.3f, $transitions umbra boundaries".format(umbraFraction))
        assertTrue("umbra fraction $umbraFraction", umbraFraction > 0.30 && umbraFraction < 0.42)
        assertTrue(counts.getOrDefault(Illumination.PENUMBRA, 0) in 10..200)
        assertEquals(null, counts[Illumination.UNKNOWN])
        // 15.5 revolutions per day, one entry and one exit each
        assertTrue("transitions $transitions", transitions in 29..32)
    }

    @Test
    fun geostationaryObjectsAreSunlitAwayFromTheEquinoxes() {
        // GEO_28626 epoch 2006-06-25 (solstice): the shadow passes far below the equatorial belt
        val p = Fixtures.propagator("GEO_28626")
        for (i in 0 until 288) {
            val at = p.elements.epoch.plusSeconds(i * 300L)
            assertEquals(Illumination.SUNLIT, (StateCalculator.compute(p, at, null) as ObjectStateResult.Ok).state.illumination)
        }
    }

    @Test
    fun skyDarknessFollowsTheSun() {
        // Madrid, 2026-06-21: local solar noon is near 12:17 UTC (longitude -3.70, equation of time -1.8 min)
        val madrid = Fixtures.observer("MADRID")
        val noon = SkyDarkness.sunElevationDeg(madrid, Instant.parse("2026-06-21T12:17:00Z"))
        assertEquals(90.0 - 40.4168 + 23.44, noon, 0.05)
        val midnight = SkyDarkness.sunElevationDeg(madrid, Instant.parse("2026-06-21T00:17:00Z"))
        assertEquals(-(90.0 - 40.4168 - 23.44), midnight, 0.05)
        assertTrue(midnight < SkyDarkness.ASTRONOMICAL_TWILIGHT_DEG)
        assertEquals(-6.0, SkyDarkness.CIVIL_TWILIGHT_DEG, 0.0)
        assertEquals(-12.0, SkyDarkness.NAUTICAL_TWILIGHT_DEG, 0.0)
        assertEquals(-18.0, SkyDarkness.ASTRONOMICAL_TWILIGHT_DEG, 0.0)
        // polar day and polar night at 89.9 N
        val pole = Fixtures.observer("NORTH_POLE_89_9")
        for (h in 0 until 24) {
            assertTrue(SkyDarkness.sunElevationDeg(pole, Instant.parse("2026-06-21T00:00:00Z").plusSeconds(h * 3600L)) > 23.0)
            assertTrue(SkyDarkness.sunElevationDeg(pole, Instant.parse("2026-12-21T00:00:00Z").plusSeconds(h * 3600L)) < -23.0)
        }
        // the Sun and the Moon are at sensible distances
        val at = Instant.parse("2026-12-02T12:00:00Z")
        assertEquals(0.986, SunModel.positionEciKm(at).norm() / Earth.AU_KM, 0.002) // early December: near perihelion
        assertTrue(MoonModel.positionEciKm(at).norm() in 356000.0..407000.0)
    }
}
