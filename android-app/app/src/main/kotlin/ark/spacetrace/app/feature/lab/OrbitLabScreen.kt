package ark.spacetrace.app.feature.lab

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.ui.LocalReducedMotion
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.learning.labs.LabConstants
import ark.spacetrace.learning.labs.OrbitLab
import ark.spacetrace.learning.labs.OrbitLabInput
import ark.spacetrace.learning.labs.OrbitLabResult
import ark.spacetrace.learning.labs.OrbitOutcome
import ark.spacetrace.learning.labs.P2
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val R = LabConstants.EARTH_RADIUS_KM

/** Starting heights a child can step through (km). 400 km is the presets' height. */
private val HEIGHTS = listOf(0.0, 100.0, 200.0, 400.0, 700.0, 1_000.0, 2_000.0, 5_000.0, 10_000.0, 20_000.0, 35_786.0)
private const val SPEED_STEP = 0.5
private val PRESETS = listOf(
    LabPreset("default", "Start here"),
    LabPreset("too-slow", "Too slow"),
    LabPreset("just-right", "Just right"),
    LabPreset("escape", "Very fast"),
)

private enum class RunState { READY, RUNNING, PAUSED, DONE }

@Composable
internal fun OrbitLabScreen(preset: String?, settings: Settings, onBack: () -> Unit, onLesson: (String) -> Unit) {
    val p = LocalSpace.current
    val reduced = LocalReducedMotion.current
    val tried = rememberLabTried("orbit")
    val start = OrbitLab.presets[preset] ?: OrbitLab.presets.getValue("default")
    var chosen by rememberSaveable { mutableStateOf<String?>(if (OrbitLab.presets.containsKey(preset)) preset else "default") }
    var heightIndex by rememberSaveable { mutableIntStateOf(HEIGHTS.indexOfFirst { it == start.startAltitudeKm }.coerceAtLeast(0)) }
    var speed by rememberSaveable { mutableDoubleStateOf(start.sidewaysSpeedKmS) }
    var run by rememberSaveable { mutableStateOf(RunState.READY) }
    var elapsedMs by rememberSaveable { mutableLongStateOf(0L) }

    val height = HEIGHTS[heightIndex]
    val result = remember(height, speed) { OrbitLab.simulate(OrbitLabInput(height, speed), 400) }
    val runMs = orbitRunMillis(result.outcome)
    val totalMs = if (result.outcome == OrbitOutcome.ORBIT) runMs * ORBIT_LAPS_SHOWN else runMs

    fun changed() {
        tried()
        run = RunState.READY
        elapsedMs = 0L
    }
    fun setHeight(i: Int) { heightIndex = i.coerceIn(0, HEIGHTS.lastIndex); chosen = null; changed() }
    fun setSpeed(v: Double) { speed = ((v * 10).roundToInt() / 10.0).coerceIn(OrbitLab.speedRangeKmS.start, OrbitLab.speedRangeKmS.endInclusive); chosen = null; changed() }

    // The dot's journey, sped up. Nothing moves until the child presses Launch; with reduced motion
    // the whole result appears at once.
    LaunchedEffect(run, result) {
        if (run != RunState.RUNNING) return@LaunchedEffect
        if (reduced) { elapsedMs = totalMs; run = RunState.DONE; return@LaunchedEffect }
        var last = withFrameNanos { it }
        while (elapsedMs < totalMs) {
            val now = withFrameNanos { it }
            elapsedMs = (elapsedMs + (now - last) / 1_000_000L).coerceAtMost(totalMs)
            last = now
        }
        run = RunState.DONE
    }

    val launched = run != RunState.READY
    val minute = when {
        !launched -> 0.0
        result.outcome == OrbitOutcome.ORBIT -> {
            val lap = elapsedMs % runMs
            if (run == RunState.DONE) 0.0 else lap.toDouble() / runMs * result.pathMinutes.last()
        }
        else -> elapsedMs.toDouble() / runMs * result.pathMinutes.last()
    }
    val fullLapShown = result.outcome == OrbitOutcome.ORBIT && (elapsedMs >= runMs || run == RunState.DONE)

    val outcomeWords = when (result.outcome) {
        OrbitOutcome.HITS_EARTH -> "It falls back to Earth"
        OrbitOutcome.ORBIT -> "It stays in orbit"
        OrbitOutcome.ESCAPE -> "It escapes from Earth"
    }
    val explanation = if (launched) result.explain() else "Choose a starting height and a sideways speed. Then press Launch to see what happens."
    val speech = if (launched) "$outcomeWords. ${result.explain()}" else explanation

    LabPage(
        labId = "orbit", settings = settings, onBack = onBack, onLesson = onLesson,
        intro = "Start high above the ground, moving sideways. Will it fall, go round, or fly away?",
        scaleNote = "Earth and path to scale; the dot is drawn bigger",
        explanation = explanation, speech = speech,
        happy = launched && result.outcome != OrbitOutcome.HITS_EARTH,
        presets = PRESETS, selectedPreset = chosen,
        onPreset = { key ->
            OrbitLab.presets[key]?.let { s ->
                chosen = key
                heightIndex = HEIGHTS.indexOfFirst { it == s.startAltitudeKm }.coerceAtLeast(0)
                speed = s.sidewaysSpeedKmS
                changed()
            }
        },
        limits = OrbitLab.limits,
        diagram = { m, _ -> OrbitDiagram(result, height, speed, launched, minute, fullLapShown, run == RunState.DONE, m) },
        controls = {
            StepperRow(
                label = "Height at the start", value = LabFormat.km(height),
                less = "Lower", more = "Higher",
                canLess = heightIndex > 0, canMore = heightIndex < HEIGHTS.lastIndex,
                onLess = { setHeight(heightIndex - 1) }, onMore = { setHeight(heightIndex + 1) },
            ) {
                Slider(
                    value = heightIndex.toFloat(), onValueChange = { setHeight(it.roundToInt()) },
                    valueRange = 0f..HEIGHTS.lastIndex.toFloat(), steps = HEIGHTS.size - 2,
                    modifier = Modifier.fillMaxWidth().semantics { stateDescription = LabFormat.km(height) },
                )
            }
            StepperRow(
                label = "Sideways speed", value = LabFormat.kmPerS(speed),
                less = "Slower", more = "Faster",
                canLess = speed > OrbitLab.speedRangeKmS.start, canMore = speed < OrbitLab.speedRangeKmS.endInclusive,
                onLess = { setSpeed(speed - SPEED_STEP) }, onMore = { setSpeed(speed + SPEED_STEP) },
            ) {
                Slider(
                    value = speed.toFloat(), onValueChange = { setSpeed(it.toDouble()) },
                    valueRange = OrbitLab.speedRangeKmS.start.toFloat()..OrbitLab.speedRangeKmS.endInclusive.toFloat(),
                    modifier = Modifier.fillMaxWidth().semantics { stateDescription = LabFormat.kmPerS(speed) + " sideways" },
                )
            }
            when (run) {
                RunState.READY -> PrimaryButton("Launch", Modifier.fillMaxWidth(), icon = ArkIcons.rocket) { tried(); elapsedMs = 0L; run = RunState.RUNNING }
                RunState.RUNNING -> SecondaryButton("Pause", Modifier.fillMaxWidth()) { run = RunState.PAUSED }
                RunState.PAUSED -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PrimaryButton("Keep going", Modifier.weight(1f)) { run = RunState.RUNNING }
                    SecondaryButton("Start again", Modifier.weight(1f)) { elapsedMs = 0L; run = RunState.RUNNING }
                }
                RunState.DONE -> PrimaryButton("Launch again", Modifier.fillMaxWidth(), icon = ArkIcons.rocket) { elapsedMs = 0L; run = RunState.RUNNING }
            }
        },
        facts = { detail -> OrbitFacts(result, height, speed, launched, outcomeWords, detail) },
    )
}

