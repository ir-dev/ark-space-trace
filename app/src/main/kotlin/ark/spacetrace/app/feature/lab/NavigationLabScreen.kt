package ark.spacetrace.app.feature.lab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.drawStar
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.learning.labs.FixResult
import ark.spacetrace.learning.labs.NavigationLab
import ark.spacetrace.learning.labs.P2
import kotlin.math.roundToInt

/** The clock error the "wrong clock" button adds to every distance, km (the lab tests use 7.5 km). */
private const val CLOCK_ERROR_KM = 7.5
private val PRESETS = listOf(
    LabPreset("default", "No circles yet"),
    LabPreset("two-circles", "Two circles"),
    LabPreset("three-circles", "Three circles"),
)
private val presetCount = mapOf("default" to 0, "two-circles" to 2, "three-circles" to 3)

@Composable
internal fun NavigationLabScreen(preset: String?, settings: Settings, onBack: () -> Unit, onLesson: (String) -> Unit) {
    val p = LocalSpace.current
    val tried = rememberLabTried("navigation")
    val (beacons, receiver) = NavigationLab.presets.getValue("default")
    var chosen by rememberSaveable { mutableStateOf<String?>(if (presetCount.containsKey(preset)) preset else "default") }
    var count by rememberSaveable { mutableIntStateOf(presetCount[preset] ?: 0) }
    var wrongClock by rememberSaveable { mutableStateOf(false) }

    val used = beacons.take(count)
    val bias = if (wrongClock) CLOCK_ERROR_KM else 0.0
    val measured = remember(count, wrongClock) { NavigationLab.ranges(used, receiver, bias) }
    val fix = remember(count, wrongClock) { NavigationLab.fix(used, measured) }
    val clockFix = remember(count, wrongClock) { if (wrongClock) NavigationLab.fixWithClockBias(used, measured) else null }

    val places = when (fix) {
        is FixResult.Ring -> "Many: every place on the circle"
        is FixResult.TwoPoints -> "Two"
        is FixResult.OnePoint -> if (fix.residualKm <= NavigationLab.MEET_TOLERANCE_KM) "One" else "None exactly; this is the best fit"
        is FixResult.NoIntersection -> if (count == 0) "Anywhere: no circles yet" else "None"
    }
    val clockWords = String.format(java.util.Locale.ENGLISH, "%.1f km", CLOCK_ERROR_KM)
    val explanation = fix.explain() + if (wrongClock && count > 0) " The phone's clock is wrong, so every distance is $clockWords too long." else ""
    LabPage(
        labId = "navigation", settings = settings, onBack = onBack, onLesson = onLesson,
        intro = "A phone is hiding somewhere on this map. Each beacon tells how far away the phone is. Add distance circles to find it.",
        scaleNote = "Flat map, to scale",
        explanation = explanation,
        speech = "Circles: $count. Places that fit: $places. ${fix.explain()}",
        happy = fix is FixResult.OnePoint && !wrongClock,
        presets = PRESETS, selectedPreset = chosen,
        onPreset = { key -> tried(); chosen = key; count = presetCount[key] ?: 0 },
        limits = NavigationLab.limits,
        diagram = { m, detail -> NavigationDiagram(count, fix, clockFix?.first?.takeIf { detail }, wrongClock, m) },
        controls = {
            Text("Distance circles: $count of ${beacons.size}", style = MaterialTheme.typography.titleMedium, color = p.text)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                SecondaryButton("Remove a circle", Modifier.weight(1f), enabled = count > 0) { tried(); chosen = null; count-- }
                SecondaryButton("Add a circle", Modifier.weight(1f), enabled = count < beacons.size) { tried(); chosen = null; count++ }
            }
            SecondaryButton(
                if (wrongClock) "Fix the phone's clock" else "Make the phone's clock wrong",
                Modifier.fillMaxWidth().semantics { stateDescription = if (wrongClock) "Clock is wrong" else "Clock is right" },
                icon = ArkIcons.clock,
            ) { tried(); wrongClock = !wrongClock }
        },
        facts = { detail ->
            Fact("Places that fit", places)
            for ((b, m) in used.zip(measured)) Fact("Distance from beacon ${b.id}", LabFormat.km(m.rangeKm))
            if (fix is FixResult.OnePoint && fix.residualKm <= NavigationLab.MEET_TOLERANCE_KM) {
                Fact("Found at", "${fix.p.x.roundToInt()} km across, ${fix.p.y.roundToInt()} km up the map")
            }
            if (detail) {
                DetailNote(
                    "This is finding a place from distances, not from angles. A phone works out each distance from how long a radio " +
                        "signal took to arrive, multiplied by the speed of light.",
                )
                DetailNote(
                    "A phone's clock is cheap and a tiny bit wrong. One millionth of a second wrong makes every distance about 300 m wrong, " +
                        "all by the same amount. Press \"Make the phone's clock wrong\" to see the circles stop meeting.",
                )
                if (wrongClock) {
                    if (clockFix != null) {
                        Fact("Clock error worked out", String.format(java.util.Locale.ENGLISH, "%.1f km", clockFix.second))
                        Fact("Place found with the clock fixed", "${clockFix.first.x.roundToInt()} km across, ${clockFix.first.y.roundToInt()} km up")
                        DetailNote(
                            "On this flat map there are three unknowns: across, up, and the clock error. Three circles are enough to work " +
                                "out all three. The star shows the place found that way.",
                        )
                    } else {
                        DetailNote("To work out the clock error as well as the place, this flat map needs at least three circles.")
                    }
                }
                DetailNote(
                    "Real satellite navigation works in three dimensions, so there are four unknowns: three for the place and one for the " +
                        "clock. That is why a real receiver needs at least four satellites. This map shows the idea; it is not a real receiver.",
                )
            }
        },
    )
}

