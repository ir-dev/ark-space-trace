package ark.spacetrace.app.feature.journal

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The journal must keep a prediction a prediction (brief §5 JOURNAL): the family chooses its own
 * status, the app never turns an entry into a "predicted pass", and each entry says what it was
 * based on. Badges come only from what is recorded.
 */
class JournalRulesTest {
    private fun entry(kind: EntryKind = EntryKind.OBJECT, status: ObservationStatus? = ObservationStatus.EXPLORED, predicted: Long? = 1_000L) =
        JournalEntry(id = 1, createdAtMillis = 0, kind = kind, status = status, objectId = 25544, objectName = "ISS", cityName = "London", predictedAtMillis = predicted, demoData = true)

    @Test fun anExploredEntryCannotBecomeAPredictedPass() {
        val choices = statusChoices(entry())
        assertFalse(ObservationStatus.PREDICTED_PASS in choices)
        assertTrue(ObservationStatus.THINK_I_SAW in choices && ObservationStatus.OBSERVED_TOGETHER in choices)
    }

    @Test fun aSavedPassCanKeepItsStatus() {
        assertTrue(ObservationStatus.PREDICTED_PASS in statusChoices(entry(status = ObservationStatus.PREDICTED_PASS)))
    }

    @Test fun learningEntriesHaveNoObservationStatus() {
        assertTrue(statusChoices(entry(kind = EntryKind.LESSON_COMPLETED, status = null)).isEmpty())
    }

    @Test fun contextSaysCityDemoAndWhichClock() {
        val lines = contextLines(entry(status = ObservationStatus.PREDICTED_PASS), ZoneId.of("UTC"))
        assertTrue(lines.any { it.contains("London") && it.contains("approximate") })
        assertTrue(lines.any { it.startsWith("Predicted to pass highest") && it.contains("phone's clock") })
        assertTrue(lines.any { it.contains("demo data") })
        // A non-pass entry never claims a pass.
        assertFalse(contextLines(entry(), ZoneId.of("UTC")).any { it.contains("pass") })
    }

    @Test fun titlesWorkWithoutTheLessonBundle() {
        assertEquals("ISS", entryTitle(entry(), null))
        assertEquals("Finished \"what-is-a-satellite\"", entryTitle(JournalEntry(createdAtMillis = 0, kind = EntryKind.LESSON_COMPLETED, lessonId = "what-is-a-satellite"), null))
        assertEquals("Tried the Orbit lab", entryTitle(JournalEntry(createdAtMillis = 0, kind = EntryKind.LAB_TRIED, labId = "orbit"), null))
    }

    @Test fun summaryNeverShamesAnEmptyStart() {
        assertEquals("You have started your journal. Keep exploring!", summaryLine(0, 0, 18, 0))
        assertEquals("You have finished 2 of 18 lessons, saved 1 thing from space and tried 3 labs. Good exploring!", summaryLine(1, 2, 18, 3))
    }

    @Test fun badgesComeFromRecordsOnly() {
        val none = Badges.compute(emptyList(), emptyList(), emptyList(), 18)
        assertTrue(none.none { it.earned })
        val lab = Badges.compute(listOf(JournalEntry(createdAtMillis = 0, kind = EntryKind.LAB_TRIED, labId = "orbit")), emptyList(), emptyList(), 18)
        assertEquals(listOf("lab-scientist"), lab.filter { it.earned }.map { it.id })
    }
}
