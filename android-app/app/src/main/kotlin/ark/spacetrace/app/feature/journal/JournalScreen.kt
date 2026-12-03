package ark.spacetrace.app.feature.journal

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ark.spacetrace.app.container
import ark.spacetrace.app.feature.learn.LabNames
import ark.spacetrace.app.ui.components.ArkIcons
import ark.spacetrace.app.ui.components.ArkScreen
import ark.spacetrace.app.ui.components.ArkTextField
import ark.spacetrace.app.ui.components.ChoiceButton
import ark.spacetrace.app.ui.components.InfoCard
import ark.spacetrace.app.ui.components.PipSays
import ark.spacetrace.app.ui.components.PrimaryButton
import ark.spacetrace.app.ui.components.ProgressBar
import ark.spacetrace.app.ui.components.SecondaryButton
import ark.spacetrace.app.ui.components.SectionTitle
import ark.spacetrace.app.ui.components.SegmentedChoice
import ark.spacetrace.app.ui.components.Tag
import ark.spacetrace.app.ui.components.drawStar
import ark.spacetrace.app.ui.theme.LocalSpace
import ark.spacetrace.learning.ContentBundle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

data class JournalActions(
    val back: () -> Unit,
    val openObject: (Long) -> Unit,
    val openLesson: (String) -> Unit,
    val openLab: (String) -> Unit,
    val learn: () -> Unit,
    val sky: () -> Unit,
)

/** Which entries the list shows. */
internal enum class JournalFilter(val label: String) {
    ALL("All"), OBJECTS("Space"), LEARNING("Learning");

    fun accepts(e: JournalEntry) = when (this) {
        ALL -> true
        OBJECTS -> e.kind == EntryKind.OBJECT
        LEARNING -> e.kind != EntryKind.OBJECT
    }
}

/** Longest note a child can type; the note never leaves the device. */
internal const val NOTE_MAX = 280

/**
 * JOURNAL (brief §5): favourites, finished activities, optional typed notes, and the family's own
 * observation status. Statuses are notes, never scientific confirmation; the app never changes one
 * by itself. Badges are deterministic, with no streaks. Each entry can be deleted here; the full
 * reset lives in the parent area, behind the adult gate.
 */
