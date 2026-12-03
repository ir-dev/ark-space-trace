package ark.spacetrace.orbit.sgp4

import ark.spacetrace.orbit.TestSupport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.max

/**
 * Official verification of the SGP4 port: every case of SGP4-VER.TLE (AIAA 2006-6753), run with the
 * loop of TestSGP4.cpp, compared with
 *  (1) the STK ".e" ephemeris files shipped with the reference code (8 decimals of km), and
 *  (2) the reference C++ itself, compiled locally and printed at full double precision together
 *      with its error codes (reference/cpp_driver/sgp4_ver_driver.cpp).
 */
class Sgp4VerificationTest {

    private class Row(val tsince: Double, val error: Int, val rv: DoubleArray?)

    /** One case run exactly as TestSGP4.cpp does: the epoch call, then start..stop by delta until an error. */
    private class Run(val case: TleCase, val epoch: Row, val steps: List<Row>)

    private fun runCase(c: TleCase, freshScratchEveryCall: Boolean = false): Run {
        var scratch = Sgp4Scratch()
        val ro = DoubleArray(3)
        val vo = DoubleArray(3)
        fun call(t: Double): Row {
            if (freshScratchEveryCall) scratch = Sgp4Scratch()
            val err = Sgp4Funcs.sgp4(c.satrec, t, ro, 0, vo, 0, scratch)
            return Row(t, err, if (err == 0) doubleArrayOf(ro[0], ro[1], ro[2], vo[0], vo[1], vo[2]) else null)
        }
        // call the propagator to get the initial state vector value
        val epoch = call(0.0)
        var error = epoch.error
        val steps = ArrayList<Row>()
        var tsince = c.startmfe
        // check so the first value isn't written twice
        if (abs(tsince) > 1.0e-8)
            tsince = tsince - c.deltamin
        // ----------------- loop to perform the propagation ----------------
        while ((tsince < c.stopmfe) && (error == 0)) {
            tsince = tsince + c.deltamin
            if (tsince > c.stopmfe)
                tsince = c.stopmfe
            val row = call(tsince)
            error = row.error
            steps.add(row)
        }
        return Run(c, epoch, steps)
    }

    private fun kotlinRuns(opsmode: Char, fresh: Boolean = false): List<Run> =
        Twoline2rv.readVerificationFile(TestSupport.resourceText("sgp4-ver/SGP4-VER.TLE"), opsmode).map { runCase(it, fresh) }

    private class CppCase(val init: List<String>, var epoch: Row? = null, val steps: ArrayList<Row> = ArrayList())

    private fun cppRuns(resource: String): List<CppCase> {
        val cases = ArrayList<CppCase>()
        for (line in TestSupport.resourceLines(resource)) {
            if (line.isBlank() || line.startsWith("#")) continue
            val c = line.split(',')
            when (c[0]) {
                "INIT" -> cases.add(CppCase(c))
                "EPOCH", "STEP" -> {
                    val err = c[4].toInt()
                    // TestSGP4.cpp prints stale vectors after a failed epoch call; they are not a result
                    val rv = if (err == 0) DoubleArray(6) { c[5 + it].toDouble() } else null
                    val row = Row(c[3].toDouble(), err, rv)
                    if (c[0] == "EPOCH") cases.last().epoch = row else cases.last().steps.add(row)
                }
            }
        }
        return cases
    }

    private class MaxDiff {
        var pos = 0.0
        var vel = 0.0
        var where = ""
        var rows = 0
        fun add(a: DoubleArray, b: DoubleArray, label: String) {
            rows++
            for (k in 0..2) {
                val d = abs(a[k] - b[k])
                if (d > pos) {
                    pos = d
                    where = label
                }
                vel = max(vel, abs(a[k + 3] - b[k + 3]))
            }
        }
    }

    /** [all]: every row; [nearEpoch]: rows within 10 days of the element epoch (all cases except the 3.5-year run). */
    private class CppComparison(val all: MaxDiff, val nearEpoch: MaxDiff)

