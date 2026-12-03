package ark.spacetrace.app.feature.lab

import ark.spacetrace.learning.labs.LabConstants
import ark.spacetrace.learning.labs.LinkPath
import ark.spacetrace.learning.labs.OrbitLab
import ark.spacetrace.learning.labs.OrbitLabInput
import ark.spacetrace.learning.labs.OrbitOutcome
import ark.spacetrace.learning.labs.P2
import ark.spacetrace.learning.labs.PowerLab
import ark.spacetrace.learning.labs.SignalLab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The lab screens draw what the `:learning` labs compute. These tests pin the places where a
 * drawing could quietly disagree with the model: mapping kilometres to pixels, timing the orbit
 * dot, the power lab's shadow, and the signal lab's squeezed (not-to-scale) picture.
 */
class LabMathTest {
    private val r = LabConstants.EARTH_RADIUS_KM

    // ------------------------------------------------------------------------------ mapping

    @Test fun uniformFitKeepsShapeCentresAndFlipsY() {
        // A 2:1 box into a square canvas: the width limits the scale, the box is centred.
        val fit = UniformFit(-200.0, 200.0, -100.0, 100.0, 420f, 420f, paddingPx = 10f)
        assertEquals(1.0, fit.scale, 1e-12)                  // (420 - 2·10) / 400
        assertEquals(CanvasPoint(210f, 210f), fit.map(0.0, 0.0))
        assertEquals(CanvasPoint(10f, 210f), fit.map(-200.0, 0.0))
        assertEquals(CanvasPoint(410f, 210f), fit.map(200.0, 0.0))
        // y up in the lab, y down on the screen
        assertEquals(110f, fit.map(0.0, 100.0).y, 1e-4f)
        assertEquals(310f, fit.map(0.0, -100.0).y, 1e-4f)
        assertEquals(50f, fit.px(50.0), 1e-4f)
    }

    @Test fun stretchFitFillsTheCanvasAndKeepsStraightLinesStraight() {
        val fit = StretchFit(-3400.0, 3400.0, 5400.0, 7000.0, 680f, 400f)
        assertEquals(CanvasPoint(0f, 0f), fit.map(-3400.0, 7000.0))
        assertEquals(CanvasPoint(680f, 400f), fit.map(3400.0, 5400.0))
        assertEquals((400.0 / 1600.0) / (680.0 / 6800.0), fit.stretch, 1e-12)   // 2.5
        // An affine map keeps midpoints, so a line of sight drawn between two mapped points is the
        // mapped line of sight (what is blocked stays blocked, what touches stays touching).
        val a = P2(-1200.0, 6371.0)
        val b = P2(800.0, 6771.0)
        val m = fit.map(P2((a.x + b.x) / 2, (a.y + b.y) / 2))
        val ma = fit.map(a)
        val mb = fit.map(b)
        assertEquals((ma.x + mb.x) / 2, m.x, 1e-3f)
        assertEquals((ma.y + mb.y) / 2, m.y, 1e-3f)
    }

    @Test fun boundsGrowToHoldPointsAndCircles() {
        val b = Bounds.of(listOf(P2(1.0, 2.0), P2(-3.0, 5.0)))!!.includeCircle(0.0, 0.0, 10.0)
        assertEquals(Bounds(-10.0, 10.0, -10.0, 10.0), b)
        assertNull(Bounds.of(emptyList()))
    }

    // ---------------------------------------------------------------------------- orbit dot

    @Test fun dotIsOnTheLabsPathAtTheLabsTimes() {
        for (key in OrbitLab.presets.keys) {
            val res = OrbitLab.simulate(OrbitLab.presets.getValue(key), 400)
            for (i in res.path.indices step 37) {
                val q = pointAtMinute(res.path, res.pathMinutes, res.pathMinutes[i])
                assertEquals("$key point $i", 0.0, hypot(q.x - res.path[i].x, q.y - res.path[i].y), 1e-6)
            }
            assertEquals(res.path.first(), pointAtMinute(res.path, res.pathMinutes, -5.0))
            assertEquals(res.path.last(), pointAtMinute(res.path, res.pathMinutes, res.pathMinutes.last() + 5.0))
        }
    }

    @Test fun dotBetweenPointsIsOnTheChord() {
        val path = listOf(P2(0.0, 0.0), P2(10.0, 0.0), P2(10.0, 20.0))
        val t = listOf(0.0, 1.0, 3.0)
        assertEquals(P2(5.0, 0.0), pointAtMinute(path, t, 0.5))
        assertEquals(P2(10.0, 10.0), pointAtMinute(path, t, 2.0))
        assertEquals(0, lastIndexAtOrBefore(t, -1.0))
        assertEquals(1, lastIndexAtOrBefore(t, 1.0))
        assertEquals(1, lastIndexAtOrBefore(t, 2.9))
        assertEquals(2, lastIndexAtOrBefore(t, 3.0))
    }

    @Test fun aFullLapReturnsToTheStartAndRunsAreShort() {
        val res = OrbitLab.simulate(OrbitLabInput(400.0, 8.0), 400)
        assertEquals(OrbitOutcome.ORBIT, res.outcome)
        val back = pointAtMinute(res.path, res.pathMinutes, res.periodMinutes!!)
        assertEquals(0.0, hypot(back.x - res.path.first().x, back.y - res.path.first().y), 1e-6)
        // One lap on screen in 6–8 s (sped up), a fall or an escape no longer than that.
        assertTrue(orbitRunMillis(OrbitOutcome.ORBIT) in 6_000L..8_000L)
        for (o in OrbitOutcome.entries) assertTrue(orbitRunMillis(o) <= 8_000L)
    }

