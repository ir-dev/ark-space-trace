#!/usr/bin/env python3
"""Generate Wmm2025Coefficients.kt from the official NOAA/NCEI WMM2025 coefficient file.

Usage (from the workspace root; writes the Kotlin file to stdout):

    python3 pose/tools/gen_wmm_coefficients.py pose/src/test/resources/wmm/WMM2025.COF \
        > pose/src/main/kotlin/ark/spacetrace/pose/Wmm2025Coefficients.kt

The script only reformats the file: every number is copied as the literal text that appears in the
.COF file, so no rounding can happen here. `Wmm2025CoefficientsTest` re-parses the .COF file and
fails if the generated arrays differ from it in any digit, or if the .COF checksum changes.
"""
import hashlib
import sys

MAX_DEGREE = 12


def main(path):
    raw = open(path, "rb").read()
    sha256 = hashlib.sha256(raw).hexdigest()
    lines = raw.decode("ascii").splitlines()
    header = lines[0].split()
    epoch, model, release = header[0], header[1], header[2]
    if epoch != "2025.0" or model != "WMM-2025":
        sys.exit("not the WMM2025 coefficient file: header is %r" % lines[0])

    rows = []
    for line in lines[1:]:
        if line.startswith("9999"):  # official end-of-file sentinel lines
            break
        parts = line.split()
        if len(parts) != 6:
            sys.exit("unexpected line: %r" % line)
        rows.append(parts)

    expected = [(n, m) for n in range(1, MAX_DEGREE + 1) for m in range(0, n + 1)]
    found = [(int(r[0]), int(r[1])) for r in rows]
    if found != expected:
        sys.exit("coefficient rows are not the full degree-%d triangle in (n, m) order" % MAX_DEGREE)

    def lit(text):
        value = float(text)
        if value == 0.0:
            return "0.0"  # the file writes some zeros as -0.0; the sign carries no information
        return text

    out = []
    w = out.append
    w("// GENERATED FILE - do not edit by hand.")
    w("// Source: official NOAA/NCEI WMM2025 coefficient file WMM.COF (header: %s)." % " ".join(header))
    w("// SHA-256 of the source file: %s" % sha256)
    w("// Regenerate with: python3 pose/tools/gen_wmm_coefficients.py <WMM.COF> > this file")
    w("package ark.spacetrace.pose")
    w("")
    w("/**")
    w(" * Gauss coefficients of the World Magnetic Model 2025, copied digit for digit from the official")
    w(" * coefficient file (a work of the US Government, public domain). Units: nT and nT/year.")
    w(" *")
    w(" * Row `i` holds degree [N]`[i]` and order [M]`[i]`; rows run n = 1..12, m = 0..n, exactly as in")
    w(" * the file. [G]/[H] are the main-field coefficients at [EPOCH]; [G_DOT]/[H_DOT] their yearly change.")
    w(" */")
    w("internal object Wmm2025Coefficients {")
    w("    const val EPOCH: Double = %s" % epoch)
    w("    const val MODEL_NAME: String = \"%s\"" % model)
    w("    const val RELEASE_DATE: String = \"%s\"" % release)
    w("    const val MAX_DEGREE: Int = %d" % MAX_DEGREE)
    w("    const val SOURCE_SHA256: String = \"%s\"" % sha256)
    w("")

    def array(name, kind, values, per_line):
        w("    val %s: %s = %s(" % (name, kind, "intArrayOf" if kind == "IntArray" else "doubleArrayOf"))
        for i in range(0, len(values), per_line):
            w("        " + ", ".join(values[i:i + per_line]) + ",")
        w("    )")
        w("")

    array("N", "IntArray", [r[0] for r in rows], 15)
    array("M", "IntArray", [r[1] for r in rows], 15)
    array("G", "DoubleArray", [lit(r[2]) for r in rows], 8)
    array("H", "DoubleArray", [lit(r[3]) for r in rows], 8)
    array("G_DOT", "DoubleArray", [lit(r[4]) for r in rows], 10)
    array("H_DOT", "DoubleArray", [lit(r[5]) for r in rows], 10)
    out.pop()
    w("}")
    sys.stdout.write("\n".join(out) + "\n")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(sys.argv[1])
