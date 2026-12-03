package ark.spacetrace.pose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.MessageDigest
import java.time.Instant
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * WMM2025 against the official NOAA/NCEI material kept unmodified in `src/test/resources/wmm`:
 *
 * * `WMM2025.COF` - the coefficient file (WMM.COF from WMM2025COF.zip);
 * * `WMM2025_TEST_VALUES.txt` - the 12 test points of Table 6 of the technical report;
 * * `WMM2025_TestValues.txt` - the 100 test points shipped with the coefficient file.
 *
 * Sources, checksums and retrieval date are recorded in docs/pose.md.
 */
class Wmm2025Test {

    private fun resource(name: String): ByteArray =
        javaClass.getResourceAsStream("/wmm/$name")?.use { it.readBytes() } ?: throw AssertionError("missing test resource wmm/$name")

    private fun dataLines(name: String): List<List<String>> =
        String(resource(name), Charsets.US_ASCII).lines()
            .filter { it.isNotBlank() && !it.trimStart().startsWith("#") }
            .map { it.trim().split(Regex("\\s+")) }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    // ---- the coefficients ----------------------------------------------------------------------

    @Test
    fun officialFilesAreTheOnesDocumented() {
        assertEquals("dfa8597825af4e0b87ff4198a5b4fb661b3c49f4cd090cd0164e0259b075582f", sha256(resource("WMM2025.COF")))
        assertEquals("ae289c94e2200e4deeae2dfdedf543a8a0e93096512b30d6a754199731f570d0", sha256(resource("WMM2025_TEST_VALUES.txt")))
        assertEquals("e6975b093dddeb6153e0b23cc418425c438167e7c5b1dd795da379cb654f5819", sha256(resource("WMM2025_TestValues.txt")))
        assertEquals(sha256(resource("WMM2025.COF")), Wmm2025Coefficients.SOURCE_SHA256)
    }

    @Test
    fun coefficientFileIsTheWmm2025ModelAndMatchesTheEmbeddedArraysExactly() {
        val lines = String(resource("WMM2025.COF"), Charsets.US_ASCII).lines()
        // README-WMM-COEFS.txt: "verify that the header is: 2025.0 WMM-2025 11/13/2024".
        assertEquals(listOf("2025.0", "WMM-2025", "11/13/2024"), lines[0].trim().split(Regex("\\s+")))
        assertEquals(2025.0, Wmm2025Coefficients.EPOCH, 0.0)
        assertEquals(2025.0, Wmm2025.EPOCH, 0.0)
        assertEquals("WMM-2025", Wmm2025Coefficients.MODEL_NAME)
        assertEquals("11/13/2024", Wmm2025Coefficients.RELEASE_DATE)

        val rows = lines.drop(1).takeWhile { !it.startsWith("9999") }.map { it.trim().split(Regex("\\s+")) }
        assertEquals("degree 12 has 12 * 15 / 2 = 90 coefficient rows", 90, rows.size)
        val c = Wmm2025Coefficients
        assertEquals(90, c.N.size)
        assertEquals(90, c.G.size)
        assertEquals(90, c.H.size)
        assertEquals(90, c.G_DOT.size)
        assertEquals(90, c.H_DOT.size)
        for ((i, row) in rows.withIndex()) {
            assertEquals(6, row.size)
            assertEquals("n in row $i", row[0].toInt(), c.N[i])
            assertEquals("m in row $i", row[1].toInt(), c.M[i])
            // Exact equality of doubles parsed from the same decimal text; -0.0 in the file counts as 0.
            assertTrue("g(${row[0]},${row[1]})", row[2].toDouble() == c.G[i])
            assertTrue("h(${row[0]},${row[1]})", row[3].toDouble() == c.H[i])
            assertTrue("gdot(${row[0]},${row[1]})", row[4].toDouble() == c.G_DOT[i])
            assertTrue("hdot(${row[0]},${row[1]})", row[5].toDouble() == c.H_DOT[i])
        }
        // Rows are the full triangle n = 1..12, m = 0..n in order.
        var i = 0
        for (n in 1..12) for (m in 0..n) {
            assertEquals(n, c.N[i])
            assertEquals(m, c.M[i])
            if (m == 0) {
                assertEquals("h(n,0) is zero by definition", 0.0, c.H[i], 0.0)
                assertEquals(0.0, c.H_DOT[i], 0.0)
            }
            i++
        }
        // Spot values readable in Table 2 of the report.
        assertEquals(-29351.8, c.G[0], 0.0)
        assertEquals(12.0, c.G_DOT[0], 0.0)
        assertEquals(-1410.8, c.G[1], 0.0)
        assertEquals(4545.4, c.H[1], 0.0)
        assertEquals(-21.5, c.H_DOT[1], 0.0)
    }

