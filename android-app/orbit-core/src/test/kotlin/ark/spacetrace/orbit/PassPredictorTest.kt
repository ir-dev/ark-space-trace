package ark.spacetrace.orbit

import ark.spacetrace.orbit.sgp4.VerificationCases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max

/**
 * Pass prediction: against Skyfield's `find_events`, against an independent brute-force scan
 * through the public state API, and the edge cases (in progress, continuing, grazing, always
 * above, never above, cancellation, budgets, propagation bounds, decay).
 */
class PassPredictorTest {
    private val section = "passes"

    private fun seconds(from: Instant, to: Instant): Double = Duration.between(from, to).toNanos() / 1.0e9

    private fun passes(r: PassSearchResult): PassSearchResult.Passes {
        assertTrue("expected passes, got $r", r is PassSearchResult.Passes)
        return r as PassSearchResult.Passes
    }

    private fun azDiff(a: Double, b: Double): Double {
        var d = abs(a - b) % 360.0
        if (d > 180.0) d = 360.0 - d
        return d
    }

    /** Elevation [deg] through the PUBLIC state path (not the predictor's internal fast path). */
    private fun elevation(p: Sgp4Propagator, observer: Geodetic, at: Instant): Double {
        val s = p.propagate(at) as StateResult.Ok
        val (r, v) = Frames.temeToEcef(s.positionTemeKm, s.velocityTemeKmS, at)
        return Topocentric.look(observer, r, v).elevationDeg
    }

    private class Stay(val start: Double?, val end: Double?, val maxEl: Double, val tMax: Double)

    /**
     * Independent reference: the elevation sampled every [stepS] seconds over the window, stays above
     * [horizonDeg] cut out of it, crossings placed by linear interpolation between samples.
     */
    private fun bruteForce(p: Sgp4Propagator, observer: Geodetic, from: Instant, windowS: Double, horizonDeg: Double = 0.0, stepS: Double = 1.0): List<Stay> {
        val n = Math.round(windowS / stepS).toInt()
        val stays = ArrayList<Stay>()
        var prev = elevation(p, observer, from) - horizonDeg
        var inside = prev >= 0.0
        var start: Double? = null
        var best = prev
        var tBest = 0.0
        for (i in 1..n) {
            val t = i * stepS
            val f = elevation(p, observer, from.plusNanos(Math.round(t * 1.0e9))) - horizonDeg
            if (!inside && f >= 0.0) {
                inside = true
                start = t - stepS + stepS * (-prev) / (f - prev)
                best = f
                tBest = t
            } else if (inside && f < 0.0) {
                inside = false
                stays.add(Stay(start, t - stepS + stepS * prev / (prev - f), best + horizonDeg, tBest))
            }
            if (inside && f > best) {
                best = f
                tBest = t
            }
            prev = f
        }
        if (inside) stays.add(Stay(start, null, best + horizonDeg, tBest))
        return stays
    }

    // ---- against Skyfield ------------------------------------------------------------------------

    @Test
    fun passesMatchSkyfieldFindEvents() {
        val rows = TestSupport.csv("reference/passes.csv")
        for (variant in listOf("m", "u")) {
            var maxDt = 0.0
            var maxDtCulm = 0.0
            var maxDEl = 0.0
            var maxDAz = 0.0
            var where = ""
            var count = 0
            val cases = rows.filter { it.getValue("variant") == variant }.groupBy { Triple(it.getValue("sat"), it.getValue("obs"), it.getValue("window_start_utc")) }
            assertEquals(5, cases.size)
            for ((key, reference) in cases) {
                val (sat, obs, startText) = key
                val p = Fixtures.propagator(sat)
                val observer = Fixtures.observer(obs)
                val from = Fixtures.instant(startText)
                val hours = reference.first().getValue("window_hours").toDouble()
                val result = passes(PassPredictor.search(p, observer, from, PassSearchConfig(windowHours = hours, maxPasses = 100)))
                assertFalse(result.truncated)
                assertEquals(from, result.windowStart)
                assertEquals(from.plusSeconds((hours * 3600).toLong()), result.windowEnd)
                // Skyfield's list holds the passes that lie completely inside the window
                val complete = result.passes.filter { it.rise != null && it.set != null }
                assertEquals("$key: number of complete passes", reference.size, complete.size)
                for ((i, row) in reference.withIndex()) {
                    val pass = complete[i]
                    val label = "$sat/$obs pass $i"
                    val dRise = abs(seconds(from, pass.rise!!.at) - row.getValue("rise_s").toDouble())
                    val dSet = abs(seconds(from, pass.set!!.at) - row.getValue("set_s").toDouble())
                    val dCulm = abs(seconds(from, pass.culmination.at) - row.getValue("culm_s").toDouble())
                    val dEl = abs(pass.culmination.elevationDeg - row.getValue("culm_el_deg").toDouble())
                    val dAz = maxOf(
                        azDiff(pass.rise.azimuthDeg, row.getValue("rise_az_deg").toDouble()),
                        azDiff(pass.set.azimuthDeg, row.getValue("set_az_deg").toDouble()),
                    )
                    if (max(dRise, dSet) > maxDt) {
                        maxDt = max(dRise, dSet)
                        where = label
                    }
                    maxDtCulm = max(maxDtCulm, dCulm)
                    maxDEl = max(maxDEl, dEl)
                    maxDAz = max(maxDAz, dAz)
                    count++
                    // the brief's requirement
                    assertTrue("$label [$variant]: rise differs by $dRise s", dRise <= 2.0)
                    assertTrue("$label [$variant]: set differs by $dSet s", dSet <= 2.0)
                    assertTrue("$label [$variant]: maximum elevation differs by $dEl deg", dEl <= 0.05)
                    // culmination TIME: on a 10-hour Molniya pass the top is flat (1e-7 deg/s^2), so the instant is soft
                    assertTrue("$label [$variant]: culmination differs by $dCulm s", dCulm <= if (p.isDeepSpace) 20.0 else 2.0)
                    // rise and set are located to 0.025 s; near the horizon the elevation changes by < 0.1 deg/s
                    assertEquals(0.0, pass.rise.elevationDeg, 3.0e-3)
                    assertEquals(0.0, pass.set.elevationDeg, 3.0e-3)
                    assertFalse(pass.inProgressAtStart || pass.continuesPastWindow)
                }
            }
            TestSupport.report(
                section,
                "passes vs Skyfield find_events [$variant], $count passes in 5 sat/observer/window cases (3 low orbits, 1 Molniya): " +
                    "max |d rise/set time| = %.3f s (%s), max |d culmination time| = %.3f s, max |d max elevation| = %.5f deg, max |d rise/set azimuth| = %.4f deg".format(maxDt, where, maxDtCulm, maxDEl, maxDAz),
            )
            if (variant == "m") {
                // against the model-matched reference the only differences are the search tolerances
                assertTrue("rise/set $maxDt s", maxDt <= 0.1)
                assertTrue("max elevation $maxDEl deg", maxDEl <= 1.0e-3)
            }
        }
    }

