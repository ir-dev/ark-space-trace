package ark.spacetrace.app.feature.lab

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.learning.labs.DistanceLab
import ark.spacetrace.learning.labs.DistanceLabResult
import ark.spacetrace.learning.labs.DistanceLabState
import ark.spacetrace.learning.labs.LabConstants
import ark.spacetrace.learning.labs.P2
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private const val R = LabConstants.EARTH_RADIUS_KM
/** How far the observer can walk each way, km (the 400 km satellite's horizon is 2,201 km away). */
private const val MAX_WALK_KM = 3_000.0
private const val WALK_STEP_KM = 250.0
private const val VIEW_HALF_WIDTH_KM = 3_400.0
private val PRESETS = listOf(
    LabPreset("overhead", "Straight below"),
    LabPreset("default", "Start here"),
    LabPreset("low", "Far away"),
)

@Composable
internal fun DistanceLabScreen(preset: String?, settings: Settings, onBack: () -> Unit, onLesson: (String) -> Unit) {
    val tried = rememberLabTried("distance")
    val first = DistanceLab.presets[preset] ?: DistanceLab.presets.getValue("default")
    var chosen by rememberSaveable { mutableStateOf<String?>(if (DistanceLab.presets.containsKey(preset)) preset else "default") }
    var offset by rememberSaveable { mutableDoubleStateOf(first.observerOffsetKm) }
    val altitude = first.satelliteAltitudeKm
    val result = remember(offset, altitude) { DistanceLab.evaluate(DistanceLabState(altitude, offset)) }

    fun walk(to: Double) {
        tried(); chosen = null
        offset = ((to / 50.0).roundToInt() * 50.0).coerceIn(-MAX_WALK_KM, MAX_WALK_KM)
    }
    val side = when {
        offset < 0 -> "to the left of"
        offset > 0 -> "to the right of"
        else -> "right under"
    }
    val groundWords = if (offset == 0.0) "Right under the satellite" else "${LabFormat.km(abs(offset))} $side the point under the satellite"
    LabPage(
        labId = "distance", settings = settings, onBack = onBack, onLesson = onLesson,
        intro = "A satellite's height is not how far it is from you. Walk the observer along the ground and compare the two numbers.",
        scaleNote = "Not to scale: heights stretched about ×3",
        explanation = result.explain(),
        speech = "${result.describe()} ${result.explain()}",
        happy = result.aboveHorizon,
        presets = PRESETS, selectedPreset = chosen,
        onPreset = { key -> DistanceLab.presets[key]?.let { s -> tried(); chosen = key; offset = s.observerOffsetKm } },
        limits = DistanceLab.limits,
        diagram = { m, _ -> DistanceDiagram(result, offset, m) },
        controls = {
            StepperRow(
                label = "Where the observer stands", value = groundWords,
                less = "Walk left", more = "Walk right",
                canLess = offset > -MAX_WALK_KM, canMore = offset < MAX_WALK_KM,
                onLess = { walk(offset - WALK_STEP_KM) }, onMore = { walk(offset + WALK_STEP_KM) },
            ) {
                Slider(
                    value = offset.toFloat(), onValueChange = { walk(it.toDouble()) },
                    valueRange = (-MAX_WALK_KM).toFloat()..MAX_WALK_KM.toFloat(),
                    modifier = Modifier.fillMaxWidth().semantics { stateDescription = groundWords },
                )
            }
        },
        facts = { detail ->
            Fact("Satellite's height (altitude)", LabFormat.km(result.altitudeKm), LocalSpace.current.accent)
            Fact("Distance from the observing point", LabFormat.km(result.slantRangeKm) + if (!result.aboveHorizon) ", straight through Earth" else "", LocalSpace.current.accent2)
            Fact("Can the observer see it?", if (result.aboveHorizon) "Yes, it is above the horizon" else "No, Earth's curve hides it")
            if (detail) {
                Fact("How high in the observer's sky", LabFormat.degrees(result.elevationDeg) + if (result.elevationDeg < 0) " (below the horizon)" else " above the horizon")
                Fact("Farthest walk that still sees it", LabFormat.km(result.horizonOffsetKm))
                Fact("Distance divided by height", String.format(java.util.Locale.ENGLISH, "%.2f times", result.slantRangeKm / result.altitudeKm))
                DetailNote(
                    "The distance is the long side of a triangle made by Earth's centre, the observer and the satellite. Only straight " +
                        "overhead are distance and height the same. The picture stretches heights so you can see them; the numbers are " +
                        "for the real-sized Earth.",
                )
            }
        },
    )
}

