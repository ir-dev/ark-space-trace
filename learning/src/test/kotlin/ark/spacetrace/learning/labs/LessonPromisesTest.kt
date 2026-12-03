package ark.spacetrace.learning.labs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the lessons tell a child the labs will do (lessons 03, 07, 08, 09, 14 and 16 in
 * `content/lessons`). Each test quotes the promise it holds the lab to.
 */
class LessonPromisesTest {

    // ---- Lesson 03, orbit lab --------------------------------------------------------------

    /** "The lab tells you in words what happens to the satellite." Presets named too-slow, just-right, escape. */
    @Test
    fun orbitPresetsBehaveAsTheirNamesSay() {
        val tooSlow = OrbitLab.simulate(OrbitLab.presets.getValue("too-slow"))
        assertEquals(OrbitOutcome.HITS_EARTH, tooSlow.outcome)
        assertTrue(tooSlow.minutesUntilImpact!! > 0.0)
        assertTrue(tooSlow.explain().contains("ground"))

        val justRight = OrbitLab.simulate(OrbitLab.presets.getValue("just-right"))
        assertEquals(OrbitOutcome.ORBIT, justRight.outcome)
        assertEquals(OrbitExplanation.NEARLY_CIRCULAR_ORBIT, justRight.explanation)
        assertEquals(justRight.perigeeAltitudeKm!!, justRight.apogeeAltitudeKm!!, 1e-9)   // a circle
        assertTrue(justRight.explain().contains("orbit"))

        val escape = OrbitLab.simulate(OrbitLab.presets.getValue("escape"))
        assertEquals(OrbitOutcome.ESCAPE, escape.outcome)
        assertTrue(escape.path.last().radius() > 5.0 * escape.path.first().radius())
        assertTrue(escape.explain().contains("does not return"))

        // The lesson opens the lab on "default", beside a picture of a satellite circling Earth.
        assertEquals(OrbitOutcome.ORBIT, OrbitLab.simulate(OrbitLab.presets.getValue("default")).outcome)
        for (input in OrbitLab.presets.values) assertChildFriendly(OrbitLab.simulate(input).explain())
    }

    /**
     * "Try starting very high with only a little sideways speed. The satellite still falls back to
     * Earth. Then keep the height and add sideways speed until it goes all the way around. With
     * even more speed, it escapes into space."
     */
    @Test
    fun orbitLabGoesFromFallingBackToOrbitToEscapeAsSpeedIsAdded() {
        // Very high, a little sideways speed: still falls back.
        for (h in listOf(20_000.0, 35_786.0, 40_000.0)) {
            assertEquals("h=$h", OrbitOutcome.HITS_EARTH, OrbitLab.simulate(OrbitLabInput(h, 1.0)).outcome)
        }
        // At every height the buttons can reach, adding speed walks through the three outcomes in
        // order, and all three can be reached within the speed range.
        var h = OrbitLab.altitudeRangeKm.start
        while (h <= OrbitLab.altitudeRangeKm.endInclusive) {
            val seen = ArrayList<OrbitOutcome>()
            var v = OrbitLab.speedRangeKmS.start
            while (v <= OrbitLab.speedRangeKmS.endInclusive + 1e-9) {
                val outcome = OrbitLab.simulate(OrbitLabInput(h, v), 16).outcome
                if (seen.isEmpty() || seen.last() != outcome) seen += outcome
                v += 0.05
            }
            assertEquals("h=$h", listOf(OrbitOutcome.HITS_EARTH, OrbitOutcome.ORBIT, OrbitOutcome.ESCAPE), seen)
            h += 1000.0
        }
    }

    // ---- Lesson 07, power lab --------------------------------------------------------------

