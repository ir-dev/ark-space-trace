#!/usr/bin/env python3
"""Reference values for sky's MoonPhaseTest, from Skyfield and the JPL DE421 ephemeris.

Output: sky/src/test/resources/reference/moon_reference.txt
  "# phases"    the instants (UTC, to the second) of every new and full moon of 2025-2027:
                Skyfield almanac.moon_phases, i.e. apparent geocentric ecliptic longitude of the
                Moon minus that of the Sun = 0 deg (new) / 180 deg (full);
  "# fraction"  the geocentric illuminated fraction of the Moon's disc every 53 hours through the
                same three years: Skyfield almanac.fraction_illuminated.

Needs Skyfield (written with 1.55) and a local copy of de421.bsp; nothing is downloaded.

Run:  python -I sky/tools/reference/make_moon_reference.py /path/to/de421.bsp
"""
import os
import sys

from skyfield import almanac
from skyfield.api import Loader, load_file

# This script lives in sky/tools/reference/; ROOT is the repository root.
HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(HERE)))
OUT = os.path.join(ROOT, "sky", "src", "test", "resources", "reference", "moon_reference.txt")

eph = load_file(sys.argv[1])
ts = Loader(HERE, verbose=False).timescale(builtin=True)  # built-in leap-second table, no download

lines = ["# phases"]
t, y = almanac.find_discrete(ts.utc(2025, 1, 1), ts.utc(2028, 1, 1), almanac.moon_phases(eph))
for ti, yi in zip(t, y):
    if yi in (0, 2):
        lines.append(("NEW " if yi == 0 else "FULL") + " " + ti.utc_strftime("%Y-%m-%dT%H:%M:%SZ"))

lines.append("# fraction")
hours = 0
while True:
    ti = ts.utc(2025, 1, 1, hours)
    if ti.utc.year >= 2028:
        break
    lines.append(ti.utc_strftime("%Y-%m-%dT%H:%M:%SZ") + " %.6f" % almanac.fraction_illuminated(eph, "moon", ti))
    hours += 53

os.makedirs(os.path.dirname(OUT), exist_ok=True)
with open(OUT, "w") as f:
    f.write("\n".join(lines) + "\n")
print("wrote %d lines to %s" % (len(lines), OUT))