    private fun compareWithCpp(opsmode: Char, resource: String, section: String): CppComparison {
        val kotlin = kotlinRuns(opsmode)
        val cpp = cppRuns(resource)
        assertEquals("number of verification cases", cpp.size, kotlin.size)
        assertEquals(33, kotlin.size)
        val diff = MaxDiff()
        val near = MaxDiff()
        var errorRows = 0
        for ((index, k) in kotlin.withIndex()) {
            val c = cpp[index]
            val label = "case ${index + 1} sat ${k.case.satnumText}"
            // ---- initialisation: parsing, epoch, un-Kozai'd mean motion, GMST, branch flags ----
            assertEquals(label, c.init[2], k.case.satnumText)
            assertEquals("$label method", c.init[3], k.case.satrec.method.toString())
            assertEquals("$label irez", c.init[4].toInt(), k.case.satrec.irez)
            assertEquals("$label isimp", c.init[5].toInt(), k.case.satrec.isimp)
            assertEquals("$label epoch1950", c.init[6].toDouble(), k.case.epoch1950, 0.0)
            assertEquals("$label no_unkozai", c.init[7].toDouble(), k.case.satrec.no_unkozai, 1.0e-17)
            assertEquals("$label gsto", c.init[8].toDouble(), k.case.satrec.gsto, 1.0e-12)
            assertEquals("$label jdsatepoch", c.init[9].toDouble(), k.case.satrec.jdsatepoch, 0.0)
            assertEquals("$label jdsatepochF", c.init[10].toDouble(), k.case.satrec.jdsatepochF, 0.0)
            assertEquals("$label startmfe", c.init[11].toDouble(), k.case.startmfe, 0.0)
            assertEquals("$label stopmfe", c.init[12].toDouble(), k.case.stopmfe, 0.0)
            assertEquals("$label deltamin", c.init[13].toDouble(), k.case.deltamin, 0.0)
            // ---- epoch call ----
            assertEquals("$label epoch error code", c.epoch!!.error, k.epoch.error)
            assertEquals("$label sgp4init return code", c.epoch!!.error, k.case.initError)
            if (k.epoch.error == 0) diff.add(k.epoch.rv!!, c.epoch!!.rv!!, "$label t=0") else errorRows++
            // ---- steps: same times, same error codes, same place where the loop stops ----
            assertEquals("$label number of steps", c.steps.size, k.steps.size)
            for ((j, ks) in k.steps.withIndex()) {
                val cs = c.steps[j]
                assertEquals("$label step $j time", cs.tsince, ks.tsince, 0.0)
                assertEquals("$label t=${ks.tsince} error code", cs.error, ks.error)
                if (ks.error == 0) {
                    diff.add(ks.rv!!, cs.rv!!, "$label t=${ks.tsince}")
                    if (abs(ks.tsince) <= 14400.0) near.add(ks.rv, cs.rv, "$label t=${ks.tsince}")
                } else {
                    errorRows++
                }
            }
        }
        TestSupport.report(
            section,
            "opsmode '$opsmode': ${kotlin.size} cases, ${diff.rows} state rows + $errorRows error rows identical in time and code; " +
                "max |dr| = ${"%.3e".format(diff.pos)} km (${diff.where}), max |dv| = ${"%.3e".format(diff.vel)} km/s; " +
                "within 10 days of epoch (${near.rows} rows): max |dr| = ${"%.3e".format(near.pos)} km (${near.where}), " +
                "max |dv| = ${"%.3e".format(near.vel)} km/s",
        )
        return CppComparison(diff, near)
    }

    @Test
    fun allVerificationCasesMatchReferenceCppAtFullPrecision_opsmodeA() {
        val cmp = compareWithCpp('a', "sgp4-ver/cpp_full_precision.csv", "sgp4-vs-cpp")
        assertTrue("position vs C++: ${cmp.all.pos} km at ${cmp.all.where}", cmp.all.pos <= CPP_POSITION_TOLERANCE_KM)
        assertTrue("velocity vs C++: ${cmp.all.vel} km/s", cmp.all.vel <= CPP_VELOCITY_TOLERANCE_KM_S)
        assertTrue("position vs C++ near epoch: ${cmp.nearEpoch.pos} km at ${cmp.nearEpoch.where}", cmp.nearEpoch.pos <= CPP_NEAR_EPOCH_POSITION_TOLERANCE_KM)
        assertTrue("velocity vs C++ near epoch: ${cmp.nearEpoch.vel} km/s", cmp.nearEpoch.vel <= CPP_NEAR_EPOCH_VELOCITY_TOLERANCE_KM_S)
    }

