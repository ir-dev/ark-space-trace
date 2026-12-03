package ark.spacetrace.sky.scene

import ark.spacetrace.orbit.Earth
import ark.spacetrace.orbit.Vec3
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * How kilometres become scene units. This is the ONLY place where a distance is changed for
 * display; every altitude, speed and range the app prints comes from the kilometre values.
 */
enum class SceneScale {
    /** Everything at its real distance: a geostationary satellite is 6.6 Earth radii from the centre. */
    TRUE_SCALE,

    /**
     * Distances from the Earth's surface are squeezed so that low and high orbits fit in one view.
     * Directions are unchanged; the order of heights is unchanged; nothing is ever drawn higher
     * than it really is (see [SceneScaling.displayRadius]).
     */
    OVERVIEW,
}

/**
 * Scene coordinates: axes are the Earth-fixed (ECEF) axes (+x at 0 N 0 E, +y at 0 N 90 E, +z at
 * the north pole) and the unit is one WGS-84 equatorial radius ([KM_PER_UNIT] km). The Earth is
 * the WGS-84 ellipsoid: semi-axes 1, 1 and [POLAR_RADIUS].
 */
object SceneScaling {
    const val KM_PER_UNIT: Double = Earth.WGS84_A_KM

    /** Polar semi-axis of the Earth in scene units, b / a. */
    const val POLAR_RADIUS: Double = Earth.WGS84_B_KM / Earth.WGS84_A_KM

    /** Height scale of the overview's logarithm, in Earth radii. */
    const val OVERVIEW_HEIGHT_SCALE: Double = 1.0

    /**
     * Distance from the Earth's centre in scene units for a real geocentric distance of
     * [earthRadii] (in equatorial radii).
     *
     *     TRUE_SCALE:  d = rho
     *     OVERVIEW:    d = 1 + S ln(1 + (rho - 1) / S)   for rho > 1,  d = rho otherwise;  S = 1
     *
     * The overview is continuous with slope 1 at the surface and its slope only falls with height,
     * so it never lifts an object above its real height and never swaps the order of two heights.
     * Examples: 400 km up 1.063 -> 1.061; GPS 4.17 -> 2.43; geostationary 6.61 -> 2.89.
     */
    fun displayRadius(scale: SceneScale, earthRadii: Double): Double = when (scale) {
        SceneScale.TRUE_SCALE -> earthRadii
        SceneScale.OVERVIEW ->
            if (earthRadii <= 1.0) earthRadii
            else 1.0 + OVERVIEW_HEIGHT_SCALE * ln(1.0 + (earthRadii - 1.0) / OVERVIEW_HEIGHT_SCALE)
    }

    /** The inverse of [displayRadius]: real geocentric distance [Earth radii] of a scene distance. */
    fun trueRadius(scale: SceneScale, displayRadius: Double): Double = when (scale) {
        SceneScale.TRUE_SCALE -> displayRadius
        SceneScale.OVERVIEW ->
            if (displayRadius <= 1.0) displayRadius
            else 1.0 + OVERVIEW_HEIGHT_SCALE * (exp((displayRadius - 1.0) / OVERVIEW_HEIGHT_SCALE) - 1.0)
    }

    /**
     * Scene position of an Earth-fixed position [km]: the same direction from the Earth's centre,
     * at the distance [displayRadius] gives. Written to `out[offset .. offset + 2]`.
     */
    fun kmToScene(scale: SceneScale, xKm: Double, yKm: Double, zKm: Double, out: FloatArray, offset: Int) {
        val r = sqrt(xKm * xKm + yKm * yKm + zKm * zKm)
        if (!(r > 0.0)) {
            out[offset] = 0f; out[offset + 1] = 0f; out[offset + 2] = 0f
            return
        }
        val k = displayRadius(scale, r / KM_PER_UNIT) / r
        out[offset] = (xKm * k).toFloat()
        out[offset + 1] = (yKm * k).toFloat()
        out[offset + 2] = (zKm * k).toFloat()
    }

