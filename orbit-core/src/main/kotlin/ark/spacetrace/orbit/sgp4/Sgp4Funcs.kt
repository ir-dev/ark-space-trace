/*     ----------------------------------------------------------------
 *
 *                               Sgp4Funcs.kt
 *
 *    Kotlin port of sgp4unit.cpp / SGP4.cpp, the sgp4 procedures for analytical
 *    propagation of a satellite. The code was originally released in the 1980 and
 *    1986 spacetrack papers. A detailed discussion of the theory and history may be
 *    found in the 2006 AIAA paper by Vallado, Crawford, Hujsak, and Kelso:
 *
 *      Vallado, David A., Paul Crawford, Richard Hujsak, and T. S. Kelso,
 *      "Revisiting Spacetrack Report #3", AIAA 2006-6753, presented at the AIAA/AAS
 *      Astrodynamics Specialist Conference, Keystone, CO, 2006 August 21-24.
 *
 *    Ported from: SGP4.cpp, "SGP4 Version 2020-07-13", file dated 2021-09-21,
 *    companion code for "Fundamentals of Astrodynamics and Applications" (2013) by
 *    David Vallado, as distributed by CelesTrak with the paper:
 *      https://celestrak.org/publications/AIAA/2006-6753/
 *    The distribution states that there is no licence associated with the code and
 *    that it may be used for any purpose, and asks for the citation above.
 *
 *    The port is function by function (dpper, dscom, dsinit, dspace, initl, sgp4init,
 *    sgp4, getgravconst, gstime, jday, days2mdhms, invjday) and keeps Vallado's
 *    variable names, statement order and "sgp4fix" comments. Every floating point
 *    statement is the same expression as in the C++ source, in double precision.
 *
 *    Deliberate differences from the C++ source (none changes a computed number):
 *      * C++ reference parameters do not exist in Kotlin. Init-time outputs live in a
 *        private [InitWork] object; run-time outputs of dspace/dpper live in an
 *        [Sgp4Scratch]. dscom/dsinit/dspace/dpper read their many scalar inputs
 *        straight from the record instead of taking them as 30 to 80 parameters.
 *      * sgp4() does not write to the satellite record, so a record can be shared by
 *        threads. The values the C++ code writes back on each call are either
 *        outputs nobody reads (t, error, am, em, im, Om, om, mm, nm), or are
 *        recomputed before every use on the deep-space path (aycof, xlcof, con41,
 *        x1mth2, x7thm1), or are the resonance integrator state (atime, xli, xni),
 *        which moves to the scratch.
 *      * sgp4() returns the error code (0 = none) instead of bool + satrec.error, and
 *        writes r/v only when the code is 0 (the C++ code also assigns them on code 6).
 *      * satnum is a Long, not char[6]: OMM catalogue numbers have up to 9 digits.
 *      * twoline2rv is NOT part of the app. A port lives in the test sources only, to
 *        drive the official verification vectors. Production initialises from numeric
 *        GP/OMM fields through [sgp4init].
 *
 *    current :
 *              12 mar 20  david vallado
 *                           chg satnum to string for alpha 5 or 9-digit
 *    changes :
 *               7 dec 15  david vallado
 *                           fix jd, jdfrac
 *               3 nov 14  david vallado
 *                           update to msvs2013 c++
 *              30 aug 10  david vallado
 *                           delete unused variables in initl
 *                           replace pow integer 2, 3 with multiplies for speed
 *               3 nov 08  david vallado
 *                           put returns in for error codes
 *              29 sep 08  david vallado
 *                           fix atime for faster operation in dspace
 *                           add operationmode for afspc (a) or improved (i)
 *                           performance mode
 *              16 jun 08  david vallado
 *                           update small eccentricity check
 *              16 nov 07  david vallado
 *                           misc fixes for better compliance
 *              20 apr 07  david vallado
 *                           misc fixes for constants
 *              11 aug 06  david vallado
 *                           chg lyddane choice back to strn3, constants, misc doc
 *              15 dec 05  david vallado
 *                           misc fixes
 *              26 jul 05  david vallado
 *                           fixes for paper
 *                           note that each fix is preceded by a
 *                           comment with "sgp4fix" and an explanation of
 *                           what was changed
 *              10 aug 04  david vallado
 *                           2nd printing baseline working
 *              14 may 01  david vallado
 *                           2nd edition baseline
 *                     80  norad
 *                           original baseline
 *       ----------------------------------------------------------------      */
@file:Suppress("LocalVariableName", "PropertyName", "FunctionName", "VARIABLE_WITH_REDUNDANT_INITIALIZER", "UNUSED_VALUE", "UNUSED_VARIABLE", "ASSIGNED_BUT_NEVER_ACCESSED_VARIABLE", "KotlinConstantConditions")

package ark.spacetrace.orbit.sgp4

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Init-time working values: the locals of the C++ `sgp4init` that `initl`, `dscom` and `dsinit`
 * fill in through reference parameters.
 */
private class InitWork {
    // initl outputs
    @JvmField var ainv = 0.0
    @JvmField var ao = 0.0
    @JvmField var con42 = 0.0
    @JvmField var cosio = 0.0
    @JvmField var cosio2 = 0.0
    @JvmField var eccsq = 0.0
    @JvmField var omeosq = 0.0
    @JvmField var posq = 0.0
    @JvmField var rp = 0.0
    @JvmField var rteosq = 0.0
    @JvmField var sinio = 0.0

    // dscom outputs
    @JvmField var snodm = 0.0
    @JvmField var cnodm = 0.0
    @JvmField var sinim = 0.0
    @JvmField var cosim = 0.0
    @JvmField var sinomm = 0.0
    @JvmField var cosomm = 0.0
    @JvmField var day = 0.0
    @JvmField var em = 0.0
    @JvmField var emsq = 0.0
    @JvmField var gam = 0.0
    @JvmField var rtemsq = 0.0
    @JvmField var s1 = 0.0
    @JvmField var s2 = 0.0
    @JvmField var s3 = 0.0
    @JvmField var s4 = 0.0
    @JvmField var s5 = 0.0
    @JvmField var s6 = 0.0
    @JvmField var s7 = 0.0
    @JvmField var ss1 = 0.0
    @JvmField var ss2 = 0.0
    @JvmField var ss3 = 0.0
    @JvmField var ss4 = 0.0
    @JvmField var ss5 = 0.0
    @JvmField var ss6 = 0.0
    @JvmField var ss7 = 0.0
    @JvmField var sz1 = 0.0
    @JvmField var sz2 = 0.0
    @JvmField var sz3 = 0.0
    @JvmField var sz11 = 0.0
    @JvmField var sz12 = 0.0
    @JvmField var sz13 = 0.0
    @JvmField var sz21 = 0.0
    @JvmField var sz22 = 0.0
    @JvmField var sz23 = 0.0
    @JvmField var sz31 = 0.0
    @JvmField var sz32 = 0.0
    @JvmField var sz33 = 0.0
    @JvmField var nm = 0.0
    @JvmField var z1 = 0.0
    @JvmField var z2 = 0.0
    @JvmField var z3 = 0.0
    @JvmField var z11 = 0.0
    @JvmField var z12 = 0.0
    @JvmField var z13 = 0.0
    @JvmField var z21 = 0.0
    @JvmField var z22 = 0.0
    @JvmField var z23 = 0.0
    @JvmField var z31 = 0.0
    @JvmField var z32 = 0.0
    @JvmField var z33 = 0.0

    // dsinit in/out
    @JvmField var argpm = 0.0
    @JvmField var inclm = 0.0
    @JvmField var mm = 0.0
    @JvmField var nodem = 0.0
    @JvmField var dndt = 0.0
}

internal object Sgp4Funcs {

    const val SGP4Version = "SGP4 Version 2020-07-13"

    // #define pi 3.14159265358979323846
    private const val pi = 3.14159265358979323846

    /* -----------------------------------------------------------------------------
    *
    *                           procedure dpper
    *
    *  this procedure provides deep space long period periodic contributions
    *    to the mean elements.  by design, these periodics are zero at epoch.
    *    this used to be dscom which included initialization, but it's really a
    *    recurring function.
    *
    *  author        : david vallado                  719-573-2600   28 jun 2005
    *
    *  inputs        :
    *    e3          -
    *    ee2         -
    *    peo         -
    *    pgho        -
    *    pho         -
    *    pinco       -
    *    plo         -
    *    se2 , se3 , sgh2, sgh3, sgh4, sh2, sh3, si2, si3, sl2, sl3, sl4 -
    *    t           -
    *    xh2, xh3, xi2, xi3, xl2, xl3, xl4 -
    *    zmol        -
    *    zmos        -
    *    ep          - eccentricity                           0.0 - 1.0
    *    inclo       - inclination - needed for lyddane modification
    *    nodep       - right ascension of ascending node
    *    argpp       - argument of perigee
    *    mp          - mean anomaly
    *
    *  outputs       :
    *    ep          - eccentricity                           0.0 - 1.0
    *    inclp       - inclination
    *    nodep        - right ascension of ascending node
    *    argpp       - argument of perigee
    *    mp          - mean anomaly
    *
    *  references    :
    *    hoots, roehrich, norad spacetrack report #3 1980
    *    hoots, norad spacetrack report #6 1986
    *    hoots, schumacher and glover 2004
    *    vallado, crawford, hujsak, kelso  2006
    *
    *  port note: e3 ... zmos are read from [satrec]; the in/out values ep, inclp
    *    (w.xincp), nodep, argpp and mp are the fields of [w]. With init == 'y' the
    *    C++ routine changes none of its outputs, and neither does this one.
    ----------------------------------------------------------------------------*/
    private fun dpper(satrec: ElsetRec, t: Double, init: Char, w: Sgp4Scratch, opsmode: Char) {
        val e3 = satrec.e3
        val ee2 = satrec.ee2
        val peo = satrec.peo
        val pgho = satrec.pgho
        val pho = satrec.pho
        val pinco = satrec.pinco
        val plo = satrec.plo
        val se2 = satrec.se2
        val se3 = satrec.se3
        val sgh2 = satrec.sgh2
        val sgh3 = satrec.sgh3
        val sgh4 = satrec.sgh4
        val sh2 = satrec.sh2
        val sh3 = satrec.sh3
        val si2 = satrec.si2
        val si3 = satrec.si3
        val sl2 = satrec.sl2
        val sl3 = satrec.sl3
        val sl4 = satrec.sl4
        val xgh2 = satrec.xgh2
        val xgh3 = satrec.xgh3
        val xgh4 = satrec.xgh4
        val xh2 = satrec.xh2
        val xh3 = satrec.xh3
        val xi2 = satrec.xi2
        val xi3 = satrec.xi3
        val xl2 = satrec.xl2
        val xl3 = satrec.xl3
        val xl4 = satrec.xl4
        val zmol = satrec.zmol
        val zmos = satrec.zmos

        /* --------------------- local variables ------------------------ */
        val twopi = 2.0 * pi
        var alfdp: Double
        var betdp: Double
        val cosip: Double
        val cosop: Double
        val dalf: Double
        val dbet: Double
        val dls: Double
        var f2: Double
        var f3: Double
        var pe: Double
        var pgh: Double
        var ph: Double
        var pinc: Double
        var pl: Double
        val sel: Double
        val ses: Double
        val sghl: Double
        val sghs: Double
        val shll: Double
        val shs: Double
        val sil: Double
        val sinip: Double
        val sinop: Double
        var sinzf: Double
        val sis: Double
        val sll: Double
        val sls: Double
        var xls: Double
        val xnoh: Double
        var zf: Double
        var zm: Double
        val zel: Double
        val zes: Double
        val znl: Double
        val zns: Double

        /* ---------------------- constants ----------------------------- */
        zns = 1.19459e-5
        zes = 0.01675
        znl = 1.5835218e-4
        zel = 0.05490

        /* --------------- calculate time varying periodics ----------- */
        zm = zmos + zns * t
        // be sure that the initial call has time set to zero
        if (init == 'y')
            zm = zmos
        zf = zm + 2.0 * zes * sin(zm)
        sinzf = sin(zf)
        f2 = 0.5 * sinzf * sinzf - 0.25
        f3 = -0.5 * sinzf * cos(zf)
        ses = se2 * f2 + se3 * f3
        sis = si2 * f2 + si3 * f3
        sls = sl2 * f2 + sl3 * f3 + sl4 * sinzf
        sghs = sgh2 * f2 + sgh3 * f3 + sgh4 * sinzf
        shs = sh2 * f2 + sh3 * f3
        zm = zmol + znl * t
        if (init == 'y')
            zm = zmol
        zf = zm + 2.0 * zel * sin(zm)
        sinzf = sin(zf)
        f2 = 0.5 * sinzf * sinzf - 0.25
        f3 = -0.5 * sinzf * cos(zf)
        sel = ee2 * f2 + e3 * f3
        sil = xi2 * f2 + xi3 * f3
        sll = xl2 * f2 + xl3 * f3 + xl4 * sinzf
        sghl = xgh2 * f2 + xgh3 * f3 + xgh4 * sinzf
        shll = xh2 * f2 + xh3 * f3
        pe = ses + sel
        pinc = sis + sil
        pl = sls + sll
        pgh = sghs + sghl
        ph = shs + shll

        if (init == 'n') {
            pe = pe - peo
            pinc = pinc - pinco
            pl = pl - plo
            pgh = pgh - pgho
            ph = ph - pho
            w.xincp = w.xincp + pinc
            w.ep = w.ep + pe
            sinip = sin(w.xincp)
            cosip = cos(w.xincp)

            /* ----------------- apply periodics directly ------------ */
            //  sgp4fix for lyddane choice
            //  strn3 used original inclination - this is technically feasible
            //  gsfc used perturbed inclination - also technically feasible
            //  probably best to readjust the 0.2 limit value and limit discontinuity
            //  0.2 rad = 11.45916 deg
            //  use next line for original strn3 approach and original inclination
            //  if (inclo >= 0.2)
            //  use next line for gsfc version and perturbed inclination
            if (w.xincp >= 0.2) {
                ph = ph / sinip
                pgh = pgh - cosip * ph
                w.argpp = w.argpp + pgh
                w.nodep = w.nodep + ph
                w.mp = w.mp + pl
            } else {
                /* ---- apply periodics with lyddane modification ---- */
                sinop = sin(w.nodep)
                cosop = cos(w.nodep)
                alfdp = sinip * sinop
                betdp = sinip * cosop
                dalf = ph * cosop + pinc * cosip * sinop
                dbet = -ph * sinop + pinc * cosip * cosop
                alfdp = alfdp + dalf
                betdp = betdp + dbet
                w.nodep = w.nodep % twopi
                //  sgp4fix for afspc written intrinsic functions
                // nodep used without a trigonometric function ahead
                if ((w.nodep < 0.0) && (opsmode == 'a'))
                    w.nodep = w.nodep + twopi
                xls = w.mp + w.argpp + cosip * w.nodep
                dls = pl + pgh - pinc * w.nodep * sinip
                xls = xls + dls
                xnoh = w.nodep
                w.nodep = atan2(alfdp, betdp)
                //  sgp4fix for afspc written intrinsic functions
                // nodep used without a trigonometric function ahead
                if ((w.nodep < 0.0) && (opsmode == 'a'))
                    w.nodep = w.nodep + twopi
                if (abs(xnoh - w.nodep) > pi) {
                    if (w.nodep < xnoh)
                        w.nodep = w.nodep + twopi
                    else
                        w.nodep = w.nodep - twopi
                }
                w.mp = w.mp + pl
                w.argpp = xls - w.mp - cosip * w.nodep
            }
        }   // if init == 'n'

        //#include "debug1.cpp"
    }  // dpper

