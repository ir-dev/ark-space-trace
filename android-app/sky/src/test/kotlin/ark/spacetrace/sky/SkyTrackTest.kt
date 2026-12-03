package ark.spacetrace.sky

import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.orbit.ObjectStateResult
import ark.spacetrace.orbit.OrbitFamily
import ark.spacetrace.orbit.Pass
import ark.spacetrace.orbit.PassSearchResult
import ark.spacetrace.orbit.PropagationBounds
import ark.spacetrace.orbit.StateCalculator
import ark.spacetrace.pose.Angles
import ark.spacetrace.pose.ViewPort
import ark.spacetrace.pose.VirtualCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs

class SkyTrackTest {
    private val engine = Demo.engine
    private val t0 = Demo.generatedAt

    /** The same catalogue with the path refinement switched off: tracks are then the plain time grid. */
    private val plainEngine = SkyEngine(Demo.objects, SkyConfig(trackMaxSeparationDeg = 0.0))

    private fun passesOf(id: Long, city: Geodetic, hours: Double = 48.0): List<Pass> =
        (engine.passes(id, city, t0, hours) as PassSearchResult.Passes).passes

    /** Passes with a rise and a set that last at least [minSeconds]. */
    private fun wholePasses(id: Long, city: Geodetic, minSeconds: Double = 420.0): List<Pass> =
        passesOf(id, city).filter { it.rise != null && it.set != null && secondsBetween(it.rise!!.at, it.set!!.at) >= minSeconds }

    private fun assertSamePass(expected: Pass, actual: Pass) {
        // the two searches start at different times, so each root is bracketed differently (0.05 s)
        assertTrue(abs(secondsBetween(expected.rise!!.at, actual.rise!!.at)) < 0.2)
        assertTrue(abs(secondsBetween(expected.set!!.at, actual.set!!.at)) < 0.2)
        assertTrue(abs(secondsBetween(expected.culmination.at, actual.culmination.at)) < 0.5)
        assertEquals(expected.culmination.elevationDeg, actual.culmination.elevationDeg, 1.0e-3)
        assertEquals(expected.visibility, actual.visibility)
    }

    private fun assertPath(track: PassTrack, horizonDeg: Double = 0.0) {
        val p = track.points
        assertTrue(p.size >= 2)
        for (i in 1 until p.size) assertTrue("time order at $i", p[i].at.isAfter(p[i - 1].at))
        // the ends are the located horizon crossings (to 0.05 s); everything between is above the horizon
        for (i in 1 until p.size - 1) assertTrue("interior point $i at ${p[i].elevationDeg}", p[i].elevationDeg > horizonDeg)
        assertTrue(p.first().elevationDeg > horizonDeg - 0.05 && p.last().elevationDeg > horizonDeg - 0.05)
        for (q in p) assertTrue(q.azimuthDeg >= 0.0 && q.azimuthDeg < 360.0 && q.elevationDeg.isFinite())
    }

    // ---------------------------------------------------------------- track

    @Test
    fun `track samples both ends and every step in between`() {
        val from = t0
        val to = t0.plusSeconds(95)
        val points = plainEngine.track(Demo.ISS, Cities.LONDON, from, to, 20.0)
        assertEquals(listOf(0L, 20L, 40L, 60L, 80L, 95L), points.map { it.at.epochSecond - from.epochSecond })
        // each sample is the snapshot's direction and sunlit flag at that instant
        for (p in points) {
            val s = engine.snapshot(p.at, Cities.LONDON, listOf(Demo.ISS)).objects.single()
            assertEquals(s.azimuthDeg, p.azimuthDeg, 0.0)
            assertEquals(s.elevationDeg, p.elevationDeg, 0.0)
            assertEquals(s.sunlit, p.sunlit)
        }
        assertEquals(1, engine.track(Demo.ISS, Cities.LONDON, from, from).size)
        assertEquals(listOf(0L, 100L), plainEngine.track(Demo.ISS, Cities.LONDON, from, from.plusSeconds(100), 100.0).map { it.at.epochSecond - from.epochSecond })
    }

