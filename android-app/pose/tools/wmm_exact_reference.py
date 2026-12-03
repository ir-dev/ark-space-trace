#!/usr/bin/env python3
"""Evaluate the WMM2025 equations in 40-digit arithmetic at the 100 official test positions.

Why this exists: the official 100-point test file prints intensities to 1e-6 nT, but its north
component differs from the technical report's own equations by up to 7e-4 nT (see docs/pose.md,
"Validation"). To test the Kotlin implementation to the limit of double precision, this script
evaluates equations (4), (5), (7)-(12) and (17) of the report directly from their *definitions*:

  * P(n,m)(mu) = (1 - mu^2)^(m/2) d^m/dmu^m P_n(mu), with P_n built as an exact rational
    polynomial (Bonnet's recursion over fractions) and differentiated symbolically;
  * the latitude derivative by the product rule on that closed form;
  * every sum in 40 significant digits (mpmath).

It shares no code and no recursion with the Kotlin module. Requires `pip install mpmath`.

Usage (from the workspace root):

    python3 pose/tools/wmm_exact_reference.py pose/src/test/resources/wmm/WMM2025.COF \
        pose/src/test/resources/wmm/WMM2025_TestValues.txt \
        > pose/src/test/resources/wmm/derived_exact_reference_100.txt

Only the date/height/latitude/longitude columns of the test-values file are read.
"""
import sys
from fractions import Fraction

from mpmath import asin, cos, factorial, mp, mpf, radians, sin, sqrt

mp.dps = 40
MAX_DEGREE = 12


def read_coefficients(path):
    rows = []
    for line in open(path).read().splitlines()[1:]:
        if line.startswith("9999"):
            break
        p = line.split()
        rows.append((int(p[0]), int(p[1]), mpf(p[2]), mpf(p[3]), mpf(p[4]), mpf(p[5])))
    return rows


def legendre_polynomial(n):
    """Exact coefficients (ascending powers) of P_n: k P_k = (2k-1) x P_(k-1) - (k-1) P_(k-2)."""
    p0 = [Fraction(1)]
    if n == 0:
        return p0
    p1 = [Fraction(0), Fraction(1)]
    for k in range(2, n + 1):
        nxt = [Fraction(0)] * (k + 1)
        for i, c in enumerate(p1):
            nxt[i + 1] += Fraction(2 * k - 1, k) * c
        for i, c in enumerate(p0):
            nxt[i] -= Fraction(k - 1, k) * c
        p0, p1 = p1, nxt
    return p1


def derivative(c):
    return [i * c[i] for i in range(1, len(c))] or [Fraction(0)]


def evaluate(c, x):
    acc = mpf(0)
    for a in reversed(c):
        acc = acc * x + mpf(a.numerator) / mpf(a.denominator)
    return acc


# POLY[(n, m)] = d^m/dmu^m P_n, for m up to n + 1.
POLY = {}
for _n in range(0, MAX_DEGREE + 1):
    _c = legendre_polynomial(_n)
    for _m in range(0, _n + 2):
        POLY[(_n, _m)] = _c
        _c = derivative(_c)


def schmidt(n, m, s, c):
    """Equation (5) and its derivative with respect to latitude (s = sin, c = cos of latitude)."""
    k = mpf(1) if m == 0 else sqrt(2 * factorial(n - m) / factorial(n + m))
    r, r1 = POLY[(n, m)], POLY[(n, m + 1)]
    p = k * c ** m * evaluate(r, s)
    # d/dlat [cos^m R(sin)] = -m cos^(m-1) sin R(sin) + cos^(m+1) R'(sin)
    dp = k * ((-m * c ** (m - 1) * s * evaluate(r, s) if m > 0 else 0) + c ** (m + 1) * evaluate(r1, s))
    return p, dp


def field(rows, lat, lon, height_km, year):
    big_a = mpf(6378137)
    ref = mpf(6371200)
    f = 1 / mpf("298.257223563")
    e2 = f * (2 - f)
    phi = radians(mpf(lat))
    lam = radians(mpf(lon))
    h = mpf(height_km) * 1000
    rc = big_a / sqrt(1 - e2 * sin(phi) ** 2)
    p = (rc + h) * cos(phi)
    z = (rc * (1 - e2) + h) * sin(phi)
    r = sqrt(p * p + z * z)
    phic = asin(z / r)
    s, c = sin(phic), cos(phic)
    xp = yp = zp = mpf(0)
    for n, m, g, hh, gd, hd in rows:
        g = g + (mpf(year) - 2025) * gd
        hh = hh + (mpf(year) - 2025) * hd
        pnm, dpnm = schmidt(n, m, s, c)
        rr = (ref / r) ** (n + 2)
        gc = g * cos(m * lam) + hh * sin(m * lam)
        xp -= rr * gc * dpnm
        yp += rr * m * (g * sin(m * lam) - hh * cos(m * lam)) * pnm / c
        zp -= (n + 1) * rr * gc * pnm
    psi = phic - phi
    return xp * cos(psi) - zp * sin(psi), yp, xp * sin(psi) + zp * cos(psi)


def main(cof_path, positions_path):
    rows = read_coefficients(cof_path)
    out = sys.stdout
    out.write("# DERIVED DATA - not an official NOAA/NCEI file.\n")
    out.write("# WMM2025 field at the 100 positions of the official WMM2025_TestValues.txt, evaluated from\n")
    out.write("# the equations of the WMM2025 technical report in 40-digit arithmetic by\n")
    out.write("# pose/tools/wmm_exact_reference.py (printed to 20 significant digits).\n")
    out.write("# Field 1: Decimal year\n# Field 2: Height above WGS 84 ellipsoid (km)\n")
    out.write("# Field 3: geodetic latitude (deg)\n# Field 4: geodetic longitude (deg)\n")
    out.write("# Field 5: X (nT)\n# Field 6: Y (nT)\n# Field 7: Z (nT)\n")
    for line in open(positions_path):
        if line.startswith("#") or not line.strip():
            continue
        t, h, lat, lon = line.split()[:4]
        x, y, z = field(rows, lat, lon, h, t)
        out.write("%s %s %s %s %s %s %s\n" % (t, h, lat, lon, mp.nstr(x, 20), mp.nstr(y, 20), mp.nstr(z, 20)))


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
