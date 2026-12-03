package ark.spacetrace.orbit

import ark.spacetrace.orbit.sgp4.Sgp4Scratch
import ark.spacetrace.orbit.sgp4.VerificationCases
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.util.Random

/** Unsupported inputs are refused with typed errors, never answered with NaN; propagation bounds. */
class ValidationAndBoundsTest {
    private val good = Fixtures.syntheticLeo()

    private fun rejection(e: GpElements): ElementProblem {
        val init = Sgp4Propagator.create(e)
        assertTrue("expected a rejection for $e", init is Sgp4Init.Rejected)
        val reason = (init as Sgp4Init.Rejected).reason
        assertTrue(init.detail.isNotBlank())
        // the static check agrees, and everything derived from the elements refuses them too
        assertEquals(reason, GpValidation.check(e)?.reason)
        assertEquals(EpochSpan.UNSUPPORTED, PropagationBounds.classify(e, e.epoch))
        assertNull(PropagationBounds.supportedRange(e))
        assertNull(PropagationBounds.isDeepSpace(e))
        assertNull(OrbitFacts.summary(e))
        assertEquals(OrbitFamily.UNKNOWN, OrbitFacts.family(e))
        return reason
    }

    @Test
    fun acceptsAPlainSgp4ElementSet() {
        assertNull(GpValidation.check(good))
        assertTrue(Sgp4Propagator.create(good) is Sgp4Init.Ok)
        // keyword values as real catalogues write them: case and padding do not matter, EPHEMERIS_TYPE may be absent
        val loose = good.copy(meanElementTheory = " sgp4 ", refFrame = "teme", timeSystem = "Utc", centerName = "Earth ", ephemerisType = null)
        assertTrue(Sgp4Propagator.create(loose) is Sgp4Init.Ok)
        assertTrue(Sgp4Propagator.create(good.copy(eccentricity = 0.0)) is Sgp4Init.Ok)
    }

    @Test
    fun rejectsEveryTheoryButSgp4() {
        for (theory in listOf("SGP4-XP", "SGP4XP", "SGP", "SDP4", "DSST", "PPT3", "", "SGP4 XP")) {
            assertEquals("theory '$theory'", ElementProblem.UNSUPPORTED_THEORY, rejection(good.copy(meanElementTheory = theory)))
        }
    }

    @Test
    fun rejectsOtherFramesTimeSystemsCentresAndEphemerisTypes() {
        for (frame in listOf("GCRF", "ITRF", "EME2000", "TOD", "")) {
            assertEquals(ElementProblem.UNSUPPORTED_FRAME, rejection(good.copy(refFrame = frame)))
        }
        for (ts in listOf("TAI", "GPS", "UT1", "TT", "")) {
            assertEquals(ElementProblem.UNSUPPORTED_TIME_SYSTEM, rejection(good.copy(timeSystem = ts)))
        }
        for (centre in listOf("MOON", "SUN", "MARS BARYCENTER", "")) {
            assertEquals(ElementProblem.UNSUPPORTED_CENTER, rejection(good.copy(centerName = centre)))
        }
        // EPHEMERIS_TYPE 4 is how Space-Track marks SGP4-XP element sets
        for (type in listOf(4, 1, 2, 3, -1, 99)) {
            assertEquals(ElementProblem.UNSUPPORTED_EPHEMERIS_TYPE, rejection(good.copy(ephemerisType = type)))
        }
    }

    @Test
    fun rejectsEccentricityOutsideZeroToOneAndNonPositiveMeanMotion() {
        for (e in listOf(1.0, 1.0000001, 1.5, -1.0e-12, -0.1)) {
            assertEquals("e=$e", ElementProblem.INVALID_ECCENTRICITY, rejection(good.copy(eccentricity = e)))
        }
        for (n in listOf(0.0, -0.0, -1.0, -15.5)) {
            assertEquals("n=$n", ElementProblem.INVALID_MEAN_MOTION, rejection(good.copy(meanMotionRevPerDay = n)))
        }
    }

