package ark.spacetrace.learning.labs

/** The three example orbits of the clean-space lab. */
enum class OrbitRegion {
    /** A low orbit, about 400 km up. */
    LEO_LOW,

    /** A higher low-Earth orbit, about 1200 km up. */
    LEO_HIGH,

    /** Geostationary orbit, about 36 000 km up. */
    GEO,
}

/** What could be done with a satellite when its work is over. */
enum class DisposalChoice { LEAVE_IT, LOWER_IT_FOR_DRAG, CONTROLLED_REENTRY, GRAVEYARD_ORBIT }

/**
 * How well a choice fits an orbit, according to the cited sources. This is a description, not a
 * score: nothing is added up and nobody wins.
 */
enum class Suitability(override val english: String) : LabExplanation {
    GOOD_CHOICE("This plan fits this orbit well."),
    POSSIBLE("This plan can work in this orbit."),
    NOT_SUITABLE("This plan does not fit this orbit."),
    NOT_POSSIBLE_HERE("This plan cannot work in this orbit."),
}

/**
 * Something the lab's statements are based on.
 *
 * @property supports what this source is used for in the lab.
 * @property quote the exact sentence(s) read on the page.
 * @property readOn the date the page was read, ISO format.
 */
data class LabSource(
    val id: String,
    val title: String,
    val publisher: String,
    val url: String,
    val supports: String,
    val quote: String = "",
    val readOn: String = "",
)

/** One row of the "how long does it stay up by itself?" table. */
data class DecayBand(val altitude: String, val staysUp: String, val sourceId: String)

/**
 * What the lab says about one choice in one orbit.
 *
 * @property summary one or two short sentences for the child.
 * @property naturalDecayBand how long an object in this orbit stays up if nothing is done, in the
 *   source's own rough words ("several years", "1,000 years or more").
 * @property notes extra short points, each backed by [sourceIds].
 * @property sourceIds ids of entries in [CleanSpaceLab.sources].
 * @property howLongItStays one or two short sentences answering "how long might it stay up?".
 * @property whereItEndsUp one or two short sentences answering "where does it end up?".
 */
data class CleanSpaceOutcome(
    val region: OrbitRegion,
    val choice: DisposalChoice,
    val suitable: Suitability,
    val summary: String,
    val naturalDecayBand: String?,
    val notes: List<String>,
    val sourceIds: List<String>,
    val howLongItStays: String,
    val whereItEndsUp: String,
) {
    /** Default English explanation: the summary. */
    fun explain(): String = summary

    /**
     * The whole result in words a child can read: whether the plan fits, what happens, how long
     * the satellite might stay up and where it ends up.
     */
    fun describe(): String = listOf(suitable.english, summary, howLongItStays, whereItEndsUp).joinToString(" ")
}

/**
 * CLEAN-SPACE LAB. Compare ideas for what to do with a satellite at the end of its work, in three
 * example orbits.
 *
 * This is an educational scenario only. It never moves, clears or commands any real object, it
 * gives no operating instructions, and it has no scores and no competition.
 *
 * There is no simulation here: every statement is taken from the pages listed in [sources], which
 * were read on 2026-12-02 and are quoted in `docs/labs.md`. Times are given only in the sources' own
 * rough bands; the lab adds no numbers of its own. No Earth constants are used.
 */
object CleanSpaceLab {
    private const val READ_ON = "2026-12-02"

    const val SRC_LIFETIME = "nasa-odpo-faq-lifetime"
    const val SRC_REENTRY_RISK = "nasa-odpo-faq-reentry-risk"
    const val SRC_GEO_GRAVEYARD = "nasa-odpo-faq-geo"
    const val SRC_NASA_REENTRY = "nasa-odpo-reentry"
    const val SRC_ESA_REENTRY = "esa-reentry"
    const val SRC_ESA_MITIGATION = "esa-mitigation"
    const val SRC_UN_LEO = "un-copuos-guideline-6"
    const val SRC_UN_GEO = "un-copuos-guideline-7"

