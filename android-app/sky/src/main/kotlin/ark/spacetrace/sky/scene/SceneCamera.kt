package ark.spacetrace.sky.scene

import ark.spacetrace.orbit.Vec3
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.tan

/**
 * The camera of the Explore scene and everything a finger or a button can do to it.
 *
 * Two ways of looking:
 *  - **Earth view**: the camera looks at the Earth's centre from a longitude, a latitude and a
 *    distance, north up. Turning moves it around the Earth.
 *  - **Follow view**: the camera rides with one object ([CameraMath.followPose]). Turning moves
 *    it around the object; its sideways direction is carried along the orbit
 *    ([CameraMath.transport]) so the view does not spin over the poles.
 *
 * Any jump (reset, follow, back to Earth, a tour stop) is either an instant cut or a short eased
 * move around the Earth ([CameraMath.blend]); the caller says which with `animate`, so reduced
 * motion gets cuts.
 *
 * Every method is synchronized: buttons and gestures call from the main thread, the renderer asks
 * for the pose from its own thread.
 */
class SceneCamera(scale: SceneScale = SceneScale.OVERVIEW) {

    private var scale: SceneScale = scale
    private var lonDeg = 0.0
    private var latDeg = DEFAULT_LATITUDE_DEG
    private var distance = defaultDistance(scale)

    private var followOn = false
    private var tangent: Vec3? = null
    private var lastUp: Vec3? = null
    private var pitchDeg = DEFAULT_PITCH_DEG
    private var pitchPending = false
    private var followDistance = Double.NaN

    private var fromPose: CameraPose? = null
    private var transitionStartNanos = 0L
    private var transitionPending = false
    private var lastPose: CameraPose = CameraMath.earthPose(lonDeg, latDeg, distance)

    val isFollowing: Boolean @Synchronized get() = followOn

    /** True while an eased move is running (the renderer keeps drawing until it ends). */
    val isMoving: Boolean @Synchronized get() = fromPose != null || transitionPending

    /**
     * Turns the view as a finger would: a positive [dLonDeg] moves the camera east (the Earth's
     * surface slides to the left), a positive [dLatDeg] moves it north (the surface slides down).
     * In the follow view the camera turns around the object instead, and [dLatDeg] tips it
     * towards looking straight down.
     */
    @Synchronized
    fun turnBy(dLonDeg: Double, dLatDeg: Double) {
        if (!dLonDeg.isFinite() || !dLatDeg.isFinite()) return
        if (followOn) {
            val up = lastUp
            val t = tangent
            if (up != null && t != null) tangent = CameraMath.rotate(t, up, Math.toRadians(dLonDeg))
            if (!pitchPending) pitchDeg = (pitchDeg - dLatDeg).coerceIn(MIN_PITCH_DEG, MAX_PITCH_DEG)
        } else {
            lonDeg = wrap180(lonDeg + dLonDeg)
            latDeg = (latDeg + dLatDeg).coerceIn(-MAX_LATITUDE_DEG, MAX_LATITUDE_DEG)
        }
    }

    /**
     * A drag of ([dxPx], [dyPx]) pixels (x to the right, y down) in a viewport whose smaller side
     * is [minViewportPx]: the ground below the camera follows the finger. One pixel is
     * `2 tan(fov / 2) (distance - 1) / minViewportPx` radians on the ground there; a sideways drag
     * is divided by cos(latitude), because a degree of longitude is that much shorter away from the
     * equator. Limited to [MAX_DRAG_DEG_PER_PX] so that a small, far-away Earth does not spin wildly.
     */
    @Synchronized
    fun dragBy(dxPx: Float, dyPx: Float, minViewportPx: Int, fovDeg: Double = SceneProjection.DEFAULT_FOV_DEG) {
        if (minViewportPx <= 0 || !dxPx.isFinite() || !dyPx.isFinite()) return
        if (followOn) {
            turnBy(-dxPx * FOLLOW_DRAG_DEG_PER_PX, dyPx * FOLLOW_DRAG_DEG_PER_PX)
            return
        }
        val surface = (distance - 1.0).coerceAtLeast(0.05)
        val degPerPx = Math.toDegrees(2.0 * tan(Math.toRadians(fovDeg) / 2.0) * surface / minViewportPx).coerceAtMost(MAX_DRAG_DEG_PER_PX)
        val sideways = (degPerPx / cos(Math.toRadians(latDeg)).coerceAtLeast(0.2)).coerceAtMost(4.0 * MAX_DRAG_DEG_PER_PX)
        turnBy(-dxPx * sideways, dyPx * degPerPx)
    }

