package ark.spacetrace.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class MonotonicUtcTest {

    /** Two independent fake clocks, as on a phone: the wall clock can be set, the monotonic one only advances. */
    private class Clocks(var wallMillis: Long, var elapsedNanos: Long) {
        fun advanceMillis(ms: Long) {
            wallMillis += ms
            elapsedNanos += ms * 1_000_000L
        }
        fun mapper() = MonotonicUtc({ wallMillis }, { elapsedNanos })
    }

    private val noon = Instant.parse("2026-12-02T12:00:00Z")
    private val bootedFor = 7_200_000_000_000L // 2 h since boot, in ns

    @Test
    fun mapsElapsedNanosToUtc() {
        val clocks = Clocks(noon.toEpochMilli(), bootedFor)
        val utc = clocks.mapper()
        assertEquals(noon, utc.now())
        assertEquals(noon, utc.toInstant(bootedFor))
        // A sensor event stamped 1.5 s before "now", and a frame 250.000001 ms after.
        assertEquals(Instant.parse("2026-12-02T11:59:58.500Z"), utc.toInstant(bootedFor - 1_500_000_000L))
        assertEquals(noon.plusNanos(250_000_001L), utc.toInstant(bootedFor + 250_000_001L))
        // Nanosecond resolution is kept.
        assertEquals(1L, utc.toInstant(bootedFor + 1L).nano.toLong() - noon.nano.toLong())
        // Time passes on both clocks: still consistent, no resync needed.
        clocks.advanceMillis(60_000)
        assertEquals(noon.plusSeconds(60), utc.now())
        assertEquals(0L, utc.driftMillis())
        assertEquals(ClockPlausibility.OK, utc.plausibility())
    }

    @Test
    fun wallClockJumpDoesNotMoveTheMappingUntilResync() {
        val clocks = Clocks(noon.toEpochMilli(), bootedFor)
        val utc = clocks.mapper()
        clocks.advanceMillis(10_000)
        // The network (or the user) sets the wall clock 90 s forward.
        clocks.wallMillis += 90_000
        assertEquals("mapping holds between resyncs", noon.plusSeconds(10), utc.now())
        assertEquals(90_000L, utc.driftMillis())

        utc.resync() // ACTION_TIME_CHANGED handler
        assertEquals(noon.plusSeconds(100), utc.now())
        assertEquals(0L, utc.driftMillis())
        // Timestamps taken before the jump are re-interpreted with the corrected clock.
        assertEquals(noon.plusSeconds(90), utc.toInstant(bootedFor))

        // And backwards.
        clocks.wallMillis -= 3_600_000
        assertEquals(-3_600_000L, utc.driftMillis())
        utc.resync()
        assertEquals(noon.plusSeconds(100 - 3600), utc.now())
    }

    @Test
    fun resyncIfDriftedOnlyActsBeyondTheTolerance() {
        val clocks = Clocks(noon.toEpochMilli(), bootedFor)
        val utc = clocks.mapper()
        clocks.wallMillis += 400 // small NTP slew, under the 500 ms default
        assertFalse(utc.resyncIfDrifted())
        assertEquals(noon, utc.now())
        clocks.wallMillis += 200 // now 600 ms
        assertTrue(utc.resyncIfDrifted())
        assertEquals(noon.plusMillis(600), utc.now())
        assertFalse("already in sync", utc.resyncIfDrifted())
        clocks.wallMillis -= 2_000
        assertTrue("negative drift too", utc.resyncIfDrifted())
        assertFalse(utc.resyncIfDrifted(maxDriftMillis = 0))
        assertEquals(500L, MonotonicUtc.DEFAULT_MAX_DRIFT_MILLIS)
    }

    @Test
    fun timeZoneChangeNeedsNoCorrectionButResyncIsHarmless() {
        // currentTimeMillis() is UTC: a zone change does not alter it. Resyncing then changes nothing.
        val clocks = Clocks(noon.toEpochMilli(), bootedFor)
        val utc = clocks.mapper()
        clocks.advanceMillis(5_000)
        val before = utc.now()
        utc.resync()
        assertEquals(before, utc.now())
    }

    @Test
    fun implausibleClocksAreDetected() {
        fun plausibilityAt(iso: String) = Clocks(Instant.parse(iso).toEpochMilli(), bootedFor).mapper().plausibility()
        assertEquals(ClockPlausibility.OK, plausibilityAt("2026-12-02T12:00:00Z"))
        assertEquals(ClockPlausibility.OK, plausibilityAt("2025-01-01T00:00:00Z"))
        assertEquals(ClockPlausibility.OK, plausibilityAt("2099-12-31T23:59:59Z"))
        assertEquals("clock lost: epoch", ClockPlausibility.IMPLAUSIBLE, plausibilityAt("1970-01-01T00:00:10Z"))
        assertEquals("before the software existed", ClockPlausibility.IMPLAUSIBLE, plausibilityAt("2024-12-31T23:59:59Z"))
        assertEquals("far future", ClockPlausibility.IMPLAUSIBLE, plausibilityAt("2100-01-01T00:00:00Z"))
        assertEquals(ClockPlausibility.IMPLAUSIBLE, plausibilityAt("2345-06-07T00:00:00Z"))
    }

    @Test
    fun plausibilityFollowsTheWallClockAndRecoversAfterResync() {
        // Phone boots with a dead clock (1970), then gets network time.
        val clocks = Clocks(5_000L, 5_000_000_000L)
        val utc = clocks.mapper()
        assertEquals(ClockPlausibility.IMPLAUSIBLE, utc.plausibility())
        assertEquals(Instant.ofEpochMilli(5_000L), utc.now())
        clocks.advanceMillis(1_000)
        clocks.wallMillis = noon.toEpochMilli()
        // Wall clock is fine now but the mapping is still anchored to 1970: not OK until resynced.
        assertEquals(ClockPlausibility.IMPLAUSIBLE, utc.plausibility())
        assertTrue(utc.resyncIfDrifted())
        assertEquals(ClockPlausibility.OK, utc.plausibility())
        assertEquals(noon, utc.now())
        // The clock is then set to nonsense while the app runs: flagged at once, before any resync.
        clocks.wallMillis = Instant.parse("2001-01-01T00:00:00Z").toEpochMilli()
        assertEquals(ClockPlausibility.IMPLAUSIBLE, utc.plausibility())
    }

    @Test
    fun customPlausibilityWindow() {
        val clocks = Clocks(noon.toEpochMilli(), bootedFor)
        val strict = MonotonicUtc({ clocks.wallMillis }, { clocks.elapsedNanos }, earliestPlausible = Instant.parse("2027-01-01T00:00:00Z"))
        assertEquals(ClockPlausibility.IMPLAUSIBLE, strict.plausibility())
    }

    @Test
    fun resyncUsesTheMidpointOfTheBracketingMonotonicReads() {
        // The monotonic clock advances 4 ms between the read before and the read after the wall
        // clock (the thread was pre-empted): the anchor is placed in the middle, so the error is
        // at most half of that, whichever side the wall-clock read really fell on.
        var elapsed = bootedFor
        val utc = MonotonicUtc({ noon.toEpochMilli() }, { val now = elapsed; elapsed += 4_000_000L; now })
        // Constructor resync read elapsed = bootedFor and bootedFor + 4 ms; the midpoint maps to noon.
        assertEquals(noon, utc.toInstant(bootedFor + 2_000_000L))
        assertEquals(noon.minusMillis(2), utc.toInstant(bootedFor))
    }

    @Test
    fun instantsBeforeTheEpochAndNegativeOffsetsAreHandled() {
        // Wall clock at 1969 (negative epoch millis): floor arithmetic must still give valid Instants.
        val clocks = Clocks(-1_500L, 10_000_000_000L)
        val utc = clocks.mapper()
        assertEquals(Instant.ofEpochMilli(-1_500L), utc.now())
        assertEquals(Instant.ofEpochMilli(-1_500L).plusNanos(1), utc.toInstant(10_000_000_001L))
        assertEquals(ClockPlausibility.IMPLAUSIBLE, utc.plausibility())
    }
}
