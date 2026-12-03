#!/usr/bin/env python3
"""Independent reference values for orbit-core's tests, computed with Skyfield and python-sgp4.

Run from the workspace root (pinned versions in orbit-core/tools/reference/requirements.txt):

    uv venv .venv && uv pip install --python .venv -r orbit-core/tools/reference/requirements.txt
    .venv/bin/python -I orbit-core/tools/reference/make_reference.py

Inputs  : orbit-core/src/test/resources/reference/elements.csv   (OMM fields)
          orbit-core/src/test/resources/reference/observers.csv
          orbit-core/src/test/resources/reference/stars_catalog.csv (from orbit-core/tools/reference/make_stars.py)
          orbit-core/tools/reference/skyfield-data/de421.bsp        (JPL DE421; downloaded by Skyfield's loader)
          orbit-core/tools/reference/iers/finals2000A.all           (optional; IERS polar motion, for the "p" columns)
Outputs : orbit-core/src/test/resources/reference/*.csv  (see the header comment of each file)

Three variants of the Earth-orientation model are written side by side:

  m_  "model-matched": UT1 := UTC, no polar motion. This is exactly what orbit-core documents and
      implements, so the Kotlin tests compare with these columns using tight tolerances.
  u_  Skyfield defaults: UT1 from Skyfield's built-in IERS table, no polar motion. The difference
      m_ - u_ is the cost of the UT1 = UTC simplification on that date.
  p_  as u_, plus IERS polar motion (only if orbit-core/tools/reference/iers/finals2000A.all is present). The
      difference u_ - p_ is the cost of neglecting polar motion.

Satellite state vectors come from python-sgp4's compiled copy of the official Vallado C++
(sgp4.api.accelerated must be True), initialised from the OMM fields with WGS-72 and opsmode 'a'.
"""
import csv
import datetime
import math
import os
import sys

import numpy as np
import sgp4
import sgp4.api
import skyfield
from sgp4.api import WGS72, Satrec
from skyfield.api import EarthSatellite, Loader, Star, wgs84
from skyfield.data import iers
from skyfield.framelib import itrs
from skyfield.framelib import true_equator_and_equinox_of_date as tod
from skyfield.timelib import Timescale

# This script lives in orbit-core/tools/reference/; ROOT is the repository root, REF this folder.
REF = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(REF)))
RES = os.path.join(ROOT, "orbit-core", "src", "test", "resources", "reference")
DATA = os.path.join(REF, "skyfield-data")
FINALS = os.path.join(REF, "iers", "finals2000A.all")
DAY_S = 86400.0
SGP4_EPOCH = datetime.datetime(1949, 12, 31)

load = Loader(DATA)
TS_U = load.timescale()            # Skyfield built-in IERS data: real UT1
EPH = load("de421.bsp")
EARTH, SUN, MOON = EPH["earth"], EPH["sun"], EPH["moon"]


def _delta_t_ut1_equals_utc(tt):
    """Delta T that makes UT1 identical to UTC: TT - UTC = 32.184 s + leap seconds."""
    t = TS_U.tt_jd(tt)
    return t.delta_t + t.dut1


TS_M = Timescale(_delta_t_ut1_equals_utc, TS_U.leap_dates, TS_U.leap_offsets)

TS_P = None
if os.path.exists(FINALS):
    TS_P = load.timescale()
    with open(FINALS, "rb") as f:
        iers.install_polar_motion_table(TS_P, iers.parse_x_y_dut1_from_finals_all(f))

VARIANTS = [("m", TS_M), ("u", TS_U)] + ([("p", TS_P)] if TS_P is not None else [])


def read_csv(name):
    with open(os.path.join(RES, name)) as f:
        return list(csv.DictReader(line for line in f if not line.startswith("#")))


def parse_epoch(text):
    return datetime.datetime.strptime(text, "%Y-%m-%dT%H:%M:%S.%f")


def utc_time(ts, dt, offset_s=0.0):
    """Skyfield Time for a naive UTC datetime plus a (possibly fractional or array) number of seconds."""
    return ts.utc(dt.year, dt.month, dt.day, dt.hour, dt.minute, dt.second + dt.microsecond * 1e-6 + offset_s)


