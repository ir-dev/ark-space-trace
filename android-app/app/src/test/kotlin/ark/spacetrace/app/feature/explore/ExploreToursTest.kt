package ark.spacetrace.app.feature.explore

import ark.spacetrace.catalog.CatalogObject
import ark.spacetrace.catalog.ObjectType
import ark.spacetrace.catalog.SnapshotCodec
import ark.spacetrace.catalog.SnapshotValidator
import ark.spacetrace.orbit.Frames
import ark.spacetrace.sky.SkyEngine
import ark.spacetrace.sky.scene.OrbitScene
import ark.spacetrace.sky.scene.SceneScale
import ark.spacetrace.sky.scene.SceneStates
import java.io.File
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * The guided tours, built from the demo catalogue the app ships (content/demo), read and
 * checksum-verified as the app reads it. A tour must only ever point at something that is really
 * in the data and really has a position, and must say so when it has nothing to show.
 */
class ExploreToursTest {
    companion object {
        private lateinit var objects: List<CatalogObject>
        private lateinit var generatedAt: Instant

        @BeforeClass @JvmStatic fun load() {
            // Unit tests run in the module directory; the demo lives at the repository root.
            val dir = sequenceOf("../content/demo", "content/demo").map(::File).first { it.isDirectory }
            val manifest = SnapshotCodec.decodeManifest(File(dir, "manifest.json").readBytes())
            objects = SnapshotValidator.checkPayload(manifest, File(dir, manifest.payload.path).readBytes()).objects
            generatedAt = Instant.parse(manifest.generatedAt)
        }

        private val lessonIds = setOf("the-space-station", "satellite-navigation", "orbit-families", "seeing-earth", "what-is-space-debris")
    }

    private class Built(val scene: OrbitScene, val byId: Map<Long, CatalogObject>, val states: SceneStates, val tours: List<Tour>) {
        fun tour(key: String): Tour = tours.first { it.key == key }
        fun heightKm(id: Long): Double = Frames.ecefToGeodetic(states.position(scene.indexOf(id))!!).heightKm
    }

    private fun build(list: List<CatalogObject>, at: Instant): Built {
        val scene = OrbitScene(SkyEngine(list))
        val byId = list.associateBy { it.id }
        val states = scene.states(at)!!
        return Built(scene, byId, states, ExploreTours.build(scene, byId, states))
    }

    private val demo by lazy { build(objects, generatedAt) }

    @Test fun `there are five tours and each has a lesson that exists`() {
        assertEquals(listOf("station", "navigation", "weather", "polar", "debris"), demo.tours.map { it.key })
        assertEquals(lessonIds, demo.tours.map { it.lessonId }.toSet())
        // the lesson ids are those of the lesson files the app ships
        val lessons = sequenceOf("../content/lessons", "content/lessons").map(::File).first { it.isDirectory }
        val shipped = lessons.listFiles { f -> f.name.endsWith(".json") }!!.map { it.readText() }
        for (id in lessonIds) assertTrue("lesson $id", shipped.any { Regex("\"id\"\\s*:\\s*\"$id\"").containsMatchIn(it) })
        for (t in demo.tours) {
            assertTrue(t.key, t.title.isNotBlank() && t.blurb.isNotBlank() && t.lessonLabel.isNotBlank())
        }
    }

    @Test fun `with the demo data every tour has stops and skips nothing`() {
        assertEquals(listOf(3, 2, 3, 3, 3), demo.tours.map { it.stops.size })
        for (t in demo.tours) assertEquals(t.key, emptyList<String>(), t.skipped)
    }

    @Test fun `every stop points only at things that are in the data and have a position`() {
        for (t in demo.tours) for (s in t.stops) {
            val where = "${t.key} / ${s.title}"
            assertTrue(where, s.title.isNotBlank())
            assertTrue(where, s.simple.isNotBlank() && s.detail.isNotBlank())
            assertFalse("$where: the two texts differ", s.simple == s.detail)
            for (id in s.emphasis + listOfNotNull(s.exampleId)) {
                val i = demo.scene.indexOf(id)
                assertTrue("$where: $id is in the scene", i >= 0)
                assertTrue("$where: $id has a position", demo.states.isOk(i))
                assertNotNull("$where: $id is in the catalogue", demo.byId[id])
            }
            // a stop that follows or looks down on an example needs one
            if (s.view is TourView.Follow) assertNotNull(where, s.exampleId)
        }
    }

    @Test fun `the station tour starts at the space station`() {
        val t = demo.tour("station")
        val first = t.stops[0]
        assertEquals(ExploreTours.ISS_ID, first.exampleId)
        assertTrue(ExploreTours.GROUP_STATIONS in demo.byId.getValue(ExploreTours.ISS_ID).groups)
        assertEquals("The International Space Station", first.title)
        // the height in the words is the height of the data, independently: 370..460 km for the ISS
        val h = demo.heightKm(ExploreTours.ISS_ID)
        assertTrue("ISS height $h", h in 370.0..460.0)
        assertTrue(first.simple, first.simple.contains(ExploreWords.aboutKm(h)))
        assertTrue(first.view is TourView.Follow)

        // the low-orbit stop: every emphasised object really is below 2,000 km right now... or was
        // classed LEO by its orbit; check the count in the words against the set, and the heights of most
        val low = t.stops[1]
        assertTrue(low.emphasis.size > 100)
        assertTrue(low.simple, low.simple.contains("${low.emphasis.size} of the "))
        val below2000 = low.emphasis.count { demo.heightKm(it) < 2000.0 }
        assertTrue("$below2000 of ${low.emphasis.size} below 2,000 km", below2000 >= low.emphasis.size * 95 / 100)
    }

