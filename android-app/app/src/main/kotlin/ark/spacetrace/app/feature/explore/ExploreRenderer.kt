package ark.spacetrace.app.feature.explore

import android.content.Context
import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.SystemClock
import android.util.Log
import ark.spacetrace.app.BuildConfig
import ark.spacetrace.app.data.EarthPictures
import ark.spacetrace.app.data.EarthStyle
import ark.spacetrace.app.data.RealEarthPicture
import ark.spacetrace.orbit.Frames
import ark.spacetrace.orbit.Vec3
import ark.spacetrace.orbit.sgp4.Sgp4Scratch
import ark.spacetrace.sky.scene.EarthOcclusion
import ark.spacetrace.sky.scene.OrbitPath
import ark.spacetrace.sky.scene.OrbitScene
import ark.spacetrace.sky.scene.SceneCamera
import ark.spacetrace.sky.scene.SceneMotion
import ark.spacetrace.sky.scene.ScenePick
import ark.spacetrace.sky.scene.SceneProjection
import ark.spacetrace.sky.scene.SceneScale
import ark.spacetrace.sky.scene.SceneScaling
import ark.spacetrace.sky.scene.SceneStates
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.time.Instant
import java.util.Random
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private const val TAG = "ArkExplore"

/**
 * Two batches of positions the renderer moves between: [a] is the earlier one, or `null` when there
 * is only [b]. They travel with the [clock] they were worked out for, so a frame never pairs a new
 * time with old positions (a jump in time shows the old picture until its batch is ready).
 */
internal class Batches(val clock: ExploreClock, val a: SceneStates?, val b: SceneStates)

/**
 * How the scene is to be drawn; replaced as a whole when a filter, the selection or a tour changes.
 *
 * @param shown per object: passes the filters (or belongs to the tour's group).
 * @param shape per object: 0 satellite, 1 rocket part, 2 debris, 3 unknown.
 * @param emphasis per object, during a tour: true is drawn at full strength, the rest faded; `null` fades nothing.
 */
internal class SceneLook(
    val scale: SceneScale,
    val shown: BooleanArray,
    val shape: ByteArray,
    val emphasis: BooleanArray?,
    val selectedIndex: Int,
    val seeThrough: Boolean,
)

/** Colours as linear 0..1 floats, from the app's palette. [markers] holds four RGB triples in shape order. */
internal class SceneColours(
    val background: FloatArray,
    val markers: FloatArray,
    val ring: FloatArray,
    val outline: FloatArray,
    val path: FloatArray,
    val track: FloatArray,
    /** Brightness of the Earth map and the stars (below 1 in the night theme; the palette colours are dimmed already). */
    val dim: Float,
)

/**
 * The chosen object's lines.
 *
 * @param path one lap of its orbit as it lies in space, turned into the Earth's frame every frame.
 * @param trackXyz the ground track in scene units, lifted just off the surface (it is fixed to the ground).
 * @param trackSeconds when each track point is passed, in seconds from [centre].
 * @param trackBreak true where a track point starts a new piece (a gap in the data, or the date line).
 */
internal class SceneLines(
    val index: Int,
    val centre: Instant,
    val periodSeconds: Double,
    val path: OrbitPath?,
    val trackXyz: FloatArray,
    val trackSeconds: FloatArray,
    val trackBreak: BooleanArray,
)

/**
 * Everything the screen and the renderer share. The view model writes the inputs from its
 * coroutines and the main thread; the renderer reads them once per frame on the GL thread and
 * leaves behind what the screen needs back (where each marker was drawn, for taps and labels).
 * Inputs are immutable objects behind volatile fields, so a frame always sees a consistent set.
 */
internal class ExploreShared {
    val camera = SceneCamera(SceneScale.OVERVIEW)

    @Volatile var scene: OrbitScene? = null
    @Volatile var batches: Batches? = null

    /** The newest clock, for pacing frames; the picture itself uses the clock inside [batches]. */
    @Volatile var clock: ExploreClock? = null
    @Volatile var look: SceneLook? = null
    @Volatile var lines: SceneLines? = null
    @Volatile var colours: SceneColours? = null

    /** How the globe is painted, and the real whole-Earth picture to use for [EarthStyle.REAL_DAY]. */
    @Volatile var earthStyle: EarthStyle = EarthStyle.REAL_DAY
    @Volatile var realPicture: RealEarthPicture = RealEarthPicture.BUNDLED

    /** Fast frames are wanted until this monotonic time [ns]: a finger is on the scene. */
    @Volatile var touchedUntilNanos: Long = 0L

    // --- written by the renderer ---
    /** Screen position of the chosen object's marker [px from the top-left], NaN when it is not drawn. */
    @Volatile var selectedX: Float = Float.NaN
    @Volatile var selectedY: Float = Float.NaN

    /** True when the chosen object has a position but the Earth is in front of it. */
    @Volatile var selectedBehindEarth: Boolean = false
    @Volatile var markersDrawn: Int = 0
    @Volatile var markersBehindEarth: Int = 0

    /** Set when the 3D view cannot be drawn on this device (a shader did not build). */
    @Volatile var failure: String? = null
    @Volatile var frameStats: String? = null

    /** How many frames the screen has asked for (written by the main thread only); the debug statistics compare it with the frames drawn. */
    @Volatile var renderRequests: Int = 0

    private val lock = Any()
    private var screenXy = FloatArray(0)
    private var pickable = BooleanArray(0)
    private var pickCount = 0
    private var pickScene: OrbitScene? = null

    fun publishPicks(scene: OrbitScene?, xy: FloatArray, drawn: BooleanArray, count: Int) = synchronized(lock) {
        if (screenXy.size < 2 * count) {
            screenXy = FloatArray(2 * count)
            pickable = BooleanArray(count)
        }
        System.arraycopy(xy, 0, screenXy, 0, 2 * count)
        System.arraycopy(drawn, 0, pickable, 0, count)
        pickCount = count
        pickScene = scene
    }

    /** Catalogue numbers of the markers nearest to a tap, nearest first; several when they overlap. */
    fun pick(x: Float, y: Float, radiusPx: Float, tiePx: Float): List<Long> = synchronized(lock) {
        val scene = pickScene ?: return emptyList()
        if (pickCount != scene.size) return emptyList()
        ScenePick.pick(screenXy, pickable, pickCount, x, y, radiusPx, tiePx).map { scene.id(it) }
    }

