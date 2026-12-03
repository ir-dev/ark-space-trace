package ark.spacetrace.app.feature.explore

import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.ObjectType
import ark.spacetrace.orbit.Frames
import ark.spacetrace.orbit.OrbitFamily
import ark.spacetrace.sky.scene.OrbitScene
import ark.spacetrace.sky.scene.SceneScale
import ark.spacetrace.sky.scene.SceneStates
import kotlin.math.roundToInt

/** The four orbit regions of the filter: a child's words for the orbit families of `OrbitFacts.family`. */
enum class OrbitRegion { LOW, MEDIUM, HIGH, OTHER }

fun regionOf(family: OrbitFamily): OrbitRegion = when (family) {
    OrbitFamily.LEO -> OrbitRegion.LOW
    OrbitFamily.MEO -> OrbitRegion.MEDIUM
    OrbitFamily.GEO, OrbitFamily.GSO_INCLINED -> OrbitRegion.HIGH
    OrbitFamily.HEO, OrbitFamily.UNKNOWN -> OrbitRegion.OTHER
}

/** Where the camera goes for a tour stop. */
sealed interface TourView {
    /** Ride with the example. `null` keeps the camera's own framing. */
    data class Follow(val pitchDeg: Double? = null, val distance: Double? = null) : TourView

    /** Look at the Earth from above the example's place, no further from the equator than [maxLatitudeDeg]. */
    data class AboveExample(val distance: Double? = null, val maxLatitudeDeg: Double = 55.0) : TourView

    /** Look at the Earth from [latitudeDeg], on the example's side of the planet. */
    data class Earth(val latitudeDeg: Double, val distance: Double? = null) : TourView
}

/**
 * One stop of a tour.
 *
 * @param exampleId the object the stop shows and selects, or `null` when the stop is about a group.
 * @param emphasis ids drawn at full strength while every other marker is faded; empty fades nothing.
 * @param scale the distance scale the stop needs, or `null` to keep the one in use.
 */
data class TourStop(
    val title: String,
    val simple: String,
    val detail: String,
    val exampleId: Long?,
    val emphasis: Set<Long>,
    val view: TourView,
    val scale: SceneScale? = null,
)

/**
 * A guided tour of one orbit family, built from the catalogue in use: nothing is downloaded and no
 * object is assumed to exist. A stop whose example is missing is left out and named in [skipped],
 * with the reason, so the tour says honestly what it could not show.
 */
data class Tour(
    val key: String,
    val title: String,
    val blurb: String,
    val lessonId: String,
    val lessonLabel: String,
    val stops: List<TourStop>,
    val skipped: List<String>,
)

object ExploreTours {
    const val ISS_ID = 25544L
    const val GROUP_STATIONS = "stations"
    const val GROUP_NAVIGATION = "gps-ops"
    const val GROUP_WEATHER = "weather"
    const val GROUP_IRIDIUM_DEBRIS = "iridium-33-debris"

    /**
     * The five tours for the catalogue behind [scene], with examples chosen among the objects that
     * have a position in [states] (the scene's time when the tours are opened). Examples are picked
     * by the provider group a record came from and by its orbit family, lowest catalogue number
     * first, so the same data always give the same tour.
     */
    fun build(scene: OrbitScene, objects: Map<Long, CatalogObject>, states: SceneStates): List<Tour> {
        val n = scene.size
        val usable = (0 until n).filter { states.isOk(it) && objects[scene.id(it)] != null }.sortedBy { scene.id(it) }
        fun obj(i: Int): CatalogObject = objects.getValue(scene.id(i))
        fun heightKm(i: Int): Double = Frames.ecefToGeodetic(states.position(i)!!).heightKm
        fun inGroup(group: String): List<Int> = usable.filter { group in obj(it).groups }
        fun ids(indices: List<Int>): Set<Long> = indices.map { scene.id(it) }.toSet()

        return listOf(
            station(scene, usable, ::obj, ::heightKm, ::inGroup, ::ids),
            navigation(scene, ::obj, ::heightKm, ::inGroup, ::ids),
            weather(scene, usable, ::obj, ::heightKm, ::inGroup, ::ids),
            polar(scene, usable, ::obj, ::ids),
            debris(scene, ::obj, ::heightKm, ::inGroup, ::ids),
        )
    }