    /** [kmToScene] as a vector. */
    fun kmToScene(scale: SceneScale, km: Vec3): Vec3 {
        val r = km.norm()
        if (!(r > 0.0)) return Vec3.ZERO
        return km * (displayRadius(scale, r / KM_PER_UNIT) / r)
    }

    /** Scene position of the point on the ellipsoid at a WGS-84 latitude and longitude, lifted by [lift] scene units along the local vertical. */
    fun surfacePoint(latitudeDeg: Double, longitudeDeg: Double, lift: Double = 0.0): Vec3 {
        val lat = Math.toRadians(latitudeDeg)
        val lon = Math.toRadians(longitudeDeg)
        val sinLat = sin(lat)
        val cosLat = cos(lat)
        val n = 1.0 / sqrt(1.0 - Earth.WGS84_E2 * sinLat * sinLat)
        val p = (n + lift) * cosLat
        return Vec3(p * cos(lon), p * sin(lon), (n * (1.0 - Earth.WGS84_E2) + lift) * sinLat)
    }
}

/**
 * Positions between two computed instants, for smooth motion on every display frame while SGP4
 * runs a few times a second on another thread.
 *
 * Between two [SceneStates] `a` (earlier) and `b` (later) each object follows the cubic Hermite
 * curve through both positions with both Earth-relative velocities:
 *
 *     p(u) = (2u^3 - 3u^2 + 1) pa + (u^3 - 2u^2 + u) T va + (-2u^3 + 3u^2) pb + (u^3 - u^2) T vb
 *
 * with `T = b.at - a.at` and `u = (t - a.at) / T`. The measured error against SGP4 is in
 * docs/explore.md. With only one state, or for an object that has a position in `b` only, the
 * position is `pb + vb dt` with `dt` limited to +-[MAX_LINEAR_SECONDS].
 */
object SceneMotion {
    /** [u] is limited to `-MAX_OVERSHOOT .. 1 + MAX_OVERSHOOT`: a late batch holds the picture instead of flinging it. */
    const val MAX_OVERSHOOT: Double = 0.5

    /** Longest straight-line step from a single state [s]. */
    const val MAX_LINEAR_SECONDS: Double = 30.0

    /**
     * Earth-fixed position [km] of object [i] at `b.at + secondsAfterB`, written to `out[0..2]`.
     * False when the object has no position in [b].
     */
    fun positionKm(a: SceneStates?, b: SceneStates, i: Int, secondsAfterB: Double, out: DoubleArray): Boolean {
        if (!b.isOk(i)) return false
        val span = if (a != null && a.size == b.size) OrbitScene.secondsBetween(a.at, b.at) else 0.0
        val pb = b.positionEcefKm
        val vb = b.velocityEcefKmS
        if (a != null && span > MIN_SPAN_SECONDS && a.isOk(i)) {
            val u = (1.0 + secondsAfterB / span).coerceIn(-MAX_OVERSHOOT, 1.0 + MAX_OVERSHOOT)
            val u2 = u * u
            val u3 = u2 * u
            val h00 = 2.0 * u3 - 3.0 * u2 + 1.0
            val h10 = (u3 - 2.0 * u2 + u) * span
            val h01 = -2.0 * u3 + 3.0 * u2
            val h11 = (u3 - u2) * span
            val pa = a.positionEcefKm
            val va = a.velocityEcefKmS
            for (k in 0..2) out[k] = h00 * pa[3 * i + k] + h10 * va[3 * i + k] + h01 * pb[3 * i + k] + h11 * vb[3 * i + k]
        } else {
            val dt = secondsAfterB.coerceIn(-MAX_LINEAR_SECONDS, MAX_LINEAR_SECONDS)
            for (k in 0..2) out[k] = pb[3 * i + k] + vb[3 * i + k] * dt
        }
        return true
    }

