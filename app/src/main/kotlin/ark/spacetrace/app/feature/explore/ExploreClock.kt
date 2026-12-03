package ark.spacetrace.app.feature.explore

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** What the scene's time is, as a child is told it. The same four words as the Sky screen. */
enum class ExploreTimeKind { NOW, PREDICTION, EARLIER, REPLAY }

/**
 * The clock of the 3D scene. Either it follows the real clock exactly ([following]), or it runs
 * from an [anchor] at [speed] times real time (0 = paused). [replayOf] is set when the scene shows
 * the demo data's own day, so it can never be mistaken for "now".
 *
 * The time never leaves [from]..[to], the span in which the orbit data can be trusted to place at
 * least half of the objects (`OrbitScene.supportedWindow`, cut to a day back and two days ahead):
 * a running clock stops at the end, a jump is pulled back inside.
 *
 * Elapsed time comes from the monotonic clock passed in (SystemClock.elapsedRealtimeNanos), so a
 * change of the wall clock cannot make a running simulation jump; [following] reads the wall clock
 * on every call, so "Now" always is now. Immutable: the renderer reads it from its own thread.
 */
data class ExploreClock(
    val following: Boolean,
    val anchor: Instant,
    val anchorElapsedNanos: Long,
    val speed: Double,
    val replayOf: Instant?,
    val from: Instant,
    val to: Instant,
) {
    /** The scene's time when the monotonic clock reads [elapsedNanos] and the wall clock [wallNow]. */
    fun at(elapsedNanos: Long, wallNow: Instant): Instant {
        if (following) return wallNow
        val sim = ((elapsedNanos - anchorElapsedNanos).coerceAtLeast(0L) * speed).roundToLong()
        return clamp(anchor.plusNanos(sim))
    }

    /** True when the time shown is not the real time passing right now: the "Simulated time" banner is up. */
    val simulated: Boolean get() = !following

    /** True when a running clock has reached the end of what the orbit data support. */
    fun atEnd(elapsedNanos: Long, wallNow: Instant): Boolean = !following && speed > 0.0 && !at(elapsedNanos, wallNow).isBefore(to)

    fun kind(at: Instant, wallNow: Instant): ExploreTimeKind = when {
        replayOf != null -> ExploreTimeKind.REPLAY
        following -> ExploreTimeKind.NOW
        abs(Duration.between(wallNow, at).seconds) <= NOW_TOLERANCE_S -> ExploreTimeKind.NOW
        at.isAfter(wallNow) -> ExploreTimeKind.PREDICTION
        else -> ExploreTimeKind.EARLIER
    }

    /**
     * The same instant at another [newSpeed] (0 pauses). Choosing 1× while the scene is at the real
     * time (and not a replay) goes back to following the real clock, which takes the banner down.
     */
    fun withSpeed(newSpeed: Double, elapsedNanos: Long, wallNow: Instant): ExploreClock {
        val now = at(elapsedNanos, wallNow)
        if (newSpeed == 1.0 && replayOf == null && kind(now, wallNow) == ExploreTimeKind.NOW && wallNow in this) {
            return copy(following = true, anchor = wallNow, anchorElapsedNanos = elapsedNanos, speed = 1.0)
        }
        return copy(following = false, anchor = now, anchorElapsedNanos = elapsedNanos, speed = newSpeed.coerceAtLeast(0.0))
    }

    /** Jumps to [instant] (pulled inside the supported span), keeping the speed. A followed clock starts running from there at 1×. */
    fun jumpTo(instant: Instant, elapsedNanos: Long): ExploreClock =
        copy(following = false, anchor = clamp(instant), anchorElapsedNanos = elapsedNanos, speed = if (following) 1.0 else speed)

    /** The time the slider and the "from now" words count from: the replay's start, else the real time. */
    fun base(wallNow: Instant): Instant = replayOf ?: wallNow

    operator fun contains(instant: Instant): Boolean = !instant.isBefore(from) && !instant.isAfter(to)

    private fun clamp(instant: Instant): Instant = when {
        instant.isBefore(from) -> from
        instant.isAfter(to) -> to
        else -> instant
    }

    companion object {
        /** A scene this close to the real time is called "Now" even when not following exactly. */
        const val NOW_TOLERANCE_S = 30L

        /** How far back and ahead of its base time the scene may go, when the orbit data allow it. */
        val BACK: Duration = Duration.ofHours(24)
        val AHEAD: Duration = Duration.ofHours(48)

        /**
         * The clock a visit starts with. [supportedFrom]..[supportedTo] is the span in which the
         * orbit data place at least half of the objects around [base], or `null` when not even
         * [base] is inside it (the clock then stands still at [base], and nothing has a position).
         *
         * @param nowSupported the Sky screen's rule: true when the data still support the real time,
         *   so the scene starts at "Now"; false starts a labelled replay of the data's own day.
         * @param base the real time when [nowSupported], else the time the data were made.
         */
        fun start(nowSupported: Boolean, base: Instant, supportedFrom: Instant?, supportedTo: Instant?, elapsedNanos: Long): ExploreClock {
            val earliest = base.minus(BACK)
            val latest = base.plus(AHEAD)
            val from = when {
                supportedFrom == null -> base
                supportedFrom.isAfter(earliest) -> supportedFrom
                else -> earliest
            }
            val to = when {
                supportedTo == null -> base
                supportedTo.isBefore(latest) -> supportedTo
                else -> latest
            }
            return if (nowSupported) ExploreClock(true, base, elapsedNanos, 1.0, null, from, to)
            else ExploreClock(false, base, elapsedNanos, 1.0, base, from, to)
        }
    }
}

