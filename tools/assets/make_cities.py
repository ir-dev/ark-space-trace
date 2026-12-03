#!/usr/bin/env python3
"""Builds content/data/cities.tsv, the bundled observing-city list, from Natural Earth.

Input: ne_10m_populated_places.geojson from Natural Earth v5.1.2 (public domain), e.g.
  curl -L -o ne_10m_populated_places.geojson \
    https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/ne_10m_populated_places.geojson
  (SHA-256 9b8e3de09048ef00dfc70357dbb9fa324493f214b5e0ae4daf1aa79a8d10116b, retrieved 2026-12-02)

Run:  python3 -I tools/assets/make_cities.py <path to geojson> content/data/cities.tsv [zone.tab]

The app never asks for a location: a child or parent picks one of these city centres, and every
prediction says "For <city>". Coordinates are rounded to 0.01 degree (about 1 km): city centres are
approximate anyway, and the file stays small.

Format: UTF-8, tab-separated, one city per line, biggest population first (the app's search keeps
that order). Lines starting with # are comments; "# source: " names the source. The first other
line is the header id, name, ascii, region, country, cc, lat, lon, tz, pop, capital. It is not
JSON because the app reads it on a cold start and a JSON decoder was far too slow for 7342 places
in a debug build (app/src/main/kotlin/ark/spacetrace/app/data/Cities.kt).

Time zones. Natural Earth's TIMEZONE field is empty for 1183 of its 7342 places (Moscow, Sydney,
Houston, Melbourne, Washington...) and plainly wrong for a few (Cardiff and Swansea say
Australia/Sydney, Santiago's neighbours America/Sao_Paulo). Pass times are shown in the city's zone,
so a wrong zone would show a wrong time. Each zone is therefore checked against the IANA tz table
zone.tab (country code -> zones, with each zone's principal city), from the Python zoneinfo path
unless given:
  * valid: the zone is listed for the place's country; or it is not listed for any country (an old
    alias such as Asia/Chongqing) and keeps the same UTC offsets as one of that country's zones or
    of a zone whose principal city is within 800 km; or it is listed for another country but its
    principal city is within 800 km (overseas territories such as Mayotte, border towns).
  * otherwise, or when empty, it is replaced by: the country's only zone, if it has one; else the
    zone of the nearest valid place in the same region; else in the same country; else the
    country's zone whose principal city is nearest.
Places for which none of this gives a zone are left out. The summary printed at the end reports
how many zones were kept, replaced and filled, and a leave-one-out check of the nearest-place rule.
"""
import json
import math
import os
import sys
import zoneinfo
from datetime import datetime, timedelta, timezone

NEAR_FOREIGN_KM = 800.0

src, out = sys.argv[1], sys.argv[2]
zone_tab_path = sys.argv[3] if len(sys.argv) > 3 else next(
    (os.path.join(d, "zone.tab") for d in zoneinfo.TZPATH if os.path.exists(os.path.join(d, "zone.tab"))), None)
if not zone_tab_path:
    sys.exit("zone.tab not found on the zoneinfo path; pass its path as the third argument")


def parse_iso6709(s):
    """zone.tab coordinates: +DDMM+DDDMM or +DDMMSS+DDDMMSS."""
    split = max(s.rfind("+"), s.rfind("-"))
    def conv(part, deg_digits):
        sign = -1 if part[0] == "-" else 1
        d = part[1:]
        deg = int(d[:deg_digits]); mins = int(d[deg_digits:deg_digits + 2]); secs = int(d[deg_digits + 2:] or 0)
        return sign * (deg + mins / 60 + secs / 3600)
    return conv(s[:split], 2), conv(s[split:], 3)


zones_by_cc, zone_cc, zone_pos = {}, {}, {}
with open(zone_tab_path, encoding="utf-8") as f:
    for line in f:
        if line.startswith("#") or not line.strip():
            continue
        cols = line.rstrip("\n").split("\t")
        cc, coord, name = cols[0], cols[1], cols[2]
        zones_by_cc.setdefault(cc, []).append(name)
        zone_cc[name] = cc
        zone_pos[name] = parse_iso6709(coord)

_SIG = {}
_START = datetime(2026, 1, 1, tzinfo=timezone.utc)


def signature(tz):
    """UTC offsets on the 1st and 15th of every month, 2026-2028: zones with equal signatures show
    the same clock times for the years the app predicts. None when the zone is unknown."""
    if tz not in _SIG:
        try:
            z = zoneinfo.ZoneInfo(tz)
        except (zoneinfo.ZoneInfoNotFoundError, ValueError):
            _SIG[tz] = None
            return None
        days = [_START + timedelta(days=d) for d in range(0, 3 * 366, 1) if (_START + timedelta(days=d)).day in (1, 15)]
        _SIG[tz] = tuple(t.astimezone(z).utcoffset() for t in days)
    return _SIG[tz]