    /**
     * "Move the satellite into sunlight or into shadow with the buttons. The lab tells you in words
     * how much power the arrays make and how full the battery is."
     */
    @Test
    fun powerLabSaysInWordsHowMuchPowerTheArraysMakeAndHowFullTheBatteryIs() {
        val samples = PowerLab.simulate(PowerLab.presets.getValue("default"))
        assertEquals(
            "The satellite is in sunlight. The solar arrays make 100 watts. The satellite uses 60 watts. The battery is 80 percent full.",
            samples.first().describe(),
        )
        // "Move into shadow": jump to the start of the next eclipse.
        val shadow = PowerLab.indexOfNext(samples, 0, sunlit = false)
        assertNotNull(shadow)
        assertFalse(samples[shadow!!].sunlit)
        assertTrue(samples[shadow - 1].sunlit)
        assertEquals(
            "The satellite is in Earth's shadow. The solar arrays make 0 watts. The satellite uses 60 watts. The battery is 100 percent full.",
            samples[shadow].describe(),
        )
        // "Move into sunlight": jump to the next sunrise. The battery has gone down in the dark.
        val sunrise = PowerLab.indexOfNext(samples, shadow, sunlit = true)
        assertNotNull(sunrise)
        assertTrue(samples[sunrise!!].sunlit)
        assertFalse(samples[sunrise - 1].sunlit)
        assertTrue(samples[sunrise].batteryFraction < 0.35)
        assertTrue(samples[sunrise].describe().contains("The solar arrays make 100 watts."))
        // Pressing "into sunlight" while in sunlight goes on to the next sunrise, not nowhere.
        val nextSunrise = PowerLab.indexOfNext(samples, sunrise, sunlit = true)
        assertTrue(nextSunrise!! > sunrise)
        assertFalse(samples[nextSunrise - 1].sunlit)
        // Three orbits hold three eclipses; after the last sunrise there is no fourth.
        var count = 0
        var at: Int? = 0
        while (true) { at = PowerLab.indexOfNext(samples, at!!, sunlit = false) ?: break; count++ }
        assertEquals(3, count)
        assertNull(PowerLab.indexOfNext(emptyList(), 0, sunlit = true))
        assertNull(PowerLab.indexOfNext(samples, samples.lastIndex, sunlit = false))
        PowerLab.indexOfNext(samples, -5, sunlit = true); PowerLab.indexOfNext(samples, Int.MAX_VALUE, sunlit = true)

        for (s in samples) {
            assertChildFriendly(s.describe())
            assertTrue(s.describe().contains("percent full"))
            assertTrue(s.describe().contains("watt"))
        }
        // The lessons call them solar arrays, and so does every sentence of the lab.
        for (key in PowerExplanation.values()) assertFalse(key.english, key.english.contains("panel"))
        for (key in PowerOutcome.values()) assertFalse(key.english, key.english.contains("panel"))
    }

    /**
     * "An eclipse does not switch the satellite off ... the batteries last through the shadow. Try
     * the power lab, then try the long-eclipse and small-battery examples."
     */
    @Test
    fun powerPresetsBehaveAsTheirNamesSay() {
        // default: the batteries last through every shadow.
        val default = PowerLab.simulate(PowerLab.presets.getValue("default"))
        assertTrue(default.any { !it.sunlit })
        assertTrue(default.all { it.loadMet })
        assertTrue(default.filter { !it.sunlit }.all { it.state == BatteryState.DISCHARGING && it.batteryWh > 0.0 })

        // long-eclipse: each trip through the shadow lasts much longer than in the default.
        val defaultSummary = PowerLab.summary(PowerLab.presets.getValue("default"))
        val long = PowerLab.summary(PowerLab.presets.getValue("long-eclipse"))
        assertTrue(long.eclipseMinutesPerOrbit > 60.0)
        assertTrue(long.eclipseMinutesPerOrbit > 1.9 * defaultSummary.eclipseMinutesPerOrbit)
        val longRun = PowerLab.simulate(PowerLab.presets.getValue("long-eclipse"))
        assertTrue(longRun.any { !it.sunlit })
        // Longest unbroken run of shadow samples, in minutes, really is about 69.
        var longest = 0.0
        var start: Double? = null
        for (s in longRun) {
            if (!s.sunlit) { if (start == null) start = s.minute; longest = maxOf(longest, s.minute - start) } else start = null
        }
        assertEquals(69.3, longest, 1.0)
        assertTrue(longRun.all { it.loadMet })           // with its bigger battery it still copes

        // small-battery: the battery is too small and runs empty in the shadow.
        val small = PowerLab.simulate(PowerLab.presets.getValue("small-battery"))
        assertTrue(small.any { !it.sunlit && it.state == BatteryState.EMPTY && !it.loadMet })
        assertTrue(small.filter { it.sunlit }.all { it.loadMet })
        assertEquals(PowerOutcome.RAN_EMPTY_BATTERY_TOO_SMALL, PowerLab.summary(PowerLab.presets.getValue("small-battery")).outcome)
        assertTrue(PowerLab.presets.getValue("small-battery").batteryCapacityWh < PowerLab.presets.getValue("default").batteryCapacityWh)
        val emptyMoment = small.first { it.state == BatteryState.EMPTY }
        assertTrue(emptyMoment.describe().endsWith("The battery is 0 percent full."))
    }

