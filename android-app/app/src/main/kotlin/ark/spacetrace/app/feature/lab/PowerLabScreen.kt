package ark.spacetrace.app.feature.lab

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.ProgressBar
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.learning.labs.BatteryState
import ark.spacetrace.learning.labs.LabConstants
import ark.spacetrace.learning.labs.PowerLab
import ark.spacetrace.learning.labs.PowerLabConfig
import ark.spacetrace.learning.labs.PowerSample
import kotlin.math.max
import kotlin.math.roundToInt

private const val R = LabConstants.EARTH_RADIUS_KM
private const val ORBITS = 6.0
/** One orbit takes about this long on screen while playing. */
private const val MS_PER_ORBIT = 8_000.0
private val PRESETS = listOf(
    LabPreset("default", "Start here"),
    LabPreset("long-eclipse", "Long shadow, very high orbit"),
    LabPreset("small-battery", "Small battery"),
)

@Composable
internal fun PowerLabScreen(preset: String?, settings: Settings, onBack: () -> Unit, onLesson: (String) -> Unit) {
    val tried = rememberLabTried("power")
    var chosen by rememberSaveable { mutableStateOf(if (PowerLab.presets.containsKey(preset)) preset!! else "default") }
    var index by rememberSaveable { mutableIntStateOf(0) }
    var playing by rememberSaveable { mutableStateOf(false) }
    var endReached by rememberSaveable { mutableStateOf(false) }

    val config = PowerLab.presets.getValue(chosen)
    val period = PowerLab.orbitPeriodMinutes(config.altitudeKm)
    val step = powerStepMinutes(period)
    val samples = remember(config) { PowerLab.simulate(config, ORBITS, step) }
    val summary = remember(config) { PowerLab.summary(config, ORBITS, step) }
    val i = index.coerceIn(0, samples.lastIndex)
    val s = samples[i]

    // Plays only after the child presses Play: one orbit every few seconds, stopping at the end.
    LaunchedEffect(playing, config) {
        if (!playing) return@LaunchedEffect
        val samplesPerMs = (period / step) / MS_PER_ORBIT
        var carry = 0.0
        var last = withFrameNanos { it }
        while (index < samples.lastIndex) {
            val now = withFrameNanos { it }
            carry += (now - last) / 1e6 * samplesPerMs
            last = now
            val whole = carry.toInt()
            if (whole > 0) {
                carry -= whole
                index = (index + whole).coerceAtMost(samples.lastIndex)
            }
        }
        playing = false
        endReached = true
    }

    fun moveTo(sunlit: Boolean) {
        tried()
        playing = false
        val next = PowerLab.indexOfNext(samples, i, sunlit)
        if (next == null) endReached = true else { index = next; endReached = false }
    }

    val where = if (s.sunlit) "In sunlight" else "In Earth's shadow"
    val explanation = if (endReached && i >= samples.lastIndex - 1) "That is the end of this run of ${ORBITS.roundToInt()} orbits. Press \"Start again\" to fly it once more." else s.explain()
    LabPage(
        labId = "power", settings = settings, onBack = onBack, onLesson = onLesson,
        intro = "Solar arrays make power only in sunlight. Move the satellite into Earth's shadow and see what the battery does.",
        scaleNote = "To scale; the satellite is drawn bigger",
        explanation = explanation,
        speech = "${s.describe()} ${s.explain()}",
        happy = s.loadMet && s.state != BatteryState.EMPTY,
        presets = PRESETS, selectedPreset = chosen,
        onPreset = { key -> tried(); chosen = key; index = 0; playing = false; endReached = false },
        limits = PowerLab.limits,
        diagram = { m, _ -> PowerDiagram(config, s, m) },
        controls = {
            PowerGauges(s, config)
            Text(
                "Time since the start: ${LabFormat.duration(s.minute)} (sped up on screen) · Orbit ${(s.minute / period).toInt().coerceAtMost(ORBITS.toInt() - 1) + 1} of ${ORBITS.roundToInt()}",
                style = MaterialTheme.typography.bodyMedium, color = LocalSpace.current.textMuted,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                SecondaryButton("Move into sunlight", Modifier.weight(1f)) { moveTo(true) }
                SecondaryButton("Move into shadow", Modifier.weight(1f)) { moveTo(false) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                if (playing) SecondaryButton("Pause", Modifier.weight(1f)) { playing = false }
                else PrimaryButton("Play", Modifier.weight(1f), enabled = i < samples.lastIndex) { tried(); endReached = false; playing = true }
                SecondaryButton("Forward 10 minutes", Modifier.weight(1f), enabled = i < samples.lastIndex) {
                    tried(); playing = false
                    index = (i + max(1, (10.0 / step).roundToInt())).coerceAtMost(samples.lastIndex)
                    endReached = index >= samples.lastIndex
                }
            }
            SecondaryButton("Start again", Modifier.fillMaxWidth(), enabled = i > 0) { tried(); playing = false; index = 0; endReached = false }
        },
        facts = { detail ->
            Fact("Where it is", where)
            Fact("Over the whole run", summary.explain())
            if (detail) {
                Fact("Height of the orbit", LabFormat.km(config.altitudeKm))
                Fact("One trip around Earth", LabFormat.duration(summary.periodMinutes))
                Fact("Time in shadow each orbit", "${LabFormat.duration(summary.eclipseMinutesPerOrbit)} (${LabFormat.percent(summary.eclipseFraction)} of the orbit)")
                Fact("Solar arrays in sunlight", LabFormat.watts(config.panelPowerW))
                Fact("Equipment uses", LabFormat.watts(config.loadW))
                Fact("Battery size", LabFormat.wattHours(config.batteryCapacityWh))
                Fact("Lowest battery level in the run", LabFormat.percent(summary.minBatteryFraction))
                if (!summary.loadAlwaysMet) Fact("Time without enough power", LabFormat.duration(summary.minutesLoadNotMet))
                Fact("Energy made minus used, per orbit", String.format(java.util.Locale.ENGLISH, "%+.1f Wh", summary.orbitEnergyBalanceWh))
                DetailNote(
                    "The shadow is drawn as a tube behind Earth, as wide as Earth. A higher orbit is slower, so even though the shadow " +
                        "covers a smaller share of it, each trip through the shadow can last longer.",
                )
            }
        },
    )
}

@Composable
private fun PowerGauges(s: PowerSample, config: PowerLabConfig) {
    val p = LocalSpace.current
    val state = when (s.state) {
        BatteryState.CHARGING -> "charging"
        BatteryState.DISCHARGING -> "running down"
        BatteryState.FULL -> "full"
        BatteryState.EMPTY -> "empty"
        BatteryState.HOLDING -> "staying the same"
    }
    val batteryText = "Battery ${LabFormat.percent(s.batteryFraction)} full, $state"
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clearAndSetSemantics { contentDescription = batteryText }) {
        Canvas(Modifier.size(width = 56.dp, height = 30.dp)) {
            val stroke = 2.5.dp.toPx()
            val body = Size(size.width - 6.dp.toPx(), size.height)
            drawRoundRect(p.text, Offset.Zero, body, CornerRadius(6.dp.toPx()), style = Stroke(stroke))
            drawRoundRect(p.text, Offset(body.width + 1.dp.toPx(), size.height * 0.3f), Size(4.dp.toPx(), size.height * 0.4f), CornerRadius(2.dp.toPx()))
            val inner = 4.dp.toPx()
            val fillW = ((body.width - 2 * inner) * s.batteryFraction.toFloat()).coerceAtLeast(0f)
            val colour = if (s.batteryFraction < 0.2) p.accent3 else p.good
            if (fillW > 0f) drawRoundRect(colour, Offset(inner, inner), Size(fillW, body.height - 2 * inner), CornerRadius(3.dp.toPx()))
        }
        Spacer(Modifier.width(12.dp))
        Text(batteryText, style = MaterialTheme.typography.titleMedium, color = p.text)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Solar arrays make ${LabFormat.watts(s.generationW)}", style = MaterialTheme.typography.bodyLarge, color = p.text)
        ProgressBar((s.generationW / config.panelPowerW.coerceAtLeast(1.0)).toFloat(), color = p.accent)
        Text("Equipment uses ${LabFormat.watts(s.loadW)}" + if (!s.loadMet) " — not enough power right now" else "", style = MaterialTheme.typography.bodyLarge, color = p.text)
        ProgressBar((s.loadW / config.panelPowerW.coerceAtLeast(1.0)).toFloat().coerceAtMost(1f), color = p.accent2)
    }
}

