package ark.spacetrace.orbit

import java.io.File

/** Reads test fixtures and records measured numbers for docs/science.md. */
internal object TestSupport {
    fun resourceText(path: String): String {
        val stream = TestSupport::class.java.classLoader.getResourceAsStream(path)
            ?: throw IllegalStateException("missing test resource $path")
        return stream.use { String(it.readBytes(), Charsets.ISO_8859_1) }
    }

    fun resourceLines(path: String): List<String> = resourceText(path).split('\n').map { it.trimEnd('\r') }

    /** Rows of a CSV fixture with a header line; lines starting with '#' are comments. */
    fun csv(path: String): List<Map<String, String>> {
        val lines = resourceLines(path).filter { it.isNotBlank() && !it.startsWith("#") }
        val header = lines.first().split(',')
        return lines.drop(1).map { line ->
            val cells = line.split(',')
            check(cells.size == header.size) { "$path: ${cells.size} cells, expected ${header.size}: $line" }
            header.indices.associate { header[it] to cells[it] }
        }
    }

    private val reportDir = File("build/reports/validation").also { it.mkdirs() }
    private val started = HashSet<String>()

    /** Prints [text] and appends it to build/reports/validation/[section].txt (fresh file per test run). */
    @Synchronized
    fun report(section: String, text: String) {
        println("[$section] $text")
        val f = File(reportDir, "$section.txt")
        if (started.add(section)) f.writeText("")
        f.appendText(text + "\n")
    }
}
