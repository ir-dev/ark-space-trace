package ark.spacetrace.pose

import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min

/**
 * Field of view of the camera preview as it appears on screen, from Camera2 characteristics.
 *
 * Inputs and where they come from:
 * * `focalLengthMm`: `LENS_INFO_AVAILABLE_FOCAL_LENGTHS` / `CaptureResult.LENS_FOCAL_LENGTH`
 *   (physical focal length, not the 35 mm equivalent);
 * * `sensorWidthMm` x `sensorHeightMm`: `SENSOR_INFO_PHYSICAL_SIZE`, "the physical dimensions of
 *   the full pixel array", in the sensor's own (un-rotated) axes;
 * * `bufferWidthPx` x `bufferHeightPx`: the preview stream resolution in the **sensor's** axes
 *   (e.g. 1920 x 1080 or 1440 x 1080 even when the phone is upright);
 * * `sensorOrientationDeg`: `SENSOR_ORIENTATION` (0, 90, 180, 270), "clockwise angle through which
 *   the output image needs to be rotated to be upright on the device screen in its native
 *   orientation";
 * * `previewWidthPx` x `previewHeightPx`: the size of the on-screen preview view as laid out;
 * * `fillCenterCrop`: true for `PreviewView.ScaleType.FILL_CENTER` (scale until the view is full,
 *   crop the overflow symmetrically), false for `FIT_CENTER` (whole image visible, bars).
 *
 * Model (v1), in order:
 * 1. **Sensor to buffer.** The stream is assumed to be the largest centred rectangle of the
 *    buffer's aspect ratio that fits the physical sensor area, with square pixels: a 16:9 stream
 *    from a 4:3 sensor keeps the full width and loses top and bottom.
 * 2. **Buffer to screen.** The buffer's width runs along the screen's vertical when
 *    `(sensorOrientation + displayRotation) mod 180 == 90` (the usual upright phone). Only this
 *    parity matters for a field of view; the direction of the 90 degree turn does not.
 * 3. **Scale.** `FILL_CENTER` scales by `max(viewW / imgW, viewH / imgH)`, `FIT_CENTER` by `min`.
 * 4. **Pinhole.** With the focal length expressed in screen pixels `f`, the view's field of view
 *    is `2 atan(view size / (2 f))`.
 *
 * Because step 4 uses the *view* size, the result is exactly the number [ViewPort] needs for an
 * overlay drawn over the whole preview view, in both scale modes (with `FIT_CENTER` it is wider
 * than the lens: it also spans the bars).
 *
 * **Not modelled** (see docs/pose.md for sizes): lens distortion and its in-camera correction,
 * the difference between the pixel array and the active/cropped array, digital zoom and video
 * stabilisation crops, focus breathing, and tolerance of the reported focal length and sensor
 * size. Expect the true field of view to differ by a few percent; that shows as overlay marks
 * drifting away from their targets towards the edges of the screen, not at the centre.
 */
object CameraFov {

    /**
     * @property horizontalFovDeg field of view across the full preview **view** width.
     * @property verticalFovDeg field of view across the full preview view height.
     * @property focalLengthPx focal length in screen pixels (`ViewPort.focalLengthPx` equals this).
     * @property imageWidthPx on-screen width of the whole scaled camera image (may exceed the view when cropped).
     * @property imageHeightPx on-screen height of the whole scaled camera image.
     * @property visibleFractionX fraction (0..1] of the camera image's width that is visible.
     * @property visibleFractionY fraction (0..1] of the camera image's height that is visible.
     */
    data class PreviewFov(
        val horizontalFovDeg: Double,
        val verticalFovDeg: Double,
        val focalLengthPx: Double,
        val imageWidthPx: Double,
        val imageHeightPx: Double,
        val visibleFractionX: Double,
        val visibleFractionY: Double,
    )