    @Test
    fun dipoleAxisFromTheFirstThreeCoefficientsMatchesTheReport() {
        // Report section 1.5: "the geomagnetic north pole is at 72.76 W longitude and 80.79 N
        // geocentric latitude ... The axis of the dipole is currently inclined at 9.21 degrees".
        val c = Wmm2025Coefficients
        val g10 = c.G[0]
        val g11 = c.G[1]
        val h11 = c.H[1]
        val tilt = Math.toDegrees(atan(sqrt(g11 * g11 + h11 * h11) / abs(g10)))
        assertEquals(9.21, tilt, 0.005)
        assertEquals(80.79, 90.0 - tilt, 0.005)
        // The dipole's north-seeking end points to the southern hemisphere; the "geomagnetic north
        // pole" is the antipode: longitude atan2(h11, g11) - 180 degrees.
        val southPoleLon = Math.toDegrees(atan2(h11, g11))
        assertEquals(107.24, southPoleLon, 0.005)
        assertEquals(-72.76, southPoleLon - 180.0, 0.005)
    }

    // ---- official test values ------------------------------------------------------------------

    /** Largest absolute difference seen per element, for the validation record in docs/pose.md. */
    private class Deviations {
        var x = 0.0; var y = 0.0; var z = 0.0; var h = 0.0; var f = 0.0; var incl = 0.0; var decl = 0.0
        var xDot = 0.0; var yDot = 0.0; var zDot = 0.0; var hDot = 0.0; var fDot = 0.0; var iDot = 0.0; var dDot = 0.0
        override fun toString() =
            "max |difference|: X %.3g Y %.3g Z %.3g H %.3g F %.3g nT; I %.3g D %.3g deg; ".format(x, y, z, h, f, incl, decl) +
                "Xdot %.3g Ydot %.3g Zdot %.3g Hdot %.3g Fdot %.3g nT/yr; Idot %.3g Ddot %.3g deg/yr".format(xDot, yDot, zDot, hDot, fDot, iDot, dDot)
    }

    /** Rates in the 100-point file are printed to 1e-6; allow three units of that digit (largest found: 1.5e-6 nT/yr). */
    private val RATE_NT = 3e-6
    private val RATE_DEG = 1e-6

    private fun check(what: String, expected: Double, actual: Double, tolerance: Double, previousMax: Double): Double {
        val d = abs(expected - actual)
        if (!(d <= tolerance)) fail("$what: published $expected, computed $actual, difference $d > $tolerance")
        return max(previousMax, d)
    }