def iso(dt, offset_s=0.0):
    """ISO string with microseconds of dt + offset_s (offset rounded to the microsecond)."""
    return (dt + datetime.timedelta(microseconds=round(offset_s * 1e6))).strftime("%Y-%m-%dT%H:%M:%S.%f")


def make_satrec(row):
    """OMM fields -> Satrec, unit conversions as twoline2rv / sgp4.omm, but opsmode 'a' (AFSPC)."""
    epoch_dt = parse_epoch(row["EPOCH"])
    epoch_days = (epoch_dt - SGP4_EPOCH).total_seconds() / DAY_S
    xpdotp = 1440.0 / (2.0 * math.pi)
    deg = math.pi / 180.0
    sat = Satrec()
    sat.sgp4init(
        WGS72, "a", int(row["NORAD_CAT_ID"]), epoch_days, float(row["BSTAR"]),
        float(row["MEAN_MOTION_DOT"]) / (xpdotp * 1440.0),
        float(row["MEAN_MOTION_DDOT"]) / (xpdotp * 1440.0 * 1440),
        float(row["ECCENTRICITY"]), float(row["ARG_OF_PERICENTER"]) * deg,
        float(row["INCLINATION"]) * deg, float(row["MEAN_ANOMALY"]) * deg,
        float(row["MEAN_MOTION"]) / xpdotp, float(row["RA_OF_ASC_NODE"]) * deg,
    )
    return sat, epoch_dt


def f(x, nd=9):
    return ("%." + str(nd) + "f") % float(x)


def writer(name, header_comment, columns):
    fh = open(os.path.join(RES, name), "w", newline="")
    for line in header_comment.strip().split("\n"):
        fh.write("# " + line + "\n")
    w = csv.writer(fh, lineterminator="\n")
    w.writerow(columns)
    return fh, w


PROVENANCE = "Generated by orbit-core/tools/reference/make_reference.py with skyfield %s, sgp4 %s (accelerated=%s), numpy %s, JPL DE421." % (
    skyfield.__version__, sgp4.__version__, sgp4.api.accelerated, np.__version__)

ELEMENTS = read_csv("elements.csv")
OBSERVERS = read_csv("observers.csv")
SATS = {}
for row in ELEMENTS:
    satrec, epoch_dt = make_satrec(row)
    SATS[row["OBJECT_NAME"]] = (satrec, epoch_dt)


def topos_of(o):
    return wgs84.latlon(float(o["lat_deg"]), float(o["lon_deg"]), elevation_m=float(o["height_m"]))


# ------------------------------------------------------------------------------------------------
# 1. satellite states: TEME, Earth-fixed, sub-point, sunlit
# ------------------------------------------------------------------------------------------------
STATE_OFFSETS_MIN = [0.0, 7.5, 33.25, 90.0, 360.5, 1440.0, 4320.75, -720.25, 10080.0]


def make_states():
    cols = ["sat", "t_utc", "minutes_since_epoch", "teme_x_km", "teme_y_km", "teme_z_km",
            "teme_vx_kms", "teme_vy_kms", "teme_vz_kms", "dut1_s", "sunlit"]
    for v, _ in VARIANTS:
        cols += [v + "_" + c for c in ("x_km", "y_km", "z_km", "vx_kms", "vy_kms", "vz_kms", "lat_deg", "lon_deg", "h_km")]
    fh, w = writer("sat_states.csv", PROVENANCE + """
TEME: python-sgp4 sgp4_tsince(minutes) [km, km/s]. dut1_s: UT1-UTC of Skyfield's built-in table.
sunlit: Skyfield is_sunlit (1/0), default timescale.
m_/u_/p_ columns: Earth-fixed (ITRS) position [km] and velocity [km/s] from frame_xyz_and_velocity(itrs),
and WGS-84 sub-point latitude, longitude [deg] and height [km] from wgs84.geographic_position_of, for
m = UT1:=UTC without polar motion, u = Skyfield defaults (real UT1), p = real UT1 + polar motion.""", cols)
    for name, (satrec, epoch_dt) in SATS.items():
        for minutes in STATE_OFFSETS_MIN:
            e, r, v = satrec.sgp4_tsince(minutes)
            assert e == 0, (name, minutes, e)
            row = [name, iso(epoch_dt, minutes * 60.0), repr(minutes)] + [f(x, 9) for x in r] + [f(x, 12) for x in v]
            tu = utc_time(TS_U, epoch_dt, minutes * 60.0)
            row.append(f(tu.dut1, 7))
            sat_u = EarthSatellite.from_satrec(satrec, TS_U)
            row.append("1" if bool(sat_u.at(tu).is_sunlit(EPH)) else "0")
            for vname, ts in VARIANTS:
                t = utc_time(ts, epoch_dt, minutes * 60.0)
                pos = EarthSatellite.from_satrec(satrec, ts).at(t)
                xyz, vel = pos.frame_xyz_and_velocity(itrs)
                geo = wgs84.geographic_position_of(pos)
                row += [f(x, 9) for x in xyz.km] + [f(x, 12) for x in vel.km_per_s]
                row += [f(geo.latitude.degrees, 10), f(geo.longitude.degrees, 10), f(geo.elevation.km, 9)]
            w.writerow(row)
    fh.close()