    /** The pages the lab's statements come from, each with the sentence(s) relied on. */
    val sources: List<LabSource> = listOf(
        LabSource(
            id = SRC_LIFETIME,
            title = "Frequently Asked Questions, no. 12: How long will orbital debris remain in Earth orbit?",
            publisher = "NASA Orbital Debris Program Office",
            url = "https://orbitaldebris.jsc.nasa.gov/faq/",
            supports = "How long objects stay in orbit by themselves at different heights.",
            quote = "The higher the altitude, the longer orbital debris typically remains in Earth orbit. " +
                "Debris in orbits below 373 miles (600 kilometers) normally falls back to Earth within several years. " +
                "At altitudes of 497 miles (800 kilometers), orbital decay often takes centuries. " +
                "Above 621 miles (1,000 kilometers), orbital debris normally continues orbiting Earth for 1,000 years or more.",
            readOn = READ_ON,
        ),
        LabSource(
            id = SRC_REENTRY_RISK,
            title = "Frequently Asked Questions, no. 13: Is reentering debris a risk to people and property on Earth?",
            publisher = "NASA Orbital Debris Program Office",
            url = "https://orbitaldebris.jsc.nasa.gov/faq/",
            supports = "Most debris does not survive re-entry; what survives most likely falls in an ocean or empty area.",
            quote = "Most orbital debris does not survive the severe heating that occurs during reentry. " +
                "Surviving debris will most likely fall into an ocean or sparsely populated area. " +
                "Although reentering debris can pose a risk to people and property, the likelihood of debris striking an individual is unlikely.",
            readOn = READ_ON,
        ),
        LabSource(
            id = SRC_GEO_GRAVEYARD,
            title = "Frequently Asked Questions, no. 14: What about orbital debris in the geostationary orbit near 36,000 km " +
                "altitude where many telecommunications and meteorological spacecraft operate?",
            publisher = "NASA Orbital Debris Program Office",
            url = "https://orbitaldebris.jsc.nasa.gov/faq/",
            supports = "Many satellites share geostationary orbit; old ones are moved up into graveyard orbits.",
            quote = "To help preserve the geosynchronous region, spacecraft operators typically move spacecraft nearing " +
                "the end of their missions into disposal graveyard orbits above the geosynchronous region.",
            readOn = READ_ON,
        ),
        LabSource(
            id = SRC_NASA_REENTRY,
            title = "Debris Reentry",
            publisher = "NASA Orbital Debris Program Office",
            url = "https://orbitaldebris.jsc.nasa.gov/reentry/",
            supports = "Lowering an orbit speeds up decay but cannot choose the landing place; controlled entry can, " +
                "at the cost of more propellant. Some parts survive re-entry.",
            quote = "One way to accelerate orbital decay is to lower the perigee altitude so that atmospheric drag will " +
                "cause the spacecraft to enter the Earth’s atmosphere more rapidly. However, in such cases the surviving " +
                "debris impact footprint cannot be guaranteed to avoid inhabited landmasses. Controlled entry normally " +
                "is achieved by using more propellant with a larger propulsion system to cause the spacecraft to enter " +
                "the atmosphere at a steeper flight path angle. The vehicle will then enter the atmosphere at a more " +
                "precise latitude and longitude, and the debris footprint can be positioned over an uninhabited region, " +
                "generally located in the ocean. [...] After spacecraft (or parent body) breakup, individual components, " +
                "or fragments, will continue to lose altitude and receive aeroheating until they either demise or " +
                "survive to impact the Earth.",
            readOn = READ_ON,
        ),
        LabSource(
            id = SRC_ESA_REENTRY,
            title = "Reentry and collision avoidance",
            publisher = "European Space Agency (ESA)",
            url = "https://www.esa.int/Space_Safety/Space_Debris/Reentry_and_collision_avoidance",
            supports = "Fragments of large or dense spacecraft may reach the ground; ESA's ATV craft made controlled " +
                "re-entries over the South Pacific Ocean.",
            quote = "In the case of a large or a very compact and dense spacecraft, and especially when a large amount of " +
                "high-melting-point material such as stainless steel or titanium is involved, fragments of the object " +
                "may reach the ground. [...] ESA’s five Automated Transport Vehicle (ATV) missions all performed " +
                "controlled and safe reentries into an uninhabited area in the South Pacific Ocean.",
            readOn = READ_ON,
        ),
        LabSource(
            id = SRC_ESA_MITIGATION,
            title = "Mitigating space debris generation",
            publisher = "European Space Agency (ESA)",
            url = "https://www.esa.int/Space_Safety/Space_Debris/Mitigating_space_debris_generation",
            supports = "Less time in orbit means less chance of a collision; the ERS-2 example of lowering an orbit.",
            quote = "The less time an object is in orbit, the smaller the chance that it will collide with another object " +
                "and create further debris. [...] In 2011, ESA carried out end-of mission operations for its European " +
                "Remote Sensing (ERS-2) satellite, which had been operational for over 16 years. During these operations, " +
                "the remaining orbital lifetime was significantly reduced from more than 200 years to well below 15 years, " +
                "and all residual fuel was consumed.",
            readOn = READ_ON,
        ),
        LabSource(
            id = SRC_UN_LEO,
            title = "Space Debris Mitigation Guidelines of the Committee on the Peaceful Uses of Outer Space, Guideline 6",
            publisher = "United Nations Office for Outer Space Affairs",
            url = "https://www.unoosa.org/pdf/publications/st_space_49E.pdf",
            supports = "Satellites in low orbits should be removed from orbit at the end of their mission.",
            quote = "Spacecraft and launch vehicle orbital stages that have terminated their operational phases in orbits " +
                "that pass through the LEO region should be removed from orbit in a controlled fashion. If this is not " +
                "possible, they should be disposed of in orbits that avoid their long-term presence in the LEO region.",
            readOn = READ_ON,
        ),
        LabSource(
            id = SRC_UN_GEO,
            title = "Space Debris Mitigation Guidelines of the Committee on the Peaceful Uses of Outer Space, Guideline 7",
            publisher = "United Nations Office for Outer Space Affairs",
            url = "https://www.unoosa.org/pdf/publications/st_space_49E.pdf",
            supports = "Satellites near geostationary orbit should be left above it, where they will not return to it.",
            quote = "For space objects in or near the GEO region, the potential for future collisions can be reduced by " +
                "leaving objects at the end of their mission in an orbit above the GEO region such that they will not " +
                "interfere with, or return to, the GEO region.",
            readOn = READ_ON,
        ),
    )