    @Test
    fun allVerificationCasesMatchReferenceCppAtFullPrecision_opsmodeI() {
        val cmp = compareWithCpp('i', "sgp4-ver/cpp_full_precision_opsmode_i.csv", "sgp4-vs-cpp")
        assertTrue("position vs C++: ${cmp.all.pos} km at ${cmp.all.where}", cmp.all.pos <= CPP_POSITION_TOLERANCE_KM)
        assertTrue("velocity vs C++: ${cmp.all.vel} km/s", cmp.all.vel <= CPP_VELOCITY_TOLERANCE_KM_S)
        assertTrue("position vs C++ near epoch: ${cmp.nearEpoch.pos} km at ${cmp.nearEpoch.where}", cmp.nearEpoch.pos <= CPP_NEAR_EPOCH_POSITION_TOLERANCE_KM)
        assertTrue("velocity vs C++ near epoch: ${cmp.nearEpoch.vel} km/s", cmp.nearEpoch.vel <= CPP_NEAR_EPOCH_VELOCITY_TOLERANCE_KM_S)
    }

    @Test
    fun errorCasesBehaveAsTheCppTestDriver() {
        val runs = kotlinRuns('a')
        fun last(caseIndex: Int) = runs[caseIndex - 1].let { it.steps.lastOrNull() ?: it.epoch }
        // (case number in file order, satnum, time of the failing call [min], error code) from the C++ run
        val expected = listOf(
            listOf(12, "22312", 494.20286720000001, 1),  // mean eccentricity out of range while decaying
            listOf(23, "28350", 1560.0, 1),
            listOf(26, "28872", 55.0, 6),                // sub-orbital case, decays within the hour
            listOf(27, "29141", 440.0, 6),               // last stage of decay
            listOf(30, "33333", 25.0, 4),                // "check error code 4": semi-latus rectum < 0
            listOf(31, "33334", 0.0, 3),                 // fails at the epoch call itself: perturbed elements
            listOf(33, "20413", 1844345.0, 6),           // far past epoch: decayed
        )
        for (e in expected) {
            val idx = e[0] as Int
            val run = runs[idx - 1]
            assertEquals(e[1], run.case.satnumText)
            val row = last(idx)
            assertEquals("case $idx failing time", e[2] as Double, row.tsince, 0.0)
            assertEquals("case $idx error code", e[3] as Int, row.error)
            assertTrue("no state is returned with an error", row.rv == null)
        }
        // every other case runs to its stop time without an error
        val failing = expected.map { it[0] as Int }.toSet()
        for ((i, run) in runs.withIndex()) {
            if ((i + 1) in failing) continue
            assertEquals("case ${i + 1} epoch", 0, run.epoch.error)
            assertTrue("case ${i + 1} steps", run.steps.all { it.error == 0 })
            assertEquals("case ${i + 1} reaches stop time", run.case.stopmfe, run.steps.last().tsince, 0.0)
        }
        // sat 33334: the reference driver stops after the failed epoch call and takes no step
        assertEquals(0, runs[30].steps.size)
    }

    private class ERow(val seconds: Double, val rv: DoubleArray)

    private fun readEFile(satnum: String): Pair<String, List<ERow>> {
        val lines = TestSupport.resourceLines("sgp4-ver/$satnum.e")
        val scenarioEpoch = lines.first { it.startsWith("ScenarioEpoch") }.removePrefix("ScenarioEpoch").trim()
        val rows = ArrayList<ERow>()
        var inData = false
        for (line in lines) {
            val t = line.trim()
            if (t.startsWith("EphemerisTimePosVel")) {
                inData = true
                continue
            }
            if (!inData || t.isEmpty()) continue
            if (t.startsWith("END")) break
            val c = t.split(Regex("\\s+"))
            assertEquals("$satnum.e row '$t'", 7, c.size)
            rows.add(ERow(c[0].toDouble(), DoubleArray(6) { c[1 + it].toDouble() }))
        }
        return Pair(scenarioEpoch, rows)
    }