    @Test
    fun allTwelveTestPointsOfTheTechnicalReportTable6() {
        // Columns: date, height km, lat, lon, X, Y, Z, H, F, I, D, GV, Xdot, Ydot, Zdot, Hdot, Fdot, Idot, Ddot.
        // Published to 0.1 nT, 0.01 deg, 0.1 nT/yr and 0.01 deg/yr: a correct value differs from the
        // printed one by at most half a unit in the last place.
        val nT = 0.05 + 1e-9
        val deg = 0.005 + 1e-9
        val rows = dataLines("WMM2025_TEST_VALUES.txt")
        assertEquals(12, rows.size)
        val dev = Deviations()
        for (r in rows) {
            val v = r.map { if (it == "NaN") Double.NaN else it.toDouble() }
            val where = "t=${r[0]} h=${r[1]} lat=${r[2]} lon=${r[3]}"
            val (field, validity) = Wmm2025.field(v[2], v[3], v[1], v[0])
            assertEquals(Wmm2025.Validity.VALID, validity)
            dev.x = check("X at $where", v[4], field.northNt, nT, dev.x)
            dev.y = check("Y at $where", v[5], field.eastNt, nT, dev.y)
            dev.z = check("Z at $where", v[6], field.downNt, nT, dev.z)
            dev.h = check("H at $where", v[7], field.horizontalNt, nT, dev.h)
            dev.f = check("F at $where", v[8], field.totalNt, nT, dev.f)
            dev.incl = check("I at $where", v[9], field.inclinationDeg, deg, dev.incl)
            dev.decl = check("D at $where", v[10], field.declinationDeg, deg, dev.decl)
            val sv = Wmm2025.secularVariation(v[2], v[3], v[1], v[0])
            dev.xDot = check("Xdot at $where", v[12], sv.northNtPerYear, nT, dev.xDot)
            dev.yDot = check("Ydot at $where", v[13], sv.eastNtPerYear, nT, dev.yDot)
            dev.zDot = check("Zdot at $where", v[14], sv.downNtPerYear, nT, dev.zDot)
            dev.hDot = check("Hdot at $where", v[15], sv.horizontalNtPerYear, nT, dev.hDot)
            dev.fDot = check("Fdot at $where", v[16], sv.totalNtPerYear, nT, dev.fDot)
            dev.iDot = check("Idot at $where", v[17], sv.inclinationDegPerYear, deg, dev.iDot)
            dev.dDot = check("Ddot at $where", v[18], sv.declinationDegPerYear, deg, dev.dDot)
        }
        println("WMM2025 report Table 6 (12 points): $dev")
    }

    @Test
    fun allHundredTestPointsShippedWithTheCoefficientFile() {
        // Columns: year, altitude km, lat, lon, D, I, H, X, Y, Z, F, dD/dt, dI/dt, dH/dt, dX/dt, dY/dt, dZ/dt, dF/dt.
        //
        // D and I are printed to 0.01 deg and must agree to half a unit (0.005 deg): they do.
        //
        // Intensities and rates are printed to 1e-6. Y, Z and every rate agree with the file to
        // within three units of that last digit. The file's X (and therefore H and F) does NOT agree to
        // 1e-6 nT with the technical report's own equations: an evaluation of those equations in
        // 40-digit arithmetic (next test) differs from the file's X by up to 7.2e-4 nT, two parts
        // in 10^8 of the field, vanishing at the equator. This implementation follows the equations
        // (to 1e-10 nT), so it inherits exactly that difference. The tolerances below are set just
        // above the differences actually found, which are printed and recorded in docs/pose.md;
        // 1e-3 nT of X moves the declination by less than 3e-6 degrees.
        val rows = dataLines("WMM2025_TestValues.txt")
        assertEquals(100, rows.size)
        val dev = Deviations()
        val years = HashSet<Double>()
        for (r in rows) {
            val v = r.map { it.toDouble() }
            years.add(v[0])
            val where = "t=${r[0]} h=${r[1]} lat=${r[2]} lon=${r[3]}"
            val (field, validity) = Wmm2025.field(v[2], v[3], v[1], v[0])
            assertEquals(Wmm2025.Validity.VALID, validity)
            dev.decl = check("D at $where", v[4], field.declinationDeg, 0.005 + 1e-9, dev.decl)
            dev.incl = check("I at $where", v[5], field.inclinationDeg, 0.005 + 1e-9, dev.incl)
            dev.h = check("H at $where", v[6], field.horizontalNt, 1e-3, dev.h)
            dev.x = check("X at $where", v[7], field.northNt, 1e-3, dev.x)
            dev.y = check("Y at $where", v[8], field.eastNt, 5e-6, dev.y)
            dev.z = check("Z at $where", v[9], field.downNt, 5e-6, dev.z)
            dev.f = check("F at $where", v[10], field.totalNt, 1e-3, dev.f)
            val sv = Wmm2025.secularVariation(v[2], v[3], v[1], v[0])
            dev.dDot = check("dD/dt at $where", v[11], sv.declinationDegPerYear, RATE_DEG, dev.dDot)
            dev.iDot = check("dI/dt at $where", v[12], sv.inclinationDegPerYear, RATE_DEG, dev.iDot)
            dev.hDot = check("dH/dt at $where", v[13], sv.horizontalNtPerYear, RATE_NT, dev.hDot)
            dev.xDot = check("dX/dt at $where", v[14], sv.northNtPerYear, RATE_NT, dev.xDot)
            dev.yDot = check("dY/dt at $where", v[15], sv.eastNtPerYear, RATE_NT, dev.yDot)
            dev.zDot = check("dZ/dt at $where", v[16], sv.downNtPerYear, RATE_NT, dev.zDot)
            dev.fDot = check("dF/dt at $where", v[17], sv.totalNtPerYear, RATE_NT, dev.fDot)
        }
        // The set really spans the model's life, both hemispheres and the polar regions.
        assertEquals(setOf(2025.0, 2025.5, 2026.0, 2026.5, 2027.0, 2027.5, 2028.0, 2028.5, 2029.0, 2029.5), years)
        assertTrue(rows.any { it[2].toDouble() >= 89.0 } && rows.any { it[2].toDouble() <= -87.0 })
        println("WMM2025 coefficient-file test values (100 points): $dev")
    }