    /** True while the picture changes fast enough to need every display frame. */
    fun wantsEveryFrame(nowNanos: Long): Boolean {
        val c = clock
        return (c != null && !c.following && c.speed > 1.0) || camera.isMoving || nowNanos < touchedUntilNanos
    }
}

internal fun secondsBetween(a: Instant, b: Instant): Double = (b.epochSecond - a.epochSecond).toDouble() + (b.nano - a.nano) / 1.0e9

/**
 * The view that owns the GL surface. OpenGL ES 3.0 on the platform's GLSurfaceView; no native code
 * of our own. [start] must be called once, right after construction and before the view is shown.
 */
internal class ExploreGlView(context: Context) : GLSurfaceView(context) {
    fun start(shared: ExploreShared) {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(DepthConfigChooser())
        preserveEGLContextOnPause = true
        val lowMemory = (context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.isLowRamDevice == true
        setRenderer(ExploreRenderer(context.assets, shared, resources.displayMetrics.density, lowMemory))
        // Frames are asked for by the screen: every display frame while something moves fast, a
        // few a second otherwise, none while the screen is not visible.
        renderMode = RENDERMODE_WHEN_DIRTY
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
}

/** An RGB888 surface with the deepest depth buffer on offer: 24 bits, else 16. No multisampling. */
private class DepthConfigChooser : GLSurfaceView.EGLConfigChooser {
    override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
        for (depth in intArrayOf(24, 16)) {
            val spec = intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, depth,
                EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                EGL10.EGL_NONE,
            )
            val count = IntArray(1)
            if (!egl.eglChooseConfig(display, spec, null, 0, count) || count[0] <= 0) continue
            val configs = arrayOfNulls<EGLConfig>(count[0])
            if (!egl.eglChooseConfig(display, spec, configs, count[0], count)) continue
            val value = IntArray(1)
            val plain = configs.filterNotNull().firstOrNull { c ->
                egl.eglGetConfigAttrib(display, c, EGL10.EGL_SAMPLES, value) && value[0] == 0
            }
            (plain ?: configs.firstOrNull { it != null })?.let { return it }
        }
        throw IllegalArgumentException("No OpenGL ES 3 surface with a depth buffer is available")
    }

    private companion object {
        const val EGL_OPENGL_ES3_BIT = 0x40
    }
}

/**
 * Draws the Earth, the object markers and the chosen object's lines.
 *
 * Per frame, on the GL thread: place every object between the two latest batches
 * ([SceneMotion.fill]), put the chosen one exactly ([OrbitScene.positionEcefKm]), ask the camera for
 * its pose, hide what the Earth covers ([EarthOcclusion]), find each marker's pixel
 * ([SceneProjection]) and draw. Markers are one instanced draw call and lines another: there is no
 * mesh, buffer or label per object. No allocation per object either; a frame allocates a handful
 * of small objects (the camera pose, a projection, two instants).
 *
 * Draw calls per frame: stars, globe, lines (twice in see-through mode), markers.
 */