    /*-----------------------------------------------------------------------------
    *
    *                           procedure dscom
    *
    *  this procedure provides deep space common items used by both the secular
    *    and periodics subroutines.  input is provided as shown. this routine
    *    used to be called dpper, but the functions inside weren't well organized.
    *
    *  author        : david vallado                  719-573-2600   28 jun 2005
    *
    *  inputs        :
    *    epoch       -
    *    ep          - eccentricity
    *    argpp       - argument of perigee
    *    tc          -
    *    inclp       - inclination
    *    nodep       - right ascension of ascending node
    *    np          - mean motion
    *
    *  outputs       :
    *    sinim  , cosim  , sinomm , cosomm , snodm  , cnodm
    *    day         -
    *    e3          -
    *    ee2         -
    *    em          - eccentricity
    *    emsq        - eccentricity squared
    *    gam         -
    *    peo         -
    *    pgho        -
    *    pho         -
    *    pinco       -
    *    plo         -
    *    rtemsq      -
    *    se2, se3         -
    *    sgh2, sgh3, sgh4        -
    *    sh2, sh3, si2, si3, sl2, sl3, sl4         -
    *    s1, s2, s3, s4, s5, s6, s7          -
    *    ss1, ss2, ss3, ss4, ss5, ss6, ss7, sz1, sz2, sz3         -
    *    sz11, sz12, sz13, sz21, sz22, sz23, sz31, sz32, sz33        -
    *    xgh2, xgh3, xgh4, xh2, xh3, xi2, xi3, xl2, xl3, xl4         -
    *    nm          - mean motion
    *    z1, z2, z3, z11, z12, z13, z21, z22, z23, z31, z32, z33         -
    *    zmol        -
    *    zmos        -
    *
    *  references    :
    *    hoots, roehrich, norad spacetrack report #3 1980
    *    hoots, norad spacetrack report #6 1986
    *    hoots, schumacher and glover 2004
    *    vallado, crawford, hujsak, kelso  2006
    *
    *  port note: the outputs that sgp4init stores in the record (e3, ee2, peo, pgho,
    *    pho, pinco, plo, se2 ... sl4, xgh2 ... xl4, zmol, zmos) are written to
    *    [satrec]; all other outputs are fields of [w], as in the C++ call.
    ----------------------------------------------------------------------------*/
    private fun dscom(
        epoch: Double, ep: Double, argpp: Double, tc: Double, inclp: Double,
        nodep: Double, np: Double,
        satrec: ElsetRec, w: InitWork,
    ) {
        /* -------------------------- constants ------------------------- */
        val zes = 0.01675
        val zel = 0.05490
        val c1ss = 2.9864797e-6
        val c1l = 4.7968065e-7
        val zsinis = 0.39785416
        val zcosis = 0.91744867
        val zcosgs = 0.1945905
        val zsings = -0.98088458
        val twopi = 2.0 * pi

        /* --------------------- local variables ------------------------ */
        var lsflg: Int
        var a1: Double
        var a2: Double
        var a3: Double
        var a4: Double
        var a5: Double
        var a6: Double
        var a7: Double
        var a8: Double
        var a9: Double
        var a10: Double
        val betasq: Double
        var cc: Double
        val ctem: Double
        val stem: Double
        var x1: Double
        var x2: Double
        var x3: Double
        var x4: Double
        var x5: Double
        var x6: Double
        var x7: Double
        var x8: Double
        val xnodce: Double
        val xnoi: Double
        var zcosg: Double
        val zcosgl: Double
        var zcosh: Double
        val zcoshl: Double
        var zcosi: Double
        val zcosil: Double
        var zsing: Double
        val zsingl: Double
        var zsinh: Double
        val zsinhl: Double
        var zsini: Double
        val zsinil: Double
        var zx: Double
        val zy: Double

        w.nm = np
        w.em = ep
        w.snodm = sin(nodep)
        w.cnodm = cos(nodep)
        w.sinomm = sin(argpp)
        w.cosomm = cos(argpp)
        w.sinim = sin(inclp)
        w.cosim = cos(inclp)
        w.emsq = w.em * w.em
        betasq = 1.0 - w.emsq
        w.rtemsq = sqrt(betasq)

        /* ----------------- initialize lunar solar terms --------------- */
        satrec.peo = 0.0
        satrec.pinco = 0.0
        satrec.plo = 0.0
        satrec.pgho = 0.0
        satrec.pho = 0.0
        w.day = epoch + 18261.5 + tc / 1440.0
        xnodce = (4.5236020 - 9.2422029e-4 * w.day) % twopi
        stem = sin(xnodce)
        ctem = cos(xnodce)
        zcosil = 0.91375164 - 0.03568096 * ctem
        zsinil = sqrt(1.0 - zcosil * zcosil)
        zsinhl = 0.089683511 * stem / zsinil
        zcoshl = sqrt(1.0 - zsinhl * zsinhl)
        w.gam = 5.8351514 + 0.0019443680 * w.day
        zx = 0.39785416 * stem / zsinil
        zy = zcoshl * ctem + 0.91744867 * zsinhl * stem
        zx = atan2(zx, zy)
        zx = w.gam + zx - xnodce
        zcosgl = cos(zx)
        zsingl = sin(zx)

        /* ------------------------- do solar terms --------------------- */
        zcosg = zcosgs
        zsing = zsings
        zcosi = zcosis
        zsini = zsinis
        zcosh = w.cnodm
        zsinh = w.snodm
        cc = c1ss
        xnoi = 1.0 / w.nm

        lsflg = 1
        while (lsflg <= 2) {
            a1 = zcosg * zcosh + zsing * zcosi * zsinh
            a3 = -zsing * zcosh + zcosg * zcosi * zsinh
            a7 = -zcosg * zsinh + zsing * zcosi * zcosh
            a8 = zsing * zsini
            a9 = zsing * zsinh + zcosg * zcosi * zcosh
            a10 = zcosg * zsini
            a2 = w.cosim * a7 + w.sinim * a8
            a4 = w.cosim * a9 + w.sinim * a10
            a5 = -w.sinim * a7 + w.cosim * a8
            a6 = -w.sinim * a9 + w.cosim * a10

            x1 = a1 * w.cosomm + a2 * w.sinomm
            x2 = a3 * w.cosomm + a4 * w.sinomm
            x3 = -a1 * w.sinomm + a2 * w.cosomm
            x4 = -a3 * w.sinomm + a4 * w.cosomm
            x5 = a5 * w.sinomm
            x6 = a6 * w.sinomm
            x7 = a5 * w.cosomm
            x8 = a6 * w.cosomm

            w.z31 = 12.0 * x1 * x1 - 3.0 * x3 * x3
            w.z32 = 24.0 * x1 * x2 - 6.0 * x3 * x4
            w.z33 = 12.0 * x2 * x2 - 3.0 * x4 * x4
            w.z1 = 3.0 * (a1 * a1 + a2 * a2) + w.z31 * w.emsq
            w.z2 = 6.0 * (a1 * a3 + a2 * a4) + w.z32 * w.emsq
            w.z3 = 3.0 * (a3 * a3 + a4 * a4) + w.z33 * w.emsq
            w.z11 = -6.0 * a1 * a5 + w.emsq * (-24.0 * x1 * x7 - 6.0 * x3 * x5)
            w.z12 = -6.0 * (a1 * a6 + a3 * a5) + w.emsq *
                (-24.0 * (x2 * x7 + x1 * x8) - 6.0 * (x3 * x6 + x4 * x5))
            w.z13 = -6.0 * a3 * a6 + w.emsq * (-24.0 * x2 * x8 - 6.0 * x4 * x6)
            w.z21 = 6.0 * a2 * a5 + w.emsq * (24.0 * x1 * x5 - 6.0 * x3 * x7)
            w.z22 = 6.0 * (a4 * a5 + a2 * a6) + w.emsq *
                (24.0 * (x2 * x5 + x1 * x6) - 6.0 * (x4 * x7 + x3 * x8))
            w.z23 = 6.0 * a4 * a6 + w.emsq * (24.0 * x2 * x6 - 6.0 * x4 * x8)
            w.z1 = w.z1 + w.z1 + betasq * w.z31
            w.z2 = w.z2 + w.z2 + betasq * w.z32
            w.z3 = w.z3 + w.z3 + betasq * w.z33
            w.s3 = cc * xnoi
            w.s2 = -0.5 * w.s3 / w.rtemsq
            w.s4 = w.s3 * w.rtemsq
            w.s1 = -15.0 * w.em * w.s4
            w.s5 = x1 * x3 + x2 * x4
            w.s6 = x2 * x3 + x1 * x4
            w.s7 = x2 * x4 - x1 * x3

            /* ----------------------- do lunar terms ------------------- */
            if (lsflg == 1) {
                w.ss1 = w.s1
                w.ss2 = w.s2
                w.ss3 = w.s3
                w.ss4 = w.s4
                w.ss5 = w.s5
                w.ss6 = w.s6
                w.ss7 = w.s7
                w.sz1 = w.z1
                w.sz2 = w.z2
                w.sz3 = w.z3
                w.sz11 = w.z11
                w.sz12 = w.z12
                w.sz13 = w.z13
                w.sz21 = w.z21
                w.sz22 = w.z22
                w.sz23 = w.z23
                w.sz31 = w.z31
                w.sz32 = w.z32
                w.sz33 = w.z33
                zcosg = zcosgl
                zsing = zsingl
                zcosi = zcosil
                zsini = zsinil
                zcosh = zcoshl * w.cnodm + zsinhl * w.snodm
                zsinh = w.snodm * zcoshl - w.cnodm * zsinhl
                cc = c1l
            }
            lsflg++
        }

        satrec.zmol = (4.7199672 + 0.22997150 * w.day - w.gam) % twopi
        satrec.zmos = (6.2565837 + 0.017201977 * w.day) % twopi

        /* ------------------------ do solar terms ---------------------- */
        satrec.se2 = 2.0 * w.ss1 * w.ss6
        satrec.se3 = 2.0 * w.ss1 * w.ss7
        satrec.si2 = 2.0 * w.ss2 * w.sz12
        satrec.si3 = 2.0 * w.ss2 * (w.sz13 - w.sz11)
        satrec.sl2 = -2.0 * w.ss3 * w.sz2
        satrec.sl3 = -2.0 * w.ss3 * (w.sz3 - w.sz1)
        satrec.sl4 = -2.0 * w.ss3 * (-21.0 - 9.0 * w.emsq) * zes
        satrec.sgh2 = 2.0 * w.ss4 * w.sz32
        satrec.sgh3 = 2.0 * w.ss4 * (w.sz33 - w.sz31)
        satrec.sgh4 = -18.0 * w.ss4 * zes
        satrec.sh2 = -2.0 * w.ss2 * w.sz22
        satrec.sh3 = -2.0 * w.ss2 * (w.sz23 - w.sz21)

        /* ------------------------ do lunar terms ---------------------- */
        satrec.ee2 = 2.0 * w.s1 * w.s6
        satrec.e3 = 2.0 * w.s1 * w.s7
        satrec.xi2 = 2.0 * w.s2 * w.z12
        satrec.xi3 = 2.0 * w.s2 * (w.z13 - w.z11)
        satrec.xl2 = -2.0 * w.s3 * w.z2
        satrec.xl3 = -2.0 * w.s3 * (w.z3 - w.z1)
        satrec.xl4 = -2.0 * w.s3 * (-21.0 - 9.0 * w.emsq) * zel
        satrec.xgh2 = 2.0 * w.s4 * w.z32
        satrec.xgh3 = 2.0 * w.s4 * (w.z33 - w.z31)
        satrec.xgh4 = -18.0 * w.s4 * zel
        satrec.xh2 = -2.0 * w.s2 * w.z22
        satrec.xh3 = -2.0 * w.s2 * (w.z23 - w.z21)

        //#include "debug2.cpp"
    }  // dscom