    /** NASA's rough bands for how long debris stays up by itself, in NASA's own words. */
    val decayBands: List<DecayBand> = listOf(
        DecayBand("below 600 km", "several years", SRC_LIFETIME),
        DecayBand("about 800 km", "centuries", SRC_LIFETIME),
        DecayBand("above 1,000 km", "1,000 years or more", SRC_LIFETIME),
    )

    /** `default` opens on the low orbit; the other keys name each orbit. */
    val presets: Map<String, OrbitRegion> = linkedMapOf(
        "default" to OrbitRegion.LEO_LOW,
        "leo-low" to OrbitRegion.LEO_LOW,
        "leo-high" to OrbitRegion.LEO_HIGH,
        "geo" to OrbitRegion.GEO,
    )

    /** The example height of each orbit, km above the ground (round numbers chosen by the lab). */
    fun exampleAltitudeKm(region: OrbitRegion): Double = when (region) {
        OrbitRegion.LEO_LOW -> 400.0
        OrbitRegion.LEO_HIGH -> 1200.0
        OrbitRegion.GEO -> 35_786.0
    }

    /**
     * How long an object in this orbit stays up if nothing is done, in NASA's rough words.
     * The low orbit is in NASA's "below 600 km" band; the other two are in its "above 1,000 km" band.
     */
    fun naturalDecayBand(region: OrbitRegion): String = when (region) {
        OrbitRegion.LEO_LOW -> "several years"
        OrbitRegion.LEO_HIGH, OrbitRegion.GEO -> "1,000 years or more"
    }

    private const val SOME_PARTS_SURVIVE = "Most of it burns up on the way down, but some strong parts can reach the ground or sea."
    private const val LESS_TIME_IS_SAFER = "The less time it spends in orbit, the smaller the chance it hits something and makes more debris."
    private const val NOBODY_PICKS_THE_PLACE = "Nobody can choose where the leftover pieces come down."
    private const val ERS2_EXAMPLE = "A real example is ESA's ERS-2 satellite. In 2011 its last fuel was used to cut its time in orbit from over 200 years to under 15."
    private const val FALLS_BACK_ANYWHERE = "It falls back into the air. Nobody can choose where the leftover pieces come down."
    private const val USES_FUEL = "This takes fuel, so some must be kept until the end."

