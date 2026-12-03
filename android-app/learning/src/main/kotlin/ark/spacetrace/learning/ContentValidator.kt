package ark.spacetrace.learning

import java.io.File

/** Everything under content/ that the curriculum needs, loaded and decoded. */
data class ContentBundle(
    val lessons: List<Lesson>,
    val glossary: List<GlossaryTerm>,
    val sources: List<Source>,
) {
    val glossaryById: Map<String, GlossaryTerm> by lazy { glossary.associateBy { it.id } }
    val sourcesById: Map<String, Source> by lazy { sources.associateBy { it.id } }
    fun lesson(id: String): Lesson? = lessons.firstOrNull { it.id == id }

    companion object {
        /**
         * Loads content through [read] (relative path → text) and [list] (folder → file names), so
         * the same code reads the repository folder in tests and the APK assets on a device.
         */
        fun load(list: (String) -> List<String>, read: (String) -> String): ContentBundle {
            fun <T> all(folder: String, decode: (String) -> T): List<T> =
                list(folder).filter { it.endsWith(".json") }.sorted().map { name ->
                    try {
                        decode(read("$folder/$name"))
                    } catch (e: Exception) {
                        throw IllegalArgumentException("content/$folder/$name: ${e.message}", e)
                    }
                }
            val lessons = all("lessons") { contentJson.decodeFromString(Lesson.serializer(), it) }.sortedBy { it.order }
            val glossary = all("glossary") { contentJson.decodeFromString(GlossaryFile.serializer(), it) }.flatMap { it.terms }
            val sources = all("sources") { contentJson.decodeFromString(SourcesFile.serializer(), it) }.flatMap { it.sources }
            return ContentBundle(lessons, glossary, sources)
        }

        fun loadDirectory(dir: File): ContentBundle = load(
            list = { folder -> File(dir, folder).list()?.toList() ?: emptyList() },
            read = { path -> File(dir, path).readText() },
        )
    }
}

data class ContentIssue(val where: String, val message: String) {
    override fun toString() = "$where: $message"
}

/**
 * The curriculum rules from the brief, checked mechanically. A lesson that breaks one does not
 * ship (the :learning tests fail). Human review is still needed; this only catches what a machine
 * can: structure, completeness, references, gentle feedback, readable sentences.
 */
object ContentValidator {

    const val MIN_LESSONS = 16
    val REQUIRED_TOPICS = 1..18
    private val ID = Regex("^[a-z0-9]+(-[a-z0-9]+)*$")
    /** Words that make feedback feel like a telling-off. Explanations stay encouraging. */
    private val HARSH = Regex("""\b(wrong|incorrect|stupid|silly|fail(ed|ure)?|bad answer|nope)\b""", RegexOption.IGNORE_CASE)
    private val LINK = Regex("""https?://|www\.""", RegexOption.IGNORE_CASE)