    // ------------------------------------------------------------- 1: the station and low orbit

    private fun station(
        scene: OrbitScene,
        usable: List<Int>,
        obj: (Int) -> CatalogObject,
        heightKm: (Int) -> Double,
        inGroup: (String) -> List<Int>,
        ids: (List<Int>) -> Set<Long>,
    ): Tour {
        val stops = ArrayList<TourStop>()
        val skipped = ArrayList<String>()
        val stations = inGroup(GROUP_STATIONS)
        val example = stations.firstOrNull { scene.id(it) == ISS_ID } ?: stations.firstOrNull { obj(it).type == ObjectType.PAYLOAD }
        val low = usable.filter { regionOf(scene.family(it)) == OrbitRegion.LOW }
        val exampleId = example?.let { scene.id(it) }
        val name = example?.let { ExploreWords.shortName(obj(it)) }

        if (example != null && name != null) {
            val height = ExploreWords.aboutKm(heightKm(example))
            val period = scene.summary(example)?.periodMinutes
            val isIss = exampleId == ISS_ID
            stops += TourStop(
                title = if (isIss) "The International Space Station" else name,
                simple = if (isIss) "This is the International Space Station. People live and work inside it! Right now it is $height above the ground."
                else "This is $name. It is in the space station group of our catalogue. Right now it is $height above the ground.",
                detail = if (period != null) "It flies in low Earth orbit. One lap around Earth takes about ${period.roundToInt()} minutes, so it makes about ${(1440.0 / period).roundToInt()} laps every day."
                else "It flies in low Earth orbit, the orbits closest to the ground.",
                exampleId = exampleId,
                emphasis = emptySet(),
                view = TourView.Follow(),
                scale = SceneScale.OVERVIEW,
            )
        } else {
            skipped += "The space station: there is no space station we can place at this time, so this stop is skipped."
        }
        if (low.isNotEmpty()) {
            stops += TourStop(
                title = "Low Earth orbit is busy",
                simple = "The brighter shapes are everything in low Earth orbit. That is ${low.size} of the ${usable.size} things we can place right now.",
                detail = "Low Earth orbit means less than 2,000 km above the ground. Things there must go very fast to stay up: about 7 to 8 km every second.",
                exampleId = exampleId,
                emphasis = ids(low),
                view = TourView.Earth(latitudeDeg = 20.0),
                scale = SceneScale.OVERVIEW,
            )
        } else {
            skipped += "Low Earth orbit: nothing in low Earth orbit can be placed at this time, so this stop is skipped."
        }
        if (example != null && name != null) {
            stops += TourStop(
                title = "Where does it fly over?",
                simple = "The line on the ground shows where $name flies over. The bright part is where it goes next.",
                detail = "Each lap, the line moves west, because Earth turns underneath while $name goes around. That is why it flies over different places each time.",
                exampleId = exampleId,
                emphasis = emptySet(),
                view = TourView.AboveExample(),
            )
        }
        return Tour("station", "The space station", "Meet the space station and the busy low orbits.", "the-space-station", "Learn about space stations", stops, skipped)
    }

    // ------------------------------------------------------------------ 2: navigation, medium orbit

    private fun navigation(
        scene: OrbitScene,
        obj: (Int) -> CatalogObject,
        heightKm: (Int) -> Double,
        inGroup: (String) -> List<Int>,
        ids: (List<Int>) -> Set<Long>,
    ): Tour {
        val stops = ArrayList<TourStop>()
        val skipped = ArrayList<String>()
        val team = inGroup(GROUP_NAVIGATION)
        val example = team.firstOrNull { regionOf(scene.family(it)) == OrbitRegion.MEDIUM }
        if (example != null) {
            val name = ExploreWords.shortName(obj(example))
            val hours = scene.summary(example)?.periodMinutes?.let { it / 60.0 }
            stops += TourStop(
                title = "A navigation satellite",
                simple = "This is $name. It sends out signals that help phones and cars work out where they are. It is ${ExploreWords.aboutKm(heightKm(example))} above the ground.",
                detail = "That is medium Earth orbit, much higher than the space station." +
                    if (hours != null) " One lap takes about ${hours.roundToInt()} hours." else "",
                exampleId = scene.id(example),
                emphasis = emptySet(),
                view = TourView.Follow(),
                scale = SceneScale.OVERVIEW,
            )
            stops += TourStop(
                title = "A team around the whole Earth",
                simple = "The brighter shapes are ${team.size} navigation satellites. They are spread out so that some are always above you, wherever you are.",
                detail = "A phone needs signals from at least four of them at once to work out its place. These are the GPS satellites; other countries fly teams like this too.",
                exampleId = scene.id(example),
                emphasis = ids(team),
                view = TourView.Earth(latitudeDeg = 25.0),
                scale = SceneScale.OVERVIEW,
            )
        } else {
            skipped += "Navigation satellites: there are none we can place at this time, so this tour has nothing to show."
        }
        return Tour("navigation", "Navigation satellites", "The high-flying team that helps phones find their way.", "satellite-navigation", "Learn how satellites help you find your way", stops, skipped)
    }

