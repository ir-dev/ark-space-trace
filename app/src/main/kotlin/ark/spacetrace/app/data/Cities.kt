package ark.spacetrace.app.data

import android.content.res.AssetManager
import ark.spacetrace.catalog.CatalogSearch
import java.io.BufferedReader

data class City(
    val id: Int,
    val name: String,
    val ascii: String,
    val region: String = "",
    val country: String = "",
    val cc: String = "",
    val lat: Double,
    val lon: Double,
    val tz: String,
    val pop: Long = 0,
    val capital: Int = 0,
) {
    val label: String get() = listOf(name, region.takeIf { it.isNotBlank() && it != name }, country).filterNotNull().joinToString(", ")
}

/**
 * The bundled city list (Natural Earth, public domain). The app never reads the device location:
 * a person picks a city, and predictions say "For <city>". Searching happens on the device.
 *
 * The list is a tab-separated file (content/data/cities.tsv, written by tools/assets/make_cities.py)
 * read line by line: the same 7342 places as JSON took about 15 s to decode in a debug build on an
 * emulator, which left the Sky screen blank on a cold start.
 */
class CityRepository(private val parsed: Parsed) {
    constructor(assets: AssetManager) : this(assets.open(ASSET).bufferedReader().use { parse(it) })

    val source: String get() = parsed.source
    val cities: List<City> get() = parsed.cities
    private val byId: Map<Int, City> = parsed.cities.associateBy { it.id }

    /** Search keys, built on the first search (or by [warmSearch] in the background), not at load. */
    private val keys: List<String> by lazy {
        parsed.cities.map { CatalogSearch.normalize("${it.name} ${it.ascii} ${it.region} ${it.country}") }
    }

    fun byId(id: Int?): City? = id?.let { byId[it] }

    /** Builds the search keys now, so the first letter typed in the city picker answers at once. */
    fun warmSearch() {
        keys
    }

    /** Prefix matches on any word first, then substring; bigger places first within each group. */
    fun search(query: String, limit: Int = 40): List<City> {
        val q = CatalogSearch.normalize(query)
        if (q.isEmpty()) return suggestions()
        val wordStart = " $q"
        val starts = ArrayList<City>()
        val contains = ArrayList<City>()
        for (i in cities.indices) {
            val k = keys[i]
            when {
                // normalize() separates words with exactly one space, so " q" marks a word start
                k.startsWith(q) || k.contains(wordStart) -> starts += cities[i]
                k.contains(q) -> contains += cities[i]
            }
            if (starts.size >= limit) break
        }
        return (starts + contains).take(limit)
    }

    /** A few large cities on different continents, shown before anything is typed. */
    fun suggestions(): List<City> = cities.filter { it.capital == 1 }.take(12)

    data class Parsed(val source: String, val cities: List<City>)

    companion object {
        const val ASSET = "data/cities.tsv"

        /**
         * Predefined classroom/demo location: a fixed, well-known city used by the demo replay, so a
         * class can follow the same sky without anyone choosing their own town.
         */
        const val DEMO_CITY_NAME = "London"

        private const val COLUMNS = "id\tname\tascii\tregion\tcountry\tcc\tlat\tlon\ttz\tpop\tcapital"

        /**
         * Reads the city file: `#` lines are comments (`# source: ...` names the source), the
         * `id\tname...` line is the header and every other line is one city in that column order.
         * A malformed line is skipped, not fatal; a missing or different header is an error, so a
         * column change cannot silently shift every field.
         */
        fun parse(reader: BufferedReader): Parsed {
            var source = ""
            var header = false
            val out = ArrayList<City>(8000)
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) continue
                if (line.startsWith("#")) {
                    if (line.startsWith("# source: ")) source = line.removePrefix("# source: ").trim()
                    continue
                }
                if (!header) {
                    require(line == COLUMNS) { "unexpected city file header: $line" }
                    header = true
                    continue
                }
                val f = line.split('\t')
                if (f.size != 11) continue
                val city = runCatching {
                    City(
                        id = f[0].toInt(), name = f[1], ascii = f[2], region = f[3], country = f[4], cc = f[5],
                        lat = f[6].toDouble(), lon = f[7].toDouble(), tz = f[8], pop = f[9].toLong(), capital = f[10].toInt(),
                    )
                }.getOrNull() ?: continue
                out += city
            }
            require(header) { "city file has no header" }
            return Parsed(source, out)
        }
    }
}