# ------------------------------------------------------------------------------------------------
# 2. look angles for fixed observers and for two constructed geometries (zenith, azimuth wrap)
# ------------------------------------------------------------------------------------------------
def look_row(satrec, epoch_dt, offset_s, lat, lon, h_m):
    out = []
    for vname, ts in VARIANTS:
        t = utc_time(ts, epoch_dt, offset_s)
        sat = EarthSatellite.from_satrec(satrec, ts)
        topos = wgs84.latlon(lat, lon, elevation_m=h_m)
        diff = (sat - topos).at(t)
        alt, az, dist, _, _, rate = diff.frame_latlon_and_rates(topos)
        out += [f(az.degrees, 10), f(alt.degrees, 10), f(dist.km, 9), f(rate.km_per_s, 12)]
    return out


def make_looks():
    cols = ["case", "sat", "t_utc", "obs", "obs_lat_deg", "obs_lon_deg", "obs_h_m"]
    for v, _ in VARIANTS:
        cols += [v + "_" + c for c in ("az_deg", "el_deg", "range_km", "range_rate_kms")]
    fh, w = writer("sat_looks.csv", PROVENANCE + """
Topocentric azimuth (from true north, clockwise), geometric elevation (no refraction), range and range
rate from Skyfield: (satellite - wgs84.latlon).at(t).frame_latlon_and_rates(observer).
case: FIXED = fixed observers; ZENITH = observer placed at the model-matched sub-point (satellite
overhead at offset 0); AZWRAP = observer 4 deg south of the sub-point on the same meridian (satellite due
north, azimuth passes through 0/360). m_/u_/p_ as in sat_states.csv.""", cols)
    look_offsets_min = [0.0, 7.5, 33.25, 90.0, 360.5, 1440.0, 4320.75]
    for name, (satrec, epoch_dt) in SATS.items():
        for minutes in look_offsets_min:
            for o in OBSERVERS:
                lat, lon, h = float(o["lat_deg"]), float(o["lon_deg"]), float(o["height_m"])
                w.writerow(["FIXED", name, iso(epoch_dt, minutes * 60.0), o["name"], repr(lat), repr(lon), repr(h)]
                           + look_row(satrec, epoch_dt, minutes * 60.0, lat, lon, h))
    # constructed geometries, ISS-like and polar LEO
    for name, t0_min in (("ISS_LIKE", 45.0), ("POLAR_LEO", 61.0), ("MOLNIYA_08195", 300.0)):
        satrec, epoch_dt = SATS[name]
        t0 = utc_time(TS_M, epoch_dt, t0_min * 60.0)
        geo = wgs84.geographic_position_of(EarthSatellite.from_satrec(satrec, TS_M).at(t0))
        sub_lat, sub_lon = float(geo.latitude.degrees), float(geo.longitude.degrees)
        for case, lat, lon, h in (("ZENITH", sub_lat, sub_lon, 100.0), ("AZWRAP", sub_lat - 4.0, sub_lon, 250.0)):
            for d in (-10.0, -2.0, -0.5, 0.0, 0.5, 2.0, 10.0):
                off = t0_min * 60.0 + d
                w.writerow([case, name, iso(epoch_dt, off), case + "_" + name, repr(lat), repr(lon), repr(h)]
                           + look_row(satrec, epoch_dt, off, lat, lon, h))
    fh.close()