def km(lat1, lon1, lat2, lon2):
    p1, p2 = math.radians(lat1), math.radians(lat2)
    h = math.sin((p2 - p1) / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(math.radians(lon2 - lon1) / 2) ** 2
    return 2 * 6371.0 * math.asin(math.sqrt(min(1.0, h)))


def single_zone(cc):
    """The country's zone when all its zones keep the same clock (e.g. GB, CR, CN has two)."""
    zs = [z for z in zones_by_cc.get(cc, []) if signature(z)]
    return zs[0] if zs and len({signature(z) for z in zs}) == 1 else None


def valid(tz, cc, lat, lon):
    sig = signature(tz)
    if sig is None:
        return False
    if cc not in zones_by_cc:
        return True  # no ISO code (Kosovo, Somaliland, Northern Cyprus): nothing to check against
    if tz in zones_by_cc[cc]:
        return True
    if tz not in zone_cc:
        # An alias: fine if it keeps the clock of one of the country's zones, or of a zone whose
        # principal city is near (Atafu, Tokelau, is coded NZ but keeps Pacific/Fakaofo's clock).
        return any(signature(z) == sig and (zone_cc[z] == cc or km(lat, lon, *zone_pos[z]) <= NEAR_FOREIGN_KM)
                   for z in zone_cc)
    zl = zone_pos[tz]
    return km(lat, lon, zl[0], zl[1]) <= NEAR_FOREIGN_KM


with open(src, encoding="utf-8") as f:
    features = json.load(f)["features"]

places, skipped = [], 0
for feat in features:
    p = feat["properties"]
    name = (p.get("NAME") or "").strip()
    if not name or p.get("LATITUDE") is None or p.get("LONGITUDE") is None:
        skipped += 1
        continue
    cc = (p.get("ISO_A2") or "").strip()
    lat, lon = float(p["LATITUDE"]), float(p["LONGITUDE"])
    tz = (p.get("TIMEZONE") or "").strip()
    places.append({
        "p": p, "name": name, "cc": cc, "lat": lat, "lon": lon,
        "adm0": (p.get("ADM0NAME") or "").strip(), "adm1": (p.get("ADM1NAME") or "").strip(),
        "tz0": tz, "ok": bool(tz) and valid(tz, cc, lat, lon),
    })

good = [x for x in places if x["ok"]]
by_adm0 = {}
for x in good:
    by_adm0.setdefault(x["adm0"], []).append(x)


def nearest_zone(x, exclude_self=False):
    pool = by_adm0.get(x["adm0"], [])
    for cand in ([q for q in pool if q["adm1"] == x["adm1"]], pool):
        cand = [q for q in cand if not (exclude_self and q is x)]
        if cand:
            q = min(cand, key=lambda q: km(x["lat"], x["lon"], q["lat"], q["lon"]))
            return q["tz0"]
    return None


def repair(x):
    return (single_zone(x["cc"]) or nearest_zone(x) or
            (min(zones_by_cc[x["cc"]], key=lambda z: km(x["lat"], x["lon"], *zone_pos[z])) if x["cc"] in zones_by_cc else None))


kept = replaced = filled = dropped = 0
replaced_examples, cities = [], []
for x in places:
    if x["ok"]:
        tz = x["tz0"]; kept += 1
    else:
        tz = repair(x)
        if not tz:
            dropped += 1
            continue
        if x["tz0"]:
            replaced += 1
            replaced_examples.append(f'{x["name"]} ({x["cc"]}): {x["tz0"]} -> {tz}')
        else:
            filled += 1
    p = x["p"]
    cities.append({
        "id": int(p["NE_ID"]),
        "name": x["name"],
        "ascii": (p.get("NAMEASCII") or x["name"]).strip(),
        "region": x["adm1"],
        "country": x["adm0"],
        "cc": x["cc"] if x["cc"] != "-99" else "",
        "lat": round(x["lat"], 2),
        "lon": round(x["lon"], 2),
        "tz": tz,
        "pop": int(p.get("POP_MAX") or 0),
        "capital": 1 if int(p.get("ADM0CAP") or 0) == 1 else 0,
    })

# How often the nearest-place rule would be wrong, measured on places whose zone is known and
# whose country has more than one clock (single-zone countries are exact by construction).
multi = [x for x in good if not single_zone(x["cc"])]
miss = sum(1 for x in multi if (lambda g: g is None or signature(g) != signature(x["tz0"]))(nearest_zone(x, exclude_self=True)))

cities.sort(key=lambda c: (-c["pop"], c["name"]))
COLUMNS = ["id", "name", "ascii", "region", "country", "cc", "lat", "lon", "tz", "pop", "capital"]


def cell(v):
    return " ".join(str(v).replace("\t", " ").replace("\r", " ").replace("\n", " ").split())


with open(out, "w", encoding="utf-8", newline="\n") as f:
    f.write("# Ark Space Trace observing cities (generated by tools/assets/make_cities.py; do not edit by hand)\n")
    f.write("# source: Natural Earth v5.1.2, ne_10m_populated_places (public domain, naturalearthdata.com)\n")
    f.write("# City-centre coordinates rounded to 0.01 degree: observing points are approximate.\n")
    f.write("# Time zones checked against the IANA tz table; missing or wrong ones were filled from the\n")
    f.write("# country's only zone or the nearest place in the same region.\n")
    f.write("\t".join(COLUMNS) + "\n")
    for c in cities:
        f.write("\t".join(cell(c[k]) for k in COLUMNS) + "\n")
print(f"wrote {len(cities)} cities to {out}")
print(f"  zones kept {kept}, replaced {replaced}, filled {filled}; left out {dropped} without a zone, "
      f"{skipped} without a name or position")
print(f"  nearest-place rule, leave-one-out over {len(multi)} places in multi-zone countries: "
      f"{miss} would get a different clock ({100.0 * miss / max(1, len(multi)):.1f}%)")
print("  replaced:")
for e in replaced_examples:
    print("   ", e)