/** Dates and times of the scene in words. */
object ExploreTimeText {
    private val dateTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
    private val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    private val utc = DateTimeFormatter.ofPattern("d MMM uuuu, HH:mm:ss 'UTC'", Locale.ENGLISH).withZone(ZoneOffset.UTC)

    fun dateTime(at: Instant, zone: ZoneId): String = dateTime.withZone(zone).format(at)
    fun time(at: Instant, zone: ZoneId): String = time.withZone(zone).format(at)

    /** The world's shared clock, to the second, for the detailed controls. */
    fun utc(at: Instant): String = utc.format(at)

    /** "Today, 18:42", "Tomorrow, 06:10", "Yesterday, 21:05" or the full date, on the phone's clock. */
    fun dayAndTime(at: Instant, now: Instant, zone: ZoneId): String {
        val d = at.atZone(zone).toLocalDate()
        val today = now.atZone(zone).toLocalDate()
        return when (d) {
            today -> "Today, ${time(at, zone)}"
            today.plusDays(1) -> "Tomorrow, ${time(at, zone)}"
            today.minusDays(1) -> "Yesterday, ${time(at, zone)}"
            else -> dateTime(at, zone)
        }
    }

    fun pace(speed: Double, following: Boolean): String = when {
        following -> ""
        speed == 0.0 -> " · paused"
        speed != 1.0 -> " · ×${speed.toInt()} speed"
        else -> ""
    }

    /**
     * The label above the scene. Anything that is not the real time passing right now starts with
     * "Simulated time", so a prediction, an earlier moment, a pause or a replay cannot be taken for now.
     */
    fun badge(kind: ExploreTimeKind, at: Instant, wallNow: Instant, zone: ZoneId, speed: Double, following: Boolean): String {
        val pace = pace(speed, following)
        if (following) return "Now"
        return "Simulated time · " + when (kind) {
            ExploreTimeKind.NOW -> "Now$pace"
            ExploreTimeKind.PREDICTION -> "Prediction · ${dayAndTime(at, wallNow, zone)}$pace"
            ExploreTimeKind.EARLIER -> "Earlier · ${dayAndTime(at, wallNow, zone)}$pace"
            ExploreTimeKind.REPLAY -> "Replay · ${dateTime(at, zone)}$pace"
        }
    }
}
