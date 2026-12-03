package ark.spacetrace.app.feature.learn

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.container
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.feature.journal.EntryKind
import ark.spacetrace.app.feature.journal.JournalEntry
import ark.spacetrace.app.feature.journal.LessonProgress
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.components.Callout
import ark.spacetrace.app.ui.components.StepDots
import ark.spacetrace.app.ui.components.WordChip
import ark.spacetrace.app.ui.components.ChoiceButton
import ark.spacetrace.app.ui.components.DetailSwitch
import ark.spacetrace.app.ui.components.InfoCard
import ark.spacetrace.app.ui.components.NarrationText
import ark.spacetrace.app.ui.components.Pip
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.ReadToMeButton
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.SectionTitle
import ark.spacetrace.app.ui.illustrations.Illustration
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.learning.ChoiceInteraction
import ark.spacetrace.learning.ContentBundle
import ark.spacetrace.learning.Interaction
import ark.spacetrace.learning.LabInteraction
import ark.spacetrace.learning.Lesson
import ark.spacetrace.learning.RevealInteraction
import ark.spacetrace.learning.Screen
import ark.spacetrace.learning.ScreenKind
import ark.spacetrace.learning.SequenceInteraction
import ark.spacetrace.learning.SliderInteraction
import ark.spacetrace.learning.SortInteraction
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class LessonActions(
    val back: () -> Unit,
    val openLab: (lab: String, preset: String?) -> Unit,
    val openObject: (Long) -> Unit,
    val openLesson: (String) -> Unit,
)

@Composable
fun LessonScreen(lessonId: String, settings: Settings, actions: LessonActions) {
    val c = LocalContext.current.container
    val bundle by produceState<ContentBundle?>(null) { value = c.content.load() }
    val b = bundle
    val lesson = b?.lesson(lessonId)
    if (b == null || lesson == null) {
        ArkScreen(title = "Lesson", onBack = actions.back) {
            if (b != null) InfoCard(null, "This lesson could not be found.")
        }
        return
    }
    LessonPlayer(b, lesson, settings, actions)
}