@Composable
private fun ColumnScope.OrbitFacts(result: OrbitLabResult, height: Double, speed: Double, launched: Boolean, outcomeWords: String, detail: Boolean) {
    Fact("What happens", if (launched) outcomeWords else "Press Launch to find out")
    Fact("Height at the start", LabFormat.km(height))
    Fact("Sideways speed", LabFormat.kmPerS(speed))
    if (launched) when (result.outcome) {
        OrbitOutcome.ORBIT -> Fact("One trip around Earth", LabFormat.duration(result.periodMinutes ?: 0.0))
        OrbitOutcome.HITS_EARTH -> Fact("Time until it lands", LabFormat.duration(result.minutesUntilImpact ?: 0.0))
        OrbitOutcome.ESCAPE -> Fact("Does it come back?", "No, it keeps going")
    }
    if (detail) {
        Fact("Sideways speed for a circle here", LabFormat.kmPerS(result.circularSpeedKmS, 2))
        Fact("Speed to escape from here", LabFormat.kmPerS(result.escapeSpeedKmS, 2))
        if (launched) {
            result.perigeeAltitudeKm?.let { Fact("Lowest point above the ground", LabFormat.km(it)) }
            result.apogeeAltitudeKm?.let { Fact("Highest point above the ground", LabFormat.km(it)) }
            Fact("How oval the path is (eccentricity)", String.format(java.util.Locale.ENGLISH, "%.3f", result.eccentricity))
        }
        DetailNote(
            "Gravity pulls towards Earth's centre the whole time; the arrow shows it. Sideways speed makes the falling path miss Earth. " +
                "Slower than the circle speed, the path dips lower; faster, it swings higher; at escape speed it never comes back.",
        )
    }
}

