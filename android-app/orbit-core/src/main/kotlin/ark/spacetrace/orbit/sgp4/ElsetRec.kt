/*
 * Kotlin port of the "elsetrec" structure of the official SGP4 reference implementation.
 *
 * Source: David A. Vallado, Paul Crawford, Richard Hujsak, T. S. Kelso, "Revisiting Spacetrack
 * Report #3", AIAA 2006-6753, AIAA/AAS Astrodynamics Specialist Conference, Keystone CO, 2006,
 * companion code SGP4.h / SGP4.cpp ("SGP4 Version 2020-07-13", file dated 2021-09-21) as
 * distributed by CelesTrak: https://celestrak.org/publications/AIAA/2006-6753/
 * The code's FAQ states that there is no licence associated with the code and that it may be used
 * for any purpose; it asks that the paper be cited, which this header and docs/science.md do.
 */
package ark.spacetrace.orbit.sgp4

/** Gravity model selector, as `gravconsttype` in SGP4.h. The app uses [WGS72] only. */
internal enum class GravConstType { WGS72OLD, WGS72, WGS84 }

/**
 * All SGP4 working values of one element set, with Vallado's field names (`elsetrec` in SGP4.h).
 *
 * The record is written by [Sgp4Funcs.sgp4init] only. Unlike the C++ original, [Sgp4Funcs.sgp4]
 * never writes to it, so one initialised record can be read by several threads at once; the few
 * values the C++ code keeps in the record between calls live in an [Sgp4Scratch] instead.
 *
 * Units are those of the reference code: radians, minutes, Earth radii (`radiusearthkm`) and
 * radians per minute, unless a name says otherwise.
 */
internal class ElsetRec {
    /**
     * Catalogue number. A `Long`, because OMM NORAD_CAT_ID has up to nine digits; the C++ record
     * keeps a `char[6]`. The number never takes part in the mathematics.
     */
    @JvmField var satnum: Long = 0L
    @JvmField var error: Int = 0
    @JvmField var operationmode: Char = 'a'
    @JvmField var init: Char = 'n'
    @JvmField var method: Char = 'n'

    /* Near Earth */
    @JvmField var isimp: Int = 0
    @JvmField var aycof = 0.0
    @JvmField var con41 = 0.0
    @JvmField var cc1 = 0.0
    @JvmField var cc4 = 0.0
    @JvmField var cc5 = 0.0
    @JvmField var d2 = 0.0
    @JvmField var d3 = 0.0
    @JvmField var d4 = 0.0
    @JvmField var delmo = 0.0
    @JvmField var eta = 0.0
    @JvmField var argpdot = 0.0
    @JvmField var omgcof = 0.0
    @JvmField var sinmao = 0.0
    @JvmField var t = 0.0
    @JvmField var t2cof = 0.0
    @JvmField var t3cof = 0.0
    @JvmField var t4cof = 0.0
    @JvmField var t5cof = 0.0
    @JvmField var x1mth2 = 0.0
    @JvmField var x7thm1 = 0.0
    @JvmField var mdot = 0.0
    @JvmField var nodedot = 0.0
    @JvmField var xlcof = 0.0
    @JvmField var xmcof = 0.0
    @JvmField var nodecf = 0.0

