package ark.spacetrace.catalog

/**
 * Adapters for CelesTrak's CSV outputs. Field mappings (docs/data.md):
 *
 * GP (`gp.php?...&FORMAT=csv`, OMM keywords, CCSDS 502.0-B-3):
 * OBJECT_NAME, OBJECT_ID, EPOCH, MEAN_MOTION, ECCENTRICITY, INCLINATION, RA_OF_ASC_NODE,
 * ARG_OF_PERICENTER, MEAN_ANOMALY, EPHEMERIS_TYPE, CLASSIFICATION_TYPE, NORAD_CAT_ID,
 * ELEMENT_SET_NO, REV_AT_EPOCH, BSTAR, MEAN_MOTION_DOT, MEAN_MOTION_DDOT → [GpRecord].
 *
 * SATCAT (`satcat/records.php?...&FORMAT=csv`, satcat-format.php):
 * OBJECT_NAME, OBJECT_ID, NORAD_CAT_ID, OBJECT_TYPE, OPS_STATUS_CODE, OWNER, LAUNCH_DATE,
 * LAUNCH_SITE, DECAY_DATE, PERIOD, INCLINATION, APOGEE, PERIGEE, RCS, DATA_STATUS_CODE,
 * ORBIT_CENTER, ORBIT_TYPE → [SatcatRecord].
 *
 * Columns are found by header name, never by position, so a reordered or extended file still
 * parses. A row that cannot be read becomes a [RowProblem]; it is never half-filled.
 */
object CelestrakCsv {

    /** Largest catalogue number we accept: nine digits (OMM NORAD_CAT_ID is 1–9 digits). */
    const val MAX_CATALOG_ID = 999_999_999L

    val GP_REQUIRED = listOf(
        "OBJECT_NAME", "OBJECT_ID", "EPOCH", "MEAN_MOTION", "ECCENTRICITY", "INCLINATION",
        "RA_OF_ASC_NODE", "ARG_OF_PERICENTER", "MEAN_ANOMALY", "NORAD_CAT_ID", "BSTAR",
        "MEAN_MOTION_DOT", "MEAN_MOTION_DDOT",
    )
    val SATCAT_REQUIRED = listOf("OBJECT_NAME", "OBJECT_ID", "NORAD_CAT_ID", "OBJECT_TYPE", "OPS_STATUS_CODE")