    @Test
    fun matchesTheReportEquationsEvaluatedIn40DigitArithmetic() {
        // derived_exact_reference_100.txt is NOT an official file: it is produced by
        // pose/tools/wmm_exact_reference.py, which evaluates the report's equations from their
        // definitions (closed-form Legendre functions, no recursion) in 40-digit arithmetic at the
        // 100 official test positions. Agreement here is limited only by double precision.
        val rows = dataLines("derived_exact_reference_100.txt")
        val official = dataLines("WMM2025_TestValues.txt")
        assertEquals(100, rows.size)
        var worst = 0.0
        var fileX = 0.0
        var fileY = 0.0
        var fileZ = 0.0
        for ((i, r) in rows.withIndex()) {
            assertEquals("same positions as the official file", official[i].subList(0, 4), r.subList(0, 4))
            val v = r.map { it.toDouble() }
            val field = Wmm2025.field(v[2], v[3], v[1], v[0]).first
            val where = "t=${r[0]} h=${r[1]} lat=${r[2]} lon=${r[3]}"
            worst = check("X at $where", v[4], field.northNt, 1e-9, worst)
            worst = check("Y at $where", v[5], field.eastNt, 1e-9, worst)
            worst = check("Z at $where", v[6], field.downNt, 1e-9, worst)
            // How far the official file is from the exact evaluation of the equations.
            fileX = max(fileX, abs(official[i][7].toDouble() - v[4]))
            fileY = max(fileY, abs(official[i][8].toDouble() - v[5]))
            fileZ = max(fileZ, abs(official[i][9].toDouble() - v[6]))
        }
        println("WMM2025 vs 40-digit evaluation of the report equations (100 points): max |difference| = %.3g nT".format(worst))
        println("Official 100-point file vs the same 40-digit evaluation: max |difference| X %.3g Y %.3g Z %.3g nT".format(fileX, fileY, fileZ))
        // The documented finding, pinned so that a corrected official file would be noticed:
        assertTrue("official X differs from the equations by $fileX nT", fileX > 5e-4 && fileX < 1e-3)
        assertTrue(fileY < 1e-6 && fileZ < 5e-6)
    }

