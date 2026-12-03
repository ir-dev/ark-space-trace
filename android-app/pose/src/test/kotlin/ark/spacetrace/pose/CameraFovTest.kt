package ark.spacetrace.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.atan

/**
 * Reference camera: focal length 4.38 mm, sensor 5.6 mm x 4.2 mm (4:3), `SENSOR_ORIENTATION` 90
 * (the usual back camera of a portrait-natural phone).
 *
 * Expected angles are computed in the test from `2 atan(side / 2f)` and pinned to literals that
 * were evaluated separately (Python `math.atan`, 2026-12-02):
 * long side 5.6 mm -> 65.17907 degrees, short side 4.2 mm -> 51.23097 degrees,
 * 3.15 mm (a 16:9 slice, or 75 % of the short side) -> 39.55606 degrees.
 */
class CameraFovTest {

    private val f = 4.38
    private val sw = 5.6
    private val sh = 4.2

    private fun fovOfMm(sideMm: Double): Double = 2 * Math.toDegrees(atan(sideMm / (2 * f)))

    private fun fov(
        orientation: Int, rotation: DisplayRotation, viewW: Double, viewH: Double,
        bufW: Double, bufH: Double, fill: Boolean,
    ) = CameraFov.previewFov(f, sw, sh, orientation, rotation, viewW, viewH, bufW, bufH, fill)

    @Test
    fun fullSensorLongSideIs65Point18Degrees() {
        // The textbook case: 2 atan(5.6 / (2 * 4.38)) = 2 atan(0.639269...) = 65.17907 degrees (~65.2).
        assertEquals(65.17907, fovOfMm(5.6), 5e-6)
        assertEquals(51.23097, fovOfMm(4.2), 5e-6)
        assertEquals(fovOfMm(5.6), CameraFov.sensorSideFovDeg(4.38, 5.6), 1e-12)

        // Landscape display (ROTATION_90 on a phone), 4:3 stream shown in a 4:3 view: the view's
        // width is the sensor's long side, nothing is cropped.
        val hfov = CameraFov.horizontalFovDeg(4.38, 5.6, 4.2, 90, DisplayRotation.R90, 1600.0, 1200.0, 4000.0, 3000.0, true)
        assertEquals(65.17907, hfov, 5e-6)
        assertEquals(fovOfMm(5.6), hfov, 1e-12)
    }

    @Test
    fun rotatedSensorWithPortraitDisplayPutsTheShortSideAcross() {
        // SENSOR_ORIENTATION 90 + ROTATION_0: the buffer's width (sensor long side) runs up the
        // screen. A 3:4 view shows the whole image: horizontal = short side, vertical = long side.
        val r = fov(90, DisplayRotation.R0, 1080.0, 1440.0, 4000.0, 3000.0, true)
        assertEquals(fovOfMm(4.2), r.horizontalFovDeg, 1e-12)
        assertEquals(fovOfMm(5.6), r.verticalFovDeg, 1e-12)
        assertEquals(51.23097, r.horizontalFovDeg, 5e-6)
        assertEquals(1.0, r.visibleFractionX, 1e-12)
        assertEquals(1.0, r.visibleFractionY, 1e-12)
        assertEquals(1080.0, r.imageWidthPx, 1e-9)
        assertEquals(1440.0, r.imageHeightPx, 1e-9)
        // Upside-down portrait (ROTATION_180) is the same; the two landscapes are the same as each other.
        assertEquals(r, fov(90, DisplayRotation.R180, 1080.0, 1440.0, 4000.0, 3000.0, true))
        assertEquals(
            fov(90, DisplayRotation.R90, 1440.0, 1080.0, 4000.0, 3000.0, true),
            fov(90, DisplayRotation.R270, 1440.0, 1080.0, 4000.0, 3000.0, true),
        )
        // A 270-degree sensor (some front/odd modules) behaves like a 90-degree one for FOV purposes.
        assertEquals(r, fov(270, DisplayRotation.R0, 1080.0, 1440.0, 4000.0, 3000.0, true))
    }

