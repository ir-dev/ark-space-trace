package ark.spacetrace.app.feature.objects

import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.Eligibility
import ark.spacetrace.catalog.ObjectType
import ark.spacetrace.catalog.OpsStatus
import ark.spacetrace.orbit.IlluminatedInterval
import ark.spacetrace.orbit.Pass
import ark.spacetrace.orbit.PassPoint
import ark.spacetrace.orbit.PassVisibility
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The object card must never invent a purpose, an owner or a sighting (brief §5 OBJECT DETAILS).
 * These tests pin what each sentence is allowed to claim from the catalogue data it is given.
 */
class ObjectWordsTest {
    private fun obj(
        id: Long = 99_999L,
        type: ObjectType = ObjectType.PAYLOAD,
        status: OpsStatus = OpsStatus.OPERATIONAL,
        groups: List<String> = emptyList(),
        owner: String? = null,
        decay: String? = null,
    ) = CatalogObject(id = id, name = "TEST", type = type, opsStatus = status, owner = owner, decayDate = decay, groups = groups, eligibility = Eligibility.ELIGIBLE)

    @Test fun purposeComesOnlyFromGroupsOrTypeNeverFromTheName() {
        assertEquals(ObjectWords.NO_DETAIL, ObjectWords.purpose(obj()))
        assertTrue(ObjectWords.purpose(obj(groups = listOf("gps-ops"))).contains("GPS"))
        assertTrue(ObjectWords.purpose(obj(groups = listOf("weather"))).contains("weather"))
        assertTrue(ObjectWords.purpose(obj(type = ObjectType.DEBRIS, groups = listOf("iridium-33-debris"))).startsWith("It is a piece of debris"))
        // The satellite the pieces came from is in the same group, but it is not a piece of debris.
        assertFalse(ObjectWords.purpose(obj(type = ObjectType.PAYLOAD, groups = listOf("iridium-33-debris"))).contains("piece of debris"))
        assertTrue(ObjectWords.purpose(obj(type = ObjectType.ROCKET_BODY)).contains("rocket"))
        // The bright-objects list says nothing about purpose.
        assertEquals(ObjectWords.NO_DETAIL, ObjectWords.purpose(obj(groups = listOf("visual"))))
    }

    @Test fun stationsGroupDoesNotCallEveryMemberAStation() {
        // CelesTrak's "stations" group also holds visiting craft and small satellites sent out from stations.
        val member = ObjectWords.purpose(obj(groups = listOf("stations")))
        assertTrue(member.contains("may be"))
        assertTrue(ObjectWords.purpose(obj(id = ObjectWords.ISS_ID, groups = listOf("stations"))).contains("International Space Station"))
    }

    @Test fun unknownOwnerCodesStayAsCodes() {
        assertEquals("United States", ObjectWords.ownerName("US"))
        assertEquals("catalogue code XYZ", ObjectWords.ownerName("XYZ"))
        assertNull(ObjectWords.ownerName(" "))
        assertNull(ObjectWords.ownerName(null))
    }

    @Test fun datesThatAreNotDatesAreShownAsGiven() {
        assertEquals("sometime", ObjectWords.date("sometime"))
        assertNull(ObjectWords.date(""))
        assertTrue(ObjectWords.date("1998-11-20")!!.contains("1998"))
    }

    @Test fun cameDownOnlyForDecayedObjects() {
        assertNull(ObjectWords.cameDown(obj()))
        assertTrue(ObjectWords.cameDown(obj(status = OpsStatus.DECAYED))!!.contains("came back down"))
        assertTrue(ObjectWords.cameDown(obj(decay = "2024-05-01"))!!.contains("2024"))
    }

    @Test fun speedMatchesTheExploreCard() {
        // Explore shows "7.66 km every second (about 27,600 km/h)"; the details screen must show the same numbers.
        val kmS = 7.66
        assertEquals("${ObjectWords.fmt(kmS, 2)} km per second (about ${ObjectWords.grouped(27_600)} km per hour)", ObjectWords.speed(kmS))
        assertTrue(ark.spacetrace.app.feature.explore.ExploreWords.speed(kmS).contains(ObjectWords.grouped(27_600)))
    }

    @Test fun lessonLinksFollowWhatTheObjectIs() {
        assertEquals("satellite-navigation", ObjectWords.lessonFor(obj(groups = listOf("gps-ops"))).first)
        assertEquals("what-is-space-debris", ObjectWords.lessonFor(obj(type = ObjectType.DEBRIS)).first)
        assertEquals("the-space-station", ObjectWords.lessonFor(obj(id = ObjectWords.ISS_ID)).first)
    }

    // ------------------------------------------------------------------------------ passes

    private val t0 = Instant.parse("2026-12-03T18:00:00Z")
    private fun at(s: Long) = t0.plusSeconds(s)
    private fun point(s: Long, el: Double = 10.0) = PassPoint(at(s), 200.0, el, 1000.0)
    private fun pass(lit: List<IlluminatedInterval>, rise: Long? = 0, set: Long? = 600) = Pass(
        rise = rise?.let { point(it, 0.0) }, culmination = point(300, 45.0), set = set?.let { point(it, 0.0) },
        inProgressAtStart = rise == null, continuesPastWindow = set == null,
        sunlitIntervals = lit, visibleIntervals = emptyList(), visibility = PassVisibility.LIKELY_VISIBLE,
    )

    @Test fun sunlightSentenceCoversWholeNoneAndPart() {
        val utc = ZoneId.of("UTC")
        assertTrue(ObjectWords.sunlight(pass(emptyList()), t0, at(3600), utc).contains("shadow for the whole pass"))
        assertTrue(ObjectWords.sunlight(pass(listOf(IlluminatedInterval(at(0), at(600)))), t0, at(3600), utc).contains("sunlight for the whole pass"))
        val part = ObjectWords.sunlight(pass(listOf(IlluminatedInterval(at(0), at(240)))), t0, at(3600), utc)
        assertTrue(part.contains("in Earth's shadow the rest"))
        assertFalse(part.contains("whole pass"))
    }

    @Test fun durationIsUnknownForAPassCutByTheWindow() {
        assertEquals(10, ObjectWords.durationMinutes(pass(emptyList())))
        assertNull(ObjectWords.durationMinutes(pass(emptyList(), rise = null)))
        assertNull(ObjectWords.durationMinutes(pass(emptyList(), set = null)))
    }

    @Test fun onlyLikelyVisiblePassesAreCalledMightBeSeen() {
        for (v in PassVisibility.entries) {
            val tag = ObjectWords.passTag(v)
            assertEquals(v == PassVisibility.LIKELY_VISIBLE, tag == "Might be seen")
        }
    }

    @Test fun searchKindsSplitByProviderType() {
        val debris = obj(type = ObjectType.DEBRIS)
        assertTrue(SearchKind.DEBRIS.accepts(debris))
        assertFalse(SearchKind.SATELLITES.accepts(debris))
        assertTrue(SearchKind.ALL.accepts(obj(type = ObjectType.UNKNOWN)))
    }
}
