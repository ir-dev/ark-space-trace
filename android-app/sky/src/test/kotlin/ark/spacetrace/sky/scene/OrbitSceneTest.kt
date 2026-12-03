package ark.spacetrace.sky.scene

import ark.spacetrace.orbit.Earth
import ark.spacetrace.orbit.EpochSpan
import ark.spacetrace.orbit.Frames
import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.orbit.ObjectStateResult
import ark.spacetrace.orbit.OrbitFamily
import ark.spacetrace.orbit.StateCalculator
import ark.spacetrace.orbit.StateResult
import ark.spacetrace.orbit.SunModel
import ark.spacetrace.orbit.Vec3
import ark.spacetrace.sky.Cities
import ark.spacetrace.sky.Demo
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.max
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 3D scene's science: every number is compared with something that does not come from
 * `OrbitScene` itself: `StateCalculator`, `SkyEngine`, `Frames`, `SunModel`, the almanac, or a
 * brute-force count.
 */
class OrbitSceneTest {

    private val engine = Demo.engine
    private val scene = OrbitScene(engine)
    private val t0: Instant = Demo.generatedAt

    private fun index(id: Long): Int = scene.indexOf(id).also { assertTrue("object $id is in the scene", it >= 0) }

    // ------------------------------------------------------------------------------ the catalogue

    @Test
    fun `the scene holds every usable object once, in catalogue order`() {
        assertEquals(engine.ids.toList(), (0 until scene.size).map { scene.id(it) })
        for (i in 0 until scene.size) assertEquals(i, scene.indexOf(scene.id(i)))
        assertEquals(-1, scene.indexOf(-5L))
        assertEquals(429, scene.size)
    }

    // ------------------------------------------------------------------------------- positions

    @Test
    fun `positions and velocities are those of StateCalculator`() {
        var worstKm = 0.0
        var worstKmS = 0.0
        var compared = 0
        for (k in 0 until 12) {
            val at = t0.plusSeconds(977L * k - 3000L)
            val states = scene.states(at)!!
            assertEquals(at, states.at)
            assertEquals(Frames.gmstRad(at), states.gmstRad, 0.0)
            for (i in 0 until scene.size) {
                val ref = StateCalculator.compute(engine.propagator(scene.id(i))!!, at, null)
                if (ref !is ObjectStateResult.Ok) {
                    assertFalse(states.isOk(i))
                    continue
                }
                assertTrue(states.isOk(i))
                val p = states.position(i)!!
                val v = states.velocity(i)!!
                worstKm = max(worstKm, (p - ref.state.positionEcefKm).norm())
                worstKmS = max(worstKmS, (v - ref.state.velocityEcefKmS).norm())
                assertEquals(ref.state.span, states.spanOf(i))
                compared++
            }
        }
        println("states vs StateCalculator: $compared states, worst position difference %.3e km, velocity %.3e km/s".format(worstKm, worstKmS))
        assertTrue(compared > 5000)
        assertTrue("position $worstKm km", worstKm < 1.0e-9)
        assertTrue("velocity $worstKmS km/s", worstKmS < 1.0e-12)
    }

    @Test
    fun `distance from the centre, altitude and range agree with a SkyEngine snapshot`() {
        val at = t0.plusSeconds(1234)
        val states = scene.states(at)!!
        val snapshot = engine.snapshot(at, Cities.LONDON)
        val byId = snapshot.objects.associateBy { it.id }
        val london = Frames.geodeticToEcef(Cities.LONDON)
        assertEquals(states.okCount, byId.size)
        var worstAltitude = 0.0
        var worstRange = 0.0
        for (i in 0 until scene.size) {
            val sky = byId[scene.id(i)] ?: continue
            val p = states.position(i)!!
            val r = p.norm()
            // The ellipsoid's radius lies between the polar and the equatorial one, so
            // |r| - a <= altitude <= |r| - b for any direction.
            assertTrue(r - Earth.WGS84_A_KM <= sky.altitudeKm + 1.0e-6)
            assertTrue(sky.altitudeKm <= r - Earth.WGS84_B_KM + 1.0e-6)
            worstAltitude = max(worstAltitude, abs(Frames.ecefToGeodetic(p).heightKm - sky.altitudeKm))
            // the same Earth-fixed frame as the Sky screen: distance to the observing city
            worstRange = max(worstRange, abs((p - london).norm() - sky.rangeKm))
            val expectedLight = when (sky.sunlit) { true -> SceneStates.SUNLIT; false -> SceneStates.IN_SHADOW; null -> SceneStates.LIGHT_UNKNOWN }
            assertEquals(expectedLight, states.sunlit[i])
        }
        println("states vs SkyEngine.snapshot: worst altitude difference %.3e km, range %.3e km".format(worstAltitude, worstRange))
        assertTrue(worstAltitude < 1.0e-8)
        assertTrue(worstRange < 1.0e-8)
    }