@Composable
private fun OrbitDiagram(
    result: OrbitLabResult, height: Double, speed: Double, launched: Boolean, minute: Double,
    fullLapShown: Boolean, done: Boolean, modifier: Modifier,
) {
    val p = LocalSpace.current
    val reduced = LocalReducedMotion.current
    val startPt = P2(0.0, R + height)
    // Before launch the view shows Earth and the start; after it, the whole path (zooming out
    // smoothly, or at once with reduced motion), so a long oval or an escape can be followed.
    var b = Bounds(-R, R, -R, R).include(startPt.x, startPt.y)
    if (launched) Bounds.of(result.path)?.let { pb -> b = b.include(pb.minX, pb.minY).include(pb.maxX, pb.maxY) }
    val spec = if (reduced) snap<Float>() else tween(900)
    val minX by animateFloatAsState(b.minX.toFloat(), spec, label = "minX")
    val maxX by animateFloatAsState(b.maxX.toFloat(), spec, label = "maxX")
    val minY by animateFloatAsState(b.minY.toFloat(), spec, label = "minY")
    val maxY by animateFloatAsState(b.maxY.toFloat(), spec, label = "maxY")

    val dot = when {
        !launched -> startPt
        result.outcome == OrbitOutcome.ORBIT && done -> startPt
        else -> pointAtMinute(result.path, result.pathMinutes, minute)
    }
    val description = buildString {
        append("Earth, with the object starting ${LabFormat.km(height)} above the ground and moving sideways at ${LabFormat.kmPerS(speed)}. ")
        append("An arrow shows gravity pulling towards Earth's centre. ")
        append(if (launched) result.explain() else "It has not been launched yet.")
    }
    LabCanvas(description, modifier) { measurer ->
        val pad = 22.dp.toPx()
        val fit = UniformFit(minX.toDouble(), maxX.toDouble(), minY.toDouble(), maxY.toDouble(), size.width, size.height, pad)
        val centre = fit.map(0.0, 0.0).offset()
        drawLabEarth(centre, fit.px(R), p.isNight)

        // The path travelled so far (all of it once a full lap is done).
        if (launched) {
            val upTo = if (fullLapShown || result.outcome != OrbitOutcome.ORBIT && minute >= result.pathMinutes.last()) result.path.lastIndex
            else lastIndexAtOrBefore(result.pathMinutes, minute)
            val path = Path()
            for (i in 0..upTo) {
                val q = fit.map(result.path[i])
                if (i == 0) path.moveTo(q.x, q.y) else path.lineTo(q.x, q.y)
            }
            if (!fullLapShown) fit.map(dot).let { path.lineTo(it.x, it.y) }
            drawPath(path, p.accent, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        val d = fit.map(dot).offset()
        val toCentre = Offset(centre.x - d.x, centre.y - d.y)
        val len = hypot(toCentre.x, toCentre.y)
        val landed = launched && result.outcome == OrbitOutcome.HITS_EARTH && minute >= result.pathMinutes.last()
        if (len > 1f && !landed) {
            val arrowLen = 38.dp.toPx().coerceAtMost(len * 0.8f)
            val tip = Offset(d.x + toCentre.x / len * arrowLen, d.y + toCentre.y / len * arrowLen)
            drawArrow(d, tip, p.accent3, 3.5.dp.toPx())
            drawLabel(measurer, "Gravity", Offset((d.x + tip.x) / 2 + 34.dp.toPx() * (if (toCentre.x > 0) -1 else 1), (d.y + tip.y) / 2), p, p.accent3)
        }
        if (!launched && speed > 0.0) {
            val s0 = fit.map(startPt).offset()
            val arrow = (speed / OrbitLab.speedRangeKmS.endInclusive * 70.dp.toPx()).toFloat().coerceAtLeast(10.dp.toPx())
            drawArrow(s0, Offset(s0.x + arrow, s0.y), p.accent2, 3.5.dp.toPx())
            drawLabel(measurer, "Speed", Offset(s0.x + arrow / 2, s0.y - 16.dp.toPx()), p, p.accent2)
        }
        if (landed) drawCross(d, 6.dp.toPx(), p.accent3, 2.5.dp.toPx())
        drawLabSatellite(d, 9.dp.toPx(), p.accent)
        if (abs(height) < 1e-9 && !launched) drawLabel(measurer, "On the ground", Offset(d.x, d.y - 22.dp.toPx()), p)
    }
}

/** A labelled value with two big buttons ("Lower" / "Higher") and an optional slider in between. */
@Composable
internal fun StepperRow(
    label: String, value: String, less: String, more: String,
    canLess: Boolean, canMore: Boolean, onLess: () -> Unit, onMore: () -> Unit,
    slider: @Composable () -> Unit = {},
) {
    val p = LocalSpace.current
    Text("$label: $value", style = MaterialTheme.typography.titleMedium, color = p.text)
    slider()
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        SecondaryButton(less, Modifier.weight(1f), enabled = canLess, icon = ArkIcons.chevronLeft, onClick = onLess)
        SecondaryButton(more, Modifier.weight(1f), enabled = canMore, icon = ArkIcons.chevronRight, onClick = onMore)
    }
}