@Composable
private fun LessonPlayer(bundle: ContentBundle, lesson: Lesson, settings: Settings, actions: LessonActions) {
    val c = LocalContext.current.container
    val dao = c.journalDb.dao()
    val scope = rememberCoroutineScope()
    val narrator = c.narrator
    val voice by narrator.state.collectAsState()
    val progressList by dao.progress().collectAsState(initial = null)
    val saved = progressList?.firstOrNull { it.lessonId == lesson.id }
    var index by rememberSaveable(lesson.id) { mutableIntStateOf(-1) }
    var showDetail by rememberSaveable(lesson.id) { mutableStateOf(settings.showMoreDetail) }
    // Per-screen interaction state, keyed "<screenId>:<what>". Survives rotation.
    var ui by rememberSaveable(lesson.id) { mutableStateOf(mapOf<String, String>()) }
    var glossaryTerm by remember { mutableStateOf<String?>(null) }

    // Resume where the child left off, unless the lesson text changed since (then start again).
    LaunchedEffect(progressList) {
        if (index == -1 && progressList != null) {
            index = if (saved != null && saved.lessonVersion == lesson.version && !saved.completed) saved.screenIndex.coerceIn(0, lesson.screens.lastIndex) else 0
        }
    }
    if (index < 0) return
    val screen = lesson.screens[index]
    val last = index == lesson.screens.lastIndex

    fun save(newIndex: Int, completed: Boolean) = scope.launch {
        val now = System.currentTimeMillis()
        val wasCompleted = saved?.completed == true
        dao.saveProgress(LessonProgress(
            lessonId = lesson.id, lessonVersion = lesson.version, screenIndex = newIndex,
            completed = completed || wasCompleted,
            completedAtMillis = if (completed && !wasCompleted) now else saved?.completedAtMillis,
            updatedAtMillis = now,
        ))
        if (completed && !wasCompleted) dao.insert(JournalEntry(createdAtMillis = now, kind = EntryKind.LESSON_COMPLETED, lessonId = lesson.id))
    }
    fun go(to: Int) {
        narrator.stop()
        index = to
        save(to, completed = false)
    }
    DisposableEffect(lesson.id) { onDispose { narrator.stop() } }

    val illustrationState = currentIllustrationState(screen, ui)
    val mainText = if (showDetail && screen.detail != null) screen.detail!! else screen.simple
    val narration = if (showDetail && screen.detail != null) screen.detail!! else (screen.narration ?: screen.simple)
    val speakId = "${lesson.id}/${screen.id}/${if (showDetail) "d" else "s"}"
    val speaking = voice.speakingId == speakId

    ArkScreen(title = lesson.title, onBack = actions.back) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StepDots(lesson.screens.size, index, Modifier.weight(1f))
            Text(
                "Part ${index + 1} of ${lesson.screens.size}",
                style = MaterialTheme.typography.labelMedium, color = LocalSpace.current.textMuted,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        Text(screen.title, style = MaterialTheme.typography.headlineMedium, color = LocalSpace.current.text, modifier = Modifier.semantics { heading() })
        screen.illustration?.let { Illustration(it.id, illustrationState ?: it.state, it.description) }
        if (screen.detail != null) DetailSwitch(showDetail, { showDetail = it; narrator.stop() })
        if (speaking && narration == mainText) NarrationText(mainText, voice.range) else Text(mainText, style = MaterialTheme.typography.bodyLarge, color = LocalSpace.current.text)
        if (speaking && narration != mainText) NarrationText(narration, voice.range)
        ReadToMeButton(speaking, voice.available) { if (speaking) narrator.stop() else narrator.speak(speakId, narration) }

        if (screen.glossary.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (id in screen.glossary) bundle.glossaryById[id]?.let { t -> WordChip(t.term) { glossaryTerm = id } }
            }
        }

        screen.interaction?.let { InteractionView(screen, it, showDetail, ui, { ui = it }, actions) }
        screen.example?.let { ex ->
            InfoCard("A real example", ex.text, accent = LocalSpace.current.accent2, icon = ArkIcons.satellite) {
                ex.objectId?.let { id -> SecondaryButton("Open it in the catalogue") { actions.openObject(id) } }
            }
        }
        screen.check?.let { CheckView(screen.id, it, ui, { ui = it }) {
            scope.launch { dao.insert(JournalEntry(createdAtMillis = System.currentTimeMillis(), kind = EntryKind.EXPLAINED_TOGETHER, lessonId = lesson.id)) }
        } }
        if (screen.kind == ScreenKind.TRY_TOGETHER) InfoCard("Try together", lesson.tryTogether, accent = LocalSpace.current.accent, icon = ArkIcons.sparkle)
        screen.limits?.let { InfoCard("What this leaves out", it, icon = ArkIcons.info) }
        if (screen.kind == ScreenKind.RECAP) RecapExtras(bundle, lesson)

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            if (index > 0) SecondaryButton("Back a step", Modifier.weight(1f)) { go(index - 1) }
            if (!last) PrimaryButton("Next", Modifier.weight(1f)) { go(index + 1) }
            else PrimaryButton("Finish lesson", Modifier.weight(1f), icon = ArkIcons.check) {
                narrator.stop()
                save(0, completed = true)
                actions.back()
            }
        }
        if (last) {
            val next = bundle.lessons.sortedBy { it.order }.firstOrNull { it.order > lesson.order }
            next?.let { n -> SecondaryButton("Next lesson: ${n.title}", Modifier.fillMaxWidth()) { save(0, completed = true); actions.openLesson(n.id) } }
        }
    }

    glossaryTerm?.let { id ->
        val t = bundle.glossaryById[id]
        if (t != null) AlertDialog(
            onDismissRequest = { glossaryTerm = null },
            title = { Text(t.term) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t.simple, style = MaterialTheme.typography.bodyLarge)
                    if (showDetail) Text(t.detail, style = MaterialTheme.typography.bodyMedium)
                    t.mascotPhrase?.let { Text("Pip calls it \"$it\". The scientific word is \"${t.term}\".", style = MaterialTheme.typography.bodyMedium) }
                }
            },
            confirmButton = { TextButton(onClick = { glossaryTerm = null }) { Text("Close") } },
        )
    }
}