    @Test
    fun `one object's fast path and its card agree with the batch`() {
        val at = t0.plusSeconds(4321)
        val states = scene.states(at)!!
        val out = DoubleArray(3)
        var checked = 0
        var missing = 0
        for (i in 0 until scene.size step 7) {
            val fast = scene.positionEcefKm(i, at, out)
            assertEquals("fast path for object $i (${scene.id(i)}), batch status ${states.status[i]}", states.isOk(i), fast)
            if (!fast) {
                // no position at this time (outside its supported span, or the model failed): the card has none either
                assertNull(states.position(i))
                assertNull(scene.objectState(scene.id(i), at))
                missing++
                continue
            }
            checked++
            val p = states.position(i)!!
            assertEquals(0.0, (Vec3(out[0], out[1], out[2]) - p).norm(), 1.0e-9)

            val card = scene.objectState(scene.id(i), at)!!
            assertEquals(0.0, (card.positionEcefKm - p).norm(), 1.0e-9)
            val sub = Frames.ecefToGeodetic(p)
            assertEquals(sub.latitudeDeg, card.subPoint.latitudeDeg, 1.0e-9)
            assertEquals(sub.longitudeDeg, card.subPoint.longitudeDeg, 1.0e-9)
            assertEquals(sub.heightKm, card.subPoint.heightKm, 1.0e-9)
            assertEquals(p.norm(), card.geocentricRadiusKm, 1.0e-9)
            val teme = engine.propagator(scene.id(i))!!.propagate(at) as StateResult.Ok
            assertEquals(teme.velocityTemeKmS.norm(), card.inertialSpeedKmS, 1.0e-12)
        }
        println("fast path vs batch at $at: $checked objects compared, $missing without a position in both")
        assertTrue(checked > 50)
        assertNull(scene.objectState(-1L, at))
    }

    // ---------------------------------------------------------------------------------- bounds

    @Test
    fun `objects outside the supported span get no position`() {
        val later = t0.plus(Duration.ofDays(20)) // past 14 days for near-Earth, inside 60 for deep-space
        val states = scene.states(later)!!
        var near = 0
        var deep = 0
        for (i in 0 until scene.size) {
            val unsupported = engine.span(scene.id(i), later) == EpochSpan.UNSUPPORTED
            assertEquals(unsupported, states.status[i] == SceneStates.OUT_OF_BOUNDS)
            if (states.status[i] != SceneStates.OK) {
                for (k in 0..2) {
                    assertEquals(0.0, states.positionEcefKm[3 * i + k], 0.0)
                    assertEquals(0.0, states.velocityEcefKmS[3 * i + k], 0.0)
                }
                assertNull(states.position(i))
                assertFalse(scene.positionEcefKm(i, later, DoubleArray(3)))
                assertNull(scene.objectState(scene.id(i), later))
            }
            if (unsupported) near++ else deep++
        }
        println("20 days after the snapshot: $near objects out of bounds, $deep still supported (deep-space), ${states.failedCount} failed")
        assertTrue(near > 300)
        assertTrue(deep > 30)
        assertEquals(near, states.outOfBoundsCount)
        assertEquals(scene.size, states.okCount + states.outOfBoundsCount + states.failedCount)

        val muchLater = scene.states(t0.plus(Duration.ofDays(70)))!!
        assertEquals(0, muchLater.okCount)
        assertEquals(scene.size, muchLater.outOfBoundsCount)
        val earlier = scene.states(t0.minus(Duration.ofDays(70)))!!
        assertEquals(0, earlier.okCount)

        // the fast path leaves the caller's numbers alone when it refuses
        val keep = doubleArrayOf(1.0, 2.0, 3.0)
        assertFalse(scene.positionEcefKm(index(Demo.ISS), t0.plus(Duration.ofDays(15)), keep))
        assertArrayEquals(doubleArrayOf(1.0, 2.0, 3.0), keep, 0.0)
    }

    @Test
    fun `no number in a batch is ever NaN or infinite`() {
        for (days in listOf(-70L, -13L, 0L, 13L, 20L, 59L, 70L)) {
            val s = scene.states(t0.plus(Duration.ofDays(days)))!!
            assertTrue(s.positionEcefKm.all { it.isFinite() } && s.velocityEcefKmS.all { it.isFinite() })
            assertTrue(s.sunDirectionEcef.isFinite())
            assertEquals(1.0, s.sunDirectionEcef.norm(), 1.0e-12)
        }
    }

