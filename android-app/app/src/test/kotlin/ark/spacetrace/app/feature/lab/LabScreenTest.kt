package ark.spacetrace.app.feature.lab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import ark.spacetrace.app.ArkApp
import ark.spacetrace.app.testing.closeJournalAfter
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.feature.journal.EntryKind
import ark.spacetrace.app.ui.theme.ArkTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The labs on the JVM (Robolectric) with the app's real journal database: every lab says it is a
 * simplified model and offers its lesson; the "Lab scientist" journal entry is written once, on
 * the first thing the child does (not on opening); an unknown lab id gets a friendly way back.
 */
@RunWith(RobolectricTestRunner::class)
class LabScreenTest {
    private val compose = createComposeRule()
    @get:Rule val rules = closeJournalAfter(compose)

    private val app: ArkApp get() = ApplicationProvider.getApplicationContext()
    private val dao get() = app.container.journalDb.dao()
    private val settings = Settings(onboardingDone = true)

    @Before fun clear() = runBlocking { dao.clearEntries() }

    private fun labEntries() = runBlocking { dao.entries().first().filter { it.kind == EntryKind.LAB_TRIED } }

    @Test fun everyLabSaysItIsAModelAndLinksItsLesson() {
        var labId by mutableStateOf("orbit")
        var opened: String? = null
        compose.setContent { ArkTheme { LabScreen(labId, null, settings, onBack = {}, onLesson = { opened = it }) } }
        for ((id, lesson) in LabLessons.byLab) {
            labId = id
            compose.waitForIdle()
            compose.onNodeWithText("Simplified model, not a real satellite").assertExists()
            compose.onNodeWithText("What this model leaves out").assertExists()
            compose.onNodeWithText("Open the lesson", substring = true).performScrollTo().performClick()
            assertEquals(id, lesson.first, opened)
        }
    }

    @Test fun theJournalEntryIsWrittenOnceOnTheFirstAction() {
        compose.setContent { ArkTheme { LabScreen("power", null, settings, onBack = {}, onLesson = {}) } }
        compose.waitForIdle()
        assertEquals("opening alone is not trying", 0, labEntries().size)

        compose.onNodeWithText("Move into shadow").performScrollTo().performClick()
        compose.waitUntil(10_000) { labEntries().size == 1 }
        compose.onNodeWithText("Move into sunlight").performScrollTo().performClick()
        compose.onNodeWithText("Move into shadow").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("power", labEntries().single().labId)
    }

    @Test fun anUnknownLabGivesAWayBack() {
        var back = false
        compose.setContent { ArkTheme { LabScreen("no-such-lab", null, settings, onBack = { back = true }, onLesson = {}) } }
        compose.onNodeWithText("We could not find that lab").assertExists()
        compose.onAllNodesWithText("Go back")[0].performScrollTo().performClick()
        assertEquals(true, back)
    }
}
