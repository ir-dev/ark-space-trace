package ark.spacetrace.learning.labs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words shown next to every lab: explanation texts and the "what this leaves out" lists. */
class LabTextTest {

    private val allLimits: Map<String, List<String>> = linkedMapOf(
        "orbit" to OrbitLab.limits,
        "power" to PowerLab.limits,
        "signal" to SignalLab.limits,
        "navigation" to NavigationLab.limits,
        "distance" to DistanceLab.limits,
        "clean-space" to CleanSpaceLab.limits,
    )

    @Test
    fun everyLabSaysWhatItLeavesOutInShortKindSentences() {
        for ((lab, limits) in allLimits) {
            assertTrue("$lab needs several limits", limits.size >= 5)
            assertEquals("$lab repeats a limit", limits.size, limits.toSet().size)
            for (line in limits) assertChildFriendly(line)
        }
    }

    private fun assertMentions(lab: String, vararg phrases: String) {
        val text = allLimits.getValue(lab).joinToString(" ").lowercase()
        for (phrase in phrases) assertTrue("$lab limits should mention \"$phrase\"", text.contains(phrase.lowercase()))
    }

    @Test
    fun limitsCoverTheAgreedTopics() {
        // atmosphere, Earth's rotation, other perturbations, manoeuvres, rockets, point-mass Earth
        assertMentions("orbit", "no air", "does not spin", "squashed", "moon and sun", "no engines", "no rocket", "one point")
        // cylindrical shadow, no penumbra, constant panel output, battery efficiency, accelerated time,
        // a conceptual satellite, not all spacecraft use solar power
        assertMentions("power", "simple tube", "no half-shadow", "same power", "point", "hot", "old", "battery is perfect",
            "speeded up", "conceptual satellite, not a real one", "not all spacecraft use solar power")
        // 2D slice, no antenna patterns, no atmosphere/weather, elevation mask, radio at light speed, not visible light
        assertMentions("signal", "flat slice", "antennas are not modelled", "no air or weather",
            "as soon as the straight line clears earth", "a little higher", "radio, not visible light", "speed of light")
        // flat 2D map; 3D moving satellites; travel time × speed of light; four satellites + clock; atmosphere; not a receiver
        assertMentions("navigation", "flat, simplified map", "three dimensions", "move fast", "speed of light",
            "at least four satellites", "clock", "atmosphere", "not how a real receiver is built")
        // spherical Earth, flat horizon, scale statement, city centre is approximate
        assertMentions("distance", "perfect ball", "horizon is flat", "not to scale", "city centre is only approximate")
        assertMentions("clean-space", "real object", "not instructions", "three example orbits", "no scores")
    }

    @Test
    fun everyExplanationKeyHasShortKindDefaultText() {
        val keys: List<LabExplanation> = OrbitExplanation.values().toList<LabExplanation>() +
            PowerExplanation.values() + PowerOutcome.values() + SignalExplanation.values() +
            NoFixReason.values() + FixExplanation.values() + DistanceExplanation.values() + Suitability.values()
        assertEquals(keys.size, keys.map { it.english }.toSet().size)
        for (key in keys) assertChildFriendly(key.english)
    }

    @Test
    fun everyOrbitExplanationCanActuallyHappen() {
        val seen = HashSet<OrbitExplanation>()
        val inputs = listOf(
            OrbitLabInput(0.0, 1.0), OrbitLabInput(400.0, 0.0), OrbitLabInput(400.0, 6.0),
            OrbitLabInput(400.0, OrbitLab.circularSpeedKmS(400.0)), OrbitLabInput(400.0, 7.6), OrbitLabInput(400.0, 8.5),
            OrbitLabInput(400.0, OrbitLab.escapeSpeedKmS(400.0)), OrbitLabInput(400.0, 11.5),
        )
        for (input in inputs) seen += OrbitLab.simulate(input).explanation
        assertEquals(OrbitExplanation.values().toSet(), seen)
    }

    @Test
    fun constantsAreTheAgreedOnes() {
        assertEquals(6371.0, LabConstants.EARTH_RADIUS_KM, 0.0)
        assertEquals(398600.4418, LabConstants.EARTH_MU_KM3_S2, 0.0)
        assertEquals(299_792.458, LabConstants.SPEED_OF_LIGHT_KM_S, 0.0)
    }
}
