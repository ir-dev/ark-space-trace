package ark.spacetrace.app.data

import java.io.File
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * Checks the bundled city list the app ships (content/data/cities.tsv). A wrong zone shows a
 * child the wrong time for a pass, and a missing big city leaves a family with no good choice, so
 * both are pinned here against the real file rather than a fixture.
 */
class CityListTest {
    companion object {
        private lateinit var repo: CityRepository

        @BeforeClass @JvmStatic fun load() {
            // Unit tests run in the module directory; the file lives at the repository root.
            val file = sequenceOf("../content/data/cities.tsv", "content/data/cities.tsv").map(::File).first { it.exists() }
            repo = CityRepository(file.bufferedReader().use { CityRepository.parse(it) })
        }
    }

    private fun city(name: String, cc: String) = repo.cities.first { it.name == name && it.cc == cc }

    @Test fun everyPlaceIsUsable() {
        assertEquals(7342, repo.cities.size)
        assertEquals(repo.cities.size, repo.cities.map { it.id }.toSet().size)
        assertTrue(repo.source, repo.source.startsWith("Natural Earth"))
        for (c in repo.cities) {
            assertTrue(c.name, c.name.isNotBlank())
            assertTrue(c.name, c.lat in -90.0..90.0 && c.lon in -180.0..180.0)
            // java.time must know every zone, or the Sky screen falls back to the phone's own zone.
            ZoneId.of(c.tz)
        }
    }

    @Test fun biggestFirst() {
        val pops = repo.cities.map { it.pop }
        assertEquals(pops.sortedDescending(), pops)
    }

    /** Places Natural Earth gives no zone for: they used to be left out of the list. */
    @Test fun citiesWithoutASourceZoneAreIncluded() {
        assertEquals("Australia/Sydney", city("Sydney", "AU").tz)
        assertEquals("Australia/Melbourne", city("Melbourne", "AU").tz)
        assertEquals("Europe/Moscow", city("Moscow", "RU").tz)
        assertEquals("America/Chicago", city("Houston", "US").tz)
        assertEquals("America/Denver", city("Denver", "US").tz)
        assertEquals("America/New_York", repo.cities.first { it.name.startsWith("Washington") && it.cc == "US" && it.capital == 1 }.tz)
    }

    /** Places whose Natural Earth zone is wrong (Cardiff said Australia/Sydney, Prague America/Chicago). */
    @Test fun wrongSourceZonesAreReplaced() {
        assertEquals("Europe/London", city("Cardiff", "GB").tz)
        assertEquals("Europe/Prague", city("Prague", "CZ").tz)
        assertEquals("Africa/Lagos", city("Lagos", "NG").tz)
        assertEquals("America/Santiago", city("Santiago", "CL").tz)
        assertEquals("America/Montevideo", city("Montevideo", "UY").tz)
        assertEquals("Asia/Colombo", city("Colombo", "LK").tz)
    }

    @Test fun searchFindsTheBiggerPlaceFirstAndIgnoresAccents() {
        assertEquals("AU", repo.search("sydney").first().cc)
        assertEquals("BR", repo.search("sao paulo").first().cc)
        assertTrue(repo.search("zurich").any { it.name == "Zürich" })
        assertTrue(repo.search("york").any { it.name == "New York" })  // a later word also matches
        assertEquals(12, repo.search("").size)
    }
}