@Composable
private fun NavigationDiagram(count: Int, fix: FixResult, clockFixed: P2?, wrongClock: Boolean, modifier: Modifier) {
    val p = LocalSpace.current
    val (beacons, receiver) = NavigationLab.presets.getValue("default")
    val bias = if (wrongClock) CLOCK_ERROR_KM else 0.0
    val circleColours = listOf(p.accent, p.accent2, p.accent3, p.accent4)
    val dashes = listOf(null, floatArrayOf(18f, 8f), floatArrayOf(4f, 8f), floatArrayOf(18f, 6f, 4f, 6f))
    val description = buildString {
        append("A flat map with four beacons, A, B, C and D. ")
        append(if (count == 0) "No distance circles are drawn yet. " else "$count distance circle${if (count == 1) " is" else "s are"} drawn, around ${beacons.take(count).joinToString(", ") { it.id }}. ")
        append(fix.explain())
    }
    LabCanvas(description, modifier, aspect = 1.15f) { measurer ->
        var b = Bounds(0.0, 0.0, 0.0, 0.0)
        for (bc in beacons) b = b.includeCircle(bc.position.x, bc.position.y, kotlin.math.hypot(bc.position.x - receiver.x, bc.position.y - receiver.y) + CLOCK_ERROR_KM)
        val fit = UniformFit(b.minX, b.maxX, b.minY, b.maxY, size.width, size.height, 10.dp.toPx())
        // A faint grid: this is a flat map.
        var gx = (b.minX / 20).toInt() * 20.0
        while (gx <= b.maxX) { drawLine(p.text.copy(alpha = 0.08f), fit.map(gx, b.minY).offset(), fit.map(gx, b.maxY).offset(), 1f); gx += 20.0 }
        var gy = (b.minY / 20).toInt() * 20.0
        while (gy <= b.maxY) { drawLine(p.text.copy(alpha = 0.08f), fit.map(b.minX, gy).offset(), fit.map(b.maxX, gy).offset(), 1f); gy += 20.0 }

        val ranges = NavigationLab.ranges(beacons.take(count), receiver, bias)
        for ((i, m) in ranges.withIndex()) {
            val bc = beacons[i]
            val c = fit.map(bc.position).offset()
            val r = fit.px(m.rangeKm)
            drawCircle(circleColours[i].copy(alpha = 0.10f), r, c)
            drawCircle(circleColours[i], r, c, style = Stroke(3.dp.toPx(), pathEffect = dashes[i]?.let { PathEffect.dashPathEffect(it) }))
        }
        for ((i, bc) in beacons.withIndex()) {
            val c = fit.map(bc.position).offset()
            val on = i < count
            val s = 9.dp.toPx()
            val tower = Path().apply { moveTo(c.x, c.y - s * 1.6f); lineTo(c.x + s, c.y + s * 0.8f); lineTo(c.x - s, c.y + s * 0.8f); close() }
            drawPath(tower, if (on) circleColours[i] else p.textMuted.copy(alpha = 0.6f))
            drawLabel(measurer, "Beacon ${bc.id}", Offset(c.x, c.y + s * 2.4f), p, if (on) p.text else p.textMuted)
        }
        when (fix) {
            is FixResult.TwoPoints -> for (q in listOf(fix.a, fix.b)) {
                val c = fit.map(q).offset()
                drawCircle(Color.White, 9.dp.toPx(), c)
                drawLabel(measurer, "?", c, p, p.background, size = 15f, backing = false)
            }
            is FixResult.OnePoint -> {
                val c = fit.map(fix.p).offset()
                if (fix.residualKm <= NavigationLab.MEET_TOLERANCE_KM) {
                    drawStar(c, 14.dp.toPx(), p.good)
                    drawLabel(measurer, "Found the phone!", Offset(c.x, c.y - 26.dp.toPx()), p, p.good)
                } else {
                    drawCircle(Color.White, 9.dp.toPx(), c)
                    drawLabel(measurer, "?", c, p, p.background, size = 15f, backing = false)
                    drawLabel(measurer, "Best guess", Offset(c.x, c.y - 24.dp.toPx()), p)
                }
            }
            else -> Unit
        }
        // Only in "More detail", which explains it. Drawn smaller, beside the best guess (above it),
        // with its label straight underneath so it cannot be read as a beacon's label.
        clockFixed?.let { q ->
            val c = fit.map(q).offset()
            drawStar(c, 10.dp.toPx(), p.good)
            drawLabel(measurer, "Clock fixed ★", Offset(c.x, c.y + 24.dp.toPx()), p, p.good)
        }
        // A scale bar, so the map can be read.
        val x0 = 16.dp.toPx()
        val y0 = size.height - 18.dp.toPx()
        drawLine(p.text, Offset(x0, y0), Offset(x0 + fit.px(50.0), y0), 2.5.dp.toPx())
        drawLabel(measurer, "50 km", Offset(x0 + fit.px(50.0) / 2, y0 - 14.dp.toPx()), p)
    }
}
