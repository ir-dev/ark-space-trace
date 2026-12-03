package ark.spacetrace.sky.scene

import ark.spacetrace.orbit.Earth
import ark.spacetrace.orbit.Frames
import ark.spacetrace.orbit.Geodetic
import ark.spacetrace.orbit.Vec3
import java.util.Random
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Display scaling, camera geometry, projection, Earth occlusion and picking. */
class SceneViewTest {

    // ---------------------------------------------------------------------------------- scale

    @Test
    fun `true scale changes nothing and puts a geostationary satellite at 6_6 Earth radii`() {
        val geoRadiusKm = 42164.0 // geostationary radius
        assertEquals(6.61, SceneScaling.displayRadius(SceneScale.TRUE_SCALE, geoRadiusKm / SceneScaling.KM_PER_UNIT), 0.005)
        val out = FloatArray(3)
        SceneScaling.kmToScene(SceneScale.TRUE_SCALE, geoRadiusKm, 0.0, 0.0, out, 0)
        assertEquals(6.6107f, out[0], 1.0e-3f)
        for (rho in listOf(0.2, 1.0, 1.063, 4.17, 6.61, 30.0)) {
            assertEquals(rho, SceneScaling.displayRadius(SceneScale.TRUE_SCALE, rho), 0.0)
            assertEquals(rho, SceneScaling.trueRadius(SceneScale.TRUE_SCALE, rho), 0.0)
        }
        assertEquals(Earth.WGS84_A_KM, SceneScaling.KM_PER_UNIT, 0.0)
    }

    @Test
    fun `the overview squeezes heights, never stretches them, and keeps their order`() {
        var previous = 0.0
        var previousSlope = Double.MAX_VALUE
        var rho = 0.5
        while (rho < 40.0) {
            val d = SceneScaling.displayRadius(SceneScale.OVERVIEW, rho)
            assertTrue("order kept at $rho", d > previous)
            assertTrue("never above the real height at $rho", d <= rho + 1.0e-12)
            if (rho > 1.0) {
                val slope = (SceneScaling.displayRadius(SceneScale.OVERVIEW, rho + 1.0e-4) - d) / 1.0e-4
                assertTrue("squeezing grows with height at $rho", slope <= previousSlope + 1.0e-6 && slope <= 1.0 + 1.0e-6 && slope > 0.0)
                previousSlope = slope
            }
            assertEquals(rho, SceneScaling.trueRadius(SceneScale.OVERVIEW, d), 1.0e-9 * rho)
            previous = d
            rho += 0.01
        }
        // on and inside the Earth nothing moves; documented examples
        assertEquals(1.0, SceneScaling.displayRadius(SceneScale.OVERVIEW, 1.0), 0.0)
        assertEquals(0.7, SceneScaling.displayRadius(SceneScale.OVERVIEW, 0.7), 0.0)
        assertEquals(1.061, SceneScaling.displayRadius(SceneScale.OVERVIEW, 1.063), 0.001)
        assertEquals(2.43, SceneScaling.displayRadius(SceneScale.OVERVIEW, 4.17), 0.01)
        assertEquals(2.89, SceneScaling.displayRadius(SceneScale.OVERVIEW, 6.61), 0.01)
    }

    @Test
    fun `scaling keeps the direction and leaves the kilometres alone`() {
        val km = Vec3(-12345.6, 23456.7, 9876.5)
        val copy = km.copy()
        for (scale in SceneScale.entries) {
            val scene = SceneScaling.kmToScene(scale, km)
            assertEquals(0.0, (scene.unit() - km.unit()).norm(), 1.0e-12)
            assertEquals(SceneScaling.displayRadius(scale, km.norm() / Earth.WGS84_A_KM), scene.norm(), 1.0e-12)
            val out = FloatArray(4)
            SceneScaling.kmToScene(scale, km.x, km.y, km.z, out, 1)
            assertEquals(scene.x.toFloat(), out[1], 1.0e-6f)
            assertEquals(scene.y.toFloat(), out[2], 1.0e-6f)
            assertEquals(scene.z.toFloat(), out[3], 1.0e-6f)
        }
        assertEquals(copy, km)
        assertEquals(Vec3.ZERO, SceneScaling.kmToScene(SceneScale.OVERVIEW, Vec3.ZERO))
    }

