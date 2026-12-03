package ark.spacetrace.learning.labs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PowerLabTest {

    /**
     * Independent shadow test with 3D vectors. The orbit lies in the x–y plane; the Sun is in the
     * direction ŝ = (cos β, 0, sin β). The satellite is in the cylindrical shadow when it is on the
     * night side (r·ŝ < 0) and its distance from the Sun–Earth line is less than R.
     */
    private fun inShadowByVectors(altitudeKm: Double, betaDeg: Double, angleDeg: Double): Boolean {
        val r = TEST_R + altitudeKm
        val th = angleDeg * PI / 180.0
        val b = betaDeg * PI / 180.0
        val px = r * cos(th); val py = r * sin(th); val pz = 0.0
        val sx = cos(b); val sy = 0.0; val sz = sin(b)
        val along = px * sx + py * sy + pz * sz
        val ox = px - along * sx; val oy = py - along * sy; val oz = pz - along * sz
        return along < 0.0 && sqrt(ox * ox + oy * oy + oz * oz) < TEST_R
    }

    /** Eclipse fraction from the vector test alone, by bisecting for the shadow's edge. */
    private fun fractionByVectors(altitudeKm: Double, betaDeg: Double): Double {
        if (!inShadowByVectors(altitudeKm, betaDeg, 180.0)) return 0.0
        var lit = 90.0
        var dark = 180.0
        repeat(80) {
            val mid = (lit + dark) / 2.0
            if (inShadowByVectors(altitudeKm, betaDeg, mid)) dark = mid else lit = mid
        }
        return (180.0 - lit) / 180.0
    }

    @Test
    fun eclipseFractionAt500KmIsAsinROverRDividedByPi() {
        // r = 6371 + 500 = 6871 km; R/r = 0.927230; asin = 1.186948 rad = 68.007°; ÷ π = 0.37782
        val expected = asin(TEST_R / (TEST_R + 500.0)) / PI
        assertEquals(0.37782, expected, 1e-5)
        assertEquals(expected, PowerLab.eclipseFraction(500.0), 1e-12)
        assertEquals(expected, PowerLab.eclipseFraction(500.0, 0.0), 1e-12)
        assertEquals(expected, fractionByVectors(500.0, 0.0), 1e-9)
    }

    @Test
    fun eclipseFractionMatchesIndependentGeometryForManyHeightsAndBetaAngles() {
        for (h in listOf(100.0, 500.0, 1200.0, 20_000.0, 35_786.0, 40_000.0)) {
            for (beta in listOf(-80.0, -30.0, -5.0, 0.0, 3.0, 8.0, 20.0, 45.0, 60.0, 67.0, 75.0, 90.0)) {
                assertEquals("h=$h beta=$beta", fractionByVectors(h, beta), PowerLab.eclipseFraction(h, beta), 1e-9)
            }
        }
    }

    @Test
    fun isSunlitMatchesIndependentGeometry() {
        for (h in listOf(100.0, 500.0, 35_786.0)) for (beta in listOf(0.0, 5.0, 30.0, 65.0, 80.0, -40.0)) {
            val half = PowerLab.eclipseFraction(h, beta) * 180.0
            var angle = -720.0
            while (angle <= 720.0) {
                val folded = ((angle % 360.0) + 360.0) % 360.0
                val nearEdge = abs(abs(folded - 180.0) - half) < 1e-6
                if (!nearEdge) {
                    assertEquals("h=$h beta=$beta angle=$angle", !inShadowByVectors(h, beta, angle), PowerLab.isSunlit(h, beta, angle))
                }
                angle += 0.37
            }
        }
        assertTrue(PowerLab.isSunlit(500.0, 0.0, 0.0))
        assertFalse(PowerLab.isSunlit(500.0, 0.0, 180.0))
        assertFalse(PowerLab.isSunlit(500.0, 0.0, 540.0))
        assertFalse(PowerLab.isSunlit(500.0, 0.0, -180.0))
        assertTrue(PowerLab.isSunlit(500.0, 0.0, Double.NaN))       // NaN is read as 0°, the sunlit side
    }

    @Test
    fun noEclipseBeyondTheCriticalBetaAngle() {
        // β* = asin(R/r) = asin(6371/6871) = 68.007°
        val critical = PowerLab.criticalBetaAngleDeg(500.0)
        assertEquals(68.007, critical, 0.001)
        assertEquals(asin(TEST_R / (TEST_R + 500.0)) * 180.0 / PI, critical, 1e-12)
        assertTrue(PowerLab.eclipseFraction(500.0, critical - 0.01) > 0.0)
        assertEquals(0.0, PowerLab.eclipseFraction(500.0, critical + 0.01), 0.0)
        assertEquals(0.0, PowerLab.eclipseFraction(500.0, -(critical + 0.01)), 0.0)
        assertEquals(0.0, PowerLab.eclipseFraction(500.0, 90.0), 0.0)
        assertEquals(0.0, PowerLab.eclipseFraction(500.0, -90.0), 0.0)
        assertEquals(PowerLab.eclipseFraction(500.0, 25.0), PowerLab.eclipseFraction(500.0, -25.0), 0.0)
        var angle = 0.0
        while (angle < 360.0) { assertTrue(PowerLab.isSunlit(500.0, 70.0, angle)); angle += 1.0 }
        val samples = PowerLab.simulate(PowerLabConfig(betaAngleDeg = 70.0))
        assertTrue(samples.all { it.sunlit })
        // The shadow shrinks steadily as beta grows.
        var previous = 1.0
        for (beta in 0..68) {
            val f = PowerLab.eclipseFraction(500.0, beta.toDouble())
            assertTrue(f < previous)
            previous = f
        }
    }

    @Test
    fun periodAt500Km() {
        // T = 2π·√(6871³/398600.4418) = 5668.1 s = 94.47 min
        assertEquals(94.47, PowerLab.orbitPeriodMinutes(500.0), 0.005)
        val r = TEST_R + 500.0
        assertEquals(2.0 * PI * sqrt(r * r * r / TEST_MU) / 60.0, PowerLab.orbitPeriodMinutes(500.0), 1e-9)
    }

    @Test
    fun presetsHaveExactlyTheAgreedKeys() {
        assertEquals(listOf("default", "long-eclipse", "small-battery"), PowerLab.presets.keys.toList())
        assertEquals(PowerLabConfig(), PowerLab.presets.getValue("default"))
        for (config in PowerLab.presets.values) assertEquals(config, PowerLab.sanitize(config))
    }

    @Test
    fun energyBookkeepingWithoutLimitsIsPanelTimesSunlitTimeMinusLoadTimesTotalTime() {
        // A battery too big to fill or empty: after N whole orbits
        //   Δenergy = N·T·(P·(1 − f) − L)   [W·s → Wh by ÷3600]
        val config = PowerLabConfig(batteryCapacityWh = 10_000.0, startChargeFraction = 0.5)
        val periodS = PowerLab.orbitPeriodMinutes(500.0) * 60.0
        val f = asin(TEST_R / (TEST_R + 500.0)) / PI
        for (orbits in listOf(1.0, 3.0, 7.0)) {
            val samples = PowerLab.simulate(config, orbits = orbits)
            val expected = orbits * periodS * (100.0 * (1.0 - f) - 60.0) / 3600.0
            assertEquals(expected, samples.last().batteryWh - samples.first().batteryWh, 1e-9)
            assertEquals(orbits * periodS / 60.0, samples.last().minute, 1e-9)
        }
        assertEquals(5000.0, PowerLab.simulate(config).first().batteryWh, 0.0)
    }

    /** Brute force: tiny fixed steps, shadow decided by the independent vector test, clamp each step. */
    private fun bruteForce(c: PowerLabConfig, minutes: List<Double>): List<Double> {
        val periodS = run { val r = TEST_R + c.altitudeKm; 2.0 * PI * sqrt(r * r * r / TEST_MU) }
        val dt = 0.02
        var battery = c.startChargeFraction * c.batteryCapacityWh
        var t = 0.0
        val out = ArrayList<Double>()
        for (minute in minutes) {
            val target = minute * 60.0
            while (t < target - 1e-9) {
                val step = minOf(dt, target - t)
                val angle = ((t + step / 2.0) / periodS * 360.0) % 360.0
                val generation = if (inShadowByVectors(c.altitudeKm, c.betaAngleDeg, angle)) 0.0 else c.panelPowerW
                battery = (battery + (generation - c.loadW) * step / 3600.0).coerceIn(0.0, c.batteryCapacityWh)
                t += step
            }
            out += battery
        }
        return out
    }

    @Test
    fun batteryLevelEqualsTheClampedIntegralOfGenerationMinusLoad() {
        val configs = listOf(
            PowerLab.presets.getValue("default"),
            PowerLab.presets.getValue("small-battery"),
            PowerLabConfig(panelPowerW = 70.0, loadW = 55.0, batteryCapacityWh = 30.0, startChargeFraction = 0.2, betaAngleDeg = 40.0),
            PowerLabConfig(altitudeKm = 1500.0, panelPowerW = 40.0, loadW = 50.0, batteryCapacityWh = 15.0),
        )
        for (config in configs) {
            val samples = PowerLab.simulate(config, orbits = 2.0, stepMinutes = 3.0)
            val brute = bruteForce(config, samples.map { it.minute })
            for (i in samples.indices) {
                // Each crossing of the shadow's edge can cost the brute force at most one 0.02 s step
                // at 100 W = 0.0006 Wh; four crossings in two orbits → allow 0.005 Wh.
                assertEquals("$config minute ${samples[i].minute}", brute[i], samples[i].batteryWh, 0.005)
            }
        }
    }

    @Test
    fun resultDoesNotDependOnTheStepLength() {
        val config = PowerLab.presets.getValue("small-battery")
        val coarse = PowerLab.simulate(config, orbits = 3.0, stepMinutes = 6.0)
        val fine = PowerLab.simulate(config, orbits = 3.0, stepMinutes = 0.5)
        for (sample in coarse) {
            val twin = fine.minBy { abs(it.minute - sample.minute) }
            assertEquals(sample.minute, twin.minute, 1e-9)
            assertEquals(sample.batteryWh, twin.batteryWh, 1e-9)
            assertEquals(sample.state, twin.state)
        }
    }

    @Test
    fun defaultSatelliteCopes() {
        val samples = PowerLab.simulate(PowerLabConfig())
        assertTrue(samples.all { it.loadMet })
        assertTrue(samples.none { it.state == BatteryState.EMPTY })
        assertTrue(samples.any { it.state == BatteryState.FULL })
        assertTrue(samples.any { it.state == BatteryState.CHARGING })
        assertTrue(samples.any { it.state == BatteryState.DISCHARGING })
        assertEquals(0.8, samples.first().batteryFraction, 1e-12)
        val summary = PowerLab.summary(PowerLabConfig())
        assertEquals(PowerOutcome.KEEPS_GOING, summary.outcome)
        assertTrue(summary.loadAlwaysMet)
        assertEquals(0.0, summary.minutesLoadNotMet, 0.0)
        // One eclipse: 0.37782 × 94.469 min = 35.69 min at 60 W = 35.69 Wh out of a full 50 Wh battery.
        assertEquals(35.69, summary.eclipseMinutesPerOrbit, 0.01)
        assertEquals((50.0 - 35.692) / 50.0, summary.minBatteryFraction, 1e-4)
        // Per orbit: 100 W × 58.78 min − 60 W × 94.47 min = +3.50 Wh
        assertEquals((100.0 * (94.469 - 35.692) - 60.0 * 94.469) / 60.0, summary.orbitEnergyBalanceWh, 0.01)
    }

    @Test
    fun smallBatteryRunsEmptyInEclipseAndTheLoadIsNotMet() {
        val config = PowerLab.presets.getValue("small-battery")
        assertEquals(60.0, config.loadW, 0.0)          // the default load
        val samples = PowerLab.simulate(config)
        val empty = samples.filter { it.state == BatteryState.EMPTY }
        assertTrue(empty.isNotEmpty())
        for (s in empty) {
            assertFalse(s.sunlit)
            assertFalse(s.loadMet)
            assertEquals(0.0, s.batteryWh, 0.0)
            assertEquals(0.0, s.batteryFraction, 0.0)
            assertEquals(0.0, s.generationW, 0.0)
            assertEquals(PowerExplanation.SHADOW_BATTERY_EMPTY, s.explanation)
        }
        // loadMet is false exactly when the battery is empty and the panels cannot cover the load.
        for (s in samples) assertEquals(!(s.batteryWh <= 0.0 && s.generationW < s.loadW), s.loadMet)
        assertTrue(samples.filter { it.sunlit }.all { it.loadMet })

        val summary = PowerLab.summary(config)
        assertEquals(PowerOutcome.RAN_EMPTY_BATTERY_TOO_SMALL, summary.outcome)
        assertFalse(summary.loadAlwaysMet)
        assertEquals(0.0, summary.minBatteryFraction, 0.0)
        // Each eclipse lasts 35.69 min; a full 20 Wh battery feeds 60 W for 20 min; 15.69 min short,
        // three eclipses in three orbits.
        assertEquals(3.0 * (35.692 - 20.0), summary.minutesLoadNotMet, 0.01)
    }

    @Test
    fun longEclipsePresetHasALongerShadowPassButASmallerShadowShare() {
        val long = PowerLab.summary(PowerLab.presets.getValue("long-eclipse"))
        val normal = PowerLab.summary(PowerLab.presets.getValue("default"))
        // asin(6371/42157)/π = 0.04829; × 1435.70 min = 69.33 min
        assertEquals(0.04829, long.eclipseFraction, 1e-5)
        assertEquals(1435.70, long.periodMinutes, 0.01)
        assertEquals(69.33, long.eclipseMinutesPerOrbit, 0.01)
        assertTrue(long.eclipseMinutesPerOrbit > 1.9 * normal.eclipseMinutesPerOrbit)
        assertTrue(long.eclipseFraction < normal.eclipseFraction)
        assertTrue(long.loadAlwaysMet)
        assertEquals(PowerOutcome.KEEPS_GOING, long.outcome)
        // Up there the shadow is only reached when the Sun is within 8.69° of the orbit plane.
        assertEquals(8.69, PowerLab.criticalBetaAngleDeg(35_786.0), 0.01)
        // The same satellite with the default 50 Wh battery would not last 69 minutes at 60 W.
        val smaller = PowerLab.summary(PowerLab.presets.getValue("long-eclipse").copy(batteryCapacityWh = 50.0))
        assertEquals(PowerOutcome.RAN_EMPTY_BATTERY_TOO_SMALL, smaller.outcome)
    }

    @Test
    fun runOutcomesNameTheRightCause() {
        // Panels too small: 100 W for 62% of the orbit cannot feed 80 W all the time.
        assertEquals(PowerOutcome.RAN_EMPTY_PANEL_TOO_SMALL, PowerLab.summary(PowerLabConfig(loadW = 80.0), orbits = 6.0).outcome)
        // The same shortfall with a huge battery: fine for now, but draining.
        val draining = PowerLab.summary(PowerLabConfig(loadW = 80.0, batteryCapacityWh = 5000.0))
        assertEquals(PowerOutcome.MET_SO_FAR_BUT_DRAINING, draining.outcome)
        assertTrue(draining.orbitEnergyBalanceWh < 0.0)
        // Started empty: runs out in the first eclipse only.
        val low = PowerLabConfig(startChargeFraction = 0.0)
        assertEquals(PowerOutcome.RAN_EMPTY_STARTED_LOW, PowerLab.summary(low).outcome)
        val samples = PowerLab.simulate(low, orbits = 4.0)
        val period = PowerLab.orbitPeriodMinutes(500.0)
        assertTrue(samples.any { !it.loadMet && it.minute < period })
        assertTrue(samples.filter { it.minute > period }.all { it.loadMet })
    }

    @Test
    fun holdingWhenPanelsExactlyMatchTheLoad() {
        val samples = PowerLab.simulate(PowerLabConfig(panelPowerW = 60.0, loadW = 60.0, betaAngleDeg = 80.0))
        assertTrue(samples.all { it.state == BatteryState.HOLDING && it.loadMet && it.sunlit })
        assertTrue(samples.all { it.batteryWh == 40.0 })
        assertTrue(samples.all { it.explanation == PowerExplanation.SUNLIGHT_STEADY })
        // Nothing switched on, in shadow: resting.
        val idle = PowerLab.simulate(PowerLabConfig(loadW = 0.0, panelPowerW = 0.0))
        assertTrue(idle.filter { !it.sunlit }.all { it.explanation == PowerExplanation.SHADOW_RESTING && it.loadMet })
        // Load above the panels, in sunlight with charge left: the battery helps.
        val helping = PowerLab.simulate(PowerLabConfig(loadW = 120.0, betaAngleDeg = 80.0), orbits = 0.1)
        assertTrue(helping.all { it.state == BatteryState.DISCHARGING && it.explanation == PowerExplanation.SUNLIGHT_BATTERY_HELPING })
        val starved = PowerLab.simulate(PowerLabConfig(loadW = 120.0, betaAngleDeg = 80.0), orbits = 3.0).last()
        assertEquals(BatteryState.EMPTY, starved.state)
        assertEquals(PowerExplanation.SUNLIGHT_NOT_ENOUGH_POWER, starved.explanation)
        assertFalse(starved.loadMet)
    }

    @Test
    fun samplesAreWellFormed() {
        for (config in PowerLab.presets.values) {
            val samples = PowerLab.simulate(config)
            val clean = PowerLab.sanitize(config)
            assertEquals(0.0, samples.first().minute, 0.0)
            assertEquals(0.0, samples.first().orbitAngleDeg, 0.0)
            assertEquals(3.0 * PowerLab.orbitPeriodMinutes(clean.altitudeKm), samples.last().minute, 1e-9)
            for (i in 1 until samples.size) assertTrue(samples[i].minute > samples[i - 1].minute)
            for (s in samples) {
                assertTrue(s.batteryWh in 0.0..clean.batteryCapacityWh)
                assertTrue(s.batteryFraction in 0.0..1.0)
                assertEquals(s.batteryWh / clean.batteryCapacityWh, s.batteryFraction, 1e-12)
                assertTrue(s.orbitAngleDeg >= 0.0 && s.orbitAngleDeg < 360.0)
                assertEquals(if (s.sunlit) clean.panelPowerW else 0.0, s.generationW, 0.0)
                assertEquals(clean.loadW, s.loadW, 0.0)
                assertEquals(PowerLab.isSunlit(clean.altitudeKm, clean.betaAngleDeg, s.orbitAngleDeg), s.sunlit)
                assertChildFriendly(s.explain())
            }
            assertChildFriendly(PowerLab.summary(config).explain())
            assertEquals(samples, PowerLab.simulate(config))       // deterministic
        }
        // 0.5-minute steps over three 94.47-minute orbits: 566 whole steps plus the exact end.
        assertEquals(568, PowerLab.simulate(PowerLabConfig()).size)
    }

    @Test
    fun inputsAreClampedAndNeverProduceNaN() {
        val odd = listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -1.0, 0.0, 1e300, -1e300)
        for (a in odd) for (b in odd) {
            val config = PowerLabConfig(altitudeKm = a, panelPowerW = b, loadW = a, batteryCapacityWh = b, startChargeFraction = a, betaAngleDeg = b)
            val samples = PowerLab.simulate(config, orbits = b, stepMinutes = a)
            assertTrue(samples.size in 2..PowerLab.MAX_SAMPLES)
            for (s in samples) {
                listOf(s.minute, s.orbitAngleDeg, s.generationW, s.loadW, s.batteryWh, s.batteryFraction).forEach { assertFinite("$config", it) }
            }
            val summary = PowerLab.summary(config, orbits = b, stepMinutes = a)
            listOf(summary.periodMinutes, summary.eclipseFraction, summary.eclipseMinutesPerOrbit, summary.minBatteryFraction,
                summary.minutesLoadNotMet, summary.orbitEnergyBalanceWh).forEach { assertFinite("$config", it) }
            assertFinite("fraction", PowerLab.eclipseFraction(a, b))
            assertTrue(PowerLab.eclipseFraction(a, b) in 0.0..0.5)
            PowerLab.isSunlit(a, b, a)
            assertFinite("period", PowerLab.orbitPeriodMinutes(a))
            assertFinite("critical", PowerLab.criticalBetaAngleDeg(a))
        }
        assertEquals(PowerLabConfig(), PowerLab.sanitize(PowerLabConfig(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN)))
        val clamped = PowerLab.sanitize(PowerLabConfig(-5.0, -5.0, 1e9, 0.0, 7.0, 400.0))
        assertEquals(PowerLabConfig(100.0, 0.0, 10_000.0, 1.0, 1.0, 90.0), clamped)
        // The longest run at the finest step is capped.
        assertEquals(PowerLab.MAX_SAMPLES, PowerLab.simulate(PowerLabConfig(altitudeKm = 40_000.0), orbits = 20.0, stepMinutes = 0.1).size)
    }
}
