package ark.spacetrace.orbit.sgp4

import ark.spacetrace.orbit.GpElements
import ark.spacetrace.orbit.OmmTime
import ark.spacetrace.orbit.TestSupport
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * The official verification cases, also re-expressed as OMM fields: the numbers a GP/OMM message
 * carries for the same element set (TEST-ONLY bridge from TLE text to [GpElements]).
 */
internal object VerificationCases {
    /** SGP4-VER.TLE in file order, read by the test-only twoline2rv port, opsmode 'a'. */
    val afspc: List<TleCase> by lazy {
        Twoline2rv.readVerificationFile(TestSupport.resourceText("sgp4-ver/SGP4-VER.TLE"), 'a')
    }

    /** First case with this catalogue number ([occurrence] 1 = the second one, for 20413). */
    fun bySatnum(satnum: Int, occurrence: Int = 0): TleCase =
        afspc.filter { it.satnumText.trim().toInt() == satnum }[occurrence]

    /**
     * The TLE epoch as an exact UTC instant. A TLE gives the day of year with 8 decimals, i.e. in
     * steps of 864 microseconds, so the instant is a whole number of microseconds: exactly what an
     * OMM EPOCH field (6 decimals of a second) can carry.
     */
    fun epochInstant(c: TleCase): Instant {
        val year = if (c.epochyr < 57) c.epochyr + 2000 else c.epochyr + 1900
        val days = BigDecimal(c.epochdaysText.trim())
        val dayOfYear = days.toBigInteger().toInt()
        val nanos = days.subtract(BigDecimal(dayOfYear)).multiply(BigDecimal(86_400_000_000_000L)).toBigIntegerExact().toLong()
        check(nanos % 1000L == 0L) { "TLE epoch is not a whole number of microseconds: ${c.epochdaysText}" }
        return LocalDate.ofYearDay(year, dayOfYear).atStartOfDay().toInstant(ZoneOffset.UTC).plusNanos(nanos)
    }

    /** The EPOCH text an OMM message would carry: ISO-8601 with 6 decimals, no zone. */
    fun ommEpochText(c: TleCase): String =
        LocalDateTime.ofInstant(epochInstant(c), ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS"))

    /** The case as OMM fields; the epoch goes through the OMM text form and [OmmTime.parseEpoch]. */
    fun toOmm(c: TleCase, catalogId: Long = c.satnumText.trim().toLong()): GpElements = GpElements(
        catalogId = catalogId,
        epoch = OmmTime.parseEpoch(ommEpochText(c)),
        meanMotionRevPerDay = c.meanMotionRevPerDay,
        eccentricity = c.eccentricity,
        inclinationDeg = c.inclinationDeg,
        raanDeg = c.raanDeg,
        argOfPericenterDeg = c.argOfPericenterDeg,
        meanAnomalyDeg = c.meanAnomalyDeg,
        bstar = c.bstar,
        meanMotionDot = c.ndotRevPerDay2,
        meanMotionDdot = c.nddotRevPerDay3,
    )

    /** The times [min] at which TestSGP4.cpp evaluates a case after the epoch call. */
    fun driverTimes(c: TleCase): List<Double> {
        val times = ArrayList<Double>()
        var tsince = c.startmfe
        // check so the first value isn't written twice
        if (Math.abs(tsince) > 1.0e-8) tsince -= c.deltamin
        while (tsince < c.stopmfe) {
            tsince += c.deltamin
            if (tsince > c.stopmfe) tsince = c.stopmfe
            times.add(tsince)
        }
        return times
    }
}