    @Test
    fun fillCenterCropsTheSidesOfATallView() {
        // Same camera, but the preview fills a 9:16 portrait view (1080 x 1920). The upright image
        // is 3:4, so FILL_CENTER scales it to the view's height (1440 x 1920) and cuts 180 px off
        // each side: only 1080/1440 = 75 % of the image width is visible.
        val r = fov(90, DisplayRotation.R0, 1080.0, 1920.0, 4000.0, 3000.0, true)
        assertEquals(1440.0, r.imageWidthPx, 1e-9)
        assertEquals(1920.0, r.imageHeightPx, 1e-9)
        assertEquals(0.75, r.visibleFractionX, 1e-12)
        assertEquals(1.0, r.visibleFractionY, 1e-12)
        // Vertical: still the whole long side. Horizontal: 75 % of the short side *in tangent*, not in angle.
        assertEquals(fovOfMm(5.6), r.verticalFovDeg, 1e-12)
        assertEquals(fovOfMm(4.2 * 0.75), r.horizontalFovDeg, 1e-12)
        assertEquals(39.55606, r.horizontalFovDeg, 5e-6)
        // The crop costs 11.67 degrees of horizontal field compared with the uncropped 51.23.
        assertEquals(11.67491, fovOfMm(4.2) - r.horizontalFovDeg, 5e-6)
    }

    @Test
    fun fitCenterShowsEverythingAndTheViewSpansMoreThanTheLens() {
        // FIT_CENTER in the same 9:16 view: the 3:4 image is scaled to the view's width (1080 x 1440)
        // and centred with 240 px bars above and below. Horizontally the view is exactly the
        // image; vertically the view (1920 px) extends beyond the image (1440 px).
        val r = fov(90, DisplayRotation.R0, 1080.0, 1920.0, 4000.0, 3000.0, false)
        assertEquals(1080.0, r.imageWidthPx, 1e-9)
        assertEquals(1440.0, r.imageHeightPx, 1e-9)
        assertEquals(1.0, r.visibleFractionX, 1e-12)
        assertEquals(1.0, r.visibleFractionY, 1e-12)
        assertEquals(fovOfMm(4.2), r.horizontalFovDeg, 1e-12)
        assertEquals(fovOfMm(5.6 * 1920.0 / 1440.0), r.verticalFovDeg, 1e-12)
        assertTrue(r.verticalFovDeg > fovOfMm(5.6))
        // The image's own top edge (240 px down) is still at half the lens's long-side FOV.
        val vp = ViewPort(1080.0, 1920.0, r.horizontalFovDeg)
        val basis = VirtualCamera.basis(0.0, 0.0)
        val topOfImage = SkyProjector.project(0.0, fovOfMm(5.6) / 2, basis, vp)!!
        assertEquals(240.0, topOfImage.y, 1e-9)
    }

    @Test
    fun sixteenByNineStreamFromAFourByThreeSensorLosesTopAndBottom() {
        // A 1920 x 1080 stream uses the sensor's full width and the middle 5.6 * 9/16 = 3.15 mm of
        // its 4.2 mm height. Landscape display, 16:9 view, no further crop.
        val r = fov(90, DisplayRotation.R90, 1920.0, 1080.0, 1920.0, 1080.0, true)
        assertEquals(fovOfMm(5.6), r.horizontalFovDeg, 1e-12)
        assertEquals(fovOfMm(3.15), r.verticalFovDeg, 1e-12)
        assertEquals(39.55606, r.verticalFovDeg, 5e-6)
        // Portrait display with a 9:16 view: the same two numbers, swapped.
        val p = fov(90, DisplayRotation.R0, 1080.0, 1920.0, 1920.0, 1080.0, true)
        assertEquals(fovOfMm(3.15), p.horizontalFovDeg, 1e-12)
        assertEquals(fovOfMm(5.6), p.verticalFovDeg, 1e-12)
        assertEquals(1.0, p.visibleFractionX, 1e-12)
    }