    @Test
    fun `a cancelled batch stops and gives nothing`() {
        var asked = 0
        assertNull(scene.states(t0) { asked++; asked > 3 })
        assertTrue("asked every 32 objects, stopped at the fourth question", asked == 4)
    }

    @Test
    fun `the window around the snapshot is where at least half the catalogue is supported`() {
        val w = scene.supportedWindow(t0)!!
        println("supported window (at least half of ${scene.size} objects): ${w.from} .. ${w.to}")
        assertTrue(t0 in w)
        for (t in listOf(w.from, w.to, t0, w.from.plusSeconds(3600), w.to.minusSeconds(3600))) {
            assertTrue("$t", engine.supportedFraction(t) >= 0.5)
        }
        assertTrue(engine.supportedFraction(w.from.minusSeconds(2)) < 0.5)
        assertTrue(engine.supportedFraction(w.to.plusSeconds(2)) < 0.5)
        // every hour inside the window, by brute force
        var t = w.from
        while (t.isBefore(w.to)) {
            assertTrue("$t", engine.supportedFraction(t) >= 0.5)
            t = t.plusSeconds(3600)
        }
        assertNull(scene.supportedWindow(t0.plus(Duration.ofDays(100))))
        // a stricter share gives a window inside the looser one
        val strict = scene.supportedWindow(t0, 0.9)!!
        assertTrue(!strict.from.isBefore(w.from) && !strict.to.isAfter(w.to))
        assertTrue(engine.supportedFraction(strict.to) >= 0.9 && engine.supportedFraction(strict.to.plusSeconds(2)) < 0.9)
    }

    // ------------------------------------------------------------------------------------ Sun

    @Test
    fun `the subsolar point follows the seasons and the clock`() {
        // solstices and equinox of 2026 (UTC), from the almanac
        val december = OrbitScene.sun(Instant.parse("2026-12-21T20:50:00Z"))
        val june = OrbitScene.sun(Instant.parse("2026-06-21T08:25:00Z"))
        val march = OrbitScene.sun(Instant.parse("2026-03-20T14:46:00Z"))
        println("subsolar latitude: December solstice %.4f, June solstice %.4f, March equinox %.4f deg".format(december.subsolarLatitudeDeg, june.subsolarLatitudeDeg, march.subsolarLatitudeDeg))
        assertEquals(-23.436, december.subsolarLatitudeDeg, 0.02)
        assertEquals(23.436, june.subsolarLatitudeDeg, 0.02)
        assertEquals(0.0, march.subsolarLatitudeDeg, 0.05)

        // through a whole year it stays between the tropics and reaches both
        var lowest = 90.0
        var highest = -90.0
        var t = Instant.parse("2026-01-01T00:00:00Z")
        var worstNoon = 0.0
        repeat(365 * 4) {
            val sun = OrbitScene.sun(t)
            lowest = minOf(lowest, sun.subsolarLatitudeDeg)
            highest = maxOf(highest, sun.subsolarLatitudeDeg)
            assertTrue(abs(sun.subsolarLatitudeDeg) <= 23.45)
            assertEquals(1.0, sun.directionEcef.norm(), 1.0e-12)
            assertTrue(sun.distanceKm in 0.983 * Earth.AU_KM..1.017 * Earth.AU_KM)
            // mean solar time: the Sun is overhead 15 degrees further west every hour; the real Sun
            // runs up to about 16.5 minutes (4.1 degrees) ahead of or behind that
            val hours = (t.epochSecond % 86400) / 3600.0
            val mean = -15.0 * (hours - 12.0)
            val off = abs(SceneCamera.wrap180(sun.subsolarLongitudeDeg - mean))
            worstNoon = max(worstNoon, off)
            assertTrue("$t off by $off", off < 4.3)
            // and the Sun really is straight overhead there (an independent path: observer -> ENU)
            val elevation = SunModel.look(Geodetic(sun.subsolarLatitudeDeg, sun.subsolarLongitudeDeg, 0.0), t).elevationDeg
            assertTrue("$t elevation $elevation", elevation > 89.999)
            t = t.plusSeconds(6 * 3600)
        }
        assertTrue(lowest < -23.42 && highest > 23.42)
        assertTrue("the equation of time shows: $worstNoon", worstNoon > 3.9)

        // equation of time at its two extremes: +16 min 26 s on 3 November, -14 min 13 s on 11 February
        assertEquals(-4.108, OrbitScene.sun(Instant.parse("2026-11-03T12:00:00Z")).subsolarLongitudeDeg, 0.15)
        assertEquals(3.554, OrbitScene.sun(Instant.parse("2026-02-11T12:00:00Z")).subsolarLongitudeDeg, 0.15)
    }

