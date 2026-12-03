package ark.spacetrace.app.feature.sky

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.sin

/**
 * The colours of the drawn sky, worked out from how high the Sun is ([sunElevationDeg], geometric,
 * degrees; negative is below the horizon). Only the Sun's height is used, never its direction: the
 * glow at dusk is drawn the same all the way round, so nothing on the chart points at the Sun.
 *
 * The daytime sky is kept deeper than a real one so that names and shapes stay readable on it.
 * These are drawing colours, not a weather report: the chart always shows a clear sky.
 */
object SkyColours {
    private class Key(val sunDeg: Double, val zenith: Color, val horizon: Color, val ground: Color, val groundFar: Color)

    private val KEYS = listOf(
        // Deep night.
        Key(-18.0, Color(0xFF03060F), Color(0xFF0C1836), Color(0xFF0A1420), Color(0xFF04070D)),
        // The last of the blue.
        Key(-12.0, Color(0xFF060C22), Color(0xFF1B2D5E), Color(0xFF0B1622), Color(0xFF05080F)),
        // Dusk and dawn: a warm band low down.
        Key(-6.0, Color(0xFF0D1B45), Color(0xFF6C4F7A), Color(0xFF101C25), Color(0xFF070B11)),
        Key(-1.0, Color(0xFF1A3A78), Color(0xFFC98562), Color(0xFF16261F), Color(0xFF0A120E)),
        // Low Sun.
        Key(4.0, Color(0xFF1D4F98), Color(0xFF7C96B8), Color(0xFF1B3324), Color(0xFF0D1A12)),
        // Day.
        Key(12.0, Color(0xFF1F58A6), Color(0xFF5E96CC), Color(0xFF20402A), Color(0xFF0F2015)),
    )

    private fun blend(sunElevationDeg: Double, pick: (Key) -> Color): Color {
        val first = KEYS.first()
        val last = KEYS.last()
        if (sunElevationDeg <= first.sunDeg) return pick(first)
        if (sunElevationDeg >= last.sunDeg) return pick(last)
        val i = KEYS.indexOfLast { it.sunDeg <= sunElevationDeg }
        val a = KEYS[i]
        val b = KEYS[i + 1]
        return lerp(pick(a), pick(b), ((sunElevationDeg - a.sunDeg) / (b.sunDeg - a.sunDeg)).toFloat())
    }

    /** The colour straight up. */
    fun zenith(sunElevationDeg: Double): Color = blend(sunElevationDeg) { it.zenith }

    /** The colour just above the horizon, where the air is thickest. */
    fun horizon(sunElevationDeg: Double): Color = blend(sunElevationDeg) { it.horizon }

    /** The ground beside the horizon line, and far below it. */
    fun groundNear(sunElevationDeg: Double): Color = blend(sunElevationDeg) { it.ground }
    fun groundFar(sunElevationDeg: Double): Color = blend(sunElevationDeg) { it.groundFar }

    /**
     * The sky colour [elevationDeg] above the horizon. The light band hugs the horizon, as in a
     * real sky. Elevations past straight up fold back; below the horizon the horizon colour is kept.
     */
    fun at(sunElevationDeg: Double, elevationDeg: Double): Color {
        val el = (if (elevationDeg > 90.0) 180.0 - elevationDeg else elevationDeg).coerceIn(0.0, 90.0)
        val up = sin(Math.toRadians(el))
        val towardsHorizon = (1.0 - up) * (1.0 - up) * (1.0 - up)
        return lerp(zenith(sunElevationDeg), horizon(sunElevationDeg), towardsHorizon.toFloat())
    }

    /**
     * How strongly stars are drawn, 0..1. In daylight real stars cannot be seen; they stay on the
     * chart, faint, because they are used for lining the phone up.
     */
    fun starStrength(sunElevationDeg: Double): Float = when {
        sunElevationDeg <= -12.0 -> 1f
        sunElevationDeg >= 0.0 -> DAY_STARS
        else -> (DAY_STARS + (1f - DAY_STARS) * (-sunElevationDeg / 12.0)).toFloat()
    }

    /** The night-vision theme keeps the whole chart dark: colours are pulled towards black. */
    fun dimmed(c: Color): Color = Color(c.red * NIGHT_THEME, c.green * NIGHT_THEME, c.blue * NIGHT_THEME, c.alpha)

    const val DAY_STARS = 0.3f
    private const val NIGHT_THEME = 0.45f

    /** Used before the first sky is worked out: a dark sky, so nothing flashes bright. */
    const val UNKNOWN_SUN_DEG = -90.0
}

/**
 * The shape of the lit part of the Moon as a drawing recipe: the lit limb is a half circle, and
 * the edge of the shadow is half an ellipse whose width follows the lit fraction.
 *
 * @property terminator half-width of that ellipse as a part of the radius, -1..1: positive bulges
 *   towards the lit limb (a crescent), negative away from it (more than half lit), 0 is a half Moon.
 * @property litOnRight where the lit limb is drawn. The Moon is drawn upright as seen from the
 *   northern half of Earth and mirrored for the southern half; its real tilt is not worked out.
 */
data class MoonShape(val terminator: Float, val litOnRight: Boolean) {
    companion object {
        fun of(illuminatedFraction: Double, waxing: Boolean, southern: Boolean): MoonShape =
            MoonShape((1.0 - 2.0 * illuminatedFraction.coerceIn(0.0, 1.0)).toFloat(), waxing != southern)
    }
}
