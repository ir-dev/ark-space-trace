package ark.spacetrace.learning

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The brief's listed misconceptions, checked over the real lesson files (rules in [Misconceptions]). */
class MisconceptionTest {

    private val bundle = ContentBundle.loadDirectory(File(System.getProperty("ark.contentDir")))

    @Test
    fun `no lesson states a listed misconception as fact`() {
        val problems = Misconceptions.forbiddenProblems(bundle)
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test
    fun `each topic's lesson teaches the correct idea`() {
        val problems = Misconceptions.requiredProblems(bundle)
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }
}