@Composable
fun JournalScreen(actions: JournalActions) {
    val c = LocalContext.current.container
    val p = LocalSpace.current
    val dao = c.journalDb.dao()
    val scope = rememberCoroutineScope()
    val entries by dao.entries().collectAsState(initial = null)
    val favourites by dao.favourites().collectAsState(initial = emptyList())
    val progress by dao.progress().collectAsState(initial = emptyList())
    val bundle by produceState<ContentBundle?>(null) { value = runCatching { c.content.load() }.getOrNull() }
    var filterIndex by rememberSaveable { mutableIntStateOf(0) }
    var shown by rememberSaveable { mutableIntStateOf(40) }
    var confirmDelete by remember { mutableStateOf<JournalEntry?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    val list = entries
    val totalLessons = bundle?.lessons?.size ?: 0
    val badges = Badges.compute(list.orEmpty(), progress, favourites, totalLessons)
    val earned = badges.count { it.earned }

    ArkScreen(title = "My journal", onBack = actions.back) {
        if (list == null) {
            Text("Opening your journal…", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
            return@ArkScreen
        }
        val explored = list.count { it.kind == EntryKind.OBJECT }
        val lessonsDone = progress.count { it.completed }
        val labs = list.filter { it.kind == EntryKind.LAB_TRIED }.mapNotNull { it.labId }.distinct().size
        if (list.isEmpty() && favourites.isEmpty() && lessonsDone == 0) {
            PipSays(
                "Your journal is empty for now. Finish a lesson, try a lab, or save a satellite from the sky, and it will appear here.",
                title = "Let's fill it up!", state = "think",
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SecondaryButton("Start a lesson", icon = ArkIcons.book, onClick = actions.learn)
                    SecondaryButton("Look at the sky", icon = ArkIcons.sky, onClick = actions.sky)
                }
            }
        } else {
            PipSays(summaryLine(explored, lessonsDone, totalLessons, labs), title = "Look what you've done!", state = "cheer")
        }

        // ---- badges
        SectionTitle("Badges")
        Text("$earned of ${badges.size} badges. Each one comes from something you did; nothing is random.", style = MaterialTheme.typography.bodyMedium, color = p.textMuted)
        ProgressBar(earned.toFloat() / badges.size.coerceAtLeast(1), color = p.accent)
        BadgeGrid(badges)

        // ---- favourites
        if (favourites.isNotEmpty()) {
            SectionTitle("Favourites")
            for (f in favourites) FavouriteRow(f, onOpen = { actions.openObject(f.objectId) }, onRemove = {
                scope.launch { dao.removeFavourite(f.objectId); notice = "Removed ${f.name} from your favourites." }
            })
        }

        // ---- entries
        if (list.isNotEmpty()) {
            SectionTitle("What you did")
            SegmentedChoice(JournalFilter.entries.map { it.label }, filterIndex, { filterIndex = it; shown = 40 })
            val filtered = list.filter { JournalFilter.entries[filterIndex].accepts(it) }
            if (filtered.isEmpty()) Text("Nothing here yet.", style = MaterialTheme.typography.bodyLarge, color = p.textMuted)
            for (e in filtered.take(shown)) EntryCard(
                e, bundle,
                onOpen = when {
                    e.objectId != null -> ({ actions.openObject(e.objectId) })
                    e.labId != null -> ({ actions.openLab(e.labId) })
                    e.lessonId != null -> ({ actions.openLesson(e.lessonId) })
                    else -> null
                },
                onStatus = { s -> scope.launch { dao.updateEntry(e.id, s, e.note); notice = "Changed to \"${s.label}\"." } },
                onNote = { n -> scope.launch { dao.updateEntry(e.id, e.status, n.trim().ifBlank { null }?.take(NOTE_MAX)); notice = "Note saved on this device." } },
                onDelete = { confirmDelete = e },
            )
            if (filtered.size > shown) SecondaryButton("Show more (${filtered.size - shown} left)", Modifier.fillMaxWidth()) { shown += 40 }
        }
        notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = p.good, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }

        InfoCard(
            "About your journal",
            "Everything here stays on this device. \"I think I saw it\" and \"Observed together\" are your own notes: the app cannot check a sighting. " +
                "A grown-up can clear the whole journal in \"For grown-ups\".",
            icon = ArkIcons.info,
        )
    }

    confirmDelete?.let { e ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this entry?") },
            text = { Text("\"${entryTitle(e, bundle)}\" will be removed from your journal. This cannot be undone.") },
            confirmButton = { TextButton(onClick = { scope.launch { dao.delete(e.id); notice = "Entry deleted." }; confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Keep it") } },
        )
    }
}

internal fun summaryLine(explored: Int, lessonsDone: Int, totalLessons: Int, labs: Int): String {
    val parts = buildList {
        if (lessonsDone > 0) add("finished $lessonsDone of $totalLessons lessons")
        if (explored > 0) add("saved $explored ${if (explored == 1) "thing" else "things"} from space")
        if (labs > 0) add("tried $labs ${if (labs == 1) "lab" else "labs"}")
    }
    return if (parts.isEmpty()) "You have started your journal. Keep exploring!"
    else "You have " + when (parts.size) {
        1 -> parts[0]
        2 -> "${parts[0]} and ${parts[1]}"
        else -> "${parts[0]}, ${parts[1]} and ${parts[2]}"
    } + ". Good exploring!"
}

/** A human title, using lesson and lab names instead of their ids. */
internal fun entryTitle(e: JournalEntry, bundle: ContentBundle?): String {
    val lesson = e.lessonId?.let { id -> bundle?.lesson(id)?.title ?: id }
    return when (e.kind) {
        EntryKind.OBJECT -> e.objectName ?: "Object ${e.objectId ?: ""}".trim()
        EntryKind.LESSON_COMPLETED -> if (lesson != null) "Finished \"$lesson\"" else "Finished a lesson"
        EntryKind.LAB_TRIED -> e.labId?.let { "Tried the ${LabNames.title(it)}" } ?: "Tried a lab"
        EntryKind.EXPLAINED_TOGETHER -> if (lesson != null) "Explained an idea together: \"$lesson\"" else "Explained an idea together"
    }
}

/**
 * Statuses a family can choose for an object entry. "Predicted pass" is offered only while the
 * entry is one (it was saved from a pass); the app cannot make a pass out of anything else.
 */
internal fun statusChoices(e: JournalEntry): List<ObservationStatus> =
    if (e.kind != EntryKind.OBJECT) emptyList()
    else ObservationStatus.entries.filter { it != ObservationStatus.PREDICTED_PASS || e.status == ObservationStatus.PREDICTED_PASS }

private val whenFmt = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
private val zoneShort = DateTimeFormatter.ofPattern("zzz")

@Composable
private fun EntryCard(
    e: JournalEntry,
    bundle: ContentBundle?,
    onOpen: (() -> Unit)?,
    onStatus: (ObservationStatus) -> Unit,
    onNote: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val p = LocalSpace.current
    val zone = ZoneId.systemDefault()
    var editingStatus by rememberSaveable(e.id) { mutableStateOf(false) }
    var editingNote by rememberSaveable(e.id) { mutableStateOf(false) }
    var draft by rememberSaveable(e.id) { mutableStateOf(e.note.orEmpty()) }
    val accent = when (e.kind) {
        EntryKind.OBJECT -> p.accent2
        EntryKind.LESSON_COMPLETED -> p.accent4
        EntryKind.LAB_TRIED -> p.accent3
        EntryKind.EXPLAINED_TOGETHER -> p.accent
    }
    val icon: DrawScope.(Color) -> Unit = when (e.kind) {
        EntryKind.OBJECT -> ArkIcons.satellite
        EntryKind.LESSON_COMPLETED -> ArkIcons.book
        EntryKind.LAB_TRIED -> ArkIcons.flask
        EntryKind.EXPLAINED_TOGETHER -> ArkIcons.sparkle
    }
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = p.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(30.dp).semantics { invisibleToUser() }) { icon(accent) }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(entryTitle(e, bundle), style = MaterialTheme.typography.titleMedium, color = p.text, modifier = Modifier.semantics { heading() })
                    Text(whenFmt.withZone(zone).format(Instant.ofEpochMilli(e.createdAtMillis)), style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                }
            }
            if (e.status != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Tag(e.status.label, color = accent)
                if (e.demoData) Tag("Demo data", color = p.caution)
            }
            contextLines(e, zone).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = p.textMuted) }
            if (!e.note.isNullOrBlank() && !editingNote) Text("Note: ${e.note}", style = MaterialTheme.typography.bodyLarge, color = p.text)

            if (editingStatus) {
                Text("How would you describe it? These are your own words, not a scientific check.", style = MaterialTheme.typography.bodyMedium, color = p.text)
                for (s in statusChoices(e)) ChoiceButton(statusHint(s), e.status == s, Modifier.fillMaxWidth()) { onStatus(s); editingStatus = false }
            }
            if (editingNote) {
                ArkTextField(draft, { draft = it.take(NOTE_MAX) }, "What did you notice?", icon = ArkIcons.journal)
                Text("${draft.length} of $NOTE_MAX letters. Your note stays on this device. Please don't write names or addresses.", style = MaterialTheme.typography.bodySmall, color = p.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton("Save note", Modifier.weight(1f)) { onNote(draft); editingNote = false }
                    SecondaryButton("Cancel", Modifier.weight(1f)) { draft = e.note.orEmpty(); editingNote = false }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onOpen != null) SecondaryButton("Open", icon = ArkIcons.chevronRight, onClick = onOpen)
                if (e.kind == EntryKind.OBJECT && !editingStatus) SecondaryButton("Change what happened") { editingStatus = true }
                if (!editingNote) SecondaryButton(if (e.note.isNullOrBlank()) "Write a note" else "Change note") { draft = e.note.orEmpty(); editingNote = true }
                SecondaryButton("Delete", onClick = onDelete)
            }
        }
    }
}

