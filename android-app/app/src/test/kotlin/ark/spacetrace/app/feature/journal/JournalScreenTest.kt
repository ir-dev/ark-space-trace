package ark.spacetrace.app.feature.journal

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import ark.spacetrace.app.ArkApp
import ark.spacetrace.app.testing.closeJournalAfter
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
 * Brief §13 app tests: "journal deletion". Runs the real journal screen on the JVM (Robolectric)
 * against the app's real Room database: deleting asks first, "Keep it" keeps the entry, and
 * "Delete" removes exactly the one entry and leaves the others.
 */
@RunWith(RobolectricTestRunner::class)
class JournalScreenTest {
    private val compose = createComposeRule()
    @get:Rule val rules = closeJournalAfter(compose)

    private val app: ArkApp get() = ApplicationProvider.getApplicationContext()
    private val dao get() = app.container.journalDb.dao()

    @Before fun seed() = runBlocking {
        dao.clearEntries(); dao.clearFavourites(); dao.clearProgress()
        dao.insert(JournalEntry(createdAtMillis = 2_000, kind = EntryKind.OBJECT, status = ObservationStatus.EXPLORED, objectId = 25544, objectName = "ISS (ZARYA)"))
        dao.insert(JournalEntry(createdAtMillis = 1_000, kind = EntryKind.LAB_TRIED, labId = "orbit"))
        Unit
    }


    private val noActions = JournalActions({}, {}, {}, {}, {}, {})

    @Test fun deletingAsksFirstAndRemovesOnlyThatEntry() {
        compose.setContent { ArkTheme { JournalScreen(noActions) } }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("ISS (ZARYA)").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Tried the Orbit lab").assertExists()

        // The first card is the newest entry, the ISS.
        compose.onAllNodesWithText("Delete")[0].performScrollTo().performClick()
        compose.onNodeWithText("Delete this entry?").assertExists()
        compose.onNodeWithText("Keep it").performClick()
        compose.waitForIdle()
        assertEquals(2, runBlocking { dao.entries().first().size })

        compose.onAllNodesWithText("Delete")[0].performScrollTo().performClick()
        compose.onNode(hasText("Delete") and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(10_000) { runBlocking { dao.entries().first().size } == 1 }
        val left = runBlocking { dao.entries().first() }
        assertEquals(EntryKind.LAB_TRIED, left.single().kind)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("ISS (ZARYA)").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Tried the Orbit lab").assertExists()
    }

    @Test fun aNoteIsSavedOnTheEntry() {
        compose.setContent { ArkTheme { JournalScreen(noActions) } }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("ISS (ZARYA)").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("Write a note")[0].performScrollTo().performClick()
        compose.onNodeWithText("What did you notice?").performScrollTo()
        compose.onNode(hasText("What did you notice?")).let { field ->
            field.performClick()
            field.performTextInput("It moved fast")
        }
        compose.onNodeWithText("Save note").performScrollTo().performClick()
        compose.waitUntil(10_000) { runBlocking { dao.entries().first().firstOrNull { it.objectId == 25544L }?.note } == "It moved fast" }
    }
}