    // ---- against brute force ---------------------------------------------------------------------

    @Test
    fun passesMatchABruteForceScanIncludingPartialPasses() {
        data class Case(val sat: String, val obs: String, val offsetS: Long, val hours: Double, val horizon: Double)
        val cases = listOf(
            Case("ISS_LIKE", "MADRID", 3000, 24.0, 0.0),
            // epoch + 0.3 d + 3000 s is inside a pass over Madrid, and 4.9 h later another one is under way
            Case("ISS_LIKE", "MADRID", 25920 + 3000, 4.9, 0.0),
            Case("ISS_LIKE", "MADRID", 0, 24.0, 10.0),          // raised horizon
            Case("ISS_LIKE", "EQUATOR_QUITO", 500, 24.0, 0.0),
            Case("POLAR_LEO", "NORTH_POLE_89_9", 0, 12.0, 0.0), // a pass every revolution
            Case("POLAR_LEO", "SOUTH_POLE_89_9", 0, 12.0, 25.0),
            Case("LEO_06251", "DATELINE_WEST", 100, 24.0, 0.0),
            Case("LEO_06251", "SYDNEY", 0, 24.0, 40.0),         // only the high passes
            Case("MOLNIYA_08195", "DATELINE_EAST", 0, 30.0, 5.0),
        )
        var total = 0
        var partial = 0
        var maxDt = 0.0
        var where = ""
        for (c in cases) {
            val p = Fixtures.propagator(c.sat)
            val observer = Fixtures.observer(c.obs)
            val from = p.elements.epoch.plusSeconds(c.offsetS)
            val step = if (p.isDeepSpace) 5.0 else 1.0
            val reference = bruteForce(p, observer, from, c.hours * 3600.0, c.horizon, step)
            val result = passes(PassPredictor.search(p, observer, from, PassSearchConfig(windowHours = c.hours, horizonDeg = c.horizon, maxPasses = 200)))
            assertFalse(result.truncated)
            assertEquals("$c: number of passes", reference.size, result.passes.size)
            assertEquals(reference.isEmpty(), result.neverAboveHorizon)
            for ((i, stay) in reference.withIndex()) {
                val pass = result.passes[i]
                total++
                assertEquals("$c pass $i in progress", stay.start == null, pass.inProgressAtStart)
                assertEquals(stay.start == null, pass.rise == null)
                assertEquals("$c pass $i continues", stay.end == null, pass.continuesPastWindow)
                assertEquals(stay.end == null, pass.set == null)
                if (stay.start == null || stay.end == null) partial++
                for ((ours, theirs) in listOf(pass.rise to stay.start, pass.set to stay.end)) {
                    if (ours == null || theirs == null) continue
                    val d = abs(seconds(from, ours.at) - theirs)
                    if (d > maxDt) {
                        maxDt = d
                        where = "$c pass $i"
                    }
                    // located to 0.025 s; high in the sky the elevation can change by 1 deg/s
                    assertEquals(c.horizon, ours.elevationDeg, 0.03)
                    // every reported point is what the public state path gives at that instant (the two paths
                    // form the time argument differently: a few 1e-7 s, which is a few 1e-8 deg at most)
                    assertEquals(elevation(p, observer, ours.at), ours.elevationDeg, 1.0e-6)
                }
                // culmination: the reported elevation is real, and no sample of the scan is higher
                val culm = pass.culmination
                assertEquals(elevation(p, observer, culm.at), culm.elevationDeg, 1.0e-6)
                assertTrue("$c pass $i: culmination ${culm.elevationDeg} below the scan maximum ${stay.maxEl}", culm.elevationDeg >= stay.maxEl - 1.0e-6)
                assertTrue("$c pass $i: culmination time", abs(seconds(from, culm.at) - stay.tMax) <= if (p.isDeepSpace) 30.0 else 1.0)
                assertTrue(culm.rangeKm > 0.0 && culm.azimuthDeg >= 0.0 && culm.azimuthDeg < 360.0)
            }
        }
        TestSupport.report(section, "passes vs brute-force scan through the public state API (1 s grid; 5 s for the Molniya), 9 cases with horizons 0-40 deg: $total passes ($partial cut by a window edge), same count in every case, max |d rise/set time| = %.3f s (%s)".format(maxDt, where))
        assertTrue("$total passes", total >= 35)
        assertTrue("$partial partial passes", partial >= 3)
        assertTrue("rise/set $maxDt s", maxDt <= 0.1)
    }

    // ---- window edges ------------------------------------------------------------------------------