private fun statusHint(s: ObservationStatus): String = when (s) {
    ObservationStatus.EXPLORED -> "Explored: we looked it up"
    ObservationStatus.PREDICTED_PASS -> "Predicted pass: we saved when it comes over"
    ObservationStatus.THINK_I_SAW -> "I think I saw it"
    ObservationStatus.OBSERVED_TOGETHER -> "Observed together with a grown-up"
}

/** The context an entry was made in, so it says what it was based on (brief §5 JOURNAL). */
internal fun contextLines(e: JournalEntry, zone: ZoneId): List<String> = buildList {
    if (e.kind != EntryKind.OBJECT) return@buildList
    e.cityName?.let { add("For $it (an approximate observing point)") }
    e.predictedAtMillis?.let {
        // The entry does not keep the city's time zone, so the time says which clock it is on.
        val t = whenFmt.withZone(zone).format(Instant.ofEpochMilli(it)) + " " + zoneShort.withZone(zone).format(Instant.ofEpochMilli(it)) + " (this phone's clock)"
        add(if (e.status == ObservationStatus.PREDICTED_PASS) "Predicted to pass highest at $t" else "Saved prediction for $t")
    }
    e.elementEpoch?.let { add("Orbit data from ${it.take(16).replace('T', ' ')} UTC") }
    if (e.demoData) add("Made with demo data from a fixed day")
}

