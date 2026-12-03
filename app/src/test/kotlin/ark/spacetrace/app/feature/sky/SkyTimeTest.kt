package ark.spacetrace.app.feature.sky

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The sky's clock decides the "Now / Prediction / Replay" label a child sees (brief §5 SKY). These
 * tests pin the cases where a wrong label would mislead: a paused or fast sky drifting away from
 * now, a replay that must never read as now, and a wall-clock change during a prediction.
 */
class SkyTimeTest {
    private val t0 = Instant.parse("2026-12-03T18:00:00Z")
    private val sec = 1_000_000_000L

    @Test fun followingIsAlwaysTheWallClock() {
        val t = SkyTime.now(0L, t0)
        val later = t0.plusSeconds(3600)
        assertEquals(later, t.at(5 * sec, later))
        assertEquals(SkyTimeKind.NOW, t.kind(t.at(5 * sec, later), later))
    }

    @Test fun pausedSkyStopsBeingNowAfterTheTolerance() {
        val paused = SkyTime.now(0L, t0).reanchor(0L, t0).copy(speed = 0.0)
        val wallSoon = t0.plusSeconds(SkyTime.NOW_TOLERANCE_S)
        assertEquals(SkyTimeKind.NOW, paused.kind(paused.at(30 * sec, wallSoon), wallSoon))
        val wallLater = t0.plusSeconds(SkyTime.NOW_TOLERANCE_S + 1)
        assertEquals(t0, paused.at(31 * sec, wallLater))
        assertEquals(SkyTimeKind.EARLIER, paused.kind(paused.at(31 * sec, wallLater), wallLater))
    }

    @Test fun fastSkyBecomesAPrediction() {
        val fast = SkyTime(false, t0, 0L, 60.0)
        val wall = t0.plusSeconds(10)
        val at = fast.at(10 * sec, wall)
        assertEquals(t0.plusSeconds(600), at)
        assertEquals(SkyTimeKind.PREDICTION, fast.kind(at, wall))
    }

    @Test fun replayIsNeverCalledNowEvenAtTheRealTime() {
        val r = SkyTime.replay(t0, 0L)
        // Even if the replayed instant happens to equal the wall clock, it is a replay.
        assertEquals(SkyTimeKind.REPLAY, r.kind(r.at(0L, t0), t0))
        assertNotNull(SkyTimeText.cameraWarning(SkyTimeKind.REPLAY))
    }

    @Test fun wallClockChangeDoesNotMoveARunningPrediction() {
        val pred = SkyTime(false, t0.plus(Duration.ofHours(2)), 0L, 1.0)
        // The user (or the network) moves the wall clock by a day; elapsed time is what counts.
        val a = pred.at(60 * sec, t0.plusSeconds(60))
        val b = pred.at(60 * sec, t0.plus(Duration.ofDays(1)))
        assertEquals(a, b)
        assertEquals(t0.plus(Duration.ofHours(2)).plusSeconds(60), a)
    }

    @Test fun elapsedTimeBeforeTheAnchorIsIgnored() {
        val t = SkyTime(false, t0, 100 * sec, 1.0)
        assertEquals(t0, t.at(50 * sec, t0))
    }

    @Test fun reanchorKeepsTheInstantWhenSpeedChanges() {
        val t = SkyTime(false, t0, 0L, 10.0)
        val wall = t0.plusSeconds(5)
        val before = t.at(5 * sec, wall)
        val r = t.reanchor(5 * sec, wall).copy(speed = 1.0)
        assertEquals(before, r.at(5 * sec, wall))
        assertEquals(before.plusSeconds(2), r.at(7 * sec, wall))
    }

    @Test fun cityTimeIsNamedOnlyWhenTheClocksDiffer() {
        val sydney = java.time.ZoneId.of("Australia/Sydney")
        val kolkata = java.time.ZoneId.of("Asia/Kolkata")
        assertEquals(" (Sydney time)", SkyTimeText.cityClock(t0, sydney, "Sydney", phoneZone = kolkata))
        assertEquals("", SkyTimeText.cityClock(t0, sydney, "Sydney", phoneZone = java.time.ZoneId.of("Australia/Melbourne")))
        assertEquals("", SkyTimeText.cityClock(t0, sydney, null, phoneZone = kolkata))
        // London and Lisbon share a clock in December: no note.
        assertEquals("", SkyTimeText.cityClock(t0, java.time.ZoneId.of("Europe/London"), "London", phoneZone = java.time.ZoneId.of("Europe/Lisbon")))
    }

    @Test fun onlyNowHasNoCameraWarning() {
        assertNull(SkyTimeText.cameraWarning(SkyTimeKind.NOW))
        for (k in listOf(SkyTimeKind.PREDICTION, SkyTimeKind.EARLIER, SkyTimeKind.REPLAY)) assertNotNull(k.name, SkyTimeText.cameraWarning(k))
    }
}