    @Test
    fun modelDipPolesHaveAVerticalField() {
        // Report section 1.5: "In 2025.0 the north dip pole computed from WMM2025 is located at
        // longitude 139.30 E and geodetic latitude 85.76 N and the south dip pole at longitude
        // 135.08 E and geodetic latitude 63.85 S." At a dip pole the field is vertical (H = 0);
        // the positions are rounded to 0.01 degrees (~1 km), so H is small rather than zero.
        val north = Wmm2025.field(85.76, 139.30, 0.0, 2025.0).first
        val south = Wmm2025.field(-63.85, 135.08, 0.0, 2025.0).first
        println("H at the published dip poles: north %.1f nT, south %.1f nT".format(north.horizontalNt, south.horizontalNt))
        assertTrue("north dip pole H = ${north.horizontalNt}", north.horizontalNt < 30.0)
        assertTrue("south dip pole H = ${south.horizontalNt}", south.horizontalNt < 30.0)
        assertTrue(north.inclinationDeg > 89.95)
        assertTrue(south.inclinationDeg < -89.95)
        assertEquals(Wmm2025.DeclinationReliability.BLACKOUT_ZONE, Wmm2025.declinationReliability(85.76, north))
        assertEquals(Wmm2025.DeclinationReliability.BLACKOUT_ZONE, Wmm2025.declinationReliability(-63.85, south))
        // 200 km away the field is already clearly inclined: H is not small everywhere.
        assertTrue(Wmm2025.field(84.0, 139.30, 0.0, 2025.0).first.horizontalNt > 500.0)
    }

    // ---- self-consistency of the elements ------------------------------------------------------

    @Test
    fun elementsAreConsistentWithTheComponents() {
        for ((lat, lon) in listOf(Pair(51.5, -0.13), Pair(-33.9, 151.2), Pair(13.08, 80.27), Pair(64.1, -21.9), Pair(-54.8, -68.3))) {
            val f = Wmm2025.field(lat, lon, 0.2, 2026.9).first
            assertEquals(sqrt(f.northNt * f.northNt + f.eastNt * f.eastNt), f.horizontalNt, 1e-9)
            assertEquals(sqrt(f.horizontalNt * f.horizontalNt + f.downNt * f.downNt), f.totalNt, 1e-9)
            assertEquals(Math.toDegrees(atan2(f.eastNt, f.northNt)), f.declinationDeg, 1e-12)
            assertEquals(Math.toDegrees(atan2(f.downNt, f.horizontalNt)), f.inclinationDeg, 1e-12)
            // Earth's surface field is 23 000 .. 67 000 nT (report Table 1).
            assertTrue(f.totalNt > 23_000.0 && f.totalNt < 67_000.0)
        }
        // Field points down in the north, up in the south.
        assertTrue(Wmm2025.field(60.0, 10.0, 0.0, 2026.0).first.downNt > 0)
        assertTrue(Wmm2025.field(-60.0, 10.0, 0.0, 2026.0).first.downNt < 0)
        // Longitude is periodic.
        val a = Wmm2025.field(40.0, -75.0, 0.0, 2026.0).first
        val b = Wmm2025.field(40.0, 285.0, 0.0, 2026.0).first
        assertEquals(a.declinationDeg, b.declinationDeg, 1e-10)
        assertEquals(a.totalNt, b.totalNt, 1e-7)
    }

    @Test
    fun secularVariationIsTheTimeDerivativeOfTheField() {
        // Finite difference over +-0.25 years against the analytic rates.
        for ((lat, lon) in listOf(Pair(51.5, -0.13), Pair(-33.9, 151.2), Pair(13.08, 80.27), Pair(78.2, 15.6))) {
            val t = 2027.3
            val before = Wmm2025.field(lat, lon, 0.0, t - 0.25).first
            val after = Wmm2025.field(lat, lon, 0.0, t + 0.25).first
            val sv = Wmm2025.secularVariation(lat, lon, 0.0, t)
            assertEquals((after.northNt - before.northNt) / 0.5, sv.northNtPerYear, 1e-8)
            assertEquals((after.eastNt - before.eastNt) / 0.5, sv.eastNtPerYear, 1e-8)
            assertEquals((after.downNt - before.downNt) / 0.5, sv.downNtPerYear, 1e-8)
            assertEquals((after.totalNt - before.totalNt) / 0.5, sv.totalNtPerYear, 1e-3)
            assertEquals((after.declinationDeg - before.declinationDeg) / 0.5, sv.declinationDegPerYear, 1e-5)
            assertEquals((after.inclinationDeg - before.inclinationDeg) / 0.5, sv.inclinationDegPerYear, 1e-5)
        }
    }