    /*-----------------------------------------------------------------------------
    *
    *                           procedure dsinit
    *
    *  this procedure provides deep space contributions to mean motion dot due
    *    to geopotential resonance with half day and one day orbits.
    *
    *  author        : david vallado                  719-573-2600   28 jun 2005
    *
    *  inputs        :
    *    xke         - reciprocal of tumin
    *    cosim, sinim-
    *    emsq        - eccentricity squared
    *    argpo       - argument of perigee
    *    s1, s2, s3, s4, s5      -
    *    ss1, ss2, ss3, ss4, ss5 -
    *    sz1, sz3, sz11, sz13, sz21, sz23, sz31, sz33 -
    *    t           - time
    *    tc          -
    *    gsto        - greenwich sidereal time                   rad
    *    mo          - mean anomaly
    *    mdot        - mean anomaly dot (rate)
    *    no          - mean motion
    *    nodeo       - right ascension of ascending node
    *    nodedot     - right ascension of ascending node dot (rate)
    *    xpidot      -
    *    z1, z3, z11, z13, z21, z23, z31, z33 -
    *    eccm        - eccentricity
    *    argpm       - argument of perigee
    *    inclm       - inclination
    *    mm          - mean anomaly
    *    xn          - mean motion
    *    nodem       - right ascension of ascending node
    *
    *  outputs       :
    *    em          - eccentricity
    *    argpm       - argument of perigee
    *    inclm       - inclination
    *    mm          - mean anomaly
    *    nm          - mean motion
    *    nodem       - right ascension of ascending node
    *    irez        - flag for resonance           0-none, 1-one day, 2-half day
    *    atime       -
    *    d2201, d2211, d3210, d3222, d4410, d4422, d5220, d5232, d5421, d5433    -
    *    dedt        -
    *    didt        -
    *    dmdt        -
    *    dndt        -
    *    dnodt       -
    *    domdt       -
    *    del1, del2, del3        -
    *    ses  , sghl , sghs , sgs  , shl  , shs  , sis  , sls
    *    theta       -
    *    xfact       -
    *    xlamo       -
    *    xli         -
    *    xni
    *
    *  references    :
    *    hoots, roehrich, norad spacetrack report #3 1980
    *    hoots, norad spacetrack report #6 1986
    *    hoots, schumacher and glover 2004
    *    vallado, crawford, hujsak, kelso  2006
    *
    *  port note: cosim, emsq, s1..s5, sinim, ss1..ss5, sz*, z* and the in/out values
    *    em, argpm, inclm, mm, nm, nodem, dndt are fields of [w]; xke, argpo, t (the
    *    record's t, 0 at init), gsto, mo, mdot, no (no_unkozai), nodeo, nodedot, ecco
    *    are read from [satrec]; irez, atime, d2201 ... xni are written to [satrec].
    *    emsq is a by-value parameter in C++, so w.emsq is left unchanged.
    ----------------------------------------------------------------------------*/
    private fun dsinit(satrec: ElsetRec, w: InitWork, tc: Double, xpidot: Double, eccsq: Double) {
        // sgp4fix just send in xke as a constant and eliminate getgravconst call
        val xke = satrec.xke
        val cosim = w.cosim
        var emsq = w.emsq
        val argpo = satrec.argpo
        val s1 = w.s1
        val s2 = w.s2
        val s3 = w.s3
        val s4 = w.s4
        val s5 = w.s5
        val sinim = w.sinim
        val ss1 = w.ss1
        val ss2 = w.ss2
        val ss3 = w.ss3
        val ss4 = w.ss4
        val ss5 = w.ss5
        val sz1 = w.sz1
        val sz3 = w.sz3
        val sz11 = w.sz11
        val sz13 = w.sz13
        val sz21 = w.sz21
        val sz23 = w.sz23
        val sz31 = w.sz31
        val sz33 = w.sz33
        val t = satrec.t
        val gsto = satrec.gsto
        val mo = satrec.mo
        val mdot = satrec.mdot
        val no = satrec.no_unkozai
        val nodeo = satrec.nodeo
        val nodedot = satrec.nodedot
        val z1 = w.z1
        val z3 = w.z3
        val z11 = w.z11
        val z13 = w.z13
        val z21 = w.z21
        val z23 = w.z23
        val z31 = w.z31
        val z33 = w.z33
        val ecco = satrec.ecco

        /* --------------------- local variables ------------------------ */
        val twopi = 2.0 * pi

        val ainv2: Double
        var aonv = 0.0
        val cosisq: Double
        val eoc: Double
        var f220: Double
        val f221: Double
        val f311: Double
        val f321: Double
        val f322: Double
        var f330: Double
        val f441: Double
        val f442: Double
        val f522: Double
        val f523: Double
        val f542: Double
        val f543: Double
        val g200: Double
        val g201: Double
        val g211: Double
        val g300: Double
        var g310: Double
        val g322: Double
        val g410: Double
        val g422: Double
        val g520: Double
        val g521: Double
        val g532: Double
        val g533: Double
        val ses: Double
        val sgs: Double
        val sghl: Double
        val sghs: Double
        var shs: Double
        var shll: Double
        val sis: Double
        val sini2: Double
        val sls: Double
        var temp: Double
        var temp1: Double
        val theta: Double
        val xno2: Double
        val q22: Double
        val q31: Double
        val q33: Double
        val root22: Double
        val root44: Double
        val root54: Double
        val rptim: Double
        val root32: Double
        val root52: Double
        val x2o3: Double
        val znl: Double
        val emo: Double
        val zns: Double
        val emsqo: Double

        q22 = 1.7891679e-6
        q31 = 2.1460748e-6
        q33 = 2.2123015e-7
        root22 = 1.7891679e-6
        root44 = 7.3636953e-9
        root54 = 2.1765803e-9
        rptim = 4.37526908801129966e-3 // this equates to 7.29211514668855e-5 rad/sec
        root32 = 3.7393792e-7
        root52 = 1.1428639e-7
        x2o3 = 2.0 / 3.0
        znl = 1.5835218e-4
        zns = 1.19459e-5

        // sgp4fix identify constants and allow alternate values
        // just xke is used here so pass it in rather than have multiple calls
        // getgravconst( whichconst, tumin, mu, radiusearthkm, xke, j2, j3, j4, j3oj2 );

        /* -------------------- deep space initialization ------------ */
        satrec.irez = 0
        if ((w.nm < 0.0052359877) && (w.nm > 0.0034906585))
            satrec.irez = 1
        if ((w.nm >= 8.26e-3) && (w.nm <= 9.24e-3) && (w.em >= 0.5))
            satrec.irez = 2

        /* ------------------------ do solar terms ------------------- */
        ses = ss1 * zns * ss5
        sis = ss2 * zns * (sz11 + sz13)
        sls = -zns * ss3 * (sz1 + sz3 - 14.0 - 6.0 * emsq)
        sghs = ss4 * zns * (sz31 + sz33 - 6.0)
        shs = -zns * ss2 * (sz21 + sz23)
        // sgp4fix for 180 deg incl
        if ((w.inclm < 5.2359877e-2) || (w.inclm > pi - 5.2359877e-2))
            shs = 0.0
        if (sinim != 0.0)
            shs = shs / sinim
        sgs = sghs - cosim * shs

        /* ------------------------- do lunar terms ------------------ */
        satrec.dedt = ses + s1 * znl * s5
        satrec.didt = sis + s2 * znl * (z11 + z13)
        satrec.dmdt = sls - znl * s3 * (z1 + z3 - 14.0 - 6.0 * emsq)
        sghl = s4 * znl * (z31 + z33 - 6.0)
        shll = -znl * s2 * (z21 + z23)
        // sgp4fix for 180 deg incl
        if ((w.inclm < 5.2359877e-2) || (w.inclm > pi - 5.2359877e-2))
            shll = 0.0
        satrec.domdt = sgs + sghl
        satrec.dnodt = shs
        if (sinim != 0.0) {
            satrec.domdt = satrec.domdt - cosim / sinim * shll
            satrec.dnodt = satrec.dnodt + shll / sinim
        }

        /* ----------- calculate deep space resonance effects -------- */
        w.dndt = 0.0
        theta = (gsto + tc * rptim) % twopi
        w.em = w.em + satrec.dedt * t
        w.inclm = w.inclm + satrec.didt * t
        w.argpm = w.argpm + satrec.domdt * t
        w.nodem = w.nodem + satrec.dnodt * t
        w.mm = w.mm + satrec.dmdt * t
        //   sgp4fix for negative inclinations
        //   the following if statement should be commented out
        //if (inclm < 0.0)
        //  {
        //    inclm  = -inclm;
        //    argpm  = argpm - pi;
        //    nodem = nodem + pi;
        //  }

        /* -------------- initialize the resonance terms ------------- */
        if (satrec.irez != 0) {
            aonv = (w.nm / xke).pow(x2o3)

            /* ---------- geopotential resonance for 12 hour orbits ------ */
            if (satrec.irez == 2) {
                cosisq = cosim * cosim
                emo = w.em
                w.em = ecco
                emsqo = emsq
                emsq = eccsq
                eoc = w.em * emsq
                g201 = -0.306 - (w.em - 0.64) * 0.440

                if (w.em <= 0.65) {
                    g211 = 3.616 - 13.2470 * w.em + 16.2900 * emsq
                    g310 = -19.302 + 117.3900 * w.em - 228.4190 * emsq + 156.5910 * eoc
                    g322 = -18.9068 + 109.7927 * w.em - 214.6334 * emsq + 146.5816 * eoc
                    g410 = -41.122 + 242.6940 * w.em - 471.0940 * emsq + 313.9530 * eoc
                    g422 = -146.407 + 841.8800 * w.em - 1629.014 * emsq + 1083.4350 * eoc
                    g520 = -532.114 + 3017.977 * w.em - 5740.032 * emsq + 3708.2760 * eoc
                } else {
                    g211 = -72.099 + 331.819 * w.em - 508.738 * emsq + 266.724 * eoc
                    g310 = -346.844 + 1582.851 * w.em - 2415.925 * emsq + 1246.113 * eoc
                    g322 = -342.585 + 1554.908 * w.em - 2366.899 * emsq + 1215.972 * eoc
                    g410 = -1052.797 + 4758.686 * w.em - 7193.992 * emsq + 3651.957 * eoc
                    g422 = -3581.690 + 16178.110 * w.em - 24462.770 * emsq + 12422.520 * eoc
                    if (w.em > 0.715)
                        g520 = -5149.66 + 29936.92 * w.em - 54087.36 * emsq + 31324.56 * eoc
                    else
                        g520 = 1464.74 - 4664.75 * w.em + 3763.64 * emsq
                }
                if (w.em < 0.7) {
                    g533 = -919.22770 + 4988.6100 * w.em - 9064.7700 * emsq + 5542.21 * eoc
                    g521 = -822.71072 + 4568.6173 * w.em - 8491.4146 * emsq + 5337.524 * eoc
                    g532 = -853.66600 + 4690.2500 * w.em - 8624.7700 * emsq + 5341.4 * eoc
                } else {
                    g533 = -37995.780 + 161616.52 * w.em - 229838.20 * emsq + 109377.94 * eoc
                    g521 = -51752.104 + 218913.95 * w.em - 309468.16 * emsq + 146349.42 * eoc
                    g532 = -40023.880 + 170470.89 * w.em - 242699.48 * emsq + 115605.82 * eoc
                }

                sini2 = sinim * sinim
                f220 = 0.75 * (1.0 + 2.0 * cosim + cosisq)
                f221 = 1.5 * sini2
                f321 = 1.875 * sinim * (1.0 - 2.0 * cosim - 3.0 * cosisq)
                f322 = -1.875 * sinim * (1.0 + 2.0 * cosim - 3.0 * cosisq)
                f441 = 35.0 * sini2 * f220
                f442 = 39.3750 * sini2 * sini2
                f522 = 9.84375 * sinim * (sini2 * (1.0 - 2.0 * cosim - 5.0 * cosisq) +
                    0.33333333 * (-2.0 + 4.0 * cosim + 6.0 * cosisq))
                f523 = sinim * (4.92187512 * sini2 * (-2.0 - 4.0 * cosim +
                    10.0 * cosisq) + 6.56250012 * (1.0 + 2.0 * cosim - 3.0 * cosisq))
                f542 = 29.53125 * sinim * (2.0 - 8.0 * cosim + cosisq *
                    (-12.0 + 8.0 * cosim + 10.0 * cosisq))
                f543 = 29.53125 * sinim * (-2.0 - 8.0 * cosim + cosisq *
                    (12.0 + 8.0 * cosim - 10.0 * cosisq))
                xno2 = w.nm * w.nm
                ainv2 = aonv * aonv
                temp1 = 3.0 * xno2 * ainv2
                temp = temp1 * root22
                satrec.d2201 = temp * f220 * g201
                satrec.d2211 = temp * f221 * g211
                temp1 = temp1 * aonv
                temp = temp1 * root32
                satrec.d3210 = temp * f321 * g310
                satrec.d3222 = temp * f322 * g322
                temp1 = temp1 * aonv
                temp = 2.0 * temp1 * root44
                satrec.d4410 = temp * f441 * g410
                satrec.d4422 = temp * f442 * g422
                temp1 = temp1 * aonv
                temp = temp1 * root52
                satrec.d5220 = temp * f522 * g520
                satrec.d5232 = temp * f523 * g532
                temp = 2.0 * temp1 * root54
                satrec.d5421 = temp * f542 * g521
                satrec.d5433 = temp * f543 * g533
                satrec.xlamo = (mo + nodeo + nodeo - theta - theta) % twopi
                satrec.xfact = mdot + satrec.dmdt + 2.0 * (nodedot + satrec.dnodt - rptim) - no
                w.em = emo
                emsq = emsqo
            }

            /* ---------------- synchronous resonance terms -------------- */
            if (satrec.irez == 1) {
                g200 = 1.0 + emsq * (-2.5 + 0.8125 * emsq)
                g310 = 1.0 + 2.0 * emsq
                g300 = 1.0 + emsq * (-6.0 + 6.60937 * emsq)
                f220 = 0.75 * (1.0 + cosim) * (1.0 + cosim)
                f311 = 0.9375 * sinim * sinim * (1.0 + 3.0 * cosim) - 0.75 * (1.0 + cosim)
                f330 = 1.0 + cosim
                f330 = 1.875 * f330 * f330 * f330
                satrec.del1 = 3.0 * w.nm * w.nm * aonv * aonv
                satrec.del2 = 2.0 * satrec.del1 * f220 * g200 * q22
                satrec.del3 = 3.0 * satrec.del1 * f330 * g300 * q33 * aonv
                satrec.del1 = satrec.del1 * f311 * g310 * q31 * aonv
                satrec.xlamo = (mo + nodeo + argpo - theta) % twopi
                satrec.xfact = mdot + xpidot - rptim + satrec.dmdt + satrec.domdt + satrec.dnodt - no
            }

            /* ------------ for sgp4, initialize the integrator ---------- */
            satrec.xli = satrec.xlamo
            satrec.xni = no
            satrec.atime = 0.0
            w.nm = no + w.dndt
        }

        //#include "debug3.cpp"
    }  // dsinit

