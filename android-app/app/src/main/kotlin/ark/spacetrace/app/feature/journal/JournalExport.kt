package ark.spacetrace.app.feature.journal

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Plain-text journal export, handed to the Android share sheet by a grown-up (no storage
 * permission). It carries what the journal holds and its uncertainty labels, nothing else.
 */
object JournalExport {
    fun text(entries: List<JournalEntry>, favourites: List<Favourite>, progress: List<LessonProgress>, zone: ZoneId, now: Instant): String {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone)
        return buildString {
            appendLine("Ark Space Trace journal")
            appendLine("Exported ${fmt.format(now)} (${zone.id})")
            appendLine()
            appendLine("Entries (${entries.size})")
            for (e in entries) {
                append("- ").append(fmt.format(Instant.ofEpochMilli(e.createdAtMillis))).append("  ").append(e.title())
                e.status?.let { append("  [").append(it.label).append("]") }
                appendLine()
                e.objectId?.let { appendLine("    Catalogue number $it") }
                e.predictedAtMillis?.let { appendLine("    Predicted for ${fmt.format(Instant.ofEpochMilli(it))}") }
                e.cityName?.let { appendLine("    For $it (approximate observing point)") }
                e.elementEpoch?.let { appendLine("    Orbit data epoch $it") }
                e.snapshotId?.let { appendLine("    Data snapshot $it${if (e.demoData) " (demo data, replay)" else ""}") }
                e.note?.takeIf { it.isNotBlank() }?.let { appendLine("    Note: $it") }
            }
            appendLine()
            appendLine("Favourites (${favourites.size})")
            favourites.forEach { appendLine("- ${it.name} (${it.objectId})") }
            appendLine()
            appendLine("Lessons finished: ${progress.count { it.completed }}")
            appendLine()
            appendLine("A saved prediction is not a confirmed sighting. \"I think I saw it\" and \"Observed together\" are notes, not scientific confirmation.")
        }
    }
}

/** A short human title for an entry, used in the journal list and the export. */
fun JournalEntry.title(): String = when (kind) {
    EntryKind.OBJECT -> objectName ?: "Object ${objectId ?: ""}".trim()
    EntryKind.LESSON_COMPLETED -> "Finished a lesson${lessonId?.let { ": $it" } ?: ""}"
    EntryKind.LAB_TRIED -> "Tried a lab${labId?.let { ": $it" } ?: ""}"
    EntryKind.EXPLAINED_TOGETHER -> "Explained an idea together${lessonId?.let { ": $it" } ?: ""}"
}