    @Test
    fun `a batch carries the Sun of its instant`() {
        val at = t0.plusSeconds(500)
        val states = scene.states(at)!!
        assertEquals(0.0, (states.sunDirectionEcef - OrbitScene.sun(at).directionEcef).norm(), 1.0e-15)
        assertEquals(0.0, (states.sunDirectionEcef - Frames.temeToEcef(SunModel.positionEciKm(at), at).unit()).norm(), 1.0e-15)
    }

    // --------------------------------------------------------------------------- ground track

    private fun centralAngleDeg(a: GroundPoint, b: GroundPoint): Double {
        val va = SceneScaling.surfacePoint(a.latitudeDeg, a.longitudeDeg).unit()
        val vb = SceneScaling.surfacePoint(b.latitudeDeg, b.longitudeDeg).unit()
        return Math.toDegrees(acos((va dot vb).coerceIn(-1.0, 1.0)))
    }

    @Test
    fun `the station's ground track is continuous, spans one orbit each way and is cut at the dateline`() {
        val track = scene.groundTrack(Demo.ISS, t0)!!
        val periodSeconds = track.periodMinutes * 60.0
        assertEquals(engine.orbitSummary(Demo.ISS)!!.periodMinutes, track.periodMinutes, 1.0e-12)
        assertEquals(-periodSeconds, OrbitScene.secondsBetween(t0, track.from), 1.0e-3)
        assertEquals(periodSeconds, OrbitScene.secondsBetween(t0, track.to), 1.0e-3)

        val all = track.segments.flatten()
        assertTrue(all.size >= 361)
        for (k in 1 until all.size) assertFalse("time order at $k", all[k].at.isBefore(all[k - 1].at))

        // the object is over its own track at the centre time
        val here = scene.objectState(Demo.ISS, t0)!!.subPoint
        val centre = all.single { it.at == t0 }
        assertEquals(here.latitudeDeg, centre.latitudeDeg, 1.0e-9)
        assertEquals(here.longitudeDeg, centre.longitudeDeg, 1.0e-9)
        assertEquals(here.heightKm, centre.heightKm, 1.0e-9)

        // every point is the sub-point of the Earth-fixed position at its own time
        for (p in all.filter { abs(it.longitudeDeg) != 180.0 }.filterIndexed { k, _ -> k % 9 == 0 }) {
            val sub = Frames.ecefToGeodetic(scene.objectState(Demo.ISS, p.at)!!.positionEcefKm)
            assertEquals(sub.latitudeDeg, p.latitudeDeg, 1.0e-9)
            assertEquals(sub.longitudeDeg, p.longitudeDeg, 1.0e-9)
        }

        // it reaches the latitude of its inclination (51.6 deg; geodetic latitude is up to 0.2 deg more) and no further
        val inclination = scene.inclinationDeg(index(Demo.ISS))
        val reach = all.maxOf { abs(it.latitudeDeg) }
        assertTrue("reach $reach for inclination $inclination", reach in inclination - 0.5..inclination + 0.3)

        // continuity inside a segment: never further apart than the orbital motion allows
        // (360 deg per period, plus at most 8 % for the Earth turning the other way)
        var worst = 0.0
        for (segment in track.segments) {
            for (k in 1 until segment.size) {
                val dt = OrbitScene.secondsBetween(segment[k - 1].at, segment[k].at)
                val angle = centralAngleDeg(segment[k - 1], segment[k])
                assertTrue("step of $angle deg in $dt s", angle <= 360.0 / periodSeconds * dt * 1.08 + 1.0e-6)
                worst = max(worst, angle)
            }
        }
        assertTrue(worst < 2.2) // 180 samples per orbit: 2 deg apart

        // cuts: as many as the raw longitudes jump, each one on the 180th meridian, joined in 3D
        val raw = (0..360).map { scene.objectState(Demo.ISS, OrbitScene.plusSeconds(t0, -periodSeconds + 2.0 * periodSeconds * it / 360))!!.subPoint.longitudeDeg }
        val jumps = (1 until raw.size).count { abs(raw[it] - raw[it - 1]) > 180.0 }
        println("ISS ground track: ${all.size} points in ${track.segments.size} segments, $jumps dateline crossings, largest step %.3f deg, reaches %.2f deg".format(worst, reach))
        assertTrue(jumps in 1..3)
        assertEquals(jumps + 1, track.segments.size)
        for (k in 1 until track.segments.size) {
            val end = track.segments[k - 1].last()
            val start = track.segments[k].first()
            assertEquals(180.0, abs(end.longitudeDeg), 0.0)
            assertEquals(-end.longitudeDeg, start.longitudeDeg, 0.0)
            assertEquals(end.latitudeDeg, start.latitudeDeg, 0.0)
            assertEquals(end.at, start.at)
            // the ISS flies east: it leaves at +180 and comes back in at -180
            assertEquals(180.0, end.longitudeDeg, 0.0)
            // the cut lies between its neighbours
            val before = track.segments[k - 1][track.segments[k - 1].size - 2]
            val after = track.segments[k][1]
            assertTrue(end.latitudeDeg in minOf(before.latitudeDeg, after.latitudeDeg)..maxOf(before.latitudeDeg, after.latitudeDeg))
            assertTrue(before.longitudeDeg > 170.0 && after.longitudeDeg < -170.0)
            val gap = (SceneScaling.surfacePoint(end.latitudeDeg, end.longitudeDeg) - SceneScaling.surfacePoint(start.latitudeDeg, start.longitudeDeg)).norm()
            assertEquals(0.0, gap, 1.0e-12)
        }
        // no longitude jump is left inside any segment
        for (segment in track.segments) for (k in 1 until segment.size) assertTrue(abs(segment[k].longitudeDeg - segment[k - 1].longitudeDeg) <= 180.0)
    }