    @Test
    fun aPassInProgressAtTheWindowStartAndOneContinuingPastItsEnd() {
        val rows = TestSupport.csv("reference/passes.csv").filter { it["variant"] == "m" && it["sat"] == "ISS_LIKE" && it["obs"] == "MADRID" }
        val p = Fixtures.propagator("ISS_LIKE")
        val madrid = Fixtures.observer("MADRID")
        val base = Fixtures.instant(rows.first().getValue("window_start_utc"))
        val first = rows[2] // a 30 deg pass
        val rise = first.getValue("rise_s").toDouble()
        val culm = first.getValue("culm_s").toDouble()
        val set = first.getValue("set_s").toDouble()

        // window starts 60 s after the rise, before the culmination
        val startA = base.plusNanos(Math.round((rise + 60.0) * 1.0e9))
        val a = passes(PassPredictor.search(p, madrid, startA, PassSearchConfig(windowHours = 1.0)))
        val pa = a.passes.first()
        assertTrue(pa.inProgressAtStart)
        assertNull(pa.rise)
        assertFalse(pa.continuesPastWindow)
        assertEquals(set - rise - 60.0, seconds(startA, pa.set!!.at), 0.1)
        assertEquals(culm - rise - 60.0, seconds(startA, pa.culmination.at), 0.5)
        assertEquals(first.getValue("culm_el_deg").toDouble(), pa.culmination.elevationDeg, 1.0e-3)
        assertFalse(a.alwaysAboveHorizon || a.neverAboveHorizon)

        // window starts after the culmination: the highest point inside the window is its first instant
        val startB = base.plusNanos(Math.round((culm + 30.0) * 1.0e9))
        val pb = passes(PassPredictor.search(p, madrid, startB, PassSearchConfig(windowHours = 1.0))).passes.first()
        assertTrue(pb.inProgressAtStart)
        assertEquals(startB, pb.culmination.at)
        assertEquals(elevation(p, madrid, startB), pb.culmination.elevationDeg, 1.0e-6)

        // window ends 40 s before the culmination: the pass continues, its highest point is the window end
        val startC = base.plusNanos(Math.round((culm - 40.0 - 3600.0) * 1.0e9))
        val c = passes(PassPredictor.search(p, madrid, startC, PassSearchConfig(windowHours = 1.0)))
        val pc = c.passes.last()
        assertTrue(pc.continuesPastWindow)
        assertNull(pc.set)
        assertFalse(pc.inProgressAtStart)
        assertEquals(rise, seconds(base, pc.rise!!.at), 0.1)
        assertEquals(c.windowEnd, pc.culmination.at)
        assertEquals(startC.plusSeconds(3600), c.windowEnd)
        assertFalse(c.truncated)

        // a window entirely inside the pass: one pass without rise and set, "always above" for that window
        val startD = base.plusNanos(Math.round((rise + 20.0) * 1.0e9))
        val d = passes(PassPredictor.search(p, madrid, startD, PassSearchConfig(windowHours = 0.0))) // clamped to 1 h: not inside any more
        assertEquals(startD.plusSeconds(3600), d.windowEnd)
        assertFalse(d.alwaysAboveHorizon)
    }

