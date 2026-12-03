package ark.spacetrace.app.feature.lab

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.ChoiceButton
import ark.spacetrace.app.ui.components.InfoCard
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.app.ui.theme.SpacePalette
import ark.spacetrace.learning.labs.CleanSpaceLab
import ark.spacetrace.learning.labs.CleanSpaceOutcome
import ark.spacetrace.learning.labs.DisposalChoice
import ark.spacetrace.learning.labs.OrbitRegion
import ark.spacetrace.learning.labs.Suitability
import kotlin.math.cos
import kotlin.math.sin

private fun regionName(r: OrbitRegion) = when (r) {
    OrbitRegion.LEO_LOW -> "Low orbit"
    OrbitRegion.LEO_HIGH -> "Higher low orbit"
    OrbitRegion.GEO -> "Geostationary orbit"
}

private fun choiceName(c: DisposalChoice) = when (c) {
    DisposalChoice.LEAVE_IT -> "Leave it where it is"
    DisposalChoice.LOWER_IT_FOR_DRAG -> "Lower it so thin air drags it down"
    DisposalChoice.CONTROLLED_REENTRY -> "Steer it down over an empty ocean"
    DisposalChoice.GRAVEYARD_ORBIT -> "Move it up to a graveyard orbit"
}

private fun suitabilityShort(s: Suitability) = when (s) {
    Suitability.GOOD_CHOICE -> "Fits well"
    Suitability.POSSIBLE -> "Can work"
    Suitability.NOT_SUITABLE -> "Does not fit"
    Suitability.NOT_POSSIBLE_HERE -> "Cannot work here"
}

private val Suitability.works get() = this == Suitability.GOOD_CHOICE || this == Suitability.POSSIBLE