    // ------------------------------------------------------------- 3: weather, geostationary orbit

    private fun weather(
        scene: OrbitScene,
        usable: List<Int>,
        obj: (Int) -> CatalogObject,
        heightKm: (Int) -> Double,
        inGroup: (String) -> List<Int>,
        ids: (List<Int>) -> Set<Long>,
    ): Tour {
        val stops = ArrayList<TourStop>()
        val skipped = ArrayList<String>()
        val example = inGroup(GROUP_WEATHER).firstOrNull { scene.family(it) == OrbitFamily.GEO && obj(it).type == ObjectType.PAYLOAD }
        val ring = usable.filter { scene.family(it) == OrbitFamily.GEO }
        if (example != null) {
            val name = ExploreWords.shortName(obj(example))
            val id = scene.id(example)
            stops += TourStop(
                title = "A weather watcher",
                simple = "This is $name. It watches the clouds from very far away: ${ExploreWords.aboutKm(heightKm(example))} above the ground.",
                detail = "It is in geostationary orbit. One lap takes one day, the same as one turn of Earth, so it always stays above the same place on the equator.",
                exampleId = id,
                emphasis = emptySet(),
                view = TourView.AboveExample(),
                scale = SceneScale.OVERVIEW,
            )
            stops += TourStop(
                title = "The geostationary ring",
                simple = "The brighter shapes all stay above the equator, in a ring. From the ground, each one seems to hang still in the sky.",
                detail = "That is why a dish on a house can point at one of them and never has to move. There are ${ring.size} of them in the data we can place right now.",
                exampleId = id,
                emphasis = ids(ring),
                view = TourView.Earth(latitudeDeg = 35.0, distance = 9.0),
                scale = SceneScale.OVERVIEW,
            )
            stops += TourStop(
                title = "How far is that really?",
                simple = "Now the distances are real. Look how far away the ring is! Almost three Earths would fit between the ground and $name.",
                detail = "A geostationary satellite is about 35,800 km above the ground: 6.6 times as far from Earth's centre as the ground is. From up there it can see up to about 42% of Earth's surface at once.",
                exampleId = id,
                emphasis = ids(ring),
                view = TourView.Earth(latitudeDeg = 20.0, distance = 17.0),
                scale = SceneScale.TRUE_SCALE,
            )
        } else {
            skipped += "Weather watchers: there is no geostationary weather satellite we can place at this time, so this tour has nothing to show."
        }
        return Tour("weather", "Weather watchers", "Satellites that stay above one place, very far away.", "orbit-families", "Learn about the families of orbits", stops, skipped)
    }

    // ------------------------------------------------------ 4: polar and Sun-synchronous orbits

