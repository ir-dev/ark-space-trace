package ark.spacetrace.sky

import ark.spacetrace.catalog.Eligibility
import ark.spacetrace.catalog.GpRecord
import ark.spacetrace.orbit.BrightStars
import ark.spacetrace.orbit.EpochSpan
import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.orbit.MoonModel
import ark.spacetrace.orbit.OmmTime
import ark.spacetrace.orbit.OrbitFacts
import ark.spacetrace.orbit.OrbitFamily
import ark.spacetrace.orbit.Pass
import ark.spacetrace.orbit.PassSearchResult
import ark.spacetrace.orbit.PassVisibility
import ark.spacetrace.orbit.PropagationBounds
import ark.spacetrace.orbit.SkyDarkness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.math.abs

class SkyEngineTest {
    private val engine = Demo.engine
    private val t0 = Demo.generatedAt

    // ---------------------------------------------------------------- construction

    @Test
    fun `the engine holds every eligible demo object and says why it skipped the rest`() {
        assertEquals(980, Demo.objects.size)
        assertEquals(429, engine.ids.size)
        assertEquals(Demo.objects.filter { it.eligibility == Eligibility.ELIGIBLE }.map { it.id }, engine.ids.toList())
        assertEquals(980 - 429, engine.skipped.size)
        assertEquals(541, engine.skipped.values.count { it == SkySkipReason.NOT_ELIGIBLE })
        assertEquals(10, engine.skipped.values.count { it == SkySkipReason.NO_ELEMENTS })
        assertTrue(engine.has(Demo.ISS))
        assertFalse(engine.has(-1L))
        for (o in Demo.objects) assertTrue(engine.has(o.id) != engine.skipped.containsKey(o.id))
        assertEquals(Instant.parse("2026-12-02T00:55:31.426752Z"), engine.elementEpoch(Demo.ISS))
        assertNull(engine.elementEpoch(-1L))
        assertNull(engine.orbitSummary(-1L))
        assertNull(engine.span(-1L, t0))
        assertEquals(EpochSpan.FRESH, engine.span(Demo.ISS, t0))
        assertEquals(OrbitFamily.LEO, engine.orbitSummary(Demo.ISS)!!.family)
        assertEquals(92.9, engine.orbitSummary(Demo.ISS)!!.periodMinutes, 0.2)
    }

    // ---------------------------------------------------------------- snapshot content

    @Test
    fun `a snapshot accounts for every requested object and holds only finite numbers`() {
        for (at in listOf(t0, t0.plusSeconds(86400L * 5), t0.plusSeconds(86400L * 20), t0.plusSeconds(86400L * 400))) {
            for (city in listOf(Cities.LONDON, Cities.QUITO, Geodetic(90.0, 0.0, 0.0), Geodetic(-90.0, 123.0, 2.8))) {
                val s = engine.snapshot(at, city)
                assertEquals(at, s.at)
                assertEquals(city, s.observer)
                assertEquals(engine.ids, (s.objects.map { it.id } + s.failed.keys).toSet())
                assertEquals(engine.ids.size, s.objects.size + s.failed.size)
                assertTrue(s.sunElevationDeg.isFinite() && abs(s.sunElevationDeg) <= 90.0)
                for (o in s.objects) {
                    assertEquals(at, o.at)
                    assertTrue(o.azimuthDeg >= 0.0 && o.azimuthDeg < 360.0)
                    assertTrue(o.elevationDeg >= -90.0 && o.elevationDeg <= 90.0)
                    assertTrue(o.rangeKm.isFinite() && o.rangeKm > 0.0)
                    assertTrue(o.rangeRateKmS.isFinite() && abs(o.rangeRateKmS) < 12.0)
                    assertTrue(o.altitudeKm.isFinite() && o.altitudeKm > 100.0)
                    assertTrue(o.inertialSpeedKmS.isFinite() && o.inertialSpeedKmS > 0.0 && o.inertialSpeedKmS < 12.0)
                    assertTrue(o.span != EpochSpan.UNSUPPORTED)
                    assertEquals(o.visibility == SkyVisibility.BELOW_HORIZON, o.elevationDeg <= 0.0)
                }
                val moon = s.moon!!
                assertTrue(moon.azimuthDeg >= 0.0 && moon.azimuthDeg < 360.0 && abs(moon.elevationDeg) <= 90.0)
                assertTrue(moon.illuminatedFraction in 0.0..1.0)
                assertEquals(58, s.stars.size)
                for (star in s.stars) assertTrue(star.azimuthDeg >= 0.0 && star.azimuthDeg < 360.0 && abs(star.elevationDeg) <= 90.0 && star.vMag.isFinite())
            }
        }
        // 20 days on, only deep-space element sets are still supported; 400 days on, none
        val later = engine.snapshot(t0.plusSeconds(86400L * 20), Cities.LONDON)
        assertTrue(later.objects.isNotEmpty() && later.failed.isNotEmpty())
        assertTrue(later.failed.values.all { it == SkyFailure.OUT_OF_BOUNDS })
        val muchLater = engine.snapshot(t0.plusSeconds(86400L * 400), Cities.LONDON)
        assertTrue(muchLater.objects.isEmpty())
        assertEquals(engine.ids.size, muchLater.failed.size)
    }

