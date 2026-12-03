package ark.spacetrace.app.feature.sky

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyColoursTest {
    @Test
    fun theSkyGetsDarkerAsTheSunGoesDown() {
        val heights = listOf(30.0, 4.0, -1.0, -6.0, -12.0, -18.0, -40.0)
        val straightUp = heights.map { SkyColours.zenith(it).luminance() }
        for (i in 1 until straightUp.size) assertTrue("zenith at ${heights[i]}°", straightUp[i] <= straightUp[i - 1] + 1e-6f)
        assertTrue(SkyColours.zenith(-40.0).luminance() < 0.01f)
    }

    @Test
    fun theSkyIsLightestLowDown() {
        for (sun in listOf(30.0, 0.0, -8.0, -30.0)) {
            val low = SkyColours.at(sun, 1.0).luminance()
            val high = SkyColours.at(sun, 85.0).luminance()
            assertTrue("sun at $sun°", low > high)
        }
    }

    @Test
    fun theEndsOfTheSkyAreTheZenithAndHorizonColours() {
        assertEquals(SkyColours.horizon(-3.0), SkyColours.at(-3.0, 0.0))
        assertEquals(SkyColours.zenith(-3.0), SkyColours.at(-3.0, 90.0))
        // Past straight up the sky folds back; below the horizon the horizon colour is kept.
        assertEquals(SkyColours.at(10.0, 70.0), SkyColours.at(10.0, 110.0))
        assertEquals(SkyColours.horizon(10.0), SkyColours.at(10.0, -25.0))
    }

    @Test
    fun coloursBetweenTheKeyHeightsAreBlended() {
        val between = SkyColours.zenith(-9.0)
        assertTrue(between.luminance() > SkyColours.zenith(-12.0).luminance())
        assertTrue(between.luminance() < SkyColours.zenith(-6.0).luminance())
        // Outside the table the nearest end is used.
        assertEquals(SkyColours.zenith(-18.0), SkyColours.zenith(-60.0))
        assertEquals(SkyColours.zenith(12.0), SkyColours.zenith(70.0))
    }

    @Test
    fun namesStayReadableOnTheDaytimeSky() {
        // Names are cream on a dark plate, shapes are bright: the sky itself must stay fairly deep.
        for (sun in listOf(60.0, 12.0, 4.0, -1.0, -6.0)) {
            for (el in listOf(0.0, 10.0, 45.0, 90.0)) assertTrue("sun $sun°, $el° up", SkyColours.at(sun, el).luminance() < 0.34f)
        }
    }

    @Test
    fun starsFadeInDaylightButNeverVanish() {
        assertEquals(1f, SkyColours.starStrength(-30.0), 0f)
        assertEquals(1f, SkyColours.starStrength(-12.0), 0f)
        assertEquals(SkyColours.DAY_STARS, SkyColours.starStrength(0.0), 1e-6f)
        assertEquals(SkyColours.DAY_STARS, SkyColours.starStrength(50.0), 0f)
        val dusk = SkyColours.starStrength(-6.0)
        assertTrue(dusk > SkyColours.DAY_STARS && dusk < 1f)
    }

    @Test
    fun theNightVisionThemeDimsEveryColour() {
        val c = SkyColours.horizon(20.0)
        val d = SkyColours.dimmed(c)
        assertTrue(d.luminance() < c.luminance() * 0.5f)
        assertEquals(c.alpha, d.alpha, 0f)
        assertEquals(Color.Black, SkyColours.dimmed(Color.Black))
    }

    @Test
    fun theGroundIsDarkerThanTheSkyBesideIt() {
        for (sun in listOf(40.0, 0.0, -30.0)) {
            assertTrue(SkyColours.groundNear(sun).luminance() < SkyColours.horizon(sun).luminance())
            assertTrue(SkyColours.groundFar(sun).luminance() <= SkyColours.groundNear(sun).luminance())
        }
    }

    @Test
    fun theMoonShapeFollowsTheLitFraction() {
        assertEquals(1f, MoonShape.of(0.0, waxing = true, southern = false).terminator, 0f)
        assertEquals(0f, MoonShape.of(0.5, waxing = true, southern = false).terminator, 1e-6f)
        assertEquals(-1f, MoonShape.of(1.0, waxing = true, southern = false).terminator, 0f)
        assertTrue(MoonShape.of(0.2, true, false).terminator > 0f) // a crescent
        assertTrue(MoonShape.of(0.8, true, false).terminator < 0f) // more than half lit
        // Out-of-range input is held to the disc.
        assertEquals(-1f, MoonShape.of(1.4, true, false).terminator, 0f)
    }

    @Test
    fun theLitSideIsMirroredSouthOfTheEquatorAndAfterFullMoon() {
        assertTrue(MoonShape.of(0.3, waxing = true, southern = false).litOnRight)
        assertFalse(MoonShape.of(0.3, waxing = false, southern = false).litOnRight)
        assertFalse(MoonShape.of(0.3, waxing = true, southern = true).litOnRight)
        assertTrue(MoonShape.of(0.3, waxing = false, southern = true).litOnRight)
    }
}
