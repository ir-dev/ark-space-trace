package ark.spacetrace.app.testing

import androidx.test.core.app.ApplicationProvider
import ark.spacetrace.app.ArkApp
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule

/**
 * Wraps a Compose test rule so the app's journal database is closed only AFTER the screen under
 * test has been disposed. Closing it in `@After` instead runs before the Compose rule tears the
 * screen down, and a journal query still collecting at that moment fails with "connection pool has
 * been closed" (seen once in JournalScreenTest).
 */
fun closeJournalAfter(compose: TestRule): RuleChain = RuleChain
    .outerRule(object : ExternalResource() {
        override fun after() {
            ApplicationProvider.getApplicationContext<ArkApp>().container.journalDb.close()
        }
    })
    .around(compose)