/** The picture follows the child's choice, slider band or step, when the content names a state for it. */
private fun currentIllustrationState(screen: Screen, ui: Map<String, String>): String? = when (val i = screen.interaction) {
    is ChoiceInteraction -> ui["${screen.id}:choice"]?.let { id -> i.choices.firstOrNull { it.id == id }?.illustrationState }
    is SliderInteraction -> {
        val v = ui["${screen.id}:slider"]?.toDoubleOrNull() ?: i.initial
        bandFor(i, v)?.illustrationState
    }
    is SequenceInteraction -> i.steps.getOrNull(ui["${screen.id}:step"]?.toIntOrNull() ?: 0)?.illustrationState
    else -> null
}

private fun bandFor(i: SliderInteraction, v: Double) =
    i.bands.firstOrNull { v >= it.from && v < it.to } ?: i.bands.lastOrNull { v >= it.from && v <= it.to }

@Composable
private fun InteractionView(
    screen: Screen,
    interaction: Interaction,
    showDetail: Boolean,
    ui: Map<String, String>,
    setUi: (Map<String, String>) -> Unit,
    actions: LessonActions,
) {
    val p = LocalSpace.current
    val key = screen.id
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(24.dp)) { ArkIcons.sparkle(this, p.accent) }
            Spacer(Modifier.width(8.dp))
            Text(interaction.instructions, style = MaterialTheme.typography.titleMedium, color = p.accent)
        }
        when (interaction) {
            is ChoiceInteraction -> {
                val chosen = ui["$key:choice"]
                for (ch in interaction.choices) ChoiceButton(ch.label, ch.id == chosen, Modifier.fillMaxWidth()) { setUi(ui + ("$key:choice" to ch.id)) }
                interaction.choices.firstOrNull { it.id == chosen }?.let {
                    Feedback(it.consequence)
                }
            }
            is RevealInteraction -> {
                for (part in interaction.parts) {
                    val open = ui["$key:reveal:${part.id}"] == "1"
                    SecondaryButton((if (open) "▾ " else "▸ ") + part.label, Modifier.fillMaxWidth().semantics { stateDescription = if (open) "Open" else "Closed" }) {
                        setUi(if (open) ui - "$key:reveal:${part.id}" else ui + ("$key:reveal:${part.id}" to "1"))
                    }
                    if (open) {
                        Text(part.text, style = MaterialTheme.typography.bodyLarge, color = p.text)
                        if (showDetail) part.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = p.textMuted) }
                    }
                }
            }
            is SliderInteraction -> {
                val v = ui["$key:slider"]?.toDoubleOrNull() ?: interaction.initial
                fun set(x: Double) {
                    val stepped = (interaction.min + ((x - interaction.min) / interaction.step).roundToInt() * interaction.step).coerceIn(interaction.min, interaction.max)
                    setUi(ui + ("$key:slider" to stepped.toString()))
                }
                val shown = "${formatNumber(v)} ${interaction.unit}"
                Text("${interaction.label}: $shown", style = MaterialTheme.typography.titleMedium, color = p.text)
                Slider(
                    value = v.toFloat(),
                    onValueChange = { set(it.toDouble()) },
                    valueRange = interaction.min.toFloat()..interaction.max.toFloat(),
                    modifier = Modifier.fillMaxWidth().semantics { stateDescription = shown },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SecondaryButton("Less", enabled = v > interaction.min) { set(v - interaction.step) }
                    SecondaryButton("More", enabled = v < interaction.max) { set(v + interaction.step) }
                }
                bandFor(interaction, v)?.let { Feedback(it.text) }
            }
            is SequenceInteraction -> {
                val step = (ui["$key:step"]?.toIntOrNull() ?: 0).coerceIn(0, interaction.steps.lastIndex)
                val s = interaction.steps[step]
                Text("Step ${step + 1} of ${interaction.steps.size}: ${s.label}", style = MaterialTheme.typography.titleMedium, color = p.text)
                Feedback(s.text)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SecondaryButton("Previous step", enabled = step > 0) { setUi(ui + ("$key:step" to (step - 1).toString())) }
                    SecondaryButton("Next step", enabled = step < interaction.steps.lastIndex) { setUi(ui + ("$key:step" to (step + 1).toString())) }
                }
            }
            is SortInteraction -> {
                for (item in interaction.items) {
                    val placed = ui["$key:sort:${item.id}"]
                    Text(item.label, style = MaterialTheme.typography.titleMedium, color = p.text)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (bucket in interaction.buckets) ChoiceButton(bucket.label, placed == bucket.id) { setUi(ui + ("$key:sort:${item.id}" to bucket.id)) }
                    }
                    if (placed != null) {
                        val right = placed == item.bucket
                        val bucketName = interaction.buckets.first { it.id == item.bucket }.label
                        Feedback(if (right) "Yes. ${item.explanation}" else "Good try. It goes in \"$bucketName\". ${item.explanation}", color = if (right) p.good else p.accent)
                    }
                }
                val done = interaction.items.count { ui["$key:sort:${it.id}"] == it.bucket }
                Text("$done of ${interaction.items.size} in the right place", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
            }
            is LabInteraction -> {
                PrimaryButton("Open the ${LabNames.title(interaction.lab)}", Modifier.fillMaxWidth()) { actions.openLab(interaction.lab, interaction.preset) }
            }
        }
    }
}