    // ---- Lesson 08, signal lab -------------------------------------------------------------

    /**
     * "Use the buttons to move the satellite and to switch the relay on or off. The lab tells you
     * in words whether the link is clear or blocked." "Try the blocked and relay examples too."
     */
    @Test
    fun signalPresetsBehaveAsTheirNamesSayAndTheWordsSayClearOrBlocked() {
        val default = SignalLab.evaluate(SignalLab.presets.getValue("default"))
        assertEquals(LinkPath.DIRECT, default.path)
        assertTrue(default.explain().contains("clear"))

        val blockedState = SignalLab.presets.getValue("blocked")
        val blocked = SignalLab.evaluate(blockedState)
        assertEquals(LinkPath.BLOCKED, blocked.path)
        assertFalse(blockedState.relayEnabled)
        assertTrue(blocked.explain().contains("blocked"))
        assertTrue(blocked.explain().contains("Earth is in the way"))

        val relayState = SignalLab.presets.getValue("relay")
        val relay = SignalLab.evaluate(relayState)
        assertEquals(LinkPath.VIA_RELAY, relay.path)
        assertTrue(relayState.relayEnabled)
        assertTrue(relay.explain().contains("relay"))

        // The relay switch is the only difference between the two examples.
        assertEquals(relayState, blockedState.copy(relayEnabled = true))
        assertEquals(LinkPath.VIA_RELAY, SignalLab.evaluate(blockedState.copy(relayEnabled = true)).path)
        assertEquals(LinkPath.BLOCKED, SignalLab.evaluate(relayState.copy(relayEnabled = false)).path)
        // In the default picture the relay is not needed, on or off.
        assertEquals(LinkPath.DIRECT, SignalLab.evaluate(SignalLab.presets.getValue("default").copy(relayEnabled = true)).path)

        for (key in SignalExplanation.values()) {
            val says = key.english.contains("clear") || key.english.contains("blocked")
            assertTrue("${key.name} should say clear or blocked", says)
        }
    }

    /** "The signal lab shows only straight-line blocking by Earth." (lesson 08, claim 6) */
    @Test
    fun movingTheSatelliteRoundEarthBlocksTheLinkExactlyWhenEarthIsInTheWay() {
        val start = SignalLab.presets.getValue("default")
        var clear = 0
        var blocked = 0
        var viaRelay = 0
        for (step in 0 until 72) {                      // 5° per button press, all the way round
            val state = start.copy(satelliteAngleDeg = step * 5.0)
            val result = SignalLab.evaluate(state)
            // Pure line of sight: clear exactly when the satellite is on or above the horizon.
            assertEquals(result.satelliteElevationDeg >= 0.0, result.path == LinkPath.DIRECT)
            if (result.path == LinkPath.DIRECT) clear++ else blocked++
            assertTrue(result.explanation == SignalExplanation.DIRECT_LINK || result.explanation == SignalExplanation.BLOCKED_BY_EARTH)
            if (SignalLab.evaluate(state.copy(relayEnabled = true)).path == LinkPath.VIA_RELAY) viaRelay++
        }
        assertEquals(9, clear)                          // within 23° either side of the station: 0°, ±5° … ±20°
        assertEquals(63, blocked)
        // The relay rescues a good share of the blocked places, but not the far side it cannot see.
        assertTrue(viaRelay in 25..40)
    }