internal class ExploreRenderer(
    private val assets: AssetManager,
    private val shared: ExploreShared,
    private val density: Float,
    /** Halves the Earth pictures' width and height on devices that say they are short of memory. */
    private val lowMemory: Boolean = false,
) : GLSurfaceView.Renderer {

    private var width = 1
    private var height = 1

    private var globeProgram = 0
    private var markerProgram = 0
    private var lineProgram = 0
    private var starProgram = 0
    private var globeVao = 0
    private var globeIndexCount = 0
    private var markerVao = 0
    private var markerInstances = 0
    private var lineVao = 0
    private var lineInstances = 0
    private var starVao = 0
    private var dayTexture = 0
    private var nightTexture = 0
    private var realTexture = 0
    private var realLoaded: RealEarthPicture? = null
    private var realUsable = false
    private var realMix = 0f
    private var haloProgram = 0
    private var ready = false

    // per-object work arrays, grown when the catalogue changes
    private var pos = FloatArray(0)
    private var ok = BooleanArray(0)
    private var xy = FloatArray(0)
    private var drawn = BooleanArray(0)
    private var markerData = FloatArray(0)
    private var markerBuffer: FloatBuffer = floatBuffer(MARKER_FLOATS)
    private val lineData = FloatArray(MAX_SEGMENTS * LINE_FLOATS)
    private val lineBuffer: FloatBuffer = floatBuffer(MAX_SEGMENTS * LINE_FLOATS)
    private var pathKm = DoubleArray(0)
    private var pathScene = FloatArray(0)
    private val exactKm = DoubleArray(3)
    private val one = FloatArray(3)
    private val scratch = Sgp4Scratch()

    // frame timing, reported to logcat in debug builds
    private val cpuMs = FloatArray(STATS_FRAMES)
    private val gapMs = FloatArray(STATS_FRAMES)
    private var statsCount = 0
    private var lastFrameNanos = 0L
    private var statsWindowStart = 0L
    private var statsRequestsAtStart = 0

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        ready = false
        globeProgram = program(GLOBE_VS, GLOBE_FS)
        markerProgram = program(MARKER_VS, MARKER_FS)
        lineProgram = program(LINE_VS, LINE_FS)
        starProgram = program(STAR_VS, STAR_FS)
        haloProgram = program(HALO_VS, HALO_FS)
        if (globeProgram == 0 || markerProgram == 0 || lineProgram == 0 || starProgram == 0 || haloProgram == 0) {
            shared.failure = "This device could not start the 3D view."
            return
        }
        buildGlobe()
        buildMarkers()
        buildLines()
        buildStars()
        dayTexture = loadPicture(EarthPictures.seasonAsset(Instant.now()), null, EarthPictures.PLAIN_OCEAN)
        nightTexture = loadPicture(EarthPictures.NIGHT_ASSET, null, EarthPictures.NO_LIGHTS)
        realTexture = 0
        realLoaded = null
        realMix = if (shared.earthStyle == EarthStyle.REAL_DAY) 1f else 0f
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        ready = true
        shared.failure = null
        if (BuildConfig.DEBUG) {
            val depth = IntArray(1)
            GLES30.glGetIntegerv(GLES30.GL_DEPTH_BITS, depth, 0)
            Log.d(TAG, "GL ready: ${GLES30.glGetString(GLES30.GL_RENDERER)}, ${GLES30.glGetString(GLES30.GL_VERSION)}, depth ${depth[0]} bits")
        }
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = max(1, w)
        height = max(1, h)
        GLES30.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val started = System.nanoTime()
        val colours = shared.colours
        val bg = colours?.background
        GLES30.glClearColor(bg?.get(0) ?: 0.02f, bg?.get(1) ?: 0.03f, bg?.get(2) ?: 0.08f, 1f)
        GLES30.glDepthMask(true)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        if (!ready || colours == null) return

        val scene = shared.scene
        val batches = shared.batches
        val look = shared.look
        val wall = Instant.now()
        val sim = (batches?.clock ?: shared.clock)?.at(SystemClock.elapsedRealtimeNanos(), wall) ?: wall
        val n = scene?.size ?: 0
        val usable = scene != null && batches != null && look != null && batches.b.size == n && look.shown.size == n
        val scale = look?.scale ?: SceneScale.OVERVIEW

        // ---- where everything is at the scene's time
        var selected = -1
        var selectedScene: Vec3? = null
        var selectedVelocity: Vec3? = null
        var selectedExact = false
        if (usable) {
            ensureCapacity(n)
            val secondsAfterB = secondsBetween(batches!!.b.at, sim)
            if (motionCovers(batches, secondsAfterB)) SceneMotion.fill(batches.a, batches.b, secondsAfterB, scale, pos, ok)
            else java.util.Arrays.fill(ok, 0, n, false) // a jump in time: nothing is drawn until its batch arrives
            selected = look!!.selectedIndex.takeIf { it in 0 until n } ?: -1
            if (selected >= 0) {
                // the chosen object is placed exactly, every frame, so its marker, lines and the follow camera agree
                selectedExact = scene!!.positionEcefKm(selected, sim, exactKm, scratch)
                ok[selected] = selectedExact
                if (selectedExact) {
                    SceneScaling.kmToScene(scale, exactKm[0], exactKm[1], exactKm[2], pos, 3 * selected)
                    selectedScene = Vec3(pos[3 * selected].toDouble(), pos[3 * selected + 1].toDouble(), pos[3 * selected + 2].toDouble())
                    selectedVelocity = batches.b.velocity(selected)
                }
            }
        }

        // ---- camera
        val pose = shared.camera.pose(started, selectedScene, selectedVelocity)
        val eye = pose.eye
        val eyeDistance = eye.norm()
        val toTarget = (pose.target - eye).norm()
        val near = max(0.02, min((eyeDistance - 1.02) * 0.5, toTarget * 0.4))
        val projection = SceneProjection(pose, width, height, SceneProjection.DEFAULT_FOV_DEG, near, eyeDistance + FAR_BEYOND_EYE)
        val mvp = projection.matrix

        // ---- markers: hide what the Earth covers, find the pixels
        var instances = 0
        var behind = 0
        var selectedBehind = false
        var selX = Float.NaN
        var selY = Float.NaN
        if (usable) {
            val shown = look!!.shown
            val shape = look.shape
            val emphasis = look.emphasis
            val half = markerHalfPx(n)
            var selectedFlags = -1f
            for (i in 0 until n) {
                drawn[i] = false
                if (!ok[i] || !(shown[i] || i == selected)) continue
                val x = pos[3 * i].toDouble()
                val y = pos[3 * i + 1].toDouble()
                val z = pos[3 * i + 2].toDouble()
                val hidden = EarthOcclusion.hidden(eye.x, eye.y, eye.z, x, y, z)
                if (hidden) {
                    if (i == selected) selectedBehind = true
                    if (!look.seeThrough) continue
                    behind++
                }
                if (!projection.project(x, y, z, xy, 2 * i)) continue
                drawn[i] = true
                val faint = emphasis != null && !emphasis[i] && i != selected
                val flags = (if (hidden) 1 else 0) + (if (faint) 2 else 0)
                if (i == selected) {
                    selectedFlags = (flags + 4).toFloat()
                    selX = xy[2 * i]
                    selY = xy[2 * i + 1]
                    continue // drawn last, on top
                }
                val o = instances * MARKER_FLOATS
                markerData[o] = pos[3 * i]
                markerData[o + 1] = pos[3 * i + 1]
                markerData[o + 2] = pos[3 * i + 2]
                markerData[o + 3] = if (faint) half * 0.8f else half
                markerData[o + 4] = shape[i].toFloat()
                markerData[o + 5] = flags.toFloat()
                instances++
            }
            if (selected >= 0 && drawn[selected]) {
                val o = instances * MARKER_FLOATS
                markerData[o] = pos[3 * selected]
                markerData[o + 1] = pos[3 * selected + 1]
                markerData[o + 2] = pos[3 * selected + 2]
                markerData[o + 3] = half * SELECTED_GROWTH
                markerData[o + 4] = shape[selected].toFloat()
                markerData[o + 5] = selectedFlags
                instances++
            }
            shared.publishPicks(scene, xy, drawn, n)
        } else {
            shared.publishPicks(null, xy, drawn, 0)
        }
        shared.selectedX = selX
        shared.selectedY = selY
        shared.selectedBehindEarth = selectedBehind
        shared.markersDrawn = instances
        shared.markersBehindEarth = behind

        // ---- the chosen object's lines
        val lines = shared.lines
        val segments = if (usable && lines != null && lines.index == selected) buildLineData(lines, sim, scale, selectedExact, colours) else 0

        // ---- draw
        val sun = batches?.b?.sunDirectionEcef ?: OrbitScene.sun(sim).directionEcef
        val gmst = Frames.gmstRad(sim)
        drawStars(mvp, eye, gmst, eyeDistance, colours)
        useRealPicture(shared.realPicture)
        // the change between the map and the real picture is a short fade, not a jump
        val wanted = if (shared.earthStyle == EarthStyle.REAL_DAY && realUsable) 1f else 0f
        realMix = if (abs(wanted - realMix) < 0.06f) wanted else realMix + (wanted - realMix) * 0.18f
        if (realMix != wanted) shared.touchedUntilNanos = max(shared.touchedUntilNanos, System.nanoTime() + 200_000_000L)
        drawGlobe(mvp, eye, sun, colours)
        if (eyeDistance > HALO_RADIUS + 0.06) drawHalo(mvp, eye, sun, colours)
        if (segments > 0) drawLines(mvp, segments, look?.seeThrough == true, colours)
        if (instances > 0) drawMarkers(mvp, instances, colours)

        recordFrame(started, instances)
    }

    /** True when the scene's time is close enough to the batches for [SceneMotion] to place objects honestly. */
    private fun motionCovers(batches: Batches, secondsAfterB: Double): Boolean {
        val a = batches.a
        val span = if (a != null) secondsBetween(a.at, batches.b.at) else 0.0
        return if (a != null && span > 0.01) {
            val u = 1.0 + secondsAfterB / span
            u >= -SceneMotion.MAX_OVERSHOOT && u <= 1.0 + SceneMotion.MAX_OVERSHOOT
        } else abs(secondsAfterB) <= SceneMotion.MAX_LINEAR_SECONDS
    }

    private fun markerHalfPx(count: Int): Float {
        val dp = (MARKER_HALF_DP * sqrt(CROWD_COUNT / max(1, count).toDouble())).coerceIn(MARKER_HALF_MIN_DP, MARKER_HALF_DP)
        return (dp * density).toFloat()
    }

    private fun ensureCapacity(n: Int) {
        if (ok.size >= n) return
        pos = FloatArray(3 * n)
        ok = BooleanArray(n)
        xy = FloatArray(2 * n)
        drawn = BooleanArray(n)
        markerData = FloatArray(n * MARKER_FLOATS)
        markerBuffer = floatBuffer(n * MARKER_FLOATS)
    }

    // ------------------------------------------------------------------------------- lines

    private fun buildLineData(lines: SceneLines, sim: Instant, scale: SceneScale, selectedExact: Boolean, colours: SceneColours): Int {
        var count = 0
        fun segment(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, rgb: FloatArray, alpha: Float, widthDp: Float) {
            if (count >= MAX_SEGMENTS) return
            val o = count * LINE_FLOATS
            lineData[o] = ax; lineData[o + 1] = ay; lineData[o + 2] = az
            lineData[o + 3] = bx; lineData[o + 4] = by; lineData[o + 5] = bz
            lineData[o + 6] = rgb[0]; lineData[o + 7] = rgb[1]; lineData[o + 8] = rgb[2]; lineData[o + 9] = alpha
            lineData[o + 10] = widthDp * density
            count++
        }

        // the ground track: fixed to the ground; the part still to come is bright, the part flown is faint
        val sinceCentre = secondsBetween(lines.centre, sim).toFloat()
        val t = lines.trackXyz
        for (k in 1 until lines.trackSeconds.size) {
            if (lines.trackBreak[k]) continue
            val ahead = lines.trackSeconds[k] >= sinceCentre
            segment(t[3 * k - 3], t[3 * k - 2], t[3 * k - 1], t[3 * k], t[3 * k + 1], t[3 * k + 2], colours.track, if (ahead) 0.95f else 0.38f, if (ahead) 3.2f else 2.2f)
        }

        // the orbit: the lap it is flying now, as it lies in space, seen from the turning Earth
        val path = lines.path
        if (path != null && path.size >= 2) {
            val m = path.size
            if (pathKm.size < 3 * m) {
                pathKm = DoubleArray(3 * m)
                pathScene = FloatArray(3 * m)
            }
            path.toEcefKm(sim, pathKm)
            for (k in 0 until m) SceneScaling.kmToScene(scale, pathKm[3 * k], pathKm[3 * k + 1], pathKm[3 * k + 2], pathScene, 3 * k)
            for (k in 1 until m) {
                segment(pathScene[3 * k - 3], pathScene[3 * k - 2], pathScene[3 * k - 1], pathScene[3 * k], pathScene[3 * k + 1], pathScene[3 * k + 2], colours.path, 0.9f, 2.4f)
            }
        }

        // straight down: from the object to the point on the ground below it
        if (selectedExact) {
            val below = Frames.ecefToGeodetic(Vec3(exactKm[0], exactKm[1], exactKm[2]))
            val ground = SceneScaling.surfacePoint(below.latitudeDeg, below.longitudeDeg, TRACK_LIFT)
            SceneScaling.kmToScene(scale, exactKm[0], exactKm[1], exactKm[2], one, 0)
            segment(one[0], one[1], one[2], ground.x.toFloat(), ground.y.toFloat(), ground.z.toFloat(), colours.ring, 0.8f, 1.8f)
        }
        return count
    }

    // -------------------------------------------------------------------------------- draws

    private fun drawStars(mvp: FloatArray, eye: Vec3, gmst: Double, eyeDistance: Double, colours: SceneColours) {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(starProgram)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(starProgram, "uMvp"), 1, false, mvp, 0)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(starProgram, "uEye"), eye.x.toFloat(), eye.y.toFloat(), eye.z.toFloat())
        GLES30.glUniform2f(GLES30.glGetUniformLocation(starProgram, "uSpin"), cos(gmst).toFloat(), sin(gmst).toFloat())
        GLES30.glUniform1f(GLES30.glGetUniformLocation(starProgram, "uRadius"), (eyeDistance + FAR_BEYOND_EYE * 0.5).toFloat())
        GLES30.glUniform1f(GLES30.glGetUniformLocation(starProgram, "uPoint"), 1.6f * density)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(starProgram, "uDim"), colours.dim)
        GLES30.glBindVertexArray(starVao)
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, STAR_COUNT)
    }

    private fun drawGlobe(mvp: FloatArray, eye: Vec3, sun: Vec3, colours: SceneColours) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glUseProgram(globeProgram)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(globeProgram, "uMvp"), 1, false, mvp, 0)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(globeProgram, "uSun"), sun.x.toFloat(), sun.y.toFloat(), sun.z.toFloat())
        GLES30.glUniform3f(GLES30.glGetUniformLocation(globeProgram, "uEye"), eye.x.toFloat(), eye.y.toFloat(), eye.z.toFloat())
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(globeProgram, "uBg"), 1, colours.background, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(globeProgram, "uDim"), colours.dim)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(globeProgram, "uReal"), realMix)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, dayTexture)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(globeProgram, "uDay"), 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, nightTexture)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(globeProgram, "uNight"), 1)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, if (realTexture != 0) realTexture else dayTexture)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(globeProgram, "uRealTex"), 2)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindVertexArray(globeVao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, globeIndexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
    }

    /**
     * The air: a thin blue glow just outside the Earth's edge, brightest on the sunlit side. It is
     * the far side of a slightly larger ball, so the Earth itself hides all of it but the rim.
     */
    private fun drawHalo(mvp: FloatArray, eye: Vec3, sun: Vec3, colours: SceneColours) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDepthMask(false)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_FRONT)
        GLES30.glUseProgram(haloProgram)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(haloProgram, "uMvp"), 1, false, mvp, 0)
        GLES30.glUniform3f(GLES30.glGetUniformLocation(haloProgram, "uSun"), sun.x.toFloat(), sun.y.toFloat(), sun.z.toFloat())
        GLES30.glUniform3f(GLES30.glGetUniformLocation(haloProgram, "uEye"), eye.x.toFloat(), eye.y.toFloat(), eye.z.toFloat())
        GLES30.glUniform1f(GLES30.glGetUniformLocation(haloProgram, "uRadius"), HALO_RADIUS.toFloat())
        GLES30.glUniform1f(GLES30.glGetUniformLocation(haloProgram, "uDim"), colours.dim)
        GLES30.glBindVertexArray(globeVao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, globeIndexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(true)
    }

    /** Loads the real whole-Earth picture when it is first needed or has been replaced by a newer one. */
    private fun useRealPicture(picture: RealEarthPicture) {
        if (picture === realLoaded) return
        realLoaded = picture
        if (realTexture != 0) GLES30.glDeleteTextures(1, intArrayOf(realTexture), 0)
        realUsable = false
        realTexture = loadPicture(EarthPictures.SAMPLE_ASSET.takeIf { picture.file == null }, picture.file, null) { realUsable = true }
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
    }

    private fun drawLines(mvp: FloatArray, segments: Int, seeThrough: Boolean, colours: SceneColours) {
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(lineProgram)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(lineProgram, "uMvp"), 1, false, mvp, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(lineProgram, "uViewport"), width.toFloat(), height.toFloat())
        GLES30.glUniform1f(GLES30.glGetUniformLocation(lineProgram, "uDim"), 1f) // palette colours are already dimmed at night
        val alpha = GLES30.glGetUniformLocation(lineProgram, "uAlpha")
        GLES30.glBindVertexArray(lineVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineInstances)
        lineBuffer.position(0)
        lineBuffer.put(lineData, 0, segments * LINE_FLOATS)
        lineBuffer.position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, segments * LINE_FLOATS * 4, lineBuffer, GLES30.GL_STREAM_DRAW)
        // in front of the Earth
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glUniform1f(alpha, 1f)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, segments)
        if (seeThrough) {
            // behind the Earth: only when the child asked to see through it, and much fainter
            GLES30.glDepthFunc(GLES30.GL_GREATER)
            GLES30.glUniform1f(alpha, 0.3f)
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, segments)
            GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        }
        GLES30.glDepthMask(true)
    }

    private fun drawMarkers(mvp: FloatArray, instances: Int, colours: SceneColours) {
        // What the Earth hides was already left out (exactly, on the ellipsoid), so no depth test:
        // a marker at the edge of the Earth is drawn whole or not at all.
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(markerProgram)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(markerProgram, "uMvp"), 1, false, mvp, 0)
        GLES30.glUniform2f(GLES30.glGetUniformLocation(markerProgram, "uViewport"), width.toFloat(), height.toFloat())
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(markerProgram, "uColors"), 4, colours.markers, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(markerProgram, "uRing"), 1, colours.ring, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(markerProgram, "uOutline"), 1, colours.outline, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(markerProgram, "uDim"), 1f)
        GLES30.glBindVertexArray(markerVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, markerInstances)
        markerBuffer.position(0)
        markerBuffer.put(markerData, 0, instances * MARKER_FLOATS)
        markerBuffer.position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, instances * MARKER_FLOATS * 4, markerBuffer, GLES30.GL_STREAM_DRAW)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLE_STRIP, 0, 4, instances)
        GLES30.glBindVertexArray(0)
    }

    private fun recordFrame(started: Long, instances: Int) {
        if (!BuildConfig.DEBUG) return
        val now = System.nanoTime()
        cpuMs[statsCount] = (now - started) / 1.0e6f
        gapMs[statsCount] = if (lastFrameNanos == 0L) 0f else (started - lastFrameNanos) / 1.0e6f
        lastFrameNanos = started
        if (statsCount == 0) {
            statsWindowStart = started
            statsRequestsAtStart = shared.renderRequests
        }
        if (++statsCount < STATS_FRAMES) return
        statsCount = 0
        val seconds = (now - statsWindowStart) / 1.0e9
        val asked = shared.renderRequests - statsRequestsAtStart
        val cpu = cpuMs.copyOf().also { it.sort() }
        val gap = gapMs.copyOf().also { it.sort() }
        val text = ("frames $STATS_FRAMES in %.1f s (%.1f a second; the screen asked for %d): draw-call CPU median %.2f ms, p95 %.2f ms; " +
            "frame interval median %.1f ms, p95 %.1f ms; markers %d; surface %dx%d").format(
            java.util.Locale.ROOT, seconds, STATS_FRAMES / seconds, asked,
            cpu[STATS_FRAMES / 2], cpu[STATS_FRAMES * 95 / 100], gap[STATS_FRAMES / 2], gap[STATS_FRAMES * 95 / 100], instances, width, height,
        )
        shared.frameStats = text
        Log.d(TAG, text)
    }

    // -------------------------------------------------------------------------------- setup

    private fun buildGlobe() {
        val rows = GLOBE_ROWS
        val cols = GLOBE_COLS
        val data = FloatArray((rows + 1) * (cols + 1) * 8)
        var o = 0
        for (r in 0..rows) {
            val lat = 90.0 - 180.0 * r / rows
            for (c in 0..cols) {
                val lon = -180.0 + 360.0 * c / cols
                // the WGS-84 ellipsoid, with the normal a plumb line would follow
                val p = SceneScaling.surfacePoint(lat, lon)
                val la = Math.toRadians(lat)
                val lo = Math.toRadians(lon)
                data[o++] = p.x.toFloat(); data[o++] = p.y.toFloat(); data[o++] = p.z.toFloat()
                data[o++] = (cos(la) * cos(lo)).toFloat(); data[o++] = (cos(la) * sin(lo)).toFloat(); data[o++] = sin(la).toFloat()
                data[o++] = c.toFloat() / cols
                data[o++] = r.toFloat() / rows
            }
        }
        val indices = ShortArray(rows * cols * 6)
        var k = 0
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val v00 = r * (cols + 1) + c
                val v01 = v00 + 1
                val v10 = v00 + cols + 1
                val v11 = v10 + 1
                // counter-clockwise seen from outside (north up, east to the right)
                indices[k++] = v00.toShort(); indices[k++] = v10.toShort(); indices[k++] = v11.toShort()
                indices[k++] = v00.toShort(); indices[k++] = v11.toShort(); indices[k++] = v01.toShort()
            }
        }
        globeIndexCount = indices.size
        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0)
        globeVao = ids[0]
        GLES30.glBindVertexArray(globeVao)
        val buffers = IntArray(2)
        GLES30.glGenBuffers(2, buffers, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffers[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, floatBuffer(data.size).put(data).position(0), GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 32, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, 32, 12)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, 32, 24)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, buffers[1])
        val indexBuffer: ShortBuffer = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
        indexBuffer.put(indices).position(0)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, indexBuffer, GLES30.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)
    }

    private fun buildMarkers() {
        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0)
        markerVao = ids[0]
        GLES30.glBindVertexArray(markerVao)
        val buffers = IntArray(2)
        GLES30.glGenBuffers(2, buffers, 0)
        val corners = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffers[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, corners.size * 4, floatBuffer(corners.size).put(corners).position(0), GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        markerInstances = buffers[1]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, markerInstances)
        val stride = MARKER_FLOATS * 4
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glVertexAttribDivisor(1, 1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, stride, 12)
        GLES30.glVertexAttribDivisor(2, 1)
        GLES30.glBindVertexArray(0)
    }

    private fun buildLines() {
        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0)
        lineVao = ids[0]
        GLES30.glBindVertexArray(lineVao)
        val buffers = IntArray(2)
        GLES30.glGenBuffers(2, buffers, 0)
        val corners = floatArrayOf(0f, -1f, 0f, 1f, 1f, -1f, 1f, 1f)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffers[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, corners.size * 4, floatBuffer(corners.size).put(corners).position(0), GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 8, 0)
        lineInstances = buffers[1]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineInstances)
        val stride = LINE_FLOATS * 4
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glVertexAttribDivisor(1, 1)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, stride, 12)
        GLES30.glVertexAttribDivisor(2, 1)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, stride, 24)
        GLES30.glVertexAttribDivisor(3, 1)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 1, GLES30.GL_FLOAT, false, stride, 40)
        GLES30.glVertexAttribDivisor(4, 1)
        GLES30.glBindVertexArray(0)
    }

    /** A decorative sky: evenly scattered points, not a star map. They turn with the real sky as time runs. */
    private fun buildStars() {
        val random = Random(20261202L)
        val data = FloatArray(STAR_COUNT * 4)
        for (i in 0 until STAR_COUNT) {
            val z = 2.0 * random.nextDouble() - 1.0
            val a = 2.0 * Math.PI * random.nextDouble()
            val r = sqrt(1.0 - z * z)
            data[4 * i] = (r * cos(a)).toFloat()
            data[4 * i + 1] = (r * sin(a)).toFloat()
            data[4 * i + 2] = z.toFloat()
            val b = random.nextDouble()
            data[4 * i + 3] = (0.25 + 0.75 * b * b).toFloat()
        }
        val ids = IntArray(1)
        GLES30.glGenVertexArrays(1, ids, 0)
        starVao = ids[0]
        GLES30.glBindVertexArray(starVao)
        val buffers = IntArray(1)
        GLES30.glGenBuffers(1, buffers, 0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, buffers[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, floatBuffer(data.size).put(data).position(0), GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 4, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glBindVertexArray(0)
    }

    /**
     * One Earth picture (equirectangular, north at the top, 180° west at the left edge) from the
     * app's [asset]s or from a [file]. When it cannot be read the texture is one pixel of
     * [fallback] (a plain blue ball, a night without lights), or 0 when there is no fallback.
     */
    private fun loadPicture(asset: String?, file: java.io.File?, fallback: ByteArray?, onLoaded: () -> Unit = {}): Int {
        val options = BitmapFactory.Options().apply { inSampleSize = if (lowMemory) 2 else 1 }
        val bitmap = runCatching {
            when {
                file != null -> BitmapFactory.decodeFile(file.path, options)
                asset != null -> assets.open(asset).use { BitmapFactory.decodeStream(it, null, options) }
                else -> null
            }
        }.getOrNull()
        if (bitmap == null && fallback == null) {
            Log.w(TAG, "an Earth picture could not be read: ${file ?: asset}")
            return 0
        }
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        if (bitmap != null) {
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
            bitmap.recycle()
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
            onLoaded()
        } else {
            Log.w(TAG, "an Earth picture could not be read, drawing without it: ${file ?: asset}")
            val pixel = ByteBuffer.allocateDirect(4).put(fallback!!)
            pixel.position(0)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixel)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        }
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    private fun program(vertex: String, fragment: String): Int {
        val vs = shader(GLES30.GL_VERTEX_SHADER, vertex)
        val fs = shader(GLES30.GL_FRAGMENT_SHADER, fragment)
        if (vs == 0 || fs == 0) return 0
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, vs)
        GLES30.glAttachShader(p, fs)
        GLES30.glLinkProgram(p)
        val status = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (status[0] == 0) {
            Log.e(TAG, "program link failed: ${GLES30.glGetProgramInfoLog(p)}")
            GLES30.glDeleteProgram(p)
            return 0
        }
        return p
    }

    private fun shader(type: Int, source: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, source)
        GLES30.glCompileShader(s)
        val status = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "shader compile failed: ${GLES30.glGetShaderInfoLog(s)}")
            GLES30.glDeleteShader(s)
            return 0
        }
        return s
    }

    private companion object {
        /** The air's glow is the far side of a ball this big [Earth radii]; about 380 km, drawn thick so a child can see it. */
        const val HALO_RADIUS = 1.06
        const val GLOBE_ROWS = 64
        const val GLOBE_COLS = 128
        const val STAR_COUNT = 420
        const val MARKER_FLOATS = 6
        const val LINE_FLOATS = 11
        const val MAX_SEGMENTS = 2600
        const val STATS_FRAMES = 240

        /** Half the side of a marker's square [dp] for a catalogue of up to [CROWD_COUNT]; smaller, down to the minimum, for bigger ones. */
        const val MARKER_HALF_DP = 6.2
        const val MARKER_HALF_MIN_DP = 3.6
        const val CROWD_COUNT = 600.0

        /** The chosen marker's square is this much bigger, to hold the ring around its shape. */
        const val SELECTED_GROWTH = 1.9f

        /** The ground track floats this far above the surface [Earth radii], about 25 km, so the globe's facets cannot cut it. */
        const val TRACK_LIFT = 0.004

        /** The far clipping plane, this far beyond the camera's own distance from the Earth's centre. */
        const val FAR_BEYOND_EYE = 90.0

        fun floatBuffer(floats: Int): FloatBuffer = ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        const val GLOBE_VS = """#version 300 es
layout(location=0) in vec3 aPos;
layout(location=1) in vec3 aNormal;
layout(location=2) in vec2 aUv;
uniform mat4 uMvp;
out vec3 vN;
out vec3 vPos;
out vec2 vUv;
void main() {
  vN = aNormal;
  vPos = aPos;
  vUv = aUv;
  gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

        // Day and night from the Sun's real direction.
        //  day:   the season's map, or a real picture of one whole day (its clouds included) where that
        //         picture has data (it is black where the satellite saw no daylight, near the winter pole);
        //         the Sun glints on water.
        //  night: city lights, over a map dim enough to look like night and bright enough to show where the land is.
        // The edge fades into the background (no multisampling) and has a thin rim of blue air.
        const val GLOBE_FS = """#version 300 es
precision highp float;
uniform sampler2D uDay;
uniform sampler2D uNight;
uniform sampler2D uRealTex;
uniform float uReal;
uniform vec3 uSun;
uniform vec3 uEye;
uniform vec3 uBg;
uniform float uDim;
in vec3 vN;
in vec3 vPos;
in vec2 vUv;
out vec4 o;
void main() {
  vec3 n = normalize(vN);
  vec3 map = texture(uDay, vUv).rgb;
  vec3 real = texture(uRealTex, vUv).rgb;
  float have = smoothstep(0.035, 0.10, max(real.r, max(real.g, real.b))) * uReal;
  vec3 day = mix(map, real, have);
  float lights = texture(uNight, vUv).r;
  float lit = dot(n, uSun);
  float k = smoothstep(-0.12, 0.12, lit);
  float sunlight = 0.50 + 0.62 * pow(clamp(lit, 0.0, 1.0), 0.65);
  vec3 v = normalize(uEye - vPos);
  vec3 h = normalize(uSun + v);
  float water = smoothstep(0.03, 0.12, map.b - max(map.r, map.g));
  float cloud = have * smoothstep(0.35, 0.70, min(real.r, min(real.g, real.b)));
  float glint = pow(max(dot(n, h), 0.0), 70.0) * water * (1.0 - cloud) * 0.55;
  vec3 dayColour = day * sunlight + vec3(1.0, 0.94, 0.80) * glint;
  vec3 nightColour = map * vec3(0.10, 0.13, 0.22) + vec3(0.004, 0.007, 0.018)
      + vec3(1.0, 0.80, 0.50) * lights * 1.25;
  vec3 c = mix(nightColour, dayColour, k);
  float dusk = exp(-(lit * lit) / 0.012);
  c += day * vec3(0.30, 0.12, 0.02) * dusk * 0.5;
  float facing = max(dot(n, v), 0.0);
  float rim = pow(1.0 - facing, 3.0);
  c += vec3(0.24, 0.46, 0.80) * rim * (0.14 + 0.62 * k);
  c *= uDim;
  float edge = smoothstep(0.0, 0.07, facing);
  o = vec4(mix(uBg, c, edge), 1.0);
}
"""

        const val HALO_VS = """#version 300 es
layout(location=0) in vec3 aPos;
layout(location=1) in vec3 aNormal;
uniform mat4 uMvp;
uniform float uRadius;
out vec3 vN;
out vec3 vPos;
void main() {
  vN = aNormal;
  vPos = aPos * uRadius;
  gl_Position = uMvp * vec4(vPos, 1.0);
}
"""

        // Seen from outside, the far side of the air's ball shows only as a ring around the Earth:
        // strongest against the Earth's edge, gone at the ball's own edge.
        const val HALO_FS = """#version 300 es
precision highp float;
uniform vec3 uSun;
uniform vec3 uEye;
uniform float uRadius;
uniform float uDim;
in vec3 vN;
in vec3 vPos;
out vec4 o;
void main() {
  vec3 n = normalize(vN);
  vec3 v = normalize(uEye - vPos);
  float inward = clamp(-dot(n, v) / sqrt(1.0 - 1.0 / (uRadius * uRadius)), 0.0, 1.0);
  float day = smoothstep(-0.30, 0.35, dot(n, uSun));
  float a = pow(inward, 2.2) * (0.10 + 0.70 * day);
  o = vec4(vec3(0.34, 0.60, 1.0) * uDim, a);
}
"""

        const val MARKER_VS = """#version 300 es
layout(location=0) in vec2 aCorner;
layout(location=1) in vec3 aCenter;
layout(location=2) in vec3 aStyle;
uniform mat4 uMvp;
uniform vec2 uViewport;
out vec2 vP;
flat out float vSize;
flat out float vShape;
flat out float vFlags;
void main() {
  vec4 c = uMvp * vec4(aCenter, 1.0);
  vP = aCorner;
  vSize = aStyle.x;
  vShape = aStyle.y;
  vFlags = aStyle.z;
  vec2 off = aCorner * aStyle.x * 2.0 / uViewport;
  gl_Position = vec4(c.xy + off * c.w, 0.0, c.w);
}
"""

        // One shape per kind of object, so colour is never the only difference:
        // 0 square with two panels (satellite), 1 triangle (rocket part), 2 diamond (debris), 3 circle (unknown).
        // Flags: 1 hollow (behind the Earth, see-through mode), 2 faded (not part of the tour), 4 chosen (ring).
        const val MARKER_FS = """#version 300 es
precision highp float;
uniform vec3 uColors[4];
uniform vec3 uRing;
uniform vec3 uOutline;
uniform float uDim;
in vec2 vP;
flat in float vSize;
flat in float vShape;
flat in float vFlags;
out vec4 o;
float sdBox(vec2 p, vec2 b) {
  vec2 d = abs(p) - b;
  return length(max(d, 0.0)) + min(max(d.x, d.y), 0.0);
}
float shape(vec2 p, int s) {
  if (s == 0) {
    float body = sdBox(p, vec2(0.36, 0.36));
    float panels = sdBox(vec2(abs(p.x) - 0.70, p.y), vec2(0.22, 0.15));
    return min(body, panels);
  }
  if (s == 1) {
    vec2 q = vec2(abs(p.x), p.y);
    float side = dot(q - vec2(0.0, 0.82), vec2(0.888, 0.459));
    float base = -(p.y + 0.62);
    return max(side, base);
  }
  if (s == 2) {
    return (abs(p.x) / 0.64 + abs(p.y) / 0.86 - 1.0) * 0.51;
  }
  return length(p) - 0.60;
}
void main() {
  int flags = int(vFlags + 0.5);
  bool hollow = (flags & 1) != 0;
  bool faint = (flags & 2) != 0;
  bool chosen = (flags & 4) != 0;
  int s = int(vShape + 0.5);
  float k = chosen ? 1.9 : 1.0;
  vec2 p = vP * k;
  float px = k / vSize;
  float d = shape(p, s);
  float solid = clamp(0.5 - d / px, 0.0, 1.0);
  float band = clamp((0.11 - abs(d + 0.11)) / px + 0.5, 0.0, 1.0);
  float fill = hollow ? band : solid;
  float rim = clamp(0.5 - (d - 1.2 * px) / px, 0.0, 1.0);
  float a = max(fill, rim * 0.9);
  vec3 c = mix(uOutline, uColors[s], a > 0.0 ? fill / a : 0.0);
  if (chosen) {
    float r = length(vP);
    float ring = clamp((0.06 - abs(r - 0.90)) * vSize + 0.5, 0.0, 1.0);
    c = mix(c, uRing, ring);
    a = max(a, ring);
  }
  if (faint) a *= 0.34;
  if (a < 0.01) discard;
  o = vec4(c * uDim, a);
}
"""

        // A line is one instanced quad per segment, widened in screen space so its width is in pixels.
        const val LINE_VS = """#version 300 es
layout(location=0) in vec2 aCorner;
layout(location=1) in vec3 aA;
layout(location=2) in vec3 aB;
layout(location=3) in vec4 aColor;
layout(location=4) in float aWidth;
uniform mat4 uMvp;
uniform vec2 uViewport;
out vec4 vColor;
out float vAcross;
flat out float vHalf;
void main() {
  vec4 ca = uMvp * vec4(aA, 1.0);
  vec4 cb = uMvp * vec4(aB, 1.0);
  float halfWidth = aWidth * 0.5;
  vColor = aColor;
  vHalf = halfWidth;
  vAcross = aCorner.y * (halfWidth + 1.0);
  float eps = 0.0005;
  if (ca.w < eps && cb.w < eps) {
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
    return;
  }
  if (ca.w < eps) {
    ca = mix(ca, cb, (eps - ca.w) / (cb.w - ca.w));
  } else if (cb.w < eps) {
    cb = mix(cb, ca, (eps - cb.w) / (ca.w - cb.w));
  }
  vec2 sa = ca.xy / ca.w * uViewport * 0.5;
  vec2 sb = cb.xy / cb.w * uViewport * 0.5;
  vec2 d = sb - sa;
  float len = length(d);
  vec2 n = len > 0.0001 ? vec2(-d.y, d.x) / len : vec2(0.0, 1.0);
  vec4 c = mix(ca, cb, aCorner.x);
  vec2 off = n * aCorner.y * (halfWidth + 1.0);
  gl_Position = vec4(c.xy + off / (uViewport * 0.5) * c.w, c.z, c.w);
}
"""

        const val LINE_FS = """#version 300 es
precision highp float;
uniform float uAlpha;
uniform float uDim;
in vec4 vColor;
in float vAcross;
flat in float vHalf;
out vec4 o;
void main() {
  float a = clamp(vHalf + 0.5 - abs(vAcross), 0.0, 1.0);
  o = vec4(vColor.rgb * uDim, vColor.a * a * uAlpha);
}
"""

        const val STAR_VS = """#version 300 es
layout(location=0) in vec4 aStar;
uniform mat4 uMvp;
uniform vec3 uEye;
uniform vec2 uSpin;
uniform float uRadius;
uniform float uPoint;
out float vB;
void main() {
  vec3 d = vec3(uSpin.x * aStar.x + uSpin.y * aStar.y, -uSpin.y * aStar.x + uSpin.x * aStar.y, aStar.z);
  vec4 c = uMvp * vec4(uEye + d * uRadius, 1.0);
  vB = aStar.w;
  gl_PointSize = uPoint * (0.7 + 1.3 * aStar.w);
  gl_Position = vec4(c.xy, 0.0, c.w);
}
"""

        const val STAR_FS = """#version 300 es
precision mediump float;
uniform float uDim;
in float vB;
out vec4 o;
void main() {
  vec2 q = gl_PointCoord * 2.0 - 1.0;
  float a = clamp(1.0 - dot(q, q), 0.0, 1.0) * vB * 0.85;
  o = vec4(vec3(0.86, 0.90, 1.0) * uDim, a);
}
"""
    }
}
