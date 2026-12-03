package ark.spacetrace.learning

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The curriculum schema (content/README.md explains it for authors). Lessons are versioned JSON
 * files under content/lessons; glossary terms under content/glossary; sources under
 * content/sources. Everything a child sees or hears comes from these files, so the same text is
 * validated by tests, reviewed in the ledger, and shipped in the app.
 */
const val CONTENT_SCHEMA_VERSION = 1

val contentJson = Json {
    ignoreUnknownKeys = false   // a typo in a content key is an error, not silently ignored
    classDiscriminator = "type"
    explicitNulls = false
}

@Serializable
data class Lesson(
    val schemaVersion: Int,
    val id: String,
    val order: Int,
    /** Bumped whenever the text changes; the review ledger records which version was reviewed. */
    val version: Int,
    val title: String,
    /** Topic numbers from the curriculum brief (1–18) this lesson covers. */
    val topics: List<Int>,
    val objective: String,
    val ageGuidance: String,
    val minutes: Int,
    val prerequisites: List<String> = emptyList(),
    val reviewDate: String,
    val review: Review,
    val glossary: List<String>,
    val sources: List<String>,
    /** What the pictures, analogies and simulations in this lesson leave out. */
    val limits: String,
    val tryTogether: String,
    val recap: List<String>,
    val related: Related = Related(),
    /** Words the mascot uses, mapped to the formal scientific term, so the two are never confused. */
    val mascot: List<MascotWord> = emptyList(),
    /** Factual claims for the review ledger. */
    val claims: List<Claim>,
    val screens: List<Screen>,
)

@Serializable
data class Review(
    val status: ReviewStatus,
    /** Who reviewed, only when someone actually did. Required for anything above UNREVIEWED. */
    val reviewer: String? = null,
    val notes: String? = null,
)

@Serializable
enum class ReviewStatus {
    /** Written and checked against sources by the author; no human subject-matter review yet. */
    @SerialName("unreviewed") UNREVIEWED,
    @SerialName("owner-reviewed") OWNER_REVIEWED,
    @SerialName("expert-reviewed") EXPERT_REVIEWED,
}

/** Which real catalogue objects link to this lesson from their detail page. */
@Serializable
data class Related(
    val objectTypes: List<String> = emptyList(),   // payload, rocket_body, debris, unknown
    val objectIds: List<Long> = emptyList(),
    val orbitFamilies: List<String> = emptyList(), // LEO, MEO, GEO, GSO_INCLINED, HEO
)

@Serializable
data class MascotWord(val phrase: String, val formalTerm: String, val note: String)

@Serializable
data class Claim(val claim: String, val sources: List<String>, val simplification: String)

@Serializable
enum class ScreenKind {
    @SerialName("intro") INTRO,
    @SerialName("explain") EXPLAIN,
    @SerialName("interact") INTERACT,
    @SerialName("example") EXAMPLE,
    @SerialName("try-together") TRY_TOGETHER,
    @SerialName("check") CHECK,
    @SerialName("recap") RECAP,
}

@Serializable
data class Screen(
    val id: String,
    val kind: ScreenKind,
    val title: String,
    /** "Simple explanation": short sentences, one main idea. */
    val simple: String,
    /** "More detail" for older children and parents. */
    val detail: String? = null,
    val illustration: IllustrationRef? = null,
    /** What "Read it to me" speaks. Defaults to [simple]. Never contains links. */
    val narration: String? = null,
    val interaction: Interaction? = null,
    val check: Check? = null,
    val example: Example? = null,
    val glossary: List<String> = emptyList(),
    /** Limits of the analogy or simulation on this screen, shown next to it. */
    val limits: String? = null,
)

/** A code-drawn picture (app/.../illustrations) and the text alternative TalkBack reads. */
@Serializable
data class IllustrationRef(val id: String, val state: String? = null, val description: String)

@Serializable
data class Example(
    val text: String,
    /** A real catalogue object the child can open, when the example is one. */
    val objectId: Long? = null,
    val sources: List<String> = emptyList(),
)

@Serializable
data class Check(
    val id: String,
    val question: String,
    val options: List<CheckOption>,
    /** Optional prompt to explain the idea aloud to a grown-up (not graded). */
    val explainTogether: String? = null,
)

@Serializable
data class CheckOption(val id: String, val text: String, val correct: Boolean, val explanation: String)

/**
 * Every interaction works with plain buttons. Dragging is only ever an extra way to do the same
 * thing, so learning never depends on a gesture or on seeing an animation: each choice states its
 * consequence in words that TalkBack reads and narration speaks.
 */
@Serializable
sealed interface Interaction {
    val instructions: String
}

@Serializable
@SerialName("choice")
data class ChoiceInteraction(
    override val instructions: String,
    val choices: List<Choice>,
) : Interaction

@Serializable
data class Choice(val id: String, val label: String, val consequence: String, val illustrationState: String? = null)

