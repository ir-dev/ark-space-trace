package ark.spacetrace.app.feature.objects

import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.ObjectType
import ark.spacetrace.catalog.OpsStatus
import ark.spacetrace.orbit.IlluminatedInterval
import ark.spacetrace.orbit.OrbitFamily
import ark.spacetrace.orbit.Pass
import ark.spacetrace.orbit.PassVisibility
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * What the object-details, passes and search screens say, in one place for review and later
 * translation. Rules (brief §5 OBJECT DETAILS): a purpose only when the catalogue data support it,
 * otherwise "We do not have that detail"; type and status always separate; launch and owner only as
 * the catalogue gives them; no size or mass unless sourced (the catalogue has none).
 */
object ObjectWords {
    const val NO_DETAIL = "We do not have that detail."

    const val ISS_ID = 25544L
    const val CSS_ID = 48274L

    /**
     * A child-friendly purpose, from what the catalogue really says: the provider group the record
     * was downloaded from (CelesTrak groups) and the provider's object type. Never guessed from the
     * name. Group meanings: CelesTrak "Current GP Element Sets" page (read 2026-12-02).
     */
    fun purpose(o: CatalogObject): String = when {
        o.id == ISS_ID -> "This is the International Space Station, a home and science lab where astronauts live and work."
        o.id == CSS_ID -> "This is the core module of China's space station, where astronauts live and work."
        "stations" in o.groups -> "It is listed with the space stations. It may be part of a station, a spacecraft visiting one, or a small satellite sent out from one."
        "gps-ops" in o.groups -> "It is a GPS navigation satellite. Its radio signals help phones and cars work out where they are."
        "weather" in o.groups -> "It is a weather satellite. Satellites like it watch clouds, storms and the weather."
        "science" in o.groups -> "It is a science satellite, built to study space, the Sun or Earth."
        // The group holds the pieces AND the satellite they broke from (which the catalogue lists as a payload).
        "iridium-33-debris" in o.groups && o.type == ObjectType.DEBRIS -> "It is a piece of debris from Iridium 33, a satellite that crashed into an old satellite, Cosmos 2251, in 2009."
        "iridium-33-debris" in o.groups && o.type == ObjectType.PAYLOAD -> "It is Iridium 33, a communications satellite. In 2009 it crashed into an old satellite, Cosmos 2251, and many pieces broke off."
        o.type == ObjectType.ROCKET_BODY -> "It is a used rocket part left in orbit after a launch."
        o.type == ObjectType.DEBRIS -> "It is a piece of space debris. We do not know more about where it came from."
        else -> NO_DETAIL
    }

    /** A note for the brightest-objects group, which says nothing about purpose. */
    fun brightNote(o: CatalogObject): String? =
        if ("visual" in o.groups) "It is on a list of the brighter objects, which are easier to spot when the sky is dark." else null

    /** The lesson that explains this kind of object (brief §6: link lessons from object cards). */
    fun lessonFor(o: CatalogObject): Pair<String, String> = when {
        o.id == ISS_ID || o.id == CSS_ID || "stations" in o.groups -> "the-space-station" to "Learn about space stations"
        "gps-ops" in o.groups -> "satellite-navigation" to "Learn how navigation satellites help"
        "weather" in o.groups -> "satellite-jobs" to "Learn what satellites do"
        o.type == ObjectType.DEBRIS -> "what-is-space-debris" to "Learn what space debris is"
        o.type == ObjectType.ROCKET_BODY -> "getting-to-space" to "Learn how rockets get to space"
        else -> "satellite-jobs" to "Learn what satellites do"
    }

    /**
     * SATCAT owner codes (CelesTrak satcat-format.php, "SOURCE"), the common ones in plain words.
     * Anything else is shown as the catalogue's own code rather than guessed.
     */
    private val owners = mapOf(
        "US" to "United States",
        "CIS" to "Russia or the former Soviet Union",
        "PRC" to "China",
        "JPN" to "Japan",
        "ESA" to "European Space Agency",
        "EUME" to "EUMETSAT (European weather satellites)",
        "FR" to "France",
        "CA" to "Canada",
        "IND" to "India",
        "ISS" to "International Space Station partners",
        "SKOR" to "South Korea",
        "GER" to "Germany",
        "ARGN" to "Argentina",
        "IT" to "Italy",
        "UK" to "United Kingdom",
    )

    fun ownerName(code: String?): String? = code?.trim()?.takeIf { it.isNotEmpty() }?.let { owners[it] ?: "catalogue code $it" }

    /** SATCAT launch-site codes, the common ones; others stay as their code. */
    private val sites = mapOf(
        "AFETR" to "Cape Canaveral, USA",
        "AFWTR" to "Vandenberg, USA",
        "TYMSC" to "Baikonur, Kazakhstan",
        "PKMTR" to "Plesetsk, Russia",
        "VOSTO" to "Vostochny, Russia",
        "JSC" to "Jiuquan, China",
        "XSC" to "Xichang, China",
        "TSC" to "Taiyuan, China",
        "WSC" to "Wenchang, China",
        "FRGUI" to "Kourou, French Guiana",
        "SRILR" to "Sriharikota, India",
        "TNSTA" to "Tanegashima, Japan",
        "WLPIS" to "Wallops Island, USA",
    )