    /**
     * Scene positions of every object at `b.at + secondsAfterB`: [positionKm] followed by
     * [SceneScaling.kmToScene], x, y, z of object i at `3 i .. 3 i + 2` of [outScene]. [outOk] says
     * which objects have one. Returns how many do. Allocation-free.
     */
    fun fill(a: SceneStates?, b: SceneStates, secondsAfterB: Double, scale: SceneScale, outScene: FloatArray, outOk: BooleanArray): Int {
        val n = b.size
        require(outScene.size >= 3 * n && outOk.size >= n) { "output arrays are too small for $n objects" }
        val span = if (a != null && a.size == n) OrbitScene.secondsBetween(a.at, b.at) else 0.0
        val pair = a != null && span > MIN_SPAN_SECONDS
        val u = if (pair) (1.0 + secondsAfterB / span).coerceIn(-MAX_OVERSHOOT, 1.0 + MAX_OVERSHOOT) else 1.0
        val u2 = u * u
        val u3 = u2 * u
        val h00 = 2.0 * u3 - 3.0 * u2 + 1.0
        val h10 = (u3 - 2.0 * u2 + u) * span
        val h01 = -2.0 * u3 + 3.0 * u2
        val h11 = (u3 - u2) * span
        val dt = secondsAfterB.coerceIn(-MAX_LINEAR_SECONDS, MAX_LINEAR_SECONDS)
        val pb = b.positionEcefKm
        val vb = b.velocityEcefKmS
        val overview = scale == SceneScale.OVERVIEW
        var count = 0
        for (i in 0 until n) {
            if (b.status[i] != SceneStates.OK) {
                outOk[i] = false
                continue
            }
            val j = 3 * i
            val x: Double
            val y: Double
            val z: Double
            if (pair && a!!.status[i] == SceneStates.OK) {
                val pa = a.positionEcefKm
                val va = a.velocityEcefKmS
                x = h00 * pa[j] + h10 * va[j] + h01 * pb[j] + h11 * vb[j]
                y = h00 * pa[j + 1] + h10 * va[j + 1] + h01 * pb[j + 1] + h11 * vb[j + 1]
                z = h00 * pa[j + 2] + h10 * va[j + 2] + h01 * pb[j + 2] + h11 * vb[j + 2]
            } else {
                x = pb[j] + vb[j] * dt
                y = pb[j + 1] + vb[j + 1] * dt
                z = pb[j + 2] + vb[j + 2] * dt
            }
            val r = sqrt(x * x + y * y + z * z)
            if (!(r > 0.0)) {
                outOk[i] = false
                continue
            }
            val rho = r / SceneScaling.KM_PER_UNIT
            val d = if (overview && rho > 1.0) 1.0 + SceneScaling.OVERVIEW_HEIGHT_SCALE * ln(1.0 + (rho - 1.0) / SceneScaling.OVERVIEW_HEIGHT_SCALE) else rho
            val k = d / r
            outScene[j] = (x * k).toFloat()
            outScene[j + 1] = (y * k).toFloat()
            outScene[j + 2] = (z * k).toFloat()
            outOk[i] = true
            count++
        }
        return count
    }

    private const val MIN_SPAN_SECONDS = 1.0e-3
}

/** Where the camera is, what it looks at and which way is up, in scene coordinates. */
data class CameraPose(val eye: Vec3, val target: Vec3, val up: Vec3)

/** The pure geometry of the scene camera. */
object CameraMath {
    /**
     * A camera looking at the Earth's centre from above the place at [latitudeDeg], [longitudeDeg]
     * (geocentric direction), [distance] scene units from the centre, north up.
     */
    fun earthPose(longitudeDeg: Double, latitudeDeg: Double, distance: Double): CameraPose {
        val lat = Math.toRadians(latitudeDeg)
        val lon = Math.toRadians(longitudeDeg)
        val dir = Vec3(cos(lat) * cos(lon), cos(lat) * sin(lon), sin(lat))
        // exactly over a pole "north up" has no meaning; any fixed direction keeps the view defined
        val up = if (abs(latitudeDeg) > 89.9) Vec3(-cos(lon), -sin(lon), 0.0) * (if (latitudeDeg > 0) 1.0 else -1.0) else Vec3(0.0, 0.0, 1.0)
        return CameraPose(dir * distance, Vec3.ZERO, up)
    }