    @Test
    fun `a surface point is the WGS-84 point in Earth radii`() {
        for ((lat, lon) in listOf(0.0 to 0.0, 51.5 to -0.1, -33.9 to 151.2, 89.0 to 45.0, -90.0 to 0.0, 13.1 to 80.3)) {
            val expected = Frames.geodeticToEcef(Geodetic(lat, lon, 0.0)) * (1.0 / Earth.WGS84_A_KM)
            assertEquals(0.0, (SceneScaling.surfacePoint(lat, lon) - expected).norm(), 1.0e-12)
            val lifted = Frames.geodeticToEcef(Geodetic(lat, lon, 0.01 * Earth.WGS84_A_KM)) * (1.0 / Earth.WGS84_A_KM)
            assertEquals(0.0, (SceneScaling.surfacePoint(lat, lon, 0.01) - lifted).norm(), 1.0e-12)
        }
        assertEquals(SceneScaling.POLAR_RADIUS, SceneScaling.surfacePoint(90.0, 0.0).z, 1.0e-12)
        assertEquals(0.99665, SceneScaling.POLAR_RADIUS, 1.0e-5)
    }

    // -------------------------------------------------------------------------------- projection

    private fun px(p: SceneProjection, v: Vec3): FloatArray? = FloatArray(2).takeIf { p.project(v.x, v.y, v.z, it, 0) }

    @Test
    fun `from above 0N 0E east is to the right and north is up`() {
        val view = SceneProjection(CameraMath.earthPose(0.0, 0.0, 5.0), 1000, 800)
        val centre = px(view, Vec3.ZERO)!!
        assertEquals(500f, centre[0], 1.0e-3f)
        assertEquals(400f, centre[1], 1.0e-3f)
        val east = px(view, Vec3(0.0, 0.5, 0.0))!!   // +y is 90 E
        val north = px(view, Vec3(0.0, 0.0, 0.5))!!  // +z is the north pole
        assertTrue(east[0] > 500f && abs(east[1] - 400f) < 1.0e-3f)
        assertTrue(north[1] < 400f && abs(north[0] - 500f) < 1.0e-3f)
        // behind the camera: no pixel
        assertFalse(view.project(9.0, 0.0, 0.0, FloatArray(2), 0))
    }

    @Test
    fun `the Earth's edge is where trigonometry puts it, in portrait and landscape alike`() {
        for ((w, h) in listOf(1080 to 1920, 1920 to 1080, 1000 to 1000)) {
            for (d in listOf(1.5, 4.2, 7.2, 30.0)) {
                val view = SceneProjection(CameraMath.earthPose(0.0, 0.0, d), w, h, fovDeg = 40.0)
                // tangent point of the sight line that grazes the unit sphere in the equatorial plane
                val limb = Vec3(1.0 / d, sqrt(1.0 - 1.0 / (d * d)), 0.0)
                val x = px(view, limb)!![0] - w / 2f
                val expected = (minOf(w, h) / 2.0) * tan(asin(1.0 / d)) / tan(Math.toRadians(20.0))
                assertEquals(expected, x.toDouble(), expected * 1.0e-5)
            }
        }
    }

    @Test
    fun `the matrix for the shader and the CPU projection are the same thing`() {
        val pose = CameraPose(Vec3(3.0, -2.0, 1.5), Vec3(0.2, 0.1, 0.0), Vec3(0.0, 0.0, 1.0))
        val view = SceneProjection(pose, 900, 1600)
        val m = view.matrix
        val random = Random(7)
        val out = FloatArray(2)
        repeat(200) {
            val p = Vec3(random.nextDouble() * 4 - 2, random.nextDouble() * 4 - 2, random.nextDouble() * 4 - 2)
            val cw = m[3] * p.x + m[7] * p.y + m[11] * p.z + m[15]
            val visible = view.project(p.x, p.y, p.z, out, 0)
            assertEquals(cw > view.near, visible)
            if (visible) {
                val cx = m[0] * p.x + m[4] * p.y + m[8] * p.z + m[12]
                val cy = m[1] * p.x + m[5] * p.y + m[9] * p.z + m[13]
                assertEquals((cx / cw * 0.5 + 0.5) * 900, out[0].toDouble(), 0.02)
                assertEquals((0.5 - cy / cw * 0.5) * 1600, out[1].toDouble(), 0.02)
                // w is the distance in front of the eye
                assertEquals((p - pose.eye) dot (pose.target - pose.eye).unit(), cw, 1.0e-5)
            }
        }
        // depth: the near plane maps to -1, the far plane to +1
        val forward = (pose.target - pose.eye).unit()
        for ((dist, ndc) in listOf(view.near to -1.0, view.far to 1.0)) {
            val p = pose.eye + forward * dist
            val cz = m[2] * p.x + m[6] * p.y + m[10] * p.z + m[14]
            val cw = m[3] * p.x + m[7] * p.y + m[11] * p.z + m[15]
            assertEquals(ndc, cz / cw, 2.0e-3)
        }
    }

