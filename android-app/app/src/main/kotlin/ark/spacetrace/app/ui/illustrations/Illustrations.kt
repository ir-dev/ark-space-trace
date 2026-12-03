package ark.spacetrace.app.ui.illustrations

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.ui.components.drawEarthScene
import ark.spacetrace.app.ui.theme.LocalSpace

/**
 * Every lesson picture the app can draw: id → the states it draws. A state the lessons name but
 * that is missing here would fall back to the id's default picture; `IllustrationCoverageTest`
 * checks that the lessons and this list agree. Each id also draws a sensible picture for a null
 * state (the screen's default).
 */
val DrawnIllustrations: Map<String, Set<String>> = linkedMapOf(
    "earth-moon" to setOf("both", "moon", "satellite"),
    "mascot" to setOf("cheer", "think"),
    "orbit-cannon" to setOf("slow", "faster", "orbit", "escape"),
    "rocket-launch" to setOf("liftoff", "turn", "staging", "insertion", "height-only"),
    "orbit-families" to setOf("all", "leo", "meo", "geo", "inclined-geo", "polar", "sso"),
    "satellite-jobs" to setOf("all", "weather", "communications", "navigation", "science", "earth-observation"),
    "satellite-cutaway" to setOf("all", "solar-arrays", "propulsion"),
    "sun-shadow" to setOf("sunlit", "entering", "eclipse", "leaving"),
    "ground-link" to setOf("idle", "command", "telemetry", "data", "blocked", "relay"),
    "nav-signals" to setOf("one", "two", "three", "four"),
    "earth-sensing" to setOf("optical-day", "optical-night", "infrared", "radar"),
    "reaction-wheel" to setOf("still", "wheel-spins", "body-turns", "panels-to-sun", "panels-away", "telescope"),
    "space-station" to setOf("free-fall", "inside-air", "outside-vacuum"),
    "visibility-sky" to setOf("visible", "in-shadow", "daytime", "below-horizon"),
    "distance-diagram" to setOf("overhead", "low-angle", "horizon"),
    "debris-types" to setOf("all", "active", "inactive", "rocket-body", "fragments", "too-small"),
    "clean-space" to setOf("left-in-orbit", "drag", "controlled-reentry", "graveyard"),
    "how-we-know" to setOf("observe", "catalogue", "predict", "uncertain"),
    "sky-lights" to setOf("all", "satellite", "station"),
)

/**
 * A lesson picture, drawn in code (original artwork, no image files), in a rounded frame of aspect
 * 1.6. [state] follows the child's choice, slider band or step; unknown states draw the id's
 * default and unknown ids a plain space scene, so a content change can never crash a lesson.
 * Pictures are still (no motion is needed to understand them). Screen readers get [description].
 */
@Composable
fun Illustration(id: String, state: String?, description: String, modifier: Modifier = Modifier) {
    val p = LocalSpace.current
    val measurer = rememberTextMeasurer()
    val shape = RoundedCornerShape(26.dp)
    Canvas(
        modifier.fillMaxWidth().aspectRatio(1.6f).clip(shape)
            .border(1.5.dp, p.outline.copy(alpha = 0.8f), shape)
            .graphicsLayer { alpha = if (p.isNight) 0.85f else 1f }
            .semantics { contentDescription = description },
    ) {
        drawRect(Brush.verticalGradient(listOf(p.skyTop, p.skyHorizon)))
        drawCircle(
            Brush.radialGradient(listOf(p.nebulaA.copy(alpha = 0.45f), Color.Transparent), center = Offset(size.width * 0.88f, size.height * 0.08f), radius = size.width * 0.55f),
            size.width * 0.55f, Offset(size.width * 0.88f, size.height * 0.08f),
        )
        val pic = Pic(this, p, measurer)
        val s = state?.takeIf { DrawnIllustrations[id]?.contains(it) == true }
        when (id) {
            "earth-moon" -> pic.drawEarthMoon(s ?: "both")
            "mascot" -> pic.drawMascot(s ?: "cheer")
            "orbit-cannon" -> pic.drawOrbitCannon(s ?: "slow")
            "rocket-launch" -> pic.drawRocketLaunch(s ?: "liftoff")
            "orbit-families" -> pic.drawOrbitFamilies(s ?: "all")
            "satellite-jobs" -> pic.drawSatelliteJobs(s ?: "all")
            "satellite-cutaway" -> pic.drawCutaway(s ?: "all")
            "sun-shadow" -> pic.drawSunShadow(s ?: "sunlit")
            "ground-link" -> pic.drawGroundLink(s ?: "idle")
            "nav-signals" -> pic.drawNavSignals(s ?: "one")
            "earth-sensing" -> pic.drawEarthSensing(s ?: "optical-day")
            "reaction-wheel" -> pic.drawReactionWheel(s ?: "still")
            "space-station" -> pic.drawSpaceStation(s ?: "free-fall")
            "visibility-sky" -> pic.drawVisibilitySky(s ?: "visible")
            "distance-diagram" -> pic.drawDistanceDiagram(s ?: "overhead")
            "debris-types" -> pic.drawDebrisTypes(s ?: "all")
            "clean-space" -> pic.drawCleanSpace(s ?: "left-in-orbit")
            "how-we-know" -> pic.drawHowWeKnow(s ?: "observe")
            "sky-lights" -> pic.drawSkyLights(s ?: "all")
            else -> {
                pic.stars(id.hashCode(), 36)
                drawEarthScene(0.2f, p, stars = false)
            }
        }
    }
}

/**
 * Every picture in every state, with its id and state written under it. For checking the drawings
 * (a debug screen), never part of a child's path through the app.
 */
@Composable
fun IllustrationGallery(modifier: Modifier = Modifier) {
    val p = LocalSpace.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for ((id, states) in DrawnIllustrations) {
            // A null state draws the id's default state, which is in this list too.
            for (state in states) {
                Text("$id · $state", style = MaterialTheme.typography.titleSmall, color = p.text)
                Illustration(id, state, "$id, $state")
            }
        }
        Text("unknown id · (fallback)", style = MaterialTheme.typography.titleSmall, color = p.text)
        Illustration("no-such-picture", null, "fallback")
    }
}
