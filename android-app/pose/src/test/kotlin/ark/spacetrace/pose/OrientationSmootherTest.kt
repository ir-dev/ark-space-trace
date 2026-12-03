package ark.spacetrace.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.math.sqrt

class OrientationSmootherTest {

    private val ms = 1_000_000L
    private val base = Quaternion.fromAxisAngle(V3(0.3, 1.0, -0.2), 0.8) // some pose, not special
    private fun turned(deg: Double, axis: V3 = V3.UP): Quaternion =
        Quaternion.fromAxisAngle(axis, Math.toRadians(deg)) * base

    private fun degBetween(a: Quaternion, b: Quaternion) = Math.toDegrees(a.angleTo(b))

    @Test
    fun firstSampleIsTakenAsIs() {
        val s = OrientationSmoother()
        assertNull(s.current)
        val out = s.update(base, 5_000 * ms)
        assertEquals(0.0, degBetween(base, out), 1e-12)
        assertEquals(out, s.current)
    }

    @Test
    fun convergesToAConstantInputAlongAnExponential() {
        // Step of 10 degrees (below the 25 degree snap), 50 Hz samples, tau = 80 ms.
        val s = OrientationSmoother(timeConstantMs = 80.0, snapDeg = 25.0)
        var t = 1_000 * ms
        s.update(base, t)
        val target = turned(10.0)
        var out = base
        for (i in 1..200) {
            t += 20 * ms
            out = s.update(target, t)
            // After i steps of 20 ms the remaining error is 10 * exp(-i * 20 / 80) degrees, exactly.
            if (i <= 60) assertEquals("after ${i * 20} ms", 10.0 * exp(-i * 20.0 / 80.0), degBetween(out, target), 1e-9)
            assertEquals("unit length", 1.0, out.norm(), 1e-14)
        }
        assertEquals("one time constant leaves 1/e", 10.0 / Math.E, 10.0 * exp(-4 * 20.0 / 80.0), 1e-12)
        assertEquals("converged", 0.0, degBetween(out, target), 1e-9)
    }

    @Test
    fun responseDependsOnElapsedTimeNotOnSampleRate() {
        // 80 ms later the error is 1/e of the step whether that time came as 1, 4 or 16 samples.
        for (steps in intArrayOf(1, 4, 16)) {
            val s = OrientationSmoother(timeConstantMs = 80.0)
            var t = 0L
            s.update(base, t)
            val target = turned(8.0)
            var out = base
            repeat(steps) {
                t += 80 * ms / steps
                out = s.update(target, t)
            }
            assertEquals("$steps samples", 8.0 / Math.E, degBetween(out, target), 1e-9)
        }
    }

    @Test
    fun negatedQuaternionIsTheSameOrientationNoSpin() {
        val s = OrientationSmoother()
        var t = 0L
        s.update(base, t)
        val minus = Quaternion(-base.w, -base.x, -base.y, -base.z)
        // Alternate q and -q, as a sensor that flips sign across w = 0 would: the output must not move.
        for (i in 1..50) {
            t += 20 * ms
            val out = s.update(if (i % 2 == 0) base else minus, t)
            assertEquals("step $i", 0.0, degBetween(out, base), 1e-10)
        }
        // And a small real step delivered with the opposite sign is followed the short way.
        val target = turned(6.0)
        val minusTarget = Quaternion(-target.w, -target.x, -target.y, -target.z)
        t += 20 * ms
        val out = s.update(minusTarget, t)
        val expectedRemaining = 6.0 * exp(-20.0 / 80.0)
        assertEquals(expectedRemaining, degBetween(out, target), 1e-9)
        assertEquals(6.0 - expectedRemaining, degBetween(out, base), 1e-9)
    }

    @Test
    fun snapsOnALargeJump() {
        val s = OrientationSmoother(timeConstantMs = 80.0, snapDeg = 25.0)
        var t = 0L
        s.update(base, t)
        t += 20 * ms
        // 24.9 degrees: smoothed (moves only part of the way).
        val nearly = s.update(turned(24.9), t)
        assertEquals(24.9 * exp(-0.25), degBetween(nearly, turned(24.9)), 1e-9)
        // From here, a sample 40 degrees away from the state: taken at once.
        s.reset()
        s.update(base, t)
        t += 20 * ms
        val jumped = s.update(turned(40.0), t)
        assertEquals(0.0, degBetween(jumped, turned(40.0)), 1e-12)
        // 180 degrees (the worst case for interpolation) also snaps cleanly.
        t += 20 * ms
        val flipped = s.update(turned(220.0), t)
        assertEquals(0.0, degBetween(flipped, turned(220.0)), 1e-9)
        assertTrue(flipped.isFinite)
    }

    @Test
    fun snapsAfterATimeGapOrWhenTimeRunsBackwards() {
        val s = OrientationSmoother(timeConstantMs = 80.0, snapDeg = 25.0, maxGapMs = 500.0)
        var t = 10_000 * ms
        s.update(base, t)
        // 499 ms later: still filtered (alpha = 1 - exp(-499/80), nearly but not exactly there).
        t += 499 * ms
        val filtered = s.update(turned(10.0), t)
        assertEquals(10.0 * exp(-499.0 / 80.0), degBetween(filtered, turned(10.0)), 1e-9)
        assertTrue(degBetween(filtered, turned(10.0)) > 0.01)
        // 501 ms gap: snap.
        t += 501 * ms
        assertEquals(0.0, degBetween(s.update(turned(20.0), t), turned(20.0)), 1e-12)
        // Timestamp earlier than the previous one (sensor restarted): snap, and carry on from there.
        t -= 3_000 * ms
        assertEquals(0.0, degBetween(s.update(turned(15.0), t), turned(15.0)), 1e-12)
        t += 20 * ms
        assertEquals(5.0 * exp(-0.25), degBetween(s.update(turned(10.0), t), turned(10.0)), 1e-9)
    }