    /*-----------------------------------------------------------------------------
    *
    *                           procedure dspace
    *
    *  this procedure provides deep space contributions to mean elements for
    *    perturbing third body.  these effects have been averaged over one
    *    revolution of the sun and moon.  for earth resonance effects, the
    *    effects have been averaged over no revolutions of the satellite.
    *    (mean motion)
    *
    *  author        : david vallado                  719-573-2600   28 jun 2005
    *
    *  inputs        :
    *    d2201, d2211, d3210, d3222, d4410, d4422, d5220, d5232, d5421, d5433 -
    *    dedt        -
    *    del1, del2, del3  -
    *    didt        -
    *    dmdt        -
    *    dnodt       -
    *    domdt       -
    *    irez        - flag for resonance           0-none, 1-one day, 2-half day
    *    argpo       - argument of perigee
    *    argpdot     - argument of perigee dot (rate)
    *    t           - time
    *    tc          -
    *    gsto        - gst
    *    xfact       -
    *    xlamo       -
    *    no          - mean motion
    *    atime       -
    *    em          - eccentricity
    *    ft          -
    *    argpm       - argument of perigee
    *    inclm       - inclination
    *    xli         -
    *    mm          - mean anomaly
    *    xni         - mean motion
    *    nodem       - right ascension of ascending node
    *
    *  outputs       :
    *    atime       -
    *    em          - eccentricity
    *    argpm       - argument of perigee
    *    inclm       - inclination
    *    xli         -
    *    mm          - mean anomaly
    *    xni         -
    *    nodem       - right ascension of ascending node
    *    dndt        -
    *    nm          - mean motion
    *
    *  references    :
    *    hoots, roehrich, norad spacetrack report #3 1980
    *    hoots, norad spacetrack report #6 1986
    *    hoots, schumacher and glover 2004
    *    vallado, crawford, hujsak, kelso  2006
    *
    *  port note: the by-value inputs are read from [satrec] (no = no_unkozai); the
    *    in/out values atime, em, argpm, inclm, xli, mm, xni, nodem, dndt, nm are the
    *    fields of [w].
    ----------------------------------------------------------------------------*/
    private fun dspace(satrec: ElsetRec, t: Double, tc: Double, w: Sgp4Scratch) {
        val irez = satrec.irez
        val d2201 = satrec.d2201
        val d2211 = satrec.d2211
        val d3210 = satrec.d3210
        val d3222 = satrec.d3222
        val d4410 = satrec.d4410
        val d4422 = satrec.d4422
        val d5220 = satrec.d5220
        val d5232 = satrec.d5232
        val d5421 = satrec.d5421
        val d5433 = satrec.d5433
        val dedt = satrec.dedt
        val del1 = satrec.del1
        val del2 = satrec.del2
        val del3 = satrec.del3
        val didt = satrec.didt
        val dmdt = satrec.dmdt
        val dnodt = satrec.dnodt
        val domdt = satrec.domdt
        val argpo = satrec.argpo
        val argpdot = satrec.argpdot
        val gsto = satrec.gsto
        val xfact = satrec.xfact
        val xlamo = satrec.xlamo
        val no = satrec.no_unkozai

        val twopi = 2.0 * pi
        var iretn: Int
        var iret: Int
        val delt: Double
        var ft: Double
        val theta: Double
        var x2li: Double
        var x2omi: Double
        val xl: Double
        var xldot = 0.0
        var xnddt = 0.0
        var xndt = 0.0
        var xomi: Double
        val g22: Double
        val g32: Double
        val g44: Double
        val g52: Double
        val g54: Double
        val fasx2: Double
        val fasx4: Double
        val fasx6: Double
        val rptim: Double
        val step2: Double
        val stepn: Double
        val stepp: Double

        fasx2 = 0.13130908
        fasx4 = 2.8843198
        fasx6 = 0.37448087
        g22 = 5.7686396
        g32 = 0.95240898
        g44 = 1.8014998
        g52 = 1.0508330
        g54 = 4.4108898
        rptim = 4.37526908801129966e-3 // this equates to 7.29211514668855e-5 rad/sec
        stepp = 720.0
        stepn = -720.0
        step2 = 259200.0

        /* ----------- calculate deep space resonance effects ----------- */
        w.dndt = 0.0
        theta = (gsto + tc * rptim) % twopi
        w.em = w.em + dedt * t

        w.inclm = w.inclm + didt * t
        w.argpm = w.argpm + domdt * t
        w.nodem = w.nodem + dnodt * t
        w.mm = w.mm + dmdt * t

        //   sgp4fix for negative inclinations
        //   the following if statement should be commented out
        //  if (inclm < 0.0)
        // {
        //    inclm = -inclm;
        //    argpm = argpm - pi;
        //    nodem = nodem + pi;
        //  }

        /* - update resonances : numerical (euler-maclaurin) integration - */
        /* ------------------------- epoch restart ----------------------  */
        //   sgp4fix for propagator problems
        //   the following integration works for negative time steps and periods
        //   the specific changes are unknown because the original code was so convoluted

        // sgp4fix take out atime = 0.0 and fix for faster operation
        ft = 0.0
        if (irez != 0) {
            // sgp4fix streamline check
            if ((w.atime == 0.0) || (t * w.atime <= 0.0) || (abs(t) < abs(w.atime))) {
                w.atime = 0.0
                w.xni = no
                w.xli = xlamo
            }
            // sgp4fix move check outside loop
            if (t > 0.0)
                delt = stepp
            else
                delt = stepn

            iretn = 381 // added for do loop
            iret = 0 // added for loop
            while (iretn == 381) {
                /* ------------------- dot terms calculated ------------- */
                /* ----------- near - synchronous resonance terms ------- */
                if (irez != 2) {
                    xndt = del1 * sin(w.xli - fasx2) + del2 * sin(2.0 * (w.xli - fasx4)) +
                        del3 * sin(3.0 * (w.xli - fasx6))
                    xldot = w.xni + xfact
                    xnddt = del1 * cos(w.xli - fasx2) +
                        2.0 * del2 * cos(2.0 * (w.xli - fasx4)) +
                        3.0 * del3 * cos(3.0 * (w.xli - fasx6))
                    xnddt = xnddt * xldot
                } else {
                    /* --------- near - half-day resonance terms -------- */
                    xomi = argpo + argpdot * w.atime
                    x2omi = xomi + xomi
                    x2li = w.xli + w.xli
                    xndt = d2201 * sin(x2omi + w.xli - g22) + d2211 * sin(w.xli - g22) +
                        d3210 * sin(xomi + w.xli - g32) + d3222 * sin(-xomi + w.xli - g32) +
                        d4410 * sin(x2omi + x2li - g44) + d4422 * sin(x2li - g44) +
                        d5220 * sin(xomi + w.xli - g52) + d5232 * sin(-xomi + w.xli - g52) +
                        d5421 * sin(xomi + x2li - g54) + d5433 * sin(-xomi + x2li - g54)
                    xldot = w.xni + xfact
                    xnddt = d2201 * cos(x2omi + w.xli - g22) + d2211 * cos(w.xli - g22) +
                        d3210 * cos(xomi + w.xli - g32) + d3222 * cos(-xomi + w.xli - g32) +
                        d5220 * cos(xomi + w.xli - g52) + d5232 * cos(-xomi + w.xli - g52) +
                        2.0 * (d4410 * cos(x2omi + x2li - g44) +
                        d4422 * cos(x2li - g44) + d5421 * cos(xomi + x2li - g54) +
                        d5433 * cos(-xomi + x2li - g54))
                    xnddt = xnddt * xldot
                }

                /* ----------------------- integrator ------------------- */
                // sgp4fix move end checks to end of routine
                if (abs(t - w.atime) >= stepp) {
                    iret = 0
                    iretn = 381
                } else // exit here
                {
                    ft = t - w.atime
                    iretn = 0
                }

                if (iretn == 381) {
                    w.xli = w.xli + xldot * delt + xndt * step2
                    w.xni = w.xni + xndt * delt + xnddt * step2
                    w.atime = w.atime + delt
                }
            }  // while iretn = 381

            w.nm = w.xni + xndt * ft + xnddt * ft * ft * 0.5
            xl = w.xli + xldot * ft + xndt * ft * ft * 0.5
            if (irez != 1) {
                w.mm = xl - 2.0 * w.nodem + 2.0 * theta
                w.dndt = w.nm - no
            } else {
                w.mm = xl - w.nodem - w.argpm + theta
                w.dndt = w.nm - no
            }
            w.nm = no + w.dndt
        }

        //#include "debug4.cpp"
    }  // dsspace