    // --------------------------------------------------------------------------------- occlusion

    private fun insideEarth(p: Vec3): Boolean = p.x * p.x + p.y * p.y + (p.z / SceneScaling.POLAR_RADIUS) * (p.z / SceneScaling.POLAR_RADIUS) < 1.0

    @Test
    fun `the Earth hides what is behind it and nothing else`() {
        val eye = Vec3(5.0, 0.0, 0.0)
        assertTrue(EarthOcclusion.hidden(eye, Vec3(-1.5, 0.0, 0.0)))   // straight behind
        assertFalse(EarthOcclusion.hidden(eye, Vec3(1.5, 0.0, 0.0)))   // in front
        assertFalse(EarthOcclusion.hidden(eye, Vec3(0.0, 1.5, 0.0)))   // beside
        assertFalse(EarthOcclusion.hidden(eye, Vec3(-1.5, 3.0, 0.0)))  // behind, but out past the edge
        assertTrue(EarthOcclusion.hidden(eye, Vec3(-3.0, 0.5, 0.0)))
        // the flattening counts: just over the pole's edge is visible only because the pole is lower
        val grazing = Vec3(-0.5, 0.0, 0.9985)
        assertFalse(EarthOcclusion.hidden(Vec3(5.0, 0.0, 0.9985), grazing))
        assertTrue(EarthOcclusion.hidden(Vec3(5.0, 0.9985, 0.0), Vec3(-0.5, 0.9985, 0.0)))

        // against brute force: walk along the sight line and look for a point inside the ellipsoid
        val random = Random(11)
        var hidden = 0
        var disagreements = 0
        repeat(4000) {
            fun point(minRadius: Double, maxRadius: Double): Vec3 {
                val z = random.nextDouble() * 2 - 1
                val a = random.nextDouble() * 2 * Math.PI
                val r = minRadius + random.nextDouble() * (maxRadius - minRadius)
                return Vec3(sqrt(1 - z * z) * cos(a), sqrt(1 - z * z) * sin(a), z) * r
            }
            val e = point(1.3, 12.0)
            val p = point(1.02, 7.0)
            var brute = false
            for (k in 1 until 4000) if (insideEarth(e + (p - e) * (k / 4000.0))) { brute = true; break }
            val fast = EarthOcclusion.hidden(e, p)
            if (fast) hidden++
            if (fast != brute) {
                // only a sight line that just grazes the surface may differ (the walk has 4000 steps)
                val t = -(e dot (p - e)) / ((p - e) dot (p - e))
                val closest = e + (p - e) * t.coerceIn(0.0, 1.0)
                val graze = closest.x * closest.x + closest.y * closest.y + (closest.z / SceneScaling.POLAR_RADIUS) * (closest.z / SceneScaling.POLAR_RADIUS)
                assertEquals("grazing sight line", 1.0, graze, 2.0e-3)
                disagreements++
            }
        }
        println("occlusion vs brute force: 4000 sight lines, $hidden hidden, $disagreements grazing cases differ")
        assertTrue(hidden in 200..3000)
        assertTrue(disagreements < 20)
    }

    // ----------------------------------------------------------------------------- camera maths