@Composable
private fun DistanceDiagram(result: DistanceLabResult, offset: Double, modifier: Modifier) {
    val p = LocalSpace.current
    val description = "A curved piece of Earth with a satellite above it. The observer stands " +
        (if (offset == 0.0) "right under the satellite. " else "${LabFormat.km(abs(offset))} along the ground from the point under it. ") +
        result.describe() + " " + result.explain()
    LabCanvas(description, modifier) { measurer ->
        val yMin = R * cos(VIEW_HALF_WIDTH_KM / R) - 120.0
        val yMax = R + result.altitudeKm + 280.0
        val fit = StretchFit(-VIEW_HALF_WIDTH_KM, VIEW_HALF_WIDTH_KM, yMin, yMax, size.width, size.height)
        fun at(q: P2) = fit.map(q).offset()

        // Earth's surface: the true circle, drawn with heights stretched.
        val ground = Path()
        var x = -VIEW_HALF_WIDTH_KM - 100
        var firstPoint = true
        while (x <= VIEW_HALF_WIDTH_KM + 100) {
            val q = fit.map(x, sqrt(R * R - x * x))
            if (firstPoint) { ground.moveTo(q.x, q.y); firstPoint = false } else ground.lineTo(q.x, q.y)
            x += 50.0
        }
        val air = Path().apply { addPath(ground) }
        drawPath(air, LabInk.air, style = Stroke(10.dp.toPx(), cap = StrokeCap.Round))
        ground.lineTo(size.width + 10f, size.height + 10f)
        ground.lineTo(-10f, size.height + 10f)
        ground.close()
        drawPath(ground, Brush.verticalGradient(listOf(LabInk.land, LabInk.ocean), startY = size.height * 0.5f, endY = size.height))

        // Horizon marks: beyond these points on the ground, Earth's curve hides the satellite.
        for (sign in listOf(-1.0, 1.0)) {
            val g = sign * result.horizonOffsetKm / R
            val h = at(P2(R * sin(g), R * cos(g)))
            drawLine(p.caution, Offset(h.x, h.y), Offset(h.x, h.y - 16.dp.toPx()), 2.5.dp.toPx())
            drawCircle(p.caution, 3.5.dp.toPx(), Offset(h.x, h.y - 16.dp.toPx()))
        }
        // Label the flag on the side away from the observer, so it never sits on "You".
        val hzSign = if (offset > 0) -1.0 else 1.0
        val hzAngle = hzSign * result.horizonOffsetKm / R
        val hz = at(P2(R * sin(hzAngle), R * cos(hzAngle)))
        drawLabel(measurer, "Last place it can be seen", Offset(hz.x, hz.y - 30.dp.toPx()), p, p.caution, size = 12f)

        val sat = at(result.satellitePoint)
        val below = at(P2(0.0, R))
        val obs = at(result.observerPoint)
        // The height: straight down to the ground.
        drawDashed(sat, below, p.accent, 2.5.dp.toPx())
        // On the side away from the observer, so it never sits on the distance label.
        val heightLeft = offset > 0
        drawLabel(
            measurer, "Height ${LabFormat.km(result.altitudeKm)}",
            Offset(below.x + (if (heightLeft) -6 else 6).dp.toPx(), (sat.y + below.y) / 2), p, p.accent,
            centred = false, end = heightLeft,
        )
        // The observer's own flat horizon, a short line along the ground.
        val g = result.observerPoint
        val tx = cos(offset / R)
        val ty = -sin(offset / R)
        drawLine(p.text.copy(alpha = 0.55f), at(P2(g.x - tx * 500, g.y - ty * 500)), at(P2(g.x + tx * 500, g.y + ty * 500)), 1.5.dp.toPx())
        // The distance: the straight line from the observer to the satellite.
        if (result.aboveHorizon) drawLine(p.accent2, obs, sat, 3.dp.toPx(), StrokeCap.Round)
        else {
            drawDashed(obs, sat, p.accent3, 3.dp.toPx())
            // The middle of the part inside Earth, but never on top of the observer (just past the
            // horizon that part is only a few kilometres long, right at their feet).
            val inside = at(closestToCentre(result.observerPoint, result.satellitePoint))
            val minGap = 30.dp.toPx()
            val gap = (inside - obs).getDistance()
            val toSat = sat - obs
            val cross = if (gap >= minGap) inside else obs + toSat * (minGap / toSat.getDistance())
            drawCross(cross, 7.dp.toPx(), p.accent3, 2.5.dp.toPx())
        }
        val mid = Offset((obs.x + sat.x) / 2, (obs.y + sat.y) / 2)
        // Just above the outer side of the line: its nearest corner is clear of the line at any slope.
        if (offset != 0.0) {
            drawLabel(
                measurer, "Distance ${LabFormat.km(result.slantRangeKm)}",
                Offset(mid.x + (if (offset > 0) 8 else -8).dp.toPx(), mid.y - 14.dp.toPx()), p, p.accent2,
                centred = false, end = offset < 0,
            )
        }

        drawLabSatellite(sat, 10.dp.toPx(), p.accent)
        drawObserver(obs, 10.dp.toPx(), p.text)
        drawLabel(measurer, "You", Offset(obs.x, obs.y + 18.dp.toPx()), p)
    }
}

/** A simple standing person (head and body), feet at [feet]. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawObserver(feet: Offset, s: Float, colour: androidx.compose.ui.graphics.Color) {
    drawLine(colour, feet, Offset(feet.x, feet.y - s * 1.4f), s * 0.45f, StrokeCap.Round)
    drawCircle(colour, s * 0.45f, Offset(feet.x, feet.y - s * 2.1f))
}
