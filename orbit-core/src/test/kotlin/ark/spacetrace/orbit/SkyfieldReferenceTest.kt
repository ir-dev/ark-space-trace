package ark.spacetrace.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max

/**
 * Independent check against Skyfield 1.55 / python-sgp4 2.27 / JPL DE421. The fixtures are written
 * by orbit-core/tools/reference/make_reference.py (see its header for how to regenerate them).
 *
 * Column sets: m_ = Skyfield forced to this module's documented model (UT1 := UTC, no polar
 * motion): tight tolerances. u_ = Skyfield defaults (real UT1): the difference is the price of
 * UT1 = UTC. p_ = real UT1 and IERS polar motion: the full price of both simplifications.
 * Every maximum is written to build/reports/validation/skyfield.txt and quoted in docs/science.md.
 */
class SkyfieldReferenceTest {
    private val section = "skyfield"

    private class Max {
        var value = 0.0
        var where = ""
        fun add(v: Double, w: String) {
            assertTrue("non-finite difference at $w", v.isFinite())
            if (v > value) {
                value = v
                where = w
            }
        }

        override fun toString(): String = "%.3e (%s)".format(value, where)
    }

    private fun vec(row: Map<String, String>, prefix: String, a: String, b: String, c: String) =
        Vec3(row.getValue(prefix + a).toDouble(), row.getValue(prefix + b).toDouble(), row.getValue(prefix + c).toDouble())

    private fun lonDiffDeg(a: Double, b: Double): Double {
        var d = (a - b) % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return abs(d)
    }

    @Test
    fun temeStatesMatchPythonSgp4() {
        val rows = TestSupport.csv("reference/sat_states.csv")
        val dr = Max()
        val dv = Max()
        for (row in rows) {
            val p = Fixtures.propagator(row.getValue("sat"))
            val minutes = row.getValue("minutes_since_epoch").toDouble()
            val s = p.propagateMinutes(minutes) as StateResult.Ok
            val where = "${row["sat"]} t=$minutes min"
            dr.add((s.positionTemeKm - vec(row, "teme_", "x_km", "y_km", "z_km")).norm(), where)
            dv.add((s.velocityTemeKmS - vec(row, "teme_", "vx_kms", "vy_kms", "vz_kms")).norm(), where)
            // the same state through the Instant-based entry point
            val viaInstant = p.propagate(Fixtures.instant(row.getValue("t_utc"))) as StateResult.Ok
            assertTrue((viaInstant.positionTemeKm - s.positionTemeKm).norm() < 1.0e-8)
        }
        TestSupport.report(section, "TEME vs python-sgp4 (OMM init, WGS-72, opsmode a), ${rows.size} states: max |dr| = $dr km, max |dv| = $dv km/s")
        // fixtures are printed with 9 (km) and 12 (km/s) decimals
        assertTrue("TEME position: $dr", dr.value < 5.0e-8)
        assertTrue("TEME velocity: $dv", dv.value < 5.0e-11)
    }