    @Test
    fun `cutting at the dateline, by hand`() {
        fun p(second: Long, lat: Double, lon: Double) = GroundPoint(Instant.ofEpochSecond(second), lat, lon, 400.0)
        // eastward: 170 -> -170 crosses +180 half-way
        val east = OrbitScene.splitAtDateline(listOf(p(0, 0.0, 160.0), p(10, 10.0, 170.0), p(20, 20.0, -170.0), p(30, 30.0, -160.0)))
        assertEquals(2, east.size)
        assertEquals(listOf(160.0, 170.0, 180.0), east[0].map { it.longitudeDeg })
        assertEquals(listOf(-180.0, -170.0, -160.0), east[1].map { it.longitudeDeg })
        assertEquals(15.0, east[0].last().latitudeDeg, 1.0e-12)
        assertEquals(15.0, east[1].first().latitudeDeg, 1.0e-12)
        assertEquals(Instant.ofEpochSecond(15), east[0].last().at)
        // westward: -175 -> 170 crosses -180 a quarter of the way (5 of 15 degrees)
        val west = OrbitScene.splitAtDateline(listOf(p(0, 0.0, -175.0), p(60, 30.0, 170.0)))
        assertEquals(2, west.size)
        assertEquals(-180.0, west[0].last().longitudeDeg, 0.0)
        assertEquals(180.0, west[1].first().longitudeDeg, 0.0)
        assertEquals(10.0, west[0].last().latitudeDeg, 1.0e-12)
        assertEquals(Instant.ofEpochSecond(20), west[1].first().at)
        // nothing to cut
        assertEquals(1, OrbitScene.splitAtDateline(listOf(p(0, 0.0, -10.0), p(1, 0.0, 10.0), p(2, 0.0, 179.0))).size)
        assertEquals(0, OrbitScene.splitAtDateline(emptyList()).size)
        assertEquals(1, OrbitScene.splitAtDateline(listOf(p(0, 1.0, 2.0))).single().size)
    }

    @Test
    fun `a geostationary satellite's ground track stays at one place`() {
        val himawari8 = 40267L // stands near 140.7 E
        assertEquals(OrbitFamily.GEO, scene.family(index(himawari8)))
        val track = scene.groundTrack(himawari8, t0)!!
        assertEquals(1, track.segments.size)
        val all = track.segments.single()
        val lons = all.map { it.longitudeDeg }
        val lats = all.map { it.latitudeDeg }
        println("Himawari-8 ground track over two days: longitude %.3f..%.3f, latitude %.3f..%.3f, height %.0f..%.0f km".format(lons.min(), lons.max(), lats.min(), lats.max(), all.minOf { it.heightKm }, all.maxOf { it.heightKm }))
        assertTrue(lons.max() - lons.min() < 0.3)
        assertTrue(lats.max() - lats.min() < 0.3)
        assertEquals(140.7, lons.average(), 0.3)
        assertTrue(all.all { it.heightKm in 35700.0..35900.0 })
        assertEquals(48.0 * 3600.0, OrbitScene.secondsBetween(track.from, track.to), 0.02 * 48 * 3600)
    }

