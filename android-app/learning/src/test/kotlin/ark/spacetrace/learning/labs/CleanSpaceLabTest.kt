package ark.spacetrace.learning.labs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanSpaceLabTest {

    private fun allOutcomes(): List<CleanSpaceOutcome> =
        OrbitRegion.values().flatMap { region -> DisposalChoice.values().map { CleanSpaceLab.outcome(region, it) } }

    private fun texts(o: CleanSpaceOutcome): List<String> =
        listOf(o.summary, o.howLongItStays, o.whereItEndsUp, o.suitable.english, o.describe()) + o.notes

    @Test
    fun presetsAreExactlyTheAgreedOnes() {
        assertEquals(
            linkedMapOf("default" to OrbitRegion.LEO_LOW, "leo-low" to OrbitRegion.LEO_LOW, "leo-high" to OrbitRegion.LEO_HIGH, "geo" to OrbitRegion.GEO),
            CleanSpaceLab.presets,
        )
        assertEquals(listOf("default", "leo-low", "leo-high", "geo"), CleanSpaceLab.presets.keys.toList())
        assertEquals(400.0, CleanSpaceLab.exampleAltitudeKm(OrbitRegion.LEO_LOW), 0.0)
        assertEquals(1200.0, CleanSpaceLab.exampleAltitudeKm(OrbitRegion.LEO_HIGH), 0.0)
        assertEquals(35_786.0, CleanSpaceLab.exampleAltitudeKm(OrbitRegion.GEO), 0.0)
    }

    @Test
    fun everyChoiceInEveryOrbitHasAnAnswer() {
        val all = allOutcomes()
        assertEquals(12, all.size)
        for (o in all) {
            assertEquals(o, CleanSpaceLab.outcome(o.region, o.choice))       // deterministic
            assertTrue(o.summary.isNotBlank())
            assertTrue(o.notes.isNotEmpty())
            assertTrue(o.sourceIds.isNotEmpty())
            assertEquals(o.summary, o.explain())
            assertEquals(CleanSpaceLab.naturalDecayBand(o.region), o.naturalDecayBand)
        }
    }

    @Test
    fun suitabilityFollowsTheSources() {
        fun s(region: OrbitRegion, choice: DisposalChoice) = CleanSpaceLab.outcome(region, choice).suitable
        // Low orbit: comes down by itself within several years; coming down sooner or under control is better.
        assertEquals(Suitability.POSSIBLE, s(OrbitRegion.LEO_LOW, DisposalChoice.LEAVE_IT))
        assertEquals(Suitability.GOOD_CHOICE, s(OrbitRegion.LEO_LOW, DisposalChoice.LOWER_IT_FOR_DRAG))
        assertEquals(Suitability.GOOD_CHOICE, s(OrbitRegion.LEO_LOW, DisposalChoice.CONTROLLED_REENTRY))
        assertEquals(Suitability.NOT_SUITABLE, s(OrbitRegion.LEO_LOW, DisposalChoice.GRAVEYARD_ORBIT))
        // Higher low orbit: left alone it stays 1,000 years or more.
        assertEquals(Suitability.NOT_SUITABLE, s(OrbitRegion.LEO_HIGH, DisposalChoice.LEAVE_IT))
        assertEquals(Suitability.GOOD_CHOICE, s(OrbitRegion.LEO_HIGH, DisposalChoice.LOWER_IT_FOR_DRAG))
        assertEquals(Suitability.GOOD_CHOICE, s(OrbitRegion.LEO_HIGH, DisposalChoice.CONTROLLED_REENTRY))
        assertEquals(Suitability.NOT_SUITABLE, s(OrbitRegion.LEO_HIGH, DisposalChoice.GRAVEYARD_ORBIT))
        // Geostationary: the graveyard orbit is the practice; drag does not work there.
        assertEquals(Suitability.NOT_SUITABLE, s(OrbitRegion.GEO, DisposalChoice.LEAVE_IT))
        assertEquals(Suitability.NOT_POSSIBLE_HERE, s(OrbitRegion.GEO, DisposalChoice.LOWER_IT_FOR_DRAG))
        assertEquals(Suitability.NOT_SUITABLE, s(OrbitRegion.GEO, DisposalChoice.CONTROLLED_REENTRY))
        assertEquals(Suitability.GOOD_CHOICE, s(OrbitRegion.GEO, DisposalChoice.GRAVEYARD_ORBIT))
        // The practices the sources describe are cited where they are called good.
        assertTrue(CleanSpaceLab.SRC_GEO_GRAVEYARD in CleanSpaceLab.outcome(OrbitRegion.GEO, DisposalChoice.GRAVEYARD_ORBIT).sourceIds)
        assertTrue(CleanSpaceLab.SRC_UN_GEO in CleanSpaceLab.outcome(OrbitRegion.GEO, DisposalChoice.GRAVEYARD_ORBIT).sourceIds)
        for (region in listOf(OrbitRegion.LEO_LOW, OrbitRegion.LEO_HIGH)) {
            assertTrue(CleanSpaceLab.SRC_NASA_REENTRY in CleanSpaceLab.outcome(region, DisposalChoice.LOWER_IT_FOR_DRAG).sourceIds)
            assertTrue(CleanSpaceLab.SRC_NASA_REENTRY in CleanSpaceLab.outcome(region, DisposalChoice.CONTROLLED_REENTRY).sourceIds)
            assertTrue(CleanSpaceLab.SRC_UN_LEO in CleanSpaceLab.outcome(region, DisposalChoice.CONTROLLED_REENTRY).sourceIds)
        }
    }

    @Test
    fun everySourceIsCompleteAndEveryCitationResolves() {
        val sources = CleanSpaceLab.sources
        assertEquals(sources.size, sources.map { it.id }.toSet().size)
        for (s in sources) {
            assertTrue(s.id, s.url.startsWith("https://"))
            assertTrue(s.id, s.title.isNotBlank() && s.publisher.isNotBlank() && s.supports.isNotBlank())
            assertTrue(s.id, s.quote.length > 40)
            assertEquals("2026-12-02", s.readOn)
        }
        val ids = sources.map { it.id }.toSet()
        val used = HashSet<String>()
        for (o in allOutcomes()) for (id in o.sourceIds) { assertTrue("unknown source $id", id in ids); used += id }
        for (band in CleanSpaceLab.decayBands) { assertTrue(band.sourceId in ids); used += band.sourceId }
        assertEquals("every listed source is used", ids, used)
        // NASA, ESA and the UN are all represented.
        assertTrue(sources.any { it.url.startsWith("https://orbitaldebris.jsc.nasa.gov/") })
        assertTrue(sources.any { it.url.startsWith("https://www.esa.int/") })
        assertTrue(sources.any { it.url.startsWith("https://www.unoosa.org/") })
    }

    @Test
    fun decayBandsUseTheSourcesOwnWords() {
        val quote = CleanSpaceLab.sources.first { it.id == CleanSpaceLab.SRC_LIFETIME }.quote
        assertEquals(listOf("several years", "centuries", "1,000 years or more"), CleanSpaceLab.decayBands.map { it.staysUp })
        for (band in CleanSpaceLab.decayBands) assertTrue(band.staysUp, quote.contains(band.staysUp))
        assertTrue(quote.contains("below 373 miles (600 kilometers) normally falls back to Earth within several years"))
        assertTrue(quote.contains("497 miles (800 kilometers), orbital decay often takes centuries"))
        assertTrue(quote.contains("Above 621 miles (1,000 kilometers), orbital debris normally continues orbiting Earth for 1,000 years or more"))
        // 400 km is under 600 km; 1200 km and 35 786 km are above 1,000 km.
        assertTrue(CleanSpaceLab.exampleAltitudeKm(OrbitRegion.LEO_LOW) < 600.0)
        assertEquals("several years", CleanSpaceLab.naturalDecayBand(OrbitRegion.LEO_LOW))
        for (region in listOf(OrbitRegion.LEO_HIGH, OrbitRegion.GEO)) {
            assertTrue(CleanSpaceLab.exampleAltitudeKm(region) > 1000.0)
            assertEquals("1,000 years or more", CleanSpaceLab.naturalDecayBand(region))
        }
    }

    @Test
    fun textsAreShortAndKind() {
        for (o in allOutcomes()) for (text in texts(o)) assertChildFriendly(text)
        for (line in CleanSpaceLab.limits) assertChildFriendly(line)
    }

    @Test
    fun neverSaysEverythingBurnsUp() {
        val forbidden = listOf(
            Regex("everything burns"), Regex("burns? up completely"), Regex("completely burns?"), Regex("all of it burns"),
            Regex("burns? up entirely"), Regex("nothing (is left|reaches|survives)"), Regex("burns? away"), Regex("harmless"),
        )
        val everything = allOutcomes().flatMap { texts(it) } + CleanSpaceLab.limits
        for (text in everything) for (pattern in forbidden) {
            assertFalse("\"$text\" matches ${pattern.pattern}", pattern.containsMatchIn(text.lowercase()))
        }
        // Wherever the satellite comes back to Earth, the lab says that some parts can survive.
        val comesDown = allOutcomes().filter {
            it.region != OrbitRegion.GEO && it.choice != DisposalChoice.GRAVEYARD_ORBIT &&
                !(it.region == OrbitRegion.LEO_HIGH && it.choice == DisposalChoice.LEAVE_IT)
        }
        assertEquals(5, comesDown.size)
        for (o in comesDown) {
            assertTrue("${o.region}/${o.choice}", o.notes.any { it.contains("some strong parts can reach the ground or sea") })
            assertTrue(o.sourceIds.contains(CleanSpaceLab.SRC_REENTRY_RISK) || o.sourceIds.contains(CleanSpaceLab.SRC_ESA_REENTRY))
        }
        assertTrue(CleanSpaceLab.limits.any { it.contains("Some strong parts can reach the ground or sea") })
    }

    @Test
    fun noNumbersAreInvented() {
        // Every number in a child-facing text must appear in a quote of a source that outcome cites.
        val number = Regex("\\d[\\d,]*")
        for (o in allOutcomes()) {
            val quoted = CleanSpaceLab.sources.filter { it.id in o.sourceIds }
                .flatMap { s -> number.findAll(s.quote).map { it.value.trimEnd(',') } }.toSet()
            for (text in texts(o)) for (match in number.findAll(text)) {
                val value = match.value.trimEnd(',')
                assertTrue("${o.region}/${o.choice}: number $value in \"$text\" is not in a cited quote", value in quoted)
            }
        }
        // Time words come from the sources too: only the bands NASA uses appear.
        val timeWords = Regex("\\b(decades?|centur(y|ies)|months?|weeks?|days?|hours?|millions?|thousands?)\\b")
        for (o in allOutcomes()) for (text in texts(o)) assertFalse(text, timeWords.containsMatchIn(text.lowercase()))
    }

    @Test
    fun itIsAThinkingActivityWithNoScoresAndNoInstructionsForRealObjects() {
        val limits = CleanSpaceLab.limits.joinToString(" ")
        assertTrue(limits.contains("does not move, steer or remove any real object"))
        assertTrue(limits.contains("ideas, not instructions"))
        assertTrue(limits.contains("no scores"))
        assertTrue(limits.contains("not predictions for any real object"))
        val competitive = Regex("\\b(score[ds]?|points?|win|winner|won|best|worst|level up|high score|beat)\\b")
        for (o in allOutcomes()) for (text in texts(o)) assertFalse(text, competitive.containsMatchIn(text.lowercase()))
        // Nothing reads like a procedure: no burn sizes, speeds, dates or step lists.
        val operational = Regex("(delta-?v|m/s|km/s|step \\d|first,|then fire|burn for)")
        for (o in allOutcomes()) for (text in texts(o)) assertFalse(text, operational.containsMatchIn(text.lowercase()))
    }
}