    // ------------------------------------------------------------------------------- power

    @Test fun drawnShadowIsTheLabsShadowForEveryPreset() {
        for ((key, config) in PowerLab.presets) {
            val radius = r + config.altitudeKm
            var a = 0.0
            while (a < 360.0) {
                val drawnSunlit = !inDrawnShadow(powerOrbitPoint(a, radius), r)
                assertEquals("$key at $a°", PowerLab.isSunlit(config.altitudeKm, config.betaAngleDeg, a), drawnSunlit)
                a += 0.25
            }
        }
    }

    @Test fun everySampleOfTheRunIsDrawnInTheRightLight() {
        for ((key, config) in PowerLab.presets) {
            val period = PowerLab.orbitPeriodMinutes(config.altitudeKm)
            val samples = PowerLab.simulate(config, 6.0, powerStepMinutes(period))
            assertTrue("$key: fits the lab's sample limit", samples.size <= PowerLab.MAX_SAMPLES)
            assertTrue("$key: about 200 samples per orbit", samples.size in 1000..1300)
            for (s in samples) {
                // Skip instants within a hair of the shadow's edge, where rounding decides.
                val q = powerOrbitPoint(s.orbitAngleDeg, r + config.altitudeKm)
                if (q.x > 0 && abs(abs(q.y) - r) < 1e-6) continue
                assertEquals("$key at ${s.minute} min", s.sunlit, !inDrawnShadow(q, r))
            }
        }
    }

    @Test fun powerPictureHasTheSunOnTheLeft() {
        val noon = powerOrbitPoint(0.0, 7000.0)
        val midnight = powerOrbitPoint(180.0, 7000.0)
        assertTrue(noon.x < 0 && abs(noon.y) < 1e-9)
        assertTrue(midnight.x > 0 && abs(midnight.y) < 1e-6)
        assertTrue(inDrawnShadow(midnight, r))
        assertFalse(inDrawnShadow(noon, r))
    }

    // ------------------------------------------------------------------------------ signal

    @Test fun signalPictureShowsWhatTheLabComputesAtEveryReachablePosition() {
        // The buttons move the satellite in 10° steps from the presets' angles.
        val starts = SignalLab.presets.values.map { it.satelliteAngleDeg }.toSet()
        for (s in starts) assertEquals("preset angle $s is on the 10° grid", 0.0, s % SignalPicture.STEP_DEG, 1e-9)
        val base = SignalLab.presets.getValue("default")
        for (relayOn in listOf(false, true)) {
            var angle = 0.0
            while (angle < 360.0) {
                val model = SignalLab.evaluate(base.copy(satelliteAngleDeg = angle, relayEnabled = relayOn)).path
                val drawn = SignalPicture.drawn(angle, relayOn, base.relayAngleDeg)
                val expected = when (model) {
                    LinkPath.DIRECT -> SignalPicture.Drawn.DIRECT
                    LinkPath.VIA_RELAY -> SignalPicture.Drawn.VIA_RELAY
                    LinkPath.BLOCKED -> SignalPicture.Drawn.BLOCKED
                }
                assertEquals("satellite at $angle°, relay ${if (relayOn) "on" else "off"}", expected, drawn)
                angle += SignalPicture.STEP_DEG
            }
        }
    }

    @Test fun signalPicturePresetsLookRight() {
        assertEquals(SignalPicture.Drawn.DIRECT, SignalPicture.drawn(10.0, false))
        assertEquals(SignalPicture.Drawn.BLOCKED, SignalPicture.drawn(120.0, false))
        assertEquals(SignalPicture.Drawn.VIA_RELAY, SignalPicture.drawn(120.0, true))
    }

    @Test fun edgeExitAndClosestPoint() {
        val e = edgeExit(CanvasPoint(50f, 50f), CanvasPoint(250f, 50f), 100f, 100f)
        assertNotNull(e)
        assertEquals(CanvasPoint(100f, 50f), e)
        assertNull(edgeExit(CanvasPoint(50f, 50f), CanvasPoint(60f, 60f), 100f, 100f))
        val c = closestToCentre(P2(-10.0, 5.0), P2(10.0, 5.0))
        assertEquals(P2(0.0, 5.0), c)
        assertEquals(P2(3.0, 4.0), closestToCentre(P2(3.0, 4.0), P2(6.0, 8.0)))
    }

    // ------------------------------------------------------------------------------- words

    @Test fun numbersAreWrittenWithUnits() {
        assertEquals("1,105 km", LabFormat.km(1105.4))
        assertEquals("35,786 km", LabFormat.km(35_786.0))
        assertEquals("7.7 km/s", LabFormat.kmPerS(7.6726))
        assertEquals("7.67 km/s", LabFormat.kmPerS(7.6726, 2))
        assertEquals("92 minutes", LabFormat.duration(92.41))
        assertEquals("1 minute", LabFormat.duration(1.2))
        assertEquals("60 minutes", LabFormat.duration(60.0))
        assertEquals("69 minutes", LabFormat.duration(69.33))     // the long-eclipse preset
        assertEquals("2 hours", LabFormat.duration(120.0))
        assertEquals("4 hours 43 minutes", LabFormat.duration(283.4))
        assertEquals("23 hours 56 minutes", LabFormat.duration(1436.06))
        assertEquals("under a minute", LabFormat.duration(0.2))
        assertEquals("38%", LabFormat.percent(0.37782))
        assertEquals("2.3 milliseconds", LabFormat.millis(2.31))
        assertEquals("254 milliseconds", LabFormat.millis(254.4))
        assertEquals("20°", LabFormat.degrees(20.3))
    }
}