    /**
     * A camera riding with an object at [target]: [distance] away from it, [pitchDeg] away from
     * the line "straight above the object" towards the horizontal direction [tangent]. Pitch 0
     * looks straight down on the object; pitch 90 looks at it level, with the Earth below.
     *
     *     eye = target + distance (cos(pitch) u + sin(pitch) e),   u = target / |target|,
     *     up  = sin(pitch) u - cos(pitch) e
     *
     * with e = [tangent] made perpendicular to u. `up` is always perpendicular to the viewing
     * direction, so there is no pitch at which the view flips. For pitch < 90 the eye is farther
     * from the Earth's centre than the object, so the Earth never comes between them.
     */
    fun followPose(target: Vec3, tangent: Vec3, pitchDeg: Double, distance: Double): CameraPose {
        val u = target.unit()
        val e = perpendicular(tangent, u)
        val pitch = Math.toRadians(pitchDeg)
        val eye = target + (u * cos(pitch) + e * sin(pitch)) * distance
        val up = u * sin(pitch) - e * cos(pitch)
        return CameraPose(eye, target, up)
    }

    /** The part of [v] perpendicular to the unit vector [axis], as a unit vector; some perpendicular when [v] is parallel to it. */
    fun perpendicular(v: Vec3, axis: Vec3): Vec3 {
        val p = (v - axis * (v dot axis))
        if (p.norm() > 1.0e-9) return p.unit()
        val helper = if (abs(axis.z) < 0.9) Vec3(0.0, 0.0, 1.0) else Vec3(1.0, 0.0, 0.0)
        return (helper - axis * (helper dot axis)).unit()
    }

    /**
     * Carries the horizontal direction [tangent] along as the local vertical turns from [oldUp] to
     * [newUp] (unit vectors) by the smallest rotation that does so. This keeps a following camera
     * steady over the poles, where "north" and "east" spin.
     */
    fun transport(tangent: Vec3, oldUp: Vec3, newUp: Vec3): Vec3 {
        val axis = oldUp cross newUp
        val s = axis.norm()
        val c = (oldUp dot newUp).coerceIn(-1.0, 1.0)
        val moved = if (s < 1.0e-12) tangent else rotate(tangent, axis * (1.0 / s), kotlin.math.atan2(s, c))
        return perpendicular(moved, newUp)
    }

    /** [v] turned by [angleRad] about the unit vector [axis] (right-handed; Rodrigues' formula). */
    fun rotate(v: Vec3, axis: Vec3, angleRad: Double): Vec3 {
        val c = cos(angleRad)
        val s = sin(angleRad)
        return v * c + (axis cross v) * s + axis * ((axis dot v) * (1.0 - c))
    }

    /**
     * A pose between [a] (k = 0) and [b] (k = 1). The eye swings around the Earth's centre (its
     * direction turns at a steady rate while its distance changes steadily), so a move to the far
     * side goes around the Earth, not through it.
     */
    fun blend(a: CameraPose, b: CameraPose, k: Double): CameraPose {
        if (k <= 0.0) return a
        if (k >= 1.0) return b
        val ra = a.eye.norm()
        val rb = b.eye.norm()
        val da = a.eye.unit()
        val db = b.eye.unit()
        val cosAngle = (da dot db).coerceIn(-1.0, 1.0)
        val angle = acos(cosAngle)
        val dir = if (angle < 1.0e-6 || ra == 0.0 || rb == 0.0) {
            (da * (1.0 - k) + db * k).unit()
        } else {
            val axis = da cross db
            val n = axis.norm()
            // exactly opposite: any axis perpendicular to da will do
            val ax = if (n > 1.0e-9) axis * (1.0 / n) else perpendicular(Vec3(0.0, 0.0, 1.0), da)
            rotate(da, ax, angle * k)
        }
        val eye = dir * (ra + (rb - ra) * k)
        val target = a.target + (b.target - a.target) * k
        val upRaw = a.up * (1.0 - k) + b.up * k
        val up = if (upRaw.norm() > 1.0e-6) upRaw.unit() else b.up
        return CameraPose(eye, target, up)
    }