    @Test
    fun windowLengthIsClampedAndEveryInstantIsInsideTheWindow() {
        val p = Fixtures.propagator("ISS_LIKE")
        val madrid = Fixtures.observer("MADRID")
        val from = p.elements.epoch.plusSeconds(1234)
        for ((asked, used) in listOf(0.0 to 1.0, -5.0 to 1.0, 1.0 to 1.0, 30.5 to 30.5, 72.0 to 72.0, 500.0 to 72.0, Double.NaN to 48.0, Double.POSITIVE_INFINITY to 48.0)) {
            val r = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(windowHours = asked, maxPasses = 500)))
            assertEquals("windowHours $asked", from.plusMillis(Math.round(used * 3_600_000.0)), r.windowEnd)
            assertFalse(r.truncated)
            assertTrue(r.propagations in 1..200_000)
            var previousEnd = r.windowStart
            for (pass in r.passes) {
                val start = pass.rise?.at ?: r.windowStart
                val end = pass.set?.at ?: r.windowEnd
                assertTrue(!start.isBefore(previousEnd) && end.isAfter(start) && !end.isAfter(r.windowEnd))
                assertTrue(!pass.culmination.at.isBefore(start) && !pass.culmination.at.isAfter(end))
                for (iv in pass.sunlitIntervals + pass.visibleIntervals) {
                    assertTrue(!iv.start.isBefore(start) && !iv.end.isAfter(end) && iv.end.isAfter(iv.start))
                }
                previousEnd = end
            }
        }
    }

    // ---- always / never ----------------------------------------------------------------------------

    @Test
    fun aGeostationarySatelliteIsAlwaysAboveOrNeverAbove() {
        val p = Fixtures.propagator("GEO_28626")
        val from = p.elements.epoch.plusSeconds(3600)
        val below = (StateCalculator.compute(p, from, null) as ObjectStateResult.Ok).state.subPoint
        assertEquals(0.0, below.latitudeDeg, 0.1)
        assertEquals(35786.0, below.heightKm, 30.0)

        val under = Geodetic(30.0, below.longitudeDeg + 20.0, 0.1)
        val r = passes(PassPredictor.search(p, under, from, PassSearchConfig(windowHours = 48.0)))
        assertTrue(r.alwaysAboveHorizon)
        assertFalse(r.neverAboveHorizon)
        assertFalse(r.truncated)
        assertEquals(1, r.passes.size)
        val pass = r.passes[0]
        assertNull(pass.rise)
        assertNull(pass.set)
        assertTrue(pass.inProgressAtStart && pass.continuesPastWindow)
        assertTrue("elevation ${pass.culmination.elevationDeg}", pass.culmination.elevationDeg in 40.0..55.0)
        assertTrue(pass.culmination.rangeKm in 36000.0..40000.0)
        assertEquals(EpochSpan.FRESH, r.span)
        // it barely moves: the whole 48 h stay within a fraction of a degree
        for (h in 0..48 step 6) {
            assertEquals(pass.culmination.elevationDeg, elevation(p, under, from.plusSeconds(h * 3600L)), 0.05)
        }
        // coarse step 600 s (289 samples) plus the 60 s grid that describes the 48 h "pass": a few thousand
        assertTrue("propagations ${r.propagations}", r.propagations < 4000)

        val farSide = Geodetic(-30.0, below.longitudeDeg + 180.0, 0.0)
        val n = passes(PassPredictor.search(p, farSide, from, PassSearchConfig(windowHours = 48.0)))
        assertTrue(n.neverAboveHorizon)
        assertFalse(n.alwaysAboveHorizon)
        assertTrue(n.passes.isEmpty())
        assertFalse(n.truncated)
    }

    @Test
    fun anEquatorialLowOrbitNeverRisesAtEightyDegreesNorth() {
        val p = Fixtures.propagator(Fixtures.syntheticLeo(inclinationDeg = 5.0))
        val r = passes(PassPredictor.search(p, Geodetic(80.0, 15.0, 0.0), p.elements.epoch, PassSearchConfig(windowHours = 72.0)))
        assertTrue(r.neverAboveHorizon)
        assertTrue(r.passes.isEmpty())
        assertFalse(r.alwaysAboveHorizon || r.truncated)
        assertEquals(p.elements.epoch.plusSeconds(72 * 3600), r.windowEnd)
        // ... while from the equator it passes many times a day
        val equator = passes(PassPredictor.search(p, Geodetic(0.0, 15.0, 0.0), p.elements.epoch, PassSearchConfig(windowHours = 24.0, maxPasses = 100)))
        assertTrue(equator.passes.size >= 10)
        assertFalse(equator.neverAboveHorizon)
    }

    // ---- grazing passes ----------------------------------------------------------------------------

    @Test
    fun grazingPassesShorterThanTheSamplingStepAreFound() {
        val rows = TestSupport.csv("reference/passes.csv").filter { it["variant"] == "m" && it["sat"] == "ISS_LIKE" && it["obs"] == "MADRID" }
        val p = Fixtures.propagator("ISS_LIKE")
        val madrid = Fixtures.observer("MADRID")
        val base = Fixtures.instant(rows.first().getValue("window_start_utc"))
        val low = rows[4] // maximum elevation 1.2 deg from Madrid
        assertTrue(low.getValue("culm_el_deg").toDouble() < 2.0)
        val tCulm = low.getValue("culm_s").toDouble()
        val scanFrom = base.plusNanos(Math.round((tCulm - 400.0) * 1.0e9))

        fun peak(lat: Double): Double {
            val o = Geodetic(lat, madrid.longitudeDeg, madrid.heightKm)
            var best = -90.0
            for (i in 0..1600) best = max(best, elevation(p, o, scanFrom.plusMillis(i * 500L)))
            return best
        }
        // walk the observer along the meridian, away from the track, until the pass no longer clears the horizon
        val away = if (peak(madrid.latitudeDeg - 1.0) < peak(madrid.latitudeDeg)) -1.0 else 1.0
        var farLat = madrid.latitudeDeg
        while (peak(farLat) > -0.3) farLat += away * 0.25
        fun latitudeForPeak(target: Double): Double {
            var inside = madrid.latitudeDeg
            var outside = farLat
            repeat(40) {
                val mid = 0.5 * (inside + outside)
                if (peak(mid) > target) inside = mid else outside = mid
            }
            return 0.5 * (inside + outside)
        }

        val stepS = 5550.0 / 120.0 // the coarse step for this orbit is about 46 s
        var found = 0
        var shortest = Double.MAX_VALUE
        var maxDt = 0.0
        for (target in doubleArrayOf(0.2, 0.05, 0.02, 0.005, 0.001)) {
            val o = Geodetic(latitudeForPeak(target), madrid.longitudeDeg, madrid.heightKm)
            val truth = bruteForce(p, o, scanFrom, 800.0, 0.0, 0.25)
            assertEquals("one grazing pass at peak $target deg", 1, truth.size)
            val duration = truth[0].end!! - truth[0].start!!
            shortest = minOf(shortest, duration)
            // every phase of the sampling grid relative to the pass
            for (shift in longArrayOf(0, 7, 13, 23, 31, 41, 45)) {
                val from = scanFrom.minusSeconds(1200 + shift)
                val r = passes(PassPredictor.search(p, o, from, PassSearchConfig(windowHours = 1.0)))
                val near = r.passes.filter { it.rise != null && abs(seconds(scanFrom, it.rise.at) - truth[0].start!!) < 60.0 }
                assertEquals("peak $target deg (${"%.1f".format(duration)} s long), grid shift $shift s: pass not found", 1, near.size)
                val pass = near[0]
                found++
                maxDt = maxOf(maxDt, abs(seconds(scanFrom, pass.rise!!.at) - truth[0].start!!), abs(seconds(scanFrom, pass.set!!.at) - truth[0].end!!))
                assertEquals(target, pass.culmination.elevationDeg, 2.0e-3)
                assertTrue(pass.culmination.elevationDeg > 0.0)
                assertTrue(seconds(pass.rise.at, pass.set.at) > 0.0)
            }
            if (target <= 0.02) assertTrue("a ${"%.1f".format(duration)} s pass must be shorter than the grid step", duration < stepS)
        }
        // just below the horizon: no pass, whatever the grid phase
        for (target in doubleArrayOf(-0.001, -0.02, -0.2)) {
            val o = Geodetic(latitudeForPeak(target), madrid.longitudeDeg, madrid.heightKm)
            assertTrue(bruteForce(p, o, scanFrom, 800.0, 0.0, 0.25).isEmpty())
            for (shift in longArrayOf(0, 13, 31)) {
                val from = scanFrom.minusSeconds(1200 + shift)
                val r = passes(PassPredictor.search(p, o, from, PassSearchConfig(windowHours = 1.0)))
                assertTrue(r.passes.none { abs(seconds(scanFrom, it.culmination.at) - 400.0) < 300.0 })
            }
        }
        TestSupport.report(section, "grazing passes (peak elevation 0.2, 0.05, 0.02, 0.005, 0.001 deg; shortest %.1f s, coarse step %.0f s): found in $found of 35 searches over 7 grid phases, max |d rise/set time| vs 0.25 s scan = %.3f s; peaks of -0.001, -0.02, -0.2 deg: no pass reported".format(shortest, stepS, maxDt))
        assertEquals(35, found)
        assertTrue("rise/set $maxDt s", maxDt <= 0.2)
    }

    @Test
    fun aShortStayAboveARaisedHorizonNearTheZenithIsFound() {
        // With a horizon of 80 deg an overhead pass stays "up" for a few seconds only, and the samples on
        // either side are tens of degrees lower: the case a "near the horizon" shortcut would miss.
        val rows = TestSupport.csv("reference/passes.csv").filter { it["variant"] == "m" && it["sat"] == "ISS_LIKE" && it["obs"] == "MADRID" }
        val p = Fixtures.propagator("ISS_LIKE")
        val madrid = Fixtures.observer("MADRID")
        val base = Fixtures.instant(rows.first().getValue("window_start_utc"))
        val high = rows.single { it.getValue("culm_el_deg").toDouble() > 80.0 }
        val tCulm = high.getValue("culm_s").toDouble()
        var searches = 0
        for (horizon in doubleArrayOf(60.0, 80.0, 83.0, 83.45)) {
            for (shift in longArrayOf(0, 11, 23, 37)) {
                val from = base.plusNanos(Math.round((tCulm - 1500.0 - shift) * 1.0e9))
                val truth = bruteForce(p, madrid, from, 3600.0, horizon, 0.1)
                assertEquals(1, truth.size)
                val r = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(windowHours = 1.0, horizonDeg = horizon)))
                assertEquals("horizon $horizon deg, shift $shift s", 1, r.passes.size)
                assertEquals(truth[0].start!!, seconds(from, r.passes[0].rise!!.at), 0.1)
                assertEquals(truth[0].end!!, seconds(from, r.passes[0].set!!.at), 0.1)
                assertEquals(high.getValue("culm_el_deg").toDouble(), r.passes[0].culmination.elevationDeg, 1.0e-3)
                searches++
            }
        }
        // above its maximum elevation: nothing
        val none = passes(PassPredictor.search(p, madrid, base.plusNanos(Math.round((tCulm - 1500.0) * 1.0e9)), PassSearchConfig(windowHours = 1.0, horizonDeg = 83.6)))
        assertTrue(none.neverAboveHorizon)
        assertEquals(16, searches)
    }

    // ---- limits --------------------------------------------------------------------------------------

    @Test
    fun cancellationIsPolledAndHonoured() {
        val p = Fixtures.propagator("ISS_LIKE")
        val madrid = Fixtures.observer("MADRID")
        val from = p.elements.epoch
        assertEquals(PassSearchResult.Cancelled, PassPredictor.search(p, madrid, from, PassSearchConfig(), isCancelled = { true }))
        for (allow in intArrayOf(1, 2, 5, 50, 200)) {
            var polls = 0
            val r = PassPredictor.search(p, madrid, from, PassSearchConfig()) { ++polls > allow }
            assertEquals("cancel after $allow polls", PassSearchResult.Cancelled, r)
            assertEquals(allow + 1, polls)
        }
        // a search that is never cancelled polls often: at least once per 16 propagations
        var polls = 0
        val full = passes(PassPredictor.search(p, madrid, from, PassSearchConfig()) { polls++; false })
        assertTrue("polls $polls for ${full.propagations} propagations", polls >= full.propagations / 16)
    }

    @Test
    fun thePropagationBudgetTruncatesTheSearchButKeepsWhatWasFound() {
        val p = Fixtures.propagator("ISS_LIKE")
        val madrid = Fixtures.observer("MADRID")
        val rows = TestSupport.csv("reference/passes.csv").filter { it["variant"] == "m" && it["sat"] == "ISS_LIKE" && it["obs"] == "MADRID" }
        val from = Fixtures.instant(rows.first().getValue("window_start_utc"))
        val full = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(maxPasses = 100)))
        assertFalse(full.truncated)
        assertNull(full.truncation)
        assertTrue(full.propagations < 20_000)
        val geo = Fixtures.propagator("GEO_28626")
        val geoRun = passes(PassPredictor.search(geo, madrid, geo.elements.epoch, PassSearchConfig()))
        var bestMs = Double.MAX_VALUE
        repeat(20) {
            val t0 = System.nanoTime()
            PassPredictor.search(p, madrid, from, PassSearchConfig(maxPasses = 100))
            bestMs = minOf(bestMs, (System.nanoTime() - t0) / 1.0e6)
        }
        TestSupport.report(
            section,
            "cost of a 48 h search: low orbit over Madrid ${full.propagations} SGP4 evaluations for ${full.passes.size} passes, best of 20 runs %.1f ms on the test JVM; ".format(bestMs) +
                "geostationary ${geoRun.propagations} evaluations; default budget ${PassSearchConfig().maxPropagations}",
        )
        var previousCount = -1
        for (budget in intArrayOf(1, 2, 3, 10, 100, 300, 700, 1500, 3000, full.propagations - 1)) {
            val r = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(maxPasses = 100, maxPropagations = budget)))
            assertTrue("budget $budget", r.truncated)
            assertEquals(PassTruncation.MAX_PROPAGATIONS, r.truncation)
            assertTrue(r.propagations <= budget)
            assertTrue(r.windowEnd.isBefore(full.windowEnd))
            assertFalse(r.windowEnd.isBefore(r.windowStart))
            assertFalse(r.alwaysAboveHorizon)
            // what is reported is exactly the beginning of the full answer, and complete up to windowEnd
            assertTrue(r.passes.size <= full.passes.size && r.passes.size >= previousCount)
            for ((i, pass) in r.passes.withIndex()) {
                if (pass.set != null) {
                    assertEquals(full.passes[i], pass)
                } else {
                    assertEquals(full.passes[i].rise, pass.rise)
                    assertTrue(pass.continuesPastWindow)
                }
            }
            val expected = full.passes.count { it.set != null && !it.set.at.isAfter(r.windowEnd) }
            assertTrue("budget $budget: ${r.passes.size} passes reported, $expected end before the reported window end", r.passes.count { it.set != null } == expected)
            previousCount = r.passes.size
        }
        assertTrue("larger budgets must find passes", previousCount >= full.passes.size - 2)
        // exactly enough: not truncated
        assertFalse(passes(PassPredictor.search(p, madrid, from, PassSearchConfig(maxPasses = 100, maxPropagations = full.propagations))).truncated)
        // non-positive budgets behave as 1
        assertTrue(passes(PassPredictor.search(p, madrid, from, PassSearchConfig(maxPropagations = 0))).truncated)
    }

    @Test
    fun thePassLimitTruncatesAfterTheLastReportedPass() {
        val p = Fixtures.propagator("ISS_LIKE")
        val madrid = Fixtures.observer("MADRID")
        val from = p.elements.epoch.plusSeconds(26000)
        val full = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(maxPasses = 100)))
        assertTrue(full.passes.size >= 10)
        for (limit in intArrayOf(1, 3, full.passes.size - 1)) {
            val r = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(maxPasses = limit)))
            assertTrue(r.truncated)
            assertEquals(PassTruncation.MAX_PASSES, r.truncation)
            assertEquals(full.passes.take(limit), r.passes)
            assertEquals(r.passes.last().set!!.at, r.windowEnd)
        }
        for (limit in intArrayOf(full.passes.size, full.passes.size + 1)) {
            val r = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(maxPasses = limit)))
            assertFalse("a limit that is not exceeded does not truncate", r.truncated)
            assertEquals(full.passes, r.passes)
        }
        assertEquals(1, passes(PassPredictor.search(p, madrid, from, PassSearchConfig(maxPasses = 0))).passes.size)
    }

    @Test
    fun searchesOutsideThePropagationBoundsAreRefusedOrClipped() {
        val p = Fixtures.propagator("ISS_LIKE")
        val madrid = Fixtures.observer("MADRID")
        val epoch = p.elements.epoch
        // start beyond the STALE limit, either side of the epoch: refused
        for (from in listOf(epoch.plus(Duration.ofDays(14)).plusSeconds(1), epoch.plus(Duration.ofDays(40)), epoch.minus(Duration.ofDays(14)).minusSeconds(1))) {
            val r = PassPredictor.search(p, madrid, from)
            assertTrue("$from: $r", r is PassSearchResult.Failed)
            r as PassSearchResult.Failed
            assertEquals(EpochSpan.UNSUPPORTED, r.span)
            assertNull(r.error)
            assertTrue(r.reason.isNotBlank())
        }
        // start inside, end outside: clipped at the limit and flagged
        val from = epoch.plus(Duration.ofDays(13)).plusSeconds(12 * 3600)
        val clipped = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(windowHours = 48.0, maxPasses = 100)))
        assertTrue(clipped.truncated)
        assertEquals(PassTruncation.BOUNDS_CLIPPED, clipped.truncation)
        assertEquals(epoch.plus(Duration.ofDays(14)), clipped.windowEnd)
        assertEquals(EpochSpan.STALE, clipped.span)
        assertTrue(clipped.passes.all { (it.set?.at ?: clipped.windowEnd) <= clipped.windowEnd })
        // the clipped search equals an unclipped 12 h search
        val twelve = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(windowHours = 12.0, maxPasses = 100)))
        assertFalse(twelve.truncated)
        assertEquals(twelve.passes, clipped.passes)
        assertEquals(twelve.neverAboveHorizon, clipped.neverAboveHorizon)
        // exactly at the limit: nothing left to search, still a typed, truncated answer
        val atLimit = passes(PassPredictor.search(p, madrid, epoch.plus(Duration.ofDays(14))))
        assertTrue(atLimit.truncated && atLimit.passes.isEmpty())
        assertEquals(atLimit.windowStart, atLimit.windowEnd)
        assertFalse(atLimit.neverAboveHorizon) // nothing was searched, so nothing is claimed
        // the freshness of the far end of the window is reported
        assertEquals(EpochSpan.FRESH, passes(PassPredictor.search(p, madrid, epoch, PassSearchConfig(windowHours = 48.0))).span)
        assertEquals(EpochSpan.AGING, passes(PassPredictor.search(p, madrid, epoch.plus(Duration.ofDays(2)), PassSearchConfig(windowHours = 48.0))).span)
        assertEquals(EpochSpan.STALE, passes(PassPredictor.search(p, madrid, epoch.minus(Duration.ofDays(9)), PassSearchConfig(windowHours = 48.0))).span)
        // deep space: 60 days
        val geo = Fixtures.propagator("GEO_28626")
        assertTrue(PassPredictor.search(geo, madrid, geo.elements.epoch.plus(Duration.ofDays(59))) is PassSearchResult.Passes)
        assertTrue(PassPredictor.search(geo, madrid, geo.elements.epoch.plus(Duration.ofDays(61))) is PassSearchResult.Failed)
    }

    @Test
    fun anObjectThatDecaysInsideTheWindowTruncatesTheSearch() {
        // verification case 28872: in orbit at the epoch, below the surface of the SGP4 Earth before minute 55
        val p = Fixtures.propagator(VerificationCases.toOmm(VerificationCases.bySatnum(28872)))
        val epoch = p.elements.epoch
        val sub = (StateCalculator.compute(p, epoch.plusSeconds(600), null) as ObjectStateResult.Ok).state.subPoint
        for (observer in listOf(Geodetic(sub.latitudeDeg, sub.longitudeDeg, 0.0), Fixtures.observer("MADRID"), Fixtures.observer("SYDNEY"))) {
            val r = passes(PassPredictor.search(p, observer, epoch, PassSearchConfig(windowHours = 6.0)))
            assertTrue(r.truncated)
            assertEquals(PassTruncation.PROPAGATION_ERROR, r.truncation)
            assertEquals(Sgp4Error.DECAYED, r.propagationError)
            assertTrue(r.windowEnd.isBefore(epoch.plusSeconds(55 * 60)))
            assertFalse(r.alwaysAboveHorizon)
            for (pass in r.passes) {
                assertTrue(pass.culmination.elevationDeg.isFinite() && pass.culmination.rangeKm.isFinite())
            }
        }
        // the observer under the track at minute 10 does see it before it is gone
        val under = passes(PassPredictor.search(p, Geodetic(sub.latitudeDeg, sub.longitudeDeg, 0.0), epoch, PassSearchConfig(windowHours = 6.0)))
        assertEquals(1, under.passes.size)
        assertTrue(under.passes[0].culmination.elevationDeg > 80.0)
        // a window that starts after the decay cannot be searched at all
        val after = PassPredictor.search(p, Fixtures.observer("MADRID"), epoch.plusSeconds(3600))
        assertTrue(after is PassSearchResult.Failed)
        assertEquals(Sgp4Error.DECAYED, (after as PassSearchResult.Failed).error)
        assertEquals(EpochSpan.FRESH, after.span)
    }

    @Test
    fun invalidInputIsRefused() {
        val p = Fixtures.propagator("ISS_LIKE")
        val from = p.elements.epoch
        val madrid = Fixtures.observer("MADRID")
        for (cfg in listOf(
            PassSearchConfig(horizonDeg = Double.NaN), PassSearchConfig(horizonDeg = 90.0), PassSearchConfig(horizonDeg = -90.0),
            PassSearchConfig(visibleMinElevationDeg = Double.NaN), PassSearchConfig(darkSunElevationDeg = Double.POSITIVE_INFINITY),
        )) {
            val r = PassPredictor.search(p, madrid, from, cfg)
            assertTrue("$cfg", r is PassSearchResult.Failed && r.error == null && r.span == null)
        }
        assertTrue(PassPredictor.search(p, Geodetic(123.0, 0.0, 0.0), from) is PassSearchResult.Failed)
    }

    // ---- invariances -------------------------------------------------------------------------------

    @Test
    fun resultsDoNotDependOnWhereTheWindowStartsOrOnTheTimeZone() {
        val p = Fixtures.propagator("POLAR_LEO")
        val sydney = Fixtures.observer("SYDNEY")
        val from = p.elements.epoch.plusSeconds(3600)
        val reference = passes(PassPredictor.search(p, sydney, from, PassSearchConfig(windowHours = 36.0, maxPasses = 100)))
        assertTrue(reference.passes.size >= 6)
        var maxDt = 0.0
        var compared = 0
        for (shift in doubleArrayOf(0.5, 17.3, 1234.5, 20000.0)) {
            val shifted = passes(PassPredictor.search(p, sydney, from.plusNanos(Math.round(shift * 1.0e9)), PassSearchConfig(windowHours = 24.0, maxPasses = 100)))
            for (pass in shifted.passes.filter { it.rise != null && it.set != null }) {
                val twin = reference.passes.single { it.rise != null && abs(seconds(it.rise.at, pass.rise!!.at)) < 30.0 }
                maxDt = maxOf(maxDt, abs(seconds(twin.rise!!.at, pass.rise!!.at)), abs(seconds(twin.set!!.at, pass.set!!.at)))
                assertEquals(twin.culmination.elevationDeg, pass.culmination.elevationDeg, 1.0e-5)
                assertEquals(twin.visibility, pass.visibility)
                compared++
            }
        }
        assertTrue(compared >= 12)
        assertTrue("shifted windows disagree by $maxDt s", maxDt <= 0.1)
        TestSupport.report(section, "same passes from 4 shifted window starts: $compared comparisons, max |d rise/set time| = %.3f s".format(maxDt))

        val saved = TimeZone.getDefault()
        try {
            for (zone in listOf("Pacific/Kiritimati", "Pacific/Pago_Pago", "Asia/Kolkata", "Europe/Madrid", "UTC")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                assertEquals("default time zone $zone", reference, PassPredictor.search(p, sydney, from, PassSearchConfig(windowHours = 36.0, maxPasses = 100)))
            }
        } finally {
            TimeZone.setDefault(saved)
        }
    }

    // ---- visibility --------------------------------------------------------------------------------

    @Test
    fun sunlitAndVisibleIntervalsAreWhatTheStateApiSays() {
        val seen = HashMap<PassVisibility, Int>()
        var intervals = 0
        var checkedEdges = 0
        for ((sat, obs) in listOf("ISS_LIKE" to "MADRID", "POLAR_LEO" to "SYDNEY", "LEO_06251" to "MADRID", "ISS_LIKE" to "EQUATOR_QUITO", "POLAR_LEO" to "NORTH_POLE_89_9")) {
            val p = Fixtures.propagator(sat)
            val observer = Fixtures.observer(obs)
            val cfg = PassSearchConfig(windowHours = 72.0, maxPasses = 200)
            val r = passes(PassPredictor.search(p, observer, p.elements.epoch, cfg))
            for (pass in r.passes) {
                seen.merge(pass.visibility, 1, Int::plus)
                val start = pass.rise?.at ?: r.windowStart
                val end = pass.set?.at ?: r.windowEnd

                fun sunlit(at: Instant): Boolean {
                    val s = p.propagate(at) as StateResult.Ok
                    return Shadow.sunCentreMarginRad(s.positionTemeKm, SunModel.positionEciKm(at))!! >= 0.0
                }
                fun visible(at: Instant): Boolean =
                    sunlit(at) && SkyDarkness.sunElevationDeg(observer, at) <= cfg.darkSunElevationDeg && elevation(p, observer, at) >= cfg.visibleMinElevationDeg

                // sample the pass every 2 s: inside the reported intervals the condition holds, outside it does not
                // (samples within 0.5 s of an interval edge are not judged)
                fun check(reported: List<IlluminatedInterval>, truth: (Instant) -> Boolean, what: String) {
                    var t = start.plusSeconds(1)
                    while (t.isBefore(end)) {
                        val nearEdge = reported.any { abs(seconds(it.start, t)) < 0.5 || abs(seconds(it.end, t)) < 0.5 }
                        if (!nearEdge) {
                            val inside = reported.any { !t.isBefore(it.start) && !t.isAfter(it.end) }
                            assertEquals("$sat/$obs $what at $t", truth(t), inside)
                        }
                        t = t.plusSeconds(2)
                    }
                    for (iv in reported) {
                        intervals++
                        // an edge that is not the pass edge is a real transition: the condition flips across it
                        for (edge in listOf(iv.start, iv.end)) {
                            if (abs(seconds(edge, start)) > 1.0 && abs(seconds(edge, end)) > 1.0) {
                                assertTrue("$sat/$obs $what edge $edge", truth(edge.minusMillis(300)) != truth(edge.plusMillis(300)))
                                checkedEdges++
                            }
                        }
                    }
                }
                check(pass.sunlitIntervals, ::sunlit, "sunlit")
                check(pass.visibleIntervals, ::visible, "visible")

                // the label follows from the intervals
                when (pass.visibility) {
                    PassVisibility.LIKELY_VISIBLE -> assertTrue(pass.visibleIntervals.isNotEmpty())
                    PassVisibility.NOT_SUNLIT -> assertTrue(pass.sunlitIntervals.isEmpty() && pass.visibleIntervals.isEmpty())
                    PassVisibility.SKY_TOO_BRIGHT, PassVisibility.LOW_ONLY -> assertTrue(pass.sunlitIntervals.isNotEmpty() && pass.visibleIntervals.isEmpty())
                    PassVisibility.UNKNOWN -> throw AssertionError("unknown visibility for a healthy orbit")
                }
            }
        }
        TestSupport.report(section, "visibility of ${seen.values.sum()} passes (5 sat/observer pairs, 72 h): $seen; $intervals sunlit/visible intervals checked against the state API every 2 s, $checkedEdges interior interval edges confirmed as transitions")
        for (kind in listOf(PassVisibility.LIKELY_VISIBLE, PassVisibility.NOT_SUNLIT, PassVisibility.SKY_TOO_BRIGHT)) {
            assertTrue("no $kind pass among $seen", seen.getOrDefault(kind, 0) > 0)
        }
        assertNotNull(seen)
        assertTrue(checkedEdges >= 10)
    }

    @Test
    fun visibilityThresholdsAreConfigurable() {
        val p = Fixtures.propagator("ISS_LIKE")
        val madrid = Fixtures.observer("MADRID")
        val from = p.elements.epoch
        val normal = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(windowHours = 72.0, maxPasses = 200)))
        // the sky never counts as dark: nothing can be visible
        val neverDark = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(windowHours = 72.0, maxPasses = 200, darkSunElevationDeg = -89.0)))
        assertTrue(neverDark.passes.all { it.visibleIntervals.isEmpty() && it.visibility != PassVisibility.LIKELY_VISIBLE })
        // the sky always counts as dark and any elevation will do: every sunlit pass is visible while sunlit
        val alwaysDark = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(windowHours = 72.0, maxPasses = 200, darkSunElevationDeg = 89.0, visibleMinElevationDeg = -5.0)))
        for (pass in alwaysDark.passes) {
            assertEquals(pass.sunlitIntervals, pass.visibleIntervals)
            assertTrue(pass.visibility == PassVisibility.LIKELY_VISIBLE || pass.visibility == PassVisibility.NOT_SUNLIT)
        }
        // an unreachable visible elevation: sunlit-and-dark passes become LOW_ONLY
        val high = passes(PassPredictor.search(p, madrid, from, PassSearchConfig(windowHours = 72.0, maxPasses = 200, visibleMinElevationDeg = 89.9)))
        assertEquals(
            normal.passes.count { it.visibility == PassVisibility.LIKELY_VISIBLE || it.visibility == PassVisibility.LOW_ONLY },
            high.passes.count { it.visibility == PassVisibility.LOW_ONLY },
        )
        // the geometry of the passes does not depend on the visibility settings
        assertEquals(normal.passes.map { it.rise to it.set }, neverDark.passes.map { it.rise to it.set })
        assertEquals(normal.passes.map { it.culmination }, high.passes.map { it.culmination })
    }
}