    /** Zooms by [factor]: above 1 comes closer, below 1 moves away. Kept inside the limits of the view. */
    @Synchronized
    fun zoomBy(factor: Double) {
        if (!factor.isFinite() || factor <= 0.0) return
        if (followOn) {
            if (!followDistance.isNaN()) followDistance = (followDistance / factor).coerceIn(MIN_FOLLOW_DISTANCE, MAX_FOLLOW_DISTANCE)
        } else {
            distance = (distance / factor).coerceIn(minDistance(scale), maxDistance(scale))
        }
    }

    /** Switches the distance scale. The Earth view goes to that scale's starting distance; a follow view re-frames its object. */
    @Synchronized
    fun setScale(newScale: SceneScale, animate: Boolean) {
        if (newScale == scale) return
        scale = newScale
        distance = defaultDistance(newScale)
        followDistance = Double.NaN
        transitionPending = animate
        if (!animate) fromPose = null
    }

    /** Back to the starting Earth view, looking at [longitudeDeg] from a little north of the equator. Stops following. */
    @Synchronized
    fun reset(longitudeDeg: Double, animate: Boolean) {
        followOn = false
        tangent = null
        lastUp = null
        lonDeg = wrap180(longitudeDeg)
        latDeg = DEFAULT_LATITUDE_DEG
        distance = defaultDistance(scale)
        transitionPending = animate
        if (!animate) fromPose = null
    }

    /** Earth view from above ([longitudeDeg], [latitudeDeg]) at [distance] (the scale's starting distance when `null`). Stops following. */
    @Synchronized
    fun lookAtEarth(longitudeDeg: Double, latitudeDeg: Double, distance: Double?, animate: Boolean) {
        followOn = false
        tangent = null
        lastUp = null
        lonDeg = wrap180(longitudeDeg)
        latDeg = latitudeDeg.coerceIn(-MAX_LATITUDE_DEG, MAX_LATITUDE_DEG)
        this.distance = (distance ?: defaultDistance(scale)).coerceIn(minDistance(scale), maxDistance(scale))
        transitionPending = animate
        if (!animate) fromPose = null
    }

    /**
     * Starts riding with the object the renderer hands to [pose]. [pitchDeg] and [distance] choose
     * the framing (`null`: a default that shows the object with the Earth's curve behind it).
     */
    @Synchronized
    fun follow(animate: Boolean, pitchDeg: Double? = null, distance: Double? = null) {
        followOn = true
        tangent = null
        lastUp = null
        this.pitchDeg = (pitchDeg ?: DEFAULT_PITCH_DEG).coerceIn(MIN_PITCH_DEG, MAX_PITCH_DEG)
        pitchPending = pitchDeg == null
        followDistance = distance?.coerceIn(MIN_FOLLOW_DISTANCE, MAX_FOLLOW_DISTANCE) ?: Double.NaN
        transitionPending = animate
        if (!animate) fromPose = null
    }

    /** Stops following and looks at the whole Earth again, from the side the camera is on now. */
    @Synchronized
    fun backToEarth(animate: Boolean) {
        val eye = lastPose.eye
        val r = eye.norm()
        if (r > 0.0) {
            lonDeg = Math.toDegrees(atan2(eye.y, eye.x))
            latDeg = Math.toDegrees(asin((eye.z / r).coerceIn(-1.0, 1.0))).coerceIn(-MAX_LATITUDE_DEG, MAX_LATITUDE_DEG)
        }
        followOn = false
        tangent = null
        lastUp = null
        distance = defaultDistance(scale)
        transitionPending = animate
        if (!animate) fromPose = null
    }

    /**
     * The pose for the frame drawn at [nowNanos] (a monotonic clock).
     *
     * @param target scene position of the followed object, or `null` when there is none to follow
     *   (nothing selected, or it has no position at this time): a follow view then holds still.
     * @param velocity its Earth-relative velocity (any length), used once to put the camera behind
     *   the object when following starts; `null` or zero starts from the south side instead.
     */
    @Synchronized
    fun pose(nowNanos: Long, target: Vec3?, velocity: Vec3?): CameraPose {
        val goal: CameraPose = if (followOn) {
            if (target == null || target.norm() < 0.5) lastPose else followGoal(target, velocity)
        } else {
            CameraMath.earthPose(lonDeg, latDeg, distance)
        }
        if (transitionPending) {
            transitionPending = false
            fromPose = lastPose
            transitionStartNanos = nowNanos
        }
        val from = fromPose
        val result = if (from == null) goal else {
            val k = (nowNanos - transitionStartNanos).toDouble() / TRANSITION_NANOS
            if (k >= 1.0) {
                fromPose = null
                goal
            } else CameraMath.blend(from, goal, CameraMath.ease(k))
        }
        lastPose = result
        return result
    }