    @Test
    fun `ids select and order the objects, unknown ids are ignored`() {
        val s = engine.snapshot(t0, Cities.CHENNAI, listOf(Demo.HST, 999_999_999L, Demo.ISS, Demo.HST, -5L, Demo.CSS))
        assertEquals(listOf(Demo.HST, Demo.ISS, Demo.CSS), s.objects.map { it.id })
        assertTrue(s.failed.isEmpty())
        val none = engine.snapshot(t0, Cities.CHENNAI, emptyList())
        assertTrue(none.objects.isEmpty() && none.failed.isEmpty())
        assertEquals(58, none.stars.size)
        // the same object has the same state whether asked for alone or with all the others
        val all = engine.snapshot(t0, Cities.CHENNAI).objects.associateBy { it.id }
        for (o in s.objects) assertEquals(all.getValue(o.id), o)
    }

    @Test
    fun `sun elevation, light, moon and stars are orbit-core's values`() {
        val seen = HashSet<SkyLight>()
        for (minutes in 0 until 1440 step 10) {
            val at = t0.plusSeconds(60L * minutes)
            val s = engine.snapshot(at, Cities.LONDON, emptyList())
            assertEquals(SkyDarkness.sunElevationDeg(Cities.LONDON, at), s.sunElevationDeg, 0.0)
            val expected = when {
                s.sunElevationDeg > 0.0 -> SkyLight.DAY
                s.sunElevationDeg > -6.0 -> SkyLight.TWILIGHT
                else -> SkyLight.DARK
            }
            assertEquals(expected, s.light)
            seen.add(s.light)
            val moon = MoonModel.look(Cities.LONDON, at)
            assertEquals(moon.azimuthDeg, s.moon!!.azimuthDeg, 0.0)
            assertEquals(moon.elevationDeg, s.moon!!.elevationDeg, 0.0)
        }
        assertEquals(SkyLight.entries.toSet(), seen)
        // London, 2 December: local noon is a low winter Sun, midnight is dark
        val noon = engine.snapshot(Instant.parse("2026-12-02T12:00:00Z"), Cities.LONDON, emptyList())
        assertEquals(SkyLight.DAY, noon.light)
        assertEquals(16.4, noon.sunElevationDeg, 0.5)
        assertEquals(SkyLight.DARK, engine.snapshot(Instant.parse("2026-12-02T00:00:00Z"), Cities.LONDON, emptyList()).light)

        val s = engine.snapshot(t0, Cities.LONDON, emptyList())
        assertEquals(BrightStars.stars.map { it.name }, s.stars.map { it.name })
        assertEquals("Sirius", s.stars.first().name)
        for ((star, inSky) in BrightStars.stars.zip(s.stars)) {
            val d = BrightStars.direction(star, Cities.LONDON, t0)!!
            assertEquals(d.azimuthDeg, inSky.azimuthDeg, 0.0)
            assertEquals(d.elevationDeg, inSky.elevationDeg, 0.0)
            assertEquals(star.vMag, inSky.vMag, 0.0)
        }
        // the pole star stands at the observer's latitude, due north, whatever the hour
        val polaris = s.stars.single { it.name == "Polaris" }
        assertEquals(51.5, polaris.elevationDeg, 0.8)
        assertTrue(polaris.azimuthDeg < 1.5 || polaris.azimuthDeg > 358.5)
    }