    @Test
    fun identicalSamplesAndZeroTimeStepProduceNoNaN() {
        val s = OrientationSmoother()
        var t = 0L
        var out = s.update(base, t)
        repeat(100) {
            t += 20 * ms
            out = s.update(base, t)
            assertTrue(out.isFinite)
        }
        assertEquals(0.0, degBetween(out, base), 1e-12)
        // Two events with the same timestamp: alpha = 0, the state stays where it is.
        s.update(turned(5.0), t)
        assertEquals(0.0, degBetween(s.current!!, base), 1e-12)
        assertTrue(s.current!!.isFinite)
    }

    @Test
    fun badSamplesAreIgnored() {
        val s = OrientationSmoother()
        val nan = Quaternion(Double.NaN, 0.0, 0.0, 1.0)
        // No state yet: the bad sample is handed back, not replaced by an invented orientation.
        assertTrue(s.update(nan, 0L).w.isNaN())
        assertNull(s.current)
        s.update(base, 0L)
        assertEquals(base, s.update(nan, 20 * ms))
        assertEquals(base, s.update(Quaternion(0.0, 0.0, 0.0, 0.0), 40 * ms))
        assertEquals(base, s.current)
        // Samples that are not unit length are normalised first.
        s.reset()
        val scaled = Quaternion(base.w * 3, base.x * 3, base.y * 3, base.z * 3)
        assertEquals(1.0, s.update(scaled, 0L).norm(), 1e-15)
    }

    @Test
    fun resetForgetsTheState() {
        val s = OrientationSmoother()
        s.update(base, 0L)
        s.reset()
        assertNull(s.current)
        // After reset even a small step is taken at once.
        val out = s.update(turned(3.0), 20 * ms)
        assertEquals(0.0, degBetween(out, turned(3.0)), 1e-12)
    }

    @Test
    fun lagBehindAConstantTurnMatchesTheDocumentedFormula() {
        // Device turning at 30 deg/s about a tilted axis, 50 Hz samples, tau = 80 ms.
        // Documented steady-state lag: omega * dt * (1 - alpha) / alpha, alpha = 1 - exp(-dt/tau).
        val omega = 30.0
        val dtMs = 20.0
        val tau = 80.0
        val axis = V3(0.2, -0.5, 1.0)
        val s = OrientationSmoother(timeConstantMs = tau)
        var t = 0L
        s.update(turned(0.0, axis), t)
        var lag = 0.0
        for (i in 1..400) { // 8 s = 100 time constants
            t += (dtMs * ms).toLong()
            val truth = turned(omega * i * dtMs / 1000.0, axis)
            val out = s.update(truth, t)
            lag = degBetween(out, truth)
            assertTrue("lag never exceeds its steady state", lag <= 2.2)
        }
        val alpha = 1 - exp(-dtMs / tau)
        val expected = omega * (dtMs / 1000.0) * (1 - alpha) / alpha
        assertEquals(2.11249, expected, 1e-5) // the "2.1 degrees" quoted in the documentation
        assertEquals(expected, lag, 1e-9)
        // Close to the continuous-time rule of thumb omega * (tau - dt/2) = 2.1 degrees.
        assertEquals(omega * (tau - dtMs / 2) / 1000.0, expected, 0.02)
        // Once the device stops, the lag decays by 1/e per time constant.
        val stopped = turned(omega * 400 * dtMs / 1000.0, axis)
        repeat(4) {
            t += (dtMs * ms).toLong()
            s.update(stopped, t)
        }
        assertEquals(expected / Math.E, degBetween(s.current!!, stopped), 1e-9)
    }

    @Test
    fun jitterIsReducedByTheDocumentedFactor() {
        // Still device, sensor noise of 0.5 degrees RMS about the vertical (deterministic seed).
        // For independent noise a first-order filter leaves sqrt(alpha / (2 - alpha)) of it: 35 % here.
        val rnd = java.util.Random(7L)
        val s = OrientationSmoother(timeConstantMs = 80.0)
        var t = 0L
        s.update(base, t)
        var sumIn = 0.0
        var sumOut = 0.0
        val n = 40_000
        for (i in 1..n) {
            t += 20 * ms
            val noiseDeg = 0.5 * rnd.nextGaussian()
            val out = s.update(turned(noiseDeg), t)
            // signed heading error of the output about the same axis
            val d = out * base.conjugate()
            val outDeg = Math.toDegrees(2 * Math.atan2(d.z, d.w))
            sumIn += noiseDeg * noiseDeg
            sumOut += outDeg * outDeg
        }
        val alpha = 1 - exp(-20.0 / 80.0)
        val ratio = sqrt(sumOut / sumIn)
        assertEquals(0.3527, sqrt(alpha / (2 - alpha)), 1e-4)
        assertEquals(sqrt(alpha / (2 - alpha)), ratio, 0.01)
    }

    @Test
    fun zeroTimeConstantMeansNoSmoothing() {
        val s = OrientationSmoother(timeConstantMs = 0.0)
        s.update(base, 0L)
        assertEquals(0.0, degBetween(s.update(turned(7.0), 20 * ms), turned(7.0)), 1e-12)
    }
}