    private fun followGoal(target: Vec3, velocity: Vec3?): CameraPose {
        val up = target.unit()
        val previousUp = lastUp
        val previousTangent = tangent
        val t = if (previousUp == null || previousTangent == null) {
            // start behind the object: the camera looks along the way it is going
            val back = velocity?.takeIf { it.norm() > 1.0e-6 }?.let { -it } ?: Vec3(0.0, 0.0, -1.0)
            val horizontal = back - up * (back dot up)
            if (horizontal.norm() > 0.05 * back.norm()) horizontal.unit() else CameraMath.perpendicular(Vec3(0.0, 0.0, -1.0), up)
        } else {
            CameraMath.transport(previousTangent, previousUp, up)
        }
        tangent = t
        lastUp = up
        if (followDistance.isNaN()) followDistance = defaultFollowDistance(target.norm())
        if (pitchPending) {
            pitchPending = false
            pitchDeg = defaultFollowPitch(target.norm())
        }
        return CameraMath.followPose(target, t, pitchDeg, followDistance)
    }

    /** Longitude and latitude [deg] of the place the camera is above, for describing the view in words. */
    @Synchronized
    fun above(): Pair<Double, Double> {
        val eye = lastPose.eye
        val r = eye.norm()
        if (!(r > 0.0)) return Pair(0.0, 0.0)
        return Pair(Math.toDegrees(atan2(eye.y, eye.x)), Math.toDegrees(asin((eye.z / r).coerceIn(-1.0, 1.0))))
    }

    /** Distance of the camera from the Earth's centre [scene units] in the last frame. */
    @Synchronized
    fun eyeDistance(): Double = lastPose.eye.norm()

    companion object {
        const val DEFAULT_LATITUDE_DEG: Double = 18.0
        const val MAX_LATITUDE_DEG: Double = 85.0
        const val DEFAULT_PITCH_DEG: Double = 62.0
        const val HIGH_PITCH_DEG: Double = 34.0
        const val FAR_PITCH_DEG: Double = 20.0
        const val MIN_PITCH_DEG: Double = 4.0
        const val MAX_PITCH_DEG: Double = 88.0
        const val MIN_FOLLOW_DISTANCE: Double = 0.12
        const val MAX_FOLLOW_DISTANCE: Double = 24.0
        const val MAX_DRAG_DEG_PER_PX: Double = 0.35
        const val FOLLOW_DRAG_DEG_PER_PX: Double = 0.25

        /** Length of an eased camera move [ns]. */
        const val TRANSITION_NANOS: Double = 0.7e9

        /** Distance from the Earth's centre at which the Earth view starts. */
        fun defaultDistance(scale: SceneScale): Double = if (scale == SceneScale.OVERVIEW) 3.8 else 4.2

        fun minDistance(scale: SceneScale): Double = if (scale == SceneScale.OVERVIEW) 1.7 else 1.35

        fun maxDistance(scale: SceneScale): Double = if (scale == SceneScale.OVERVIEW) 14.0 else 60.0

        /** A follow distance that shows an object [targetRadius] scene units from the centre with the Earth's curve behind it. */
        fun defaultFollowDistance(targetRadius: Double): Double = (0.9 + 0.75 * targetRadius).coerceIn(1.2, 9.0)

        /**
         * A follow pitch [deg] that keeps the Earth in the picture: nearly level for a low object (the
         * Earth's curve fills the view below it), looking more and more down for a high one, whose
         * Earth is small and would otherwise drop out of the bottom of the frame.
         */
        fun defaultFollowPitch(targetRadius: Double): Double = when {
            !(targetRadius > 1.3) -> DEFAULT_PITCH_DEG
            targetRadius < 2.4 -> DEFAULT_PITCH_DEG + (HIGH_PITCH_DEG - DEFAULT_PITCH_DEG) * (targetRadius - 1.3) / 1.1
            targetRadius < 6.6 -> HIGH_PITCH_DEG + (FAR_PITCH_DEG - HIGH_PITCH_DEG) * (targetRadius - 2.4) / 4.2
            else -> FAR_PITCH_DEG
        }

        internal fun wrap180(deg: Double): Double {
            var d = deg % 360.0
            if (d > 180.0) d -= 360.0
            if (d <= -180.0) d += 360.0
            return d
        }
    }
}