    @Test
    fun `a following camera keeps its distance, looks level-headed and never has the Earth in the way`() {
        val random = Random(3)
        repeat(500) {
            val z = random.nextDouble() * 2 - 1
            val a = random.nextDouble() * 2 * Math.PI
            val target = Vec3(sqrt(1 - z * z) * cos(a), sqrt(1 - z * z) * sin(a), z) * (1.02 + random.nextDouble() * 6)
            val tangent = Vec3(random.nextDouble() - 0.5, random.nextDouble() - 0.5, random.nextDouble() - 0.5)
            val pitch = SceneCamera.MIN_PITCH_DEG + random.nextDouble() * (SceneCamera.MAX_PITCH_DEG - SceneCamera.MIN_PITCH_DEG)
            val distance = SceneCamera.MIN_FOLLOW_DISTANCE + random.nextDouble() * 10
            val pose = CameraMath.followPose(target, tangent, pitch, distance)
            assertEquals(distance, (pose.eye - target).norm(), 1.0e-9)
            assertEquals(target, pose.target)
            assertEquals(1.0, pose.up.norm(), 1.0e-9)
            assertEquals(0.0, pose.up dot (pose.target - pose.eye).unit(), 1.0e-9)
            // angle between "eye from the object" and the local vertical is the pitch
            assertEquals(cos(Math.toRadians(pitch)), (pose.eye - target).unit() dot target.unit(), 1.0e-9)
            assertTrue(pose.eye.norm() > target.norm())
            assertFalse(EarthOcclusion.hidden(pose.eye, target))
            // on the screen the object is in the middle and the Earth's centre is straight below it
            val view = SceneProjection(pose, 1000, 1000)
            val out = FloatArray(4)
            assertTrue(view.project(target.x, target.y, target.z, out, 0))
            assertEquals(500f, out[0], 0.01f)
            assertEquals(500f, out[1], 0.01f)
            assertTrue(view.project(0.0, 0.0, 0.0, out, 2))
            assertEquals(500f, out[2], 0.5f)
            assertTrue(out[3] > 500f)
        }
        // pitch 0 is straight above the object
        val top = CameraMath.followPose(Vec3(0.0, 2.0, 0.0), Vec3(1.0, 0.0, 0.0), 0.0, 3.0)
        assertEquals(0.0, (top.eye - Vec3(0.0, 5.0, 0.0)).norm(), 1.0e-12)
    }

    @Test
    fun `the sideways direction is carried over the poles without spinning`() {
        // once around a circle through both poles, in 720 steps: the direction comes back unchanged
        val start = Vec3(1.0, 0.0, 0.0)
        var up = start
        var tangent = Vec3(0.0, 1.0, 0.0) // sideways to the motion
        var forward = Vec3(0.0, 0.0, 1.0) // along the motion
        for (k in 1..720) {
            val angle = Math.toRadians(k * 0.5)
            val next = Vec3(cos(angle), 0.0, sin(angle))
            tangent = CameraMath.transport(tangent, up, next)
            forward = CameraMath.transport(forward, up, next)
            up = next
            assertEquals(0.0, tangent dot up, 1.0e-9)
            assertEquals(1.0, tangent.norm(), 1.0e-9)
            // sideways stays sideways the whole way round, also exactly over the poles
            assertEquals(0.0, (tangent - Vec3(0.0, 1.0, 0.0)).norm(), 1.0e-9)
            // and "ahead" keeps pointing along the motion
            assertEquals(0.0, (forward - Vec3(-sin(angle), 0.0, cos(angle))).norm(), 1.0e-9)
        }
        assertEquals(0.0, (up - start).norm(), 1.0e-9)
        // no turn at all: unchanged (made perpendicular)
        assertEquals(0.0, (CameraMath.transport(Vec3(0.0, 1.0, 0.3), start, start) - Vec3(0.0, 1.0, 0.3).let { CameraMath.perpendicular(it, start) }).norm(), 1.0e-12)
    }

    @Test
    fun `turning about an axis`() {
        val v = CameraMath.rotate(Vec3(1.0, 0.0, 0.0), Vec3(0.0, 0.0, 1.0), Math.PI / 2)
        assertEquals(0.0, (v - Vec3(0.0, 1.0, 0.0)).norm(), 1.0e-12) // anticlockwise seen from +z
        val w = CameraMath.rotate(Vec3(0.3, -0.2, 0.9), Vec3(0.6, 0.0, 0.8), 1.234)
        assertEquals(Vec3(0.3, -0.2, 0.9).norm(), w.norm(), 1.0e-12)
        assertEquals(Vec3(0.3, -0.2, 0.9) dot Vec3(0.6, 0.0, 0.8), w dot Vec3(0.6, 0.0, 0.8), 1.0e-12)
    }

