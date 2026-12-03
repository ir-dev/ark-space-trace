package ark.spacetrace.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Random
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Geometry with answers known in closed form: time, geodesy, local horizon, azimuth conventions. */
class GeometryTest {
    private val deg = Math.PI / 180.0
    private val a = Earth.WGS84_A_KM

    private fun circularDiffDeg(x: Double, y: Double): Double {
        var d = (x - y) % 360.0
        if (d > 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return abs(d)
    }

    /** East, north and up unit vectors of an observer, written out independently of the code under test. */
    private fun axes(o: Geodetic): Triple<Vec3, Vec3, Vec3> {
        val lat = o.latitudeDeg * deg
        val lon = o.longitudeDeg * deg
        val east = Vec3(-sin(lon), cos(lon), 0.0)
        val north = Vec3(-sin(lat) * cos(lon), -sin(lat) * sin(lon), cos(lat))
        val up = Vec3(cos(lat) * cos(lon), cos(lat) * sin(lon), sin(lat))
        return Triple(east, north, up)
    }

    private fun targetAt(o: Geodetic, eastKm: Double, northKm: Double, upKm: Double): Vec3 {
        val (e, n, u) = axes(o)
        return Frames.geodeticToEcef(o) + e * eastKm + n * northKm + u * upKm
    }

    // ---- time ---------------------------------------------------------------------------------

    @Test
    fun julianDatesAndSiderealTime() {
        assertEquals(2451545.0, Frames.julianDate(Instant.parse("2000-01-01T12:00:00Z")), 0.0)
        assertEquals(2440587.5, Frames.julianDate(Instant.parse("1970-01-01T00:00:00Z")), 0.0)
        assertEquals(2433281.5, Frames.julianDate(Instant.parse("1949-12-31T00:00:00Z")), 0.0)
        assertEquals(2461377.25, Frames.julianDate(Instant.parse("2026-12-02T18:00:00Z")), 0.0)
        // GMST at J2000.0 is the constant term of the IAU-82 expression: 18h 41m 50.54841s
        assertEquals((18.0 + 41.0 / 60.0 + 50.54841 / 3600.0) * 15.0, Frames.gmstRad(Instant.parse("2000-01-01T12:00:00Z")) / deg, 1.0e-10)
        // Vallado, Fundamentals of Astrodynamics and Applications, Example 3-5: 1992 August 20, 12:14 UT1
        // (the book carries the Julian date in one double, good to about 40 microseconds = 2e-7 deg)
        assertEquals(152.578787810, Frames.gmstRad(Instant.parse("1992-08-20T12:14:00Z")) / deg, 2.0e-7)
        assertEquals(152.578787810, Frames.gmstRad(2448855.009722) / deg, 1.0e-4)
        // the Julian-date entry point agrees with the Instant one within its 40-microsecond resolution
        val rnd = Random(7)
        repeat(200) {
            val at = Instant.parse("1990-01-01T00:00:00Z").plusSeconds((rnd.nextDouble() * 50.0 * 365.25 * 86400.0).toLong()).plusNanos(rnd.nextInt(1_000_000_000).toLong())
            val g = Frames.gmstRad(at)
            assertTrue(g >= 0.0 && g < 2.0 * Math.PI)
            val viaJd = Frames.gmstRad(Frames.julianDate(at))
            var d = abs(g - viaJd)
            if (d > Math.PI) d = 2.0 * Math.PI - d
            assertTrue("gmst difference $d rad", d < 5.0e-9)
            // one sidereal day later the Earth points the same way again
            val later = Frames.gmstRad(at.plusNanos(86_164_090_530_833L))
            var d2 = abs(g - later)
            if (d2 > Math.PI) d2 = 2.0 * Math.PI - d2
            assertTrue("sidereal day closure $d2 rad", d2 < 2.0e-9)
        }
    }

    // ---- TEME -> Earth-fixed ----------------------------------------------------------------------

    @Test
    fun earthFixedRotationKeepsLengthAndTheZAxis() {
        val at = Instant.parse("2026-12-02T10:15:42.123456Z")
        val r = Vec3(-4500.0, 3200.0, 4100.0)
        val v = Vec3(-3.1, -6.2, 2.4)
        val (rE, vE) = Frames.temeToEcef(r, v, at)
        assertEquals(r.norm(), rE.norm(), 1.0e-11)
        assertEquals(r.z, rE.z, 0.0)
        assertEquals(v.z, vE.z, 0.0)
        assertEquals(rE, Frames.temeToEcef(r, at))
        // the rotation angle is GMST, eastwards: the TEME x axis (equinox) sits at longitude -GMST
        val g = Frames.gmstRad(at)
        val x = Frames.temeToEcef(Vec3(1.0, 0.0, 0.0), at)
        assertEquals(cos(g), x.x, 1.0e-15)
        assertEquals(-sin(g), x.y, 1.0e-15)
    }

    @Test
    fun aPointFixedToTheEarthHasNoEarthFixedVelocity() {
        val at = Instant.parse("2025-03-18T11:43:21.512832Z")
        val r = Vec3(30000.0, -29000.0, 4000.0)
        val omega = Vec3(0.0, 0.0, Earth.ROTATION_RATE_RAD_S)
        val (_, vE) = Frames.temeToEcef(r, omega cross r, at)
        assertTrue("residual ${vE.norm()} km/s", vE.norm() < 1.0e-12)
        // a body at rest in inertial space moves westwards over the ground at omega * distance from the axis
        val (rE, vRest) = Frames.temeToEcef(r, Vec3.ZERO, at)
        assertEquals(Earth.ROTATION_RATE_RAD_S * sqrt(r.x * r.x + r.y * r.y), vRest.norm(), 1.0e-12)
        assertEquals(0.0, vRest dot rE, 1.0e-9)
        assertTrue("westwards", (rE cross vRest).z < 0.0)
    }

    @Test
    fun earthFixedVelocityIsTheTimeDerivativeOfEarthFixedPosition() {
        // Two separate statements:
        //  (a) the frame conversion is exact: fed with a state whose velocity IS the derivative of its
        //      position (a uniformly rotating vector), the Earth-fixed velocity matches a central difference;
        //  (b) SGP4's own velocity is not exactly the derivative of SGP4's position (the theory's periodic
        //      terms are not differentiated completely); the size of that inherent mismatch is measured.
        val at = Instant.parse("2026-12-02T10:15:42Z")
        // A slow rotation and a 10 s baseline: the IAU-82 sidereal-time polynomial is evaluated in
        // seconds of time near 1e9, so the angle is quantised at about 9e-12 rad (0.06 mm at 6800 km);
        // a short baseline would only measure that quantisation.
        val w = 2.0e-5 // rad/s
        val axis = Vec3(0.3, -0.5, 0.8).unit()
        val r0 = (axis cross Vec3(1.0, 0.0, 0.0)).unit() * 6800.0
        fun inertial(dt: Double): Pair<Vec3, Vec3> {
            // rotation about `axis` by w*dt (r0 is perpendicular to the axis)
            val r = r0 * cos(w * dt) + (axis cross r0) * sin(w * dt)
            return Pair(r, (axis cross r) * w)
        }
        fun fixed(dtMillis: Long): Pair<Vec3, Vec3> {
            val (r, v) = inertial(dtMillis / 1000.0)
            return Frames.temeToEcef(r, v, at.plusMillis(dtMillis))
        }
        val numericExact = (fixed(5000).first - fixed(-5000).first) * (1.0 / 10.0)
        val frameError = (numericExact - fixed(0).second).norm()
        // truncation of the central difference: h^2/6 * (w + omega)^3 * 6800 km = 2e-8 km/s for h = 5 s
        assertTrue("frame conversion velocity error $frameError km/s", frameError < 6.0e-8)

        var worst = 0.0
        var worstName = ""
        for (name in Fixtures.elements.keys) {
            val p = Fixtures.propagator(name)
            for (seconds in longArrayOf(600, 5000, 40000)) {
                val t = p.elements.epoch.plusSeconds(seconds)
                fun ecef(x: Instant): Pair<Vec3, Vec3> {
                    val s = p.propagate(x) as StateResult.Ok
                    return Frames.temeToEcef(s.positionTemeKm, s.velocityTemeKmS, x)
                }
                val numeric = ecef(t.plusMillis(500)).first - ecef(t.minusMillis(500)).first // over 1 s
                val d = (numeric - ecef(t).second).norm()
                if (d > worst) {
                    worst = d
                    worstName = name
                }
            }
        }
        TestSupport.report("geometry", "SGP4 velocity vs central difference of SGP4 position (5 element sets x 3 times): max mismatch = %.2e km/s (%s); frame conversion alone: %.1e km/s".format(worst, worstName, frameError))
        assertTrue("velocity mismatch $worst km/s", worst < 2.0e-3)
    }

    // ---- geodesy ----------------------------------------------------------------------------------

    @Test
    fun geodeticToEarthFixedKnownPoints() {
        fun close(expected: Vec3, actual: Vec3) = assertTrue("$expected vs $actual", (expected - actual).norm() < 1.0e-9)
        close(Vec3(6378.137, 0.0, 0.0), Frames.geodeticToEcef(Geodetic(0.0, 0.0, 0.0)))
        close(Vec3(0.0, 6379.137, 0.0), Frames.geodeticToEcef(Geodetic(0.0, 90.0, 1.0)))
        close(Vec3(-6378.137, 0.0, 0.0), Frames.geodeticToEcef(Geodetic(0.0, 180.0, 0.0)))
        close(Vec3(0.0, 0.0, 6356.752314245), Frames.geodeticToEcef(Geodetic(90.0, 0.0, 0.0)))
        close(Vec3(0.0, 0.0, -6357.752314245), Frames.geodeticToEcef(Geodetic(-90.0, 33.0, 1.0)))
        assertEquals(6356.752314245, Earth.WGS84_B_KM, 1.0e-9)
        assertEquals(0.00669437999014, Earth.WGS84_E2, 1.0e-14)
        // at 45 deg geodetic latitude the geocentric latitude is smaller by 0.1924 deg (11.5 arc minutes)
        val r45 = Frames.geodeticToEcef(Geodetic(45.0, 0.0, 0.0))
        assertEquals(45.0 - 0.19242, atan2(r45.z, r45.x) / deg, 1.0e-4)
        assertEquals(6367.489, r45.norm(), 1.0e-3)
    }

    @Test
    fun geodeticRoundTripEverywhere() {
        var worstLat = 0.0
        var worstLon = 0.0
        var worstH = 0.0
        val lats = doubleArrayOf(-90.0, -89.999999, -89.9, -60.0, -33.8688, -0.001, 0.0, 0.001, 35.0, 45.0, 89.9, 89.99999, 90.0)
        val lons = doubleArrayOf(-180.0, -179.9, -90.0, -3.7038, 0.0, 45.0, 151.2093, 179.9, 180.0)
        val heights = doubleArrayOf(-0.43, 0.0, 0.667, 8.85, 400.0, 2000.0, 20200.0, 35786.0, 384400.0)
        for (lat in lats) for (lon in lons) for (h in heights) {
            val g = Frames.ecefToGeodetic(Frames.geodeticToEcef(Geodetic(lat, lon, h)))
            assertTrue(g.isValid())
            assertTrue("longitude range ${g.longitudeDeg}", g.longitudeDeg > -180.0 && g.longitudeDeg <= 180.0)
            worstLat = maxOf(worstLat, abs(g.latitudeDeg - lat))
            worstLon = maxOf(worstLon, circularDiffDeg(g.longitudeDeg, lon) * cos(lat * deg))
            worstH = maxOf(worstH, abs(g.heightKm - h))
        }
        TestSupport.report("geometry", "geodetic round trip (13 latitudes x 9 longitudes x 9 heights, poles and antimeridian included): max |dlat| = %.2e deg, max |dlon| cos(lat) = %.2e deg, max |dh| = %.2e km".format(worstLat, worstLon, worstH))
        assertTrue("latitude $worstLat", worstLat < 1.0e-10)
        assertTrue("longitude $worstLon", worstLon < 1.0e-10)
        assertTrue("height $worstH", worstH < 1.0e-8)
    }

    @Test
    fun geodeticSpecialPoints() {
        // on the polar axis: latitude +-90, height above the POLAR radius, longitude defined as 0
        val north = Frames.ecefToGeodetic(Vec3(0.0, 0.0, 7000.0))
        assertEquals(90.0, north.latitudeDeg, 1.0e-12)
        assertEquals(7000.0 - Earth.WGS84_B_KM, north.heightKm, 1.0e-9)
        assertEquals(0.0, north.longitudeDeg, 0.0)
        val south = Frames.ecefToGeodetic(Vec3(0.0, 0.0, -6356.752314245))
        assertEquals(-90.0, south.latitudeDeg, 1.0e-12)
        assertEquals(0.0, south.heightKm, 1.0e-9)
        // on the equator: height above the EQUATORIAL radius
        val eq = Frames.ecefToGeodetic(Vec3(0.0, -42164.0, 0.0))
        assertEquals(0.0, eq.latitudeDeg, 1.0e-12)
        assertEquals(-90.0, eq.longitudeDeg, 1.0e-12)
        assertEquals(42164.0 - a, eq.heightKm, 1.0e-9)
        // the antimeridian is reported as +180, never -180
        assertEquals(180.0, Frames.ecefToGeodetic(Vec3(-7000.0, 0.0, 0.0)).longitudeDeg, 0.0)
        assertEquals(180.0, Frames.ecefToGeodetic(Vec3(-7000.0, -0.0, 10.0)).longitudeDeg, 0.0)
        // the centre of the Earth and non-finite input give a defined, finite answer
        assertEquals(Geodetic(0.0, 0.0, -a), Frames.ecefToGeodetic(Vec3.ZERO))
        assertEquals(Geodetic(0.0, 0.0, -a), Frames.ecefToGeodetic(Vec3(Double.NaN, 1.0, 2.0)))
    }

    // ---- local horizon ----------------------------------------------------------------------------

    @Test
    fun azimuthIsMeasuredFromNorthThroughEast() {
        for (o in listOf(Fixtures.observer("MADRID"), Fixtures.observer("SYDNEY"), Fixtures.observer("EQUATOR_QUITO"), Fixtures.observer("DATELINE_WEST"))) {
            val zero = Vec3.ZERO
            fun look(e: Double, n: Double, u: Double) = Topocentric.look(o, targetAt(o, e, n, u), zero)
            val north = look(0.0, 100.0, 10.0)
            assertTrue(circularDiffDeg(north.azimuthDeg, 0.0) < 1.0e-9)
            assertEquals(atan2(10.0, 100.0) / deg, north.elevationDeg, 1.0e-9)
            assertEquals(sqrt(100.0 * 100.0 + 10.0 * 10.0), north.rangeKm, 1.0e-9)
            assertEquals(90.0, look(100.0, 0.0, 10.0).azimuthDeg, 1.0e-9)
            assertEquals(180.0, look(0.0, -100.0, 10.0).azimuthDeg, 1.0e-9)
            assertEquals(270.0, look(-100.0, 0.0, 10.0).azimuthDeg, 1.0e-9)
            assertEquals(45.0, look(70.0, 70.0, 0.0).azimuthDeg, 1.0e-9)
            assertEquals(0.0, look(70.0, 70.0, 0.0).elevationDeg, 1.0e-9)
            assertEquals(-45.0, look(0.0, -50.0, -50.0).elevationDeg, 1.0e-9)
            // and the ENU components themselves
            val enu = Topocentric.enu(o, targetAt(o, 12.0, -34.0, 56.0))
            assertTrue((enu - Vec3(12.0, -34.0, 56.0)).norm() < 1.0e-9)
        }
    }

    @Test
    fun azimuthNeverReaches360OrGoesNegativeAcrossNorth() {
        val o = Fixtures.observer("MADRID")
        var e = 1.0
        while (e > 1.0e-320) {
            for (sign in doubleArrayOf(1.0, -1.0)) {
                val d = Topocentric.direction(Vec3(sign * e, 100.0, 5.0))
                assertTrue("azimuth ${d.azimuthDeg} for east = ${sign * e}", d.azimuthDeg >= 0.0 && d.azimuthDeg < 360.0)
                assertTrue(circularDiffDeg(d.azimuthDeg, 0.0) <= atan2(e, 100.0) / deg + 1.0e-12)
                if (sign < 0.0 && e > 1.0e-10) assertTrue("just west of north is just below 360", d.azimuthDeg > 359.0)
            }
            e /= 7.0
        }
        assertEquals(0.0, Topocentric.direction(Vec3(0.0, 100.0, 5.0)).azimuthDeg, 0.0)
        assertEquals(0.0, Topocentric.direction(Vec3(-0.0, 100.0, 5.0)).azimuthDeg, 0.0)
        assertEquals(180.0, Topocentric.direction(Vec3(0.0, -100.0, 5.0)).azimuthDeg, 0.0)
        assertEquals(180.0, Topocentric.direction(Vec3(-0.0, -100.0, 5.0)).azimuthDeg, 0.0)
        // through a real observer: a target sweeping from west of north to east of north
        var previous = -1.0
        for (i in -50..50) {
            val az = Topocentric.look(o, targetAt(o, i * 0.01, 300.0, 40.0), Vec3.ZERO).azimuthDeg
            assertTrue(az >= 0.0 && az < 360.0)
            if (i < 0) assertTrue(az > 359.9) else if (i > 0) assertTrue(az < 0.1)
            if (i != -50) assertTrue("eastward sweep", circularDiffDeg(az, previous) < 0.01)
            previous = az
        }
    }

    @Test
    fun zenithAndNadir() {
        assertEquals(SkyDirection(0.0, 90.0), Topocentric.direction(Vec3(0.0, 0.0, 1.0)))
        assertEquals(SkyDirection(0.0, -90.0), Topocentric.direction(Vec3(0.0, 0.0, -1.0)))
        // the zero vector has no direction: a defined answer, not NaN
        assertEquals(SkyDirection(0.0, 0.0), Topocentric.direction(Vec3.ZERO))
        for (o in Fixtures.observers.values) {
            val overhead = Topocentric.look(o, targetAt(o, 0.0, 0.0, 408.0), Vec3.ZERO)
            assertEquals(90.0, overhead.elevationDeg, 1.0e-6)
            assertEquals(408.0, overhead.rangeKm, 1.0e-9)
            assertTrue(overhead.azimuthDeg >= 0.0 && overhead.azimuthDeg < 360.0)
            // straight up along the ellipsoid normal means: same latitude and longitude, 408 km higher
            val there = Frames.ecefToGeodetic(targetAt(o, 0.0, 0.0, 408.0))
            assertEquals(o.latitudeDeg, there.latitudeDeg, 1.0e-9)
            assertEquals(o.heightKm + 408.0, there.heightKm, 1.0e-8)
            // the observer's own position: range 0, no NaN
            val self = Topocentric.look(o, Frames.geodeticToEcef(o), Vec3(1.0, 2.0, 3.0))
            assertEquals(LookAngles(0.0, 0.0, 0.0, 0.0), self)
        }
    }

    @Test
    fun rangeIsNeverShorterThanTheHeightDifference() {
        val rnd = Random(99)
        repeat(2000) {
            val o = Geodetic(-90.0 + 180.0 * rnd.nextDouble(), -180.0 + 360.0 * rnd.nextDouble(), 5.0 * rnd.nextDouble())
            val sat = Geodetic(-90.0 + 180.0 * rnd.nextDouble(), -180.0 + 360.0 * rnd.nextDouble(), 200.0 + 40000.0 * rnd.nextDouble())
            val target = Frames.geodeticToEcef(sat)
            val look = Topocentric.look(o, target, Vec3.ZERO)
            assertTrue(look.rangeKm >= sat.heightKm - o.heightKm - 1.0e-9)
            val rObs = Frames.geodeticToEcef(o).norm()
            assertTrue(look.rangeKm >= abs(target.norm() - rObs) - 1.0e-9 && look.rangeKm <= target.norm() + rObs + 1.0e-9)
            // the range from elevation: law of cosines on the triangle centre-observer-target cannot be
            // used on an ellipsoid, but the up component must equal range * sin(elevation)
            val enu = Topocentric.enu(o, target)
            assertEquals(enu.z, look.rangeKm * sin(look.elevationDeg * deg), 1.0e-7)
            assertEquals(look.rangeKm, enu.norm(), 1.0e-8)
        }
    }

    @Test
    fun horizonAndEarthOccultationInTheEquatorialPlane() {
        // The equator of the WGS-84 ellipsoid is a circle of radius a, so for an observer on it and a
        // target in the equatorial plane the geometry is exact plane trigonometry.
        val o = Geodetic(0.0, 0.0, 0.0)
        for (h in doubleArrayOf(400.0, 2000.0, 35786.0)) {
            val r = a + h
            val horizonAngle = acos(a / r) / deg // geocentric angle at which the target sits on the horizon
            for (theta in doubleArrayOf(0.0, 1.0, 10.0, horizonAngle - 0.01, horizonAngle, horizonAngle + 0.01, 90.0, 179.0, 180.0)) {
                val target = Vec3(r * cos(theta * deg), r * sin(theta * deg), 0.0)
                val look = Topocentric.look(o, target, Vec3.ZERO)
                val expectedEl = atan2(r * cos(theta * deg) - a, r * sin(theta * deg)) / deg
                assertEquals("h=$h theta=$theta", expectedEl, look.elevationDeg, 1.0e-9)
                assertEquals(sqrt(r * r + a * a - 2.0 * r * a * cos(theta * deg)), look.rangeKm, 1.0e-7)
                if (theta > 0.0 && theta < 180.0) assertEquals(90.0, look.azimuthDeg, 1.0e-9)
            }
            // on the horizon the range is the tangent length; beyond it the Earth is in the way
            val onHorizon = Topocentric.look(o, Vec3(r * cos(horizonAngle * deg), r * sin(horizonAngle * deg), 0.0), Vec3.ZERO)
            assertEquals(0.0, onHorizon.elevationDeg, 1.0e-9)
            assertEquals(sqrt(r * r - a * a), onHorizon.rangeKm, 1.0e-7)
            val behind = Topocentric.look(o, Vec3(-r, 0.0, 0.0), Vec3.ZERO)
            assertEquals(-90.0, behind.elevationDeg, 1.0e-9)
            assertEquals(r + a, behind.rangeKm, 1.0e-9)
        }
        // westwards the same picture mirrored: azimuth 270
        assertEquals(270.0, Topocentric.look(o, Vec3((a + 400.0) * cos(5.0 * deg), -(a + 400.0) * sin(5.0 * deg), 0.0), Vec3.ZERO).azimuthDeg, 1.0e-9)
    }

    @Test
    fun observersNearAndAtThePoles() {
        val target = Frames.geodeticToEcef(Geodetic(80.0, 30.0, 800.0))
        for (lat in doubleArrayOf(90.0, -90.0)) {
            for (lon in doubleArrayOf(0.0, 45.0, -120.0, 180.0)) {
                val atPole = Topocentric.look(Geodetic(lat, lon, 0.0), target, Vec3.ZERO)
                assertTrue(atPole.azimuthDeg >= 0.0 && atPole.azimuthDeg < 360.0 && atPole.elevationDeg.isFinite())
                // At a pole "north" is not defined by the place; the observer's longitude defines it: the
                // local north axis is the limit of north along that meridian. So the result must be
                // continuous with an observer a metre away from the pole on the same meridian.
                val nearPole = Topocentric.look(Geodetic(lat * (1.0 - 1.0e-7), lon, 0.0), target, Vec3.ZERO)
                assertTrue(circularDiffDeg(atPole.azimuthDeg, nearPole.azimuthDeg) < 1.0e-4)
                assertEquals(nearPole.elevationDeg, atPole.elevationDeg, 1.0e-4)
                assertEquals(nearPole.rangeKm, atPole.rangeKm, 1.0e-2)
            }
        }
        // North Pole, observer longitude L, target over longitude T: azimuth = 180 - (T - L)
        for (l in doubleArrayOf(0.0, 45.0, -120.0)) {
            val look = Topocentric.look(Geodetic(90.0, l, 0.0), target, Vec3.ZERO)
            assertTrue(circularDiffDeg(look.azimuthDeg, 180.0 - (30.0 - l)) < 1.0e-9)
        }
        // a satellite over the 89.9 N fixture observer is seen at the zenith from there
        val o = Fixtures.observer("NORTH_POLE_89_9")
        assertEquals(90.0, Topocentric.look(o, targetAt(o, 0.0, 0.0, 700.0), Vec3.ZERO).elevationDeg, 1.0e-6)
    }

    @Test
    fun observersOnBothSidesOfTheAntimeridian() {
        val target = Frames.geodeticToEcef(Geodetic(10.0, 180.0, 500.0))
        val east = Topocentric.look(Geodetic(10.0, 179.9, 0.0), target, Vec3.ZERO)
        val west = Topocentric.look(Geodetic(10.0, -179.9, 0.0), target, Vec3.ZERO)
        // the same picture from both sides: the target 0.1 deg of longitude away, to the east of one, to the west of the other
        assertEquals(east.elevationDeg, west.elevationDeg, 1.0e-9)
        assertEquals(east.rangeKm, west.rangeKm, 1.0e-9)
        assertEquals(360.0, east.azimuthDeg + west.azimuthDeg, 1.0e-9)
        assertTrue("east of 179.9E: ${east.azimuthDeg}", east.azimuthDeg > 80.0 && east.azimuthDeg < 100.0)
        assertTrue("west of 179.9W: ${west.azimuthDeg}", west.azimuthDeg > 260.0 && west.azimuthDeg < 280.0)
        // longitude is periodic: 180, -180, 540 and -540 are the same observer
        val reference = Topocentric.look(Geodetic(-16.5, 180.0, 0.01), target, Vec3(1.0, -2.0, 0.5))
        for (lon in doubleArrayOf(-180.0, 540.0, -540.0)) {
            val other = Topocentric.look(Geodetic(-16.5, lon, 0.01), target, Vec3(1.0, -2.0, 0.5))
            assertTrue(circularDiffDeg(reference.azimuthDeg, other.azimuthDeg) < 1.0e-9)
            assertEquals(reference.elevationDeg, other.elevationDeg, 1.0e-9)
            assertEquals(reference.rangeKm, other.rangeKm, 1.0e-8)
            assertEquals(reference.rangeRateKmS, other.rangeRateKmS, 1.0e-11)
        }
        // a real track across the antimeridian: the sub-point longitude jumps by 360 deg, nothing else does
        val p = Fixtures.propagator("ISS_LIKE")
        var crossings = 0
        var previous: ObjectState? = null
        for (i in 0..5600) {
            val s = (StateCalculator.compute(p, p.elements.epoch.plusSeconds(i.toLong()), Fixtures.observer("DATELINE_EAST")) as ObjectStateResult.Ok).state
            val before = previous
            if (before != null) {
                if (abs(s.subPoint.longitudeDeg - before.subPoint.longitudeDeg) > 300.0) crossings++
                assertTrue(circularDiffDeg(s.subPoint.longitudeDeg, before.subPoint.longitudeDeg) < 0.2)
                assertTrue((s.positionEcefKm - before.positionEcefKm).norm() < 8.0)
                assertTrue(abs(s.look!!.rangeKm - before.look!!.rangeKm) < 8.0)
            }
            previous = s
        }
        assertEquals("one antimeridian crossing per revolution", 1, crossings)
    }

    @Test
    fun rangeRateIsTheDerivativeOfRange() {
        val o = Fixtures.observer("MADRID")
        // by construction: a target moving straight away, straight towards, and across the line of sight
        val target = targetAt(o, 300.0, 400.0, 500.0)
        val los = (target - Frames.geodeticToEcef(o)).unit()
        assertEquals(7.5, Topocentric.look(o, target, los * 7.5).rangeRateKmS, 1.0e-12)
        assertEquals(-7.5, Topocentric.look(o, target, los * -7.5).rangeRateKmS, 1.0e-12)
        assertEquals(0.0, Topocentric.look(o, target, (los cross Vec3(0.0, 0.0, 1.0)).unit() * 7.5).rangeRateKmS, 1.0e-12)
        // on real orbits: against a central difference of the range
        var worst = 0.0
        for (name in Fixtures.elements.keys) {
            val p = Fixtures.propagator(name)
            for (minutes in longArrayOf(3, 47, 95, 600)) {
                val at = p.elements.epoch.plusSeconds(minutes * 60)
                fun look(t: Instant) = (StateCalculator.compute(p, t, o) as ObjectStateResult.Ok).state.look!!
                val numeric = (look(at.plusMillis(500)).rangeKm - look(at.minusMillis(500)).rangeKm) / 1.0
                worst = maxOf(worst, abs(numeric - look(at).rangeRateKmS))
            }
        }
        // limited by SGP4's velocity not being the exact derivative of its position (see
        // earthFixedVelocityIsTheTimeDerivativeOfEarthFixedPosition), not by this module's geometry
        TestSupport.report("geometry", "range rate vs central difference of range (5 element sets x 4 times, Madrid): max mismatch = %.2e km/s".format(worst))
        assertTrue("range rate mismatch $worst km/s", worst < 2.0e-3)
    }

    @Test
    fun vectorBasics() {
        val x = Vec3(1.0, 2.0, 3.0)
        val y = Vec3(-4.0, 0.5, 2.0)
        assertEquals(Vec3(-3.0, 2.5, 5.0), x + y)
        assertEquals(Vec3(5.0, 1.5, 1.0), x - y)
        assertEquals(Vec3(2.0, 4.0, 6.0), x * 2.0)
        assertEquals(Vec3(-1.0, -2.0, -3.0), -x)
        assertEquals(3.0, x dot y, 0.0)
        assertEquals(Vec3(2.5, -14.0, 8.5), x cross y)
        assertEquals(sqrt(14.0), x.norm(), 1.0e-15)
        assertEquals(1.0, x.unit().norm(), 1.0e-15)
        assertEquals(Vec3.ZERO, Vec3.ZERO.unit())
        assertTrue(x.isFinite())
        assertTrue(!Vec3(Double.NaN, 0.0, 0.0).isFinite() && !Vec3(0.0, Double.POSITIVE_INFINITY, 0.0).isFinite())
    }
}
