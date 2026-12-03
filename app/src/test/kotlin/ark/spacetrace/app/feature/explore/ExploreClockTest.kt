package ark.spacetrace.app.feature.explore

import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The clock of the 3D scene. The rule a child depends on: whenever the picture is not the real
 * time passing right now, the clock says "simulated" and the label starts with "Simulated time".
 */
class ExploreClockTest {
    private val wall: Instant = Instant.parse("2026-12-03T10:00:00Z")
    private val second = 1_000_000_000L
    private val elapsed0 = 50 * second

    /** A clock started at [wall] with data good for five days either side. */
    private fun started(nowSupported: Boolean = true): ExploreClock =
        ExploreClock.start(nowSupported, wall, wall.minus(Duration.ofDays(5)), wall.plus(Duration.ofDays(5)), elapsed0)

    private fun badge(clock: ExploreClock, elapsed: Long, wallNow: Instant): String {
        val at = clock.at(elapsed, wallNow)
        return ExploreTimeText.badge(clock.kind(at, wallNow), at, wallNow, ZoneOffset.UTC, clock.speed, clock.following)
    }

    @Test fun `a visit starts at the real time and follows it`() {
        val clock = started()
        assertTrue(clock.following)
        assertFalse(clock.simulated)
        assertNull(clock.replayOf)
        val later = wall.plusSeconds(1234)
        // following reads the wall clock, whatever the monotonic clock says
        assertEquals(later, clock.at(elapsed0 + 5 * second, later))
        assertEquals(ExploreTimeKind.NOW, clock.kind(later, later))
        assertEquals("Now", badge(clock, elapsed0 + 5 * second, later))
    }

    @Test fun `the slider span is a day back and two days ahead when the data allow more`() {
        val clock = started()
        assertEquals(wall.minus(Duration.ofHours(24)), clock.from)
        assertEquals(wall.plus(Duration.ofHours(48)), clock.to)
    }

    @Test fun `the slider span is cut to what the orbit data support`() {
        val from = wall.minus(Duration.ofHours(3))
        val to = wall.plus(Duration.ofHours(7))
        val clock = ExploreClock.start(true, wall, from, to, elapsed0)
        assertEquals(from, clock.from)
        assertEquals(to, clock.to)
        assertTrue(wall in clock)
        assertFalse(to.plusSeconds(1) in clock)
    }

    @Test fun `with no supported span the clock cannot leave its base time`() {
        val clock = ExploreClock.start(true, wall, null, null, elapsed0)
        assertEquals(wall, clock.from)
        assertEquals(wall, clock.to)
        val moved = clock.jumpTo(wall.plus(Duration.ofHours(2)), elapsed0)
        assertEquals(wall, moved.at(elapsed0 + 100 * second, wall))
    }

    @Test fun `sixty times speed runs sixty seconds a second and is labelled simulated`() {
        val fast = started().withSpeed(60.0, elapsed0, wall)
        assertFalse(fast.following)
        assertTrue(fast.simulated)
        // ten real seconds later on the monotonic clock: 600 scene seconds
        val wallLater = wall.plusSeconds(10)
        val at = fast.at(elapsed0 + 10 * second, wallLater)
        assertEquals(wall.plusSeconds(600), at)
        assertEquals(ExploreTimeKind.PREDICTION, fast.kind(at, wallLater))
        val label = badge(fast, elapsed0 + 10 * second, wallLater)
        assertTrue(label, label.startsWith("Simulated time · Prediction · Today, "))
        assertTrue(label, label.endsWith(" · ×60 speed"))
    }

    @Test fun `a running simulation ignores changes of the wall clock`() {
        val fast = started().withSpeed(600.0, elapsed0, wall)
        val a = fast.at(elapsed0 + 3 * second, wall.plusSeconds(3))
        val b = fast.at(elapsed0 + 3 * second, wall.plus(Duration.ofDays(400))) // someone changed the phone's date
        assertEquals(a, b)
        assertEquals(wall.plusSeconds(1800), a)
        // the monotonic clock never runs backwards; if it were handed an earlier value, time does not go back
        assertEquals(wall, fast.at(elapsed0 - 5 * second, wall))
    }

    @Test fun `pausing holds the time and is labelled simulated even at the real time`() {
        val paused = started().withSpeed(0.0, elapsed0, wall)
        assertTrue(paused.simulated)
        assertEquals(wall, paused.at(elapsed0 + 3600 * second, wall.plusSeconds(3600)))
        // right after pausing the scene still shows the real time, but it is not following it
        val now = badge(paused, elapsed0 + second, wall.plusSeconds(1))
        assertEquals("Simulated time · Now · paused", now)
        // an hour later the paused picture is an earlier moment
        val later = badge(paused, elapsed0 + 3600 * second, wall.plusSeconds(3600))
        assertTrue(later, later.startsWith("Simulated time · Earlier · Today, "))
        assertTrue(later, later.endsWith(" · paused"))
    }

    @Test fun `real speed at the real time goes back to following`() {
        val paused = started().withSpeed(0.0, elapsed0, wall)
        val resumed = paused.withSpeed(1.0, elapsed0 + 5 * second, wall.plusSeconds(5))
        assertTrue(resumed.following)
        assertFalse(resumed.simulated)
    }