    @Test
    fun `a camera move goes around the Earth, not through it`() {
        val a = CameraMath.earthPose(10.0, 20.0, 3.0)
        val b = CameraMath.earthPose(-170.0, -20.0, 7.0) // the exact other side
        assertEquals(a, CameraMath.blend(a, b, 0.0))
        assertEquals(b, CameraMath.blend(a, b, 1.0))
        var previous = a.eye
        for (k in 1..99) {
            val pose = CameraMath.blend(a, b, k / 100.0)
            val r = pose.eye.norm()
            assertEquals(3.0 + 4.0 * k / 100.0, r, 1.0e-9)
            assertFalse(EarthOcclusion.hidden(pose.eye, pose.eye * (1.01 / r))) // sees the ground below it
            assertTrue("steady pace", (pose.eye - previous).norm() < 0.35)
            assertEquals(1.0, pose.up.norm(), 1.0e-9)
            previous = pose.eye
        }
        assertEquals(0.0, CameraMath.ease(0.0), 0.0)
        assertEquals(1.0, CameraMath.ease(1.0), 0.0)
        assertEquals(0.5, CameraMath.ease(0.5), 1.0e-12)
        assertTrue(CameraMath.ease(0.1) < 0.1 && CameraMath.ease(0.9) > 0.9)
    }

    // -------------------------------------------------------------------------- the camera itself

    @Test
    fun `buttons and drags turn the Earth view inside its limits`() {
        val camera = SceneCamera(SceneScale.OVERVIEW)
        camera.reset(longitudeDeg = 30.0, animate = false)
        var pose = camera.pose(0L, null, null)
        assertEquals(SceneCamera.defaultDistance(SceneScale.OVERVIEW), pose.eye.norm(), 1.0e-9)
        assertEquals(30.0, camera.above().first, 1.0e-9)
        assertEquals(SceneCamera.DEFAULT_LATITUDE_DEG, camera.above().second, 1.0e-9)
        assertEquals(Vec3.ZERO, pose.target)

        camera.turnBy(15.0, 0.0)
        camera.pose(1L, null, null)
        assertEquals(45.0, camera.above().first, 1.0e-9)
        repeat(40) { camera.turnBy(0.0, 10.0) }
        camera.pose(2L, null, null)
        assertEquals(SceneCamera.MAX_LATITUDE_DEG, camera.above().second, 1.0e-9)
        repeat(40) { camera.turnBy(170.0, -10.0) } // many laps: longitude stays in -180..180
        camera.pose(3L, null, null)
        assertEquals(-SceneCamera.MAX_LATITUDE_DEG, camera.above().second, 1.0e-9)
        assertTrue(camera.above().first in -180.0..180.0)

        repeat(60) { camera.zoomBy(1.25) }
        assertEquals(SceneCamera.minDistance(SceneScale.OVERVIEW), camera.pose(4L, null, null).eye.norm(), 1.0e-9)
        repeat(60) { camera.zoomBy(0.8) }
        assertEquals(SceneCamera.maxDistance(SceneScale.OVERVIEW), camera.pose(5L, null, null).eye.norm(), 1.0e-9)
        camera.zoomBy(Double.NaN); camera.zoomBy(0.0); camera.turnBy(Double.NaN, 1.0)
        assertEquals(SceneCamera.maxDistance(SceneScale.OVERVIEW), camera.pose(6L, null, null).eye.norm(), 1.0e-9)

        // a drag moves the ground with the finger: finger right -> camera goes west
        camera.reset(0.0, animate = false)
        camera.pose(7L, null, null)
        camera.dragBy(10f, 0f, 1000)
        camera.pose(8L, null, null)
        assertTrue(camera.above().first < 0.0)
        // the point that was in the middle of the screen is now 10 px to the right
        val view = SceneProjection(camera.pose(9L, null, null), 1000, 1000)
        val was = CameraMath.earthPose(0.0, SceneCamera.DEFAULT_LATITUDE_DEG, 1.0).eye
        val out = FloatArray(2)
        assertTrue(view.project(was.x, was.y, was.z, out, 0))
        assertEquals(510f, out[0], 0.3f)
        // finger down -> camera goes north
        camera.dragBy(0f, 50f, 1000)
        camera.pose(10L, null, null)
        assertTrue(camera.above().second > SceneCamera.DEFAULT_LATITUDE_DEG)
    }

