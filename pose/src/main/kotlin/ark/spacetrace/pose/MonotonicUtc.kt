package ark.spacetrace.pose

import java.time.Instant

/** Whether the device's wall clock can be believed at all. */
enum class ClockPlausibility { OK, IMPLAUSIBLE }

/**
 * Maps sensor / camera-frame timestamps (`SystemClock.elapsedRealtimeNanos()`: monotonic, counts
 * through sleep, the time base of `SensorEvent.timestamp`) to UTC.
 *
 * The wall clock (`System.currentTimeMillis()`) is read only in [resync]; between resyncs the
 * mapping is `utc = elapsed + offset`, so a clock that the user or the network sets mid-session
 * cannot make satellites jump between two frames, and timestamps taken at measurement time stay
 * exact however late they are processed.
 *
 * Wiring in the app:
 * * construct with `{ System.currentTimeMillis() }` and `{ SystemClock.elapsedRealtimeNanos() }`
 *   (the constructor does the first [resync]);
 * * call [resync] on `ACTION_TIME_CHANGED` and `ACTION_TIMEZONE_CHANGED`. A time-zone change does
 *   not move UTC, so that resync is harmless; it is done because the two broadcasts tend to
 *   arrive together when a phone corrects itself after travel;
 * * call [resyncIfDrifted] when the sky screen comes to the foreground, to catch network time
 *   corrections that sent no broadcast;
 * * show a "check the date and time" notice when [plausibility] is not OK.
 *
 * The mapping can be no better than the wall clock: there is no independent time source here.
 * One second of clock error moves a low satellite by up to about one degree.
 *
 * @param wallClockMillis UTC milliseconds since the Unix epoch.
 * @param elapsedRealtimeNanos monotonic nanoseconds since boot.
 * @param earliestPlausible wall-clock times before this are [ClockPlausibility.IMPLAUSIBLE]
 *   (default 2025-01-01, before this software and its magnetic model existed).
 * @param latestPlausible wall-clock times from this on are implausible (default 2100-01-01).
 */
class MonotonicUtc(
    private val wallClockMillis: () -> Long,
    private val elapsedRealtimeNanos: () -> Long,
    private val earliestPlausible: Instant = Instant.parse("2025-01-01T00:00:00Z"),
    private val latestPlausible: Instant = Instant.parse("2100-01-01T00:00:00Z"),
) {
    /** UTC nanoseconds since the Unix epoch at elapsed time 0 (i.e. at boot, as currently believed). */
    @Volatile
    private var offsetNanos: Long = 0L

    init {
        resync()
    }

    /**
     * Re-read the wall clock and re-anchor the mapping. The monotonic clock is read before and
     * after the wall clock and the midpoint is used, so a thread pre-emption between the reads
     * cannot bias the offset by more than half its own duration.
     */
    fun resync() {
        val before = elapsedRealtimeNanos()
        val wall = wallClockMillis()
        val after = elapsedRealtimeNanos()
        offsetNanos = wall * NANOS_PER_MILLI - (before + (after - before) / 2)
    }

    /** UTC instant of a timestamp on the `elapsedRealtimeNanos` clock, using the current anchor. */
    fun toInstant(elapsedNanos: Long): Instant {
        val utcNanos = offsetNanos + elapsedNanos
        return Instant.ofEpochSecond(Math.floorDiv(utcNanos, NANOS_PER_SECOND), Math.floorMod(utcNanos, NANOS_PER_SECOND))
    }

    /** UTC now, from the monotonic clock and the current anchor (not a fresh wall-clock read). */
    fun now(): Instant = toInstant(elapsedRealtimeNanos())

    /**
     * Wall clock minus mapped time, in milliseconds, right now: 0 just after a [resync]; non-zero
     * when the wall clock has been set or slewed since (positive = wall clock is now ahead).
     */
    fun driftMillis(): Long {
        val elapsed = elapsedRealtimeNanos()
        val wall = wallClockMillis()
        return wall - Math.floorDiv(offsetNanos + elapsed, NANOS_PER_MILLI)
    }

    /** [resync] when the wall clock has moved by more than [maxDriftMillis] against the mapping; true if it did. */
    fun resyncIfDrifted(maxDriftMillis: Long = DEFAULT_MAX_DRIFT_MILLIS): Boolean {
        val drift = driftMillis()
        if (drift > maxDriftMillis || drift < -maxDriftMillis) {
            resync()
            return true
        }
        return false
    }

    /**
     * IMPLAUSIBLE when the wall clock **as it reads now**, or the mapped time, lies outside
     * `[earliestPlausible, latestPlausible)`: a phone that lost its clock (typically shows 1970 or
     * its build date) or was set to a far-future date. OK says the date is not absurd, nothing more.
     */
    fun plausibility(): ClockPlausibility {
        val wall = Instant.ofEpochMilli(wallClockMillis())
        val mapped = now()
        return if (isPlausible(wall) && isPlausible(mapped)) ClockPlausibility.OK else ClockPlausibility.IMPLAUSIBLE
    }

    private fun isPlausible(t: Instant): Boolean = !t.isBefore(earliestPlausible) && t.isBefore(latestPlausible)

    companion object {
        /** Default tolerance of [resyncIfDrifted]: half a second, about half a degree for the fastest satellites. */
        const val DEFAULT_MAX_DRIFT_MILLIS: Long = 500L
        private const val NANOS_PER_MILLI = 1_000_000L
        private const val NANOS_PER_SECOND = 1_000_000_000L
    }
}
