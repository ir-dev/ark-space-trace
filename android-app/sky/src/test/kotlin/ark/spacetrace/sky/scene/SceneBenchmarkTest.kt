package ark.spacetrace.sky.scene

import ark.spacetrace.sky.Demo
import ark.spacetrace.sky.SkyEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Timing of the scene's work on this JVM. The numbers are printed (they end up in the test
 * report's standard output and in docs/explore.md); the assertions are only coarse guards against
 * a slowdown by orders of magnitude, loose enough for a busy build machine.
 */
class SceneBenchmarkTest {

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
    fun `a whole catalogue is placed around the Earth in a few milliseconds`() {
        val demo = OrbitScene(Demo.engine)
        // a catalogue of 5000 usable objects: the demo's 429 element sets repeated under new numbers
        val usable = Demo.objects.filter { Demo.engine.has(it.id) }
        val many = (0 until 12).flatMap { copy ->
            usable.map { it.copy(id = it.id + 1_000_000_000L * copy, elements = it.elements!!.copy(catalogId = it.id + 1_000_000_000L * copy)) }
        }.take(5000)
        val big = OrbitScene(SkyEngine(many))
        assertEquals(429, demo.size)
        assertEquals(5000, big.size)

        var sink = 0L
        var i = 0
        fun batch(scene: OrbitScene) { sink += scene.states(Demo.generatedAt.plusSeconds(37L * (i++ % 500)))!!.okCount }
        repeat(150) { batch(demo); batch(big) } // warm-up
        val small = medianMillis(300) { batch(demo) }
        val large = medianMillis(300) { batch(big) }

        // one display frame: interpolate and scale every object
        val a = big.states(Demo.generatedAt)!!
        val b = big.states(Demo.generatedAt.plusSeconds(150))!!
        val out = FloatArray(3 * big.size)
        val ok = BooleanArray(big.size)
        repeat(300) { sink += SceneMotion.fill(a, b, -75.0, SceneScale.OVERVIEW, out, ok) }
        var u = 0
        val fill = medianMillis(600) { sink += SceneMotion.fill(a, b, -150.0 * ((u++ % 100) / 100.0), SceneScale.OVERVIEW, out, ok) }

        // hiding what is behind the Earth and finding screen pixels, as the renderer does each frame
        val view = SceneProjection(CameraMath.earthPose(20.0, 18.0, 7.2), 1080, 1400)
        val xy = FloatArray(2 * big.size)
        fun frame() {
            val eye = view.pose.eye
            for (k in 0 until big.size) {
                if (!ok[k]) continue
                val x = out[3 * k].toDouble()
                val y = out[3 * k + 1].toDouble()
                val z = out[3 * k + 2].toDouble()
                if (!EarthOcclusion.hidden(eye.x, eye.y, eye.z, x, y, z) && view.project(x, y, z, xy, 2 * k)) sink++
            }
        }
        repeat(300) { frame() }
        val project = medianMillis(600) { frame() }

        // the chosen object's lines
        repeat(30) { sink += demo.groundTrack(Demo.ISS, Demo.generatedAt)!!.pointCount + demo.orbitPath(Demo.ISS, Demo.generatedAt)!!.size }
        var k = 0
        val track = medianMillis(100) { sink += demo.groundTrack(Demo.ISS, Demo.generatedAt.plusSeconds(61L * k++))!!.pointCount }
        val path = medianMillis(100) { sink += demo.orbitPath(Demo.ISS, Demo.generatedAt.plusSeconds(61L * k++))!!.size }
        val single = DoubleArray(3)
        val one = medianMillis(2000) { if (demo.positionEcefKm(k++ % demo.size, Demo.generatedAt.plusSeconds(k.toLong()), single)) sink++ }
        val window = medianMillis(50) { sink += big.supportedWindow(Demo.generatedAt)!!.from.epochSecond }

        val runtime = "${System.getProperty("java.vm.name")} ${System.getProperty("java.version")}, ${System.getProperty("os.arch")}, ${Runtime.getRuntime().availableProcessors()} processors"
        println("scene timing on $runtime (one thread; median / 95th percentile / slowest)")
        println("  states, demo catalogue (429 usable objects):   %.3f / %.3f / %.3f ms".format(small.first, small.second, small.third))
        println("  states, 5000 usable objects:                   %.3f / %.3f / %.3f ms".format(large.first, large.second, large.third))
        println("  per frame, 5000 objects: interpolate + scale   %.3f / %.3f / %.3f ms".format(fill.first, fill.second, fill.third))
        println("  per frame, 5000 objects: occlusion + project   %.3f / %.3f / %.3f ms".format(project.first, project.second, project.third))
        println("  ground track, ISS, 361 samples:                %.3f / %.3f / %.3f ms".format(track.first, track.second, track.third))
        println("  orbit path, ISS, 181 samples:                  %.3f / %.3f / %.3f ms".format(path.first, path.second, path.third))
        println("  one object, exact position:                    %.5f / %.5f / %.5f ms".format(one.first, one.second, one.third))
        println("  supported window, 5000 objects:                %.3f / %.3f / %.3f ms".format(window.first, window.second, window.third))
        assertTrue(sink != 0L)
        assertTrue("median ${large.first} ms", large.first < 250.0)
        assertTrue("median ${fill.first} ms", fill.first < 16.0)
        assertTrue("median ${project.first} ms", project.first < 16.0)
    }
}
