package ark.spacetrace.orbit

import java.time.Instant
import kotlin.math.cos
import kotlin.math.sin

/** Element sets and observers shared by the Kotlin tests and by orbit-core/tools/reference/make_reference.py. */
internal object Fixtures {
    private const val DEG = Math.PI / 180.0

    /** elements.csv as OMM-style [GpElements], by OBJECT_NAME. */
    val elements: Map<String, GpElements> = TestSupport.csv("reference/elements.csv").associate { row ->
        row.getValue("OBJECT_NAME") to GpElements(
            catalogId = row.getValue("NORAD_CAT_ID").toLong(),
            epoch = OmmTime.parseEpoch(row.getValue("EPOCH")),
            meanMotionRevPerDay = row.getValue("MEAN_MOTION").toDouble(),
            eccentricity = row.getValue("ECCENTRICITY").toDouble(),
            inclinationDeg = row.getValue("INCLINATION").toDouble(),
            raanDeg = row.getValue("RA_OF_ASC_NODE").toDouble(),
            argOfPericenterDeg = row.getValue("ARG_OF_PERICENTER").toDouble(),
            meanAnomalyDeg = row.getValue("MEAN_ANOMALY").toDouble(),
            bstar = row.getValue("BSTAR").toDouble(),
            meanMotionDot = row.getValue("MEAN_MOTION_DOT").toDouble(),
            meanMotionDdot = row.getValue("MEAN_MOTION_DDOT").toDouble(),
        )
    }

    /** observers.csv, by name. Heights are metres in the file, km in [Geodetic]. */
    val observers: Map<String, Geodetic> = TestSupport.csv("reference/observers.csv").associate { row ->
        row.getValue("name") to Geodetic(
            row.getValue("lat_deg").toDouble(), row.getValue("lon_deg").toDouble(), row.getValue("height_m").toDouble() / 1000.0,
        )
    }

    fun elements(name: String): GpElements = elements.getValue(name)

    fun observer(name: String): Geodetic = observers.getValue(name)

    fun propagator(e: GpElements, opsMode: Char = 'a'): Sgp4Propagator = when (val init = Sgp4Propagator.create(e, opsMode)) {
        is Sgp4Init.Ok -> init.propagator
        is Sgp4Init.Rejected -> throw AssertionError("element set rejected: ${init.reason} ${init.detail}")
    }

    fun propagator(name: String): Sgp4Propagator = propagator(elements(name))

    fun instant(text: String): Instant = OmmTime.parseEpoch(text)

    /** Angle [deg] between two sky directions given as azimuth/elevation [deg]. Well defined at the zenith. */
    fun separationDeg(az1: Double, el1: Double, az2: Double, el2: Double): Double {
        val a = unit(az1, el1)
        val b = unit(az2, el2)
        val cr = (a cross b).norm()
        val d = a dot b
        return Math.atan2(cr, d) / DEG
    }

    /** Angle [deg] between two vectors. */
    fun angleDeg(a: Vec3, b: Vec3): Double = Math.atan2((a cross b).norm(), a dot b) / DEG

    private fun unit(azDeg: Double, elDeg: Double): Vec3 {
        val az = azDeg * DEG
        val el = elDeg * DEG
        return Vec3(cos(el) * sin(az), cos(el) * cos(az), sin(el))
    }

    /** A plausible near-circular LEO element set for unit tests (synthetic). */
    fun syntheticLeo(
        epoch: Instant = Instant.parse("2026-06-01T00:00:00Z"),
        inclinationDeg: Double = 51.6,
        meanMotionRevPerDay: Double = 15.5,
        catalogId: Long = 90001L,
    ): GpElements = GpElements(
        catalogId = catalogId, epoch = epoch, meanMotionRevPerDay = meanMotionRevPerDay, eccentricity = 0.0005,
        inclinationDeg = inclinationDeg, raanDeg = 120.0, argOfPericenterDeg = 80.0, meanAnomalyDeg = 10.0,
        bstar = 1.0e-4, meanMotionDot = 1.0e-5, meanMotionDdot = 0.0,
    )
}