    fun launchSiteName(code: String?): String? = code?.trim()?.takeIf { it.isNotEmpty() }?.let { sites[it] ?: "site code $it" }

    /** "20 November 1998" from the catalogue's ISO date; the raw text if it is not a date. */
    fun date(iso: String?): String? {
        val s = iso?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { LocalDate.parse(s.take(10)).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) }.getOrDefault(s)
    }

    fun launch(o: CatalogObject): String? {
        val d = date(o.launchDate)
        val site = launchSiteName(o.launchSite)
        return when {
            d != null && site != null -> "Launched on $d from $site."
            d != null -> "Launched on $d."
            site != null -> "Launched from $site."
            else -> null
        }
    }

    /** For objects the catalogue says came back down: the honest sentence, with its date if known. */
    fun cameDown(o: CatalogObject): String? =
        if (o.opsStatus == OpsStatus.DECAYED || o.decayDate != null) {
            val d = date(o.decayDate)
            if (d != null) "It came back down into Earth's air on $d, so it is no longer in orbit." else "It came back down into Earth's air, so it is no longer in orbit."
        } else null

    fun familyName(f: OrbitFamily): String = when (f) {
        OrbitFamily.LEO -> "Low Earth orbit"
        OrbitFamily.MEO -> "Medium Earth orbit"
        OrbitFamily.GEO -> "Geostationary orbit (stays over one place)"
        OrbitFamily.GSO_INCLINED -> "Geosynchronous orbit (traces a daily loop)"
        OrbitFamily.HEO -> "Long oval orbit"
        OrbitFamily.UNKNOWN -> "Orbit of another kind"
    }

    fun km(v: Double): String = if (v >= 100) "${grouped(v.roundToInt())} km" else "${fmt(v, 1)} km"

    /** Same precision as the Explore card (ExploreWords.speed), so one object never shows two speeds. */
    fun speed(kmS: Double): String = "${fmt(kmS, 2)} km per second (about ${grouped((kmS * 36).roundToInt() * 100)} km per hour)"

    fun minutes(m: Double): String = when {
        m < 120 -> "${m.roundToInt()} minutes"
        m < 48 * 60 -> "${fmt(m / 60.0, 1)} hours"
        else -> "${fmt(m / 1440.0, 1)} days"
    }

    fun grouped(v: Int): String = String.format(Locale.getDefault(), "%,d", v)
    fun fmt(v: Double, d: Int): String = String.format(Locale.getDefault(), "%.${d}f", v)

    // ------------------------------------------------------------------------------- passes

    /** Short label for a pass's outlook. "Might be seen" is as far as the app goes (brief §5 PASSES). */
    fun passTag(v: PassVisibility): String = when (v) {
        PassVisibility.LIKELY_VISIBLE -> "Might be seen"
        PassVisibility.NOT_SUNLIT -> "In Earth's shadow"
        PassVisibility.SKY_TOO_BRIGHT -> "Sky too bright"
        PassVisibility.LOW_ONLY -> "Stays low"
        PassVisibility.UNKNOWN -> "Can't tell"
    }

    /**
     * Sunlight during a pass, in words: whole pass, never, or the sunlit stretches with times.
     * Intervals come from PassPredictor (centre of the Sun visible from the object).
     */
    fun sunlight(pass: Pass, windowStart: Instant, windowEnd: Instant, zone: ZoneId): String {
        val start = pass.rise?.at ?: windowStart
        val end = pass.set?.at ?: windowEnd
        val lit = pass.sunlitIntervals
        if (lit.isEmpty()) return "It is in Earth's shadow for the whole pass."
        if (lit.size == 1 && covers(lit[0], start, end)) return "It is in sunlight for the whole pass."
        val parts = lit.joinToString(" and ") { "${time(it.start, zone)} to ${time(it.end, zone)}" }
        return "It is in sunlight from $parts, and in Earth's shadow the rest of the time."
    }

    private fun covers(i: IlluminatedInterval, start: Instant, end: Instant): Boolean =
        !i.start.isAfter(start.plusSeconds(1)) && !i.end.isBefore(end.minusSeconds(1))

    private val timeFmt = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
    fun time(at: Instant, zone: ZoneId): String = timeFmt.withZone(zone).format(at)

    /** Duration of a pass in whole minutes, at least 1, or null when it is cut by the search window. */
    fun durationMinutes(pass: Pass): Int? {
        val r = pass.rise?.at ?: return null
        val s = pass.set?.at ?: return null
        return ((s.epochSecond - r.epochSecond) / 60.0).roundToInt().coerceAtLeast(1)
    }
}