    @Test
    fun earthFixedStatesAndSubPointsMatchSkyfield() {
        val rows = TestSupport.csv("reference/sat_states.csv")
        val variants = listOf("m", "u", "p").filter { rows.first().containsKey(it + "_x_km") }
        assertTrue("model-matched columns are required", "m" in variants)
        for (v in variants) {
            val dr = Max()
            val dv = Max()
            val dLat = Max()
            val dLon = Max()
            val dH = Max()
            for (row in rows) {
                val p = Fixtures.propagator(row.getValue("sat"))
                val at = Fixtures.instant(row.getValue("t_utc"))
                // these comparisons are about frames, not about freshness: bypass the bounds on purpose
                val s = p.propagate(at) as StateResult.Ok
                val (rEcef, vEcef) = Frames.temeToEcef(s.positionTemeKm, s.velocityTemeKmS, at)
                val sub = Frames.ecefToGeodetic(rEcef)
                val where = "${row["sat"]} ${row["t_utc"]}"
                dr.add((rEcef - vec(row, v + "_", "x_km", "y_km", "z_km")).norm(), where)
                dv.add((vEcef - vec(row, v + "_", "vx_kms", "vy_kms", "vz_kms")).norm(), where)
                dLat.add(abs(sub.latitudeDeg - row.getValue(v + "_lat_deg").toDouble()), where)
                dLon.add(lonDiffDeg(sub.longitudeDeg, row.getValue(v + "_lon_deg").toDouble()) * cos(Math.toRadians(sub.latitudeDeg)), where)
                dH.add(abs(sub.heightKm - row.getValue(v + "_h_km").toDouble()), where)
            }
            TestSupport.report(
                section,
                "Earth-fixed vs Skyfield [$v], ${rows.size} states: max |dr| = $dr km, max |dv| = $dv km/s, " +
                    "sub-point max |dlat| = $dLat deg, max |dlon| cos(lat) = $dLon deg, max |dh| = $dH km",
            )
            when (v) {
                "m" -> {
                    assertTrue("ECEF position [m]: $dr", dr.value < 2.0e-5)
                    assertTrue("ECEF velocity [m]: $dv", dv.value < 2.0e-7)
                    assertTrue("latitude [m]: $dLat", dLat.value < 1.0e-6)
                    assertTrue("longitude [m]: $dLon", dLon.value < 1.0e-6)
                    assertTrue("height [m]: $dH", dH.value < 1.0e-4)
                }
                // UT1 - UTC is below 0.9 s by definition: at most 0.9 s * 7.292e-5 rad/s * r.
                // Polar motion below 0.6 arcsec adds at most 3e-6 * r. The fixtures stay well inside.
                else -> {
                    assertTrue("ECEF position [$v]: $dr", dr.value < 0.9 * 7.2921e-5 * 47000.0 + 0.2)
                    assertTrue("latitude [$v]: $dLat", dLat.value < 3.0e-4)
                    assertTrue("longitude [$v]: $dLon", dLon.value < 0.9 * 15.0 / 3600.0 + 3.0e-4)
                }
            }
        }
    }

    @Test
    fun lookAnglesMatchSkyfield() {
        val rows = TestSupport.csv("reference/sat_looks.csv")
        val variants = listOf("m", "u", "p").filter { rows.first().containsKey(it + "_az_deg") }
        val cases = rows.map { it.getValue("case") }.toSet()
        assertTrue("fixtures must hold the zenith and azimuth-wrap geometries", cases.containsAll(listOf("FIXED", "ZENITH", "AZWRAP")))
        var maxEl = -90.0
        var wrapLow = false
        var wrapHigh = false
        for (v in variants) {
            val dSep = Max()
            val dRange = Max()
            val dRate = Max()
            val dEl = Max()
            for (row in rows) {
                val p = Fixtures.propagator(row.getValue("sat"))
                val at = Fixtures.instant(row.getValue("t_utc"))
                val observer = Geodetic(
                    row.getValue("obs_lat_deg").toDouble(), row.getValue("obs_lon_deg").toDouble(), row.getValue("obs_h_m").toDouble() / 1000.0,
                )
                val s = p.propagate(at) as StateResult.Ok
                val (rEcef, vEcef) = Frames.temeToEcef(s.positionTemeKm, s.velocityTemeKmS, at)
                val look = Topocentric.look(observer, rEcef, vEcef)
                assertTrue(look.azimuthDeg >= 0.0 && look.azimuthDeg < 360.0)
                val refAz = row.getValue(v + "_az_deg").toDouble()
                val refEl = row.getValue(v + "_el_deg").toDouble()
                val where = "${row["case"]} ${row["sat"]} ${row["obs"]} ${row["t_utc"]}"
                dSep.add(Fixtures.separationDeg(look.azimuthDeg, look.elevationDeg, refAz, refEl), where)
                dEl.add(abs(look.elevationDeg - refEl), where)
                dRange.add(abs(look.rangeKm - row.getValue(v + "_range_km").toDouble()), where)
                dRate.add(abs(look.rangeRateKmS - row.getValue(v + "_range_rate_kms").toDouble()), where)
                if (v == "m") {
                    maxEl = max(maxEl, look.elevationDeg)
                    if (row["case"] == "AZWRAP") {
                        if (look.azimuthDeg < 5.0) wrapLow = true
                        if (look.azimuthDeg > 355.0) wrapHigh = true
                        // across the wrap the two azimuths must agree as angles, not as numbers
                        assertTrue(lonDiffDeg(look.azimuthDeg, refAz) < 1.0e-3)
                    }
                    // the one-stop calculator must give the same numbers when the time is inside the bounds
                    val viaCalculator = StateCalculator.compute(p, at, observer)
                    if (viaCalculator is ObjectStateResult.Ok) {
                        assertEquals(look, viaCalculator.state.look)
                    }
                }
            }
            TestSupport.report(
                section,
                "look angles vs Skyfield [$v], ${rows.size} rows: max on-sky separation = $dSep deg, max |d elevation| = $dEl deg, " +
                    "max |d range| = $dRange km, max |d range rate| = $dRate km/s",
            )
            if (v == "m") {
                assertTrue("direction [m]: $dSep", dSep.value < 2.0e-6)
                assertTrue("range [m]: $dRange", dRange.value < 2.0e-5)
                assertTrue("range rate [m]: $dRate", dRate.value < 2.0e-7)
            } else {
                // a 0.9 s Earth-rotation error seen from 400 km away can reach ~0.06 deg; fixtures are far below
                assertTrue("direction [$v]: $dSep", dSep.value < 0.06)
            }
        }
        TestSupport.report(section, "look-angle fixtures: highest elevation %.5f deg; azimuth wrap covered on both sides of north: %s".format(maxEl, wrapLow && wrapHigh))
        assertTrue("near-zenith case must reach above 89.9 deg, got $maxEl", maxEl > 89.9)
        assertTrue("azimuth-wrap case must see both sides of north", wrapLow && wrapHigh)
    }

