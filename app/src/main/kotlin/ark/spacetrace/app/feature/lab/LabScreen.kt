package ark.spacetrace.app.feature.lab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.container
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.feature.journal.EntryKind
import ark.spacetrace.app.feature.journal.JournalEntry
import ark.spacetrace.app.feature.learn.LabNames
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.components.Callout
import ark.spacetrace.app.ui.components.ChoiceButton
import ark.spacetrace.app.ui.components.DetailSwitch
import ark.spacetrace.app.ui.components.InfoCard
import ark.spacetrace.app.ui.components.Pip
import ark.spacetrace.app.ui.components.ReadToMeButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.SectionTitle
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.theme.LocalSpace
import kotlinx.coroutines.launch

/**
 * One of the six learning labs. Each is a small teaching model from `:learning`, never a real
 * satellite; the page says so, and lists what the model leaves out. Everything that can be done
 * with a finger can also be done with a labelled button, and every picture is also told in words.
 */
@Composable
fun LabScreen(labId: String, preset: String?, settings: Settings, onBack: () -> Unit, onLesson: (String) -> Unit) {
    when (labId) {
        "orbit" -> OrbitLabScreen(preset, settings, onBack, onLesson)
        "power" -> PowerLabScreen(preset, settings, onBack, onLesson)
        "signal" -> SignalLabScreen(preset, settings, onBack, onLesson)
        "navigation" -> NavigationLabScreen(preset, settings, onBack, onLesson)
        "distance" -> DistanceLabScreen(preset, settings, onBack, onLesson)
        "clean-space" -> CleanSpaceLabScreen(preset, settings, onBack, onLesson)
        else -> ArkScreen(title = "Lab", onBack = onBack) {
            Pip(Modifier.size(120.dp).align(Alignment.CenterHorizontally), "think", description = null)
            InfoCard("We could not find that lab", "Let's try another path: go back and choose a lab from the list.", icon = ArkIcons.flask) {
                SecondaryButton("Go back", Modifier.fillMaxWidth().padding(top = 6.dp), onClick = onBack)
            }
        }
    }
}

/** The lesson that uses each lab (content/lessons), for "Open the lesson". */
internal object LabLessons {
    val byLab = mapOf(
        "orbit" to ("getting-to-space" to "Getting to space"),
        "power" to ("power-and-shadow" to "Power and shadow"),
        "signal" to ("talking-across-space" to "Talking across space"),
        "navigation" to ("satellite-navigation" to "How satellite navigation helps a phone"),
        "distance" to ("how-far-away" to "How far away?"),
        "clean-space" to ("caring-for-space" to "Caring for space"),
    )
}

/** A ready-made starting point the child can pick: the lab's preset key and a child label. */
internal data class LabPreset(val key: String, val label: String)

/**
 * Logs one "Lab scientist" journal entry the first time the child DOES something in this visit
 * (not on opening, not again after that, also not after a rotation). Returns the function the
 * lab calls on every action.
 */
@Composable
internal fun rememberLabTried(labId: String): () -> Unit {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    // Read through the state object itself, so two quick taps before a recomposition log once.
    var logged by rememberSaveable(labId) { mutableStateOf(false) }
    return remember(labId) {
        {
            if (!logged) {
                logged = true
                scope.launch {
                    c.journalDb.dao().insert(JournalEntry(createdAtMillis = System.currentTimeMillis(), kind = EntryKind.LAB_TRIED, labId = labId))
                }
            }
        }
    }
}

/**
 * The page every lab shares:
 *  - a "simplified model" label and an honest scale label;
 *  - the picture, then Pip and the lab's own sentence (read out politely by screen readers when it
 *    changes), with "Read it to me";
 *  - the controls and the ready-made starting points;
 *  - "Simple explanation" / "More detail", what the model leaves out, and the lesson.
 * On a wide screen (landscape, tablet) the picture sits beside the controls.
 */
@Composable
internal fun LabPage(
    labId: String,
    settings: Settings,
    onBack: () -> Unit,
    onLesson: (String) -> Unit,
    intro: String,
    scaleNote: String,
    explanation: String,
    speech: String,
    happy: Boolean,
    presets: List<LabPreset>,
    selectedPreset: String?,
    onPreset: (String) -> Unit,
    limits: List<String>,
    diagram: @Composable (modifier: Modifier, detail: Boolean) -> Unit,
    controls: @Composable ColumnScope.() -> Unit,
    facts: @Composable ColumnScope.(detail: Boolean) -> Unit,
) {
    val p = LocalSpace.current
    val c = LocalContext.current.container
    val narrator = c.narrator
    val voice by narrator.state.collectAsState()
    var showDetail by rememberSaveable(labId) { mutableStateOf(settings.showMoreDetail) }
    val speakId = "lab/$labId/${speech.hashCode()}"
    val speaking = voice.speakingId == speakId

    // A changed result makes the old sentence wrong: stop reading it. Leaving the lab stops too.
    LaunchedEffect(speech) { if (voice.speakingId?.startsWith("lab/$labId/") == true) narrator.stop() }
    DisposableEffect(labId) { onDispose { narrator.stop() } }

    ArkScreen(title = LabNames.title(labId), onBack = onBack) {
        Text(intro, style = MaterialTheme.typography.bodyLarge, color = p.text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Tag("Simplified model, not a real satellite", color = p.accent4, icon = ArkIcons.flask)
            Tag(scaleNote, color = p.accent2, icon = ArkIcons.info)
        }

        val explain: @Composable ColumnScope.() -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pip(Modifier.size(64.dp), if (happy) "cheer" else "think", description = null)
                Spacer(Modifier.width(6.dp))
                Callout(explanation, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, if (happy) p.good else p.accent)
            }
            ReadToMeButton(speaking, voice.available) { if (speaking) narrator.stop() else narrator.speak(speakId, speech) }
        }
        val choose: @Composable ColumnScope.() -> Unit = {
            if (presets.size > 1) {
                Text("Try these", style = MaterialTheme.typography.titleMedium, color = p.accent, modifier = Modifier.semantics { heading() })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (pr in presets) ChoiceButton(pr.label, pr.key == selectedPreset) { onPreset(pr.key) }
                }
            }
        }

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 600.dp) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        diagram(Modifier.fillMaxWidth(), showDetail)
                        explain()
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        controls()
                        choose()
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    diagram(Modifier.fillMaxWidth(), showDetail)
                    explain()
                    controls()
                    choose()
                }
            }
        }

        SectionTitle("The numbers")
        DetailSwitch(showDetail, { showDetail = it })
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { facts(showDetail) }

        InfoCard("What this model leaves out", limits.joinToString("\n") { "• $it" }, icon = ArkIcons.info)
        LabLessons.byLab[labId]?.let { (lessonId, lessonTitle) ->
            SecondaryButton("Open the lesson: $lessonTitle", Modifier.fillMaxWidth(), icon = ArkIcons.book) { onLesson(lessonId) }
        }
    }
}

/** One labelled number in a lab: "Height at the start: 400 km". */
@Composable
internal fun Fact(label: String, value: String, color: Color = LocalSpace.current.text) {
    val p = LocalSpace.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text("$label: ", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
        Text(value, style = MaterialTheme.typography.titleMedium, color = color, modifier = Modifier.weight(1f))
    }
}

/** A short explanatory paragraph in the detail view. */
@Composable
internal fun DetailNote(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = LocalSpace.current.textMuted)
}