    /** Smooth start and stop: 0 -> 0, 1 -> 1, zero slope at both ends. */
    fun ease(k: Double): Double {
        val x = k.coerceIn(0.0, 1.0)
        return x * x * (3.0 - 2.0 * x)
    }
}

/**
 * Whether the Earth is in the way between an eye point and another point (scene coordinates).
 * The Earth is the WGS-84 ellipsoid, so the test is exact for the drawn globe: both points are
 * stretched along z by a / b, which turns the ellipsoid into the unit sphere and keeps straight
 * lines straight.
 */
object EarthOcclusion {
    private const val Z_STRETCH: Double = 1.0 / SceneScaling.POLAR_RADIUS

    /** True when the straight line from the eye to the point passes through the Earth. */
    fun hidden(eyeX: Double, eyeY: Double, eyeZ: Double, x: Double, y: Double, z: Double): Boolean {
        val ex = eyeX
        val ey = eyeY
        val ez = eyeZ * Z_STRETCH
        val dx = x - ex
        val dy = y - ey
        val dz = z * Z_STRETCH - ez
        val dd = dx * dx + dy * dy + dz * dz
        if (!(dd > 0.0)) return false
        // closest approach of the line eye + t d to the centre
        val t = -(ex * dx + ey * dy + ez * dz) / dd
        if (t <= 0.0 || t >= 1.0) return false // nearest point of the segment is one of its ends
        val cx = ex + t * dx
        val cy = ey + t * dy
        val cz = ez + t * dz
        return cx * cx + cy * cy + cz * cz < 1.0
    }

    fun hidden(eye: Vec3, point: Vec3): Boolean = hidden(eye.x, eye.y, eye.z, point.x, point.y, point.z)
}

/**
 * A perspective view of the scene for a viewport: the 4 x 4 matrix a shader needs and the same
 * projection for the CPU (where a marker is on the screen, for tapping and labels).
 *
 * The field of view [fovDeg] is across the SMALLER side of the viewport, so the Earth has the same
 * size in portrait and in landscape.
 *
 * @param widthPx viewport width [px], > 0.
 * @param heightPx viewport height [px], > 0.
 */
