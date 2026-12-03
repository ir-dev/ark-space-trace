package ark.spacetrace.app.feature.sky

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.roundToLong

/** What the sky shows, as a child is told it. Brief §5 SKY: "Now", "Replay" and "Prediction" are always marked. */
enum class SkyTimeKind { NOW, PREDICTION, EARLIER, REPLAY }

/**
 * The sky's clock. Either it follows the real clock exactly ([following]), or it runs from an
 * [anchor] at [speed] times real time (0 = paused). [replayOf] is set when the clock shows the demo
 * data's own day, so it can never be mistaken for "now".
 *
 * Elapsed time is measured with the monotonic clock passed in (SystemClock.elapsedRealtimeNanos),
 * so a change of the wall clock or time zone cannot make a running prediction jump; [following]
 * reads the wall clock on every call, so "Now" always is now.
 */
data class SkyTime(
    val following: Boolean,
    val anchor: Instant,
    val anchorElapsedNanos: Long,
    val speed: Double,
    val replayOf: Instant? = null,
) {
    fun at(elapsedNanos: Long, wallNow: Instant): Instant {
        if (following) return wallNow
        val sim = ((elapsedNanos - anchorElapsedNanos).coerceAtLeast(0L) * speed).roundToLong()
        return anchor.plusNanos(sim)
    }

    fun kind(at: Instant, wallNow: Instant): SkyTimeKind = when {
        replayOf != null -> SkyTimeKind.REPLAY
        following -> SkyTimeKind.NOW
        abs(Duration.between(wallNow, at).seconds) <= NOW_TOLERANCE_S -> SkyTimeKind.NOW
        at.isAfter(wallNow) -> SkyTimeKind.PREDICTION
        else -> SkyTimeKind.EARLIER
    }

    /** Same instant, re-anchored, so that a change of speed or offset continues from where the sky is. */
    fun reanchor(elapsedNanos: Long, wallNow: Instant): SkyTime =
        copy(following = false, anchor = at(elapsedNanos, wallNow), anchorElapsedNanos = elapsedNanos)

    companion object {
        /** A sky this close to the real time is called "Now" even when not following exactly. */
        const val NOW_TOLERANCE_S = 30L

        fun now(elapsedNanos: Long, wallNow: Instant) = SkyTime(true, wallNow, elapsedNanos, 1.0)

        fun replay(of: Instant, elapsedNanos: Long) = SkyTime(false, of, elapsedNanos, 1.0, replayOf = of)
    }
}

object SkyTimeText {
    private val dateTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    private val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

    fun dateTime(at: Instant, zone: ZoneId): String = dateTime.withZone(zone).format(at)
    fun time(at: Instant, zone: ZoneId): String = time.withZone(zone).format(at)

    /** "Today, 18:42", "Tomorrow, 06:10" or the full date, in the observing city's time zone. */
    fun dayAndTime(at: Instant, now: Instant, zone: ZoneId): String {
        val d = at.atZone(zone).toLocalDate()
        val today = now.atZone(zone).toLocalDate()
        return when (d) {
            today -> "Today, ${time(at, zone)}"
            today.plusDays(1) -> "Tomorrow, ${time(at, zone)}"
            else -> dateTime(at, zone)
        }
    }

    /** The big label at the top of the sky. */
    fun badge(kind: SkyTimeKind, at: Instant, wallNow: Instant, zone: ZoneId, speed: Double, following: Boolean, cityName: String? = null): String {
        val clock = cityClock(at, zone, cityName)
        val pace = when {
            following -> ""
            speed == 0.0 -> " · paused"
            speed != 1.0 -> " · ×${speed.toInt()} speed"
            else -> ""
        }
        return when (kind) {
            SkyTimeKind.NOW -> "Now$pace"
            SkyTimeKind.PREDICTION -> "Prediction · ${dayAndTime(at, wallNow, zone)}$clock$pace"
            SkyTimeKind.EARLIER -> "Earlier · ${dayAndTime(at, wallNow, zone)}$clock$pace"
            SkyTimeKind.REPLAY -> "Replay · ${dateTime(at, zone)}$clock$pace"
        }
    }

    /** Shown over the camera picture whenever the dots are not "now" (brief §5 SKY). */
    fun cameraWarning(kind: SkyTimeKind): String? = when (kind) {
        SkyTimeKind.NOW -> null
        SkyTimeKind.PREDICTION -> "The dots show a future sky. The camera shows the sky now. They do not match."
        SkyTimeKind.EARLIER -> "The dots show an earlier sky. The camera shows the sky now. They do not match."
        SkyTimeKind.REPLAY -> "Replay: the dots show the sky on another day. The camera shows the sky now. They do not match."
    }

    fun zoneName(zone: ZoneId, cityName: String): String = "$cityName time"

    /**
     * " (Sydney time)" when the observing city's clock differs from the phone's at [at], else "".
     * Times are always the city's own; this keeps "9:16 PM" from being read as the phone's time
     * when a class uses the demo city or a family looks at a faraway town.
     */
    fun cityClock(at: Instant, zone: ZoneId, cityName: String?, phoneZone: ZoneId = ZoneId.systemDefault()): String =
        if (cityName == null || zone.rules.getOffset(at) == phoneZone.rules.getOffset(at)) "" else " (${zoneName(zone, cityName)})"
}