    @Test
    fun `the dark-sky limit of the config moves the light and the visibility together`() {
        // a moment of nautical twilight at London: Sun between -12 and -6 deg
        var at = Instant.parse("2026-12-02T16:00:00Z")
        while (SkyDarkness.sunElevationDeg(Cities.LONDON, at) > -9.0) at = at.plusSeconds(60)
        val civil = SkyEngine(Demo.objects)
        val nautical = SkyEngine(Demo.objects, SkyConfig(darkSunElevationDeg = -12.0))
        val a = civil.snapshot(at, Cities.LONDON)
        val b = nautical.snapshot(at, Cities.LONDON)
        assertEquals(SkyLight.DARK, a.light)
        assertEquals(SkyLight.TWILIGHT, b.light)
        assertTrue(b.objects.none { it.visibility == SkyVisibility.POTENTIALLY_VISIBLE || it.visibility == SkyVisibility.ABOVE_HORIZON_LOW })
        val changed = a.objects.zip(b.objects).filter { it.first.visibility != it.second.visibility }
        assertTrue(changed.isNotEmpty())
        for ((x, y) in changed) {
            assertTrue(x.visibility == SkyVisibility.POTENTIALLY_VISIBLE || x.visibility == SkyVisibility.ABOVE_HORIZON_LOW)
            assertEquals(SkyVisibility.ABOVE_HORIZON_BRIGHT_SKY, y.visibility)
        }
    }

    @Test
    fun `the snapshot never offers the Sun as something to draw`() {
        val sunMembers = SkySnapshot::class.java.declaredFields.map { it.name }.filter { it.contains("sun", ignoreCase = true) }
        assertEquals(listOf("sunElevationDeg"), sunMembers)
        val s = engine.snapshot(t0, Cities.LONDON, emptyList())
        assertTrue(s.stars.none { it.name.equals("Sun", ignoreCase = true) || it.name.equals("Sol", ignoreCase = true) })
    }

