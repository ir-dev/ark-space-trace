package ark.spacetrace.app.feature.learn

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.container
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.components.ArkTextField
import ark.spacetrace.app.ui.components.BigAction
import ark.spacetrace.app.ui.components.ChildTarget
import ark.spacetrace.app.ui.components.GoArrow
import ark.spacetrace.app.ui.components.InfoCard
import ark.spacetrace.app.ui.components.Pip
import ark.spacetrace.app.ui.components.PressableCard
import ark.spacetrace.app.ui.components.ProgressBar
import ark.spacetrace.app.ui.components.SectionTitle
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.catalog.CatalogSearch
import ark.spacetrace.learning.ContentBundle

@Composable
fun LearnScreen(onBack: () -> Unit, onLesson: (String) -> Unit, onLab: (String) -> Unit, onGlossary: () -> Unit) {
    val c = LocalContext.current.container
    val p = LocalSpace.current
    val bundle by produceState<ContentBundle?>(null) { value = c.content.load() }
    val progress by c.journalDb.dao().progress().collectAsState(initial = emptyList())
    val lessons = bundle?.lessons?.sortedBy { it.order }.orEmpty()
    val done = progress.filter { it.completed }.map { it.lessonId }.toSet()
    val colours = listOf(p.accent2, p.accent4, p.accent3, p.accent)
    ArkScreen(title = "How do satellites work?", onBack = onBack) {
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            color = p.surface.copy(alpha = 0.9f),
            border = BorderStroke(1.dp, p.outline),
        ) {
            Row(Modifier.padding(start = 6.dp, end = 18.dp, top = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                val allDone = lessons.isNotEmpty() && done.size >= lessons.size
                Pip(Modifier.size(84.dp), if (allDone) "cheer" else "wave", description = null)
                Column(Modifier.weight(1f).padding(start = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${done.size} of ${lessons.size} lessons finished", style = MaterialTheme.typography.titleMedium, color = p.text)
                    ProgressBar(if (lessons.isEmpty()) 0f else done.size.toFloat() / lessons.size, color = p.good)
                    Text("Each lesson takes a few minutes; you can stop and come back.", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
                }
            }
        }
        BigAction("Words", supporting = "Space words explained simply", color = p.accent4, icon = ArkIcons.book, onClick = onGlossary)
        SectionTitle("Lessons")
        for ((i, l) in lessons.withIndex()) {
            val prog = progress.firstOrNull { it.lessonId == l.id }
            val finished = l.id in done
            val status = when {
                finished -> Status("Finished", ArkIcons.check, p.good)
                prog != null && prog.lessonVersion == l.version && prog.screenIndex > 0 -> Status("Carry on from part ${prog.screenIndex + 1}", ArkIcons.sparkle, p.accent)
                else -> Status("${l.minutes} minutes", ArkIcons.clock, p.textMuted)
            }
            LessonCard(i + 1, l.title, l.objective, status, finished, colours[i % colours.size]) { onLesson(l.id) }
        }
        SectionTitle("Labs")
        Text("Try things out and see what happens. Each lab says what it leaves out.", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
        for ((i, entry) in LabNames.titles.entries.withIndex()) {
            val (id, t) = entry
            BigAction(t.first, supporting = t.second, color = colours[(i + 1) % colours.size], icon = ArkIcons.flask) { onLab(id) }
        }
    }
}

private data class Status(val text: String, val icon: DrawScope.(Color) -> Unit, val colour: Color)

/** A lesson: its number in a coloured circle (a tick once finished), title, goal and status. */
@Composable
private fun LessonCard(number: Int, title: String, objective: String, status: Status, finished: Boolean, colour: Color, onClick: () -> Unit) {
    val p = LocalSpace.current
    val badge = if (finished) p.good else colour
    PressableCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = ChildTarget).semantics {
            role = Role.Button
            if (finished) stateDescription = "Finished"
        },
        tint = colour,
        border = BorderStroke(1.5.dp, colour.copy(alpha = 0.45f)),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(badge), contentAlignment = Alignment.Center) {
                if (finished) Canvas(Modifier.size(28.dp)) { ArkIcons.check(this, p.onAccent) }
                else Text("$number", style = MaterialTheme.typography.titleLarge, color = p.onAccent)
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = p.text)
                // Two lines on the card keep the list easy to scan; the full goal is read out by screen
                // readers and shown in the lesson.
                Text(objective, style = MaterialTheme.typography.bodyMedium, color = p.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(18.dp)) { status.icon(this, status.colour) }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        status.text,
                        // Balanced, so large text gives "Carry on / from part 5", not a lone "5".
                        style = MaterialTheme.typography.labelMedium.copy(lineBreak = LineBreak.Heading),
                        color = if (status.colour == p.textMuted) p.text else status.colour,
                    )
                }
            }
            GoArrow(colour, Modifier.align(Alignment.CenterVertically))
        }
    }
}

@Composable
fun GlossaryScreen(onBack: () -> Unit) {
    val c = LocalContext.current.container
    val p = LocalSpace.current
    val bundle by produceState<ContentBundle?>(null) { value = c.content.load() }
    var query by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    ArkScreen(title = "Space words", onBack = onBack) {
        ArkTextField(query, { query = it.take(40) }, "Find a word")
        val q = CatalogSearch.normalize(query)
        val terms = bundle?.glossary.orEmpty().sortedBy { it.term.lowercase() }
            .filter { q.isEmpty() || CatalogSearch.normalize(it.term + " " + (it.mascotPhrase ?: "")).contains(q) }
        if (bundle != null && terms.isEmpty()) InfoCard(null, "No word found. Try a shorter word.")
        for (t in terms) {
            val isOpen = open == t.id
            PressableCard(
                onClick = { open = if (isOpen) null else t.id },
                shape = RoundedCornerShape(22.dp),
                tint = if (isOpen) p.accent4 else null,
                color = p.surface.copy(alpha = 0.92f),
                border = BorderStroke(if (isOpen) 2.dp else 1.dp, if (isOpen) p.accent4 else p.outline),
                modifier = Modifier.fillMaxWidth().heightIn(min = ChildTarget).semantics {
                    role = Role.Button
                    stateDescription = if (isOpen) "Open" else "Closed"
                },
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Canvas(Modifier.size(24.dp)) { ArkIcons.book(this, p.accent4) }
                        Spacer(Modifier.width(10.dp))
                        Text(t.term, style = MaterialTheme.typography.titleLarge, color = p.text, modifier = Modifier.weight(1f))
                        if (!t.formal) Tag("everyday word", color = p.accent2)
                    }
                    Text(t.simple, style = MaterialTheme.typography.bodyLarge, color = p.text)
                    if (isOpen) {
                        Text(t.detail, style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
                        t.mascotPhrase?.let { Text("Pip says \"$it\". Scientists say \"${t.term}\".", style = MaterialTheme.typography.bodyMedium, color = p.accent4) }
                    }
                }
            }
        }
    }
}