    @Test
    fun sunAndMoonGeocentricMatchDe421() {
        val rows = TestSupport.csv("reference/sun_moon_geocentric.csv")
        val sunAngle = Max()
        val sunDist = Max()
        val moonAngle = Max()
        val moonDist = Max()
        for (row in rows) {
            val at = Fixtures.instant(row.getValue("t_utc"))
            val where = row.getValue("t_utc")
            val sun = SunModel.positionEciKm(at)
            val sunRef = vec(row, "sun_", "x_km", "y_km", "z_km")
            sunAngle.add(Fixtures.angleDeg(sun, sunRef), where)
            sunDist.add(abs(sun.norm() - sunRef.norm()) / sunRef.norm(), where)
            val moon = MoonModel.positionEciKm(at)
            val moonRef = vec(row, "moon_", "x_km", "y_km", "z_km")
            moonAngle.add(Fixtures.angleDeg(moon, moonRef), where)
            moonDist.add(abs(moon.norm() - moonRef.norm()) / moonRef.norm(), where)
        }
        TestSupport.report(
            section,
            "Sun model vs DE421 apparent (true equator/equinox of date), ${rows.size} dates 2000-2040: max direction error = $sunAngle deg, " +
                "max relative distance error = $sunDist",
        )
        TestSupport.report(
            section,
            "Moon model vs DE421 apparent (true equator/equinox of date), ${rows.size} dates 2000-2040: max direction error = $moonAngle deg, " +
                "max relative distance error = $moonDist",
        )
        assertTrue("Sun direction: $sunAngle", sunAngle.value < 0.02)
        assertTrue("Sun distance: $sunDist", sunDist.value < 5.0e-4)
        assertTrue("Moon direction: $moonAngle", moonAngle.value < 0.5)
        assertTrue("Moon distance: $moonDist", moonDist.value < 0.02)
    }

    @Test
    fun sunAndMoonAltAzMatchSkyfield() {
        val rows = TestSupport.csv("reference/sun_moon_altaz.csv")
        for (v in listOf("m", "u")) {
            val sunSep = Max()
            val sunEl = Max()
            val moonSep = Max()
            val moonEl = Max()
            val moonDist = Max()
            for (row in rows) {
                val at = Fixtures.instant(row.getValue("t_utc"))
                val observer = Geodetic(
                    row.getValue("obs_lat_deg").toDouble(), row.getValue("obs_lon_deg").toDouble(), row.getValue("obs_h_m").toDouble() / 1000.0,
                )
                val where = "${row["obs"]} ${row["t_utc"]}"
                val sun = SunModel.look(observer, at)
                sunSep.add(Fixtures.separationDeg(sun.azimuthDeg, sun.elevationDeg, row.getValue(v + "_sun_az_deg").toDouble(), row.getValue(v + "_sun_el_deg").toDouble()), where)
                sunEl.add(abs(sun.elevationDeg - row.getValue(v + "_sun_el_deg").toDouble()), where)
                assertEquals(sun.elevationDeg, SkyDarkness.sunElevationDeg(observer, at), 0.0)
                val moon = MoonModel.look(observer, at)
                moonSep.add(Fixtures.separationDeg(moon.azimuthDeg, moon.elevationDeg, row.getValue(v + "_moon_az_deg").toDouble(), row.getValue(v + "_moon_el_deg").toDouble()), where)
                moonEl.add(abs(moon.elevationDeg - row.getValue(v + "_moon_el_deg").toDouble()), where)
                moonDist.add(abs(moon.rangeKm - row.getValue(v + "_moon_dist_km").toDouble()), where)
            }
            TestSupport.report(
                section,
                "Sun/Moon topocentric vs Skyfield apparent alt/az [$v], ${rows.size} rows (7 observers x 60 dates 2024-2028): " +
                    "Sun max separation = $sunSep deg, max |d elevation| = $sunEl deg; " +
                    "Moon max separation = $moonSep deg, max |d elevation| = $moonEl deg, max |d distance| = $moonDist km",
            )
            assertTrue("Sun alt/az [$v]: $sunSep", sunSep.value < 0.03)
            assertTrue("Moon alt/az [$v]: $moonSep", moonSep.value < 0.5)
        }
    }