    /*-----------------------------------------------------------------------------
    *
    *                           procedure initl
    *
    *  this procedure initializes the spg4 propagator. all the initialization is
    *    consolidated here instead of having multiple loops inside other routines.
    *
    *  author        : david vallado                  719-573-2600   28 jun 2005
    *
    *  inputs        :
    *    satn        - satellite number - not needed, placed in satrec
    *    xke         - reciprocal of tumin
    *    j2          - j2 zonal harmonic
    *    ecco        - eccentricity                           0.0 - 1.0
    *    epoch       - epoch time in days from jan 0, 1950. 0 hr
    *    inclo       - inclination of satellite
    *    no          - mean motion of satellite
    *
    *  outputs       :
    *    ainv        - 1.0 / a
    *    ao          - semi major axis
    *    con41       -
    *    con42       - 1.0 - 5.0 cos(i)
    *    cosio       - cosine of inclination
    *    cosio2      - cosio squared
    *    eccsq       - eccentricity squared
    *    method      - flag for deep space                    'd', 'n'
    *    omeosq      - 1.0 - ecco * ecco
    *    posq        - semi-parameter squared
    *    rp          - radius of perigee
    *    rteosq      - square root of (1.0 - ecco*ecco)
    *    sinio       - sine of inclination
    *    gsto        - gst at time of observation               rad
    *    no          - mean motion of satellite
    *
    *  coupling      :
    *    getgravconst- no longer used
    *    gstime      - find greenwich sidereal time from the julian date
    *
    *  references    :
    *    hoots, roehrich, norad spacetrack report #3 1980
    *    hoots, norad spacetrack report #6 1986
    *    hoots, schumacher and glover 2004
    *    vallado, crawford, hujsak, kelso  2006
    *
    *  port note: method, con41, gsto and no_unkozai are written to [satrec]; the other
    *    outputs are fields of [w], as in the C++ call from sgp4init.
    ----------------------------------------------------------------------------*/
    private fun initl(
        // sgp4fix just pass in xke and j2
        xke: Double, j2: Double,
        ecco: Double, epoch: Double, inclo: Double, no_kozai: Double, opsmode: Char,
        satrec: ElsetRec, w: InitWork,
    ) {
        /* --------------------- local variables ------------------------ */
        val ak: Double
        val d1: Double
        var del: Double
        val adel: Double
        val po: Double
        val x2o3: Double

        /* ----------------------- earth constants ---------------------- */
        // sgp4fix identify constants and allow alternate values
        // only xke and j2 are used here so pass them in directly
        // getgravconst( whichconst, tumin, mu, radiusearthkm, xke, j2, j3, j4, j3oj2 );
        x2o3 = 2.0 / 3.0

        /* ------------- calculate auxillary epoch quantities ---------- */
        w.eccsq = ecco * ecco
        w.omeosq = 1.0 - w.eccsq
        w.rteosq = sqrt(w.omeosq)
        w.cosio = cos(inclo)
        w.cosio2 = w.cosio * w.cosio

        /* ------------------ un-kozai the mean motion ----------------- */
        ak = (xke / no_kozai).pow(x2o3)
        d1 = 0.75 * j2 * (3.0 * w.cosio2 - 1.0) / (w.rteosq * w.omeosq)
        del = d1 / (ak * ak)
        adel = ak * (1.0 - del * del - del *
            (1.0 / 3.0 + 134.0 * del * del / 81.0))
        del = d1 / (adel * adel)
        satrec.no_unkozai = no_kozai / (1.0 + del)

        w.ao = (xke / (satrec.no_unkozai)).pow(x2o3)
        w.sinio = sin(inclo)
        po = w.ao * w.omeosq
        w.con42 = 1.0 - 5.0 * w.cosio2
        satrec.con41 = -w.con42 - w.cosio2 - w.cosio2
        w.ainv = 1.0 / w.ao
        w.posq = po * po
        w.rp = w.ao * (1.0 - ecco)
        satrec.method = 'n'

        // sgp4fix modern approach to finding sidereal time
        //   if (opsmode == 'a')
        //      {
        // sgp4fix use old way of finding gst
        // count integer number of days from 0 jan 1970
        //   ts70 = epoch - 7305.0;
        //   ds70 = floor(ts70 + 1.0e-8);
        //   tfrac = ts70 - ds70;
        // find greenwich location at epoch
        //   c1 = 1.72027916940703639e-2;
        //   thgr70 = 1.7321343856509374;
        //   fk5r = 5.07551419432269442e-15;
        //   c1p2p = c1 + twopi;
        //   double gsto1 = fmod(thgr70 + c1*ds70 + c1p2p*tfrac + ts70*ts70*fk5r, twopi);
        //   if (gsto1 < 0.0)
        //       gsto1 = gsto1 + twopi;
        //    }
        //    else
        // port note: the 2021 C++ source still computes gsto1 above but never uses it;
        // gsto comes from gstime for both operation modes. The dead computation is kept
        // as a comment only.
        satrec.gsto = gstime_SGP4(epoch + 2433281.5)

        //#include "debug5.cpp"
    }  // initl

