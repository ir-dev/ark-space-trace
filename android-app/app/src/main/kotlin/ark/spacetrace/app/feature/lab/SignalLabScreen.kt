package ark.spacetrace.app.feature.lab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.learning.labs.LinkPath
import ark.spacetrace.learning.labs.P2
import ark.spacetrace.learning.labs.SignalLab
import ark.spacetrace.learning.labs.SignalLabResult
import kotlin.math.roundToInt

private val PRESETS = listOf(
    LabPreset("default", "Start here"),
    LabPreset("blocked", "Far side of Earth"),
    LabPreset("relay", "Far side, relay on"),
)

@Composable
internal fun SignalLabScreen(preset: String?, settings: Settings, onBack: () -> Unit, onLesson: (String) -> Unit) {
    val tried = rememberLabTried("signal")
    val first = SignalLab.presets[preset] ?: SignalLab.presets.getValue("default")
    var chosen by rememberSaveable { mutableStateOf<String?>(if (SignalLab.presets.containsKey(preset)) preset else "default") }
    var satAngle by rememberSaveable { mutableDoubleStateOf(first.satelliteAngleDeg) }
    var relayOn by rememberSaveable { mutableStateOf(first.relayEnabled) }
    val state = first.copy(satelliteAngleDeg = satAngle, relayEnabled = relayOn)
    val result = remember(state) { SignalLab.evaluate(state) }

    fun move(byDeg: Double) {
        tried(); chosen = null
        satAngle = ((satAngle + byDeg) % 360.0 + 360.0) % 360.0
    }
    val linkWords = when (result.path) {
        LinkPath.DIRECT -> "Clear, straight to the satellite"
        LinkPath.VIA_RELAY -> "Clear, through the relay"
        LinkPath.BLOCKED -> "Blocked"
    }
    LabPage(
        labId = "signal", settings = settings, onBack = onBack, onLesson = onLesson,
        intro = "A ground station sends radio messages to a satellite. Radio needs a straight, clear line. Can it get through?",
        scaleNote = "Not to scale: heights are squeezed to fit",
        explanation = result.explain(),
        speech = "Link: $linkWords. ${result.explain()}",
        happy = result.path != LinkPath.BLOCKED,
        presets = PRESETS, selectedPreset = chosen,
        onPreset = { key ->
            SignalLab.presets[key]?.let { s -> tried(); chosen = key; satAngle = s.satelliteAngleDeg; relayOn = s.relayEnabled }
        },
        limits = SignalLab.limits,
        diagram = { m, _ -> SignalDiagram(result, satAngle, relayOn, m) },
        controls = {
            Tag("Link: $linkWords", color = if (result.path == LinkPath.BLOCKED) LocalSpace.current.accent3 else LocalSpace.current.good,
                icon = if (result.path == LinkPath.BLOCKED) ArkIcons.info else ArkIcons.check)
            Text("Move the satellite around Earth", style = MaterialTheme.typography.titleMedium, color = LocalSpace.current.text)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                SecondaryButton("Move back", Modifier.weight(1f), icon = ArkIcons.chevronLeft) { move(-SignalPicture.STEP_DEG) }
                SecondaryButton("Move on", Modifier.weight(1f), icon = ArkIcons.chevronRight) { move(SignalPicture.STEP_DEG) }
            }
            val relayLabel = if (relayOn) "Switch the relay off" else "Switch the relay on"
            if (relayOn) SecondaryButton(relayLabel, Modifier.fillMaxWidth().semantics { stateDescription = "Relay is on" }) { tried(); chosen = null; relayOn = false }
            else PrimaryButton(relayLabel, Modifier.fillMaxWidth().semantics { stateDescription = "Relay is off" }) { tried(); chosen = null; relayOn = true }
        },
        facts = { detail ->
            Fact("Link", linkWords)
            Fact("Relay satellite", if (relayOn) "On" else "Off")
            Fact("Satellite height", LabFormat.km(state.satelliteAltitudeKm))
            Fact("Satellite's angle round from the station", LabFormat.degrees(satAngle))
            if (detail) {
                Fact("How high it is in the station's sky", "${LabFormat.degrees(result.satelliteElevationDeg)}" + if (result.satelliteElevationDeg < 0) " (below the horizon)" else "")
                Fact("Straight-line distance", LabFormat.km(result.directRangeKm) + if (result.satelliteElevationDeg < 0) ", through Earth" else "")
                result.relayElevationDeg?.let { Fact("Relay's height in the station's sky", LabFormat.degrees(it)) }
                Fact("Relay height", LabFormat.km(state.relayAltitudeKm))
                result.pathLengthKm?.let { Fact("Length of the radio path", LabFormat.km(it)) }
                result.signalDelayMs?.let { Fact("Time for the message to arrive", LabFormat.millis(it)) }
                DetailNote(
                    "Radio travels at the speed of light, about 300,000 km every second, so even the long trip through a relay takes " +
                        "only a fraction of a second. The picture squeezes the heights; the numbers use the real ones.",
                )
            }
        },
    )
}

