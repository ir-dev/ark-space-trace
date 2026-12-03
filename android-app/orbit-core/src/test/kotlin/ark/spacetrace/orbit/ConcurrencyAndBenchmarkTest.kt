package ark.spacetrace.orbit

import ark.spacetrace.orbit.sgp4.Sgp4Scratch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Thread safety of a shared propagator, and the cost of the bulk path. */
class ConcurrencyAndBenchmarkTest {

    @Test
    fun oneThreadSafePropagatorSharedByManyThreads() {
        val names = listOf("ISS_LIKE", "GEO_28626", "MOLNIYA_08195")
        val propagators = names.map { Fixtures.propagator(it) }
        // times in a scrambled order, forwards and backwards, so that a shared integrator state would show
        val times = DoubleArray(4000) { i -> ((i * 7919L) % 4000L - 2000L) * 13.7 }
        val expected = propagators.map { p -> times.map { p.propagateMinutes(it) } }
        val pool = Executors.newFixedThreadPool(8)
        try {
            val jobs = (0 until 8).map { worker ->
                pool.submit(Callable {
                    var mismatches = 0
                    val scratch = Sgp4Scratch() // one per thread, shared across the three propagators
                    val out = DoubleArray(6)
                    for (round in 0 until 3) {
                        for (j in times.indices) {
                            val i = (j * (worker + 3)) % times.size
                            for ((k, p) in propagators.withIndex()) {
                                val want = expected[k][i]
                                if (round == 0) {
                                    if (p.propagateMinutes(times[i]) != want) mismatches++
                                } else {
                                    val err = p.propagateInto(times[i], out, 0, withVelocity = true, scratch = if (round == 1) scratch else null)
                                    when (want) {
                                        is StateResult.Ok -> if (err != null || Vec3(out[0], out[1], out[2]) != want.positionTemeKm || Vec3(out[3], out[4], out[5]) != want.velocityTemeKmS) mismatches++
                                        is StateResult.Failed -> if (err != want.error) mismatches++
                                    }
                                }
                            }
                        }
                    }
                    mismatches
                })
            }
            val total = jobs.sumOf { it.get(120, TimeUnit.SECONDS) }
            TestSupport.report("concurrency", "8 threads x 3 propagators (near-Earth, 1-day resonant, 12-h resonant) x 3 x 4000 scrambled times: $total results differ from the single-threaded ones (bitwise comparison)")
            assertEquals(0, total)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun scratchReuseAcrossPropagatorsAndDirectionsIsExact() {
        // the deep-space scratch may be handed from one object to another and moved backwards in time:
        // the result must not depend on its history
        val geo = Fixtures.propagator("GEO_28626")
        val molniya = Fixtures.propagator("MOLNIYA_08195")
        val shared = Sgp4Scratch()
        val a = DoubleArray(6)
        val b = DoubleArray(6)
        val times = doubleArrayOf(0.0, 5000.0, 4000.0, -3000.0, 86000.0, 12.5, -86400.0, 720.0, 721.0, 719.0)
        for (t in times) {
            for (p in listOf(geo, molniya, geo)) {
                assertNull(p.propagateInto(t, a, 0, true, shared))
                assertNull(p.propagateInto(t, b, 0, true, Sgp4Scratch()))
                assertTrue("history-dependent result at $t", a.contentEquals(b))
            }
        }
    }

    @Test
    fun benchmarkOfTheBulkPath() {
        val near = Fixtures.propagator("ISS_LIKE")
        val deep = Fixtures.propagator("GEO_28626")
        val out = DoubleArray(3)
        val scratch = Sgp4Scratch()
        var sink = 0.0

        fun run(p: Sgp4Propagator, n: Int, spanMinutes: Double): Double {
            val start = System.nanoTime()
            var t = 0.0
            val dt = spanMinutes / n
            for (i in 0 until n) {
                if (p.propagateInto(t, out, 0, false, scratch) == null) sink += out[0]
                t += dt
            }
            return (System.nanoTime() - start).toDouble() / n
        }
        // warm-up, then the best of five runs (the usual way to quote a JVM micro-benchmark without a harness)
        repeat(5) {
            run(near, 200_000, 2880.0)
            run(deep, 200_000, 2880.0)
        }
        val nearNs = (0 until 5).minOf { run(near, 1_000_000, 2880.0) }
        val deepNs = (0 until 5).minOf { run(deep, 1_000_000, 2880.0) }

        // allocation per call on this thread (HotSpot only; reported, and asserted only when available)
        var nearBytes = -1.0
        var deepBytes = -1.0
        val bean = ManagementFactory.getThreadMXBean()
        if (bean is com.sun.management.ThreadMXBean && bean.isThreadAllocatedMemorySupported) {
            val id = Thread.currentThread().id
            val n = 200_000
            var before = bean.getThreadAllocatedBytes(id)
            run(near, n, 2880.0)
            nearBytes = (bean.getThreadAllocatedBytes(id) - before).toDouble() / n
            before = bean.getThreadAllocatedBytes(id)
            run(deep, n, 2880.0)
            deepBytes = (bean.getThreadAllocatedBytes(id) - before).toDouble() / n
        }
        val props = System.getProperty("java.vm.name") + " " + System.getProperty("java.version") + ", " + System.getProperty("os.arch")
        TestSupport.report(
            "benchmark",
            "propagateInto (position only, reused buffer and scratch), best of 5 x 1e6 calls after warm-up, $props: " +
                "near-Earth %.0f ns/propagation, deep-space (geosynchronous, 48 h span) %.0f ns/propagation; ".format(nearNs, deepNs) +
                "allocation %.2f / %.2f bytes per call (near / deep; -1 = not measurable on this JVM); checksum %.3e".format(nearBytes, deepBytes, sink),
        )
        assertTrue(sink.isFinite())
        // generous ceilings: a regression alarm, not a performance claim (CI machines vary)
        assertTrue("near-Earth $nearNs ns", nearNs < 50_000.0)
        assertTrue("deep-space $deepNs ns", deepNs < 100_000.0)
        if (nearBytes >= 0.0) {
            assertTrue("near-Earth path allocates $nearBytes bytes per call", nearBytes < 1.0)
            assertTrue("deep-space path allocates $deepBytes bytes per call", deepBytes < 1.0)
        }
    }
}