    /*-----------------------------------------------------------------------------
    *
    *                             procedure sgp4init
    *
    *  this procedure initializes variables for sgp4.
    *
    *  author        : david vallado                  719-573-2600   28 jun 2005
    *
    *  inputs        :
    *    opsmode     - mode of operation afspc or improved 'a', 'i'
    *    whichconst  - which set of constants to use  72, 84
    *    satn        - satellite number
    *    bstar       - sgp4 type drag coefficient              kg/m2er
    *    ecco        - eccentricity
    *    epoch       - epoch time in days from jan 0, 1950. 0 hr
    *    argpo       - argument of perigee (output if ds)
    *    inclo       - inclination
    *    mo          - mean anomaly (output if ds)
    *    no          - mean motion
    *    nodeo       - right ascension of ascending node
    *
    *  outputs       :
    *    satrec      - common values for subsequent calls
    *    return code - non-zero on error.
    *                   1 - mean elements, ecc >= 1.0 or ecc < -0.001 or a < 0.95 er
    *                   2 - mean motion less than 0.0
    *                   3 - pert elements, ecc < 0.0  or  ecc > 1.0
    *                   4 - semi-latus rectum < 0.0
    *                   5 - epoch elements are sub-orbital
    *                   6 - satellite has decayed
    *
    *  coupling      :
    *    getgravconst-
    *    initl       -
    *    dscom       -
    *    dpper       -
    *    dsinit      -
    *    sgp4        -
    *
    *  references    :
    *    hoots, roehrich, norad spacetrack report #3 1980
    *    hoots, norad spacetrack report #6 1986
    *    hoots, schumacher and glover 2004
    *    vallado, crawford, hujsak, kelso  2006
    *
    *  port note: angles in radians, xno_kozai in rad/min, xndot in rad/min^2, xnddot in
    *    rad/min^3, epoch in days from 1949 December 31 00:00 UT (as twoline2rv passes
    *    them). Returns the error code of the sgp4(0.0) call that ends the C++ routine
    *    (the C++ routine returns true and leaves that code in satrec.error); the same
    *    code is stored in satrec.error.
    ----------------------------------------------------------------------------*/
    fun sgp4init(
        whichconst: GravConstType, opsmode: Char, satn: Long, epoch: Double,
        xbstar: Double, xndot: Double, xnddot: Double, xecco: Double, xargpo: Double,
        xinclo: Double, xmo: Double, xno_kozai: Double,
        xnodeo: Double, satrec: ElsetRec,
    ): Int {
        /* --------------------- local variables ------------------------ */
        val w = InitWork()
        val cc1sq: Double
        val cc2: Double
        var cc3: Double
        val coef: Double
        val coef1: Double
        val cosio4: Double
        val eeta: Double
        val etasq: Double
        val perige: Double
        val pinvsq: Double
        val psisq: Double
        var qzms24: Double
        var sfour: Double
        val tc: Double
        val temp: Double
        val temp1: Double
        val temp2: Double
        val temp3: Double
        val tsi: Double
        val xpidot: Double
        val xhdot1: Double
        val qzms2t: Double
        val ss: Double
        val x2o3: Double
        val r = DoubleArray(3)
        val v = DoubleArray(3)
        val delmotemp: Double
        val qzms2ttemp: Double
        val qzms24temp: Double

        /* ------------------------ initialization --------------------- */
        // sgp4fix divisor for divide by zero check on inclination
        // the old check used 1.0 + cos(pi-1.0e-9), but then compared it to
        // 1.5 e-12, so the threshold was changed to 1.5e-12 for consistency
        val temp4 = 1.5e-12

        /* ----------- set all near earth variables to zero ------------ */
        satrec.isimp = 0; satrec.method = 'n'; satrec.aycof = 0.0
        satrec.con41 = 0.0; satrec.cc1 = 0.0; satrec.cc4 = 0.0
        satrec.cc5 = 0.0; satrec.d2 = 0.0; satrec.d3 = 0.0
        satrec.d4 = 0.0; satrec.delmo = 0.0; satrec.eta = 0.0
        satrec.argpdot = 0.0; satrec.omgcof = 0.0; satrec.sinmao = 0.0
        satrec.t = 0.0; satrec.t2cof = 0.0; satrec.t3cof = 0.0
        satrec.t4cof = 0.0; satrec.t5cof = 0.0; satrec.x1mth2 = 0.0
        satrec.x7thm1 = 0.0; satrec.mdot = 0.0; satrec.nodedot = 0.0
        satrec.xlcof = 0.0; satrec.xmcof = 0.0; satrec.nodecf = 0.0

        /* ----------- set all deep space variables to zero ------------ */
        satrec.irez = 0; satrec.d2201 = 0.0; satrec.d2211 = 0.0
        satrec.d3210 = 0.0; satrec.d3222 = 0.0; satrec.d4410 = 0.0
        satrec.d4422 = 0.0; satrec.d5220 = 0.0; satrec.d5232 = 0.0
        satrec.d5421 = 0.0; satrec.d5433 = 0.0; satrec.dedt = 0.0
        satrec.del1 = 0.0; satrec.del2 = 0.0; satrec.del3 = 0.0
        satrec.didt = 0.0; satrec.dmdt = 0.0; satrec.dnodt = 0.0
        satrec.domdt = 0.0; satrec.e3 = 0.0; satrec.ee2 = 0.0
        satrec.peo = 0.0; satrec.pgho = 0.0; satrec.pho = 0.0
        satrec.pinco = 0.0; satrec.plo = 0.0; satrec.se2 = 0.0
        satrec.se3 = 0.0; satrec.sgh2 = 0.0; satrec.sgh3 = 0.0
        satrec.sgh4 = 0.0; satrec.sh2 = 0.0; satrec.sh3 = 0.0
        satrec.si2 = 0.0; satrec.si3 = 0.0; satrec.sl2 = 0.0
        satrec.sl3 = 0.0; satrec.sl4 = 0.0; satrec.gsto = 0.0
        satrec.xfact = 0.0; satrec.xgh2 = 0.0; satrec.xgh3 = 0.0
        satrec.xgh4 = 0.0; satrec.xh2 = 0.0; satrec.xh3 = 0.0
        satrec.xi2 = 0.0; satrec.xi3 = 0.0; satrec.xl2 = 0.0
        satrec.xl3 = 0.0; satrec.xl4 = 0.0; satrec.xlamo = 0.0
        satrec.zmol = 0.0; satrec.zmos = 0.0; satrec.atime = 0.0
        satrec.xli = 0.0; satrec.xni = 0.0

        /* ------------------------ earth constants ----------------------- */
        // sgp4fix identify constants and allow alternate values
        // this is now the only call for the constants
        getgravconst(whichconst, satrec)

        //-------------------------------------------------------------------------

        satrec.error = 0
        satrec.operationmode = opsmode
        // new alpha5 or 9-digit number
        satrec.satnum = satn

        // sgp4fix - note the following variables are also passed directly via satrec.
        // it is possible to streamline the sgp4init call by deleting the "x"
        // variables, but the user would need to set the satrec.* values first. we
        // include the additional assignments in case twoline2rv is not used.
        satrec.bstar = xbstar
        // sgp4fix allow additional parameters in the struct
        satrec.ndot = xndot
        satrec.nddot = xnddot
        satrec.ecco = xecco
        satrec.argpo = xargpo
        satrec.inclo = xinclo
        satrec.mo = xmo
        // sgp4fix rename variables to clarify which mean motion is intended
        satrec.no_kozai = xno_kozai
        satrec.nodeo = xnodeo

        // single averaged mean elements
        satrec.am = 0.0; satrec.em = 0.0; satrec.im = 0.0; satrec.Om = 0.0; satrec.mm = 0.0; satrec.nm = 0.0

        /* ------------------------ earth constants ----------------------- */
        // sgp4fix identify constants and allow alternate values no longer needed
        // getgravconst( whichconst, tumin, mu, radiusearthkm, xke, j2, j3, j4, j3oj2 );
        ss = 78.0 / satrec.radiusearthkm + 1.0
        // sgp4fix use multiply for speed instead of pow
        qzms2ttemp = (120.0 - 78.0) / satrec.radiusearthkm
        qzms2t = qzms2ttemp * qzms2ttemp * qzms2ttemp * qzms2ttemp
        x2o3 = 2.0 / 3.0

        satrec.init = 'y'
        satrec.t = 0.0

        // sgp4fix remove satn as it is not needed in initl
        initl(
            satrec.xke, satrec.j2, satrec.ecco, epoch, satrec.inclo, satrec.no_kozai, satrec.operationmode,
            satrec, w,
        )
        satrec.a = (satrec.no_unkozai * satrec.tumin).pow(-2.0 / 3.0)
        satrec.alta = satrec.a * (1.0 + satrec.ecco) - 1.0
        satrec.altp = satrec.a * (1.0 - satrec.ecco) - 1.0
        satrec.error = 0

        // sgp4fix remove this check as it is unnecessary
        // the mrt check in sgp4 handles decaying satellite cases even if the starting
        // condition is below the surface of te earth
        //     if (rp < 1.0)
        //       {
        //         printf("# *** satn%d epoch elts sub-orbital ***\n", satn);
        //         satrec.error = 5;
        //       }

        if ((w.omeosq >= 0.0) || (satrec.no_unkozai >= 0.0)) {
            satrec.isimp = 0
            if (w.rp < (220.0 / satrec.radiusearthkm + 1.0))
                satrec.isimp = 1
            sfour = ss
            qzms24 = qzms2t
            perige = (w.rp - 1.0) * satrec.radiusearthkm

            /* - for perigees below 156 km, s and qoms2t are altered - */
            if (perige < 156.0) {
                sfour = perige - 78.0
                if (perige < 98.0)
                    sfour = 20.0
                // sgp4fix use multiply for speed instead of pow
                qzms24temp = (120.0 - sfour) / satrec.radiusearthkm
                qzms24 = qzms24temp * qzms24temp * qzms24temp * qzms24temp
                sfour = sfour / satrec.radiusearthkm + 1.0
            }
            pinvsq = 1.0 / w.posq

            tsi = 1.0 / (w.ao - sfour)
            satrec.eta = w.ao * satrec.ecco * tsi
            etasq = satrec.eta * satrec.eta
            eeta = satrec.ecco * satrec.eta
            psisq = abs(1.0 - etasq)
            coef = qzms24 * tsi.pow(4.0)
            coef1 = coef / psisq.pow(3.5)
            cc2 = coef1 * satrec.no_unkozai * (w.ao * (1.0 + 1.5 * etasq + eeta *
                (4.0 + etasq)) + 0.375 * satrec.j2 * tsi / psisq * satrec.con41 *
                (8.0 + 3.0 * etasq * (8.0 + etasq)))
            satrec.cc1 = satrec.bstar * cc2
            cc3 = 0.0
            if (satrec.ecco > 1.0e-4)
                cc3 = -2.0 * coef * tsi * satrec.j3oj2 * satrec.no_unkozai * w.sinio / satrec.ecco
            satrec.x1mth2 = 1.0 - w.cosio2
            satrec.cc4 = 2.0 * satrec.no_unkozai * coef1 * w.ao * w.omeosq *
                (satrec.eta * (2.0 + 0.5 * etasq) + satrec.ecco *
                (0.5 + 2.0 * etasq) - satrec.j2 * tsi / (w.ao * psisq) *
                (-3.0 * satrec.con41 * (1.0 - 2.0 * eeta + etasq *
                (1.5 - 0.5 * eeta)) + 0.75 * satrec.x1mth2 *
                (2.0 * etasq - eeta * (1.0 + etasq)) * cos(2.0 * satrec.argpo)))
            satrec.cc5 = 2.0 * coef1 * w.ao * w.omeosq * (1.0 + 2.75 *
                (etasq + eeta) + eeta * etasq)
            cosio4 = w.cosio2 * w.cosio2
            temp1 = 1.5 * satrec.j2 * pinvsq * satrec.no_unkozai
            temp2 = 0.5 * temp1 * satrec.j2 * pinvsq
            temp3 = -0.46875 * satrec.j4 * pinvsq * pinvsq * satrec.no_unkozai
            satrec.mdot = satrec.no_unkozai + 0.5 * temp1 * w.rteosq * satrec.con41 + 0.0625 *
                temp2 * w.rteosq * (13.0 - 78.0 * w.cosio2 + 137.0 * cosio4)
            satrec.argpdot = -0.5 * temp1 * w.con42 + 0.0625 * temp2 *
                (7.0 - 114.0 * w.cosio2 + 395.0 * cosio4) +
                temp3 * (3.0 - 36.0 * w.cosio2 + 49.0 * cosio4)
            xhdot1 = -temp1 * w.cosio
            satrec.nodedot = xhdot1 + (0.5 * temp2 * (4.0 - 19.0 * w.cosio2) +
                2.0 * temp3 * (3.0 - 7.0 * w.cosio2)) * w.cosio
            xpidot = satrec.argpdot + satrec.nodedot
            satrec.omgcof = satrec.bstar * cc3 * cos(satrec.argpo)
            satrec.xmcof = 0.0
            if (satrec.ecco > 1.0e-4)
                satrec.xmcof = -x2o3 * coef * satrec.bstar / eeta
            satrec.nodecf = 3.5 * w.omeosq * xhdot1 * satrec.cc1
            satrec.t2cof = 1.5 * satrec.cc1
            // sgp4fix for divide by zero with xinco = 180 deg
            if (abs(w.cosio + 1.0) > 1.5e-12)
                satrec.xlcof = -0.25 * satrec.j3oj2 * w.sinio * (3.0 + 5.0 * w.cosio) / (1.0 + w.cosio)
            else
                satrec.xlcof = -0.25 * satrec.j3oj2 * w.sinio * (3.0 + 5.0 * w.cosio) / temp4
            satrec.aycof = -0.5 * satrec.j3oj2 * w.sinio
            // sgp4fix use multiply for speed instead of pow
            delmotemp = 1.0 + satrec.eta * cos(satrec.mo)
            satrec.delmo = delmotemp * delmotemp * delmotemp
            satrec.sinmao = sin(satrec.mo)
            satrec.x7thm1 = 7.0 * w.cosio2 - 1.0

            /* --------------- deep space initialization ------------- */
            if ((2 * pi / satrec.no_unkozai) >= 225.0) {
                satrec.method = 'd'
                satrec.isimp = 1
                tc = 0.0
                w.inclm = satrec.inclo

                dscom(
                    epoch, satrec.ecco, satrec.argpo, tc, satrec.inclo, satrec.nodeo,
                    satrec.no_unkozai, satrec, w,
                )
                // port note: called with init == 'y', dpper changes none of its outputs
                // (the C++ call passes satrec.ecco, inclo, nodeo, argpo, mo by reference).
                val initScratch = Sgp4Scratch()
                initScratch.ep = satrec.ecco
                initScratch.xincp = satrec.inclo
                initScratch.nodep = satrec.nodeo
                initScratch.argpp = satrec.argpo
                initScratch.mp = satrec.mo
                dpper(satrec, satrec.t, satrec.init, initScratch, satrec.operationmode)
                satrec.ecco = initScratch.ep
                satrec.inclo = initScratch.xincp
                satrec.nodeo = initScratch.nodep
                satrec.argpo = initScratch.argpp
                satrec.mo = initScratch.mp

                w.argpm = 0.0
                w.nodem = 0.0
                w.mm = 0.0

                dsinit(satrec, w, tc, xpidot, w.eccsq)
            }

            /* ----------- set variables if not deep space ----------- */
            if (satrec.isimp != 1) {
                cc1sq = satrec.cc1 * satrec.cc1
                satrec.d2 = 4.0 * w.ao * tsi * cc1sq
                temp = satrec.d2 * tsi * satrec.cc1 / 3.0
                satrec.d3 = (17.0 * w.ao + sfour) * temp
                satrec.d4 = 0.5 * temp * w.ao * tsi * (221.0 * w.ao + 31.0 * sfour) *
                    satrec.cc1
                satrec.t3cof = satrec.d2 + 2.0 * cc1sq
                satrec.t4cof = 0.25 * (3.0 * satrec.d3 + satrec.cc1 *
                    (12.0 * satrec.d2 + 10.0 * cc1sq))
                satrec.t5cof = 0.2 * (3.0 * satrec.d4 +
                    12.0 * satrec.cc1 * satrec.d3 +
                    6.0 * satrec.d2 * satrec.d2 +
                    15.0 * cc1sq * (2.0 * satrec.d2 + cc1sq))
            }
        } // if omeosq = 0 ...

        /* finally propogate to zero epoch to initialize all others. */
        // sgp4fix take out check to let satellites process until they are actually below earth surface
        //       if(satrec.error == 0)
        // port note: the C++ sgp4(satrec, 0.0, r, v) call stores am, em, im, Om, om, mm, nm,
        // t and error in the record; this port's sgp4 does not write to the record, so the
        // same values are copied here from the scratch.
        val scratch = Sgp4Scratch()
        satrec.error = sgp4(satrec, 0.0, r, 0, v, 0, scratch, satrec)

        satrec.init = 'n'

        //#include "debug6.cpp"
        //sgp4fix return boolean. satrec.error contains any error codes
        return satrec.error
    }  // sgp4init