    // ---- Lesson 09, navigation lab ---------------------------------------------------------

    /**
     * "Use the buttons to add or remove distance circles. The lab tells you in words how many
     * places fit all the circles." "One range puts you somewhere on a circle ... Two circles usually
     * cross at two places. A third circle picks one of them."
     */
    @Test
    fun navigationLabSaysHowManyPlacesFitAsCirclesAreAddedAndRemoved() {
        val (beacons, receiver) = NavigationLab.presets.getValue("default")
        assertEquals(4, beacons.size)
        fun withCircles(k: Int) = NavigationLab.fix(beacons, NavigationLab.ranges(beacons.take(k), receiver))

        val none = withCircles(0)
        assertEquals(NoFixReason.NO_MEASUREMENTS, (none as FixResult.NoIntersection).key)
        assertTrue(none.explain().contains("every place still fits"))

        val one = withCircles(1)
        assertTrue(one is FixResult.Ring)
        assertTrue(one.explain().contains("circle") && one.explain().contains("many"))

        val two = withCircles(2)
        assertTrue(two is FixResult.TwoPoints)
        assertTrue(two.explain().contains("two places fit"))
        assertTrue(two.explain().contains("third circle would pick one"))

        val three = withCircles(3) as FixResult.OnePoint
        assertTrue(three.explain().contains("one place"))
        assertEquals(receiver.x, three.p.x, 1e-9); assertEquals(receiver.y, three.p.y, 1e-9)
        // The third circle picks one of the two places the first two allowed.
        two as FixResult.TwoPoints
        assertTrue(minOf(dist(two.a, three.p), dist(two.b, three.p)) < 1e-9)

        val four = withCircles(4) as FixResult.OnePoint
        assertEquals(three.p.x, four.p.x, 1e-9); assertEquals(three.p.y, four.p.y, 1e-9)
        assertEquals(FixExplanation.ONE_POINT, four.explanation)

        // Removing circles walks back the same way.
        assertTrue(withCircles(2) is FixResult.TwoPoints)
        assertTrue(withCircles(1) is FixResult.Ring)
        // The named examples.
        val twoPreset = NavigationLab.presets.getValue("two-circles")
        assertTrue(NavigationLab.fix(twoPreset.first, NavigationLab.ranges(twoPreset.first, twoPreset.second)) is FixResult.TwoPoints)
        val threePreset = NavigationLab.presets.getValue("three-circles")
        assertTrue(NavigationLab.fix(threePreset.first, NavigationLab.ranges(threePreset.first, threePreset.second)) is FixResult.OnePoint)
        // The words say "circle", as the lesson does.
        for (key in FixExplanation.values()) assertTrue(key.english, key.english.contains("circle"))
    }

    // ---- Lesson 14, distance lab -----------------------------------------------------------