    @Test
    fun streamNarrowerThanTheSensorLosesItsSides() {
        // A 1:1 stream (1080 x 1080) from the 4:3 sensor uses the middle 4.2 mm of the width.
        val r = fov(90, DisplayRotation.R90, 1000.0, 1000.0, 1080.0, 1080.0, true)
        assertEquals(fovOfMm(4.2), r.horizontalFovDeg, 1e-12)
        assertEquals(fovOfMm(4.2), r.verticalFovDeg, 1e-12)
    }

    @Test
    fun landscapeNaturalTabletWithUnrotatedSensor() {
        // Tablet whose natural orientation is landscape: SENSOR_ORIENTATION is typically 0 and
        // ROTATION_0 is landscape. The buffer is then upright as it is.
        val r = fov(0, DisplayRotation.R0, 1600.0, 1200.0, 4000.0, 3000.0, true)
        assertEquals(fovOfMm(5.6), r.horizontalFovDeg, 1e-12)
        assertEquals(fovOfMm(4.2), r.verticalFovDeg, 1e-12)
        // Held in portrait (ROTATION_90 or 270): short side across.
        assertEquals(fovOfMm(4.2), fov(0, DisplayRotation.R270, 1200.0, 1600.0, 4000.0, 3000.0, true).horizontalFovDeg, 1e-12)
        assertEquals(fovOfMm(4.2), fov(0, DisplayRotation.R90, 1200.0, 1600.0, 4000.0, 3000.0, true).horizontalFovDeg, 1e-12)
    }

    @Test
    fun resultFeedsViewPortConsistently() {
        // ViewPort(view size, hfov) must reproduce the same focal length and vertical field.
        val r = fov(90, DisplayRotation.R0, 1080.0, 2340.0, 1920.0, 1440.0, true)
        val vp = ViewPort(1080.0, 2340.0, r.horizontalFovDeg)
        assertEquals(r.focalLengthPx, vp.focalLengthPx, 1e-9)
        assertEquals(r.verticalFovDeg, vp.verticalFovDeg, 1e-10)
        // Only the ratio of buffer pixels matters, not the resolution.
        val lowRes = fov(90, DisplayRotation.R0, 1080.0, 2340.0, 640.0, 480.0, true)
        assertEquals(r.horizontalFovDeg, lowRes.horizontalFovDeg, 1e-12)
        // A longer lens narrows the view.
        val tele = CameraFov.horizontalFovDeg(8.76, sw, sh, 90, DisplayRotation.R0, 1080.0, 2340.0, 1920.0, 1440.0, true)
        assertTrue(tele < r.horizontalFovDeg / 1.8)
    }

    @Test
    fun invalidCharacteristicsAreRejected() {
        fun expectThrows(block: () -> Unit) {
            try {
                block()
                fail("expected IllegalArgumentException")
            } catch (expected: IllegalArgumentException) {
                // good
            }
        }
        expectThrows { CameraFov.horizontalFovDeg(0.0, sw, sh, 90, DisplayRotation.R0, 1080.0, 1920.0, 4000.0, 3000.0, true) }
        expectThrows { CameraFov.horizontalFovDeg(f, Double.NaN, sh, 90, DisplayRotation.R0, 1080.0, 1920.0, 4000.0, 3000.0, true) }
        expectThrows { CameraFov.horizontalFovDeg(f, sw, sh, 90, DisplayRotation.R0, 0.0, 0.0, 4000.0, 3000.0, true) }
        expectThrows { CameraFov.horizontalFovDeg(f, sw, sh, 45, DisplayRotation.R0, 1080.0, 1920.0, 4000.0, 3000.0, true) }
        expectThrows { CameraFov.horizontalFovDeg(f, sw, sh, 90, DisplayRotation.R0, 1080.0, 1920.0, -1.0, 3000.0, true) }
    }
}