    private fun polar(
        scene: OrbitScene,
        usable: List<Int>,
        obj: (Int) -> CatalogObject,
        ids: (List<Int>) -> Set<Long>,
    ): Tour {
        val stops = ArrayList<TourStop>()
        val skipped = ArrayList<String>()
        // "Sun-synchronous" is decided from the orbit itself (its height and tilt), not from a name.
        val sunSync = usable.filter { regionOf(scene.family(it)) == OrbitRegion.LOW && scene.isSunSynchronous(it) }
        val payloads = sunSync.filter { obj(it).type == ObjectType.PAYLOAD }
        val example = payloads.firstOrNull { GROUP_WEATHER in obj(it).groups } ?: payloads.firstOrNull()
        if (example != null) {
            val name = ExploreWords.shortName(obj(example))
            val id = scene.id(example)
            val tilt = ExploreWords.oneDecimal(scene.inclinationDeg(example))
            stops += TourStop(
                title = "Over the poles",
                simple = "This is $name. It flies over the top and the bottom of the world, near the North Pole and the South Pole.",
                detail = "Its orbit is tilted $tilt° from the equator. A tilt close to 90° takes a satellite over the poles. That is called a polar orbit.",
                exampleId = id,
                emphasis = emptySet(),
                view = TourView.Follow(),
                scale = SceneScale.OVERVIEW,
            )
            stops += TourStop(
                title = "Seeing the whole Earth",
                simple = "While $name goes round and round over the poles, Earth turns underneath. Lap by lap, it gets to see the whole planet.",
                detail = "Look at the line on the ground: each lap is a little further west than the one before.",
                exampleId = id,
                emphasis = emptySet(),
                view = TourView.AboveExample(maxLatitudeDeg = 40.0),
            )
            stops += TourStop(
                title = "Keeping step with the Sun",
                simple = "The brighter shapes are in a special polar orbit. Each one passes over a place at about the same time of day, every day.",
                detail = "It is called a Sun-synchronous orbit. The orbit slowly turns, about 1° each day, just as Earth goes around the Sun. So the light on the ground looks the same each time, " +
                    "which is good for comparing pictures. We found ${sunSync.size} orbits like this in the data, by their height and tilt.",
                exampleId = id,
                emphasis = ids(sunSync),
                view = TourView.Earth(latitudeDeg = 30.0),
                scale = SceneScale.OVERVIEW,
            )
        } else {
            skipped += "Over the poles: there is no satellite in a Sun-synchronous orbit that we can place at this time, so this tour has nothing to show."
        }
        return Tour("polar", "Over the poles", "Orbits that see the whole Earth.", "seeing-earth", "Learn how satellites look at Earth", stops, skipped)
    }

    // ------------------------------------------------------------- 5: the Iridium 33 debris cloud

    private fun debris(
        scene: OrbitScene,
        obj: (Int) -> CatalogObject,
        heightKm: (Int) -> Double,
        inGroup: (String) -> List<Int>,
        ids: (List<Int>) -> Set<Long>,
    ): Tour {
        val stops = ArrayList<TourStop>()
        val skipped = ArrayList<String>()
        val pieces = inGroup(GROUP_IRIDIUM_DEBRIS)
        val example = pieces.firstOrNull { obj(it).type == ObjectType.DEBRIS } ?: pieces.firstOrNull()
        if (example != null) {
            val id = scene.id(example)
            val name = ExploreWords.shortName(obj(example))
            stops += TourStop(
                title = "One satellite, many pieces",
                simple = "The brighter shapes are ${pieces.size} pieces of one broken satellite, called Iridium 33. In 2009 it crashed into another satellite.",
                detail = "The other one was Kosmos 2251, which was no longer working. They hit on 10 February 2009, about 790 km above the ground. " +
                    "Nobody was hurt, but the two satellites broke into about two thousand pieces big enough to track.",
                exampleId = null,
                emphasis = ids(pieces),
                view = TourView.Earth(latitudeDeg = 30.0),
                scale = SceneScale.OVERVIEW,
            )
            stops += TourStop(
                title = "One piece",
                simple = "This piece is called $name. It is still going around, ${ExploreWords.aboutKm(heightKm(example))} above the ground. It cannot steer.",
                detail = "Most debris is far too small to see from the ground. Radar on Earth keeps track of it, and working satellites sometimes have to move out of the way.",
                exampleId = id,
                emphasis = ids(pieces),
                view = TourView.Follow(),
            )
            stops += TourStop(
                title = "Spreading out",
                simple = "At first the pieces flew close together. Over the years they have spread out all the way around Earth.",
                detail = "That is why people try hard not to leave rubbish in space: one crash can spread pieces around the whole planet for many years.",
                exampleId = id,
                emphasis = ids(pieces),
                view = TourView.Earth(latitudeDeg = 55.0),
            )
        } else {
            skipped += "The debris cloud: there are no pieces of Iridium 33 we can place at this time, so this tour has nothing to show."
        }
        return Tour("debris", "A cloud of debris", "What one crash in space left behind.", "what-is-space-debris", "Learn what space debris is", stops, skipped)
    }
}