    fun validate(bundle: ContentBundle): List<ContentIssue> {
        val issues = ArrayList<ContentIssue>()
        fun issue(where: String, message: String) { issues += ContentIssue(where, message) }

        if (bundle.lessons.size < MIN_LESSONS) issue("curriculum", "${bundle.lessons.size} lessons, need at least $MIN_LESSONS")
        val covered = bundle.lessons.flatMap { it.topics }.toSet()
        val missingTopics = REQUIRED_TOPICS.filter { it !in covered }
        if (missingTopics.isNotEmpty()) issue("curriculum", "topics not covered: $missingTopics")
        duplicates(bundle.lessons.map { it.id }).forEach { issue("curriculum", "duplicate lesson id $it") }
        duplicates(bundle.lessons.map { it.order }).forEach { issue("curriculum", "duplicate lesson order $it") }
        duplicates(bundle.glossary.map { it.id }).forEach { issue("glossary", "duplicate term id $it") }
        duplicates(bundle.sources.map { it.id }).forEach { issue("sources", "duplicate source id $it") }

        for (t in bundle.glossary) {
            if (!ID.matches(t.id)) issue("glossary/${t.id}", "id must be kebab-case")
            if (t.simple.isBlank() || t.detail.isBlank()) issue("glossary/${t.id}", "needs simple and detail text")
        }
        for (s in bundle.sources) {
            if (!s.url.startsWith("https://")) issue("sources/${s.id}", "url must be https")
            if (s.kind !in setOf("primary", "educational", "data")) issue("sources/${s.id}", "kind must be primary, educational or data")
        }

        val lessonIds = bundle.lessons.map { it.id }.toSet()
        for (l in bundle.lessons) {
            val w = "lessons/${l.id}"
            if (l.schemaVersion != CONTENT_SCHEMA_VERSION) issue(w, "schemaVersion ${l.schemaVersion} != $CONTENT_SCHEMA_VERSION")
            if (!ID.matches(l.id)) issue(w, "id must be kebab-case")
            if (l.version < 1) issue(w, "version must be >= 1")
            if (l.topics.isEmpty() || l.topics.any { it !in REQUIRED_TOPICS }) issue(w, "topics must be within 1..18")
            if (l.objective.isBlank()) issue(w, "missing learning objective")
            if (l.ageGuidance.isBlank()) issue(w, "missing age/reading guidance")
            if (l.minutes !in 2..5) issue(w, "minutes ${l.minutes} outside 2..5")
            if (l.screens.size !in 4..8) issue(w, "${l.screens.size} screens, expected 4–8 (usually 4–7)")
            if (l.limits.isBlank()) issue(w, "missing statement of limits")
            if (l.tryTogether.isBlank()) issue(w, "missing Try together question")
            if (l.recap.size < 2) issue(w, "recap needs at least 2 points")
            if (l.claims.size < 2) issue(w, "needs at least 2 claims for the review ledger")
            if (l.sources.isEmpty()) issue(w, "needs at least one source")
            if (!Regex("""^\d{4}-\d{2}-\d{2}$""").matches(l.reviewDate)) issue(w, "reviewDate must be YYYY-MM-DD")
            if (l.review.status != ReviewStatus.UNREVIEWED && l.review.reviewer.isNullOrBlank()) {
                issue(w, "review status ${l.review.status} claimed without a named reviewer")
            }
            l.prerequisites.filter { it !in lessonIds }.forEach { issue(w, "unknown prerequisite $it") }
            (l.glossary + l.screens.flatMap { it.glossary }).filter { it !in bundle.glossaryById }.distinct()
                .forEach { issue(w, "unknown glossary term $it") }
            (l.sources + l.claims.flatMap { it.sources } + l.screens.flatMap { it.example?.sources.orEmpty() })
                .filter { it !in bundle.sourcesById }.distinct().forEach { issue(w, "unknown source $it") }
            l.claims.filter { it.sources.isEmpty() || it.simplification.isBlank() }.forEach { issue(w, "claim '${it.claim.take(40)}' needs sources and a simplification note") }
            duplicates(l.screens.map { it.id }).forEach { issue(w, "duplicate screen id $it") }

            val checks = l.screens.mapNotNull { it.check }
            if (checks.size < 2) issue(w, "needs at least 2 checks, has ${checks.size}")
            if (l.screens.none { it.interaction != null }) issue(w, "needs at least one interaction")
            if (l.screens.none { it.example != null }) issue(w, "needs a real-world example")
            if (l.screens.none { !it.detail.isNullOrBlank() }) issue(w, "needs More detail text")
            if (l.screens.none { it.kind == ScreenKind.RECAP }) issue(w, "needs a recap screen")
            if (l.screens.none { it.illustration != null }) issue(w, "needs an illustrated explanation")

            for (s in l.screens) {
                val sw = "$w/${s.id}"
                if (!ID.matches(s.id)) issue(sw, "screen id must be kebab-case")
                if (s.title.isBlank() || s.simple.isBlank()) issue(sw, "needs a title and simple text")
                if (s.kind == ScreenKind.EXPLAIN && s.detail.isNullOrBlank()) issue(sw, "explain screens need More detail text")
                listOfNotNull(s.simple, s.detail, s.narration).forEach { text ->
                    if (LINK.containsMatchIn(text)) issue(sw, "no links in lesson or narration text")
                }
                longSentences(s.simple).forEach { issue(sw, "simple sentence has more than 22 words: \"${it.take(60)}…\"") }
                s.illustration?.let { il ->
                    if (!Illustrations.isKnown(il.id, il.state)) issue(sw, "unknown illustration ${il.id}/${il.state}")
                    if (il.description.isBlank()) issue(sw, "illustration needs a text description")
                }
                s.check?.let { c ->
                    if (c.options.size < 2) issue(sw, "check needs at least 2 options")
                    if (c.options.none { it.correct }) issue(sw, "check has no correct option")
                    duplicates(c.options.map { it.id }).forEach { issue(sw, "duplicate option $it") }
                    for (o in c.options) {
                        if (o.explanation.split(Regex("\\s+")).size < 6) issue(sw, "option ${o.id} needs an explanation, not just a verdict")
                        if (!o.correct && HARSH.containsMatchIn(o.explanation)) issue(sw, "option ${o.id}: keep feedback gentle (no '${HARSH.find(o.explanation)!!.value}')")
                    }
                }
                s.interaction?.let { checkInteraction(sw, it, s.illustration?.id, ::issue) }
                if (s.interaction is LabInteraction && s.limits.isNullOrBlank()) issue(sw, "simulations need a limits note on the screen")
            }
        }
        return issues
    }