    /**
     * "Move the observing point with the buttons or the slider. The lab tells you the altitude and
     * the distance in kilometres after each move." "See its altitude stay the same while its
     * distance changes."
     */
    @Test
    fun distanceLabReportsAltitudeAndDistanceInKilometresAfterEveryMove() {
        val start = DistanceLab.presets.getValue("default")
        assertEquals(
            "The satellite is 400 km above the ground. It is 1105 km from the observing point.",
            DistanceLab.evaluate(start).describe(),
        )
        assertEquals(
            "The satellite is 400 km above the ground. It is 400 km from the observing point.",
            DistanceLab.evaluate(DistanceLab.presets.getValue("overhead")).describe(),
        )
        // 2000 km along the ground: γ = 2000/6371 rad; d = √(400² + 4·6371·6771·sin²(γ/2)) = 2091.9 km
        assertEquals(
            "The satellite is 400 km above the ground. It is 2092 km from the observing point.",
            DistanceLab.evaluate(DistanceLab.presets.getValue("low")).describe(),
        )
        val distances = HashSet<Double>()
        var offset = -3000.0
        while (offset <= 3000.0) {                       // one "move" per 100 km
            val result = DistanceLab.evaluate(start.copy(observerOffsetKm = offset))
            assertEquals(400.0, result.altitudeKm, 0.0)  // the altitude stays the same
            assertFinite("distance", result.slantRangeKm)
            distances += result.slantRangeKm
            val words = result.describe()
            assertTrue(words, words.startsWith("The satellite is 400 km above the ground."))
            assertTrue(words, Regex("It is \\d+ km from the observing point").containsMatchIn(words))
            assertChildFriendly(words)
            // Below the horizon the words say the line goes through Earth.
            assertEquals(!result.aboveHorizon, words.contains("through Earth"))
            offset += 100.0
        }
        assertEquals(31, distances.size)                 // ...while the distance changes (±offset pairs match)
        assertTrue(DistanceLab.limits.any { it.contains("not to scale") })
    }

    // ---- Lesson 16, clean-space lab --------------------------------------------------------

    /**
     * "Pick an orbit and an ending plan. The lab tells you how long it might stay, and where it
     * ends up." "The lab describes the result in words after each choice."
     */
    @Test
    fun cleanSpaceLabDescribesEveryOutcomeInWordsAChildCanRead() {
        for (region in OrbitRegion.values()) for (choice in DisposalChoice.values()) {
            val o = CleanSpaceLab.outcome(region, choice)
            for (text in listOf(o.summary, o.howLongItStays, o.whereItEndsUp, o.suitable.english)) {
                assertChildFriendly(text)
                assertTrue("\"$text\" should be words, not just a number", text.count { it.isLetter() } > 15)
            }
            assertEquals("${o.suitable.english} ${o.summary} ${o.howLongItStays} ${o.whereItEndsUp}", o.describe())
            assertChildFriendly(o.describe())
        }
        fun o(region: OrbitRegion, choice: DisposalChoice) = CleanSpaceLab.outcome(region, choice)
        // How long it might stay, in the sources' rough words.
        assertEquals("It normally comes down within several years.", o(OrbitRegion.LEO_LOW, DisposalChoice.LEAVE_IT).howLongItStays)
        assertEquals("It would stay up for 1,000 years or more.", o(OrbitRegion.LEO_HIGH, DisposalChoice.LEAVE_IT).howLongItStays)
        assertEquals("It would stay up for 1,000 years or more.", o(OrbitRegion.GEO, DisposalChoice.LEAVE_IT).howLongItStays)
        assertTrue(o(OrbitRegion.LEO_HIGH, DisposalChoice.LOWER_IT_FOR_DRAG).howLongItStays.contains("much sooner"))
        // Where it ends up.
        assertTrue(o(OrbitRegion.LEO_LOW, DisposalChoice.CONTROLLED_REENTRY).whereItEndsUp.contains("ocean"))
        assertTrue(o(OrbitRegion.LEO_LOW, DisposalChoice.LOWER_IT_FOR_DRAG).whereItEndsUp.contains("Nobody can choose where"))
        assertTrue(o(OrbitRegion.GEO, DisposalChoice.GRAVEYARD_ORBIT).whereItEndsUp.contains("graveyard orbit above the ring"))
        assertTrue(o(OrbitRegion.GEO, DisposalChoice.LEAVE_IT).whereItEndsUp.contains("ring that many working satellites share"))
        // The lesson's own storyline: low satellites come down, very high ones move up.
        assertEquals(Suitability.GOOD_CHOICE, o(OrbitRegion.LEO_LOW, DisposalChoice.LOWER_IT_FOR_DRAG).suitable)
        assertEquals(Suitability.GOOD_CHOICE, o(OrbitRegion.GEO, DisposalChoice.GRAVEYARD_ORBIT).suitable)
        assertEquals(OrbitRegion.LEO_LOW, CleanSpaceLab.presets.getValue("default"))
    }
}
