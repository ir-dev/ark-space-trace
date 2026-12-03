#!/usr/bin/env python3
"""Mutation check for the sky tests.

Applies one deliberate bug at a time to the main sources of :sky (a shifted threshold, a flipped
sign, a dropped guard, ...), runs `./gradlew -q :sky:test`, reports how many tests failed, and
restores the file. A mutation that no test notices ("SURVIVED") is a hole in the tests. Takes
about ten minutes; the sources are restored even if a run is interrupted by an error (not if the
process is killed: one file then still holds the mutation that follows the last line printed).

Usage (from the repository root):  python3 -I sky/tools/mutation_check.py "$PWD" [text]
With [text], only the mutations whose name contains it are run.

Do not edit the sources or run Gradle in the same workspace while it is running.
Result of the last run (2026-12-03): docs/sky.md, section 9.7.
"""
import glob
import os
import subprocess
import sys
import xml.etree.ElementTree as ET

root = sys.argv[1]
src = root + "/sky/src/main/kotlin/ark/spacetrace/sky/"
M = [
 # ---- elements
 ("gp: mean anomaly and arg of pericentre swapped", "GpConvert.kt", "argOfPericenterDeg = r.argOfPericenter,\n            meanAnomalyDeg = r.meanAnomaly,", "argOfPericenterDeg = r.meanAnomaly,\n            meanAnomalyDeg = r.argOfPericenter,"),
 ("gp: theory not carried", "GpConvert.kt", "meanElementTheory = r.meanElementTheory,", ""),
 ("gp: ephemeris type not carried", "GpConvert.kt", "ephemerisType = r.ephemerisType,", ""),
 # ---- engine
 ("engine: ineligible objects propagated", "SkyEngine.kt", "o.eligibility != Eligibility.ELIGIBLE -> SkySkipReason.NOT_ELIGIBLE", "false -> SkySkipReason.NOT_ELIGIBLE"),
 ("engine: last duplicate wins", "SkyEngine.kt", "if (index.containsKey(o.id) || refused.containsKey(o.id)) continue", ""),
 ("engine: sunlit needs the whole disc", "SkyEngine.kt", "if (it.isNaN()) null else it >= 0.0 }", "if (it.isNaN()) null else it >= 0.0047 }"),
 ("engine: sunlit until the umbra", "SkyEngine.kt", "if (it.isNaN()) null else it >= 0.0 }", "if (it.isNaN()) null else it >= -0.0047 }"),
 ("engine: visible elevation +0.2 deg", "SkyEngine.kt", "look.elevationDeg < visibleMinDeg -> SkyVisibility.ABOVE_HORIZON_LOW", "look.elevationDeg < visibleMinDeg + 0.2 -> SkyVisibility.ABOVE_HORIZON_LOW"),
 ("engine: visible elevation ignores a higher horizon", "SkyEngine.kt", "private val visibleMinDeg: Double = max(config.visibleMinElevationDeg, config.horizonDeg)", "private val visibleMinDeg: Double = config.visibleMinElevationDeg - 30.0"),
 ("engine: dark limit -0.1 deg", "SkyEngine.kt", "val dark = sunElevationDeg <= config.darkSunElevationDeg", "val dark = sunElevationDeg <= config.darkSunElevationDeg - 0.1"),
 ("engine: twilight uses a fixed -6", "SkyEngine.kt", "sunElevationDeg > config.darkSunElevationDeg -> SkyLight.TWILIGHT", "sunElevationDeg > -6.0 -> SkyLight.TWILIGHT"),
 ("engine: horizon +0.1 deg", "SkyEngine.kt", "!(look.elevationDeg > config.horizonDeg) -> SkyVisibility.BELOW_HORIZON", "!(look.elevationDeg > config.horizonDeg + 0.1) -> SkyVisibility.BELOW_HORIZON"),
 ("engine: bright sky tested before shadow", "SkyEngine.kt", "            !sunlit -> SkyVisibility.NOT_SUNLIT\n            !dark -> SkyVisibility.ABOVE_HORIZON_BRIGHT_SKY", "            !dark -> SkyVisibility.ABOVE_HORIZON_BRIGHT_SKY\n            !sunlit -> SkyVisibility.NOT_SUNLIT"),
 ("engine: out of bounds reported as failed propagation", "SkyEngine.kt", "is ObjectStateResult.OutOfBounds -> null.also { failed[e.id] = SkyFailure.OUT_OF_BOUNDS }", "is ObjectStateResult.OutOfBounds -> null.also { failed[e.id] = SkyFailure.PROPAGATION_FAILED }"),
 ("engine: range rate sign", "SkyEngine.kt", "rangeRateKmS = look.rangeRateKmS,", "rangeRateKmS = -look.rangeRateKmS,"),
 ("engine: altitude is the geocentric radius", "SkyEngine.kt", "val altitudeKm = state.subPoint.heightKm", "val altitudeKm = state.geocentricRadiusKm"),
 ("engine: pass search ignores the config horizon", "SkyEngine.kt", "        horizonDeg = config.horizonDeg,\n", ""),
 ("engine: pass search ignores the config dark limit", "SkyEngine.kt", "        darkSunElevationDeg = config.darkSunElevationDeg,\n", ""),
 ("engine: supported fraction counts FRESH only", "SkyEngine.kt", "if (PropagationBounds.classify(p.isDeepSpace, p.elements.epoch, at) != EpochSpan.UNSUPPORTED) supported++", "if (PropagationBounds.classify(p.isDeepSpace, p.elements.epoch, at) == EpochSpan.FRESH) supported++"),
 # ---- tracks
 ("track: end sample missing", "SkyEngine.kt", "for (k in 0..intervals.toInt()) {", "for (k in 0 until intervals.toInt()) {"),
 ("track: cap truncates instead of widening", "SkyEngine.kt", "            step = duration / intervals\n", ""),
 ("track: no refinement", "SkyEngine.kt", "if (!(maxSeparationDeg > 0.0) || grid.size < 2) return grid", "if (grid.size < 1000000) return grid"),
 ("track: refined points out of order", "SkyEngine.kt", "            out.add(mid)\n            refine(e, observer, mid, b, maxSeparationDeg, reserved, out)", "            refine(e, observer, mid, b, maxSeparationDeg, reserved, out)\n            out.add(mid)"),
 ("passTrack: no look-back", "SkyEngine.kt", "val lookBackSeconds = min(max(backSeconds, min(p.periodMinutes * 60.0, MAX_LOOK_BACK_HOURS * 3600.0)), secondsBetween(supported.first, at))", "val lookBackSeconds = min(backSeconds, secondsBetween(supported.first, at))"),
 ("passTrack: finished passes not skipped", "SkyEngine.kt", "            if (end.isBefore(at)) continue          // already over\n", ""),
 ("passTrack: search window not limited", "SkyEngine.kt", "            if (start.isAfter(latestStart)) break   // PassPredictor never searches less than 1 h\n", ""),
 ("passTrack: path ignores backMinutes", "SkyEngine.kt", "val pathStart = if (start.isBefore(earliest)) earliest else start", "val pathStart = start"),
 ("passTrack: path from the requested time", "SkyEngine.kt", "val pathStart = if (start.isBefore(earliest)) earliest else start", "val pathStart = earliest"),
 ("passTrack: inProgress inverted", "SkyEngine.kt", "inProgress = !start.isAfter(at)", "inProgress = start.isAfter(at)"),
 # ---- Moon
 ("moon: waxing by right ascension", "MoonPhase.kt", "return Vec3(0.0, -sin(obliquity), cos(obliquity))", "return Vec3(0.0, 0.0, 1.0)"),
 ("moon: waxing inverted", "MoonPhase.kt", "return if (side.isFinite()) side > 0.0 else null", "return if (side.isFinite()) side < 0.0 else null"),
 ("moon: fraction is the dark share", "MoonPhase.kt", "(0.5 * (1.0 + cosPhase))", "(0.5 * (1.0 - cosPhase))"),
 ("moon: phase angle without the Moon's distance", "MoonPhase.kt", "val moonToSun = sunEciKm - moonEciKm", "val moonToSun = sunEciKm"),
 # ---- chart
 ("chart: ground is the sky", "SkyChart.kt", "if (g[i] <= 0.0) out.add(c[i])", "if (g[i] >= 0.0) out.add(c[i])"),
 ("chart: horizon crossing 1e-8 off", "SkyChart.kt", "val t = gp / (gp - gq)", "val t = gp / (gp - gq) * (1.0 + 1.0e-8)"),
 ("chart: corners on the horizon dropped", "SkyChart.kt", "if (g[i] <= 0.0) out.add(c[i])", "if (g[i] < 0.0) out.add(c[i])"),
 ("chart: sliver polygons kept", "SkyChart.kt", "if (g.any { !it.isFinite() } || g.none { it < 0.0 }) return emptyList()", "if (g.any { !it.isFinite() }) return emptyList()"),
 ("chart: corner touch counted as horizon", "SkyChart.kt", "        if (ends.size != 2) return null", "        if (ends.size < 2) return ends.firstOrNull()?.let { Pair(it, it) }"),
 ("chart: horizon order flipped", "SkyChart.kt", "return if (side >= 0.0) Pair(a, b) else Pair(b, a)", "return if (side >= 0.0) Pair(b, a) else Pair(a, b)"),
 ("chart: circle runs break at north", "SkyChart.kt", "val i = (firstGap + k) % n", "val i = (k - 1) % n"),
 ("chart: circle needs both ends in view", "SkyChart.kt", "a != null && b != null && segmentMeetsRect(a, b, left, top, right, bottom)", "a != null && b != null && onScreen(a, viewPort) && onScreen(b, viewPort)"),
 ("chart: circle not culled", "SkyChart.kt", "a != null && b != null && segmentMeetsRect(a, b, left, top, right, bottom)", "a != null && b != null"),
 ("chart: closed circle not closed", "SkyChart.kt", "for (i in 0..n) closed.add(points[i % n]!!)", "for (i in 0 until n) closed.add(points[i]!!)"),
 ("chart: circle step not clamped", "SkyChart.kt", "stepDeg.coerceIn(MIN_CIRCLE_STEP_DEG, MAX_CIRCLE_STEP_DEG)", "stepDeg.coerceIn(MIN_CIRCLE_STEP_DEG, 400.0)"),
 ("chart: polyline ignores gaps", "SkyChart.kt", "val gap = p != null && last != null && maxGapDeg > 0.0 &&", "val gap = p != null && last != null && maxGapDeg > 1.0e9 &&"),
 ("chart: polyline not split at unprojectable points", "SkyChart.kt", "            if (p == null || gap) {\n                if (run.size >= 2) out.add(run)", "            if (gap) {\n                if (run.size >= 2) out.add(run)"),
 ("chart: polyline keeps single points", "SkyChart.kt", "                if (run.size >= 2) out.add(run)\n                run = ArrayList()", "                if (run.size >= 1) out.add(run)\n                run = ArrayList()"),
 ("chart: onScreen margin sign", "SkyChart.kt", "return p.x >= -marginPx && p.x <= viewPort.widthPx + marginPx &&", "return p.x >= marginPx && p.x <= viewPort.widthPx - marginPx &&"),
 ("chart: arrow y flipped", "SkyChart.kt", "val uy = -cos(bearing)  // screen y, downwards", "val uy = cos(bearing)  // screen y, downwards"),
 ("chart: arrow ignores the inset when testing", "SkyChart.kt", "if (p != null && p.x >= inset && p.x <= w - inset && p.y >= inset && p.y <= h - inset) return null", "if (p != null && p.x >= 0.0 && p.x <= w && p.y >= 0.0 && p.y <= h) return null"),
 ("chart: turn around from 125 deg", "SkyChart.kt", "const val TURN_AROUND_DEG: Double = 120.0", "const val TURN_AROUND_DEG: Double = 125.0"),
 ("chart: left and right swapped", "SkyChart.kt", "b >= 45.0 && b < 135.0 -> TurnHint.RIGHT", "b >= 45.0 && b < 135.0 -> TurnHint.LEFT"),
 ("chart: up and down swapped", "SkyChart.kt", "b >= 135.0 && b < 225.0 -> TurnHint.DOWN", "b >= 135.0 && b < 225.0 -> TurnHint.UP"),
 ("chart: touching rectangles overlap", "SkyChart.kt", "left < other.right && other.left < right && top < other.bottom && other.top < bottom", "left <= other.right && other.left <= right && top <= other.bottom && other.top <= bottom"),
 # ---- labels, hits, compass
 ("labels: lowest priority first", "LabelLayout.kt", "requests.sortedByDescending { it.priority }", "requests.sortedBy { it.priority }"),
 ("labels: left before right", "LabelLayout.kt", "            Rect(ax + d, ay - h / 2.0, ax + d + w, ay + h / 2.0),\n            Rect(ax - d - w, ay - h / 2.0, ax - d, ay + h / 2.0),", "            Rect(ax - d - w, ay - h / 2.0, ax - d, ay + h / 2.0),\n            Rect(ax + d, ay - h / 2.0, ax + d + w, ay + h / 2.0),"),
 ("labels: marker radius ignored", "LabelLayout.kt", "val d = r.anchorRadiusPx + gap", "val d = gap"),
 ("labels: may leave the view", "LabelLayout.kt", "inside(c, view) && placed.none", "placed.none"),
 ("labels: obstacles ignored", "LabelLayout.kt", " && blocked.none { it.intersects(c) }", ""),
 ("labels: cap off by one", "LabelLayout.kt", "if (placed.size >= maxLabels) break", "if (placed.size > maxLabels) break"),
 ("labels: one key, two labels", "LabelLayout.kt", "if (!usableRequest(r) || r.key in usedKeys) continue", "if (!usableRequest(r)) continue"),
 ("hits: radius exclusive", "LabelLayout.kt", ".filter { it.second <= radiusPx } // false for NaN", ".filter { it.second < radiusPx } // false for NaN"),
 ("hits: farthest first", "LabelLayout.kt", ".sortedBy { it.second }           // stable", ".sortedByDescending { it.second }           // stable"),
 ("hits: repeated keys kept", "LabelLayout.kt", "            .map { it.first }\n            .distinct()", "            .map { it.first }"),
 ("compass: sectors start at the points", "Compass.kt", "floor((az + 22.5) / 45.0)", "floor(az / 45.0)"),
 ("compass: upper boundary inclusive", "Compass.kt", "val sector = floor((az + 22.5) / 45.0).toInt() % 8", "val sector = (kotlin.math.ceil((az + 22.5) / 45.0).toInt() - 1 + 8) % 8"),
 ("compass: counter-clockwise", "Compass.kt", "return CompassPoint.entries[sector]", "return CompassPoint.entries[(8 - sector) % 8]"),
]