@Composable
private fun CheckView(screenId: String, check: ark.spacetrace.learning.Check, ui: Map<String, String>, setUi: (Map<String, String>) -> Unit, onExplained: () -> Unit) {
    val p = LocalSpace.current
    val key = "$screenId:check:${check.id}"
    val answer = ui[key]
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("Quick check")
        Text(check.question, style = MaterialTheme.typography.titleMedium, color = p.text)
        for (o in check.options) ChoiceButton(o.text, answer == o.id, Modifier.fillMaxWidth()) { setUi(ui + (key to o.id)) }
        check.options.firstOrNull { it.id == answer }?.let { o ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pip(Modifier.size(76.dp), if (o.correct) "cheer" else "think", description = if (o.correct) "Pip cheering" else "Pip thinking")
                // Some explanations already start with "Yes!" or "Not quite": do not say it twice.
                val lead = if (o.correct) "Yes!" else "Not quite."
                Feedback(
                    if (o.explanation.startsWith(lead)) o.explanation
                    else (if (o.correct) "Yes! " else "Not quite. Have another look. ") + o.explanation,
                    Modifier.weight(1f),
                    if (o.correct) p.good else p.accent,
                )
            }
        }
        check.explainTogether?.let { prompt ->
            val done = ui["$key:explained"] == "1"
            InfoCard("Explain it to a grown-up", prompt, accent = p.accent4, icon = ArkIcons.sparkle) {
                if (done) Text("Saved to your journal.", color = p.good, style = MaterialTheme.typography.bodyLarge)
                else SecondaryButton("We talked about it") { setUi(ui + ("$key:explained" to "1")); onExplained() }
            }
        }
    }
}

/** What happened after a choice, in a soft coloured callout; announced politely by screen readers. */
@Composable
private fun Feedback(text: String, modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color = LocalSpace.current.accent2) {
    Callout(text, modifier.semantics { liveRegion = LiveRegionMode.Polite }, color)
}

@Composable
private fun RecapExtras(bundle: ContentBundle, lesson: Lesson) {
    val p = LocalSpace.current
    InfoCard("Remember", lesson.recap.joinToString("\n") { "• $it" }, accent = p.accent, icon = ArkIcons.sparkle)
    InfoCard("What this lesson leaves out", lesson.limits, icon = ArkIcons.info)
    val sources = lesson.sources.mapNotNull { bundle.sourcesById[it] }
    if (sources.isNotEmpty()) {
        InfoCard("Where these facts come from", sources.joinToString("\n") { "• ${it.title} (${it.publisher})" }, icon = ArkIcons.book) {
            Text("A grown-up can find these pages; there are no links in lessons.", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
        }
    }
    Text("Reviewed: ${reviewLabel(lesson)}", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
}

internal fun reviewLabel(lesson: Lesson): String = when (lesson.review.status) {
    ark.spacetrace.learning.ReviewStatus.UNREVIEWED -> "checked against the sources by the author; not yet reviewed by an expert (${lesson.reviewDate})"
    ark.spacetrace.learning.ReviewStatus.OWNER_REVIEWED -> "reviewed by ${lesson.review.reviewer} (${lesson.reviewDate})"
    ark.spacetrace.learning.ReviewStatus.EXPERT_REVIEWED -> "reviewed by ${lesson.review.reviewer}, subject expert (${lesson.reviewDate})"
}

internal fun formatNumber(v: Double): String =
    if (v == kotlin.math.floor(v) && kotlin.math.abs(v) < 1e9) "%,d".format(v.toLong()) else "%,.1f".format(v)