    @Test
    fun `a long oval orbit gets extra points where it is fast`() {
        val arktika = 47719L // Molniya-type, eccentricity 0.73
        assertEquals(OrbitFamily.HEO, scene.family(index(arktika)))
        val track = scene.groundTrack(arktika, t0)!!
        val all = track.segments.flatten()
        assertTrue(all.size in 362..OrbitScene.MAX_TRACK_POINTS)
        var worst = 0.0
        for (segment in track.segments) for (k in 1 until segment.size) {
            val dt = OrbitScene.secondsBetween(segment[k - 1].at, segment[k].at)
            if (dt >= 2.0 * OrbitScene.MIN_REFINE_SECONDS) worst = max(worst, centralAngleDeg(segment[k - 1], segment[k]))
        }
        val path = scene.orbitPath(arktika, t0)!!
        var worstPath = 0.0
        for (k in 1 until path.size) {
            val a = Vec3(path.positionsTemeKm[3 * k - 3], path.positionsTemeKm[3 * k - 2], path.positionsTemeKm[3 * k - 1])
            val b = Vec3(path.positionsTemeKm[3 * k], path.positionsTemeKm[3 * k + 1], path.positionsTemeKm[3 * k + 2])
            worstPath = max(worstPath, OrbitScene.angleDeg(a, b))
        }
        println("Arktika-M 1: ground track ${all.size} points (largest step %.2f deg), orbit path ${path.size} points (largest step %.2f deg)".format(worst, worstPath))
        // sub-points also move with the turning Earth, so allow a little over the 5 deg limit there
        assertTrue(worst <= OrbitScene.MAX_TRACK_STEP_DEG + 0.05)
        assertTrue(worstPath <= OrbitScene.MAX_PATH_STEP_DEG + 1.0e-9)
        assertTrue(path.size > 181)
    }

    @Test
    fun `tracks and paths refuse what they cannot do`() {
        assertNull(scene.groundTrack(-1L, t0))
        assertNull(scene.orbitPath(-1L, t0))
        assertNull(scene.groundTrack(Demo.ISS, t0, orbitsEachSide = 0.0))
        assertNull(scene.groundTrack(Demo.ISS, t0, orbitsEachSide = Double.NaN))
        assertNull(scene.groundTrack(Demo.ISS, t0, stepsPerOrbit = 2))
        assertNull(scene.orbitPath(Demo.ISS, t0, samples = 4))
        // outside the supported span there is nothing to show
        assertNull(scene.groundTrack(Demo.ISS, t0.plus(Duration.ofDays(30))))
        assertNull(scene.orbitPath(Demo.ISS, t0.plus(Duration.ofDays(30))))
        // at the edge of the span the track is the supported part only, never beyond it
        val epoch = engine.elementEpoch(Demo.ISS)!!
        val edge = epoch.plus(Duration.ofDays(14)).minusSeconds(600)
        val track = scene.groundTrack(Demo.ISS, edge)!!
        assertTrue(!track.to.isAfter(epoch.plus(Duration.ofDays(14))))
        assertTrue(OrbitScene.secondsBetween(edge, track.to) < 601.0)
        val path = scene.orbitPath(Demo.ISS, edge)!!
        assertTrue(path.offsetsSeconds.last() <= 600.0)
        assertTrue(path.offsetsSeconds.first() < -2000.0)
    }

    // ----------------------------------------------------------------------------- orbit path