    @Test
    fun `snapshots from several threads equal the single-threaded ones`() {
        val times = (0 until 24).map { t0.plusSeconds(600L * it) }
        val expected = times.map { engine.snapshot(it, Cities.SYDNEY) }
        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = (0 until 4).map { pool.submit(Callable { times.map { engine.snapshot(it, Cities.SYDNEY) } }) }
            for (f in futures) assertEquals(expected, f.get())
        } finally {
            pool.shutdownNow()
        }
    }

    // ---------------------------------------------------------------- visibility vs PassPredictor

    private class Tally {
        var likelyVisiblePasses = 0
        var notSunlitPasses = 0
        var potentiallyVisible = 0
        var notSunlit = 0
        var brightSky = 0
        var low = 0
        var below = 0
    }

    private fun Pass.sunlitAt(t: Instant) = sunlitIntervals.any { !t.isBefore(it.start) && !t.isAfter(it.end) }
    private fun Pass.visibleAt(t: Instant) = visibleIntervals.any { !t.isBefore(it.start) && !t.isAfter(it.end) }

    /**
     * Compares the snapshot's visibility with the pass list of the same engine: 41 instants in
     * every pass, 3 between passes. Instants within 1 s of a boundary PassPredictor located (its
     * root tolerance is 0.05 s) are left out.
     */
    private fun checkAgainstPasses(e: SkyEngine, id: Long, city: Geodetic, from: Instant, hours: Double, tally: Tally) {
        val result = e.passes(id, city, from, hours) as PassSearchResult.Passes
        val dark = e.config.darkSunElevationDeg
        var previousEnd = result.windowStart
        for (pass in result.passes) {
            val start = pass.rise?.at ?: result.windowStart
            val end = pass.set?.at ?: result.windowEnd
            val gap = secondsBetween(previousEnd, start)
            if (pass.rise != null && gap > 10.0) {
                for (fraction in listOf(0.0, 0.5, 1.0)) {
                    val t = previousEnd.plusSecondsD(2.0 + fraction * (gap - 4.0))
                    val s = e.snapshot(t, city, listOf(id)).objects.single()
                    assertEquals("$id below the horizon at $t", SkyVisibility.BELOW_HORIZON, s.visibility)
                    assertTrue(s.elevationDeg <= e.config.horizonDeg)
                    tally.below++
                }
            }
            previousEnd = end
            if (pass.visibility == PassVisibility.UNKNOWN) continue
            if (pass.visibility == PassVisibility.LIKELY_VISIBLE) tally.likelyVisiblePasses++
            if (pass.visibility == PassVisibility.NOT_SUNLIT) tally.notSunlitPasses++
            val edges = listOf(start, end) + pass.sunlitIntervals.flatMap { listOf(it.start, it.end) } +
                pass.visibleIntervals.flatMap { listOf(it.start, it.end) }
            val duration = secondsBetween(start, end)
            val instants = (0..40).map { start.plusSecondsD(duration * it / 40.0) } +
                pass.visibleIntervals.map { it.start.plusSecondsD(secondsBetween(it.start, it.end) / 2.0) }
            for (t in instants) {
                if (edges.any { abs(secondsBetween(it, t)) < 1.0 }) continue
                val snapshot = e.snapshot(t, city, listOf(id))
                val s = snapshot.objects.single()
                val where = "$id over ${city.latitudeDeg},${city.longitudeDeg} at $t (${pass.visibility})"
                assertEquals(where, pass.sunlitAt(t), s.sunlit)
                val expected = when {
                    pass.visibleAt(t) -> SkyVisibility.POTENTIALLY_VISIBLE
                    !pass.sunlitAt(t) -> SkyVisibility.NOT_SUNLIT
                    snapshot.sunElevationDeg > dark -> SkyVisibility.ABOVE_HORIZON_BRIGHT_SKY
                    else -> SkyVisibility.ABOVE_HORIZON_LOW
                }
                assertEquals(where, expected, s.visibility)
                when (pass.visibility) {
                    PassVisibility.NOT_SUNLIT -> assertEquals(where, SkyVisibility.NOT_SUNLIT, s.visibility)
                    PassVisibility.SKY_TOO_BRIGHT -> assertTrue(where, s.visibility == SkyVisibility.ABOVE_HORIZON_BRIGHT_SKY || s.visibility == SkyVisibility.NOT_SUNLIT)
                    PassVisibility.LOW_ONLY -> assertTrue(where, s.visibility != SkyVisibility.POTENTIALLY_VISIBLE)
                    else -> {}
                }
                when (s.visibility) {
                    SkyVisibility.POTENTIALLY_VISIBLE -> tally.potentiallyVisible++
                    SkyVisibility.NOT_SUNLIT -> tally.notSunlit++
                    SkyVisibility.ABOVE_HORIZON_BRIGHT_SKY -> tally.brightSky++
                    SkyVisibility.ABOVE_HORIZON_LOW -> tally.low++
                    else -> fail("$where: ${s.visibility} inside a pass")
                }
            }
        }
    }

    @Test
    fun `visibility states agree with PassPredictor for real elements over six cities`() {
        val ids = Demo.brightIds
        assertEquals(12, ids.size)
        val tally = Tally()
        for (id in ids) for (city in Cities.all) checkAgainstPasses(engine, id, city, t0, 48.0, tally)
        println(
            "visibility agreement: ${tally.likelyVisiblePasses} LIKELY_VISIBLE passes, ${tally.notSunlitPasses} NOT_SUNLIT passes; samples: " +
                "${tally.potentiallyVisible} potentially visible, ${tally.notSunlit} not sunlit, ${tally.brightSky} bright sky, ${tally.low} low, ${tally.below} below horizon",
        )
        assertTrue(tally.likelyVisiblePasses >= 10)
        assertTrue(tally.notSunlitPasses >= 10)
        assertTrue(tally.potentiallyVisible >= 100)
        assertTrue(tally.notSunlit >= 100)
        assertTrue(tally.brightSky >= 100)
        assertTrue(tally.low >= 20)
        assertTrue(tally.below >= 100)
    }

    @Test
    fun `a changed config reaches the pass list and the snapshot alike`() {
        val strict = SkyEngine(listOf(Demo.ISS, Demo.CSS, Demo.HST).map { Demo.byId.getValue(it) }, SkyConfig(visibleMinElevationDeg = 25.0, darkSunElevationDeg = -12.0, horizonDeg = 5.0))
        val tally = Tally()
        for (id in strict.ids) for (city in Cities.all) checkAgainstPasses(strict, id, city, t0, 48.0, tally)
        assertTrue(tally.likelyVisiblePasses >= 1)
        assertTrue(tally.potentiallyVisible >= 10 && tally.low >= 10 && tally.below >= 30)
    }

    @Test
    fun `the dark limit of the config decides which twilight passes count as visible`() {
        // with the default limit of -6 deg a pass in mid twilight (Sun between -7 and -11 deg) can be
        // visible; with -12 deg the same pass is not, in the pass list and in the snapshot
        val deep = SkyEngine(Demo.brightIds.map { Demo.byId.getValue(it) }, SkyConfig(darkSunElevationDeg = -12.0))
        var twilight = 0
        for (id in Demo.brightIds) for (city in Cities.all) {
            val usual = (engine.passes(id, city, t0, 48.0) as PassSearchResult.Passes).passes
            val strict = (deep.passes(id, city, t0, 48.0) as PassSearchResult.Passes).passes
            assertEquals(usual.size, strict.size) // the horizon is the same, so the passes are
            for ((a, b) in usual.zip(strict)) for (interval in a.visibleIntervals) {
                val mid = interval.start.plusSecondsD(secondsBetween(interval.start, interval.end) / 2.0)
                val sun = engine.snapshot(mid, city, emptyList()).sunElevationDeg
                if (sun > -11.0 && sun < -7.0) {
                    val where = "$id over ${city.latitudeDeg},${city.longitudeDeg} at $mid, Sun at $sun deg"
                    assertEquals(where, SkyVisibility.POTENTIALLY_VISIBLE, engine.snapshot(mid, city, listOf(id)).objects.single().visibility)
                    assertFalse(where, b.visibleAt(mid))
                    assertEquals(where, SkyVisibility.ABOVE_HORIZON_BRIGHT_SKY, deep.snapshot(mid, city, listOf(id)).objects.single().visibility)
                    twilight++
                }
            }
        }
        assertTrue("only $twilight twilight passes", twilight >= 5)
    }

    // ---------------------------------------------------------------- robustness

    /** SGP4-VER.TLE object 28872 (a rocket body hours from re-entry), as OMM fields: SGP4 reports "decayed" 55 minutes after the epoch. */
    private val decaying = GpRecord(
        catalogId = 28872L, epoch = "2005-11-29T00:28:58.939104", meanMotion = 16.46015938, eccentricity = 0.0303955,
        inclination = 96.4736, raOfAscNode = 157.9986, argOfPericenter = 244.0492, meanAnomaly = 110.6523,
        bstar = 0.24476e-3, meanMotionDot = 0.25992681, meanMotionDdot = 0.0, ephemerisType = 0,
    )

    @Test
    fun `bad records are reported, never thrown`() {
        val iss = Demo.record(Demo.ISS)
        val objects = listOf(
            catalogObject(1, iss.copy(catalogId = 1)),
            catalogObject(2, null, Eligibility.DECAYED),
            catalogObject(3, null, Eligibility.NO_ELEMENTS),
            catalogObject(4, null, Eligibility.ELIGIBLE),
            catalogObject(5, iss.copy(catalogId = 5, epoch = "not a date")),
            catalogObject(6, iss.copy(catalogId = 6, eccentricity = 2.0)),
            catalogObject(7, iss.copy(catalogId = 7, meanMotion = -1.0)),
            catalogObject(8, iss.copy(catalogId = 8, inclination = Double.NaN)),
            catalogObject(9, iss.copy(catalogId = 9, meanElementTheory = "SGP4-XP")),
            catalogObject(10, iss.copy(catalogId = 10), Eligibility.INVALID_ELEMENTS),
            catalogObject(11, iss.copy(catalogId = 11), Eligibility.NOT_EARTH_ORBIT),
            catalogObject(12, iss.copy(catalogId = 12), Eligibility.UNSUPPORTED_THEORY),
            catalogObject(13, iss.copy(catalogId = 13, bstar = Double.POSITIVE_INFINITY)),
            catalogObject(14, iss.copy(catalogId = 14, ephemerisType = 4)),
            catalogObject(28872, decaying),
            catalogObject(1, iss.copy(catalogId = 1, eccentricity = 5.0)), // a repeated number: the first one stays
        )
        val e = SkyEngine(objects)
        assertEquals(setOf(1L, 28872L), e.ids)
        assertEquals(
            mapOf(
                2L to SkySkipReason.NOT_ELIGIBLE, 3L to SkySkipReason.NO_ELEMENTS, 4L to SkySkipReason.NO_ELEMENTS,
                5L to SkySkipReason.BAD_EPOCH, 6L to SkySkipReason.REJECTED_ELEMENTS, 7L to SkySkipReason.REJECTED_ELEMENTS,
                8L to SkySkipReason.REJECTED_ELEMENTS, 9L to SkySkipReason.REJECTED_ELEMENTS, 10L to SkySkipReason.NOT_ELIGIBLE,
                11L to SkySkipReason.NOT_ELIGIBLE, 12L to SkySkipReason.NOT_ELIGIBLE, 13L to SkySkipReason.REJECTED_ELEMENTS,
                14L to SkySkipReason.REJECTED_ELEMENTS,
            ),
            e.skipped,
        )

        // the ISS copy works; the rocket body is far outside its two weeks in 2026
        val now = e.snapshot(t0, Cities.LONDON)
        assertEquals(listOf(1L), now.objects.map { it.id })
        assertEquals(mapOf(28872L to SkyFailure.OUT_OF_BOUNDS), now.failed)

        // around its own epoch the rocket body flies for 50 minutes and is gone at 55
        val epoch = Instant.parse("2005-11-29T00:28:58.939104Z")
        val flying = e.snapshot(epoch.plusSeconds(50 * 60), Cities.LONDON, listOf(28872L))
        assertEquals(listOf(28872L), flying.objects.map { it.id })
        assertEquals(15.6, flying.objects.single().altitudeKm, 0.1) // SGP4's last minutes of a decaying orbit
        val gone = e.snapshot(epoch.plusSeconds(55 * 60), Cities.LONDON)
        assertEquals(mapOf(1L to SkyFailure.OUT_OF_BOUNDS, 28872L to SkyFailure.PROPAGATION_FAILED), gone.failed)
        assertTrue(gone.objects.isEmpty())

        // the other entry points take the same objects without throwing
        // The track leaves out the minutes without a state. (SGP4's "decayed" is not final: it
        // is raised only while the computed radius is below one Earth radius, so states come
        // back after minute 69. See docs/sky.md, "Not modelled".)
        val minutes = SkyEngine(objects, SkyConfig(trackMaxSeparationDeg = 0.0)).track(28872L, Cities.LONDON, epoch, epoch.plusSeconds(90 * 60), 60.0).map { (it.at.epochSecond - epoch.epochSecond) / 60 }
        assertEquals((0L..51L) + (70L..90L), minutes)
        assertNotNull(e.passes(28872L, Cities.LONDON, epoch, 6.0))
        e.passTrack(28872L, Cities.LONDON, epoch.plusSeconds(600))
        assertNull(e.passTrack(28872L, Cities.LONDON, t0))
        assertNull(e.passes(5L, Cities.LONDON, t0))
        assertEquals(0.5, e.supportedFraction(t0), 0.0)
        assertEquals(0.0, SkyEngine(emptyList()).supportedFraction(t0), 0.0)
    }

    @Test
    fun `absurd but well-formed element sets give finite states or a failure`() {
        val iss = Demo.record(Demo.ISS)
        val absurd = listOf(
            iss.copy(meanMotion = 1.0e-9),
            iss.copy(meanMotion = 1.0e9),
            iss.copy(meanMotion = 17.5, eccentricity = 0.0),          // mean orbit inside the Earth
            iss.copy(eccentricity = 0.999999999),
            iss.copy(eccentricity = 0.9, meanMotion = 16.0),         // perigee far below the surface
            iss.copy(bstar = 1.0e6),
            iss.copy(bstar = -1.0e6),
            iss.copy(inclination = 1.0e12, raOfAscNode = -1.0e12, argOfPericenter = 1.0e15, meanAnomaly = -7.0e9),
            iss.copy(meanMotionDot = 1.0e300, meanMotionDdot = -1.0e300),
            iss.copy(epoch = "+999999999-12-31T23:59:59.999999999"),
            iss.copy(epoch = "-999999999-01-01T00:00:00"),
            iss.copy(epoch = "1957-10-04T19:28:34"),
            iss.copy(meanMotion = Double.MIN_VALUE, eccentricity = 0.0, inclination = 0.0),
        ).mapIndexed { i, r -> catalogObject(100L + i, r.copy(catalogId = 100L + i)) }
        val e = SkyEngine(absurd)
        assertEquals(absurd.size, e.ids.size + e.skipped.size)
        val times = listOf(
            t0, Instant.parse("2026-12-02T00:55:31.426752Z"), Instant.EPOCH, Instant.parse("1957-10-04T19:28:34Z"), Instant.MIN, Instant.MAX,
            OmmTime.parseEpoch("+999999999-12-31T23:59:59.999999999"), OmmTime.parseEpoch("-999999999-01-01T00:00:00"),
        )
        for (at in times) {
            val s = e.snapshot(at, Cities.NEW_YORK)
            assertEquals(e.ids.size, s.objects.size + s.failed.size)
            for (o in s.objects) {
                for (v in listOf(o.azimuthDeg, o.elevationDeg, o.rangeKm, o.rangeRateKmS, o.altitudeKm, o.inertialSpeedKmS)) assertTrue("object ${o.id} at $at", v.isFinite())
            }
            assertTrue(s.sunElevationDeg.isFinite())
            s.moon?.let { assertTrue(it.azimuthDeg.isFinite() && it.elevationDeg.isFinite() && it.illuminatedFraction in 0.0..1.0) }
            for (star in s.stars) assertTrue(star.azimuthDeg.isFinite() && star.elevationDeg.isFinite())
            assertTrue(e.supportedFraction(at) in 0.0..1.0)
            for (id in e.ids) {
                e.span(id, at)
                assertNotNull(e.orbitSummary(id))
                e.passTrack(id, Cities.NEW_YORK, at, searchHours = 2.0)
                val to = if (at == Instant.MAX) at else at.plusSeconds(600)
                for (p in e.track(id, Cities.NEW_YORK, at, to, 60.0)) assertTrue(p.azimuthDeg.isFinite() && p.elevationDeg.isFinite())
            }
        }
    }

    @Test
    fun `a time outside the supported span is OUT_OF_BOUNDS, on both sides of the epoch`() {
        val epoch = engine.elementEpoch(Demo.ISS)!!
        val limit = (PropagationBounds.NEAR_STALE_DAYS * 86400).toLong()
        for (inside in listOf(epoch.plusSeconds(limit), epoch.minusSeconds(limit))) {
            val s = engine.snapshot(inside, Cities.LONDON, listOf(Demo.ISS))
            assertEquals(EpochSpan.STALE, s.objects.single().span)
        }
        for (outside in listOf(epoch.plusSeconds(limit + 1), epoch.minusSeconds(limit + 1), epoch.plusSeconds(86400L * 365))) {
            val s = engine.snapshot(outside, Cities.LONDON, listOf(Demo.ISS))
            assertTrue(s.objects.isEmpty())
            assertEquals(mapOf(Demo.ISS to SkyFailure.OUT_OF_BOUNDS), s.failed)
            assertEquals(EpochSpan.UNSUPPORTED, engine.span(Demo.ISS, outside))
        }
    }

    @Test
    fun `an invalid observer throws from snapshot and is reported by the rest`() {
        for (bad in listOf(Geodetic(91.0, 0.0, 0.0), Geodetic(Double.NaN, 0.0, 0.0), Geodetic(0.0, Double.POSITIVE_INFINITY, 0.0), Geodetic(0.0, 0.0, Double.NaN))) {
            try {
                engine.snapshot(t0, bad)
                fail("expected IllegalArgumentException for $bad")
            } catch (_: IllegalArgumentException) {
            }
            assertTrue(engine.track(Demo.ISS, bad, t0, t0.plusSeconds(600)).isEmpty())
            assertNull(engine.passTrack(Demo.ISS, bad, t0))
            assertTrue(engine.passes(Demo.ISS, bad, t0) is PassSearchResult.Failed)
        }
        try {
            SkyConfig(horizonDeg = Double.NaN)
            fail("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
        try {
            SkyConfig(trackMaxSeparationDeg = -1.0)
            fail("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }

    // ---------------------------------------------------------------- supported fraction

    @Test
    fun `nearly every demo element set supports the demo time, none two months later`() {
        val now = engine.supportedFraction(t0)
        // three Iridium 33 fragments carry elements more than 14 days old
        assertEquals(426.0 / 429.0, now, 1.0e-12)
        assertEquals(engine.ids.count { engine.span(it, t0) != EpochSpan.UNSUPPORTED }.toDouble() / engine.ids.size, now, 0.0)

        val twoMonthsLater = t0.atOffset(ZoneOffset.UTC).plusMonths(2).toInstant()
        assertEquals(Instant.parse("2027-02-02T16:45:00Z"), twoMonthsLater)
        assertEquals(0.0, engine.supportedFraction(twoMonthsLater), 0.0)

        // in between only the deep-space element sets (60-day span) are left
        val deepSpace = engine.ids.count { OrbitFacts.summary(GpConvert.toElements(Demo.record(it))!!)!!.isDeepSpace }
        assertEquals(65, deepSpace)
        assertEquals(deepSpace.toDouble() / engine.ids.size, engine.supportedFraction(t0.plusSeconds(86400L * 20)), 0.0)
    }
}