    /** What the lab says about [choice] for a satellite in [region]. Every pair has an answer. */
    fun outcome(region: OrbitRegion, choice: DisposalChoice): CleanSpaceOutcome {
        val band = naturalDecayBand(region)
        fun make(
            suitable: Suitability, summary: String, stays: String, endsUp: String,
            notes: List<String>, sourceIds: List<String>,
        ) = CleanSpaceOutcome(region, choice, suitable, summary, band, notes, sourceIds, stays, endsUp)

        return when (region) {
            OrbitRegion.LEO_LOW -> when (choice) {
                DisposalChoice.LEAVE_IT -> make(
                    Suitability.POSSIBLE,
                    "Thin air slowly drags it down. From this low orbit, that normally takes several years.",
                    "It normally comes down within several years.",
                    FALLS_BACK_ANYWHERE,
                    listOf(LESS_TIME_IS_SAFER, NOBODY_PICKS_THE_PLACE, SOME_PARTS_SURVIVE,
                        "Pieces that survive will most likely fall into an ocean or a place with few people."),
                    listOf(SRC_LIFETIME, SRC_ESA_MITIGATION, SRC_NASA_REENTRY, SRC_REENTRY_RISK, SRC_ESA_REENTRY),
                )
                DisposalChoice.LOWER_IT_FOR_DRAG -> make(
                    Suitability.GOOD_CHOICE,
                    "Dipping lower puts it in thicker air, so it comes down sooner.",
                    "It comes down sooner than if it were left alone.",
                    FALLS_BACK_ANYWHERE,
                    listOf(LESS_TIME_IS_SAFER, USES_FUEL, NOBODY_PICKS_THE_PLACE, SOME_PARTS_SURVIVE, ERS2_EXAMPLE),
                    listOf(SRC_NASA_REENTRY, SRC_ESA_MITIGATION, SRC_REENTRY_RISK, SRC_ESA_REENTRY),
                )
                DisposalChoice.CONTROLLED_REENTRY -> make(
                    Suitability.GOOD_CHOICE,
                    "A strong engine burn steers it down over a chosen empty place, usually in the ocean.",
                    "It does not stay. The team brings it down on purpose.",
                    "It comes down over a chosen empty place, usually in the ocean.",
                    listOf("This needs more fuel and a bigger engine than just dipping lower.", SOME_PARTS_SURVIVE,
                        "Any pieces that survive are aimed at a place where nobody lives.",
                        "ESA's five ATV spacecraft all came down this way, over an empty part of the South Pacific Ocean."),
                    listOf(SRC_NASA_REENTRY, SRC_UN_LEO, SRC_REENTRY_RISK, SRC_ESA_REENTRY),
                )
                DisposalChoice.GRAVEYARD_ORBIT -> make(
                    Suitability.NOT_SUITABLE,
                    "Graveyard orbits are used far away, above geostationary orbit. Satellites in low orbits are meant to come down instead.",
                    "This plan is not used for low orbits.",
                    "Low satellites are meant to come down, not to move to a graveyard orbit.",
                    listOf("International guidelines say satellites in low orbits should be removed from orbit."),
                    listOf(SRC_GEO_GRAVEYARD, SRC_UN_LEO),
                )
            }
            OrbitRegion.LEO_HIGH -> when (choice) {
                DisposalChoice.LEAVE_IT -> make(
                    Suitability.NOT_SUITABLE,
                    "The air is so thin up here that it would keep circling for 1,000 years or more.",
                    "It would stay up for 1,000 years or more.",
                    "It keeps circling Earth as debris.",
                    listOf("The longer it stays, the bigger the chance it hits something and makes more debris.",
                        "International guidelines say satellites should not be left in low orbits for a long time."),
                    listOf(SRC_LIFETIME, SRC_ESA_MITIGATION, SRC_UN_LEO),
                )
                DisposalChoice.LOWER_IT_FOR_DRAG -> make(
                    Suitability.GOOD_CHOICE,
                    "Lowering the lowest part of its orbit puts it in thicker air. Then it comes down much sooner.",
                    "It comes down much sooner. How soon depends on how low it is taken.",
                    FALLS_BACK_ANYWHERE,
                    listOf(LESS_TIME_IS_SAFER, USES_FUEL, NOBODY_PICKS_THE_PLACE, SOME_PARTS_SURVIVE, ERS2_EXAMPLE),
                    listOf(SRC_NASA_REENTRY, SRC_ESA_MITIGATION, SRC_UN_LEO, SRC_REENTRY_RISK, SRC_ESA_REENTRY),
                )
                DisposalChoice.CONTROLLED_REENTRY -> make(
                    Suitability.GOOD_CHOICE,
                    "A strong engine burn steers it down over a chosen empty place, usually in the ocean.",
                    "It does not stay. The team brings it down on purpose.",
                    "It comes down over a chosen empty place, usually in the ocean.",
                    listOf("This needs more fuel and a bigger engine than just dipping lower.", SOME_PARTS_SURVIVE,
                        "Any pieces that survive are aimed at a place where nobody lives."),
                    listOf(SRC_NASA_REENTRY, SRC_UN_LEO, SRC_REENTRY_RISK, SRC_ESA_REENTRY),
                )
                DisposalChoice.GRAVEYARD_ORBIT -> make(
                    Suitability.NOT_SUITABLE,
                    "Graveyard orbits are used far away, above geostationary orbit. Satellites in low orbits are meant to come down instead.",
                    "This plan is not used for low orbits.",
                    "Low satellites are meant to come down, not to move to a graveyard orbit.",
                    listOf("International guidelines say satellites in low orbits should be removed from orbit."),
                    listOf(SRC_GEO_GRAVEYARD, SRC_UN_LEO),
                )
            }
            OrbitRegion.GEO -> when (choice) {
                DisposalChoice.LEAVE_IT -> make(
                    Suitability.NOT_SUITABLE,
                    "It would stay for 1,000 years or more, in a ring many working satellites share.",
                    "It would stay up for 1,000 years or more.",
                    "It stays in the ring that many working satellites share.",
                    listOf("Left there, it could collide with another satellite in the future.",
                        "Operators typically move satellites out of this ring as they near the end of their work."),
                    listOf(SRC_LIFETIME, SRC_GEO_GRAVEYARD, SRC_UN_GEO),
                )
                DisposalChoice.LOWER_IT_FOR_DRAG -> make(
                    Suitability.NOT_POSSIBLE_HERE,
                    "Air drag cannot help this far from Earth. Things this high stay up for 1,000 years or more.",
                    "It would still stay up for 1,000 years or more.",
                    "It stays high above Earth, far from the air.",
                    listOf("Operators move old satellites up from this ring, not down."),
                    listOf(SRC_LIFETIME, SRC_GEO_GRAVEYARD),
                )
                DisposalChoice.CONTROLLED_REENTRY -> make(
                    Suitability.NOT_SUITABLE,
                    "Earth is a very long way down from here. Operators move these satellites up to a graveyard orbit instead.",
                    "This plan is not used from this far out.",
                    "Satellites here are meant to end up in a graveyard orbit above the ring.",
                    listOf("International guidelines say to leave them above this ring, where they will not come back to it."),
                    listOf(SRC_GEO_GRAVEYARD, SRC_UN_GEO),
                )
                DisposalChoice.GRAVEYARD_ORBIT -> make(
                    Suitability.GOOD_CHOICE,
                    "Operators lift it into a graveyard orbit above the ring, out of the way of working satellites.",
                    "It stays in space for 1,000 years or more.",
                    "It ends up in a graveyard orbit above the ring of working satellites.",
                    listOf("This is done when the satellite is nearing the end of its work.",
                        "It is not gone. It stays up there, but it should never drift back into the busy ring."),
                    listOf(SRC_GEO_GRAVEYARD, SRC_UN_GEO, SRC_LIFETIME),
                )
            }
        }
    }

    /** What the lab leaves out. Each line is safe to show beside the lab. */
    val limits: List<String> = listOf(
        "This is a thinking activity. It does not move, steer or remove any real object.",
        "It shows ideas, not instructions. Real plans are made by engineers and follow rules.",
        "There are only three example orbits. Real satellites fly at many heights and on many paths.",
        "The times are rough bands quoted from NASA. They are not predictions for any real object.",
        "The lab does not work out fuel, cost or risk. Real choices depend on all three.",
        "Coming down does not destroy everything. Some strong parts can reach the ground or sea.",
        "A satellite that has already broken down cannot do any of the moves here.",
        "There are no scores. The labels only say how each idea fits each orbit.",
    )
}
