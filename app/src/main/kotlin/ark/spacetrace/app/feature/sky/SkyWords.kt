package ark.spacetrace.app.feature.sky

import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.ObjectType
import ark.spacetrace.catalog.OpsStatus
import ark.spacetrace.orbit.EpochSpan
import ark.spacetrace.orbit.PassVisibility
import ark.spacetrace.sky.Compass
import ark.spacetrace.sky.SkyVisibility
import kotlin.math.roundToInt

/**
 * Every sentence the Sky screen says to a child, in one place so it can be reviewed and later
 * localised. Rules (brief §4): short sentences, one idea each, no promises the data cannot keep.
 * A prediction is never called a sighting, and "might see it" is as far as the app goes.
 */
object SkyWords {
    fun typeName(t: ObjectType): String = when (t) {
        ObjectType.PAYLOAD -> "Satellite"
        ObjectType.ROCKET_BODY -> "Rocket part"
        ObjectType.DEBRIS -> "Space debris"
        ObjectType.UNKNOWN, ObjectType.NOT_PROVIDED -> "Unknown type"
    }

    /** The catalogue's own term, shown in "More detail" next to the friendly one. */
    fun typeFormal(t: ObjectType): String = when (t) {
        ObjectType.PAYLOAD -> "payload"
        ObjectType.ROCKET_BODY -> "rocket body"
        ObjectType.DEBRIS -> "debris"
        ObjectType.UNKNOWN -> "unknown (as the catalogue says)"
        ObjectType.NOT_PROVIDED -> "not given by the catalogue"
    }

    fun statusName(s: OpsStatus): String = when (s) {
        OpsStatus.OPERATIONAL -> "Working"
        OpsStatus.PARTIALLY_OPERATIONAL -> "Partly working"
        OpsStatus.BACKUP -> "Backup, ready to help"
        OpsStatus.SPARE -> "Spare"
        OpsStatus.EXTENDED_MISSION -> "Still working (extra time)"
        OpsStatus.NONOPERATIONAL -> "Not working any more"
        OpsStatus.DECAYED -> "Came back down"
        OpsStatus.UNKNOWN, OpsStatus.NOT_PROVIDED -> "We do not know"
    }

    /** Filter chip labels. Each also has a shape in the chart and the legend, never colour alone. */
    fun filterName(key: String): String = when (key) {
        "payload" -> "Satellites"
        "rocket_body" -> "Rocket parts"
        "debris" -> "Debris"
        else -> "Unknown type"
    }

    fun filterKey(t: ObjectType): String = when (t) {
        ObjectType.PAYLOAD -> "payload"
        ObjectType.ROCKET_BODY -> "rocket_body"
        ObjectType.DEBRIS -> "debris"
        ObjectType.UNKNOWN, ObjectType.NOT_PROVIDED -> "unknown"
    }

    fun direction(azimuthDeg: Double): String = Compass.point(azimuthDeg).words

    /** "42° up, towards the South-West" — elevation in whole degrees, direction in words. */
    fun whereInSky(azimuthDeg: Double, elevationDeg: Double): String {
        val up = elevationDeg.roundToInt()
        val height = when {
            elevationDeg >= 80 -> "almost straight up"
            elevationDeg >= 45 -> "high up ($up°)"
            elevationDeg >= 15 -> "$up° up"
            else -> "low down ($up° up)"
        }
        return if (elevationDeg >= 80) height else "$height, towards the ${direction(azimuthDeg)}"
    }

    /**
     * One sentence for each visibility state (brief §5 SKY: being up is not a visibility promise).
     * [live] is false while the sky shows a prediction, an earlier sky or a replay: the sentence
     * then talks about "that time", never "now".
     */
    fun visibility(v: SkyVisibility, type: ObjectType?, live: Boolean = true): String {
        val now = if (live) "now" else "at that time"
        return when (v) {
            SkyVisibility.POTENTIALLY_VISIBLE -> (if (live) "It is" else "At that time it is") +
                " in sunlight and your sky is dark, so it might be seen as a moving dot of light, if it is bright enough." +
                if (type == ObjectType.DEBRIS) " Most debris is too small and faint to see." else ""
            SkyVisibility.ABOVE_HORIZON_BRIGHT_SKY -> "It is above the horizon, but the sky is too bright to see it $now."
            SkyVisibility.ABOVE_HORIZON_LOW -> "It is low down near the horizon. Trees, hills and buildings may hide it."
            SkyVisibility.NOT_SUNLIT -> "It is in Earth's shadow, so no sunlight shines on it ${if (live) "right now" else "at that time"}. It is very hard to see."
            SkyVisibility.UNKNOWN -> "We can't tell if sunlight is reaching it ${if (live) "right now" else "at that time"}."
            SkyVisibility.BELOW_HORIZON -> "It is below the horizon, on the other side of Earth from your city. Earth is in the way."
        }
    }

    /** Short form for lists. */
    fun visibilityShort(v: SkyVisibility): String = when (v) {
        SkyVisibility.POTENTIALLY_VISIBLE -> "Might be seen"
        SkyVisibility.ABOVE_HORIZON_BRIGHT_SKY -> "Sky too bright"
        SkyVisibility.ABOVE_HORIZON_LOW -> "Low down"
        SkyVisibility.NOT_SUNLIT -> "In Earth's shadow"
        SkyVisibility.UNKNOWN -> "Visibility unknown"
        SkyVisibility.BELOW_HORIZON -> "Below the horizon"
    }

    /** A whole sentence, so it reads the same after "highest 40° up." and in the pass list. */
    fun passVisibility(v: PassVisibility): String = when (v) {
        PassVisibility.LIKELY_VISIBLE -> "It might be seen, if it is bright enough."
        PassVisibility.NOT_SUNLIT -> "It is in Earth's shadow the whole time, so it is very hard to see."
        PassVisibility.SKY_TOO_BRIGHT -> "The sky is too bright then to see it."
        PassVisibility.LOW_ONLY -> "It stays low down, near the horizon."
        PassVisibility.UNKNOWN -> "We can't tell if sunlight will reach it."
    }

    /** Freshness of the orbit data, in words. Age is a freshness signal, not an error size. */
    fun span(s: EpochSpan): String = when (s) {
        EpochSpan.FRESH -> "The orbit data are fresh."
        EpochSpan.AGING -> "The orbit data are a few days old, so the position may be a little off."
        EpochSpan.STALE -> "The orbit data are old, so the position may be quite far off."
        EpochSpan.UNSUPPORTED -> "The orbit data are too old to show where it is."
    }

    /** Which lesson explains this kind of object (brief §6: link lessons from real object cards). */
    fun lessonFor(o: CatalogObject): Pair<String, String> = when {
        o.id == ISS_ID || "stations" in o.groups -> "the-space-station" to "Learn about space stations"
        o.type == ObjectType.DEBRIS -> "what-is-space-debris" to "Learn what space debris is"
        o.type == ObjectType.ROCKET_BODY -> "getting-to-space" to "Learn how rockets get to space"
        else -> "satellite-jobs" to "Learn what satellites do"
    }

    const val ISS_ID = 25544L

    const val PREDICTION_NOT_SIGHTING =
        "The app predicts where it should be from orbit data. It does not see it, and a dot on the screen is not a sighting."
}
