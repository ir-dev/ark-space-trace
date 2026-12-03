package ark.spacetrace.app.feature.sky

import android.hardware.camera2.CameraCharacteristics
import android.util.Log
import androidx.camera.camera2.interop.cameraCharacteristics
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import ark.spacetrace.pose.CameraFov
import ark.spacetrace.pose.DisplayRotation
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

private const val TAG = "ArkSkyCamera"

/** The back camera's optics as Camera2 reports them (manufacturer values of unknown tolerance, docs/pose.md §7). */
private data class Optics(
    val focalLengthMm: Double,
    /** More than one focal length listed: the lens can zoom optically and the value used is the shortest. */
    val focalApproximate: Boolean,
    /** Physical size of the ACTIVE pixel array [mm] (the full array scaled by active/pixel-array size). */
    val sensorWidthMm: Double,
    val sensorHeightMm: Double,
    val sensorOrientationDeg: Int,
)

/** What the overlay needs from the camera: the field of view across the preview view, or why there is none. */
sealed interface CameraFovResult {
    data class Ready(val fov: CameraFov.PreviewFov, val approximate: Boolean) : CameraFovResult
    data class Failed(val reason: String) : CameraFovResult
}

/**
 * Live preview of the back camera, used only as a picture behind the drawn sky (brief §10). Frames
 * are not analysed, saved or sent: there is no ImageAnalysis or ImageCapture use case, only Preview.
 *
 * Geometry is pinned so the overlay stays right: back camera only (no lens switching), zoom ratio
 * 1.0, preview stabilisation off, FILL_CENTER crop handled by [CameraFov.previewFov]. The camera is
 * bound to the screen's lifecycle and released when this leaves the composition.
 */
@Composable
fun SkyCameraPreview(
    displayRotation: DisplayRotation,
    onFov: (CameraFovResult) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val report by rememberUpdatedState(onFov)
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // TextureView: composes correctly under and over other views, and keeps the crop simple.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            contentDescription = null
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var optics by remember { mutableStateOf<Optics?>(null) }
    var bufferW by remember { mutableIntStateOf(0) }
    var bufferH by remember { mutableIntStateOf(0) }

    LaunchedEffect(lifecycleOwner) {
        val provider = try {
            ProcessCameraProvider.awaitInstance(context)
        } catch (e: Exception) {
            Log.w(TAG, "camera provider unavailable", e)
            report(CameraFovResult.Failed("The camera could not be opened."))
            return@LaunchedEffect
        }
        val preview = Preview.Builder()
            .setResolutionSelector(
                // 4:3 is normally the whole sensor, so the view loses the least field.
                ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build(),
            )
            .setPreviewStabilizationEnabled(false)
            .build()
        preview.surfaceProvider = previewView.surfaceProvider
        try {
            val camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
            camera.cameraControl.setZoomRatio(1f)
            optics = readOptics(camera.cameraInfo.cameraCharacteristics)
            if (optics == null) report(CameraFovResult.Failed("This camera does not report its lens size, so the dots cannot be lined up with the picture."))
            // The stream size is known once the surface is connected.
            var waited = 0
            while (preview.resolutionInfo == null && waited < 5_000) { delay(100); waited += 100 }
            val info = preview.resolutionInfo
            if (info != null) {
                bufferW = info.cropRect.width().takeIf { it > 0 } ?: info.resolution.width
                bufferH = info.cropRect.height().takeIf { it > 0 } ?: info.resolution.height
            } else {
                report(CameraFovResult.Failed("The camera picture did not start."))
            }
            awaitCancellation()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.w(TAG, "camera bind failed", e)
            report(CameraFovResult.Failed("The camera could not be started."))
        } finally {
            provider.unbind(preview)
        }
    }

    // Recomputed whenever the view, the stream or the display rotation changes.
    LaunchedEffect(viewSize, optics, bufferW, bufferH, displayRotation) {
        val o = optics ?: return@LaunchedEffect
        if (viewSize.width <= 0 || viewSize.height <= 0 || bufferW <= 0 || bufferH <= 0) return@LaunchedEffect
        val result = try {
            CameraFovResult.Ready(
                CameraFov.previewFov(
                    focalLengthMm = o.focalLengthMm,
                    sensorWidthMm = o.sensorWidthMm,
                    sensorHeightMm = o.sensorHeightMm,
                    sensorOrientationDeg = o.sensorOrientationDeg,
                    displayRotation = displayRotation,
                    previewWidthPx = viewSize.width.toDouble(),
                    previewHeightPx = viewSize.height.toDouble(),
                    bufferWidthPx = bufferW.toDouble(),
                    bufferHeightPx = bufferH.toDouble(),
                    fillCenterCrop = true,
                ),
                approximate = o.focalApproximate,
            )
        } catch (e: IllegalArgumentException) {
            // docs/pose.md §7: invalid characteristics -> fall back to the drawn sky, never guess.
            CameraFovResult.Failed("This camera reports lens values that cannot be used.")
        }
        report(result)
    }

    AndroidView(factory = { previewView }, modifier = modifier.onSizeChanged { viewSize = it })
}

private fun readOptics(info: CameraCharacteristics): Optics? {
    val focals = info.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.filter { it > 0f } ?: return null
    val physical = info.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return null
    val orientation = info.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: return null
    if (focals.isEmpty() || physical.width <= 0f || physical.height <= 0f) return null
    val pixelArray = info.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
    val active = info.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
    // Streams are cut from the active array, which is a little smaller than the full pixel array
    // that SENSOR_INFO_PHYSICAL_SIZE describes (docs/pose.md §7, assumptions).
    val fx = if (pixelArray != null && active != null && pixelArray.width > 0) active.width().toDouble() / pixelArray.width else 1.0
    val fy = if (pixelArray != null && active != null && pixelArray.height > 0) active.height().toDouble() / pixelArray.height else 1.0
    return Optics(
        focalLengthMm = focals.min().toDouble(),
        focalApproximate = focals.size > 1,
        sensorWidthMm = physical.width * fx.coerceIn(0.5, 1.0),
        sensorHeightMm = physical.height * fy.coerceIn(0.5, 1.0),
        sensorOrientationDeg = orientation,
    )
}