    /*-----------------------------------------------------------------------------
    *
    *                             procedure sgp4
    *
    *  this procedure is the sgp4 prediction model from space command. this is an
    *    updated and combined version of sgp4 and sdp4, which were originally
    *    published separately in spacetrack report #3. this version follows the
    *    methodology from the aiaa paper (2006) describing the history and
    *    development of the code.
    *
    *  author        : david vallado                  719-573-2600   28 jun 2005
    *
    *  inputs        :
    *    satrec	 - initialised structure from sgp4init() call.
    *    tsince	 - time since epoch (minutes)
    *
    *  outputs       :
    *    r           - position vector                     km
    *    v           - velocity                            km/sec
    *  return code - non-zero on error.
    *                   1 - mean elements, ecc >= 1.0 or ecc < -0.001 or a < 0.95 er
    *                   2 - mean motion less than 0.0
    *                   3 - pert elements, ecc < 0.0  or  ecc > 1.0
    *                   4 - semi-latus rectum < 0.0
    *                   5 - epoch elements are sub-orbital
    *                   6 - satellite has decayed
    *
    *  coupling      :
    *    getgravconst- no longer used. Variables are conatined within satrec
    *    dpper
    *    dpspace
    *
    *  references    :
    *    hoots, roehrich, norad spacetrack report #3 1980
    *    hoots, norad spacetrack report #6 1986
    *    hoots, schumacher and glover 2004
    *    vallado, crawford, hujsak, kelso  2006
    *
    *  port notes:
    *    - r is written to r[rOff .. rOff+2] (TEME, km) and, when [v] is not null, v to
    *      v[vOff .. vOff+2] (TEME, km/s); nothing is written when the code is not 0.
    *    - [satrec] is only read. [w] is needed for deep-space records (method 'd') and
    *      may be null for near-earth ones; a null [w] on a deep-space record allocates.
    *    - [store] is non-null only for the call that ends sgp4init: it receives the
    *      singly averaged elements (am ... nm) and t that the C++ code keeps in satrec.
    *    - error code 5 is listed above as in the C++ header; the 2021 source never
    *      raises it (its check in sgp4init is commented out, see there).
    ----------------------------------------------------------------------------*/
    fun sgp4(
        satrec: ElsetRec, tsince: Double,
        r: DoubleArray, rOff: Int, v: DoubleArray?, vOff: Int,
        w: Sgp4Scratch?, store: ElsetRec? = null,
    ): Int {
        val am: Double
        val axnl: Double
        val aynl: Double
        val betal: Double
        val cosim: Double
        val cnod: Double
        val cos2u: Double
        var coseo1 = 0.0
        val cosi: Double
        var cosip: Double
        val cosisq: Double
        val cossu: Double
        val cosu: Double
        val delm: Double
        val delomg: Double
        var em: Double
        val emsq: Double
        val ecose: Double
        val el2: Double
        var eo1: Double
        var ep: Double
        val esine: Double
        var argpm: Double
        var argpp: Double
        val argpdf: Double
        val pl: Double
        var mrt = 0.0
        val mvt: Double
        val rdotl: Double
        val rl: Double
        val rvdot: Double
        val rvdotl: Double
        val sinim: Double
        val sin2u: Double
        var sineo1 = 0.0
        val sini: Double
        var sinip: Double
        val sinsu: Double
        val sinu: Double
        val snod: Double
        var su: Double
        val t2: Double
        val t3: Double
        val t4: Double
        var tem5: Double
        var temp: Double
        val temp1: Double
        val temp2: Double
        var tempa: Double
        var tempe: Double
        var templ: Double
        val u: Double
        val ux: Double
        val uy: Double
        val uz: Double
        val vx: Double
        val vy: Double
        val vz: Double
        var inclm: Double
        var mm: Double
        var nm: Double
        var nodem: Double
        val xinc: Double
        var xincp: Double
        val xl: Double
        var xlm: Double
        var mp: Double
        val xmdf: Double
        val xmx: Double
        val xmy: Double
        val nodedf: Double
        val xnode: Double
        var nodep: Double
        val tc: Double
        val twopi: Double
        val x2o3: Double
        val vkmpersec: Double
        val delmtemp: Double
        var ktr: Int

        // port note: the record's t and the five coefficients the C++ code rewrites in
        // satrec on the deep-space path are locals here, so satrec is never written.
        val t: Double
        var aycof = satrec.aycof
        var xlcof = satrec.xlcof
        var con41 = satrec.con41
        var x1mth2 = satrec.x1mth2
        var x7thm1 = satrec.x7thm1

        /* ------------------ set mathematical constants --------------- */
        // sgp4fix divisor for divide by zero check on inclination
        // the old check used 1.0 + cos(pi-1.0e-9), but then compared it to
        // 1.5 e-12, so the threshold was changed to 1.5e-12 for consistency
        val temp4 = 1.5e-12
        twopi = 2.0 * pi
        x2o3 = 2.0 / 3.0
        // sgp4fix identify constants and allow alternate values
        // getgravconst( whichconst, tumin, mu, radiusearthkm, xke, j2, j3, j4, j3oj2 );
        vkmpersec = satrec.radiusearthkm * satrec.xke / 60.0

        /* --------------------- clear sgp4 error flag ----------------- */
        t = tsince
        if (store != null) store.t = tsince
        // satrec.error = 0;   (the error code is the return value)

        /* ------- update for secular gravity and atmospheric drag ----- */
        xmdf = satrec.mo + satrec.mdot * t
        argpdf = satrec.argpo + satrec.argpdot * t
        nodedf = satrec.nodeo + satrec.nodedot * t
        argpm = argpdf
        mm = xmdf
        t2 = t * t
        nodem = nodedf + satrec.nodecf * t2
        tempa = 1.0 - satrec.cc1 * t
        tempe = satrec.bstar * satrec.cc4 * t
        templ = satrec.t2cof * t2

        if (satrec.isimp != 1) {
            delomg = satrec.omgcof * t
            // sgp4fix use mutliply for speed instead of pow
            delmtemp = 1.0 + satrec.eta * cos(xmdf)
            delm = satrec.xmcof *
                (delmtemp * delmtemp * delmtemp -
                satrec.delmo)
            temp = delomg + delm
            mm = xmdf + temp
            argpm = argpdf - temp
            t3 = t2 * t
            t4 = t3 * t
            tempa = tempa - satrec.d2 * t2 - satrec.d3 * t3 -
                satrec.d4 * t4
            tempe = tempe + satrec.bstar * satrec.cc5 * (sin(mm) -
                satrec.sinmao)
            templ = templ + satrec.t3cof * t3 + t4 * (satrec.t4cof +
                t * satrec.t5cof)
        }

        nm = satrec.no_unkozai
        em = satrec.ecco
        inclm = satrec.inclo
        var ws: Sgp4Scratch? = w
        if (satrec.method == 'd') {
            if (ws == null) ws = Sgp4Scratch()
            // port note: restart the resonance integrator when the scratch last served
            // another record (the C++ code keeps atime, xli, xni in the record itself).
            if (ws.owner !== satrec) {
                ws.owner = satrec
                ws.atime = 0.0
                ws.xli = satrec.xli
                ws.xni = satrec.xni
            }
            tc = t
            ws.em = em
            ws.argpm = argpm
            ws.inclm = inclm
            ws.mm = mm
            ws.nodem = nodem
            ws.nm = nm
            dspace(satrec, t, tc, ws)
            em = ws.em
            argpm = ws.argpm
            inclm = ws.inclm
            mm = ws.mm
            nodem = ws.nodem
            nm = ws.nm
        } // if method = d

        if (nm <= 0.0) {
            //         printf("# error nm %f\n", nm);
            // satrec.error = 2;
            // sgp4fix add return
            return 2
        }
        am = (satrec.xke / nm).pow(x2o3) * tempa * tempa
        nm = satrec.xke / am.pow(1.5)
        em = em - tempe

        // fix tolerance for error recognition
        // sgp4fix am is fixed from the previous nm check
        if ((em >= 1.0) || (em < -0.001)/* || (am < 0.95)*/) {
            //         printf("# error em %f\n", em);
            // satrec.error = 1;
            // sgp4fix to return if there is an error in eccentricity
            return 1
        }
        // sgp4fix fix tolerance to avoid a divide by zero
        if (em < 1.0e-6)
            em = 1.0e-6
        mm = mm + satrec.no_unkozai * templ
        xlm = mm + argpm + nodem
        emsq = em * em
        temp = 1.0 - emsq

        nodem = nodem % twopi
        argpm = argpm % twopi
        xlm = xlm % twopi
        mm = (xlm - argpm - nodem) % twopi

        // sgp4fix recover singly averaged mean elements
        if (store != null) {
            store.am = am
            store.em = em
            store.im = inclm
            store.Om = nodem
            store.om = argpm
            store.mm = mm
            store.nm = nm
        }

        /* ----------------- compute extra mean quantities ------------- */
        sinim = sin(inclm)
        cosim = cos(inclm)

        /* -------------------- add lunar-solar periodics -------------- */
        ep = em
        xincp = inclm
        argpp = argpm
        nodep = nodem
        mp = mm
        sinip = sinim
        cosip = cosim
        if (satrec.method == 'd') {
            ws!!.ep = ep
            ws.xincp = xincp
            ws.nodep = nodep
            ws.argpp = argpp
            ws.mp = mp
            dpper(satrec, t, 'n', ws, satrec.operationmode)
            ep = ws.ep
            xincp = ws.xincp
            nodep = ws.nodep
            argpp = ws.argpp
            mp = ws.mp
            if (xincp < 0.0) {
                xincp = -xincp
                nodep = nodep + pi
                argpp = argpp - pi
            }
            if ((ep < 0.0) || (ep > 1.0)) {
                //            printf("# error ep %f\n", ep);
                // satrec.error = 3;
                // sgp4fix add return
                return 3
            }
        } // if method = d

        /* -------------------- long period periodics ------------------ */
        if (satrec.method == 'd') {
            sinip = sin(xincp)
            cosip = cos(xincp)
            aycof = -0.5 * satrec.j3oj2 * sinip
            // sgp4fix for divide by zero for xincp = 180 deg
            if (abs(cosip + 1.0) > 1.5e-12)
                xlcof = -0.25 * satrec.j3oj2 * sinip * (3.0 + 5.0 * cosip) / (1.0 + cosip)
            else
                xlcof = -0.25 * satrec.j3oj2 * sinip * (3.0 + 5.0 * cosip) / temp4
        }
        axnl = ep * cos(argpp)
        temp = 1.0 / (am * (1.0 - ep * ep))
        aynl = ep * sin(argpp) + temp * aycof
        xl = mp + argpp + nodep + temp * xlcof * axnl

        /* --------------------- solve kepler's equation --------------- */
        u = (xl - nodep) % twopi
        eo1 = u
        tem5 = 9999.9
        ktr = 1
        //   sgp4fix for kepler iteration
        //   the following iteration needs better limits on corrections
        while ((abs(tem5) >= 1.0e-12) && (ktr <= 10)) {
            sineo1 = sin(eo1)
            coseo1 = cos(eo1)
            tem5 = 1.0 - coseo1 * axnl - sineo1 * aynl
            tem5 = (u - aynl * coseo1 + axnl * sineo1 - eo1) / tem5
            if (abs(tem5) >= 0.95)
                tem5 = if (tem5 > 0.0) 0.95 else -0.95
            eo1 = eo1 + tem5
            ktr = ktr + 1
        }

        /* ------------- short period preliminary quantities ----------- */
        ecose = axnl * coseo1 + aynl * sineo1
        esine = axnl * sineo1 - aynl * coseo1
        el2 = axnl * axnl + aynl * aynl
        pl = am * (1.0 - el2)
        if (pl < 0.0) {
            //         printf("# error pl %f\n", pl);
            // satrec.error = 4;
            // sgp4fix add return
            return 4
        } else {
            rl = am * (1.0 - ecose)
            rdotl = sqrt(am) * esine / rl
            rvdotl = sqrt(pl) / rl
            betal = sqrt(1.0 - el2)
            temp = esine / (1.0 + betal)
            sinu = am / rl * (sineo1 - aynl - axnl * temp)
            cosu = am / rl * (coseo1 - axnl + aynl * temp)
            su = atan2(sinu, cosu)
            sin2u = (cosu + cosu) * sinu
            cos2u = 1.0 - 2.0 * sinu * sinu
            temp = 1.0 / pl
            temp1 = 0.5 * satrec.j2 * temp
            temp2 = temp1 * temp

            /* -------------- update for short period periodics ------------ */
            if (satrec.method == 'd') {
                cosisq = cosip * cosip
                con41 = 3.0 * cosisq - 1.0
                x1mth2 = 1.0 - cosisq
                x7thm1 = 7.0 * cosisq - 1.0
            }
            mrt = rl * (1.0 - 1.5 * temp2 * betal * con41) +
                0.5 * temp1 * x1mth2 * cos2u
            su = su - 0.25 * temp2 * x7thm1 * sin2u
            xnode = nodep + 1.5 * temp2 * cosip * sin2u
            xinc = xincp + 1.5 * temp2 * cosip * sinip * cos2u
            mvt = rdotl - nm * temp1 * x1mth2 * sin2u / satrec.xke
            rvdot = rvdotl + nm * temp1 * (x1mth2 * cos2u +
                1.5 * con41) / satrec.xke

            /* --------------------- orientation vectors ------------------- */
            sinsu = sin(su)
            cossu = cos(su)
            snod = sin(xnode)
            cnod = cos(xnode)
            sini = sin(xinc)
            cosi = cos(xinc)
            xmx = -snod * cosi
            xmy = cnod * cosi
            ux = xmx * sinsu + cnod * cossu
            uy = xmy * sinsu + snod * cossu
            uz = sini * sinsu
            vx = xmx * cossu - cnod * sinsu
            vy = xmy * cossu - snod * sinsu
            vz = sini * cossu

            // sgp4fix for decaying satellites
            // port note: tested before r and v are stored (the C++ code stores them first
            // and then returns false with error 6).
            if (mrt < 1.0) {
                //         printf("# decay condition %11.6f \n",mrt);
                // satrec.error = 6;
                return 6
            }

            /* --------- position and velocity (in km and km/sec) ---------- */
            r[rOff] = (mrt * ux) * satrec.radiusearthkm
            r[rOff + 1] = (mrt * uy) * satrec.radiusearthkm
            r[rOff + 2] = (mrt * uz) * satrec.radiusearthkm
            if (v != null) {
                v[vOff] = (mvt * ux + rvdot * vx) * vkmpersec
                v[vOff + 1] = (mvt * uy + rvdot * vy) * vkmpersec
                v[vOff + 2] = (mvt * uz + rvdot * vz) * vkmpersec
            }
        }  // if pl > 0

        //#include "debug7.cpp"
        return 0
    }  // sgp4