# ------------------------------------------------------------------------------------------------
# 3. Sun and Moon: geocentric apparent vectors (true equator & equinox of date) and alt/az
# ------------------------------------------------------------------------------------------------
def make_sun_moon():
    fh, w = writer("sun_moon_geocentric.csv", PROVENANCE + """
Geocentric apparent positions of the Sun and the Moon [km] in the true equator and equinox of date:
earth.at(t).observe(body).apparent().frame_xyz(true_equator_and_equinox_of_date), every 23.71 days
from 2000-01-01 to 2040-01-01 (Skyfield default timescale).""",
                   ["t_utc", "sun_x_km", "sun_y_km", "sun_z_km", "moon_x_km", "moon_y_km", "moon_z_km"])
    start = datetime.datetime(2000, 1, 1, 0, 0, 0)
    end = datetime.datetime(2040, 1, 1)
    k = 0
    while True:
        dt = start + datetime.timedelta(days=23.71 * k, seconds=4567.0 * k % 86400)
        if dt >= end:
            break
        dt = dt.replace(microsecond=0)
        t = utc_time(TS_U, dt)
        s = EARTH.at(t).observe(SUN).apparent().frame_xyz(tod).km
        m = EARTH.at(t).observe(MOON).apparent().frame_xyz(tod).km
        w.writerow([iso(dt)] + [f(x, 3) for x in s] + [f(x, 4) for x in m])
        k += 1
    fh.close()

    cols = ["t_utc", "obs", "obs_lat_deg", "obs_lon_deg", "obs_h_m"]
    for v, _ in VARIANTS[:2]:
        cols += [v + "_" + c for c in ("sun_az_deg", "sun_el_deg", "sun_dist_km", "moon_az_deg", "moon_el_deg", "moon_dist_km")]
    fh, w = writer("sun_moon_altaz.csv", PROVENANCE + """
Topocentric apparent azimuth/elevation (no refraction) and distance of Sun and Moon:
(earth + wgs84.latlon).at(t).observe(body).apparent().altaz(). m_ = UT1:=UTC, u_ = Skyfield defaults.""", cols)
    start = datetime.datetime(2024, 1, 3, 1, 17, 0)
    for k in range(60):
        dt = start + datetime.timedelta(days=30.61 * k, seconds=(7919.0 * k) % 86400)
        dt = dt.replace(microsecond=0)
        for o in OBSERVERS:
            row = [iso(dt), o["name"], o["lat_deg"], o["lon_deg"], o["height_m"]]
            for vname, ts in VARIANTS[:2]:
                t = utc_time(ts, dt)
                here = EARTH + topos_of(o)
                for body in (SUN, MOON):
                    alt, az, dist = here.at(t).observe(body).apparent().altaz()
                    row += [f(az.degrees, 7), f(alt.degrees, 7), f(dist.km, 3)]
            w.writerow(row)
    fh.close()


