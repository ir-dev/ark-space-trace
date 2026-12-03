package ark.spacetrace.pose

import kotlin.math.exp

/**
 * Low-pass filter for orientation quaternions.
 *
 * Each new sample pulls the state towards it along the shortest arc:
 * `state = slerp(state, sample, alpha)` with `alpha = 1 - exp(-dt / tau)`, `tau` =
 * [timeConstantMs] and `dt` the time since the previous sample (from the sensor event's
 * `timestamp`, nanoseconds on the `elapsedRealtimeNanos` clock). Using the real `dt` makes the
 * behaviour independent of the sensor rate. Euler angles are never averaged, so there is no
 * wrap at 0/360 and no gimbal trouble near the zenith; `q` and `-q` are treated as the same
 * orientation.
 *
 * The filter **snaps** (state = sample, no smoothing) when
 * * it has no state yet (first sample, or after [reset]);
 * * the sample is more than [snapDeg] away from the state (the phone was swung quickly; chasing
 *   it slowly would smear the sky across the screen);
 * * the gap since the previous sample is longer than [maxGapMs] or time ran backwards (sensor
 *   was paused; the old state is stale).
 *
 * **Lag.** A first-order low-pass trades jitter for delay. After a small step the remaining error
 * decays as `exp(-t / tau)` (37 % left after one time constant). While the device turns at a
 * constant rate `omega`, the output trails by a constant angle
 * `omega * dt * (1 - alpha) / alpha`, about `omega * (tau - dt / 2)`: at 30 deg/s, tau = 80 ms and
 * 50 Hz samples that is 2.1 degrees, and the image "catches up" within ~3 tau (0.25 s) of
 * stopping. Jitter (white noise) amplitude is reduced by about `sqrt(alpha / (2 - alpha))`
 * (to ~35 % at 50 Hz). See docs/pose.md.
 *
 * Samples that are not finite are ignored (the previous output is returned); if there is no
 * previous output, the bad sample itself is returned so the problem stays visible downstream
 * instead of being replaced by a made-up orientation.
 *
 * All methods are synchronised: `update` may come from the sensor thread while the UI resets.
 */
class OrientationSmoother(
    val timeConstantMs: Double = 80.0,
    val snapDeg: Double = 25.0,
    val maxGapMs: Double = 500.0,
) {
    init {
        require(timeConstantMs >= 0.0 && timeConstantMs.isFinite()) { "timeConstantMs must be >= 0" }
        require(snapDeg > 0.0) { "snapDeg must be > 0" }
        require(maxGapMs > 0.0) { "maxGapMs must be > 0" }
    }

    private var state: Quaternion? = null
    private var lastTimestampNanos: Long = 0L

    /** The latest output, or null before the first valid sample / after [reset]. */
    val current: Quaternion?
        @Synchronized get() = state

    /** Feed one device-to-world sample with its sensor timestamp; returns the smoothed orientation. */
    @Synchronized
    fun update(sample: Quaternion, timestampNanos: Long): Quaternion {
        val n = sample.norm()
        if (!(n.isFinite() && n > 1e-9)) return state ?: sample
        val q = Quaternion(sample.w / n, sample.x / n, sample.y / n, sample.z / n)

        val previous = state
        val dtMs = (timestampNanos - lastTimestampNanos) / 1e6
        lastTimestampNanos = timestampNanos
        if (previous == null || dtMs < 0.0 || dtMs > maxGapMs ||
            previous.angleTo(q) * Angles.RAD_TO_DEG > snapDeg
        ) {
            state = q
            return q
        }
        val alpha = if (timeConstantMs <= 0.0) 1.0 else 1.0 - exp(-dtMs / timeConstantMs)
        val next = previous.slerp(q, alpha)
        state = next
        return next
    }

    /** Forget the state: the next sample is taken as is. Call when the sensor is (re)registered. */
    @Synchronized
    fun reset() {
        state = null
        lastTimestampNanos = 0L
    }
}
