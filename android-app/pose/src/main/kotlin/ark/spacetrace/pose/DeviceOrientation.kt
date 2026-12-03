package ark.spacetrace.pose

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * `Display.getRotation()`: how far the drawn UI is rotated from the device's **natural**
 * orientation. Android: "The angle is the rotation of the drawn graphics on the screen, which is the
 * opposite direction of the physical rotation of the device. For example, if the device is rotated
 * 90 degrees counter-clockwise ... the returned value here will be Surface.ROTATION_90."
 */
enum class DisplayRotation(val degrees: Int) {
    R0(0), R90(90), R180(180), R270(270);

    companion object {
        /** From `Surface.ROTATION_0/90/180/270` (the ints 0, 1, 2, 3); null for anything else. */
        fun fromSurfaceRotation(surfaceRotation: Int): DisplayRotation? = when (surfaceRotation) {
            0 -> R0
            1 -> R90
            2 -> R180
            3 -> R270
            else -> null
        }
    }
}

/**
 * Orthonormal camera basis in world ENU (true north): [forward] = optical axis (into the scene),
 * [right] = towards the right edge of the screen, [up] = towards the top edge of the screen, all as
 * the person holding the device sees them. Right-handed with `right x up = -forward`.
 */
data class ViewBasis(val forward: V3, val right: V3, val up: V3) {
    /** True when the three vectors are unit length, mutually perpendicular and `right x up = -forward`. */
    fun isOrthonormal(tolerance: Double = 1e-9): Boolean =
        forward.isFinite && right.isFinite && up.isFinite &&
            abs(forward.norm() - 1) < tolerance && abs(right.norm() - 1) < tolerance && abs(up.norm() - 1) < tolerance &&
            abs(forward dot right) < tolerance && abs(forward dot up) < tolerance && abs(right dot up) < tolerance &&
            ((right cross up) + forward).norm() < 3 * tolerance
}

/**
 * Where the view centre points.
 *
 * @property azimuthDeg true azimuth of the optical axis, `[0, 360)`.
 * @property elevationDeg elevation of the optical axis, `-90..+90`.
 * @property rollDeg rotation of the screen about the optical axis, `(-180, 180]`: 0 when screen-up
 *   lies in the vertical plane through the optical axis on its upper side (horizon level on
 *   screen); **positive when the device is turned clockwise as seen by the person holding it**
 *   (the horizon then appears turned counter-clockwise on screen).
 * @property azimuthReliable false when `|elevation| > 89 deg`: the optical axis is within a degree
 *   of the zenith or nadir, where a hair of tilt swings the azimuth (and the roll, which is
 *   measured against it) through any value. The numbers are still continuous with
 *   [VirtualCamera.basis], but must not be shown as a compass heading.
 */
data class Pointing(val azimuthDeg: Double, val elevationDeg: Double, val rollDeg: Double, val azimuthReliable: Boolean)

/**
 * From a device-to-world rotation to what the back camera / the screen is looking at.
 *
 * Fixed facts in the **device frame** (they do not depend on how the device is held):
 * * back-camera optical axis = `-Z` (out of the back of the device);
 * * the screen's right/up directions are device axes picked by the display rotation:
 *
 * | rotation | screen right | screen up | equivalent `SensorManager.remapCoordinateSystem(R, X, Y)` |
 * |---|---|---|---|
 * | R0   | +X | +Y | `AXIS_X, AXIS_Y` (identity) |
 * | R90  | -Y | +X | `AXIS_Y, AXIS_MINUS_X` |
 * | R180 | -X | -Y | `AXIS_MINUS_X, AXIS_MINUS_Y` |
 * | R270 | +Y | -X | `AXIS_MINUS_Y, AXIS_X` |
 *
 * (`right` and `up` are columns 0 and 1 of the remapped matrix; tests port the AOSP routine and
 * compare.) Devices whose natural orientation is landscape (many tablets) need **no special case**:
 * both the sensor axes and `Display.getRotation()` are defined relative to the natural orientation,
 * so the table holds unchanged; only the camera's `SENSOR_ORIENTATION` differs, and that is handled
 * in [CameraFov].
 */
object DeviceOrientation {

    /** Back-camera optical axis in the device frame. */
    val BACK_CAMERA_AXIS: V3 = V3(0.0, 0.0, -1.0)

