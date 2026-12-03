package ark.spacetrace.pose

import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * A pinhole view: [widthPx] x [heightPx] pixels (square pixels) spanning [horizontalFovDeg] from
 * the left edge to the right edge. The vertical field of view follows from the aspect ratio.
 *
 * A viewport with a non-positive or non-finite size, or a field of view outside `(0, 180)`, is
 * not [isValid]: [SkyProjector.project] then returns null (a 0 x 0 view before first layout must
 * not crash the app).
 */
data class ViewPort(val widthPx: Double, val heightPx: Double, val horizontalFovDeg: Double) {
    val isValid: Boolean
        get() = widthPx.isFinite() && heightPx.isFinite() && widthPx > 0.0 && heightPx > 0.0 &&
            horizontalFovDeg > 0.0 && horizontalFovDeg < 180.0

    /** Focal length in pixels: `(width / 2) / tan(hfov / 2)`. */
    val focalLengthPx: Double
        get() = (widthPx / 2.0) / tan(horizontalFovDeg * Angles.DEG_TO_RAD / 2.0)

    /** Vertical field of view, top edge to bottom edge: `2 atan((height / 2) / focal)`. */
    val verticalFovDeg: Double
        get() = 2.0 * atan((heightPx / 2.0) / focalLengthPx) * Angles.RAD_TO_DEG
}

/** A point in view pixels: origin at the top-left corner, x to the right, **y down**. */
data class ScreenPoint(val x: Double, val y: Double)

/**
 * Direction of a sky position relative to the optical axis, for "turn this way" arrows.
 *
 * @property angleDeg angle between the optical axis and the direction, 0..180.
 * @property screenBearingDeg which way on screen to turn: 0 = towards the top of the screen,
 *   90 = towards the right edge, clockwise, `[0, 360)`. Meaningless (0) when the direction is
 *   exactly on the optical axis or exactly behind it.
 */
data class OffAxis(val angleDeg: Double, val screenBearingDeg: Double)

/**
 * Pinhole (rectilinear, "gnomonic") projection for the camera overlay and the drawn sky.
 *
 * With `xc = d . right`, `yc = d . up`, `zc = d . forward` for a unit sky direction `d`:
 * `x = W/2 + f * xc / zc`, `y = H/2 - f * yc / zc`, `f` = [ViewPort.focalLengthPx].
 * Straight lines in the sky (great circles) stay straight on screen; angular scale grows away
 * from the centre as `1 / cos^2`, which is what a distortion-free camera lens does as well.
 */
object SkyProjector {

    /**
     * Directions further than this from the optical axis are not projected: at 90 degrees the
     * pinhole image is at infinity and behind that it flips. Use [offAxis] for those.
     */
    const val MAX_OFF_AXIS_DEG: Double = 89.0

    private val MIN_FORWARD_COMPONENT = cos(MAX_OFF_AXIS_DEG * Angles.DEG_TO_RAD)

    /**
     * Pixel position of a sky direction. **null** when the direction is behind the camera or more
     * than [MAX_OFF_AXIS_DEG] off the optical axis, or when the input is not usable (invalid
     * viewport, non-finite numbers). Points outside the viewport rectangle **are** returned so the
     * caller can draw edge arrows.
     */
    fun project(azimuthDeg: Double, elevationDeg: Double, basis: ViewBasis, viewPort: ViewPort): ScreenPoint? =
        project(SkyDirections.toWorld(azimuthDeg, elevationDeg), basis, viewPort)

    /** [project] for a world-frame direction vector (any non-zero length). */
    fun project(world: V3, basis: ViewBasis, viewPort: ViewPort): ScreenPoint? {
        if (!viewPort.isValid) return null
        val d = world.unitOrNull() ?: return null
        val zc = d dot basis.forward
        if (!(zc >= MIN_FORWARD_COMPONENT)) return null // also rejects NaN
        val f = viewPort.focalLengthPx
        val x = viewPort.widthPx / 2.0 + f * (d dot basis.right) / zc
        val y = viewPort.heightPx / 2.0 - f * (d dot basis.up) / zc
        return if (x.isFinite() && y.isFinite()) ScreenPoint(x, y) else null
    }

    /**
     * Azimuth/elevation (degrees) of the sky direction drawn at [point]: the inverse of [project]
     * for every pixel, inside or outside the viewport. `(NaN, NaN)` for an invalid viewport.
     */
    fun unproject(point: ScreenPoint, basis: ViewBasis, viewPort: ViewPort): Pair<Double, Double> {
        if (!viewPort.isValid) return Pair(Double.NaN, Double.NaN)
        val f = viewPort.focalLengthPx
        val xc = (point.x - viewPort.widthPx / 2.0) / f
        val yc = (viewPort.heightPx / 2.0 - point.y) / f
        return SkyDirections.toAzEl(basis.forward + basis.right * xc + basis.up * yc)
    }

    /** How far, and which way on screen, a sky direction lies from the view centre; works behind the camera too. */
    fun offAxis(azimuthDeg: Double, elevationDeg: Double, basis: ViewBasis): OffAxis {
        val d = SkyDirections.toWorld(azimuthDeg, elevationDeg)
        val xc = d dot basis.right
        val yc = d dot basis.up
        val angle = Angles.separationDeg(basis.forward, d)
        val bearing = Angles.normalizeAzimuth(atan2(xc, yc) * Angles.RAD_TO_DEG)
        return OffAxis(angle, bearing)
    }
}

/**
 * Drawn sky without sensors: a virtual camera steered by touch or buttons.
 *
 * The basis is built from the azimuth itself, not from a cross product with Up, so it stays
 * well-defined and continuous in elevation all the way to the zenith and nadir: at elevation +90
 * with azimuth `A`, the top of the screen points away from `A` (as if you had tilted your head back
 * while facing `A`), and the right of the screen is still `A + 90`.
 */
object VirtualCamera {

    /**
     * @param centerAzimuthDeg true azimuth of the view centre (any value; wrapped).
     * @param centerElevationDeg elevation of the view centre; clamped to `-90..+90`.
     * @param rollDeg screen roll with the sign convention of [Pointing.rollDeg] (positive = camera
     *   turned clockwise as seen from behind it).
     */
    fun basis(centerAzimuthDeg: Double, centerElevationDeg: Double, rollDeg: Double = 0.0): ViewBasis {
        val az = centerAzimuthDeg * Angles.DEG_TO_RAD
        val el = centerElevationDeg.coerceIn(-90.0, 90.0)
        val forward = SkyDirections.toWorld(centerAzimuthDeg, el)
        val levelRight = V3(cos(az), -sin(az), 0.0) // horizontal, 90 degrees clockwise from the azimuth
        val levelUp = levelRight cross forward
        val r = rollDeg * Angles.DEG_TO_RAD
        val right = levelRight * cos(r) - levelUp * sin(r)
        val up = levelUp * cos(r) + levelRight * sin(r)
        return ViewBasis(forward, right, up)
    }
}