    private fun checkInteraction(w: String, i: Interaction, illustrationId: String?, issue: (String, String) -> Unit) {
        if (i.instructions.isBlank()) issue(w, "interaction needs instructions")
        fun stateOk(state: String?) {
            if (state != null && (illustrationId == null || !Illustrations.isKnown(illustrationId, state))) {
                issue(w, "illustration state '$state' is not a state of '$illustrationId'")
            }
        }
        when (i) {
            is ChoiceInteraction -> {
                if (i.choices.size < 2) issue(w, "choice needs at least 2 choices")
                i.choices.forEach { if (it.consequence.isBlank()) issue(w, "choice ${it.id} needs a consequence in words"); stateOk(it.illustrationState) }
                duplicates(i.choices.map { it.id }).forEach { issue(w, "duplicate choice $it") }
            }
            is RevealInteraction -> {
                if (i.parts.size < 2) issue(w, "reveal needs at least 2 parts")
                i.parts.forEach { if (it.text.isBlank()) issue(w, "part ${it.id} needs text") }
            }
            is SliderInteraction -> {
                if (!(i.min < i.max) || i.step <= 0 || i.initial !in i.min..i.max) issue(w, "slider range/step/initial invalid")
                val bands = i.bands.sortedBy { it.from }
                if (bands.isEmpty() || bands.first().from > i.min || bands.last().to < i.max) issue(w, "slider bands must cover the whole range")
                bands.zipWithNext().forEach { (a, b) -> if (b.from > a.to) issue(w, "gap in slider bands between ${a.to} and ${b.from}") }
                bands.forEach { if (it.text.isBlank()) issue(w, "slider band needs text"); stateOk(it.illustrationState) }
            }
            is SequenceInteraction -> {
                if (i.steps.size < 2) issue(w, "sequence needs at least 2 steps")
                i.steps.forEach { if (it.text.isBlank()) issue(w, "sequence step needs text"); stateOk(it.illustrationState) }
            }
            is SortInteraction -> {
                val buckets = i.buckets.map { it.id }.toSet()
                if (buckets.size < 2 || i.items.size < 2) issue(w, "sort needs 2+ buckets and 2+ items")
                i.items.forEach {
                    if (it.bucket !in buckets) issue(w, "sort item ${it.id} points at unknown bucket ${it.bucket}")
                    if (it.explanation.isBlank()) issue(w, "sort item ${it.id} needs an explanation")
                }
            }
            is LabInteraction -> if (!Labs.isKnown(i.lab, i.preset)) issue(w, "unknown lab ${i.lab}/${i.preset}")
        }
    }

    private fun longSentences(text: String): List<String> =
        text.split(Regex("(?<=[.!?])\\s+")).filter { it.split(Regex("\\s+")).count { w -> w.isNotBlank() } > 22 }

    private fun <T> duplicates(items: List<T>): Set<T> = items.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
}