    /* -----------------------------------------------------------------------------
    *
    *                           function getgravconst
    *
    *  this function gets constants for the propagator. note that mu is identified to
    *    facilitiate comparisons with newer models. the common useage is wgs72.
    *
    *  author        : david vallado                  719-573-2600   21 jul 2006
    *
    *  inputs        :
    *    whichconst  - which set of constants to use  wgs72old, wgs72, wgs84
    *
    *  outputs       :
    *    tumin       - minutes in one time unit
    *    mu          - earth gravitational parameter
    *    radiusearthkm - radius of the earth in km
    *    xke         - reciprocal of tumin
    *    j2, j3, j4  - un-normalized zonal harmonic values
    *    j3oj2       - j3 divided by j2
    *
    *  references    :
    *    norad spacetrack report #3
    *    vallado, crawford, hujsak, kelso  2006
    *
    *  port note: the outputs are written to the fields of the same names in [satrec].
    --------------------------------------------------------------------------- */
    fun getgravconst(whichconst: GravConstType, satrec: ElsetRec) {
        when (whichconst) {
            // -- wgs-72 low precision str#3 constants --
            GravConstType.WGS72OLD -> {
                satrec.mus = 398600.79964        // in km3 / s2
                satrec.radiusearthkm = 6378.135     // km
                satrec.xke = 0.0743669161        // reciprocal of tumin
                satrec.tumin = 1.0 / satrec.xke
                satrec.j2 = 0.001082616
                satrec.j3 = -0.00000253881
                satrec.j4 = -0.00000165597
                satrec.j3oj2 = satrec.j3 / satrec.j2
            }
            // ------------ wgs-72 constants ------------
            GravConstType.WGS72 -> {
                satrec.mus = 398600.8            // in km3 / s2
                satrec.radiusearthkm = 6378.135     // km
                satrec.xke = 60.0 / sqrt(satrec.radiusearthkm * satrec.radiusearthkm * satrec.radiusearthkm / satrec.mus)
                satrec.tumin = 1.0 / satrec.xke
                satrec.j2 = 0.001082616
                satrec.j3 = -0.00000253881
                satrec.j4 = -0.00000165597
                satrec.j3oj2 = satrec.j3 / satrec.j2
            }
            GravConstType.WGS84 -> {
                // ------------ wgs-84 constants ------------
                satrec.mus = 398600.5            // in km3 / s2
                satrec.radiusearthkm = 6378.137     // km
                satrec.xke = 60.0 / sqrt(satrec.radiusearthkm * satrec.radiusearthkm * satrec.radiusearthkm / satrec.mus)
                satrec.tumin = 1.0 / satrec.xke
                satrec.j2 = 0.00108262998905
                satrec.j3 = -0.00000253215306
                satrec.j4 = -0.00000161098761
                satrec.j3oj2 = satrec.j3 / satrec.j2
            }
        }
    }   // getgravconst

    /* -----------------------------------------------------------------------------
    *
    *                           function gstime_SGP4
    *
    *  this function finds the greenwich sidereal time.
    *
    *  author        : david vallado                  719-573-2600    1 mar 2001
    *
    *  inputs          description                    range / units
    *    jdut1       - julian date in ut1             days from 4713 bc
    *
    *  outputs       :
    *    gstime      - greenwich sidereal time        0 to 2pi rad
    *
    *  locals        :
    *    temp        - temporary variable for doubles   rad
    *    tut1        - julian centuries from the
    *                  jan 1, 2000 12 h epoch (ut1)
    *
    *  references    :
    *    vallado       2013, 187, eq 3-45
    * --------------------------------------------------------------------------- */
    fun gstime_SGP4(jdut1: Double): Double {
        val twopi = 2.0 * pi
        val deg2rad = pi / 180.0
        var temp: Double
        val tut1: Double

        tut1 = (jdut1 - 2451545.0) / 36525.0
        temp = -6.2e-6 * tut1 * tut1 * tut1 + 0.093104 * tut1 * tut1 +
            (876600.0 * 3600 + 8640184.812866) * tut1 + 67310.54841  // sec
        temp = (temp * deg2rad / 240.0) % twopi //360/86400 = 1/240, to deg, to rad

        // ------------------------ check quadrants ---------------------
        if (temp < 0.0)
            temp += twopi

        return temp
    }  // gstime

    /* -----------------------------------------------------------------------------
    *
    *                           procedure jday_SGP4
    *
    *  this procedure finds the julian date given the year, month, day, and time.
    *    the julian date is defined by each elapsed day since noon, jan 1, 4713 bc.
    *
    *  algorithm     : calculate the answer in one step for efficiency
    *
    *  author        : david vallado                  719-573-2600    1 mar 2001
    *
    *  inputs          description                    range / units
    *    year        - year                           1900 .. 2100
    *    mon         - month                          1 .. 12
    *    day         - day                            1 .. 28,29,30,31
    *    hr          - universal time hour            0 .. 23
    *    min         - universal time min             0 .. 59
    *    sec         - universal time sec             0.0 .. 59.999
    *
    *  outputs       :
    *    jd          - julian date                    days from 4713 bc
    *    jdfrac      - julian date fraction into day  days from 4713 bc
    *
    *  references    :
    *    vallado       2013, 183, alg 14, ex 3-4
    *
    *  port note: returns jd in out[0] and jdFrac in out[1].
    * --------------------------------------------------------------------------- */
    fun jday_SGP4(year: Int, mon: Int, day: Int, hr: Int, minute: Int, sec: Double, out: DoubleArray) {
        var jd: Double
        var jdFrac: Double
        jd = 367.0 * year -
            floor((7 * (year + floor((mon + 9) / 12.0))) * 0.25) +
            floor(275 * mon / 9.0) +
            day + 1721013.5  // use - 678987.0 to go to mjd directly
        jdFrac = (sec + minute * 60.0 + hr * 3600.0) / 86400.0

        // check that the day and fractional day are correct
        if (abs(jdFrac) > 1.0) {
            val dtt = floor(jdFrac)
            jd = jd + dtt
            jdFrac = jdFrac - dtt
        }

        // - 0.5*sgn(100.0*year + mon - 190002.5) + 0.5;
        out[0] = jd
        out[1] = jdFrac
    }  // jday

    /** Month, day, hour, minute and seconds, as the C++ reference parameters of the same names. */
    class Mdhms {
        @JvmField var year = 0
        @JvmField var mon = 0
        @JvmField var day = 0
        @JvmField var hr = 0
        @JvmField var minute = 0
        @JvmField var sec = 0.0
    }

    /* -----------------------------------------------------------------------------
    *
    *                           procedure days2mdhms_SGP4
    *
    *  this procedure converts the day of the year, days, to the equivalent month
    *    day, hour, minute and second.
    *
    *  algorithm     : set up array for the number of days per month
    *                  find leap year - use 1900 because 2000 is a leap year
    *                  loop through a temp value while the value is < the days
    *                  perform int conversions to the correct day and month
    *                  convert remainder into h m s using type conversions
    *
    *  author        : david vallado                  719-573-2600    1 mar 2001
    *
    *  inputs          description                    range / units
    *    year        - year                           1900 .. 2100
    *    days        - julian day of the year         1.0  .. 366.0
    *
    *  outputs       :
    *    mon         - month                          1 .. 12
    *    day         - day                            1 .. 28,29,30,31
    *    hr          - hour                           0 .. 23
    *    min         - minute                         0 .. 59
    *    sec         - second                         0.0 .. 59.999
    * --------------------------------------------------------------------------- */
    fun days2mdhms_SGP4(year: Int, days: Double, out: Mdhms) {
        var i: Int
        var inttemp: Int
        val dayofyr: Int
        var temp: Double
        val lmonth = intArrayOf(0, 31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)

        dayofyr = floor(days).toInt()
        /* ----------------- find month and day of month ---------------- */
        if ((year % 4) == 0)
            lmonth[2] = 29

        i = 1
        inttemp = 0
        while ((dayofyr > inttemp + lmonth[i]) && (i < 12)) {
            inttemp = inttemp + lmonth[i]
            i++
        }
        out.mon = i
        out.day = dayofyr - inttemp

        /* ----------------- find hours minutes and seconds ------------- */
        temp = (days - dayofyr) * 24.0
        out.hr = floor(temp).toInt()
        temp = (temp - out.hr) * 60.0
        out.minute = floor(temp).toInt()
        out.sec = (temp - out.minute) * 60.0
    }  // days2mdhms

    /* -----------------------------------------------------------------------------
    *
    *                           procedure invjday_SGP4
    *
    *  this procedure finds the year, month, day, hour, minute and second
    *  given the julian date. tu can be ut1, tdt, tdb, etc.
    *
    *  algorithm     : set up starting values
    *                  find leap year - use 1900 because 2000 is a leap year
    *                  find the elapsed days through the year in a loop
    *                  call routine to find each individual value
    *
    *  author        : david vallado                  719-573-2600    1 mar 2001
    *
    *  inputs          description                    range / units
    *    jd          - julian date                    days from 4713 bc
    *    jdfrac      - julian date fraction into day  days from 4713 bc
    *
    *  outputs       :
    *    year        - year                           1900 .. 2100
    *    mon         - month                          1 .. 12
    *    day         - day                            1 .. 28,29,30,31
    *    hr          - hour                           0 .. 23
    *    min         - minute                         0 .. 59
    *    sec         - second                         0.0 .. 59.999
    *
    *  coupling      :
    *    days2mdhms  - finds month, day, hour, minute and second given days and year
    *
    *  references    :
    *    vallado       2013, 203, alg 22, ex 3-13
    * --------------------------------------------------------------------------- */
    fun invjday_SGP4(jdIn: Double, jdfracIn: Double, out: Mdhms) {
        var jd = jdIn
        var jdfrac = jdfracIn
        var leapyrs: Int
        val dt: Double
        var days: Double
        val tu: Double
        val temp: Double

        // check jdfrac for multiple days
        if (abs(jdfrac) >= 1.0) {
            jd = jd + floor(jdfrac)
            jdfrac = jdfrac - floor(jdfrac)
        }

        // check for fraction of a day included in the jd
        dt = jd - floor(jd) - 0.5
        if (abs(dt) > 0.00000001) {
            jd = jd - dt
            jdfrac = jdfrac + dt
        }

        /* --------------- find year and days of the year --------------- */
        temp = jd - 2415019.5
        tu = temp / 365.25
        out.year = 1900 + floor(tu).toInt()
        leapyrs = floor((out.year - 1901) * 0.25).toInt()

        days = floor(temp - ((out.year - 1900) * 365.0 + leapyrs))

        /* ------------ check for case of beginning of a year ----------- */
        if (days + jdfrac < 1.0) {
            out.year = out.year - 1
            leapyrs = floor((out.year - 1901) * 0.25).toInt()
            days = floor(temp - ((out.year - 1900) * 365.0 + leapyrs))
        }

        /* ----------------- find remaining data  ------------------------- */
        days2mdhms_SGP4(out.year, days + jdfrac, out)
    }  // invjday
}