# ------------------------------------------------------------------------------------------------
# 4. bright stars: apparent alt/az from the same catalogue values
# ------------------------------------------------------------------------------------------------
def make_stars():
    stars = read_csv("stars_catalog.csv")
    cols = ["star", "t_utc", "obs", "obs_lat_deg", "obs_lon_deg", "obs_h_m", "m_az_deg", "m_el_deg", "u_az_deg", "u_el_deg"]
    fh, w = writer("stars_altaz.csv", PROVENANCE + """
Apparent azimuth/elevation (no refraction) of the bright stars of stars_catalog.csv, from Skyfield Star
objects built from the same catalogue J2000 RA/Dec and proper motions (epoch J2000.0), observed from
(earth + wgs84.latlon): includes precession, nutation, aberration and light deflection.
m_ = UT1:=UTC, u_ = Skyfield defaults.""", cols)
    times = [datetime.datetime(2026, 12, 2, 20, 0, 0), datetime.datetime(2030, 6, 15, 3, 30, 0),
             datetime.datetime(2015, 1, 10, 12, 0, 0), datetime.datetime(2035, 9, 1, 23, 45, 0)]
    observers = [o for o in OBSERVERS if o["name"] in ("MADRID", "SYDNEY", "EQUATOR_QUITO", "NORTH_POLE_89_9")]
    for s in stars:
        star = Star(ra_hours=float(s["ra_j2000_deg"]) / 15.0, dec_degrees=float(s["dec_j2000_deg"]),
                    ra_mas_per_year=float(s["pm_ra_cosdec_mas_yr"]), dec_mas_per_year=float(s["pm_dec_mas_yr"]))
        for dt in times:
            for o in observers:
                row = [s["name"], iso(dt), o["name"], o["lat_deg"], o["lon_deg"], o["height_m"]]
                for vname, ts in VARIANTS[:2]:
                    alt, az, _ = (EARTH + topos_of(o)).at(utc_time(ts, dt)).observe(star).apparent().altaz()
                    row += [f(az.degrees, 7), f(alt.degrees, 7)]
                w.writerow(row)
    fh.close()


# ------------------------------------------------------------------------------------------------
# 5. shadow transitions: is_sunlit sampled every second around each flip
# ------------------------------------------------------------------------------------------------
def make_illumination():
    fh, w = writer("sunlit_transitions.csv", PROVENANCE + """
Skyfield is_sunlit (1/0) sampled every second for 40 s around each change during the first 200 minutes
after epoch (Skyfield default timescale). Skyfield's criterion: the straight line from the satellite to
the CENTRE of the Sun misses a sphere of radius 6378.1366 km (no penumbra, no flattening, no atmosphere).""",
                   ["sat", "transition", "t_utc", "seconds_since_epoch", "sunlit"])
    for name in ("ISS_LIKE", "POLAR_LEO", "LEO_06251"):
        satrec, epoch_dt = SATS[name]
        sat = EarthSatellite.from_satrec(satrec, TS_U)
        secs = np.arange(0.0, 200.0 * 60.0 + 1.0, 1.0)
        lit = sat.at(utc_time(TS_U, epoch_dt, secs)).is_sunlit(EPH)
        flips = np.nonzero(lit[1:] != lit[:-1])[0]
        for n, idx in enumerate(flips):
            for j in range(max(0, idx - 20), min(len(secs), idx + 21)):
                w.writerow([name, n, iso(epoch_dt, secs[j]), "%.1f" % secs[j], "1" if lit[j] else "0"])
    fh.close()