    @Test fun `the navigation tour shows a navigation satellite in medium Earth orbit`() {
        val t = demo.tour("navigation")
        val id = t.stops[0].exampleId!!
        val o = demo.byId.getValue(id)
        assertTrue(ExploreTours.GROUP_NAVIGATION in o.groups)
        assertEquals(ObjectType.PAYLOAD, o.type)
        val h = demo.heightKm(id)
        assertTrue("GPS height $h", h in 19_000.0..21_500.0)
        // the team: all from the navigation group
        val team = t.stops[1].emphasis
        assertTrue(team.size >= 24)
        assertTrue(team.all { ExploreTours.GROUP_NAVIGATION in demo.byId.getValue(it).groups })
        assertTrue(t.stops[1].simple, t.stops[1].simple.contains("${team.size} navigation"))
    }

    @Test fun `the weather tour shows a geostationary weather satellite and ends in true scale`() {
        val t = demo.tour("weather")
        val id = t.stops[0].exampleId!!
        val o = demo.byId.getValue(id)
        assertTrue(ExploreTours.GROUP_WEATHER in o.groups)
        val h = demo.heightKm(id)
        assertTrue("geostationary height $h", h in 35_300.0..36_300.0)
        // the ring: everything emphasised is at geostationary height
        for (ring in t.stops[1].emphasis) {
            val hr = demo.heightKm(ring)
            assertTrue("$ring at $hr km", hr in 34_000.0..37_600.0)
        }
        assertEquals(SceneScale.OVERVIEW, t.stops[1].scale)
        assertEquals(SceneScale.TRUE_SCALE, t.stops[2].scale)
        // "almost three Earths would fit": 35,786 km / 12,756 km = 2.8
        assertEquals(2.8, h / (2 * 6378.137), 0.1)
        assertTrue(t.stops[2].simple, t.stops[2].simple.contains("Almost three Earths"))
    }

    @Test fun `the polar tour shows a satellite whose orbit is tilted like a Sun-synchronous one`() {
        val t = demo.tour("polar")
        val id = t.stops[0].exampleId!!
        val i = demo.scene.indexOf(id)
        assertEquals(ObjectType.PAYLOAD, demo.byId.getValue(id).type)
        // Sun-synchronous low orbits are tilted 96..103 degrees: just past "over the poles"
        val tilt = demo.scene.inclinationDeg(i)
        assertTrue("inclination $tilt", tilt in 96.0..103.0)
        assertTrue(demo.heightKm(id) < 1500.0)
        val family = t.stops[2].emphasis
        assertTrue(family.size >= 20)
        for (member in family) {
            val tiltOf = demo.scene.inclinationDeg(demo.scene.indexOf(member))
            assertTrue("$member inclination $tiltOf", tiltOf in 95.0..106.0)
        }
    }

    @Test fun `the debris tour shows the pieces of Iridium 33 and nothing else`() {
        val t = demo.tour("debris")
        val pieces = t.stops[0].emphasis
        assertTrue(pieces.size >= 50)
        for (id in pieces) {
            val o = demo.byId.getValue(id)
            assertTrue("$id group", ExploreTours.GROUP_IRIDIUM_DEBRIS in o.groups)
            assertTrue("$id name ${o.name}", o.name.contains("IRIDIUM 33"))
        }
        assertTrue(t.stops[0].simple, t.stops[0].simple.contains("${pieces.size} pieces"))
        val one = t.stops[1].exampleId!!
        assertTrue(one in pieces)
        assertEquals(ObjectType.DEBRIS, demo.byId.getValue(one).type)
        assertTrue(t.stops[1].simple, t.stops[1].simple.contains(ExploreWords.aboutKm(demo.heightKm(one))))
    }

    @Test fun `the same data always give the same tours`() {
        val again = build(objects, generatedAt)
        assertEquals(demo.tours, again.tours)
    }

    @Test fun `a catalogue without the groups skips those stops and says so`() {
        val groups = setOf(ExploreTours.GROUP_STATIONS, ExploreTours.GROUP_NAVIGATION, ExploreTours.GROUP_WEATHER, ExploreTours.GROUP_IRIDIUM_DEBRIS)
        val rest = objects.filter { o -> o.groups.none { it in groups } }
        assertTrue(rest.size in 1 until objects.size)
        val built = build(rest, generatedAt)
        assertEquals(5, built.tours.size)
        for (key in listOf("navigation", "debris")) {
            val t = built.tour(key)
            assertEquals(key, 0, t.stops.size)
            assertEquals(key, 1, t.skipped.size)
        }
        // the station is gone, and the tour says so instead of showing something else as "the station"
        val station = built.tour("station")
        assertTrue(station.skipped.any { it.startsWith("The space station:") })
        assertTrue(station.stops.none { it.exampleId == ExploreTours.ISS_ID })
        for (t in built.tours) {
            if (t.stops.isEmpty()) assertTrue(t.key, t.skipped.isNotEmpty())
            for (s in t.stops) for (id in s.emphasis + listOfNotNull(s.exampleId)) {
                assertTrue("${t.key}: $id", built.states.isOk(built.scene.indexOf(id)))
                assertTrue("${t.key}: $id is not from a removed group", built.byId.getValue(id).groups.none { it in groups })
            }
        }
    }

    @Test fun `far outside the data's span no tour shows anything`() {
        // 70 days after the data were made no element set is trusted any more, so nothing has a position
        val late = build(objects, generatedAt.plus(Duration.ofDays(70)))
        assertEquals(0, (0 until late.scene.size).count { late.states.isOk(it) })
        for (t in late.tours) {
            assertEquals(t.key, 0, t.stops.size)
            assertTrue(t.key, t.skipped.isNotEmpty())
        }
    }
}