    @Test
    fun `the station's orbit path is one revolution through where the station is`() {
        val path = scene.orbitPath(Demo.ISS, t0)!!
        val summary = engine.orbitSummary(Demo.ISS)!!
        val periodSeconds = summary.periodMinutes * 60.0
        assertEquals(-0.5 * periodSeconds, path.offsetsSeconds.first(), 1.0e-6)
        assertEquals(0.5 * periodSeconds, path.offsetsSeconds.last(), 1.0e-6)
        for (k in 1 until path.size) assertTrue(path.offsetsSeconds[k] > path.offsetsSeconds[k - 1])

        // the sample at offset 0, turned Earth-fixed for t0, is where the batch puts the station
        val zero = path.offsetsSeconds.indexOfFirst { it == 0.0 }
        assertTrue(zero > 0)
        val ecef = path.toEcefKm(t0)
        val here = scene.states(t0)!!.position(index(Demo.ISS))!!
        assertEquals(0.0, (Vec3(ecef[3 * zero], ecef[3 * zero + 1], ecef[3 * zero + 2]) - here).norm(), 1.0e-9)

        val propagator = engine.propagator(Demo.ISS)!!
        var worstFrame = 0.0
        val normals = ArrayList<Vec3>()
        for (k in 0 until path.size) {
            val teme = Vec3(path.positionsTemeKm[3 * k], path.positionsTemeKm[3 * k + 1], path.positionsTemeKm[3 * k + 2])
            // each sample is SGP4 at its own time ...
            val ref = propagator.propagate(OrbitScene.plusSeconds(t0, path.offsetsSeconds[k])) as StateResult.Ok
            assertEquals(0.0, (teme - ref.positionTemeKm).norm(), 1.0e-9)
            // ... shown in the Earth-fixed frame of ONE instant
            val shown = Vec3(ecef[3 * k], ecef[3 * k + 1], ecef[3 * k + 2])
            worstFrame = max(worstFrame, (shown - Frames.temeToEcef(teme, t0)).norm())
            // and lies between the lowest and highest point of the mean orbit (within short-period wobble)
            val altitude = teme.norm() - Earth.SGP4_WGS72_RADIUS_KM
            assertTrue("altitude $altitude", altitude in summary.perigeeAltitudeKm - 30.0..summary.apogeeAltitudeKm + 30.0)
            if (k > 0) normals.add((Vec3(path.positionsTemeKm[3 * k - 3], path.positionsTemeKm[3 * k - 2], path.positionsTemeKm[3 * k - 1]) cross teme).unit())
        }
        assertTrue(worstFrame < 1.0e-9)

        // it is a ring: flat, tilted by the inclination, and it closes
        val mean = normals.fold(Vec3.ZERO) { acc, n -> acc + n }.unit()
        val tilt = Math.toDegrees(acos(mean.z))
        val wobble = normals.maxOf { OrbitScene.angleDeg(it, mean) }
        val first = Vec3(path.positionsTemeKm[0], path.positionsTemeKm[1], path.positionsTemeKm[2])
        val last = Vec3(path.positionsTemeKm[3 * path.size - 3], path.positionsTemeKm[3 * path.size - 2], path.positionsTemeKm[3 * path.size - 1])
        println("ISS orbit path: ${path.size} points, plane tilted %.3f deg (inclination %.3f), out-of-plane wobble %.3f deg, ends %.1f km apart".format(tilt, scene.inclinationDeg(index(Demo.ISS)), wobble, (first - last).norm()))
        assertEquals(scene.inclinationDeg(index(Demo.ISS)), tilt, 0.1)
        assertTrue(wobble < 0.5)
        assertTrue((first - last).norm() < 150.0)
    }

    @Test
    fun `the path turns with the Earth while the track stays on the ground`() {
        val path = scene.orbitPath(Demo.ISS, t0)!!
        val now = path.toEcefKm(t0)
        val hourLater = path.toEcefKm(t0.plusSeconds(3600))
        // one hour: the Earth turns 15.04 degrees, so every point of the ring moves that far west around the axis
        val k = path.size / 3
        val a = Vec3(now[3 * k], now[3 * k + 1], 0.0)
        val b = Vec3(hourLater[3 * k], hourLater[3 * k + 1], 0.0)
        assertEquals(15.041, OrbitScene.angleDeg(a, b), 0.001)
        assertTrue("westward", (a cross b).z < 0.0)
        assertEquals(now[3 * k + 2], hourLater[3 * k + 2], 0.0)
    }

    // ------------------------------------------------------------------- orbit kinds from data

    @Test
    fun `Sun-synchronous orbits are recognised from their elements`() {
        val issRate = scene.nodalPrecessionDegPerDay(index(Demo.ISS))!!
        val noaa20 = scene.nodalPrecessionDegPerDay(index(43013L))!!
        val gps = (0 until scene.size).first { scene.family(it) == OrbitFamily.MEO }
        println("nodal precession: ISS %.3f, NOAA 20 %.4f, a MEO object %.4f deg/day; Sun-synchronous is %.4f".format(issRate, noaa20, scene.nodalPrecessionDegPerDay(gps)!!, OrbitScene.SUN_SYNCHRONOUS_DEG_PER_DAY))
        // the station's orbit plane is known to turn westward by about 5 degrees a day
        assertTrue(issRate in -5.1..-4.8)
        assertFalse(scene.isSunSynchronous(index(Demo.ISS)))
        assertFalse(scene.isSunSynchronous(gps))
        // operational Sun-synchronous weather satellites
        for (id in listOf(43013L /* NOAA 20 */, 37849L /* Suomi NPP */, 38771L /* MetOp-B */, 43689L /* MetOp-C */, 54234L /* NOAA 21 */)) {
            assertTrue("$id: ${scene.nodalPrecessionDegPerDay(index(id))}", scene.isSunSynchronous(index(id)))
            assertEquals(98.7, scene.inclinationDeg(index(id)), 0.3)
        }
        val all = (0 until scene.size).filter { scene.isSunSynchronous(it) }
        println("Sun-synchronous by elements: ${all.size} of ${scene.size} objects")
        // every one is a low, near-polar, slightly backwards orbit
        for (i in all) {
            assertEquals(OrbitFamily.LEO, scene.family(i))
            assertTrue(scene.inclinationDeg(i) in 95.0..103.0)
        }
        // none of the geostationary or navigation satellites qualifies
        assertTrue((0 until scene.size).none { scene.isSunSynchronous(it) && scene.family(it) != OrbitFamily.LEO })
    }