    @Test
    fun rejectsNonFiniteNumbersInEveryField() {
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            val variants = listOf(
                good.copy(meanMotionRevPerDay = bad), good.copy(eccentricity = bad), good.copy(inclinationDeg = bad),
                good.copy(raanDeg = bad), good.copy(argOfPericenterDeg = bad), good.copy(meanAnomalyDeg = bad),
                good.copy(bstar = bad), good.copy(meanMotionDot = bad), good.copy(meanMotionDdot = bad),
            )
            for (v in variants) assertEquals(ElementProblem.NON_FINITE_FIELD, rejection(v))
        }
    }

    @Test
    fun reportsTheFirstProblemInTheDocumentedOrder() {
        val e = good.copy(meanElementTheory = "SGP4-XP", refFrame = "GCRF", eccentricity = Double.NaN)
        assertEquals(ElementProblem.UNSUPPORTED_THEORY, rejection(e))
        assertEquals(ElementProblem.UNSUPPORTED_FRAME, rejection(e.copy(meanElementTheory = "SGP4")))
        assertEquals(ElementProblem.NON_FINITE_FIELD, rejection(e.copy(meanElementTheory = "SGP4", refFrame = "TEME")))
    }

    @Test
    fun elementSetsSgp4CannotStartFromAreRefusedAtCreation() {
        // verification case 33334: perturbed eccentricity out of range at the epoch itself (reference error 3)
        val init = Sgp4Propagator.create(VerificationCases.toOmm(VerificationCases.bySatnum(33334)))
        assertTrue(init is Sgp4Init.Rejected)
        assertEquals(ElementProblem.INIT_FAILED, (init as Sgp4Init.Rejected).reason)
        assertTrue(init.detail, init.detail.contains("PERTURBED_ELEMENTS"))
        // statically these elements are fine, which is why INIT_FAILED exists
        assertNull(GpValidation.check(VerificationCases.toOmm(VerificationCases.bySatnum(33334))))
    }

    @Test
    fun referenceErrorCodesSurfaceAsTypedErrors() {
        fun errorAt(satnum: Int, minutes: Double, occurrence: Int = 0): Sgp4Error {
            val p = Fixtures.propagator(VerificationCases.toOmm(VerificationCases.bySatnum(satnum, occurrence)))
            val r = p.propagateMinutes(minutes)
            assertTrue("sat $satnum at $minutes min: $r", r is StateResult.Failed)
            return (r as StateResult.Failed).error
        }
        assertEquals(Sgp4Error.MEAN_ELEMENTS, errorAt(22312, 494.2028672))
        assertEquals(Sgp4Error.MEAN_ELEMENTS, errorAt(28350, 1560.0))
        assertEquals(Sgp4Error.SEMI_LATUS_RECTUM, errorAt(33333, 25.0))
        assertEquals(Sgp4Error.DECAYED, errorAt(28872, 55.0))
        assertEquals(Sgp4Error.DECAYED, errorAt(29141, 440.0))
        assertEquals(Sgp4Error.DECAYED, errorAt(20413, 1844345.0, occurrence = 1))
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 0, 0), Sgp4Error.entries.map { it.code })
        for (code in 1..6) assertEquals(code, Sgp4Error.fromCode(code).code)
        assertEquals(Sgp4Error.NON_FINITE, Sgp4Error.fromCode(0))
        assertEquals(Sgp4Error.NON_FINITE, Sgp4Error.fromCode(7))
    }

    @Test
    fun aDecayedObjectGivesAnErrorNotAPosition() {
        val p = Fixtures.propagator(VerificationCases.toOmm(VerificationCases.bySatnum(28872)))
        val epoch = p.elements.epoch
        // still in orbit 50 minutes after the epoch, below the surface of the SGP4 Earth at 55
        assertTrue(p.propagateMinutes(50.0) is StateResult.Ok)
        val at = epoch.plusSeconds(55 * 60)
        val failed = p.propagate(at)
        assertEquals(StateResult.Failed(at, Sgp4Error.DECAYED), failed)
        val viaCalculator = StateCalculator.compute(p, at, Fixtures.observer("MADRID"))
        assertEquals(ObjectStateResult.PropagationFailed(at, Sgp4Error.DECAYED, EpochSpan.FRESH), viaCalculator)
        // the bulk path leaves the caller's buffer untouched on an error
        val out = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0)
        assertEquals(Sgp4Error.DECAYED, p.propagateInto(55.0, out, 0, withVelocity = true))
        assertTrue(out.contentEquals(doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0)))
    }

    @Test
    fun bulkPathChecksItsArguments() {
        val p = Fixtures.propagator(good)
        val out = DoubleArray(9) { -7.0 }
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertEquals(Sgp4Error.NON_FINITE, p.propagateInto(bad, out, 0, withVelocity = true))
            val r = p.propagateMinutes(bad)
            assertTrue(r is StateResult.Failed && r.error == Sgp4Error.NON_FINITE)
        }
        assertTrue(out.all { it == -7.0 })
        assertNull(p.propagateInto(10.0, out, 3))
        assertTrue(out[0] == -7.0 && out[2] == -7.0 && out[6] == -7.0 && out[8] == -7.0)
        assertTrue(out[3] != -7.0 && out[4] != -7.0 && out[5] != -7.0)
        assertNull(p.propagateInto(10.0, out, 3, withVelocity = true))
        assertTrue(out[6] != -7.0 && out[8] != -7.0)
        val state = p.propagateMinutes(10.0) as StateResult.Ok
        assertEquals(state.positionTemeKm, Vec3(out[3], out[4], out[5]))
        assertEquals(state.velocityTemeKmS, Vec3(out[6], out[7], out[8]))
        for ((offset, withVelocity) in listOf(-1 to false, 7 to false, 4 to true, 9 to false)) {
            try {
                p.propagateInto(10.0, out, offset, withVelocity)
                fail("offset $offset must be refused")
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    @Test
    fun timesAbsurdlyFarFromTheEpochAreRefusedQuickly() {
        // SGP4's deep-space resonance integrator steps from the epoch in 720-minute steps: without a
        // limit a wild time argument would keep it busy for hours. 100 years is the documented limit.
        val limit = Sgp4Propagator.MAX_ABS_MINUTES
        assertEquals(52_596_000.0, limit, 0.0)
        val started = System.nanoTime()
        for (name in listOf("GEO_28626", "MOLNIYA_08195", "ISS_LIKE")) {
            val p = Fixtures.propagator(name)
            for (minutes in doubleArrayOf(limit * 1.0000001, -limit * 1.0000001, 1.0e12, -1.0e15, Double.MAX_VALUE, -Double.MAX_VALUE)) {
                val r = p.propagateMinutes(minutes)
                assertTrue("$name at $minutes: $r", r is StateResult.Failed && r.error == Sgp4Error.TIME_OUT_OF_RANGE)
                assertEquals(Sgp4Error.TIME_OUT_OF_RANGE, p.propagateInto(minutes, DoubleArray(3), 0))
            }
            assertTrue(p.propagate(p.elements.epoch.plus(Duration.ofDays(36526))) is StateResult.Failed)
            // at the limit itself there is an answer of some kind, never a hang and never a NaN
            for (minutes in doubleArrayOf(limit, -limit)) {
                when (val r = p.propagateMinutes(minutes)) {
                    is StateResult.Ok -> assertTrue(r.positionTemeKm.isFinite() && r.velocityTemeKmS.isFinite())
                    is StateResult.Failed -> assertTrue(r.error != Sgp4Error.TIME_OUT_OF_RANGE)
                }
            }
        }
        val seconds = (System.nanoTime() - started) / 1.0e9
        TestSupport.report("validation", "6 propagations at +/-100 years (the largest accepted span, deep-space worst case included) plus 18 refusals: %.3f s".format(seconds))
        assertTrue("took $seconds s", seconds < 20.0)
    }

    @Test
    fun boundsForNearEarthObjects() {
        val epoch = good.epoch
        val micro = Duration.ofNanos(1000)
        fun span(d: Duration) = PropagationBounds.classify(good, epoch.plus(d))
        assertEquals(false, PropagationBounds.isDeepSpace(good))
        for (sign in listOf(1L, -1L)) {
            fun days(x: Long) = Duration.ofDays(x).multipliedBy(sign)
            assertEquals(EpochSpan.FRESH, span(Duration.ZERO))
            assertEquals(EpochSpan.FRESH, span(days(3)))
            assertEquals(EpochSpan.AGING, span(days(3).plus(micro.multipliedBy(sign))))
            assertEquals(EpochSpan.AGING, span(days(7)))
            assertEquals(EpochSpan.STALE, span(days(7).plus(micro.multipliedBy(sign))))
            assertEquals(EpochSpan.STALE, span(days(14)))
            assertEquals(EpochSpan.UNSUPPORTED, span(days(14).plus(micro.multipliedBy(sign))))
            assertEquals(EpochSpan.UNSUPPORTED, span(days(400)))
        }
        assertEquals(Pair(epoch.minus(Duration.ofDays(14)), epoch.plus(Duration.ofDays(14))), PropagationBounds.supportedRange(good))
        assertEquals(14.0, PropagationBounds.maxSupportedDays(false), 0.0)
    }

    @Test
    fun boundsForDeepSpaceObjects() {
        val geo = Fixtures.elements("GEO_28626")
        val epoch = geo.epoch
        val micro = Duration.ofNanos(1000)
        fun span(d: Duration) = PropagationBounds.classify(geo, epoch.plus(d))
        assertEquals(true, PropagationBounds.isDeepSpace(geo))
        for (sign in listOf(1L, -1L)) {
            fun days(x: Long) = Duration.ofDays(x).multipliedBy(sign)
            assertEquals(EpochSpan.FRESH, span(days(14)))
            assertEquals(EpochSpan.AGING, span(days(14).plus(micro.multipliedBy(sign))))
            assertEquals(EpochSpan.AGING, span(days(30)))
            assertEquals(EpochSpan.STALE, span(days(30).plus(micro.multipliedBy(sign))))
            assertEquals(EpochSpan.STALE, span(days(60)))
            assertEquals(EpochSpan.UNSUPPORTED, span(days(60).plus(micro.multipliedBy(sign))))
        }
        assertEquals(Pair(epoch.minus(Duration.ofDays(60)), epoch.plus(Duration.ofDays(60))), PropagationBounds.supportedRange(geo))
        assertEquals(60.0, PropagationBounds.maxSupportedDays(true), 0.0)
    }

    @Test
    fun regimeFromElementsAgreesWithSgp4ForEveryCase() {
        // the bounds use the regime derived from the elements alone; it must be SGP4's own decision
        val sets = Fixtures.elements.values + VerificationCases.afspc.filter { it.initError == 0 }.map { VerificationCases.toOmm(it) }
        var deep = 0
        for (e in sets) {
            val p = Fixtures.propagator(e)
            assertEquals("catalogue ${e.catalogId}", p.isDeepSpace, PropagationBounds.isDeepSpace(e))
            assertEquals(p.periodMinutes, OrbitFacts.periodMinutes(e), 1.0e-9 * p.periodMinutes)
            if (p.isDeepSpace) deep++
        }
        assertTrue(deep in 10 until sets.size)
    }

    @Test
    fun stateCalculatorRefusesTimesOutsideTheBounds() {
        val p = Fixtures.propagator(good)
        val epoch = good.epoch
        val madrid = Fixtures.observer("MADRID")
        val atLimit = StateCalculator.compute(p, epoch.plus(Duration.ofDays(14)), madrid)
        assertTrue(atLimit is ObjectStateResult.Ok)
        assertEquals(EpochSpan.STALE, (atLimit as ObjectStateResult.Ok).state.span)
        assertEquals(EpochSpan.FRESH, (StateCalculator.compute(p, epoch, null) as ObjectStateResult.Ok).state.span)
        assertEquals(EpochSpan.AGING, (StateCalculator.compute(p, epoch.minus(Duration.ofDays(5)), null) as ObjectStateResult.Ok).state.span)
        for (at in listOf(epoch.plus(Duration.ofDays(14)).plusSeconds(1), epoch.minus(Duration.ofDays(14)).minusSeconds(1), epoch.plus(Duration.ofDays(3650)))) {
            assertEquals(ObjectStateResult.OutOfBounds(at, EpochSpan.UNSUPPORTED), StateCalculator.compute(p, at, madrid))
        }
    }

    @Test
    fun stateCalculatorRefusesInvalidObservers() {
        val p = Fixtures.propagator(good)
        val at = good.epoch.plusSeconds(600)
        for (observer in listOf(
            Geodetic(90.0001, 0.0, 0.0), Geodetic(-91.0, 0.0, 0.0), Geodetic(Double.NaN, 0.0, 0.0),
            Geodetic(0.0, Double.POSITIVE_INFINITY, 0.0), Geodetic(0.0, 0.0, Double.NaN),
        )) {
            assertEquals(ObjectStateResult.InvalidObserver(at), StateCalculator.compute(p, at, observer))
            assertTrue(PassPredictor.search(p, observer, at) is PassSearchResult.Failed)
            assertNull(BrightStars.direction(BrightStars.stars[0], observer, at))
            assertNull(BrightStars.look(BrightStars.stars[0], observer, at))
            try {
                SunModel.look(observer, at)
                fail("invalid observer must be refused")
            } catch (_: IllegalArgumentException) {
            }
            try {
                MoonModel.look(observer, at)
                fail("invalid observer must be refused")
            } catch (_: IllegalArgumentException) {
            }
        }
        // no observer: a state without look angles
        val state = (StateCalculator.compute(p, at, null) as ObjectStateResult.Ok).state
        assertNull(state.look)
        assertNotNull((StateCalculator.compute(p, at, Geodetic(-90.0, 720.0, -0.4)) as ObjectStateResult.Ok).state.look)
    }

    @Test
    fun everyStateFieldIsFiniteAndConsistent() {
        for (name in Fixtures.elements.keys) {
            val p = Fixtures.propagator(name)
            for (hours in listOf(0L, 1L, 7L, 30L, 71L)) {
                val at = p.elements.epoch.plusSeconds(hours * 3600 + 17)
                val s = (StateCalculator.compute(p, at, Fixtures.observer("SYDNEY")) as ObjectStateResult.Ok).state
                assertEquals(at, s.at)
                assertTrue(s.positionTemeKm.isFinite() && s.velocityTemeKmS.isFinite() && s.positionEcefKm.isFinite() && s.velocityEcefKmS.isFinite())
                assertTrue(s.subPoint.isValid())
                assertTrue(s.subPoint.longitudeDeg > -180.0 && s.subPoint.longitudeDeg <= 180.0)
                assertEquals(s.positionTemeKm.norm(), s.geocentricRadiusKm, 0.0)
                assertEquals(s.positionTemeKm.norm(), s.positionEcefKm.norm(), 1.0e-9)
                assertEquals(s.velocityTemeKmS.norm(), s.inertialSpeedKmS, 0.0)
                assertTrue(s.illumination != Illumination.UNKNOWN)
                val look = s.look!!
                assertTrue(look.azimuthDeg >= 0.0 && look.azimuthDeg < 360.0 && look.elevationDeg in -90.0..90.0)
                assertTrue(look.rangeKm > 0.0 && look.rangeRateKmS.isFinite())
                // the height above the ellipsoid lies between "radius minus equatorial radius" and "radius minus polar radius"
                assertTrue(s.subPoint.heightKm >= s.geocentricRadiusKm - Earth.WGS84_A_KM - 1.0e-6)
                assertTrue(s.subPoint.heightKm <= s.geocentricRadiusKm - Earth.WGS84_B_KM + 1.0e-6)
            }
        }
    }

    @Test
    fun randomElementSetsNeverLeakNaN() {
        val rnd = Random(20261202L)
        val scratch = Sgp4Scratch()
        val out = DoubleArray(6)
        var created = 0
        var refused = 0
        var states = 0
        var errors = 0
        val seen = HashSet<Sgp4Error>()
        repeat(4000) { i ->
            // physically wild but statically valid sets: any eccentricity in [0,1), mean motions from far
            // beyond the Moon to below the surface, large drag terms of both signs, angles far outside 0..360
            val n = when (i % 4) {
                0 -> 0.05 + rnd.nextDouble() * 2.0
                1 -> 10.0 + rnd.nextDouble() * 8.0
                2 -> Math.pow(10.0, -3.0 + rnd.nextDouble() * 5.0)
                else -> 1.0 + rnd.nextDouble() * 0.01
            }
            val ecc = when (i % 5) {
                0 -> 0.0
                1 -> 1.0 - Math.pow(10.0, -1.0 - rnd.nextDouble() * 12.0)
                else -> rnd.nextDouble() * 0.999
            }
            val e = GpElements(
                catalogId = 100_000_000L + i, epoch = Instant.parse("2026-01-01T00:00:00Z").plusSeconds(rnd.nextInt(86400 * 300).toLong()),
                meanMotionRevPerDay = n, eccentricity = ecc, inclinationDeg = -400.0 + rnd.nextDouble() * 800.0,
                raanDeg = -720.0 + rnd.nextDouble() * 1440.0, argOfPericenterDeg = rnd.nextDouble() * 360.0,
                meanAnomalyDeg = rnd.nextDouble() * 360.0, bstar = (rnd.nextDouble() - 0.5) * Math.pow(10.0, -6.0 + rnd.nextDouble() * 8.0),
                meanMotionDot = rnd.nextDouble() - 0.5, meanMotionDdot = rnd.nextDouble() - 0.5,
            )
            when (val init = Sgp4Propagator.create(e)) {
                is Sgp4Init.Rejected -> {
                    assertEquals(ElementProblem.INIT_FAILED, init.reason)
                    refused++
                }
                is Sgp4Init.Ok -> {
                    created++
                    val p = init.propagator
                    assertTrue(p.periodMinutes.isFinite() && p.periodMinutes > 0.0)
                    for (minutes in doubleArrayOf(0.0, 1.0, -1440.0, 20160.0, 86400.0, -525600.0, 5.0e6, 1.0e12, -1.0e15, Double.MAX_VALUE)) {
                        java.util.Arrays.fill(out, 0.0)
                        val err = p.propagateInto(minutes, out, 0, withVelocity = true, scratch = scratch)
                        if (err == null) {
                            states++
                            assertTrue("NaN leaked for $e at $minutes", out.all { it.isFinite() })
                        } else {
                            errors++
                            seen.add(err)
                            assertTrue(out.all { it == 0.0 })
                        }
                        when (val r = p.propagateMinutes(minutes)) {
                            is StateResult.Ok -> assertTrue(r.positionTemeKm.isFinite() && r.velocityTemeKmS.isFinite())
                            is StateResult.Failed -> assertNotNull(r.error)
                        }
                    }
                    // the one-stop calculator and the pass search hold the same promise
                    val at = e.epoch.plusSeconds(rnd.nextInt(86400 * 3).toLong())
                    when (val r = StateCalculator.compute(p, at, Geodetic(48.0, 11.0, 0.5))) {
                        is ObjectStateResult.Ok -> {
                            val s = r.state
                            assertTrue(s.positionEcefKm.isFinite() && s.velocityEcefKmS.isFinite() && s.subPoint.isValid())
                            assertTrue(s.geocentricRadiusKm.isFinite() && s.inertialSpeedKmS.isFinite())
                            val look = s.look!!
                            assertTrue(look.azimuthDeg.isFinite() && look.elevationDeg.isFinite() && look.rangeKm.isFinite() && look.rangeRateKmS.isFinite())
                        }
                        else -> Unit
                    }
                }
            }
        }
        TestSupport.report(
            "validation",
            "random element sets (4000, statically valid, physically wild): $created initialised, $refused refused at initialisation (INIT_FAILED); " +
                "$states finite states, $errors typed errors ${seen.sortedBy { it.ordinal }}; no NaN or infinity in any result",
        )
        assertTrue(created > 1000)
        assertTrue(states > 1000)
        assertTrue(errors > 100)
    }
}
