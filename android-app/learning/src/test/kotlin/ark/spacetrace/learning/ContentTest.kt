package ark.spacetrace.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Runs the curriculum rules over the real files in /content (the files the app ships). */
class ContentTest {

    private val bundle = ContentBundle.loadDirectory(File(System.getProperty("ark.contentDir")))

    @Test
    fun `every lesson, term and source passes the content rules`() {
        val issues = ContentValidator.validate(bundle)
        assertTrue("Content issues:\n" + issues.joinToString("\n"), issues.isEmpty())
    }

    @Test
    fun `all 18 brief topics are covered by at least 16 lessons`() {
        assertTrue("only ${bundle.lessons.size} lessons", bundle.lessons.size >= ContentValidator.MIN_LESSONS)
        assertEquals((1..18).toSet(), bundle.lessons.flatMap { it.topics }.toSet())
    }

    @Test
    fun `no interaction depends on a gesture or on seeing an animation`() {
        // Every interaction type is rendered with buttons; this checks each one states its result in words.
        for (l in bundle.lessons) for (s in l.screens) {
            when (val i = s.interaction) {
                is ChoiceInteraction -> i.choices.forEach { assertTrue("${l.id}/${s.id}/${it.id}", it.consequence.length > 15) }
                is SliderInteraction -> i.bands.forEach { assertTrue("${l.id}/${s.id}", it.text.length > 15) }
                is SequenceInteraction -> i.steps.forEach { assertTrue("${l.id}/${s.id}", it.text.length > 15) }
                is RevealInteraction -> i.parts.forEach { assertTrue("${l.id}/${s.id}/${it.id}", it.text.length > 15) }
                is SortInteraction -> i.items.forEach { assertTrue("${l.id}/${s.id}/${it.id}", it.explanation.length > 15) }
                is LabInteraction, null -> {}
            }
            s.illustration?.let { assertTrue("${l.id}/${s.id} illustration description", it.description.length > 20) }
        }
    }

    @Test
    fun `the ledger lists every claim with resolvable sources`() {
        val md = ledgerMarkdown(bundle)
        assertTrue(!md.contains("MISSING "))
        assertEquals(bundle.lessons.sumOf { it.claims.size }, md.lines().count { it.startsWith("| ") && !it.startsWith("| Lesson") })
    }
}