@Serializable
@SerialName("reveal")
data class RevealInteraction(
    override val instructions: String,
    val parts: List<RevealPart>,
) : Interaction

@Serializable
data class RevealPart(val id: String, val label: String, val text: String, val detail: String? = null)

@Serializable
@SerialName("slider")
data class SliderInteraction(
    override val instructions: String,
    val label: String,
    val unit: String,
    val min: Double,
    val max: Double,
    val step: Double,
    val initial: Double,
    /** Consequence per value band; bands must cover [min, max] without gaps. */
    val bands: List<SliderBand>,
) : Interaction

@Serializable
data class SliderBand(val from: Double, val to: Double, val text: String, val illustrationState: String? = null)

@Serializable
@SerialName("sequence")
data class SequenceInteraction(
    override val instructions: String,
    val steps: List<SequenceStep>,
) : Interaction

@Serializable
data class SequenceStep(val label: String, val text: String, val illustrationState: String? = null)

@Serializable
@SerialName("sort")
data class SortInteraction(
    override val instructions: String,
    val buckets: List<SortBucket>,
    val items: List<SortItem>,
) : Interaction

@Serializable
data class SortBucket(val id: String, val label: String)

@Serializable
data class SortItem(val id: String, val label: String, val bucket: String, val explanation: String)

@Serializable
@SerialName("lab")
data class LabInteraction(
    override val instructions: String,
    val lab: String,
    val preset: String? = null,
) : Interaction

@Serializable
data class GlossaryFile(val schemaVersion: Int, val terms: List<GlossaryTerm>)

@Serializable
data class GlossaryTerm(
    val id: String,
    val term: String,
    val simple: String,
    val detail: String,
    /** True for formal scientific terms; false for everyday or mascot words. */
    val formal: Boolean,
    val mascotPhrase: String? = null,
)

@Serializable
data class SourcesFile(val schemaVersion: Int, val sources: List<Source>)

@Serializable
data class Source(
    val id: String,
    val title: String,
    val publisher: String,
    val url: String,
    val accessed: String,
    /** primary (agency/standard/paper), educational (agency education page), data (catalogue/dataset). */
    val kind: String,
    val note: String? = null,
)

/** The illustration ids the app can draw, with the states each one supports. */
object Illustrations {
    val states: Map<String, Set<String>> = mapOf(
        "mascot" to setOf("wave", "think", "cheer"),
        "earth-moon" to setOf("moon", "satellite", "both"),
        "orbit-cannon" to setOf("slow", "faster", "orbit", "escape"),
        "rocket-launch" to setOf("liftoff", "staging", "turn", "insertion", "height-only"),
        "orbit-families" to setOf("all", "leo", "meo", "geo", "inclined-geo", "polar", "sso"),
        "satellite-jobs" to setOf("all", "weather", "communications", "navigation", "science", "earth-observation"),
        "satellite-cutaway" to setOf("all", "bus", "payload", "solar-arrays", "batteries", "antenna", "computer", "thermal", "attitude-control", "propulsion"),
        "sun-shadow" to setOf("sunlit", "entering", "eclipse", "leaving"),
        "ground-link" to setOf("idle", "command", "telemetry", "data", "blocked", "relay"),
        "nav-signals" to setOf("one", "two", "three", "four"),
        "earth-sensing" to setOf("optical-day", "optical-night", "infrared", "radar"),
        "reaction-wheel" to setOf("still", "wheel-spins", "body-turns", "panels-to-sun", "panels-away", "telescope"),
        "space-station" to setOf("free-fall", "inside-air", "outside-vacuum"),
        "visibility-sky" to setOf("visible", "in-shadow", "daytime", "below-horizon"),
        "distance-diagram" to setOf("overhead", "low-angle", "horizon"),
        "debris-types" to setOf("all", "active", "inactive", "rocket-body", "fragments", "too-small"),
        "clean-space" to setOf("drag", "controlled-reentry", "graveyard", "left-in-orbit"),
        "how-we-know" to setOf("observe", "catalogue", "predict", "uncertain"),
        "sky-lights" to setOf("all", "star", "planet", "aircraft", "meteor", "satellite", "station"),
    )

    fun isKnown(id: String, state: String?): Boolean =
        states[id]?.let { state == null || state in it } ?: false
}

/** The six reusable labs and the presets each accepts. */
object Labs {
    val presets: Map<String, Set<String>> = mapOf(
        "orbit" to setOf("default", "too-slow", "just-right", "escape"),
        "power" to setOf("default", "long-eclipse", "small-battery"),
        "signal" to setOf("default", "blocked", "relay"),
        "navigation" to setOf("default", "two-circles", "three-circles"),
        "distance" to setOf("default", "overhead", "low"),
        "clean-space" to setOf("default", "leo-low", "leo-high", "geo"),
    )

    fun isKnown(id: String, preset: String?): Boolean =
        presets[id]?.let { preset == null || preset in it } ?: false
}