# ------------------------------------------------------------------------------------------------
# 6. passes: Skyfield find_events, each event refined on Skyfield's own altitude to 1e-4 s
# ------------------------------------------------------------------------------------------------
def make_passes():
    cols = ["variant", "sat", "obs", "window_start_utc", "window_hours", "pass", "rise_s", "rise_az_deg",
            "culm_s", "culm_el_deg", "culm_az_deg", "set_s", "set_az_deg"]
    fh, w = writer("passes.csv", PROVENANCE + """
Passes above a 0 deg geometric horizon from EarthSatellite.find_events (which is accurate to about a
second), then every event refined on Skyfield's own altitude function to 1e-4 s (bisection for rise and
set, golden-section for culmination). Times are seconds after window_start_utc. Only passes lying
completely inside the window are listed. variant m = UT1:=UTC, u = Skyfield defaults.""", cols)
    cases = [("ISS_LIKE", "MADRID", 0.3 * 86400.0, 48.0), ("POLAR_LEO", "SYDNEY", 3600.0, 48.0),
             ("LEO_06251", "MADRID", 600.0, 24.0), ("ISS_LIKE", "DATELINE_EAST", 86400.0 * 1.0 + 43200.0, 36.0),
             ("MOLNIYA_08195", "MADRID", 0.0, 72.0)]
    for name, obs_name, start_off, hours in cases:
        satrec, epoch_dt = SATS[name]
        o = [x for x in OBSERVERS if x["name"] == obs_name][0]
        topos = topos_of(o)
        start_dt = epoch_dt + datetime.timedelta(microseconds=round(start_off * 1e6))
        for vname, ts in VARIANTS[:2]:
            sat = EarthSatellite.from_satrec(satrec, ts)
            diff = sat - topos

            def alt(sec):
                return float(diff.at(utc_time(ts, start_dt, sec)).altaz()[0].degrees)

            def az(sec):
                return float(diff.at(utc_time(ts, start_dt, sec)).altaz()[1].degrees)

            def root(lo, hi):
                flo = alt(lo)
                assert (flo < 0) != (alt(hi) < 0), (name, obs_name, lo, hi)
                while hi - lo > 1e-4:
                    mid = 0.5 * (lo + hi)
                    if (alt(mid) < 0) == (flo < 0):
                        lo = mid
                    else:
                        hi = mid
                return 0.5 * (lo + hi)

            def peak(lo, hi):
                g = 0.6180339887498949
                c, d = hi - g * (hi - lo), lo + g * (hi - lo)
                fc, fd = alt(c), alt(d)
                while hi - lo > 1e-3:
                    if fc > fd:
                        hi, d, fd = d, c, fc
                        c = hi - g * (hi - lo)
                        fc = alt(c)
                    else:
                        lo, c, fc = c, d, fd
                        d = lo + g * (hi - lo)
                        fd = alt(d)
                return 0.5 * (lo + hi)

            t0 = utc_time(ts, start_dt, 0.0)
            t1 = utc_time(ts, start_dt, hours * 3600.0)
            t_ev, ev = sat.find_events(topos, t0, t1, altitude_degrees=0.0)
            secs = ((t_ev.whole - t0.whole) + (t_ev.tt_fraction - t0.tt_fraction)) * DAY_S
            i, n = 0, 0
            while i + 2 < len(ev) + 0:
                if ev[i] == 0 and ev[i + 1] == 1 and ev[i + 2] == 2:
                    rise = root(secs[i] - 8.0, secs[i] + 8.0)
                    sett = root(secs[i + 2] - 8.0, secs[i + 2] + 8.0)
                    culm = peak(max(rise, secs[i + 1] - 30.0), min(sett, secs[i + 1] + 30.0))
                    w.writerow([vname, name, obs_name, iso(start_dt), repr(hours), n, f(rise, 4), f(az(rise), 5),
                                f(culm, 3), f(alt(culm), 6), f(az(culm), 5), f(sett, 4), f(az(sett), 5)])
                    n += 1
                    i += 3
                else:
                    i += 1
    fh.close()


def make_meta():
    fh, w = writer("reference_meta.csv", PROVENANCE, ["key", "value"])
    w.writerow(["generated_utc", datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")])
    w.writerow(["python", sys.version.split()[0]])
    w.writerow(["skyfield", skyfield.__version__])
    w.writerow(["sgp4", sgp4.__version__])
    w.writerow(["sgp4_accelerated", sgp4.api.accelerated])
    w.writerow(["numpy", np.__version__])
    w.writerow(["ephemeris", "de421.bsp (JPL DE421), fetched by skyfield.api.Loader"])
    w.writerow(["polar_motion_variant", "yes (finals2000A.all)" if TS_P is not None else "no"])
    w.writerow(["skyfield_last_leap_second_jd", repr(float(TS_U.leap_dates[-1]))])
    w.writerow(["skyfield_tai_minus_utc_s", repr(float(TS_U.leap_offsets[-1]))])
    for name, (satrec, epoch_dt) in SATS.items():
        w.writerow(["dut1_s_at_epoch_" + name, f(utc_time(TS_U, epoch_dt).dut1, 7)])
        if TS_P is not None:
            _, x, y = utc_time(TS_P, epoch_dt).polar_motion_angles()
            w.writerow(["polar_motion_xy_arcsec_at_epoch_" + name, "%.4f %.4f" % (x, y)])
    w.writerow(["m_variant_dut1_check_s", f(utc_time(TS_M, datetime.datetime(2006, 6, 25, 12, 0, 0)).dut1, 9)])
    fh.close()


if __name__ == "__main__":
    assert sgp4.api.accelerated, "python-sgp4 must run its compiled (official C++) implementation"
    make_meta()
    make_states()
    make_looks()
    make_sun_moon()
    make_stars()
    make_illumination()
    make_passes()
    print("reference fixtures written to", RES)
