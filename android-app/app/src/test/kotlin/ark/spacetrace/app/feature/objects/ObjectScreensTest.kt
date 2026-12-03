package ark.spacetrace.app.feature.objects

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import ark.spacetrace.app.ArkApp
import ark.spacetrace.app.data.Settings
import ark.spacetrace.app.ui.theme.ArkTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Brief §13 app tests: "search, object details". The real screens on the JVM (Robolectric) with the
 * bundled demo catalogue, offline: a search finds the station and opens it, an object card states
 * type and status separately, and an unknown catalogue number is said plainly instead of crashing.
 */
@RunWith(RobolectricTestRunner::class)
class ObjectScreensTest {
    @get:Rule val compose = createComposeRule()

    private val app: ArkApp get() = ApplicationProvider.getApplicationContext()
    private val noCity = Settings(onboardingDone = true, cityId = null)

    private fun catalogueReady() = assertNotNull("bundled demo catalogue", runBlocking { app.container.catalog.load() })

    private fun waitForText(text: String, substring: Boolean = false) =
        compose.waitUntil(20_000) { compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }

    @Test fun searchFindsTheStationAndOpensIt() {
        catalogueReady()
        var opened: Long? = null
        compose.setContent { ArkTheme { SearchScreen(noCity, onBack = {}, onOpenObject = { opened = it }) } }
        compose.onNode(hasSetTextAction()).performTextInput("zarya")
        waitForText("ISS (ZARYA)")
        compose.onAllNodesWithText("ISS (ZARYA)")[0].performScrollTo().performClick()
        assertEquals(25544L, opened)
    }

    @Test fun aSearchWithNoMatchSaysCataloguesAreIncomplete() {
        catalogueReady()
        compose.setContent { ArkTheme { SearchScreen(noCity, onBack = {}, onOpenObject = {}) } }
        compose.onNode(hasSetTextAction()).performTextInput("no such thing xyz")
        waitForText("Nothing found")
        compose.onNodeWithText("Public catalogues do not list everything", substring = true).assertExists()
    }

    private val actions = ObjectActions({}, {}, {}, {}, {}, {})

    @Test fun objectCardShowsTypeAndStatusSeparately() {
        catalogueReady()
        compose.setContent { ArkTheme { ObjectScreen(24946L, noCity, actions) } }
        waitForText("IRIDIUM 33")
        compose.onNodeWithText("Type: Satellite").assertExists()
        compose.onNodeWithText("Status: Not working any more").assertExists()
        compose.onNodeWithText("It is Iridium 33, a communications satellite", substring = true).assertExists()
    }

    @Test fun unknownNumberIsSaidPlainly() {
        catalogueReady()
        compose.setContent { ArkTheme { ObjectScreen(123_456_789L, noCity, actions) } }
        waitForText("We could not find it")
    }
}
