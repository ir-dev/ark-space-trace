/*
 * TEST-ONLY port of twoline2rv from the official SGP4 reference code (Vallado, Crawford, Hujsak,
 * Kelso, "Revisiting Spacetrack Report #3", AIAA 2006-6753; SGP4.cpp dated 2021-09-21, CelesTrak).
 *
 * It exists only to drive the official verification file SGP4-VER.TLE. The app never parses TLE
 * text: production code initialises SGP4 from numeric GP/OMM fields (Sgp4Propagator.create).
 *
 * The C++ routine reads the two lines with sscanf after patching some columns. To stay faithful,
 * this port applies the same column patches and then emulates the same sscanf conversions
 * (%Nd, %Ns, %1c, %Nlf with their widths and whitespace rules) instead of slicing fixed columns.
 */
package ark.spacetrace.orbit.sgp4

import kotlin.math.pow

internal class TleCase(
    val satrec: ElsetRec,
    /** satnum exactly as read by "%5s". */
    val satnumText: String,
    val startmfe: Double,
    val stopmfe: Double,
    val deltamin: Double,
    /** sgp4init return code (error of the sgp4(0.0) call at the end of sgp4init). */
    val initError: Int,
    // raw element values in TLE units, before conversion, for building the same set as OMM fields
    val epochyr: Int,
    val epochdays: Double,
    val epochdaysText: String,
    val meanMotionRevPerDay: Double,
    val eccentricity: Double,
    val inclinationDeg: Double,
    val raanDeg: Double,
    val argOfPericenterDeg: Double,
    val meanAnomalyDeg: Double,
    val bstar: Double,
    val ndotRevPerDay2: Double,
    val nddotRevPerDay3: Double,
    /** Epoch argument passed to sgp4init: (jdsatepoch + jdsatepochF) - 2433281.5. */
    val epoch1950: Double,
)

/** Minimal emulation of the sscanf conversions that twoline2rv uses. */
internal class Sscanf(private val s: CharArray) {
    private var pos = 0

    private fun isSpace(c: Char) = c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000B' || c == '\u000C'

    private fun skipWs() {
        while (pos < s.size && isSpace(s[pos])) pos++
    }

    /** "%Nd" / "%Nld": skip whitespace, then an optionally signed decimal integer of at most [width] characters. */
    fun int(width: Int): Long {
        skipWs()
        val start = pos
        val end = minOf(s.size, pos + width)
        if (pos < end && (s[pos] == '+' || s[pos] == '-')) pos++
        while (pos < end && s[pos].isDigit()) pos++
        return String(s, start, pos - start).toLong()
    }

    /** "%Ns": skip whitespace, then at most [width] non-whitespace characters. */
    fun str(width: Int): String {
        skipWs()
        val start = pos
        val end = minOf(s.size, pos + width)
        while (pos < end && !isSpace(s[pos])) pos++
        return String(s, start, pos - start)
    }

    /** " %1c": the blank in the format skips whitespace, then exactly one character is read. */
    fun charAfterBlank(): Char {
        skipWs()
        return s[pos++]
    }

    /** "%Nlf" (or "%lf" with [width] = Int.MAX_VALUE): skip whitespace, then the longest float prefix within the width. */
    fun double(width: Int): Double {
        skipWs()
        val start = pos
        val end = if (width == Int.MAX_VALUE) s.size else minOf(s.size, pos + width)
        if (pos < end && (s[pos] == '+' || s[pos] == '-')) pos++
        while (pos < end && s[pos].isDigit()) pos++
        if (pos < end && s[pos] == '.') {
            pos++
            while (pos < end && s[pos].isDigit()) pos++
        }
        if (pos < end && (s[pos] == 'e' || s[pos] == 'E')) {
            var q = pos + 1
            if (q < end && (s[q] == '+' || s[q] == '-')) q++
            if (q < end && s[q].isDigit()) {
                while (q < end && s[q].isDigit()) q++
                pos = q
            }
        }
        return String(s, start, pos - start).toDouble()
    }
}

internal object Twoline2rv {
    private const val pi = 3.14159265358979323846