@Composable
private fun SignalDiagram(result: SignalLabResult, satAngle: Double, relayOn: Boolean, modifier: Modifier) {
    val p = LocalSpace.current
    val description = buildString {
        append("Earth with a ground station on top. The satellite is ${satAngle.roundToInt()} degrees round from the station. ")
        append(if (relayOn) "A relay satellite is switched on, high up to the right. " else "The relay satellite is switched off. ")
        append(when (result.path) {
            LinkPath.DIRECT -> "A solid line shows a clear link from the station to the satellite."
            LinkPath.VIA_RELAY -> "Solid lines show the message going up to the relay and on to the satellite."
            LinkPath.BLOCKED -> "A dashed line with a cross shows that Earth blocks the link."
        })
    }
    LabCanvas(description, modifier, aspect = 1.3f) { measurer ->
        // Picture units are Earth radii; bounds hold Earth, the satellite's circle and the relay.
        val relayAt = SignalPicture.point(60.0, SignalPicture.RELAY_RADII)
        val fit = UniformFit(-1.3, relayAt.x + 0.45, -1.3, relayAt.y + 0.4, size.width, size.height, 10.dp.toPx())
        val c = fit.map(0.0, 0.0).offset()
        val st = SignalPicture.point(0.0, 1.0)
        val sat = SignalPicture.point(satAngle, SignalPicture.SATELLITE_RADII)
        val w = 3.dp.toPx()

        drawCircle(p.text.copy(alpha = 0.3f), fit.px(SignalPicture.SATELLITE_RADII), c, style = Stroke(1.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 10f))))
        drawLabEarth(c, fit.px(1.0), p.isNight)

        fun at(q: P2) = fit.map(q).offset()
        fun clear(a: P2, b: P2) = drawLine(p.good, at(a), at(b), w)
        fun blocked(a: P2, b: P2) {
            drawDashed(at(a), at(b), p.accent3, w)
            drawCross(at(closestToCentre(a, b)), 7.dp.toPx(), p.accent3, 2.5.dp.toPx())
        }
        fun idle(a: P2, b: P2) = drawDashed(at(a), at(b), p.textMuted.copy(alpha = 0.6f), 1.5.dp.toPx(), 4f, 10f)

        when (result.path) {
            LinkPath.DIRECT -> {
                clear(st, sat)
                if (relayOn) { idle(st, relayAt); idle(relayAt, sat) }
            }
            LinkPath.VIA_RELAY -> {
                blocked(st, sat)
                clear(st, relayAt); clear(relayAt, sat)
            }
            LinkPath.BLOCKED -> {
                blocked(st, sat)
                if (relayOn) {
                    if (SignalPicture.sees(st, relayAt)) clear(st, relayAt) else blocked(st, relayAt)
                    if (SignalPicture.clears(relayAt, sat)) clear(relayAt, sat) else blocked(relayAt, sat)
                }
            }
        }

        val stPx = at(st)
        drawStation(stPx, 7.dp.toPx(), 0f, -1f, p.text)
        // The station's label sits on Earth, below it: satellites are always outside Earth, so the
        // two labels never collide.
        drawLabel(measurer, "Ground station", Offset(stPx.x, stPx.y + 22.dp.toPx()), p)
        val satPx = at(sat)
        drawLabSatellite(satPx, 6.5.dp.toPx(), p.accent)
        drawLabel(measurer, "Satellite", labelBeside(satPx, c, 30.dp.toPx()), p)
        val relayPx = at(relayAt)
        drawLabSatellite(relayPx, 8.dp.toPx(), if (relayOn) p.accent2 else p.textMuted.copy(alpha = 0.6f))
        drawLabel(measurer, if (relayOn) "Relay (on)" else "Relay (off)", Offset(relayPx.x, relayPx.y + 24.dp.toPx()), p)
    }
}

/** A label position just outside [at], away from Earth's centre [c]. */
private fun labelBeside(at: Offset, c: Offset, gap: Float): Offset {
    val dx = at.x - c.x
    val dy = at.y - c.y
    val n = kotlin.math.hypot(dx, dy).takeIf { it > 0f } ?: 1f
    return Offset(at.x + dx / n * gap, at.y + dy / n * gap)
}