    // ---- validity ------------------------------------------------------------------------------

    @Test
    fun datesOutsideTheModelEpochAreComputedButFlagged() {
        fun validity(year: Double) = Wmm2025.field(48.0, 11.0, 0.5, year).second
        assertEquals(Wmm2025.Validity.VALID, validity(2025.0))
        assertEquals(Wmm2025.Validity.VALID, validity(2026.92))
        assertEquals(Wmm2025.Validity.VALID, validity(2029.999))
        assertEquals(Wmm2025.Validity.OUTSIDE_MODEL_EPOCH, validity(2030.0))
        assertEquals(Wmm2025.Validity.OUTSIDE_MODEL_EPOCH, validity(2024.999))
        assertEquals(Wmm2025.Validity.OUTSIDE_MODEL_EPOCH, validity(2035.0))
        // Still computed: linear continuation, continuous across the boundary.
        val inside = Wmm2025.field(48.0, 11.0, 0.5, 2029.999).first
        val outside = Wmm2025.field(48.0, 11.0, 0.5, 2030.001).first
        assertEquals(inside.declinationDeg, outside.declinationDeg, 1e-3)
        assertTrue(Wmm2025.field(48.0, 11.0, 0.5, 2035.0).first.totalNt.isFinite())
        assertEquals(2025.0, Wmm2025.VALID_FROM, 0.0)
        assertEquals(2030.0, Wmm2025.VALID_UNTIL, 0.0)
    }

    @Test
    fun invalidPositionsAreRejected() {
        for (bad in listOf(
            { Wmm2025.field(90.0001, 0.0, 0.0, 2026.0) },
            { Wmm2025.field(-91.0, 0.0, 0.0, 2026.0) },
            { Wmm2025.field(Double.NaN, 0.0, 0.0, 2026.0) },
            { Wmm2025.field(0.0, Double.POSITIVE_INFINITY, 0.0, 2026.0) },
            { Wmm2025.field(0.0, 0.0, Double.NaN, 2026.0) },
            { Wmm2025.field(0.0, 0.0, 0.0, Double.NaN) },
        )) {
            try {
                bad()
                fail("expected IllegalArgumentException")
            } catch (expected: IllegalArgumentException) {
                // good
            }
        }
    }

    @Test
    fun decimalYearOfAnInstant() {
        assertEquals(2025.0, Wmm2025.decimalYear(Instant.parse("2025-01-01T00:00:00Z")), 0.0)
        assertEquals(2026.0, Wmm2025.decimalYear(Instant.parse("2026-01-01T00:00:00Z")), 0.0)
        // Middle of a 365-day year is 2 July 12:00 UTC.
        assertEquals(2026.5, Wmm2025.decimalYear(Instant.parse("2026-07-02T12:00:00Z")), 1e-12)
        // 2028 is a leap year: its middle is 2 July 00:00 UTC.
        assertEquals(2028.5, Wmm2025.decimalYear(Instant.parse("2028-07-02T00:00:00Z")), 1e-12)
        // 2 December 2026 12:00 UTC is day 335.5 of 365.
        assertEquals(2026.0 + 335.5 / 365.0, Wmm2025.decimalYear(Instant.parse("2026-12-02T12:00:00Z")), 1e-12)
        // The last second of a year stays in that year; the next instant is the new year.
        val last = Wmm2025.decimalYear(Instant.parse("2029-12-31T23:59:59.999Z"))
        assertTrue(last < 2030.0 && last > 2029.9999999)
        assertEquals(Wmm2025.Validity.VALID, Wmm2025.field(0.0, 0.0, 0.0, last).second)
        assertEquals(Wmm2025.Validity.OUTSIDE_MODEL_EPOCH, Wmm2025.field(0.0, 0.0, 0.0, Wmm2025.decimalYear(Instant.parse("2030-01-01T00:00:00Z"))).second)
    }

    // ---- geographic poles ----------------------------------------------------------------------