    /** Above this |elevation| the azimuth of the optical axis is flagged unreliable. */
    const val AZIMUTH_RELIABLE_MAX_ELEVATION_DEG: Double = 89.0

    /** Device-frame direction of the screen's right edge for a display rotation. */
    fun screenRightInDevice(rotation: DisplayRotation): V3 = when (rotation) {
        DisplayRotation.R0 -> V3(1.0, 0.0, 0.0)
        DisplayRotation.R90 -> V3(0.0, -1.0, 0.0)
        DisplayRotation.R180 -> V3(-1.0, 0.0, 0.0)
        DisplayRotation.R270 -> V3(0.0, 1.0, 0.0)
    }

    /** Device-frame direction of the screen's top edge for a display rotation. */
    fun screenUpInDevice(rotation: DisplayRotation): V3 = when (rotation) {
        DisplayRotation.R0 -> V3(0.0, 1.0, 0.0)
        DisplayRotation.R90 -> V3(1.0, 0.0, 0.0)
        DisplayRotation.R180 -> V3(0.0, -1.0, 0.0)
        DisplayRotation.R270 -> V3(-1.0, 0.0, 0.0)
    }

    /**
     * Turn every azimuth produced by [deviceToWorld] by [deltaAzimuthDeg] (clockwise seen from
     * above), leaving elevations alone: a rotation of the world frame about Up by `-delta`
     * (right-handed rotations about Up run counter-clockwise from above, azimuth runs clockwise).
     */
    fun rotateHeading(deviceToWorld: Quaternion, deltaAzimuthDeg: Double): Quaternion =
        (Quaternion.fromAxisAngle(V3.UP, -deltaAzimuthDeg * Angles.DEG_TO_RAD) * deviceToWorld).normalized()

    /**
     * Magnetic-north world frame to true-north world frame.
     *
     * [declinationDeg] is the magnetic declination, **east positive**: the angle from true north
     * clockwise to magnetic north (WMM "D"). Magnetic north therefore sits at true azimuth `D`, and
     * `true azimuth = magnetic azimuth + D` for every direction; elevation is unchanged.
     */
    fun toTrueNorth(deviceToMagneticWorld: Quaternion, declinationDeg: Double): Quaternion =
        rotateHeading(deviceToMagneticWorld, declinationDeg)

    /**
     * Back-camera / screen basis in the world frame of [deviceToWorld] for the current display
     * rotation. The optical axis does not depend on [rotation]; right and up do.
     */
    fun viewBasis(deviceToWorld: Quaternion, rotation: DisplayRotation): ViewBasis = ViewBasis(
        forward = deviceToWorld.rotate(BACK_CAMERA_AXIS),
        right = deviceToWorld.rotate(screenRightInDevice(rotation)),
        up = deviceToWorld.rotate(screenUpInDevice(rotation)),
    )

    /**
     * Azimuth, elevation and screen roll of the view centre; see [Pointing] for the definitions.
     *
     * Exactly at the zenith or nadir the optical axis has no azimuth at all. The value returned
     * there is the limit of tilting straight up (or down) with a level screen: the azimuth the
     * person would be facing, taken from where screen-up points, with roll 0 and
     * `azimuthReliable = false`.
     */
    fun pointing(basis: ViewBasis): Pointing {
        val f = basis.forward.unit()
        val (az, el) = SkyDirections.toAzEl(f)
        val reliable = abs(el) <= AZIMUTH_RELIABLE_MAX_ELEVATION_DEG
        val horizontal = sqrt(f.x * f.x + f.y * f.y)
        if (horizontal < 1e-9) {
            // Looking straight up, screen-up points back over the person's head (away from where
            // they face); looking straight down it points ahead of them.
            val heading = if (f.z > 0) -basis.up else basis.up
            val facing = Angles.normalizeAzimuth(atan2(heading.x, heading.y) * Angles.RAD_TO_DEG)
            return Pointing(facing, el, 0.0, false)
        }
        // Level reference for this optical axis: horizon-right and the "up" perpendicular to it.
        val levelRight = V3(f.y / horizontal, -f.x / horizontal, 0.0) // = unit(forward x Up)
        val levelUp = levelRight cross f
        val roll = atan2(basis.up dot levelRight, basis.up dot levelUp) * Angles.RAD_TO_DEG
        return Pointing(az, el, roll, reliable)
    }
}