    @Test
    fun `follow, back to Earth and eased moves`() {
        val camera = SceneCamera(SceneScale.OVERVIEW)
        camera.reset(0.0, animate = false)
        val start = camera.pose(0L, null, null)

        // an instant cut (reduced motion)
        val target = Vec3(0.0, 1.06, 0.0)
        val velocity = Vec3(0.0, 0.0, 7.0) // flying north
        camera.follow(animate = false)
        assertTrue(camera.isFollowing)
        var pose = camera.pose(1_000L, target, velocity)
        assertEquals(target, pose.target)
        assertEquals(SceneCamera.defaultFollowDistance(1.06), (pose.eye - target).norm(), 1.0e-9)
        // behind the object: south of it, looking the way it flies
        assertTrue(pose.eye.z < 0.0)
        assertFalse(camera.isMoving)

        // the object moves on; the camera rides with it at the same distance and pitch
        val next = CameraMath.rotate(target, Vec3(1.0, 0.0, 0.0), Math.toRadians(40.0)) // 40 deg further north
        val before = pose
        pose = camera.pose(2_000L, next, velocity)
        assertEquals((before.eye - target).norm(), (pose.eye - next).norm(), 1.0e-9)
        assertEquals((before.eye - target).unit() dot target.unit(), (pose.eye - next).unit() dot next.unit(), 1.0e-9)

        // turning and zooming act on the follow view
        camera.zoomBy(2.0)
        camera.turnBy(90.0, 0.0)
        val turned = camera.pose(3_000L, next, velocity)
        assertEquals((pose.eye - next).norm() / 2.0, (turned.eye - next).norm(), 1.0e-9)
        assertEquals(0.0, CameraMath.perpendicular(pose.eye - next, next.unit()) dot CameraMath.perpendicular(turned.eye - next, next.unit()), 1.0e-9)
        repeat(100) { camera.turnBy(0.0, 10.0) }
        val topDown = camera.pose(4_000L, next, velocity)
        assertEquals(cos(Math.toRadians(SceneCamera.MIN_PITCH_DEG)), (topDown.eye - next).unit() dot next.unit(), 1.0e-9)

        // the object has no position any more: the view holds still, nothing jumps
        assertEquals(topDown, camera.pose(5_000L, null, null))

        // back to Earth, eased: starts where it was, ends above the same side, looking at the centre
        camera.backToEarth(animate = true)
        assertFalse(camera.isFollowing)
        assertTrue(camera.isMoving)
        val t0 = 10_000_000_000L
        assertEquals(0.0, (camera.pose(t0, null, null).eye - topDown.eye).norm(), 1.0e-9)
        val half = camera.pose(t0 + (SceneCamera.TRANSITION_NANOS / 2).toLong(), null, null)
        assertTrue(camera.isMoving)
        val end = camera.pose(t0 + SceneCamera.TRANSITION_NANOS.toLong() + 1, null, null)
        assertFalse(camera.isMoving)
        assertEquals(Vec3.ZERO, end.target)
        assertEquals(SceneCamera.defaultDistance(SceneScale.OVERVIEW), end.eye.norm(), 1.0e-9)
        assertEquals(0.0, (end.eye.unit() - topDown.eye.unit()).norm(), 1.0e-9)
        assertTrue(half.eye.norm() > topDown.eye.norm() && half.eye.norm() < end.eye.norm())

        // reset with a cut is immediate
        camera.reset(0.0, animate = false)
        assertEquals(start, camera.pose(t0 + 5_000_000_000L, null, null))

        // changing the scale moves the Earth view to that scale's starting distance
        camera.setScale(SceneScale.TRUE_SCALE, animate = false)
        assertEquals(SceneCamera.defaultDistance(SceneScale.TRUE_SCALE), camera.pose(t0 + 6_000_000_000L, null, null).eye.norm(), 1.0e-9)
        repeat(80) { camera.zoomBy(0.8) }
        // far enough out to see a geostationary ring (6.6 radii) whole
        val far = camera.pose(t0 + 7_000_000_000L, null, null).eye.norm()
        assertTrue(far * sin(Math.toRadians(SceneProjection.DEFAULT_FOV_DEG / 2)) > 6.7)
    }

    // ------------------------------------------------------------------------------------ pick