    @Test
    fun allVerificationCasesMatchOfficialEphemerisFiles() {
        val runs = kotlinRuns('a')
        // 20413 appears twice in SGP4-VER.TLE; the driver overwrote 20413.e, so the file holds the last run
        val lastRunOfSat = HashMap<String, Int>()
        for ((i, r) in runs.withIndex()) lastRunOfSat[r.case.satnumText] = i
        assertEquals("distinct satellites = number of .e files", 32, lastRunOfSat.size)
        val diff = MaxDiff()
        var previousLastRow: DoubleArray? = null
        val previousRowBySat = HashMap<Int, DoubleArray?>()
        // remember, for each run, the last good state of the run before it (what a failed epoch call leaves in ro/vo)
        var carry: DoubleArray? = null
        for ((i, r) in runs.withIndex()) {
            previousRowBySat[i] = carry
            val good = (listOf(r.epoch) + r.steps).filter { it.error == 0 }
            if (good.isNotEmpty()) carry = good.last().rv
        }
        for ((sat, i) in lastRunOfSat.entries.sortedBy { it.value }) {
            val run = runs[i]
            val (_, rows) = readEFile(sat)
            val label = "sat $sat"
            val goodSteps = run.steps.filter { it.error == 0 }
            assertEquals("$label: number of ephemeris rows after the epoch row", goodSteps.size, rows.size - 1)
            // first row: time in minutes (0), the epoch call
            assertEquals(0.0, rows[0].seconds, 0.0)
            if (run.epoch.error == 0) {
                diff.add(run.epoch.rv!!, rows[0].rv, "$label t=0")
            } else {
                // the C++ driver printed the vectors left over from the previous object: check that is what the file holds
                val stale = previousRowBySat[i]!!
                for (k in 0..5) assertEquals("$label stale epoch row", stale[k], rows[0].rv[k], if (k < 3) 1.0e-7 else 1.0e-8)
            }
            for ((j, s) in goodSteps.withIndex()) {
                val e = rows[j + 1]
                // the file gives tsince*60 with 6 decimals
                assertEquals("$label row $j time [s]", s.tsince * 60.0, e.seconds, 1.0e-6)
                diff.add(s.rv!!, e.rv, "$label t=${s.tsince}")
            }
            previousLastRow = rows.last().rv
        }
        assertTrue(previousLastRow != null)
        TestSupport.report(
            "sgp4-vs-e-files",
            "32 official .e files, ${diff.rows} rows: max |dr| = ${"%.3e".format(diff.pos)} km (${diff.where}), " +
                "max |dv| = ${"%.3e".format(diff.vel)} km/s (files are printed to 1e-8 km and 1e-9 km/s)",
        )
        assertTrue("position vs .e files: ${diff.pos} km at ${diff.where}", diff.pos <= E_FILE_POSITION_TOLERANCE_KM)
        assertTrue("velocity vs .e files: ${diff.vel} km/s", diff.vel <= E_FILE_VELOCITY_TOLERANCE_KM_S)
    }

