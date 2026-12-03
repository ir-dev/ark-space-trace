#!/usr/bin/env python3
"""Mutation check for the pose tests.

Applies one deliberate bug at a time to the main sources (a flipped sign, swapped axes, a wrong
constant, one changed coefficient digit, ...), runs `./gradlew -q :pose:test`, reports how many
tests failed, and restores the file. A mutation that no test notices ("SURVIVED") is a hole in the
tests. Takes about five minutes; the sources are restored even if a run is interrupted by an error.

Usage (from the workspace root):  python3 pose/tools/mutation_check.py "$PWD"

Do not edit the sources or run Gradle in the same workspace while it is running.
Last run 2026-12-02: 44 mutations, 44 killed, 0 survivors.
"""
import subprocess, sys, glob, xml.etree.ElementTree as ET, os
root = sys.argv[1]
src = root + "/pose/src/main/kotlin/ark/spacetrace/pose/"
M = [
 ("declination sign", "DeviceOrientation.kt", "rotateHeading(deviceToMagneticWorld, declinationDeg)", "rotateHeading(deviceToMagneticWorld, -declinationDeg)"),
 ("R90/R270 right swapped", "DeviceOrientation.kt", "DisplayRotation.R90 -> V3(0.0, -1.0, 0.0)", "DisplayRotation.R90 -> V3(0.0, 1.0, 0.0)"),
 ("R270 up flipped", "DeviceOrientation.kt", "DisplayRotation.R270 -> V3(-1.0, 0.0, 0.0)", "DisplayRotation.R270 -> V3(1.0, 0.0, 0.0)"),
 ("R180 treated as R0 (right)", "DeviceOrientation.kt", "DisplayRotation.R180 -> V3(-1.0, 0.0, 0.0)", "DisplayRotation.R180 -> V3(1.0, 0.0, 0.0)"),
 ("camera axis +Z", "DeviceOrientation.kt", "val BACK_CAMERA_AXIS: V3 = V3(0.0, 0.0, -1.0)", "val BACK_CAMERA_AXIS: V3 = V3(0.0, 0.0, 1.0)"),
 ("roll sign", "DeviceOrientation.kt", "atan2(basis.up dot levelRight, basis.up dot levelUp)", "atan2(-(basis.up dot levelRight), basis.up dot levelUp)"),
 ("azimuth counter-clockwise", "SkyDirections.kt", "return V3(c * sin(az), c * cos(az), sin(el))", "return V3(-c * sin(az), c * cos(az), sin(el))"),
 ("screen y up", "SkyProjector.kt", "viewPort.heightPx / 2.0 - f * (d dot basis.up) / zc", "viewPort.heightPx / 2.0 + f * (d dot basis.up) / zc"),
 ("no behind-camera guard", "SkyProjector.kt", "if (!(zc >= MIN_FORWARD_COMPONENT)) return null", "if (zc == 0.0) return null"),
 ("focal uses full fov", "SkyProjector.kt", "tan(horizontalFovDeg * Angles.DEG_TO_RAD / 2.0)", "tan(horizontalFovDeg * Angles.DEG_TO_RAD)"),
 ("unproject y sign", "SkyProjector.kt", "val yc = (viewPort.heightPx / 2.0 - point.y) / f", "val yc = (point.y - viewPort.heightPx / 2.0) / f"),
 ("slerp long way", "Quaternion.kt", "        if (d < 0.0) {\n            d = -d\n            b = Quaternion(-to.w, -to.x, -to.y, -to.z)\n        }", "        if (d < -2.0) {\n            d = -d\n            b = Quaternion(-to.w, -to.x, -to.y, -to.z)\n        }"),
 ("product order", "Quaternion.kt", "        w * o.x + x * o.w + y * o.z - z * o.y,", "        w * o.x + x * o.w - y * o.z + z * o.y,"),
 ("rotation vector conjugated", "Quaternion.kt", "return Quaternion(w / n, x / n, y / n, z / n)\n        }\n\n        /**\n         * The sensor's own", "return Quaternion(w / n, -x / n, -y / n, -z / n)\n        }\n\n        /**\n         * The sensor's own"),
 ("w not rebuilt", "Quaternion.kt", "w = sqrt(maxOf(0.0, 1.0 - vv))", "w = 1.0"),
 ("fov parity", "CameraFov.kt", "val swapped = relative % 180 == 90", "val swapped = relative % 180 == 0"),
 ("fill uses min", "CameraFov.kt", "val scale = if (fillCenterCrop) max(sx, sy) else min(sx, sy)", "val scale = min(sx, sy)"),
 ("sensor crop ignored", "CameraFov.kt", "val usedSensorWidthMm = min(sensorWidthMm, sensorHeightMm * bufferWidthPx / bufferHeightPx)", "val usedSensorWidthMm = sensorWidthMm"),
 ("smoother alpha fixed", "OrientationSmoother.kt", "1.0 - exp(-dtMs / timeConstantMs)", "0.2"),
 ("smoother never snaps", "OrientationSmoother.kt", "previous.angleTo(q) * Angles.RAD_TO_DEG > snapDeg", "false"),
 ("smoother ignores gap", "OrientationSmoother.kt", "dtMs > maxGapMs ||", ""),
 ("alignment heading sign", "Alignment.kt", "val heading = Angles.wrap180(referenceAzDeg - az)", "val heading = Angles.wrap180(az - referenceAzDeg)"),
 ("alignment elevation sign", "Alignment.kt", "Quaternion.fromAxisAngle(levelRight, elevationDeg * Angles.DEG_TO_RAD)", "Quaternion.fromAxisAngle(levelRight, -elevationDeg * Angles.DEG_TO_RAD)"),
 ("alignment no wrap", "Alignment.kt", "val heading = Angles.wrap180(referenceAzDeg - az)", "val heading = referenceAzDeg - az"),
 ("compass: android HIGH rescues", "CompassCheck.kt", "return if (byStrength.ordinal >= cap.ordinal) byStrength else cap", "return if (androidAccuracy == 3) CompassQuality.GOOD else if (byStrength.ordinal >= cap.ordinal) byStrength else cap"),
 ("compass: threshold", "CompassCheck.kt", "const val GOOD_RELATIVE_DEVIATION: Double = 0.15", "const val GOOD_RELATIVE_DEVIATION: Double = 0.16"),
 ("compass: units", "CompassCheck.kt", "measuredMicroTesla * 1000.0 / expectedTotalNt", "measuredMicroTesla / expectedTotalNt"),
 ("clock: resync no-op", "MonotonicUtc.kt", "        offsetNanos = wall * NANOS_PER_MILLI - (before + (after - before) / 2)", "        if (offsetNanos == 0L) offsetNanos = wall * NANOS_PER_MILLI - (before + (after - before) / 2)"),
 ("clock: no midpoint", "MonotonicUtc.kt", "(before + (after - before) / 2)", "before"),
 ("clock: lower bound", "MonotonicUtc.kt", 'Instant.parse("2025-01-01T00:00:00Z")', 'Instant.parse("2020-01-01T00:00:00Z")'),
 ("wmm: east sign", "Wmm2025.kt", "(g[i] * sinM[m] - h[i] * cosM[m])", "(g[i] * sinM[m] + h[i] * cosM[m])"),
 ("wmm: no ellipsoid rotation", "Wmm2025.kt", "                xp * cosPsi - zp * sinPsi,", "                xp,"),
 ("wmm: sphere instead of ellipsoid", "Wmm2025.kt", "val e2 = f * (2.0 - f)", "val e2 = 0.0"),
 ("wmm: mean radius", "Wmm2025.kt", "private const val REFERENCE_RADIUS_M = 6371200.0", "private const val REFERENCE_RADIUS_M = 6371000.0"),
 ("wmm: no secular variation", "Wmm2025.kt", "val g = DoubleArray(c.G.size) { c.G[it] + dt * c.G_DOT[it] }", "val g = DoubleArray(c.G.size) { c.G[it] }"),
 ("wmm: one coefficient digit", "Wmm2025Coefficients.kt", "-29351.8,", "-29351.7,"),
 ("wmm: one sv coefficient digit", "Wmm2025Coefficients.kt", "        12.0, 9.7,", "        12.1, 9.7,"),
 ("wmm: radial power", "Wmm2025.kt", "rr[0] = radiusRatio * radiusRatio", "rr[0] = radiusRatio"),
 ("wmm: validity upper bound", "Wmm2025.kt", "decimalYear < VALID_UNTIL", "decimalYear <= VALID_UNTIL"),
 ("wmm: pole flag", "Wmm2025.kt", "abs(latitudeDeg) > 90.0 - POLE_GUARD_DEG -> DeclinationReliability.UNDEFINED_AT_GEOGRAPHIC_POLE", "abs(latitudeDeg) > 91.0 -> DeclinationReliability.UNDEFINED_AT_GEOGRAPHIC_POLE"),
 ("wmm: decimal year ignores leap", "Wmm2025.kt", "(end.epochSecond - start.epochSecond).toDouble()", "(365.0 * 86400.0)"),
 ("legendre: sectoral factor", "Wmm2025.kt", "val k = sqrt((2.0 * m - 1.0) / (2.0 * m))", "val k = sqrt((2.0 * m - 1.0) / (2.0 * m + 1.0))"),
 ("virtual camera roll sign", "SkyProjector.kt", "val up = levelUp * cos(r) + levelRight * sin(r)", "val up = levelUp * cos(r) - levelRight * sin(r)"),
 ("normalizeAzimuth lets 360 through", "Angles.kt", "return if (wrapped >= 360.0) 0.0 else wrapped", "return wrapped"),
]
env = dict(os.environ)
survivors = []
for name, fname, old, new in M:
    path = src + fname
    orig = open(path).read()
    if orig.count(old) != 1:
        print("SKIP (pattern count %d): %s" % (orig.count(old), name)); survivors.append(name + " [pattern]"); continue
    open(path, "w").write(orig.replace(old, new))
    try:
        r = subprocess.run(["./gradlew", "-q", ":pose:test", "--offline"], cwd=root, capture_output=True, text=True, env=env)
        failed = 0; classes = set()
        compile_error = "Compilation error" in r.stderr or "e: " in r.stderr
        for f in glob.glob(root + "/pose/build/test-results/test/TEST-*.xml"):
            x = ET.parse(f).getroot(); n = int(x.get("failures")) + int(x.get("errors"))
            if n: failed += n; classes.add(x.get("name").split(".")[-1])
        status = "COMPILE-ERROR" if compile_error else ("killed by %d test(s) in %s" % (failed, ",".join(sorted(classes))) if (r.returncode != 0 and failed) else "SURVIVED")
        if status == "SURVIVED": survivors.append(name)
        print("%-34s %s" % (name, status)); sys.stdout.flush()
    finally:
        open(path, "w").write(orig)
print("survivors:", survivors)