    @Test
    fun geographicPolesGiveFiniteValuesAndAreFlagged() {
        for (lat in doubleArrayOf(90.0, -90.0)) {
            var reference: Wmm2025.Field? = null
            var lon = -180.0
            while (lon <= 180.0) {
                val (f, validity) = Wmm2025.field(lat, lon, 0.0, 2026.5)
                assertEquals(Wmm2025.Validity.VALID, validity)
                for (value in listOf(f.northNt, f.eastNt, f.downNt, f.horizontalNt, f.totalNt, f.inclinationDeg, f.declinationDeg)) {
                    assertTrue("finite at lat=$lat lon=$lon", value.isFinite())
                }
                assertEquals(Wmm2025.DeclinationReliability.UNDEFINED_AT_GEOGRAPHIC_POLE, Wmm2025.declinationReliability(lat, f))
                val sv = Wmm2025.secularVariation(lat, lon, 0.0, 2026.5)
                assertTrue(sv.declinationDegPerYear.isFinite() && sv.totalNtPerYear.isFinite())

                // The physical field at the pole is one vector whatever longitude is passed in:
                // H, Z, F and I must not depend on it...
                val ref = reference ?: f.also { reference = it }
                assertEquals(ref.horizontalNt, f.horizontalNt, 1e-6)
                assertEquals(ref.downNt, f.downNt, 1e-6)
                assertEquals(ref.totalNt, f.totalNt, 1e-6)
                assertEquals(ref.inclinationDeg, f.inclinationDeg, 1e-9)
                // ...while "north" is taken along the meridian of that longitude, so the declination
                // turns degree for degree with it: D - lon is constant at the north pole, D + lon at
                // the south pole. That is exactly why it cannot be used.
                val invariant = if (lat > 0) f.declinationDeg - lon else f.declinationDeg + lon
                val refInvariant = if (lat > 0) ref.declinationDeg - (-180.0) else ref.declinationDeg + (-180.0)
                assertEquals(0.0, Angles.wrap180(invariant - refInvariant), 1e-9)
                lon += 22.5
            }
            // The pole value is the limit of approaching along the same meridian (no jump).
            for (meridian in doubleArrayOf(0.0, 77.0, -140.0)) {
                val at = Wmm2025.field(lat, meridian, 0.0, 2026.5).first
                val near = Wmm2025.field(lat * (1 - 1e-9), meridian, 0.0, 2026.5).first
                assertEquals(at.northNt, near.northNt, 1e-3)
                assertEquals(at.eastNt, near.eastNt, 1e-3)
                assertEquals(at.downNt, near.downNt, 1e-3)
                assertEquals(at.declinationDeg, near.declinationDeg, 1e-6)
            }
        }
        // Sanity of the numbers themselves: at the north geographic pole the field is steep and strong.
        val np = Wmm2025.field(90.0, 0.0, 0.0, 2025.0).first
        assertTrue(np.inclinationDeg > 85.0 && np.totalNt > 55_000.0 && np.horizontalNt < 3_000.0)
    }

    @Test
    fun declinationReliabilityZones() {
        fun field(h: Double) = Wmm2025.Field(h, 0.0, 50_000.0, h, 50_000.0, 80.0, 0.0)
        assertEquals(Wmm2025.DeclinationReliability.OK, Wmm2025.declinationReliability(50.0, field(18_000.0)))
        assertEquals(Wmm2025.DeclinationReliability.OK, Wmm2025.declinationReliability(50.0, field(6_000.0)))
        assertEquals(Wmm2025.DeclinationReliability.CAUTION_ZONE, Wmm2025.declinationReliability(50.0, field(5_999.0)))
        assertEquals(Wmm2025.DeclinationReliability.CAUTION_ZONE, Wmm2025.declinationReliability(50.0, field(2_000.0)))
        assertEquals(Wmm2025.DeclinationReliability.BLACKOUT_ZONE, Wmm2025.declinationReliability(50.0, field(1_999.0)))
        assertEquals(Wmm2025.DeclinationReliability.UNDEFINED_AT_GEOGRAPHIC_POLE, Wmm2025.declinationReliability(89.95, field(18_000.0)))
        assertEquals(Wmm2025.DeclinationReliability.UNDEFINED_AT_GEOGRAPHIC_POLE, Wmm2025.declinationReliability(-89.95, field(18_000.0)))
        assertEquals(Wmm2025.DeclinationReliability.OK, Wmm2025.declinationReliability(89.8, field(18_000.0)))
        // Real places: inhabited mid-latitudes are OK.
        for ((lat, lon) in listOf(Pair(51.5, -0.13), Pair(40.7, -74.0), Pair(-33.9, 151.2), Pair(13.08, 80.27), Pair(35.7, 139.7), Pair(64.1, -21.9))) {
            assertEquals("($lat, $lon)", Wmm2025.DeclinationReliability.OK, Wmm2025.declinationReliability(lat, Wmm2025.field(lat, lon, 0.0, 2026.9).first))
        }
    }

