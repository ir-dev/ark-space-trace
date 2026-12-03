package ark.spacetrace.learning

import java.io.File

/**
 * Writes the content review ledger (docs/content-review-ledger.md): one row per factual claim,
 * with its sources, the simplification made for children, the verification date and the human
 * review status. Run with `./gradlew :learning:writeLedger`. The ledger never claims a review that
 * the lesson file does not record.
 */
fun main(args: Array<String>) {
    val contentDir = File(args[0])
    val out = File(args[1])
    val bundle = ContentBundle.loadDirectory(contentDir)
    out.writeText(ledgerMarkdown(bundle))
    println("Wrote ${out.path}: ${bundle.lessons.sumOf { it.claims.size }} claims from ${bundle.lessons.size} lessons")
}

fun ledgerMarkdown(bundle: ContentBundle): String = buildString {
    appendLine("# Content review ledger")
    appendLine()
    appendLine("Generated from `content/` by `./gradlew :learning:writeLedger`; do not edit by hand.")
    appendLine("\"Unreviewed\" means checked against the cited sources by the author only: no subject-matter")
    appendLine("expert or teacher has reviewed it yet. Nothing here claims a review that did not happen.")
    appendLine()
    val counts = bundle.lessons.groupingBy { it.review.status }.eachCount()
    appendLine("Lessons: ${bundle.lessons.size}; review status: " +
        ReviewStatus.entries.joinToString { "${it.name.lowercase().replace('_', '-')} ${counts[it] ?: 0}" })
    appendLine()
    appendLine("| Lesson (v) | Claim | Sources | Simplification for children | Verified | Human review |")
    appendLine("|---|---|---|---|---|---|")
    for (l in bundle.lessons) {
        for (c in l.claims) {
            val src = c.sources.joinToString("<br>") { id -> bundle.sourcesById[id]?.let { "[${it.publisher}: ${it.title}](${it.url})" } ?: "MISSING $id" }
            val review = l.review.status.name.lowercase().replace('_', '-') + (l.review.reviewer?.let { " ($it)" } ?: "")
            appendLine("| ${l.order}. ${l.title} (v${l.version}) | ${c.claim.md()} | $src | ${c.simplification.md()} | ${l.reviewDate} | $review |")
        }
    }
}

private fun String.md() = replace("|", "\\|").replace("\n", " ")
