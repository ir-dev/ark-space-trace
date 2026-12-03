package ark.spacetrace.sky

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Timing of [SkyEngine.snapshot] on this JVM. The numbers are printed (they end up in the test
 * report's standard output); the assertion is only a coarse guard against an accidental slowdown
 * by orders of magnitude, loose enough for a busy build machine.
 */
class SkyBenchmarkTest {

    private fun medianMillis(repeats: Int, block: () -> Unit): Triple<Double, Double, Double> {
        val times = DoubleArray(repeats) {
            val start = System.nanoTime()
            block()
            (System.nanoTime() - start) / 1.0e6
        }
        times.sort()
        return Triple(times[repeats / 2], times[(repeats * 95) / 100], times[repeats - 1])
    }

    @Test
    fun `a whole-catalogue snapshot takes a small part of a frame`() {
        val demo = Demo.engine
        // the demo catalogue has 980 objects of which 429 have elements; a second engine holds 980
        // usable ones (the same element sets under new numbers) to time the full count
        val padded = Demo.objects.filter { demo.has(it.id) }.let { usable ->
            (0 until 3).flatMap { copy -> usable.map { it.copy(id = it.id + 1_000_000_000L * copy, elements = it.elements!!.copy(catalogId = it.id + 1_000_000_000L * copy)) } }.take(980)
        }
        val full = SkyEngine(padded)
        assertEquals(429, demo.ids.size)
        assertEquals(980, full.ids.size)

        var sink = 0
        fun run(engine: SkyEngine, i: Int) {
            val s = engine.snapshot(Demo.generatedAt.plusSeconds(i.toLong()), Cities.all[i % Cities.all.size])
            sink += s.objects.size + s.stars.size
        }
        repeat(400) { run(demo, it); run(full, it) } // warm-up
        var i = 0
        val a = medianMillis(400) { run(demo, i++) }
        val b = medianMillis(400) { run(full, i++) }
        val runtime = "${System.getProperty("java.vm.name")} ${System.getProperty("java.version")}, ${System.getProperty("os.arch")}, ${Runtime.getRuntime().availableProcessors()} processors"
        println("snapshot timing on $runtime (400 runs after 400 warm-up runs, one thread; Moon and 58 stars included)")
        println("  demo catalogue, 429 usable of 980 objects: median %.3f ms, 95th percentile %.3f ms, slowest %.3f ms".format(a.first, a.second, a.third))
        println("  980 usable objects:                        median %.3f ms, 95th percentile %.3f ms, slowest %.3f ms".format(b.first, b.second, b.third))
        assertTrue(sink > 0)
        assertTrue("median ${b.first} ms", b.first < 100.0)
    }

    @Test
    fun `building the engine and drawing one pass are background-thread work of milliseconds`() {
        repeat(5) { SkyEngine(Demo.objects) }
        val build = medianMillis(15) { SkyEngine(Demo.objects) }
        val demo = Demo.engine
        var points = 0
        var k = 0
        fun pass(id: Long, city: ark.spacetrace.orbit.Geodetic) {
            points += demo.passTrack(id, city, Demo.generatedAt.plusSeconds(977L * (k++ % 50)))!!.points.size
        }
        // Himawari-8 stands over 140.7 E: it is in Sydney's sky all day
        repeat(60) { pass(Demo.ISS, Cities.all[it % Cities.all.size]); pass(40267L, Cities.SYDNEY) }
        val leo = medianMillis(120) { pass(Demo.ISS, Cities.all[k % Cities.all.size]) }
        val geo = medianMillis(120) { pass(40267L, Cities.SYDNEY) }
        var passes = 0
        repeat(20) { passes += (demo.passes(Demo.ISS, Cities.LONDON, Demo.generatedAt) as ark.spacetrace.orbit.PassSearchResult.Passes).passes.size }
        val search = medianMillis(60) { passes += (demo.passes(Demo.ISS, Cities.LONDON, Demo.generatedAt) as ark.spacetrace.orbit.PassSearchResult.Passes).passes.size }
        println("other timings (median / slowest):")
        println("  SkyEngine(980 catalogue objects, 429 propagators built): %.2f / %.2f ms".format(build.first, build.third))
        println("  passTrack, ISS (24 h search + path):                    %.2f / %.2f ms".format(leo.first, leo.third))
        println("  passTrack, geostationary (24 h path at the cap):        %.2f / %.2f ms".format(geo.first, geo.third))
        println("  passes, ISS, 48 h:                                      %.2f / %.2f ms".format(search.first, search.third))
        assertTrue(points > 0 && passes > 0)
        assertTrue(build.first < 2000.0 && leo.first < 2000.0 && geo.first < 2000.0)
    }
}
