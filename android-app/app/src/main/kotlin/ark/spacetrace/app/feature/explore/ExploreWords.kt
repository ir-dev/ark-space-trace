package ark.spacetrace.app.feature.explore

import ark.spacetrace.app.data.EarthPictures
import ark.spacetrace.app.data.EarthStyle
import ark.spacetrace.app.data.RealEarthPicture
import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.orbit.EpochSpan
import ark.spacetrace.orbit.Illumination
import ark.spacetrace.orbit.OrbitFamily
import ark.spacetrace.sky.scene.SceneScale
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Every sentence the Explore screen says to a child, in one place so it can be reviewed and later
 * localised. Rules (brief §4): short sentences, one idea each, and nothing the data cannot keep.
 * The scene is a prediction from orbit data, never a live picture.
 */
object ExploreWords {
    const val TITLE = "Explore around Earth"
    const val MARKERS_ENLARGED = "Object markers are enlarged"
    const val DEMO_DATA = "Demo data"

    const val MARKERS_ENLARGED_WHY =
        "Object markers are enlarged. A real satellite is far too small to see from this far away: most would be much smaller than one dot of your screen."

    const val PREDICTION_NOT_PICTURE =
        "This is a drawing made from orbit data. It is a prediction of where things are, not a photo or a live picture from space."

    fun scaleTag(scale: SceneScale): String = when (scale) {
        SceneScale.OVERVIEW -> "Overview: far distances are squeezed"
        SceneScale.TRUE_SCALE -> "True scale: real distances"
    }

    fun scaleExplain(scale: SceneScale): String = when (scale) {
        SceneScale.OVERVIEW -> "Overview squeezes far distances so that near and far orbits fit on one screen. " +
            "Things close to Earth are drawn at almost their real height. Far ones are drawn much nearer than they really are."
        SceneScale.TRUE_SCALE -> "True scale draws every distance as it really is. The far ring of satellites is about 6.6 Earth-radii from Earth's centre, " +
            "so you may need to zoom out to find it. Only the markers are still enlarged."
    }

    /** The tag on the scene that says what the Earth's face is: a real day (always with its date) or the map. */
    fun earthTag(style: EarthStyle, picture: RealEarthPicture): String = when (style) {
        EarthStyle.REAL_DAY -> "Real picture of Earth: ${EarthPictures.dayWords(picture.day)}"
        EarthStyle.MAP -> "Map of Earth without clouds"
    }

    fun earthExplain(style: EarthStyle, picture: RealEarthPicture): String = when (style) {
        EarthStyle.REAL_DAY -> "This is how Earth looked from space on ${EarthPictures.dayWords(picture.day)}. " +
            "A weather satellite took it in strips as it flew round and round, and the strips were joined together. " +
            "The clouds are from that day. They are not today's weather. " +
            "Where it was dark all day, near one of the poles, the map shows through."
        EarthStyle.MAP -> "This map was made from many satellite pictures, with the clouds taken out, so you can find land and sea. " +
            "It shows how the land looks at this time of year: where there is snow, and where it is green."
    }

    const val EARTH_NIGHT_EXPLAIN =
        "On the night side you can see the lights of towns and cities. They were photographed on other nights and added here."

    const val EARTH_NEWER_OFF = "A grown-up can switch on newer pictures in the grown-ups' area."
    const val EARTH_NEWER_ON = "The app looks for a newer picture about once a day, on Wi-Fi."

    const val SEE_THROUGH_TAG = "See-through Earth: empty shapes are behind Earth"

    const val SEE_THROUGH_EXPLAIN =
        "Earth is solid, so it really hides everything behind it. See-through shows those hidden things too, as empty shapes, so you can find them."

    fun regionName(r: OrbitRegion): String = when (r) {
        OrbitRegion.LOW -> "Low orbit"
        OrbitRegion.MEDIUM -> "Medium orbit"
        OrbitRegion.HIGH -> "High orbit"
        OrbitRegion.OTHER -> "Other orbits"
    }

    fun regionExplain(r: OrbitRegion): String = when (r) {
        OrbitRegion.LOW -> "up to 2,000 km above the ground"
        OrbitRegion.MEDIUM -> "between low and high"
        OrbitRegion.HIGH -> "one lap a day, about 35,800 km up (geostationary and its neighbours)"
        OrbitRegion.OTHER -> "long ovals, and orbits we cannot name"
    }