    @Test
    fun wgs72IsNotInterchangeableWithWgs84InsideSgp4() {
        // Measures what docs/science.md states: GP elements are fitted with WGS-72 constants, and running
        // SGP4 on WGS-84 constants instead moves the answer. (The app never does this; the number shows why.)
        fun init(e: ark.spacetrace.orbit.GpElements, g: GravConstType): ElsetRec {
            val rec = ElsetRec()
            val xpdotp = 1440.0 / (2.0 * Math.PI)
            val code = Sgp4Funcs.sgp4init(
                g, 'a', e.catalogId, ark.spacetrace.orbit.Sgp4Propagator.epochDaysSince1950(e.epoch), e.bstar, 0.0, 0.0, e.eccentricity,
                Math.toRadians(e.argOfPericenterDeg), Math.toRadians(e.inclinationDeg), Math.toRadians(e.meanAnomalyDeg),
                e.meanMotionRevPerDay / xpdotp, Math.toRadians(e.raanDeg), rec,
            )
            assertEquals(0, code)
            return rec
        }
        val a = DoubleArray(3)
        val b = DoubleArray(3)
        val line = StringBuilder()
        var worstLeoAfterOneDay = 0.0
        for ((name, e) in ark.spacetrace.orbit.Fixtures.elements) {
            val w72 = init(e, GravConstType.WGS72)
            val w84 = init(e, GravConstType.WGS84)
            line.append(name).append(':')
            for (days in doubleArrayOf(0.0, 1.0, 3.0, 7.0)) {
                assertEquals(0, Sgp4Funcs.sgp4(w72, days * 1440.0, a, 0, null, 0, Sgp4Scratch()))
                assertEquals(0, Sgp4Funcs.sgp4(w84, days * 1440.0, b, 0, null, 0, Sgp4Scratch()))
                val d = sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]))
                line.append(" %.3f km at %.0f d,".format(d, days))
                if (days == 1.0 && w72.method != 'd') worstLeoAfterOneDay = max(worstLeoAfterOneDay, d)
            }
            line.setLength(line.length - 1)
            line.append("; ")
        }
        TestSupport.report("wgs72-vs-wgs84", "|position(WGS-72) - position(WGS-84)| for the five fixture orbits: $line")
        assertTrue("after a day the difference must be far above the port's accuracy: $worstLeoAfterOneDay km", worstLeoAfterOneDay > 0.005)
    }

    @Test
    fun restartingTheResonanceIntegratorEqualsContinuingIt() {
        // The C++ code keeps the deep-space integrator state in the satellite record between calls;
        // this port keeps it in a scratch and may restart from epoch. Both must give the same bits.
        val continued = kotlinRuns('a', fresh = false)
        val restarted = kotlinRuns('a', fresh = true)
        var compared = 0
        for ((i, a) in continued.withIndex()) {
            val b = restarted[i]
            assertEquals(a.steps.size, b.steps.size)
            for ((j, ra) in a.steps.withIndex()) {
                val rb = b.steps[j]
                assertEquals(ra.error, rb.error)
                if (ra.rv != null) {
                    for (k in 0..5) assertEquals(java.lang.Double.doubleToLongBits(ra.rv[k]), java.lang.Double.doubleToLongBits(rb.rv!![k]))
                    compared++
                }
            }
        }
        assertTrue(compared > 600)
    }

    @Test
    fun epochOfEachCaseMatchesTheScenarioEpochPrintedByTheDriver() {
        // TestSGP4.cpp prints invjday(jdsatepoch, jdsatepochF) into each .e header:
        //   fprintf(outfilee, "ScenarioEpoch	  %3i %3s%5i%3i:%2i:%12.9f \n", day, monstr[mon], year, hr, min, sec);
        val monstr = arrayOf("", "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        val runs = kotlinRuns('a')
        var checked = 0
        for (r in runs) {
            val (header, _) = readEFile(r.case.satnumText)
            val m = Sgp4Funcs.Mdhms()
            Sgp4Funcs.invjday_SGP4(r.case.satrec.jdsatepoch, r.case.satrec.jdsatepochF, m)
            val h = header.split(Regex("\\s+"))
            // day, month, year must be equal; the time of day is compared numerically (the last digit of %12.9f is rounding)
            assertEquals("sat ${r.case.satnumText}", listOf(m.day.toString(), monstr[m.mon], m.year.toString()), h.subList(0, 3))
            val clock = h.subList(3, h.size).joinToString("").split(':')
            val hh = clock[0].toInt()
            val hm = clock[1].toInt()
            val hs = clock[2].toDouble()
            assertEquals(m.hr, hh)
            assertEquals(m.minute, hm)
            assertEquals(m.sec, hs, 2.0e-9)
            checked++
        }
        assertEquals(33, checked)
    }

    companion object {
        // Tolerances. The measured maxima are printed by the tests and recorded in docs/science.md.
        //
        // Against the C++ compiled on the same machine the only differences are the last-bit
        // differences between the JVM's and the C library's sin/cos/atan2/pow. They are amplified
        // by the time from epoch: 1e-10 km class within 10 days, 3e-8 km after 3.5 years (the
        // deliberately extreme second 20413 case, 1 844 000 minutes).
        const val CPP_POSITION_TOLERANCE_KM = 1.0e-7
        const val CPP_VELOCITY_TOLERANCE_KM_S = 1.0e-10
        const val CPP_NEAR_EPOCH_POSITION_TOLERANCE_KM = 1.0e-9
        const val CPP_NEAR_EPOCH_VELOCITY_TOLERANCE_KM_S = 1.0e-12

        // The .e files are printed with 8 decimals of km and 9 of km/s, so half a unit of the last
        // printed digit (5e-9 km, 5e-10 km/s) is the best possible agreement; 20 % margin on top.
        const val E_FILE_POSITION_TOLERANCE_KM = 6.0e-9
        const val E_FILE_VELOCITY_TOLERANCE_KM_S = 6.0e-10
    }
}