@Composable
internal fun CleanSpaceLabScreen(preset: String?, settings: Settings, onBack: () -> Unit, onLesson: (String) -> Unit) {
    val p = LocalSpace.current
    val tried = rememberLabTried("clean-space")
    var region by rememberSaveable { mutableStateOf(CleanSpaceLab.presets[preset] ?: CleanSpaceLab.presets.getValue("default")) }
    var choice by rememberSaveable { mutableStateOf<DisposalChoice?>(null) }
    val outcome = choice?.let { CleanSpaceLab.outcome(region, it) }

    val explanation = outcome?.let { "${it.suitable.english} ${it.summary}" }
        ?: "A satellite has finished its work. Choose its orbit and an ending plan, and the lab tells you what would happen."
    LabPage(
        labId = "clean-space", settings = settings, onBack = onBack, onLesson = onLesson,
        intro = "When a satellite's work is done, what should happen to it? Compare the ideas for three example orbits. There are no scores here.",
        scaleNote = "Not to scale",
        explanation = explanation,
        speech = outcome?.describe() ?: explanation,
        happy = outcome?.suitable?.works ?: true,
        presets = emptyList(), selectedPreset = null, onPreset = {},
        limits = CleanSpaceLab.limits,
        diagram = { m, _ -> CleanSpaceDiagram(region, outcome, m) },
        controls = {
            Text("Which orbit?", style = MaterialTheme.typography.titleMedium, color = p.text, modifier = Modifier.semantics { heading() })
            for (r in OrbitRegion.entries) {
                ChoiceButton("${regionName(r)} (about ${LabFormat.km(CleanSpaceLab.exampleAltitudeKm(r))} up)", r == region, Modifier.fillMaxWidth()) { tried(); region = r }
            }
            Text("What happens at the end?", style = MaterialTheme.typography.titleMedium, color = p.text, modifier = Modifier.semantics { heading() })
            for (c in DisposalChoice.entries) {
                ChoiceButton(choiceName(c), c == choice, Modifier.fillMaxWidth()) { tried(); choice = c }
            }
        },
        facts = { detail ->
            Fact("Orbit", "${regionName(region)}, about ${LabFormat.km(CleanSpaceLab.exampleAltitudeKm(region))} up")
            Fact("Left alone, it stays up", CleanSpaceLab.naturalDecayBand(region))
            if (outcome != null) OutcomeCard(outcome, p)
            if (detail) {
                Text("How long old things stay up by themselves", style = MaterialTheme.typography.titleSmall, color = p.text)
                for (band in CleanSpaceLab.decayBands) Fact(band.altitude.replaceFirstChar { it.uppercase() }, band.staysUp)
                DetailNote("These are NASA's rough words, not exact times. Thin air reaches higher than you might think and slowly drags low satellites down.")
            }
            val ids = outcome?.sourceIds ?: CleanSpaceLab.decayBands.map { it.sourceId }.distinct()
            val sources = ids.mapNotNull { id -> CleanSpaceLab.sources.firstOrNull { it.id == id } }.distinctBy { it.title }
            if (sources.isNotEmpty()) {
                InfoCard("Where these facts come from", sources.joinToString("\n") { "• ${it.title} (${it.publisher})" + if (detail) ": ${it.supports}" else "" }, icon = ArkIcons.book) {
                    Text("A grown-up can find these pages; there are no links in the labs.", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                }
            }
        },
    )
}

@Composable
private fun OutcomeCard(o: CleanSpaceOutcome, p: SpacePalette) {
    val colour = when (o.suitable) {
        Suitability.GOOD_CHOICE -> p.good
        Suitability.POSSIBLE -> p.accent
        else -> p.accent3
    }
    Tag(suitabilityShort(o.suitable), color = colour, icon = if (o.suitable.works) ArkIcons.check else ArkIcons.info)
    InfoCard(choiceName(o.choice), o.summary, accent = colour, icon = ArkIcons.satellite) {
        Fact("How long it might stay up", o.howLongItStays)
        Fact("Where it ends up", o.whereItEndsUp)
        if (o.notes.isNotEmpty()) Text(o.notes.joinToString("\n") { "• $it" }, style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
    }
}

@Composable
private fun CleanSpaceDiagram(region: OrbitRegion, outcome: CleanSpaceOutcome?, modifier: Modifier) {
    val p = LocalSpace.current
    val description = buildString {
        append("Earth with three example orbits, not to scale. The satellite is in the ${regionName(region).lowercase()}. ")
        if (outcome == null) append("No ending plan is chosen yet.")
        else append("Plan: ${choiceName(outcome.choice).lowercase()}. ${suitabilityShort(outcome.suitable)}. ${outcome.whereItEndsUp}")
    }
    LabCanvas(description, modifier) { measurer ->
        // Centred and sized so the outermost ring (graveyard, 2.3 Earth radii) fits inside the frame.
        val c = Offset(size.width * 0.5f, size.height * 0.5f)
        val earthR = size.height * 0.2f
        val ringR = mapOf(OrbitRegion.LEO_LOW to earthR * 1.25f, OrbitRegion.LEO_HIGH to earthR * 1.55f, OrbitRegion.GEO to earthR * 2.05f)
        val graveR = earthR * 2.3f
        // The air (exaggerated) and Earth.
        drawCircle(LabInk.air, earthR * 1.1f, c)
        drawLabEarth(c, earthR, p.isNight, air = false)
        for ((r, rr) in ringR) {
            val on = r == region
            drawCircle(if (on) p.text.copy(alpha = 0.75f) else p.text.copy(alpha = 0.2f), rr, c, style = Stroke((if (on) 2 else 1).dp.toPx()))
        }
        val myR = ringR.getValue(region)
        val start = Offset(c.x + myR * cos(-0.7f), c.y + myR * sin(-0.7f))
        val works = outcome?.suitable?.works ?: true
        val ink = if (works) p.good else p.accent3
        val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = if (works) null else PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
        var end: Offset? = null
        when (outcome?.choice) {
            null -> Unit
            DisposalChoice.LEAVE_IT -> if (region == OrbitRegion.LEO_LOW) {
                end = drawSpiral(c, myR, earthR * 1.08f, -0.7f, 3.2f, ink, stroke)
            } else {
                drawCircle(ink, myR, c, style = stroke)
                drawLabel(measurer, "Stays up a very long time", Offset(c.x, c.y - myR - 16.dp.toPx()), p, ink)
            }
            DisposalChoice.LOWER_IT_FOR_DRAG -> end = drawSpiral(c, myR, earthR * 1.08f, -0.7f, if (region == OrbitRegion.GEO) 0.9f else 1.6f, ink, stroke)
            DisposalChoice.CONTROLLED_REENTRY -> {
                val ocean = Offset(c.x + earthR * cos(0.9f), c.y + earthR * sin(0.9f))
                val path = Path().apply {
                    moveTo(start.x, start.y)
                    quadraticTo(c.x + myR * 1.15f, c.y + myR * 0.1f, ocean.x, ocean.y)
                }
                drawPath(path, ink, style = stroke)
                drawOval(LabInk.oceanLight, Offset(ocean.x - 14.dp.toPx(), ocean.y - 6.dp.toPx()), Size(28.dp.toPx(), 12.dp.toPx()))
                drawLabel(measurer, "Empty ocean area", Offset(ocean.x + 30.dp.toPx(), ocean.y + 18.dp.toPx()), p)
                end = ocean
            }
            DisposalChoice.GRAVEYARD_ORBIT -> {
                drawCircle(p.accent4.copy(alpha = 0.8f), graveR, c, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f))))
                val top = Offset(c.x + graveR * cos(-0.7f), c.y + graveR * sin(-0.7f))
                drawLine(ink, start, top, 3.dp.toPx(), StrokeCap.Round, if (works) null else PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
                drawLabel(measurer, "Graveyard orbit", Offset(c.x - graveR * 0.55f, c.y - graveR * 0.92f), p, p.accent4)
                end = top
            }
        }
        if (outcome != null && !works) end?.let { drawCross(it, 7.dp.toPx(), p.accent3, 2.5.dp.toPx()) }
        drawLabSatellite(if (outcome?.choice == DisposalChoice.GRAVEYARD_ORBIT && works && end != null) end else start, 9.dp.toPx(), p.accent)
        drawLabel(measurer, regionName(region), Offset(start.x + 50.dp.toPx(), start.y - 20.dp.toPx()), p)
    }
}

/** A path winding down from radius [from] to [to] over [turns] turns, starting at angle [a0]. Returns its end. */
private fun DrawScope.drawSpiral(c: Offset, from: Float, to: Float, a0: Float, turns: Float, ink: androidx.compose.ui.graphics.Color, stroke: Stroke): Offset {
    val path = Path()
    val n = (turns * 90).toInt().coerceAtLeast(10)
    var last = Offset.Zero
    for (i in 0..n) {
        val f = i / n.toFloat()
        val a = a0 + f * turns * 2f * Math.PI.toFloat()
        val r = from + (to - from) * f
        last = Offset(c.x + r * cos(a), c.y + r * sin(a))
        if (i == 0) path.moveTo(last.x, last.y) else path.lineTo(last.x, last.y)
    }
    drawPath(path, ink, style = stroke)
    return last
}