    private val EPOCH_PATTERN = Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{1,9})?$""")

    fun parseGp(text: String, source: String): ParseResult<GpRecord> {
        val table = Csv.parse(text)
        val header = table.firstOrNull() ?: return ParseResult(emptyList(), listOf(RowProblem(source, 0, "empty file")))
        val missing = GP_REQUIRED.filter { it !in header }
        if (missing.isNotEmpty()) {
            return ParseResult(emptyList(), listOf(RowProblem(source, 1, "missing columns: ${missing.joinToString()}")))
        }
        val col = header.withIndex().associate { (i, h) -> h to i }
        val records = ArrayList<GpRecord>(table.size)
        val problems = ArrayList<RowProblem>()
        for (rowIndex in 1 until table.size) {
            val row = table[rowIndex]
            if (row.size == 1 && row[0].isBlank()) continue
            val line = rowIndex + 1
            fun field(name: String): String? = col[name]?.let { row.getOrNull(it) }?.trim()?.takeIf { it.isNotEmpty() }
            try {
                val id = parseCatalogId(field("NORAD_CAT_ID"))
                val epoch = field("EPOCH") ?: throw RowException("EPOCH is empty")
                if (!EPOCH_PATTERN.matches(epoch)) throw RowException("EPOCH is not ISO-8601 UTC: $epoch")
                records += GpRecord(
                    catalogId = id,
                    objectName = field("OBJECT_NAME"),
                    objectId = field("OBJECT_ID"),
                    epoch = epoch,
                    meanMotion = number(field("MEAN_MOTION"), "MEAN_MOTION"),
                    eccentricity = number(field("ECCENTRICITY"), "ECCENTRICITY"),
                    inclination = number(field("INCLINATION"), "INCLINATION"),
                    raOfAscNode = number(field("RA_OF_ASC_NODE"), "RA_OF_ASC_NODE"),
                    argOfPericenter = number(field("ARG_OF_PERICENTER"), "ARG_OF_PERICENTER"),
                    meanAnomaly = number(field("MEAN_ANOMALY"), "MEAN_ANOMALY"),
                    bstar = number(field("BSTAR"), "BSTAR"),
                    meanMotionDot = number(field("MEAN_MOTION_DOT"), "MEAN_MOTION_DOT"),
                    meanMotionDdot = number(field("MEAN_MOTION_DDOT"), "MEAN_MOTION_DDOT"),
                    ephemerisType = field("EPHEMERIS_TYPE")?.let { integer(it, "EPHEMERIS_TYPE").toInt() },
                    classificationType = field("CLASSIFICATION_TYPE"),
                    elementSetNo = field("ELEMENT_SET_NO")?.let { integer(it, "ELEMENT_SET_NO") },
                    revAtEpoch = field("REV_AT_EPOCH")?.let { integer(it, "REV_AT_EPOCH") },
                    centerName = field("CENTER_NAME") ?: "EARTH",
                    refFrame = field("REF_FRAME") ?: "TEME",
                    timeSystem = field("TIME_SYSTEM") ?: "UTC",
                    meanElementTheory = field("MEAN_ELEMENT_THEORY") ?: "SGP4",
                )
            } catch (e: RowException) {
                problems += RowProblem(source, line, e.message ?: "unreadable row")
            }
        }
        return ParseResult(records, problems)
    }

    fun parseSatcat(text: String, source: String): ParseResult<SatcatRecord> {
        val table = Csv.parse(text)
        val header = table.firstOrNull() ?: return ParseResult(emptyList(), listOf(RowProblem(source, 0, "empty file")))
        val missing = SATCAT_REQUIRED.filter { it !in header }
        if (missing.isNotEmpty()) {
            return ParseResult(emptyList(), listOf(RowProblem(source, 1, "missing columns: ${missing.joinToString()}")))
        }
        val col = header.withIndex().associate { (i, h) -> h to i }
        val records = ArrayList<SatcatRecord>(table.size)
        val problems = ArrayList<RowProblem>()
        for (rowIndex in 1 until table.size) {
            val row = table[rowIndex]
            if (row.size == 1 && row[0].isBlank()) continue
            fun field(name: String): String? = col[name]?.let { row.getOrNull(it) }?.trim()?.takeIf { it.isNotEmpty() }
            try {
                records += SatcatRecord(
                    catalogId = parseCatalogId(field("NORAD_CAT_ID")),
                    objectName = field("OBJECT_NAME"),
                    objectId = field("OBJECT_ID"),
                    objectType = field("OBJECT_TYPE"),
                    opsStatusCode = field("OPS_STATUS_CODE"),
                    owner = field("OWNER"),
                    launchDate = field("LAUNCH_DATE"),
                    launchSite = field("LAUNCH_SITE"),
                    decayDate = field("DECAY_DATE"),
                    periodMinutes = field("PERIOD")?.let { optionalNumber(it, "PERIOD") },
                    inclinationDeg = field("INCLINATION")?.let { optionalNumber(it, "INCLINATION") },
                    apogeeKm = field("APOGEE")?.let { optionalNumber(it, "APOGEE") },
                    perigeeKm = field("PERIGEE")?.let { optionalNumber(it, "PERIGEE") },
                    rcsM2 = field("RCS")?.let { optionalNumber(it, "RCS") },
                    dataStatusCode = field("DATA_STATUS_CODE"),
                    orbitCenter = field("ORBIT_CENTER"),
                    orbitType = field("ORBIT_TYPE"),
                )
            } catch (e: RowException) {
                problems += RowProblem(source, rowIndex + 1, e.message ?: "unreadable row")
            }
        }
        return ParseResult(records, problems)
    }

    /** Catalogue numbers as Long, 1–9 digits. Never a 5-character field. */
    fun parseCatalogId(text: String?): Long {
        val t = text?.trim() ?: throw RowException("NORAD_CAT_ID is empty")
        if (t.isEmpty() || t.length > 9 || !t.all { it in '0'..'9' }) throw RowException("NORAD_CAT_ID is not a 1-9 digit number: $t")
        val id = t.toLong()
        if (id <= 0L || id > MAX_CATALOG_ID) throw RowException("NORAD_CAT_ID out of range: $t")
        return id
    }

    private fun number(text: String?, name: String): Double {
        val t = text ?: throw RowException("$name is empty")
        val v = t.toDoubleOrNull() ?: throw RowException("$name is not a number: $t")
        if (!v.isFinite()) throw RowException("$name is not finite: $t")
        return v
    }

    /** SATCAT uses empty for "no data"; anything present must still be a finite number. */
    private fun optionalNumber(text: String, name: String): Double = number(text, name)

    private fun integer(text: String, name: String): Long =
        text.toLongOrNull() ?: throw RowException("$name is not an integer: $text")
}

data class ParseResult<T>(val records: List<T>, val problems: List<RowProblem>)

data class RowProblem(val source: String, val line: Int, val message: String)

internal class RowException(message: String) : Exception(message)

/** Minimal RFC 4180 CSV reader: quoted fields, doubled quotes, CRLF or LF. */
internal object Csv {
    fun parse(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val s = text.removePrefix("﻿")
        while (i < s.length) {
            val c = s[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < s.length && s[i + 1] == '"') { field.append('"'); i++ } else inQuotes = false
                } else field.append(c)
            } else when (c) {
                '"' -> inQuotes = true
                ',' -> { row.add(field.toString()); field.setLength(0) }
                '\r' -> {}
                '\n' -> { row.add(field.toString()); field.setLength(0); rows.add(row); row = ArrayList() }
                else -> field.append(c)
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) { row.add(field.toString()); rows.add(row) }
        return rows
    }
}