    @Test fun `real speed away from the real time stays simulated`() {
        val ahead = started().jumpTo(wall.plus(Duration.ofHours(2)), elapsed0)
        assertFalse(ahead.following)
        assertEquals(1.0, ahead.speed, 0.0) // a followed clock keeps running at 1× from where it was put
        val again = ahead.withSpeed(1.0, elapsed0 + second, wall.plusSeconds(1))
        assertFalse(again.following)
        val at = again.at(elapsed0 + 2 * second, wall.plusSeconds(2))
        assertEquals(wall.plus(Duration.ofHours(2)).plusSeconds(2), at)
        val label = badge(again, elapsed0 + 2 * second, wall.plusSeconds(2))
        assertTrue(label, label.startsWith("Simulated time · Prediction · Today, "))
        assertFalse(label, label.contains("speed") || label.contains("paused"))
    }

    @Test fun `a jump is pulled back inside the span and a running clock stops at its end`() {
        val clock = started()
        val tooFar = clock.jumpTo(wall.plus(Duration.ofDays(30)), elapsed0)
        assertEquals(clock.to, tooFar.at(elapsed0, wall))
        val tooEarly = clock.jumpTo(wall.minus(Duration.ofDays(30)), elapsed0)
        assertEquals(clock.from, tooEarly.at(elapsed0, wall))

        // 600× from the real time: 48 h of scene time take 288 real seconds
        val fast = clock.withSpeed(600.0, elapsed0, wall)
        assertFalse(fast.atEnd(elapsed0 + 287 * second, wall.plusSeconds(287)))
        assertTrue(fast.atEnd(elapsed0 + 288 * second, wall.plusSeconds(288)))
        assertEquals(clock.to, fast.at(elapsed0 + 1000 * second, wall.plusSeconds(1000)))
        // a paused or a following clock is never "at the end"
        assertFalse(clock.atEnd(elapsed0 + 1000 * second, wall.plusSeconds(1000)))
        assertFalse(tooFar.withSpeed(0.0, elapsed0, wall).atEnd(elapsed0, wall))
    }

    @Test fun `a jump keeps the speed of a clock that is not following`() {
        val paused = started().withSpeed(0.0, elapsed0, wall).jumpTo(wall.minus(Duration.ofHours(6)), elapsed0)
        assertEquals(0.0, paused.speed, 0.0)
        val fast = started().withSpeed(60.0, elapsed0, wall).jumpTo(wall.minus(Duration.ofHours(6)), elapsed0)
        assertEquals(60.0, fast.speed, 0.0)
        assertEquals(ExploreTimeKind.EARLIER, fast.kind(fast.at(elapsed0, wall), wall))
    }

    @Test fun `old data start a replay that can never be called now`() {
        val made = Instant.parse("2026-11-20T08:00:00Z") // the day the data were made
        val replay = ExploreClock.start(false, made, made.minus(Duration.ofDays(2)), made.plus(Duration.ofDays(9)), elapsed0)
        assertFalse(replay.following)
        assertTrue(replay.simulated)
        assertEquals(made, replay.replayOf)
        assertEquals(made, replay.base(wall))
        assertEquals(made.plusSeconds(5), replay.at(elapsed0 + 5 * second, wall))
        // even if the real clock happened to read the same time, a replay is a replay
        assertEquals(ExploreTimeKind.REPLAY, replay.kind(made, made))
        val label = badge(replay, elapsed0 + 5 * second, wall)
        assertTrue(label, label.startsWith("Simulated time · Replay · "))
        // choosing real speed does not turn a replay into "Now"
        val real = replay.withSpeed(1.0, elapsed0 + 5 * second, wall)
        assertFalse(real.following)
        assertTrue(real.simulated)
    }

    @Test fun `the words for the pace`() {
        assertEquals("", ExploreTimeText.pace(1.0, following = true))
        assertEquals("", ExploreTimeText.pace(1.0, following = false))
        assertEquals(" · paused", ExploreTimeText.pace(0.0, following = false))
        assertEquals(" · ×60 speed", ExploreTimeText.pace(60.0, following = false))
        assertEquals(" · ×600 speed", ExploreTimeText.pace(600.0, following = false))
    }

    @Test fun `days are named from the phone's own calendar`() {
        val zone = ZoneOffset.ofHoursMinutes(5, 30)
        // 20:00 UTC is 01:30 the next day at +05:30
        val now = Instant.parse("2026-12-03T10:00:00Z")
        assertTrue(ExploreTimeText.dayAndTime(Instant.parse("2026-12-03T12:00:00Z"), now, zone).startsWith("Today, "))
        assertTrue(ExploreTimeText.dayAndTime(Instant.parse("2026-12-03T20:00:00Z"), now, zone).startsWith("Tomorrow, "))
        assertTrue(ExploreTimeText.dayAndTime(Instant.parse("2026-12-02T12:00:00Z"), now, zone).startsWith("Yesterday, "))
        assertFalse(ExploreTimeText.dayAndTime(Instant.parse("2026-12-06T12:00:00Z"), now, zone).startsWith("To"))
        assertEquals("3 Dec 2026, 10:00:00 UTC", ExploreTimeText.utc(now))
    }
}
