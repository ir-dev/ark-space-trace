package ark.spacetrace.app.feature.sky

import ark.spacetrace.sky.SkyLight
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The folded strip of the Sky screen when nothing is chosen. */
class SkyStripTest {
    private fun frame(light: SkyLight) = SkyFrame(
        at = Instant.parse("2026-12-03T18:00:00Z"), kind = SkyTimeKind.NOW, above = emptyList(), selected = null,
        selectedFailure = null, moon = null, stars = emptyList(), light = light, failedCount = 0,
    )

    @Test
    fun theSunWarningIsNeverFoldedAway() {
        val (_, line) = skyStrip(null, frame(SkyLight.DAY), null, "Chennai", 12, phoneMode = true, kind = SkyTimeKind.NOW)
        assertTrue(line.contains("Never look at the Sun"))
    }

    @Test
    fun aDarkSkySaysHowManyThingsAreUp() {
        val (title, line) = skyStrip(null, frame(SkyLight.DARK), null, "Chennai", 12, phoneMode = false, kind = SkyTimeKind.NOW)
        assertEquals("Drag the sky. Tap a shape.", title)
        assertEquals("12 things are above Chennai's horizon now", line)
    }

    @Test
    fun anotherTimeIsNeverCalledNow() {
        val (_, line) = skyStrip(null, frame(SkyLight.DARK), null, "Chennai", 3, phoneMode = false, kind = SkyTimeKind.PREDICTION)
        assertEquals("3 things are above Chennai's horizon at that time", line)
    }

    @Test
    fun beforeTheFirstSkyItSaysSo() {
        val (title, line) = skyStrip(null, null, null, "Chennai", 0, phoneMode = true, kind = SkyTimeKind.NOW)
        assertEquals("Move the phone around. Tap a shape.", title)
        assertEquals("Getting the sky ready…", line)
    }
}