@Composable
private fun FavouriteRow(f: Favourite, onOpen: () -> Unit, onRemove: () -> Unit) {
    val p = LocalSpace.current
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = p.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, p.accent.copy(alpha = 0.5f)),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("★", style = MaterialTheme.typography.titleLarge, color = p.accent, modifier = Modifier.semantics { invisibleToUser() })
            Spacer(Modifier.width(10.dp))
            Text(f.name, style = MaterialTheme.typography.titleMedium, color = p.text, modifier = Modifier.weight(1f))
            SecondaryButton("Open", onClick = onOpen)
            Spacer(Modifier.width(8.dp))
            SecondaryButton("Remove", onClick = onRemove)
        }
    }
}

@Composable
private fun BadgeGrid(badges: List<Badge>) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val big = LocalDensity.current.fontScale > 1.3f
        val columns = when {
            maxWidth >= 560.dp && !big -> 4
            maxWidth >= 330.dp -> 2
            else -> 1
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (row in badges.chunked(columns)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (b in row) BadgeTile(b, Modifier.weight(1f))
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun BadgeTile(b: Badge, modifier: Modifier) {
    val p = LocalSpace.current
    val colour = if (b.earned) p.accent else p.outline
    Column(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(if (b.earned) p.accent.copy(alpha = 0.12f) else p.surface.copy(alpha = 0.7f))
            .border(if (b.earned) 2.dp else 1.dp, colour.copy(alpha = if (b.earned) 0.9f else 0.6f), RoundedCornerShape(22.dp))
            .heightIn(min = 150.dp)
            .padding(12.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "${b.title}. ${b.description}"
                stateDescription = if (b.earned) "Earned" else "Not earned yet"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(58.dp).clip(CircleShape).background(if (b.earned) p.accent else Color.Transparent).border(2.dp, colour, CircleShape), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(34.dp)) { badgeIcon(b.id)(this, if (b.earned) p.onAccent else p.textMuted) }
        }
        Text(b.title, style = MaterialTheme.typography.titleSmall, color = p.text, textAlign = TextAlign.Center)
        Text(b.description, style = MaterialTheme.typography.bodySmall, color = p.textMuted, textAlign = TextAlign.Center)
        // Earned or not is said in words, never by colour alone.
        Text(if (b.earned) "✓ Earned" else "Not yet", style = MaterialTheme.typography.labelMedium, color = if (b.earned) p.good else p.textMuted)
    }
}

private fun badgeIcon(id: String): DrawScope.(Color) -> Unit = when (id) {
    "first-lesson" -> ArkIcons.book
    "curious-mind" -> ArkIcons.sparkle
    "explorer" -> ArkIcons.satellite
    "sky-planner" -> ArkIcons.clock
    "lab-scientist" -> ArkIcons.flask
    "collector" -> { c -> drawStar(Offset(size.width / 2, size.height / 2), size.minDimension * 0.46f, c) }
    "half-way" -> ArkIcons.rocket
    "all-lessons" -> ArkIcons.earth
    else -> { c -> drawCircle(c, size.minDimension * 0.3f, style = Stroke(size.minDimension * 0.08f)) }
}