    /* -----------------------------------------------------------------------------
    *
    *                           function twoline2rv
    *
    *  this function converts the two line element set character string data to
    *    variables and initializes the sgp4 variables. several intermediate varaibles
    *    and quantities are determined. note that the result is a structure so multiple
    *    satellites can be processed simaltaneously without having to reinitialize. the
    *    verification mode is an important option that permits quick checks of any
    *    changes to the underlying technical theory. this option works using a
    *    modified tle file in which the start, stop, and delta time values are
    *    included at the end of the second line of data. this only works with the
    *    verification mode. the catalog mode simply propagates from -1440 to 1440 min
    *    from epoch and is useful when performing entire catalog runs.
    *    update for alpha 5 numbering system. 4 mar 2021.
    *
    *  author        : david vallado                  719-573-2600    1 mar 2001
    *
    *  inputs        :
    *    longstr1    - first line of the tle
    *    longstr2    - second line of the tle
    *    typerun     - type of run                    verification 'v', catalog 'c',
    *                                                 manual 'm'
    *    typeinput   - type of manual input           mfe 'm', epoch 'e', dayofyr 'd'
    *    opsmode     - mode of operation afspc or improved 'a', 'i'
    *    whichconst  - which set of constants to use  72, 84
    *
    *  outputs       :
    *    satrec      - structure containing all the sgp4 satellite information
    *
    *  coupling      :
    *    getgravconst-
    *    days2mdhms  - conversion of days to month, day, hour, minute, second
    *    jday        - convert day month year hour minute second into julian date
    *    sgp4init    - initialize the sgp4 variables
    *
    *  references    :
    *    norad spacetrack report #3
    *    vallado, crawford, hujsak, kelso  2006
    *
    *  port note: only typerun 'v' (verification) and 'c' (catalog) are ported; the
    *    interactive manual modes are not.
    --------------------------------------------------------------------------- */
    fun twoline2rv(
        line1: String, line2: String,
        typerun: Char, opsmode: Char,
        whichconst: GravConstType,
    ): TleCase {
        val deg2rad = pi / 180.0         //   0.0174532925199433
        val xpdotp = 1440.0 / (2.0 * pi)  // 229.1831180523293

        // char longstr1[130], longstr2[130]: the lines as fgets returned them (with line ending)
        val longstr1 = line1.toCharArray()
        val longstr2 = line2.toCharArray()
        val satrec = ElsetRec()
        var startmfe = 0.0
        var stopmfe = 0.0
        var deltamin = 0.0

        satrec.error = 0

        // set the implied decimal points since doing a formated read
        // fixes for bad input data values (missing, ...)
        for (j in 10..15)
            if (longstr1[j] == ' ')
                longstr1[j] = '_'

        if (longstr1[44] != ' ')
            longstr1[43] = longstr1[44]
        longstr1[44] = '.'
        if (longstr1[7] == ' ')
            longstr1[7] = 'U'
        if (longstr1[9] == ' ')
            longstr1[9] = '.'
        for (j in 45..49)
            if (longstr1[j] == ' ')
                longstr1[j] = '0'
        if (longstr1[51] == ' ')
            longstr1[51] = '0'
        if (longstr1[53] != ' ')
            longstr1[52] = longstr1[53]
        longstr1[53] = '.'
        longstr2[25] = '.'
        for (j in 26..32)
            if (longstr2[j] == ' ')
                longstr2[j] = '0'
        if (longstr1[62] == ' ')
            longstr1[62] = '0'
        if (longstr1[68] == ' ')
            longstr1[68] = '0'

        // sscanf(longstr1, "%2d %5s %1c %10s %2d %12lf %11lf %7lf %2d %7lf %2d %2d %6ld ", ...)
        val s1 = Sscanf(longstr1)
        s1.int(2)                           // cardnumb
        val satnumText = s1.str(5)          // satrec.satnum
        s1.charAfterBlank()                 // satrec.classification
        s1.str(10)                          // satrec.intldesg
        val epochyr = s1.int(2).toInt()     // satrec.epochyr
        val epochdaysText = String(longstr1, 20, 12)
        val epochdays = s1.double(12)       // satrec.epochdays
        var ndot = s1.double(11)            // satrec.ndot
        var nddot = s1.double(7)            // satrec.nddot
        val nexp = s1.int(2).toInt()
        var bstar = s1.double(7)            // satrec.bstar
        val ibexp = s1.int(2).toInt()
        s1.int(2)                           // satrec.ephtype
        s1.int(6)                           // satrec.elnum

        val s2 = Sscanf(longstr2)
        var inclo: Double
        var nodeo: Double
        val ecco: Double
        var argpo: Double
        var mo: Double
        var no_kozai: Double
        if (typerun == 'v') {  // run for specified times from the file
            // "%2d %5s %9lf %9lf %8lf %9lf %9lf %10lf %6ld %lf %lf %lf \n"   (or %11lf)
            s2.int(2)
            s2.str(5)
            inclo = s2.double(9)
            nodeo = s2.double(9)
            ecco = s2.double(8)
            argpo = s2.double(9)
            mo = s2.double(9)
            no_kozai = if (longstr2[52] == ' ') s2.double(10) else s2.double(11)
            s2.int(6)                       // satrec.revnum
            startmfe = s2.double(Int.MAX_VALUE)
            stopmfe = s2.double(Int.MAX_VALUE)
            deltamin = s2.double(Int.MAX_VALUE)
        } else {  // simply run -1 day to +1 day or user input times
            s2.int(2)
            s2.str(5)
            inclo = s2.double(9)
            nodeo = s2.double(9)
            ecco = s2.double(8)
            argpo = s2.double(9)
            mo = s2.double(9)
            no_kozai = if (longstr2[52] == ' ') s2.double(10) else s2.double(11)
            s2.int(6)                       // satrec.revnum
        }
        // raw values, for the OMM-route comparison tests
        val rawMeanMotion = no_kozai
        val rawIncl = inclo
        val rawNode = nodeo
        val rawArgp = argpo
        val rawMo = mo
        val rawNdot = ndot

        // ---- find no, ndot, nddot ----
        no_kozai = no_kozai / xpdotp //* rad/min
        nddot = nddot * 10.0.pow(nexp)
        // could multiply by 0.00001, but implied decimal is set in the longstr1 above
        bstar = bstar * 10.0.pow(ibexp)
        val rawNddot = nddot

        // ---- convert to sgp4 units ----
        // satrec.a    = pow( satrec.no_kozai*tumin , (-2.0/3.0) );
        ndot = ndot / (xpdotp * 1440.0)  //* ? * minperday
        nddot = nddot / (xpdotp * 1440.0 * 1440)

        // ---- find standard orbital elements ----
        inclo = inclo * deg2rad
        nodeo = nodeo * deg2rad
        argpo = argpo * deg2rad
        mo = mo * deg2rad

        // ----------------------------------------------------------------
        // find sgp4epoch time of element set
        // remember that sgp4 uses units of days from 0 jan 1950 (sgp4epoch)
        // and minutes from the epoch (time)
        // ----------------------------------------------------------------

        // ---------------- temp fix for years from 1957-2056 -------------------
        // --------- correct fix will occur when year is 4-digit in tle ---------
        val year: Int
        if (epochyr < 57)
            year = epochyr + 2000
        else
            year = epochyr + 1900

        val mdhms = Sgp4Funcs.Mdhms()
        Sgp4Funcs.days2mdhms_SGP4(year, epochdays, mdhms)
        val jd = DoubleArray(2)
        Sgp4Funcs.jday_SGP4(year, mdhms.mon, mdhms.day, mdhms.hr, mdhms.minute, mdhms.sec, jd)
        satrec.jdsatepoch = jd[0]
        satrec.jdsatepochF = jd[1]
        satrec.epochdays = epochdays

        // ------------ perform complete catalog evaluation, -+ 1 day -----------
        if (typerun == 'c') {
            startmfe = -1440.0
            stopmfe = 1440.0
            deltamin = 10.0
        }

        // ---------------- initialize the orbit at sgp4epoch -------------------
        val epoch1950 = (satrec.jdsatepoch + satrec.jdsatepochF) - 2433281.5
        val initError = Sgp4Funcs.sgp4init(
            whichconst, opsmode, satnumText.toLong(), epoch1950, bstar,
            ndot, nddot, ecco, argpo, inclo, mo, no_kozai,
            nodeo, satrec,
        )
        return TleCase(
            satrec, satnumText, startmfe, stopmfe, deltamin, initError,
            epochyr, epochdays, epochdaysText, rawMeanMotion, ecco, rawIncl, rawNode, rawArgp, rawMo,
            bstar, rawNdot, rawNddot, epoch1950,
        )
    }

    /** The cases of SGP4-VER.TLE in file order, read the way TestSGP4.cpp reads them ('#' lines skipped). */
    fun readVerificationFile(text: String, opsmode: Char, whichconst: GravConstType = GravConstType.WGS72): List<TleCase> {
        val lines = text.split('\n').filter { it.isNotEmpty() }
        val cases = ArrayList<TleCase>()
        var i = 0
        while (i < lines.size) {
            if (lines[i].startsWith("#")) {
                i++
                continue
            }
            if (i + 1 >= lines.size) break
            cases.add(twoline2rv(lines[i] + "\n", lines[i + 1] + "\n", 'v', opsmode, whichconst))
            i += 2
        }
        return cases
    }
}