    /**
     * Horizontal field of view (degrees) across the full width of the preview view; feed it to
     * [ViewPort] together with the same `previewWidthPx` x `previewHeightPx`.
     * @throws IllegalArgumentException for non-positive or non-finite sizes, or a sensor
     *   orientation that is not a multiple of 90 (catch it and fall back to the drawn sky).
     */
    fun horizontalFovDeg(
        focalLengthMm: Double,
        sensorWidthMm: Double,
        sensorHeightMm: Double,
        sensorOrientationDeg: Int,
        displayRotation: DisplayRotation,
        previewWidthPx: Double,
        previewHeightPx: Double,
        bufferWidthPx: Double,
        bufferHeightPx: Double,
        fillCenterCrop: Boolean,
    ): Double = previewFov(
        focalLengthMm, sensorWidthMm, sensorHeightMm, sensorOrientationDeg, displayRotation,
        previewWidthPx, previewHeightPx, bufferWidthPx, bufferHeightPx, fillCenterCrop,
    ).horizontalFovDeg

    /** The full result behind [horizontalFovDeg]; same arguments, same exceptions. */
    fun previewFov(
        focalLengthMm: Double,
        sensorWidthMm: Double,
        sensorHeightMm: Double,
        sensorOrientationDeg: Int,
        displayRotation: DisplayRotation,
        previewWidthPx: Double,
        previewHeightPx: Double,
        bufferWidthPx: Double,
        bufferHeightPx: Double,
        fillCenterCrop: Boolean,
    ): PreviewFov {
        val sizes = doubleArrayOf(
            focalLengthMm, sensorWidthMm, sensorHeightMm,
            previewWidthPx, previewHeightPx, bufferWidthPx, bufferHeightPx,
        )
        require(sizes.all { it.isFinite() && it > 0.0 }) { "focal length and all sizes must be finite and > 0" }
        require(sensorOrientationDeg % 90 == 0) { "sensor orientation must be a multiple of 90, was $sensorOrientationDeg" }

        // 1. Sensor -> buffer: largest centred crop of the buffer's aspect ratio on the sensor.
        val usedSensorWidthMm = min(sensorWidthMm, sensorHeightMm * bufferWidthPx / bufferHeightPx)
        val focalInBufferPx = focalLengthMm * bufferWidthPx / usedSensorWidthMm

        // 2. Buffer -> screen axes.
        val relative = ((sensorOrientationDeg + displayRotation.degrees) % 360 + 360) % 360
        val swapped = relative % 180 == 90
        val uprightWidthPx = if (swapped) bufferHeightPx else bufferWidthPx
        val uprightHeightPx = if (swapped) bufferWidthPx else bufferHeightPx

        // 3. Scale into the view.
        val sx = previewWidthPx / uprightWidthPx
        val sy = previewHeightPx / uprightHeightPx
        val scale = if (fillCenterCrop) max(sx, sy) else min(sx, sy)
        val imageW = uprightWidthPx * scale
        val imageH = uprightHeightPx * scale

        // 4. Pinhole.
        val focalPx = focalInBufferPx * scale
        return PreviewFov(
            horizontalFovDeg = 2.0 * atan(previewWidthPx / (2.0 * focalPx)) * Angles.RAD_TO_DEG,
            verticalFovDeg = 2.0 * atan(previewHeightPx / (2.0 * focalPx)) * Angles.RAD_TO_DEG,
            focalLengthPx = focalPx,
            imageWidthPx = imageW,
            imageHeightPx = imageH,
            visibleFractionX = min(1.0, previewWidthPx / imageW),
            visibleFractionY = min(1.0, previewHeightPx / imageH),
        )
    }

    /** Field of view (degrees) of a full sensor side of [sensorSideMm] behind a lens of [focalLengthMm]: `2 atan(side / 2f)`. */
    fun sensorSideFovDeg(focalLengthMm: Double, sensorSideMm: Double): Double =
        2.0 * atan(sensorSideMm / (2.0 * focalLengthMm)) * Angles.RAD_TO_DEG
}