@Composable
private fun PowerDiagram(config: PowerLabConfig, s: PowerSample, modifier: Modifier) {
    val p = LocalSpace.current
    val r = R + config.altitudeKm
    val description = "The Sun shines from the left. Earth's shadow stretches to the right. " +
        "The satellite circles Earth ${LabFormat.km(config.altitudeKm)} up and is now " +
        (if (s.sunlit) "in sunlight." else "in Earth's shadow.") + " Battery ${LabFormat.percent(s.batteryFraction)} full."
    LabCanvas(description, modifier) { measurer ->
        val fit = UniformFit(-1.62 * r, 1.12 * r, -1.12 * r, 1.12 * r, size.width, size.height, 12.dp.toPx())
        val c = fit.map(0.0, 0.0).offset()
        val earthR = fit.px(R)
        val orbitR = fit.px(r)
        // Sunlight from the left: the Sun (far away in reality) and parallel rays.
        val sun = fit.map(-1.45 * r, 0.0).offset()
        drawLabSun(sun, fit.px(0.1 * r).coerceAtLeast(10.dp.toPx()))
        for (k in listOf(-0.8, -0.4, 0.4, 0.8)) {
            val y = fit.map(0.0, k * r).y
            drawArrow(Offset(sun.x + fit.px(0.25 * r), y), Offset(c.x - orbitR * 1.02f, y), LabInk.sun.copy(alpha = 0.7f), 2.dp.toPx())
        }
        drawLabel(measurer, "Sunlight", Offset(sun.x + fit.px(0.4 * r), fit.map(0.0, 0.98 * r).y), p, LabInk.sun)
        // Earth's shadow: a tube as wide as Earth, behind it. Dark, so it also gets dashed edges and
        // faint stripes: it must stand out from dark space without relying on colour.
        val top = c.y - earthR
        val bottom = c.y + earthR
        drawRect(LabInk.shadow, Offset(c.x, top), Size(size.width - c.x, earthR * 2))
        clipRect(c.x, top, size.width, bottom) {
            var k = c.x - earthR * 2
            val gap = 14.dp.toPx()
            while (k < size.width) {
                drawLine(p.textMuted.copy(alpha = 0.12f), Offset(k, bottom), Offset(k + earthR * 2, top), 1.5.dp.toPx())
                k += gap
            }
        }
        for (y in listOf(top, bottom)) drawDashed(Offset(c.x, y), Offset(size.width, y), p.textMuted.copy(alpha = 0.8f), 1.5.dp.toPx(), 10f, 8f)
        // The orbit, then Earth with its night half darker.
        drawCircle(p.text.copy(alpha = 0.35f), orbitR, c, style = Stroke(1.5.dp.toPx()))
        drawLabEarth(c, earthR, p.isNight, air = false)
        drawArc(Color.Black.copy(alpha = 0.45f), -90f, 180f, true, Offset(c.x - earthR, c.y - earthR), Size(earthR * 2, earthR * 2))
        val sat = fit.map(powerOrbitPoint(s.orbitAngleDeg, r)).offset()
        if (s.sunlit) drawCircle(LabInk.sun.copy(alpha = 0.25f), 16.dp.toPx(), sat)
        drawLabSatellite(sat, 10.dp.toPx(), if (s.sunlit) p.accent else p.textMuted)
        drawLabel(measurer, if (s.sunlit) "In sunlight" else "In shadow", Offset(sat.x, sat.y + (if (sat.y < c.y) -24 else 24).dp.toPx()), p)
        // Inside the band, low on the right, clear of the satellite's own label.
        drawLabel(measurer, "Earth's shadow", Offset(size.width - 62.dp.toPx(), c.y + earthR * 0.82f), p)
    }
}