    /* Deep Space */
    @JvmField var irez: Int = 0
    @JvmField var d2201 = 0.0
    @JvmField var d2211 = 0.0
    @JvmField var d3210 = 0.0
    @JvmField var d3222 = 0.0
    @JvmField var d4410 = 0.0
    @JvmField var d4422 = 0.0
    @JvmField var d5220 = 0.0
    @JvmField var d5232 = 0.0
    @JvmField var d5421 = 0.0
    @JvmField var d5433 = 0.0
    @JvmField var dedt = 0.0
    @JvmField var del1 = 0.0
    @JvmField var del2 = 0.0
    @JvmField var del3 = 0.0
    @JvmField var didt = 0.0
    @JvmField var dmdt = 0.0
    @JvmField var dnodt = 0.0
    @JvmField var domdt = 0.0
    @JvmField var e3 = 0.0
    @JvmField var ee2 = 0.0
    @JvmField var peo = 0.0
    @JvmField var pgho = 0.0
    @JvmField var pho = 0.0
    @JvmField var pinco = 0.0
    @JvmField var plo = 0.0
    @JvmField var se2 = 0.0
    @JvmField var se3 = 0.0
    @JvmField var sgh2 = 0.0
    @JvmField var sgh3 = 0.0
    @JvmField var sgh4 = 0.0
    @JvmField var sh2 = 0.0
    @JvmField var sh3 = 0.0
    @JvmField var si2 = 0.0
    @JvmField var si3 = 0.0
    @JvmField var sl2 = 0.0
    @JvmField var sl3 = 0.0
    @JvmField var sl4 = 0.0
    @JvmField var gsto = 0.0
    @JvmField var xfact = 0.0
    @JvmField var xgh2 = 0.0
    @JvmField var xgh3 = 0.0
    @JvmField var xgh4 = 0.0
    @JvmField var xh2 = 0.0
    @JvmField var xh3 = 0.0
    @JvmField var xi2 = 0.0
    @JvmField var xi3 = 0.0
    @JvmField var xl2 = 0.0
    @JvmField var xl3 = 0.0
    @JvmField var xl4 = 0.0
    @JvmField var xlamo = 0.0
    @JvmField var zmol = 0.0
    @JvmField var zmos = 0.0
    @JvmField var atime = 0.0
    @JvmField var xli = 0.0
    @JvmField var xni = 0.0

    @JvmField var a = 0.0
    @JvmField var altp = 0.0
    @JvmField var alta = 0.0
    @JvmField var epochdays = 0.0
    @JvmField var jdsatepoch = 0.0
    @JvmField var jdsatepochF = 0.0
    @JvmField var nddot = 0.0
    @JvmField var ndot = 0.0
    @JvmField var bstar = 0.0
    @JvmField var inclo = 0.0
    @JvmField var nodeo = 0.0
    @JvmField var ecco = 0.0
    @JvmField var argpo = 0.0
    @JvmField var mo = 0.0
    @JvmField var no_kozai = 0.0

    // sgp4fix add unkozai'd variable
    @JvmField var no_unkozai = 0.0

    // sgp4fix add singly averaged variables. Written by the sgp4(0.0) call at the end of
    // sgp4init only (values at epoch); the C++ code rewrites them on every sgp4 call.
    @JvmField var am = 0.0
    @JvmField var em = 0.0
    @JvmField var im = 0.0
    @JvmField var Om = 0.0
    @JvmField var om = 0.0
    @JvmField var mm = 0.0
    @JvmField var nm = 0.0

    // sgp4fix add constant parameters to eliminate mutliple calls during execution
    @JvmField var tumin = 0.0
    @JvmField var mus = 0.0
    @JvmField var radiusearthkm = 0.0
    @JvmField var xke = 0.0
    @JvmField var j2 = 0.0
    @JvmField var j3 = 0.0
    @JvmField var j4 = 0.0
    @JvmField var j3oj2 = 0.0
}

/**
 * Per-caller working storage for [Sgp4Funcs.sgp4] on deep-space (SDP4) objects.
 *
 * It holds what the C++ code passes by reference between `sgp4`, `dspace` and `dpper`, and the
 * state of the resonance integrator (`atime`, `xli`, `xni`), which the C++ code keeps inside the
 * satellite record. Keeping them here is what makes a propagator safe to share between threads.
 *
 * A scratch is NOT thread-safe: use one per thread. It may be reused for any number of
 * propagators; the integrator state is restarted from the epoch whenever the propagator changes,
 * which yields bit-identical results to continuing (the integrator takes fixed 720-minute steps
 * from the epoch either way).
 */
class Sgp4Scratch {
    // dspace in/out
    @JvmField internal var em = 0.0
    @JvmField internal var argpm = 0.0
    @JvmField internal var inclm = 0.0
    @JvmField internal var mm = 0.0
    @JvmField internal var nodem = 0.0
    @JvmField internal var dndt = 0.0
    @JvmField internal var nm = 0.0

    // dpper in/out
    @JvmField internal var ep = 0.0
    @JvmField internal var xincp = 0.0
    @JvmField internal var nodep = 0.0
    @JvmField internal var argpp = 0.0
    @JvmField internal var mp = 0.0

    // resonance integrator state (satrec.atime, satrec.xli, satrec.xni in the C++ code)
    @JvmField internal var owner: Any? = null
    @JvmField internal var atime = 0.0
    @JvmField internal var xli = 0.0
    @JvmField internal var xni = 0.0
}
