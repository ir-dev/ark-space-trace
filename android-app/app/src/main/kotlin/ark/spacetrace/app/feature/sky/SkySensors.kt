package ark.spacetrace.app.feature.sky

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.view.Display
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import ark.spacetrace.pose.Alignment
import ark.spacetrace.pose.DeviceOrientation
import ark.spacetrace.pose.DisplayRotation
import ark.spacetrace.pose.OrientationSmoother
import ark.spacetrace.pose.Quaternion
import ark.spacetrace.pose.ViewBasis
import kotlin.math.sqrt

/** Which orientation sensor this device offers. A game rotation vector is never used: it has no north (docs/pose.md §1.3). */
enum class SensorSupport {
    /** Gyroscope + magnetometer + accelerometer fusion: the best case. */
    ROTATION_VECTOR,
    /** No gyroscope: magnetometer + accelerometer only. Works, with more jitter. */
    GEOMAGNETIC_ROTATION_VECTOR,
    /** Nothing that knows where north is: the sky is moved by touch only. */
    NONE,
}

fun sensorSupport(context: Context): SensorSupport {
    val sm = context.getSystemService(SensorManager::class.java) ?: return SensorSupport.NONE
    return when {
        sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null -> SensorSupport.ROTATION_VECTOR
        sm.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR) != null -> SensorSupport.GEOMAGNETIC_ROTATION_VECTOR
        else -> SensorSupport.NONE
    }
}

/**
 * Live orientation of the device, as the sensors report it. [magneticQ] is the smoothed
 * device-to-world rotation with **magnetic** north (docs/pose.md §2); true north, alignment and
 * the display rotation are applied by [basis] at draw time, so a change in alignment takes effect
 * at once instead of being smoothed in.
 *
 * Written on the main thread by the sensor callbacks (about 50 Hz). Read it only in the draw phase
 * or from a slow polling effect, never during composition, so the screen redraws instead of
 * recomposing on every sample.
 */
@Stable
class SkyPoseState(val support: SensorSupport) {
    var magneticQ by mutableStateOf<Quaternion?>(null)
        internal set
    /** values[4] of the rotation vector: estimated heading accuracy [rad], or null when the sensor gives none. Not a guarantee. */
    var headingAccuracyRad by mutableStateOf<Double?>(null)
        internal set
    /** Strength of the measured magnetic field [µT] (calibrated magnetometer), for CompassCheck. */
    var magneticStrengthUt by mutableStateOf<Double?>(null)
        internal set
    /** Android's magnetometer accuracy status (SensorManager.SENSOR_STATUS_*), or null before the first report. */
    var magneticAccuracy by mutableStateOf<Int?>(null)
        internal set

    /** Device → world (ENU, TRUE north), before manual alignment; null until the first sample. */
    fun trueNorth(declinationDeg: Double): Quaternion? =
        magneticQ?.let { DeviceOrientation.toTrueNorth(it, declinationDeg) }

    /** Camera/screen view basis with declination and alignment applied; null until the first sample. */
    fun basis(declinationDeg: Double, alignment: Alignment, rotation: DisplayRotation): ViewBasis? =
        trueNorth(declinationDeg)?.let { DeviceOrientation.viewBasis(alignment.apply(it), rotation) }

    /** The same without the alignment: what [Alignment.fromReference] needs to compute a new one. */
    fun unalignedBasis(declinationDeg: Double, rotation: DisplayRotation): ViewBasis? =
        trueNorth(declinationDeg)?.let { DeviceOrientation.viewBasis(it, rotation) }
}

/**
 * Listens to the orientation sensor and the magnetometer while [active] and the screen is resumed;
 * stops in onPause (brief §12: stop sensors when inactive). Samples go through
 * [OrientationSmoother] (quaternion slerp, never averaged Euler angles).
 */
@Composable
fun rememberSkyPose(active: Boolean): SkyPoseState {
    val context = LocalContext.current
    val support = remember { sensorSupport(context) }
    val state = remember { SkyPoseState(support) }
    LifecycleResumeEffect(active, support) {
        val sm = context.getSystemService(SensorManager::class.java)
        val smoother = OrientationSmoother()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                when (e.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> {
                        val raw = Quaternion.fromRotationVector(e.values) ?: return
                        state.magneticQ = smoother.update(raw, e.timestamp)
                        state.headingAccuracyRad =
                            if (e.sensor.type == Sensor.TYPE_ROTATION_VECTOR && e.values.size >= 5 && e.values[4] >= 0f) e.values[4].toDouble() else null
                    }
                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        val (x, y, z) = Triple(e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble())
                        val strength = sqrt(x * x + y * y + z * z)
                        if (strength.isFinite()) state.magneticStrengthUt = strength
                        state.magneticAccuracy = e.accuracy
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
                if (sensor.type == Sensor.TYPE_MAGNETIC_FIELD) state.magneticAccuracy = accuracy
            }
        }
        if (active && sm != null) {
            val orientationType = when (support) {
                SensorSupport.ROTATION_VECTOR -> Sensor.TYPE_ROTATION_VECTOR
                SensorSupport.GEOMAGNETIC_ROTATION_VECTOR -> Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR
                SensorSupport.NONE -> null
            }
            orientationType?.let { sm.getDefaultSensor(it) }?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
            sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
        }
        onPauseOrDispose {
            sm?.unregisterListener(listener)
            smoother.reset()
            // A stale orientation must not be drawn as if it were current after a pause.
            state.magneticQ = null
        }
    }
    return state
}

/**
 * The display's current rotation from its natural orientation. Followed with a DisplayListener,
 * because a 180° turn (landscape to reverse landscape) changes the rotation without a
 * configuration change (docs/pose.md §3: always pass the current rotation).
 */
@Composable
fun rememberDisplayRotation(): DisplayRotation {
    val view = LocalView.current
    val context = LocalContext.current
    var rotation by remember { mutableStateOf(currentRotation(view.display)) }
    DisposableEffect(view) {
        val dm = context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                val d = view.display ?: return
                if (d.displayId == displayId) rotation = currentRotation(d)
            }
        }
        dm?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        rotation = currentRotation(view.display)
        onDispose { dm?.unregisterDisplayListener(listener) }
    }
    return rotation
}

private fun currentRotation(display: Display?): DisplayRotation =
    display?.let { DisplayRotation.fromSurfaceRotation(it.rotation) } ?: DisplayRotation.R0