    // ------------------------------------------------------------------------------- motion

    @Test
    fun `positions between two batches stay close to SGP4`() {
        val out = DoubleArray(3)
        val report = StringBuilder()
        for (spanSeconds in listOf(15.0, 150.0, 600.0)) {
            val a = scene.states(t0)!!
            val b = scene.states(OrbitScene.plusSeconds(t0, spanSeconds))!!
            var worstLow = 0.0
            var worstAll = 0.0
            for (step in 1..9) {
                val u = step / 10.0
                val exact = scene.states(OrbitScene.plusSeconds(t0, u * spanSeconds))!!
                for (i in 0 until scene.size) {
                    if (!exact.isOk(i)) continue
                    assertTrue(SceneMotion.positionKm(a, b, i, (u - 1.0) * spanSeconds, out))
                    val error = (Vec3(out[0], out[1], out[2]) - exact.position(i)!!).norm()
                    worstAll = max(worstAll, error)
                    if (scene.family(i) == OrbitFamily.LEO) worstLow = max(worstLow, error)
                }
            }
            report.append("  batches %.0f s apart: worst error %.4f km in low orbits, %.4f km over the whole catalogue\n".format(spanSeconds, worstLow, worstAll))
            when (spanSeconds) {
                15.0 -> assertTrue(worstAll < 0.01)
                150.0 -> assertTrue("low $worstLow all $worstAll", worstLow < 0.2 && worstAll < 5.0)
                else -> assertTrue("low $worstLow", worstLow < 10.0)
            }
        }
        print("Hermite interpolation against SGP4 (${scene.size} objects, 9 instants per span):\n$report")
    }

    @Test
    fun `the bulk fill is the single-object interpolation, scaled`() {
        val a = scene.states(t0)!!
        val b = scene.states(t0.plusSeconds(120))!!
        val scenePositions = FloatArray(3 * scene.size)
        val ok = BooleanArray(scene.size)
        val km = DoubleArray(3)
        val expected = FloatArray(3)
        for (scale in SceneScale.entries) {
            for (after in listOf(-120.0, -77.0, 0.0, 30.0)) {
                val count = SceneMotion.fill(a, b, after, scale, scenePositions, ok)
                assertEquals(b.okCount, count)
                for (i in 0 until scene.size) {
                    assertEquals(b.isOk(i), ok[i])
                    if (!ok[i]) continue
                    assertTrue(SceneMotion.positionKm(a, b, i, after, km))
                    SceneScaling.kmToScene(scale, km[0], km[1], km[2], expected, 0)
                    for (k in 0..2) assertEquals(expected[k], scenePositions[3 * i + k], 4.0e-6f)
                }
            }
        }
        // at the two instants themselves the curve passes through the computed positions
        for (i in 0 until scene.size step 11) {
            SceneMotion.positionKm(a, b, i, -120.0, km)
            assertEquals(0.0, (Vec3(km[0], km[1], km[2]) - a.position(i)!!).norm(), 1.0e-9)
            SceneMotion.positionKm(a, b, i, 0.0, km)
            assertEquals(0.0, (Vec3(km[0], km[1], km[2]) - b.position(i)!!).norm(), 1.0e-9)
        }
        // one batch alone: a straight step, limited to 30 s
        SceneMotion.positionKm(null, b, 0, 1.0e6, km)
        val far = Vec3(km[0], km[1], km[2])
        assertEquals(0.0, (far - (b.position(0)!! + b.velocity(0)!! * SceneMotion.MAX_LINEAR_SECONDS)).norm(), 1.0e-9)
        // an object with no position in the later batch is never invented
        val gone = scene.states(t0.plus(Duration.ofDays(20)))!!
        val nearEarth = (0 until scene.size).first { !gone.isOk(it) }
        assertFalse(SceneMotion.positionKm(a, gone, nearEarth, 0.0, km))
        SceneMotion.fill(a, gone, 0.0, SceneScale.TRUE_SCALE, scenePositions, ok)
        assertFalse(ok[nearEarth])
    }
}