def run_tests():
    """Returns (number of failed or errored tests, number of tests run), or (-1, 0) when the build itself broke."""
    for f in glob.glob(root + "/sky/build/test-results/test/*.xml"):
        os.remove(f)
    r = subprocess.run(["./gradlew", "-q", "--offline", ":sky:test"], cwd=root, capture_output=True, text=True)
    failed = total = 0
    for f in glob.glob(root + "/sky/build/test-results/test/*.xml"):
        t = ET.parse(f).getroot()
        failed += int(t.get("failures")) + int(t.get("errors"))
        total += int(t.get("tests"))
    if total == 0:
        return -1, 0
    return failed, total


if len(sys.argv) > 2:
    M = [m for m in M if sys.argv[2] in m[0]]
survivors = broken = 0
for name, fname, old, new in M:
    path = src + fname
    original = open(path).read()
    if original.count(old) != 1:
        print("NOT APPLIED  %-55s (pattern found %d times)" % (name, original.count(old)))
        broken += 1
        continue
    open(path, "w").write(original.replace(old, new))
    try:
        failed, total = run_tests()
    finally:
        open(path, "w").write(original)
    if failed < 0:
        print("NO BUILD     %-55s (the mutated source does not compile: fix the mutation)" % name)
        broken += 1
    elif failed == 0:
        print("SURVIVED     %-55s (%d tests, none failed)" % (name, total))
        survivors += 1
    else:
        print("killed       %-55s (%d of %d tests failed)" % (name, failed, total))
failed, total = run_tests()
print("%d mutations, %d killed, %d survived, %d not applied; unmutated sources: %d of %d tests failed"
      % (len(M), len(M) - survivors - broken, survivors, broken, failed, total))
