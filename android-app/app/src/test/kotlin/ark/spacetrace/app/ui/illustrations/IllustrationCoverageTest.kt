package ark.spacetrace.app.ui.illustrations

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * The lessons (content/lessons/\*.json) and the drawn pictures must agree: every picture id and
 * state a lesson names is drawn (otherwise a child would see the id's default picture, which may
 * contradict the words beside it), and nothing is drawn that no lesson uses. Read from the very
 * files the app ships as assets.
 */
class IllustrationCoverageTest {
    companion object {
        /** id → states named by the lessons (a screen's own state, plus choice/band/step states). */
        private val used = sortedMapOf<String, MutableSet<String>>()
        /** id → screens that show it with no state at all (they draw the id's default). */
        private val stateless = sortedMapOf<String, MutableList<String>>()

        @BeforeClass @JvmStatic fun load() {
            val dir = sequenceOf("../content/lessons", "content/lessons").map(::File).first { it.isDirectory }
            val files = dir.listFiles { f -> f.extension == "json" }!!.sortedBy { it.name }
            assertTrue("no lessons found in $dir", files.size >= 16)
            for (f in files) {
                val lesson = Json.parseToJsonElement(f.readText()).jsonObject
                val screens = lesson["screens"] as JsonArray
                for (s in screens) {
                    val screen = s.jsonObject
                    val ill = screen["illustration"] as? JsonObject ?: continue
                    val id = ill.str("id")!!
                    val set = used.getOrPut(id) { sortedSetOf() }
                    val own = ill.str("state")
                    if (own != null) set += own else stateless.getOrPut(id) { mutableListOf() } += "${f.name}#${screen.str("id")}"
                    val interaction = screen["interaction"] as? JsonObject ?: continue
                    for (key in listOf("choices", "bands", "steps")) {
                        val list = interaction[key] as? JsonArray ?: continue
                        for (item in list) item.jsonObject.str("illustrationState")?.let { set += it }
                    }
                }
            }
        }

        private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }

    @Test fun everyPictureALessonNamesIsDrawn() {
        val missing = used.flatMap { (id, states) ->
            val drawn = DrawnIllustrations[id]
            if (drawn == null) listOf("$id (whole picture)") else states.filter { it !in drawn }.map { "$id/$it" }
        }
        assertEquals("pictures named by lessons but not drawn", emptyList<String>(), missing)
    }

    @Test fun nothingIsDrawnThatNoLessonUses() {
        val unused = DrawnIllustrations.flatMap { (id, states) ->
            val u = used[id]
            if (u == null) listOf("$id (whole picture)") else states.filter { it !in u }.map { "$id/$it" }
        }
        assertEquals("drawn pictures that no lesson uses", emptyList<String>(), unused)
    }

    @Test fun theLessonsUseAllNineteenPictures() {
        // A guard on the survey itself: if this drops, a lesson lost its picture or the parsing broke.
        assertEquals(19, used.size)
        assertEquals(DrawnIllustrations.keys.sorted(), used.keys.toList())
    }

    @Test fun screensWithoutAStateGetADefaultTheIdDraws() {
        // Every screen in the current lessons names a state; if one ever does not, the picture's
        // default is used, which must be one of its drawn states (Illustration's dispatch).
        for ((id, screens) in stateless) assertTrue("$id has no drawn states for $screens", DrawnIllustrations[id].orEmpty().isNotEmpty())
    }
}