    @Test
    fun `the default follow view keeps the Earth in the picture at every height`() {
        val halfFov = SceneProjection.DEFAULT_FOV_DEG / 2.0
        var r = 1.05
        while (r <= 7.0) {
            val camera = SceneCamera(SceneScale.TRUE_SCALE)
            camera.follow(animate = false)
            val target = Vec3(r, 0.0, 0.0)
            val pose = camera.pose(1_000L, target, Vec3(0.0, 7.0, 0.0))
            val pitch = SceneCamera.defaultFollowPitch(r)
            assertTrue("pitch $pitch at r=$r", pitch in SceneCamera.FAR_PITCH_DEG..SceneCamera.DEFAULT_PITCH_DEG)
            assertEquals(cos(Math.toRadians(pitch)), (pose.eye - target).unit() dot target.unit(), 1.0e-9)
            // where the Earth is in the picture: the angle from the viewing direction to its centre and to its nearest edge
            val view = (pose.target - pose.eye).unit()
            val toCentre = (Vec3(0.0, 0.0, 0.0) - pose.eye)
            val centreAngle = Math.toDegrees(kotlin.math.acos((view dot toCentre.unit()).coerceIn(-1.0, 1.0)))
            val earthRadius = Math.toDegrees(asin(1.0 / toCentre.norm()))
            assertTrue("r=$r: the Earth's edge is ${centreAngle - earthRadius} deg from the middle", centreAngle - earthRadius < halfFov - 6.0)
            // a high object would lose a small Earth out of the bottom of the frame: there its centre is in view too
            if (r >= 2.4) assertTrue("r=$r: the Earth's centre is $centreAngle deg from the middle", centreAngle < halfFov)
            // the eye is never inside the Earth, and the Earth is never between the eye and the object
            assertTrue(pose.eye.norm() > r)
            r += 0.05
        }
        // the pitch only ever goes down with height: no jump in the framing between neighbouring orbits
        var last = SceneCamera.defaultFollowPitch(1.0)
        r = 1.0
        while (r <= 8.0) {
            val p = SceneCamera.defaultFollowPitch(r)
            assertTrue(p <= last + 1.0e-12 && last - p < 1.0)
            last = p
            r += 0.02
        }
        // an asked-for pitch is kept as asked
        val asked = SceneCamera(SceneScale.OVERVIEW)
        asked.follow(animate = false, pitchDeg = 75.0)
        val pose = asked.pose(1_000L, Vec3(3.0, 0.0, 0.0), null)
        assertEquals(cos(Math.toRadians(75.0)), (pose.eye - Vec3(3.0, 0.0, 0.0)).unit() dot Vec3(1.0, 0.0, 0.0), 1.0e-9)
    }

    @Test
    fun `a tap chooses the nearest marker, or asks when several are under the finger`() {
        val xy = floatArrayOf(100f, 100f, 108f, 100f, 300f, 300f, 100f, 190f, 400f, 400f)
        val all = BooleanArray(5) { true }
        // clear: one marker under the finger, the next far away
        assertArrayEquals(intArrayOf(2), ScenePick.pick(xy, all, 5, 310f, 305f, radiusPx = 120f, tiePx = 30f))
        // two overlap: both, nearest first
        assertArrayEquals(intArrayOf(1, 0), ScenePick.pick(xy, all, 5, 107f, 101f, 120f, 30f))
        assertArrayEquals(intArrayOf(0, 1), ScenePick.pick(xy, all, 5, 101f, 101f, 120f, 30f))
        // a generous radius still finds the nearest one when the tap misses by a lot
        assertArrayEquals(intArrayOf(3), ScenePick.pick(xy, all, 5, 100f, 280f, 120f, 30f))
        // nothing within the radius
        assertArrayEquals(intArrayOf(), ScenePick.pick(xy, all, 5, 700f, 700f, 120f, 30f))
        // markers that are not drawn (filtered out, or behind the Earth) cannot be chosen
        val some = booleanArrayOf(false, true, true, true, true)
        assertArrayEquals(intArrayOf(1), ScenePick.pick(xy, some, 5, 101f, 101f, 120f, 30f))
        // the tie band never reaches past the touch radius
        assertArrayEquals(intArrayOf(3), ScenePick.pick(xy, all, 5, 100f, 185f, radiusPx = 10f, tiePx = 500f))
        // capped
        assertEquals(2, ScenePick.pick(xy, all, 5, 200f, 200f, 1000f, 1000f, maxResults = 2).size)
        assertArrayEquals(intArrayOf(), ScenePick.pick(xy, all, 5, Float.NaN, 1f, 120f, 30f))
        assertArrayEquals(intArrayOf(), ScenePick.pick(xy, all, 0, 1f, 1f, 120f, 30f))
    }
}
