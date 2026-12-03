package ark.spacetrace.sky

import ark.spacetrace.orbit.MoonModel
import ark.spacetrace.orbit.SunModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs

/**
 * Reference: `reference/moon_reference.txt`, written by `sky/tools/reference/make_moon_reference.py`
 * with Skyfield 1.55 and the JPL DE421 ephemeris: the instants of every new and full moon of
 * 2025-2027 and the geocentric illuminated fraction every 53 hours.
 */
class MoonPhaseTest {
    private val lines = javaClass.getResource("/reference/moon_reference.txt")!!.readText().lines().map { it.trim() }.filter { it.isNotEmpty() }
    private val phases: List<Pair<String, Instant>> = lines.subList(lines.indexOf("# phases") + 1, lines.indexOf("# fraction")).map {
        val (kind, at) = it.split(Regex("\\s+"))
        kind to Instant.parse(at)
    }
    private val fractions: List<Pair<Instant, Double>> = lines.subList(lines.indexOf("# fraction") + 1, lines.size).map {
        val (at, k) = it.split(Regex("\\s+"))
        Instant.parse(at) to k.toDouble()
    }

    private fun fraction(at: Instant) = MoonPhase.at(at)!!.first
    private fun waxing(at: Instant) = MoonPhase.at(at)!!.second

    @Test
    fun `the reference covers three years of lunations`() {
        assertEquals(37, phases.count { it.first == "NEW" })
        assertEquals(37, phases.count { it.first == "FULL" })
        assertEquals(496, fractions.size)
        // dates everybody can check: the total lunar eclipse of 7 September 2025 (a full moon) and
        // the total solar eclipses of 12 August 2026 and 2 August 2027 (new moons)
        assertTrue(phases.contains("FULL" to Instant.parse("2025-09-07T18:08:54Z")))
        assertTrue(phases.contains("NEW" to Instant.parse("2026-08-12T17:36:45Z")))
        assertTrue(phases.contains("NEW" to Instant.parse("2027-08-02T10:05:14Z")))
    }

    @Test
    fun `at every new moon the disc is dark, at every full moon it is lit`() {
        var darkest = 1.0
        var brightest = 0.0
        for ((kind, at) in phases) {
            val k = fraction(at)
            // the Moon passes up to 5.3 deg north or south of the Sun-Earth line, so "new" is up to
            // (1 - cos 5.3 deg) / 2 = 0.002 lit and "full" as little as 0.998
            if (kind == "NEW") {
                assertTrue("$at new: $k", k < 0.004)
                darkest = minOf(darkest, k)
            } else {
                assertTrue("$at full: $k", k > 0.996)
                brightest = maxOf(brightest, k)
            }
        }
        // at the eclipses the three bodies are in line
        assertTrue(fraction(Instant.parse("2026-08-12T17:36:45Z")) < 1.0e-4)
        assertTrue(fraction(Instant.parse("2025-09-07T18:08:54Z")) > 0.9999)
        assertTrue(darkest < 1.0e-4 && brightest > 0.9999)
    }

    @Test
    fun `the Moon waxes from new to full and wanes from full to new`() {
        var worstMinutes = 0.0
        for ((i, phase) in phases.withIndex()) {
            val (kind, at) = phase
            val waxingAfter = kind == "NEW"
            // well clear of the model's timing error on both sides
            assertEquals("$kind $at -2 h", !waxingAfter, waxing(at.minusSeconds(7200)))
            assertEquals("$kind $at +2 h", waxingAfter, waxing(at.plusSeconds(7200)))
            // and all the way to the next phase
            if (i + 1 < phases.size) {
                val next = phases[i + 1].second
                var t = at.plusSeconds(7200)
                while (t.isBefore(next.minusSeconds(7200))) {
                    assertEquals("$t", waxingAfter, waxing(t))
                    t = t.plusSeconds(6 * 3600)
                }
            }
            // where the model itself puts the change: bisection between -2 h and +2 h
            var lo = at.minusSeconds(7200)
            var hi = at.plusSeconds(7200)
            while (secondsBetween(lo, hi) > 1.0) {
                val mid = lo.plusSecondsD(secondsBetween(lo, hi) / 2.0)
                if (waxing(mid) == waxingAfter) hi = mid else lo = mid
            }
            worstMinutes = maxOf(worstMinutes, abs(secondsBetween(at, hi)) / 60.0)
        }
        println("moon phase instants: largest difference between the model's new/full moon and DE421's is ${"%.1f".format(worstMinutes)} min over ${phases.size} phases")
        assertTrue(worstMinutes < 60.0)
    }

    @Test
    fun `the illuminated fraction follows DE421 through three years`() {
        var worst = 0.0
        var sum = 0.0
        for ((at, expected) in fractions) {
            val k = fraction(at)
            assertTrue(k in 0.0..1.0)
            val d = abs(k - expected)
            worst = maxOf(worst, d)
            sum += d
            assertEquals("$at", expected, k, 0.006)
        }
        println("illuminated fraction: largest difference from Skyfield/DE421 ${"%.4f".format(worst)}, mean ${"%.4f".format(sum / fractions.size)} over ${fractions.size} instants")
    }

    @Test
    fun `the snapshot carries the same phase`() {
        for (at in listOf(Instant.parse("2026-12-02T16:45:00Z"), Instant.parse("2026-12-09T00:51:51Z"), Instant.parse("2026-12-24T01:28:14Z"), Instant.parse("2026-12-16T12:00:00Z"))) {
            val moon = Demo.engine.snapshot(at, Cities.CHENNAI, emptyList()).moon!!
            assertEquals(fraction(at), moon.illuminatedFraction, 0.0)
            assertEquals(waxing(at), moon.waxing)
        }
        // the demo evening: a waning crescent, a week before the new moon of 9 December 2026
        val demo = Demo.engine.snapshot(Demo.generatedAt, Cities.CHENNAI, emptyList()).moon!!
        assertFalse(demo.waxing)
        assertEquals(0.355, demo.illuminatedFraction, 0.03)
    }

    @Test
    fun `the ecliptic pole used for waxing is the pole of orbit-core's Sun`() {
        // the Sun model has ecliptic latitude 0: its vector is perpendicular to the pole of date
        for (year in listOf(1990, 2000, 2026, 2060)) for (month in 1..12) {
            val at = Instant.parse("%04d-%02d-15T07:00:00Z".format(year, month))
            val sun = SunModel.positionEciKm(at)
            val pole = MoonPhase.eclipticPoleOfDate(at)
            assertEquals(1.0, pole.norm(), 1.0e-15)
            assertEquals(0.0, (sun dot pole) / sun.norm(), 1.0e-14)
            // and the Moon never strays more than 5.4 deg from that plane
            val moon = MoonModel.positionEciKm(at)
            assertTrue(abs((moon dot pole) / moon.norm()) < Math.sin(Math.toRadians(5.4)))
        }
    }

    @Test
    fun `unusable vectors give no phase`() {
        val sun = SunModel.positionEciKm(Instant.EPOCH)
        val moon = MoonModel.positionEciKm(Instant.EPOCH)
        val nan = ark.spacetrace.orbit.Vec3(Double.NaN, 0.0, 0.0)
        assertNull(MoonPhase.illuminatedFraction(nan, moon))
        assertNull(MoonPhase.illuminatedFraction(sun, nan))
        assertNull(MoonPhase.illuminatedFraction(sun, ark.spacetrace.orbit.Vec3.ZERO))
        assertNull(MoonPhase.illuminatedFraction(moon, moon))
        assertNull(MoonPhase.waxing(nan, moon, Instant.EPOCH))
    }
}