class SceneProjection(
    val pose: CameraPose,
    val widthPx: Int,
    val heightPx: Int,
    val fovDeg: Double = DEFAULT_FOV_DEG,
    val near: Double = 0.02,
    val far: Double = 400.0,
) {
    /** View-projection matrix, column-major (OpenGL), clip = M * (x, y, z, 1). */
    val matrix: FloatArray = FloatArray(16)

    private val m = DoubleArray(16)

    init {
        require(widthPx > 0 && heightPx > 0) { "viewport must not be empty" }
        val f = (pose.target - pose.eye).unit()
        var s = (f cross pose.up)
        s = if (s.norm() > 1.0e-9) s.unit() else CameraMath.perpendicular(Vec3(0.0, 0.0, 1.0), f)
        val u = s cross f
        // view matrix rows: s, u, -f ; translation -R eye
        val tx = -(s dot pose.eye)
        val ty = -(u dot pose.eye)
        val tz = (f dot pose.eye)
        val tanHalf = tan(Math.toRadians(fovDeg) / 2.0)
        val aspect = widthPx.toDouble() / heightPx.toDouble()
        // tangent of the half field of view along x and y: the smaller side gets fovDeg
        val tanX = if (aspect >= 1.0) tanHalf * aspect else tanHalf
        val tanY = if (aspect >= 1.0) tanHalf else tanHalf / aspect
        val a = -(far + near) / (far - near)
        val b = -2.0 * far * near / (far - near)
        // P * V, written out: P = diag(1/tanX, 1/tanY, a, 0) with P[2][3] = b, P[3][2] = -1
        val v = arrayOf(
            doubleArrayOf(s.x, s.y, s.z, tx),
            doubleArrayOf(u.x, u.y, u.z, ty),
            doubleArrayOf(-f.x, -f.y, -f.z, tz),
        )
        for (col in 0..3) {
            m[col * 4] = v[0][col] / tanX
            m[col * 4 + 1] = v[1][col] / tanY
            m[col * 4 + 2] = a * v[2][col] + if (col == 3) b else 0.0
            m[col * 4 + 3] = -v[2][col]
        }
        for (k in 0..15) matrix[k] = m[k].toFloat()
    }

    /**
     * The pixel a scene point falls on, written to `out[offset]` (x, from the left) and
     * `out[offset + 1]` (y, from the top). False, with nothing written, for a point behind the
     * camera or nearer than the near plane. A point outside the viewport still gets its (off-screen)
     * pixel.
     */
    fun project(x: Double, y: Double, z: Double, out: FloatArray, offset: Int): Boolean {
        val w = m[3] * x + m[7] * y + m[11] * z + m[15]
        if (!(w > near)) return false
        val cx = m[0] * x + m[4] * y + m[8] * z + m[12]
        val cy = m[1] * x + m[5] * y + m[9] * z + m[13]
        out[offset] = ((cx / w * 0.5 + 0.5) * widthPx).toFloat()
        out[offset + 1] = ((0.5 - cy / w * 0.5) * heightPx).toFloat()
        return true
    }

    /** Scene units per pixel at [distance] in front of the eye: how far a point there moves for one pixel. */
    fun unitsPerPixel(distance: Double): Double =
        2.0 * tan(Math.toRadians(fovDeg) / 2.0) * distance / minOf(widthPx, heightPx)

    companion object {
        const val DEFAULT_FOV_DEG: Double = 40.0
    }
}

/** Choosing a marker with a finger. */
object ScenePick {
    /**
     * The markers a tap at ([tapX], [tapY]) means, nearest first: the nearest marker within
     * [radiusPx] and every other marker at most [tiePx] farther from the tap than it. One index:
     * the choice is clear. Several: they overlap under the finger and the app should ask.
     *
     * @param screenXy pixel of marker i at `2 i`, `2 i + 1`.
     * @param pickable which markers can be chosen (drawn, not hidden).
     * @param maxResults at most this many indices are returned.
     */
    fun pick(screenXy: FloatArray, pickable: BooleanArray, count: Int, tapX: Float, tapY: Float, radiusPx: Float, tiePx: Float, maxResults: Int = 8): IntArray {
        if (!tapX.isFinite() || !tapY.isFinite() || !(radiusPx >= 0f) || count <= 0 || maxResults <= 0) return IntArray(0)
        var best = Double.MAX_VALUE
        for (i in 0 until count) {
            if (!pickable[i]) continue
            val d = hypot((screenXy[2 * i] - tapX).toDouble(), (screenXy[2 * i + 1] - tapY).toDouble())
            if (d < best) best = d
        }
        if (!(best <= radiusPx)) return IntArray(0)
        val limit = minOf(best + tiePx, radiusPx.toDouble())
        val found = ArrayList<Pair<Int, Double>>()
        for (i in 0 until count) {
            if (!pickable[i]) continue
            val d = hypot((screenXy[2 * i] - tapX).toDouble(), (screenXy[2 * i + 1] - tapY).toDouble())
            if (d <= limit) found.add(Pair(i, d))
        }
        found.sortBy { it.second } // stable: equal distances keep index order
        return IntArray(minOf(found.size, maxResults)) { found[it].first }
    }
}