    @Test
    fun declinationUncertaintyFormulaOfTheReport() {
        // Equation (43): sqrt(0.26^2 + (5417/H)^2); "dD = 0.29 deg where H = 41875 nT".
        assertEquals(0.29, Wmm2025.declinationUncertaintyDeg(41_875.0), 0.0005)
        assertEquals(sqrt(0.26 * 0.26 + 1.0), Wmm2025.declinationUncertaintyDeg(5_417.0), 1e-12)
        assertTrue(Wmm2025.declinationUncertaintyDeg(2_000.0) > 2.7)
    }

    // ---- what the app relies on: declination varies slowly -------------------------------------

    @Test
    fun declinationChangesSlowlyWithPositionAndTimeWherePeopleLive() {
        // The app knows only the observing *city*. How wrong can the declination be 50 km from the
        // point used, and a year after it was computed? Probe 8 directions at 50 km.
        data class Place(val name: String, val lat: Double, val lon: Double)
        val places = listOf(
            Place("London", 51.51, -0.13), Place("New York", 40.71, -74.01), Place("Los Angeles", 34.05, -118.24),
            Place("Sao Paulo", -23.55, -46.63), Place("Cape Town", -33.92, 18.42), Place("Chennai", 13.08, 80.27),
            Place("Tokyo", 35.68, 139.69), Place("Sydney", -33.87, 151.21), Place("Reykjavik", 64.15, -21.94),
            Place("Anchorage", 61.22, -149.90), Place("Tromso", 69.65, 18.96), Place("Ushuaia", -54.80, -68.30),
        )
        val t = 2026.92
        var worstShift = 0.0
        var worstYear = 0.0
        val report = StringBuilder()
        for (p in places) {
            val d0 = Wmm2025.field(p.lat, p.lon, 0.0, t).first.declinationDeg
            var shift = 0.0
            for (k in 0 until 8) {
                val bearing = Math.toRadians(45.0 * k)
                val dLat = 50.0 / 111.2 * cos(bearing)
                val dLon = 50.0 / (111.2 * cos(Math.toRadians(p.lat))) * sin(bearing)
                val d = Wmm2025.field(p.lat + dLat, p.lon + dLon, 0.0, t).first.declinationDeg
                shift = max(shift, abs(Angles.wrap180(d - d0)))
            }
            val perYear = abs(Wmm2025.secularVariation(p.lat, p.lon, 0.0, t).declinationDegPerYear)
            report.append("  %-12s D = %7.2f deg, max change within 50 km = %.3f deg, drift = %.3f deg/yr%n".format(p.name, d0, shift, perYear))
            worstShift = max(worstShift, shift)
            worstYear = max(worstYear, perYear)
        }
        println("Declination sensitivity at $t:\n$report  worst: %.3f deg per 50 km, %.3f deg/yr".format(worstShift, worstYear))
        // Limits with a little headroom over the numbers printed above (recorded in docs/pose.md):
        // under 1 degree per 50 km even at 70 N, and under half a degree per year.
        assertTrue("worst change within 50 km was $worstShift", worstShift < 1.0)
        assertTrue("worst drift was $worstYear deg/yr", worstYear < 0.5)
        // The effect is real, not zero: the test would notice if the probe stopped probing.
        assertTrue(worstShift > 0.3 && worstYear > 0.1)
    }
}