    @Test
    fun brightStarsMatchSkyfield() {
        val rows = TestSupport.csv("reference/stars_altaz.csv")
        val byName = BrightStars.stars.associateBy { it.name }
        assertEquals("every catalogue star is in the fixture", BrightStars.stars.size, rows.map { it.getValue("star") }.toSet().size)
        for (v in listOf("m", "u")) {
            val sep = Max()
            val dEl = Max()
            for (row in rows) {
                val star = byName.getValue(row.getValue("star"))
                val at = Fixtures.instant(row.getValue("t_utc"))
                val observer = Geodetic(
                    row.getValue("obs_lat_deg").toDouble(), row.getValue("obs_lon_deg").toDouble(), row.getValue("obs_h_m").toDouble() / 1000.0,
                )
                val d = BrightStars.direction(star, observer, at)!!
                val where = "${star.name} ${row["obs"]} ${row["t_utc"]}"
                sep.add(Fixtures.separationDeg(d.azimuthDeg, d.elevationDeg, row.getValue(v + "_az_deg").toDouble(), row.getValue(v + "_el_deg").toDouble()), where)
                dEl.add(abs(d.elevationDeg - row.getValue(v + "_el_deg").toDouble()), where)
                val look = BrightStars.look(star, observer, at)!!
                assertEquals(d.azimuthDeg, look.azimuthDeg, 0.0)
                assertEquals(d.elevationDeg, look.elevationDeg, 0.0)
                assertEquals(0.0, look.rangeKm, 0.0)
            }
            TestSupport.report(
                section,
                "bright stars vs Skyfield apparent alt/az [$v], ${rows.size} rows (58 stars x 4 observers x 4 dates 2015-2035): " +
                    "max separation = $sep deg, max |d elevation| = $dEl deg",
            )
            assertTrue("stars [$v]: $sep", sep.value < 0.02)
        }
    }

    @Test
    fun catalogueInCodeEqualsCatalogueFixture() {
        val rows = TestSupport.csv("reference/stars_catalog.csv")
        assertEquals(rows.size, BrightStars.stars.size)
        for ((i, row) in rows.withIndex()) {
            val s = BrightStars.stars[i]
            assertEquals(row.getValue("name"), s.name)
            assertEquals(row.getValue("hr").toInt(), s.hr)
            assertEquals(row.getValue("ra_j2000_deg").toDouble(), s.raJ2000Deg, 0.0)
            assertEquals(row.getValue("dec_j2000_deg").toDouble(), s.decJ2000Deg, 0.0)
            assertEquals(row.getValue("vmag").toDouble(), s.vMag, 0.0)
            assertEquals(row.getValue("pm_ra_cosdec_mas_yr").toDouble(), s.pmRaCosDecMasPerYr, 0.0)
            assertEquals(row.getValue("pm_dec_mas_yr").toDouble(), s.pmDecMasPerYr, 0.0)
        }
        // brightest first, all at or above the documented magnitude limit
        assertTrue(BrightStars.stars.zipWithNext().all { (a, b) -> a.vMag <= b.vMag })
        assertTrue(BrightStars.stars.all { it.vMag <= 2.10 })
        assertEquals("Sirius", BrightStars.stars.first().name)
    }
}