    fun familyName(f: OrbitFamily): String = when (f) {
        OrbitFamily.LEO -> "Low Earth orbit"
        OrbitFamily.MEO -> "Medium Earth orbit"
        OrbitFamily.GEO -> "Geostationary orbit (stays above one place)"
        OrbitFamily.GSO_INCLINED -> "Geosynchronous orbit (one lap a day, drawing a loop)"
        OrbitFamily.HEO -> "Long oval orbit"
        OrbitFamily.UNKNOWN -> "An orbit of another kind"
    }

    fun light(i: Illumination): String = when (i) {
        Illumination.SUNLIT -> "In sunlight"
        Illumination.PENUMBRA -> "At the edge of Earth's shadow"
        Illumination.UMBRA -> "In Earth's shadow"
        Illumination.UNKNOWN -> "Sunlight unknown"
    }

    /** Why an object has no place in the scene at the time shown. Never a guess at where it might be. */
    const val NO_POSITION =
        "The orbit data for this one do not reach the time shown, so we do not draw it. Guessing would put it in the wrong place."

    const val NO_ELEMENTS = "We cannot work out where it is: there are no usable orbit data for it."

    /** Freshness of the orbit data at the time shown, in words. */
    fun span(s: EpochSpan): String = when (s) {
        EpochSpan.FRESH -> "The orbit data are fresh for this time."
        EpochSpan.AGING -> "The orbit data are a few days from this time, so the position may be a little off."
        EpochSpan.STALE -> "The orbit data are far from this time, so the position may be quite far off."
        EpochSpan.UNSUPPORTED -> NO_POSITION
    }

    /** "Orbit data from 2 days before the time shown" — the age of the element set against the scene's time. */
    fun elementAge(epoch: Instant, at: Instant): String {
        val hours = Duration.between(epoch, at).toMinutes() / 60.0
        val size = abs(hours)
        val amount = when {
            size < 1.0 -> "less than an hour"
            size < 36.0 -> "${size.roundToInt()} hours"
            else -> "${(size / 24.0).roundToInt()} days"
        }
        return if (hours >= 0) "Orbit data measured $amount before the time shown." else "Orbit data measured $amount after the time shown."
    }

    fun shortName(o: CatalogObject): String {
        val n = o.name.trim()
        val cut = n.indexOf(" (")
        val base = (if (cut in 3..24) n.substring(0, cut) else n).trim()
        return if (base.length > 22) base.take(21) + "…" else base
    }

    fun km(v: Double): String = if (abs(v) >= 100) "${grouped(v.roundToLong())} km" else "${oneDecimal(v)} km"

    /** A rounded height for a sentence: "about 420 km", "about 20,200 km". */
    fun aboutKm(v: Double): String {
        val step = if (v < 1000.0) 10.0 else 100.0
        return "about ${grouped((v / step).roundToLong() * step.toLong())} km"
    }

    fun speed(kmPerSecond: Double): String =
        "${twoDecimals(kmPerSecond)} km every second (about ${grouped((kmPerSecond * 3600.0 / 100.0).roundToLong() * 100)} km/h)"

    fun grouped(v: Long): String = String.format(Locale.getDefault(), "%,d", v)
    fun oneDecimal(v: Double): String = String.format(Locale.getDefault(), "%.1f", v)
    fun twoDecimals(v: Double): String = String.format(Locale.getDefault(), "%.2f", v)

    /** "18° north, 40° east" for the spoken summary of the view. */
    fun place(latitudeDeg: Double, longitudeDeg: Double): String {
        val lat = latitudeDeg.roundToInt()
        val lon = longitudeDeg.roundToInt()
        val ns = when { lat > 0 -> "$lat° north"; lat < 0 -> "${-lat}° south"; else -> "the equator" }
        val ew = when { lon > 0 -> "$lon° east"; lon < 0 -> "${-lon}° west"; else -> "0° east" }
        return "$ns, $ew"
    }

    fun things(n: Int): String = if (n == 1) "1 thing" else "$n things"
}