    @Test
    fun `track refuses unusable requests with an empty list`() {
        assertTrue(engine.track(-1L, Cities.LONDON, t0, t0.plusSeconds(60)).isEmpty())
        assertTrue(engine.track(Demo.ISS, Cities.LONDON, t0.plusSeconds(60), t0).isEmpty())
        for (step in listOf(0.0, -5.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertTrue(engine.track(Demo.ISS, Cities.LONDON, t0, t0.plusSeconds(60), step).isEmpty())
        }
        assertTrue(engine.track(Demo.ISS, Cities.LONDON, Instant.MIN, Instant.MAX, 1.0).size <= SkyEngine.MAX_TRACK_POINTS)
    }

    @Test
    fun `a long interval is sampled more coarsely, never with more than the cap`() {
        val from = t0
        val to = t0.plusSeconds(3 * 86400L)
        val grid = plainEngine.track(Demo.ISS, Cities.LONDON, from, to, 1.0)
        assertEquals(SkyEngine.MAX_TRACK_SAMPLES, grid.size)
        assertEquals(from, grid.first().at)
        assertEquals(to, grid.last().at)
        for (i in 1 until grid.size) assertEquals(180.0, secondsBetween(grid[i - 1].at, grid[i].at), 1.0e-6)
        // with refinement the list grows, but stays under the hard limit and in time order
        val refined = engine.track(Demo.ISS, Cities.LONDON, from, to, 1.0)
        assertTrue(refined.size > grid.size && refined.size <= SkyEngine.MAX_TRACK_POINTS)
        for (i in 1 until refined.size) assertTrue(refined[i].at.isAfter(refined[i - 1].at))
        assertEquals(to, refined.last().at)
    }

    @Test
    fun `samples outside the supported span are left out`() {
        val epoch = engine.elementEpoch(Demo.ISS)!!
        val end = epoch.plusSeconds(14 * 86400L)
        val points = plainEngine.track(Demo.ISS, Cities.LONDON, end.minusSeconds(300), end.plusSeconds(300), 60.0)
        assertEquals(listOf(-300L, -240L, -180L, -120L, -60L, 0L), points.map { it.at.epochSecond - end.epochSecond })
    }

    @Test
    fun `where the object crosses the sky fast, samples are added until neighbours are close`() {
        // stand right under the Chinese space station (about 385 km up): it passes through the zenith
        val p = Demo.propagator(Demo.CSS)
        val overhead = t0.plusSeconds(3 * 3600L)
        val sub = (StateCalculator.compute(p, overhead, null) as ObjectStateResult.Ok).state.subPoint
        val here = Geodetic(sub.latitudeDeg, sub.longitudeDeg, 0.0)
        assertTrue(engine.snapshot(overhead, here, listOf(Demo.CSS)).objects.single().elevationDeg > 89.9)

        fun largestStep(points: List<TrackPoint>) = (1 until points.size).maxOf {
            Angles.separationDeg(points[it - 1].azimuthDeg, points[it - 1].elevationDeg, points[it].azimuthDeg, points[it].elevationDeg)
        }
        val plain = plainEngine.passTrack(Demo.CSS, here, overhead)!!
        val refined = engine.passTrack(Demo.CSS, here, overhead)!!
        println("zenith pass of CSS: largest step ${largestStep(plain.points)} deg in ${plain.points.size} plain 10 s samples, ${largestStep(refined.points)} deg in ${refined.points.size} refined points")
        assertTrue(largestStep(plain.points) > 10.0)
        assertTrue(largestStep(refined.points) <= engine.config.trackMaxSeparationDeg)
        assertTrue(refined.points.map { it.at }.containsAll(plain.points.map { it.at }))
        assertPath(refined)

        // drawn with the default gap limit, the refined path is one line; the plain one is torn at the zenith
        val basis = VirtualCamera.basis(0.0, 90.0)
        val view = ViewPort(1000.0, 1000.0, 100.0)
        assertEquals(1, SkyChart.polyline(refined.points.map { it.azimuthDeg to it.elevationDeg }, basis, view).size)
        assertTrue(SkyChart.polyline(plain.points.map { it.azimuthDeg to it.elevationDeg }, basis, view).size > 1)
    }

    // ---------------------------------------------------------------- passTrack

    @Test
    fun `mid-pass, passTrack returns the pass in progress with its real rise`() {
        var checked = 0
        for (id in listOf(Demo.ISS, Demo.CSS, Demo.HST)) for (city in Cities.all) {
            for (pass in wholePasses(id, city).take(3)) {
                val at = pass.culmination.at.plusSeconds(20)
                val track = engine.passTrack(id, city, at)!!
                assertTrue(track.inProgress)
                assertSamePass(pass, track.pass)
                val rise = track.pass.rise!!.at
                val earliest = at.minusSeconds(180)
                assertEquals(if (rise.isAfter(earliest)) rise else earliest, track.points.first().at)
                assertFalse(track.points.first().at.isBefore(rise))
                assertFalse(track.points.first().at.isBefore(earliest))
                assertEquals(track.pass.set!!.at, track.points.last().at)
                assertPath(track)

                // without looking back, the path starts at the requested time
                val noBack = engine.passTrack(id, city, at, backMinutes = 0.0)!!
                assertEquals(at, noBack.points.first().at)
                assertSamePass(pass, noBack.pass)
                // a long look-back never starts before the rise
                val longBack = engine.passTrack(id, city, at, backMinutes = 60.0)!!
                assertEquals(longBack.pass.rise!!.at, longBack.points.first().at)
                checked++
            }
        }
        assertTrue(checked >= 20)
    }

    @Test
    fun `between passes, passTrack returns the next pass from its rise to its set`() {
        var checked = 0
        for (id in listOf(Demo.ISS, Demo.CSS, Demo.HST)) for (city in Cities.all) {
            val passes = passesOf(id, city)
            for (i in 0 until passes.size - 1) {
                val current = passes[i]
                val next = passes[i + 1]
                if (current.set == null || next.rise == null || next.set == null) continue
                if (secondsBetween(next.rise!!.at, next.set!!.at) < 60.0) continue
                // five seconds after one pass has set, and ten minutes before the next rises
                for (at in listOf(current.set!!.at.plusSeconds(5), next.rise!!.at.minusSeconds(600))) {
                    if (!at.isAfter(current.set!!.at)) continue
                    val track = engine.passTrack(id, city, at)!!
                    assertFalse(track.inProgress)
                    assertSamePass(next, track.pass)
                    assertEquals(track.pass.rise!!.at, track.points.first().at)
                    assertEquals(track.pass.set!!.at, track.points.last().at)
                    assertTrue(track.points.first().at.isAfter(at))
                    assertPath(track)
                    checked++
                }
            }
        }
        assertTrue(checked >= 40)
    }

    @Test
    fun `passTrack honours the search window, the config horizon and cancellation`() {
        val pass = wholePasses(Demo.ISS, Cities.LONDON).first()
        val after = pass.set!!.at.plusSeconds(5)
        val next = engine.passTrack(Demo.ISS, Cities.LONDON, after)!!
        val wait = secondsBetween(after, next.pass.rise!!.at)
        assertTrue(wait > 600.0)
        // the next pass begins later than the caller is willing to look
        assertNull(engine.passTrack(Demo.ISS, Cities.LONDON, after, searchHours = (wait - 60.0) / 3600.0))
        assertNotNull(engine.passTrack(Demo.ISS, Cities.LONDON, after, searchHours = (wait + 60.0) / 3600.0))

        assertNull(engine.passTrack(-1L, Cities.LONDON, after))
        assertNull(engine.passTrack(Demo.ISS, Cities.LONDON, after, isCancelled = { true }))
        assertNull(engine.passTrack(Demo.ISS, Cities.LONDON, t0.plusSeconds(86400L * 30)))
        assertNull(engine.passTrack(Demo.ISS, Cities.LONDON, t0.minusSeconds(86400L * 30)))
        for (bad in listOf(0.0, -1.0, Double.NaN)) {
            assertNull(engine.passTrack(Demo.ISS, Cities.LONDON, after, searchHours = bad))
            assertNull(engine.passTrack(Demo.ISS, Cities.LONDON, after, stepSeconds = bad))
        }
        assertNull(engine.passTrack(Demo.ISS, Cities.LONDON, after, backMinutes = -1.0))

        // a 10 degree horizon: the path stays above it and the pass is shorter
        val raised = SkyEngine(listOf(Demo.byId.getValue(Demo.ISS)), SkyConfig(horizonDeg = 10.0))
        val high = wholePasses(Demo.ISS, Cities.LONDON).first { it.culmination.elevationDeg > 30.0 }
        val track = raised.passTrack(Demo.ISS, Cities.LONDON, high.culmination.at)!!
        assertPath(track, horizonDeg = 10.0)
        assertTrue(track.pass.rise!!.at.isAfter(high.rise!!.at) && track.pass.set!!.at.isBefore(high.set!!.at))
        assertEquals(10.0, track.pass.rise!!.elevationDeg, 0.02)
    }

    @Test
    fun `a search window shorter than an hour holds even where there is no look-back`() {
        // At the first instant the elements support, the search cannot start earlier, and
        // PassPredictor never searches less than an hour: a pass that begins after the caller's own,
        // shorter window must still not be returned.
        var checked = 0
        for (id in Demo.brightIds) for (city in Cities.all) {
            val first = PropagationBounds.supportedRange(Demo.propagator(id).elements)!!.first
            val withinTheHour = engine.passTrack(id, city, first, searchHours = 1.0) ?: continue
            val rise = withinTheHour.pass.rise?.at ?: continue
            val wait = secondsBetween(first, rise)
            if (wait < 600.0) continue
            assertFalse(withinTheHour.inProgress)
            assertNull("$id: a pass ${wait} s away", engine.passTrack(id, city, first, searchHours = (wait - 120.0) / 3600.0))
            assertNotNull(engine.passTrack(id, city, first, searchHours = (wait + 120.0) / 3600.0))
            checked++
        }
        assertTrue("only $checked cases", checked >= 3)
    }

    @Test
    fun `a geostationary satellite is one pass without rise or set, drawn within the cap`() {
        val himawari8 = 40267L
        assertEquals(OrbitFamily.GEO, engine.orbitSummary(himawari8)!!.family)
        val track = engine.passTrack(himawari8, Cities.SYDNEY, t0)!!
        assertTrue(track.inProgress)
        assertNull(track.pass.rise)
        assertNull(track.pass.set)
        assertEquals(t0.minusSeconds(180), track.points.first().at)
        assertEquals(t0.plusSeconds(86400), track.points.last().at)
        assertTrue(track.points.size <= SkyEngine.MAX_TRACK_POINTS)
        // it hangs in one place: the whole day's path fits in a fraction of a degree
        val first = track.points.first()
        for (p in track.points) assertTrue(Angles.separationDeg(first.azimuthDeg, first.elevationDeg, p.azimuthDeg, p.elevationDeg) < 0.5)
        // from the far side of the Earth it never rises
        assertNull(engine.passTrack(himawari8, Cities.NEW_YORK, t0))
    }
}
