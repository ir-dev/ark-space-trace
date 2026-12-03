# orbit-core: the science, its simplifications, and how it was checked

This document belongs to the `orbit-core` module (`ark.spacetrace.orbit`). It states what the
module computes, every simplification it makes with the size of its effect, and what was measured
when the module was validated. Numbers marked **measured** come from the JUnit suite
(`./gradlew :orbit-core:test`); each test writes them to
`orbit-core/build/reports/validation/*.txt`, so they can be regenerated at any time. Numbers
marked **bound** are worst cases derived from the stated physics, not measurements.

The audience of the app is children and parents. The honest summary for them is:

* The app shows where a catalogued satellite is **predicted** to be, from public orbital elements.
  It is a prediction of a model, not a measurement of the satellite.
* Fresh elements for a low orbit are typically good to about a kilometre at their epoch and get
  worse by roughly one to a few kilometres per day (literature figures, see section 9; they are
  not guarantees and this module cannot check them).
* The module adds errors of its own that are much smaller than that: well under 1 km in position
  and well under 0.01 degrees in the sky for a satellite, under 0.02 degrees for the Sun and the
  stars, about 0.3 degrees for the Moon (sections 3 to 5).

## 1. Pipeline

```
GP / OMM numeric fields (GpElements)
   |  GpValidation: theory = SGP4, frame = TEME, time = UTC, centre = EARTH, EPHEMERIS_TYPE = 0,
   |                finite numbers, 0 <= e < 1, mean motion > 0        -> else Sgp4Init.Rejected
   v
sgp4init (WGS-72, opsmode 'a')                 Sgp4Propagator.create
   v
sgp4(t - epoch)  ->  position, velocity in TEME [km, km/s]             propagate / propagateInto
   |                 or a typed Sgp4Error (reference codes 1..6, NON_FINITE, TIME_OUT_OF_RANGE)
   v
R3(GMST, IAU-82, UT1 := UTC)  ->  Earth-fixed position and velocity    Frames.temeToEcef
   |-> WGS-84 sub-point latitude, longitude, height                    Frames.ecefToGeodetic
   |-> observer (WGS-84) -> east/north/up -> azimuth, elevation,
   |   range, range rate                                               Topocentric.look
   '-> Sun (low-precision almanac model) -> conical Earth shadow       Shadow.illumination
StateCalculator.compute does all of it for one instant, inside PropagationBounds.
PassPredictor.search sweeps a window of 1 to 72 hours for passes.
```

Units and frames are part of every public name (`positionTemeKm`, `velocityEcefKmS`,
`azimuthDeg`, ...). Every result is either a value whose numbers are all finite or a typed
refusal; no API returns NaN or infinity to say "not available" (section 8).

## 2. SGP4

### 2.1 What the port is

`ark.spacetrace.orbit.sgp4.Sgp4Funcs` is a function-by-function port of the official reference
implementation, `SGP4.cpp` ("SGP4 Version 2020-07-13", file dated 2021-09-21), the companion code
of Vallado, Crawford, Hujsak and Kelso, *Revisiting Spacetrack Report #3*, AIAA 2006-6753, as
distributed by CelesTrak. Vallado's names, statement order and comments are kept; all arithmetic
is in doubles. It was not written from memory or from the equations.

* Gravity constants: **WGS-72** (`getgravconst(wgs72)`: radius 6378.135 km, mu 398600.8 km^3/s^2,
  J2 0.001082616, J3 -0.00000253881, J4 -0.00000165597).
* Operation mode: **'a'** (AFSPC) by default, which CelesTrak recommends for matching USSF data;
  'i' is selectable.
* Both branches are present: near-Earth SGP4 and deep-space SDP4 (period >= 225 minutes) with
  lunar-solar terms and the 12-hour and 24-hour resonance integrators.

The deliberate differences from the C++ source are listed in the header of `Sgp4Funcs.kt`. None
changes a computed number. The two that matter to users of the module:

* `sgp4()` never writes to the satellite record. The C++ code stores the state of the deep-space
  resonance integrator in the record between calls; here it lives in a per-caller `Sgp4Scratch`.
  A propagator is therefore immutable and can be shared by threads. **Measured**: restarting the
  integrator from the epoch on every call gives bit-identical states to continuing it (666 states);
  8 threads sharing 3 propagators (near-Earth, 24-hour resonant, 12-hour resonant) over 4000
  scrambled times each reproduce the single-threaded results bit for bit.
* Reference error code 5 ("sub-orbital epoch elements") is listed in `Sgp4Error` but never
  raised: the 2021 reference source has that check commented out, and so has the port.

### 2.2 Production input is numbers, not TLE text

`Sgp4Propagator.create` takes `GpElements` (parsed OMM fields) and calls `sgp4init` directly with
the unit conversions of the reference `twoline2rv`: `no_kozai = MEAN_MOTION / (1440 / 2 pi)`
[rad/min], angles times `pi/180`, epoch as days since 1949 December 31 00:00 UTC. There is no TLE
parser in the main sources. A port of `twoline2rv` (including an emulation of its `sscanf`
conversions) exists in the test sources only, to read the official verification file.

Catalogue numbers are `Long` (up to 9 digits) end to end and never enter the mathematics.
**Measured**: identical states for the IDs 5, 99 999, 100 000, 270 000 123 and 999 999 999.

**Measured** (OMM route against TLE route, all 33 verification cases, `OmmPathTest`):

| | states | max position difference | max velocity difference |
|---|---|---|---|
| near-Earth | 158 | 0 (bit-identical) | 0 (bit-identical) |
| deep-space | 508 | 4.1e-6 km (object 23333, e = 0.973) | 1.8e-9 km/s |

The deep-space difference has one cause: `twoline2rv` builds the epoch as a Julian date in two
doubles and adds them, which keeps about 40 microseconds (largest difference found: 19.8
microseconds), while the OMM route keeps the microsecond. Near-Earth SGP4 does not use the epoch
at all. The six error rows give identical codes on both routes, and the one case the reference
code cannot start (33334) is refused at creation.

### 2.3 Verification against the official vectors

`SGP4-VER.TLE` (33 cases, including the designed error cases) is run exactly as the reference
driver `TestSGP4.cpp` runs it.

| reference | rows | max position difference | max velocity difference |
|---|---|---|---|
| official `.e` ephemeris files (printed to 1e-8 km, 1e-9 km/s), 32 files | 640 | 4.999e-9 km | 4.997e-10 km/s |
| official C++ compiled locally, printed with 17 significant digits, opsmode 'a' | 666 | 2.751e-8 km (object 20413 at 3.5 years) | 1.109e-12 km/s |
| same, restricted to 10 days from the epoch | 565 | 1.164e-10 km | 5.3e-15 km/s |
| same, opsmode 'i' | 666 | 2.751e-8 km | 1.103e-12 km/s |

The differences from the `.e` files are the rounding of the printed files (half a unit of the
last printed digit). The differences from the C++ build are the last-bit differences between the
JVM's and the C library's `sin`/`cos`/`atan2`/`fmod`, amplified over time. The C++ reference was
built with `clang++ -O0 -ffp-contract=off` from `orbit-core/tools/reference/cpp_driver/sgp4_ver_driver.cpp`, a
transcription of the `TestSGP4` loop that prints full precision.

Error cases: 7 rows carry an error in the C++ run and the port returns the same code at the same
time in each: 22312 (code 1 at 494.2 min), 28350 (1 at 1560), 28872 (6 at 55), 29141 (6 at 440),
33333 (4 at 25), 33334 (3 at the epoch), second 20413 (6 at 1 844 345).

Two facts about the official files that the tests account for: 20413 appears twice in the TLE
file, so `20413.e` holds the last run; and the epoch row of `33334.e` is the last row of the
previous case, because the epoch call fails and the driver prints stale values.

### 2.4 WGS-72 inside SGP4, WGS-84 for the observer

GP elements are mean elements fitted by the US Space Force with the SGP4 theory and WGS-72
constants. They only reproduce the orbit when propagated with the same theory and constants. The
observer, on the other hand, comes from GPS/Android and is a WGS-84 position. The module keeps
the two apart: WGS-72 exists only inside `sgp4`; the TEME state vector in kilometres is the
interface; everything from there on (sub-point, observer, horizon) is WGS-84
(a = 6378.137 km, 1/f = 298.257223563).

**Measured** (`wgs72IsNotInterchangeableWithWgs84InsideSgp4`): running SGP4 on WGS-84 constants
instead would move the five fixture orbits by 0.011 to 0.071 km at the epoch and by up to
0.27 km after 7 days (low orbits; 0.011 km for the geostationary one, 0.077 km for the Molniya).
The app never does this; the number shows the size of the mistake it avoids.

### 2.5 Things SGP4 itself does not give

* **Velocity is not exactly the derivative of position.** The theory's periodic terms are not
  differentiated completely. **Measured** against a central difference of the position: up to
  4e-5 km/s for the low and geostationary fixtures and 1.15e-3 km/s near the perigee of the
  Molniya; the same numbers come out of python-sgp4 (the official C++). `rangeRateKmS` inherits
  this (measured 1.4e-4 km/s for the fixtures over Madrid). It is far below anything the app shows.
* **No manoeuvres, no real atmosphere.** A satellite that manoeuvres after the element epoch, or
  a low object in a geomagnetic storm, is simply somewhere else. Nothing in an element set says so.
* **Not valid forever.** See section 7.

### 2.6 Time span guard

Times farther than 100 Julian years (52 596 000 minutes) from the epoch are refused with
`Sgp4Error.TIME_OUT_OF_RANGE` before any arithmetic. Reason: the deep-space resonance integrator
steps from the epoch in 720-minute steps, so without a limit a wild time argument (for example
1e15 minutes) keeps it busy for hours; the randomised test found exactly that. **Measured**: the
worst accepted case (100 years, deep-space) takes milliseconds. The limit is a guard against
runaway input and far outside the bounds of section 7.

## 3. Time and frames

### 3.1 Time scales

Every `Instant` in the API is UTC. Nothing depends on a time zone or on local midnight
(**measured**: identical pass lists under five default time zones from UTC-11 to UTC+14).

| simplification | effect |
|---|---|
| **UT1 := UTC** for the Earth's rotation | **Bound**: \|UT1 - UTC\| < 0.9 s by the definition of UTC, i.e. up to 13.5 arcsec of rotation, 0.42 km at the equator on the ground, 0.0038 deg of longitude. **Measured** against Skyfield with real UT1 (fixtures with UT1 - UTC = +0.042, +0.090 and +0.196 s): Earth-fixed position off by up to 0.097 km for low orbits and 0.60 km at geostationary distance (the same 8.2e-4 deg of longitude); look angles off by up to 0.0044 deg; pass rise/set times off by up to 0.14 s; maximum elevation off by up to 0.008 deg. UT1 - UTC is about +0.08 s at the time of writing (December 2026). |
| **No leap-second table.** `Instant` has none; intervals are differences of UTC clock readings | An interval that contains a leap second is 1 s short, about 7.5 km along the track of a low orbit. The reference SGP4 code and the element sets have the same convention (the epoch is a UTC date, elapsed time is 86400 s per day), so this only matters when a prediction is made across a leap second. None has occurred since 2016-12-31 and none is scheduled (IERS Bulletin C 72, July 2026: none at the end of December 2026). If one is ever announced, predictions spanning it are off by up to 1 s until elements from after it are loaded. |
| **TT = UTC + 69.184 s** (constant) for the Sun, Moon and star models | Exact since 2017-01-01. Before that the true offset was smaller by up to a few seconds (5 s in 2000), which moves the Moon by under 0.001 deg and the Sun and stars by far less. |
| An OMM epoch second "60" is refused | GP epochs do not fall on a leap second; `OmmTime.parseEpoch` rejects it instead of guessing. |

### 3.2 TEME to Earth-fixed

SGP4 works in TEME: the true equator of date with the *mean* equinox (more exactly, the
"uniform equinox" that results from applying only the mean sidereal time). The conversion is

    r_ecef = R3(GMST) r_teme            v_ecef = R3(GMST) v_teme - omega x r_ecef

with GMST from the IAU-82 expression (the `gstime` of the reference code, Vallado eq. 3-45) and
omega = 7.29211514670698e-5 rad/s. GMST, not apparent sidereal time, is correct here: the equation
of the equinoxes is already "inside" TEME. Rotating by apparent sidereal time is a known mistake
worth up to about 1.1 arcsec times cos(obliquity) of longitude; the module does not make it, and
the agreement with Skyfield below (which goes TEME -> GCRS -> ITRS through the full IAU 2000A
chain) confirms the choice.

| simplification | effect |
|---|---|
| **Polar motion neglected** (the result is the pseudo Earth-fixed frame, used as ITRF) | **Bound**: the pole has stayed within 0.6 arcsec of its reference position, at most 18 m on the ground. **Measured** against Skyfield with IERS polar motion (x 0.06 to 0.23 arcsec, y 0.31 to 0.36 arcsec at the fixture epochs): sub-point latitude off by up to 1.04e-4 deg (11.6 m), height by 0.04 m; the total difference from the full model is still dominated by UT1 (0.607 km at geostationary distance, look angles 0.0044 deg). |
| **TEME "of date"** is assumed | The standard reading of GP data. If an element set were TEME "of epoch", the difference would be precession over the propagation interval, about 0.14 arcsec per day. |
| **Sun, Moon and star vectors are computed in the mean equator and equinox of date and used as TEME** | The two frames differ by nutation in obliquity (up to 9.2 arcsec) and by the projection of the nutation in longitude (up to 6.8 arcsec): under 0.004 deg, below the accuracy of the Sun and Moon models themselves. |
| **Sidereal-time resolution** | The IAU-82 polynomial is evaluated in seconds of time near 1e9, where a double resolves 1.2e-7 s: the rotation angle is quantised at about 9e-12 rad, 0.06 mm at 6800 km. `Frames.gmstRad(jd: Double)` additionally loses about 40 microseconds in the Julian date; the frame conversions use the `Instant` form, which does not. |

**Measured** against Skyfield forced to this module's model (UT1 := UTC, no polar motion; 45
states of 5 orbits from 12 hours before to 7 days after the epoch):

| quantity | max difference |
|---|---|
| TEME position / velocity vs python-sgp4 | 7.7e-10 km / 8.3e-13 km/s |
| Earth-fixed position / velocity | 2.3e-6 km / 6.2e-8 km/s |
| sub-point latitude / longitude | 3.4e-8 deg / 1.9e-8 deg |
| sub-point height | 4.1e-7 km |

### 3.3 Geodesy and the local horizon

* Observer and sub-point use the WGS-84 ellipsoid. `ecefToGeodetic` is Bowring's iteration on
  the reduced latitude written with `atan2`. **Measured**: round trip over 13 latitudes (both
  poles included) x 9 longitudes (antimeridian included) x 9 heights from -0.43 km to the
  Moon's distance: 2.1e-14 deg, 7.1e-15 deg, 5.8e-11 km.
* Heights are above the **ellipsoid**. A height above mean sea level differs by the geoid
  undulation, at most about 0.1 km; for a satellite 1000 km away that is at most 0.006 deg in
  elevation, usually far less.
* "Up" is the ellipsoid normal. Azimuth is from **true** north (not magnetic), clockwise, in
  [0, 360). At the exact zenith or nadir the azimuth is defined as 0. At a pole the observer's
  longitude defines "north" (the limit along that meridian), so results are continuous with an
  observer a metre away.
* Longitude outputs are in (-180, +180]; any finite longitude is accepted as input.

**Measured** against Skyfield, model-matched (287 rows: 5 orbits x 7 times x 7 observers
including 89.9 N, 89.9 S, the equator, both sides of the antimeridian and the southern
hemisphere, plus constructed overhead and due-north geometries; highest elevation in the set
90.00000 deg, azimuths on both sides of north):

| quantity | max difference |
|---|---|
| direction on the sky | 3.1e-7 deg |
| range | 1.6e-6 km |
| range rate | 3.7e-8 km/s |

Against Skyfield's defaults (real UT1) the direction differs by up to 0.0044 deg and the range by
up to 0.087 km; that is the UT1 simplification of section 3.1, not a geometry error.

Closed-form checks (`GeometryTest`): the cardinal directions, the azimuth wrap just east and west
of north (never 360, never negative, down to denormal offsets), zenith and nadir, observers at
both poles, mirror symmetry across the antimeridian, a real ground track crossing it, the exact
plane geometry of an equatorial observer (horizon at `acos(a/r)`, tangent range, a target behind
the Earth at elevation -90 deg), range never shorter than the height difference (2000 random
pairs), and Vallado's GMST example 3-5.

### 3.4 Not modelled in the geometry

| omitted | effect |
|---|---|
| **Atmospheric refraction** | Objects appear higher than computed: about 0.57 deg at the horizon, 0.17 deg at 5 deg, 0.09 deg at 10 deg, under 0.02 deg above 45 deg (standard atmosphere). All elevations are geometric. Rise and set times are for the geometric horizon; optically a low-orbit satellite clears the horizon some 10 to 20 s earlier, where it is practically invisible anyway. |
| **Terrain and buildings** | The horizon is a flat plane at the observer. `PassSearchConfig.horizonDeg` can raise it uniformly. |
| **Light time and aberration** | The direction is geometric (as is Skyfield's for satellites). **Bound**: v/c, i.e. up to 0.0015 deg for a low orbit and 0.0006 deg at geostationary distance. |

## 4. Sun, Moon and stars

These exist to draw a sky chart, to decide whether the sky is dark and to place the Earth's
shadow. They are low-precision by design.

### 4.1 Sun

Model: the low-precision formulae of the *Astronomical Almanac* as given by Vallado (2013),
Algorithm 29 (mean longitude, mean anomaly, two-term equation of centre, mean obliquity). Published
accuracy: 0.01 deg between 1950 and 2050.

**Measured** against JPL DE421 through Skyfield:

| comparison | max difference |
|---|---|
| geocentric direction vs apparent place in the true equator and equinox of date, 617 dates 2000-2040 | 0.0134 deg |
| geocentric distance, same dates | 8.0e-5 (relative) |
| topocentric azimuth/elevation, 7 observers x 60 dates 2024-2028 | 0.0101 deg on the sky |

The first number includes the frame difference of section 3.2 (the model is in the mean equator
and equinox, the reference in the true ones). At 0.013 deg the time of sunrise or of the end of
twilight moves by a few seconds.

### 4.2 Moon

Model: Vallado (2013), Algorithm 31 (the Almanac's truncated series: 6 terms in longitude, 4 in
latitude, 4 in parallax). Published accuracy: 0.3 deg in longitude, 0.2 deg in latitude.

**Measured** against DE421: geocentric direction within 0.332 deg (617 dates 2000-2040), distance
within 0.33 %; topocentric direction within 0.244 deg and distance within 1039 km (7 observers x
60 dates). The Moon's disc is 0.5 deg wide, so on a sky chart it is drawn within its own width of
the right place. This is **not** good enough for eclipses, occultations or moonrise times to the
minute, and the app must not present it as such. Lunar phase and brightness are not computed.

### 4.3 Bright stars

Data: the 58 stars with V <= 2.10 of the Yale Bright Star Catalogue, 5th revised edition
(Hoffleit & Warren 1991, CDS catalogue V/50): J2000 position, proper motion, V magnitude. The
table `BrightStarData.kt` is generated by `orbit-core/tools/reference/make_stars.py` from the catalogue file, which
also cross-checks each proper name against the catalogue's Bayer designation. Excluded on
purpose: HR 5460 and HR 4731 (the fainter components of Alpha Centauri and Alpha Crucis, 0.1
arcmin from the brighter ones) and HR 5958 (T Coronae Borealis, a recurrent nova listed with its
1866 outburst magnitude).

Provenance: the copy used was downloaded on 2026-12-02 from
`http://tdc-www.harvard.edu/catalogs/bsc5.dat.gz` (sha256 of the `.gz`
`0471ced07fc241e625613baa689b2fa5f4b59fd733f731003e57d2d436036cdb`), because the CDS FTP paths
returned an error page that day. **Licence note for the owner**: the catalogue's read-me carries
no licence text. The data (58 rows of positions and magnitudes) are facts published for general
astronomical use and are redistributed widely, but that is an observation, not a licence. The
owner should confirm before release; the table is small enough to regenerate from another source
(for example Hipparcos) with the same script structure if needed.

Model: J2000 position + linear proper motion -> IAU 1976 precession (Lieske et al. 1977) to the
mean equator and equinox of date -> Earth-fixed with GMST -> observer azimuth/elevation.
Neglected: nutation (under 0.004 deg after the GMST step), annual aberration (up to 0.0057 deg),
light deflection, parallax (under 0.0003 deg even for Alpha Centauri), refraction.

**Measured** against Skyfield apparent places built from the same catalogue values (58 stars x 4
observers x 4 dates from 2015 to 2035, 928 rows): within 0.0080 deg (model-matched) and 0.0084 deg
(real UT1). For "is my phone's compass pointing at Vega" this is two orders of magnitude better
than the phone.

`BrightStars.look` returns range 0.0 and range rate 0.0, documented as "not applicable": a star
has no usable distance here, and the module does not return infinity.

## 5. Earth shadow and visibility

Model (`Shadow`): the Sun is a disc of radius 695 700 km, the Earth a sphere of radius
6378.137 km without atmosphere. Seen from the satellite, with a the angular radius of the Sun, b
that of the Earth and c the angle between their centres: c >= a + b is `SUNLIT`, c <= b - a is
`UMBRA`, in between is `PENUMBRA` (Montenbruck & Gill, *Satellite Orbits*, section 3.4.2). Beyond
the tip of the umbra cone (1.384 million km) the Earth cannot cover the Sun and the state is
`PENUMBRA`. A position inside the Earth or non-finite input gives `UNKNOWN`, never a guess.

The pass predictor needs a single instant for "enters the shadow". It uses the zero of the
**Sun-centre margin** c - b, the middle of the penumbra: the moment the Earth's limb crosses the
centre of the solar disc. This is also the criterion of Skyfield's `is_sunlit`.

| simplification | effect |
|---|---|
| Spherical Earth of equatorial radius | The polar radius is 21.4 km smaller. A satellite grazing the shadow over high latitudes crosses the real edge up to about 3 s (21 km at 7.5 km/s) later or earlier. |
| No atmosphere | Refraction bends sunlight into the geometric shadow and extinction dims it outside: a real satellite fades over several seconds around the computed instant. |
| Low-precision Sun | 0.013 deg of Sun direction is 0.2 s of a low orbit's motion. |
| Brightness is not modelled | No magnitudes, no phase angle, no flares. "Sunlit" is a necessary condition for seeing a satellite, not a prediction that it will be bright enough. |

**Measured** against Skyfield `is_sunlit` sampled every second (`IlluminationTest`): 12
transitions (6 entries, 6 exits) of three low orbits; the module's mid-penumbra instant lies
inside Skyfield's one-second bracket or at most 0.18 s outside it; of 492 samples around the
transitions none is `SUNLIT` where Skyfield says dark or `UMBRA` where Skyfield says lit, and
170 fall in the penumbra. The sunlit flag of all 45 reference states agrees. An ISS-like orbit two
days before an equinox spends 37.7 % of a day in the umbra with 31 umbra boundaries in 24 hours,
as expected for 15.5 revolutions.

Sky darkness (`SkyDarkness`) is the geometric elevation of the Sun's centre at the observer; the
default threshold for "dark enough" is the end of civil twilight, -6 deg.

`PassVisibility` combines three geometric conditions and nothing else: the object is sunlit, the
observer's sky is dark, the object is at or above `visibleMinElevationDeg` (default 10 deg).
`LIKELY_VISIBLE` therefore means "geometrically possible to see". Weather, city lights, the
object's size and attitude are outside the model, and the app's wording should say so.

## 6. Pass prediction

`PassPredictor.search(propagator, observer, from, config, isCancelled)` finds the stays above
`horizonDeg` in a window of 1 to 72 hours (clamped; non-finite gives 48).

1. **Bounds first.** A window starting outside `PropagationBounds` is refused
   (`Failed`, span `UNSUPPORTED`). A window that runs past the limit is cut there and the result
   says so (`truncated`, `BOUNDS_CLIPPED`, span `STALE`).
2. **Coarse grid.** The elevation is sampled with a step of 1/120 of the period of a circular
   orbit at the perigee height, clamped to 20 to 600 s: 46 s for an ISS-like orbit, 600 s for a
   geostationary one. Using the perigee height keeps the step short enough for the fast part of
   an eccentric orbit.
3. **Crossings.** A sign change between two samples is refined by bisection to a bracket of
   0.05 s, so a reported rise or set is within 0.025 s of the model's crossing.
4. **Short passes and short dips.** Every local maximum of the samples that stays below the
   horizon is refined by a golden-section search between its neighbours (and every local minimum
   that stays above it likewise). If the refined maximum is above the horizon, the pass is
   bracketed and its rise and set are refined. This is done for every such extremum, not only
   for those near the horizon: with a raised horizon a pass near the zenith can last a few
   seconds while the neighbouring samples are tens of degrees lower. Elevation has about one
   maximum per revolution, so this costs a few hundred evaluations per day.
5. **Each pass.** A grid of at most 60 s over the pass gives the culmination (refined by
   golden-section search to 0.1 s) and the sunlit, dark-sky and high-enough intervals (each
   transition refined by bisection to 0.05 s). `visibleIntervals` is their intersection.
6. **Window edges.** A pass under way at the window start has `rise = null`,
   `inProgressAtStart`; one still under way at the end has `set = null`, `continuesPastWindow`;
   its culmination is the highest point *inside* the window. One pass covering the whole window
   sets `alwaysAboveHorizon` (a geostationary satellite); no pass at all in a searched window
   sets `neverAboveHorizon`.
7. **Limits.** The window is swept in time order and every pass is completed before the sweep
   moves on. When the search stops early (`maxPropagations`, `maxPasses`, or SGP4 stops giving
   states, for example because the object decays), the result holds every pass up to the
   reported `windowEnd`, `truncated` is true and `truncation` says why. `isCancelled` is polled
   every 16 SGP4 evaluations and gives `Cancelled`.

Assumptions and limits:

* At most one elevation extremum per two grid steps. True for every orbit tried; an object whose
  elevation oscillates faster than that (none is known to the author) could hide a pass.
* A feature shorter than the per-pass grid (60 s or less) that begins and ends between two grid
  points, such as a sunlit glimpse of under a minute in the middle of an otherwise dark pass, can
  be missed. Shadow entry and exit are single events per pass in practice.
* Everything of sections 3.4 and 5 applies: geometric horizon, no refraction, no brightness.
* The result is only as good as the elements. A pass time is a statement about the model.

**Measured** (`PassPredictorTest`):

| check | result |
|---|---|
| vs Skyfield `find_events`, model-matched, 45 passes (ISS-like/Madrid 48 h, polar/Sydney 48 h, 06251/Madrid 24 h, ISS-like/antimeridian 36 h, Molniya/Madrid 72 h); Skyfield's events refined to 1e-4 s on Skyfield's own altitude | same passes; rise/set within 0.023 s; culmination time within 0.018 s; maximum elevation within 1e-5 deg; rise/set azimuth within 0.0036 deg |
| same, against Skyfield defaults (real UT1) | rise/set within 0.144 s; maximum elevation within 0.0077 deg |
| vs a brute-force scan through the public state API (1 s grid), 9 cases, horizons 0 to 40 deg, both poles, 42 passes of which 3 cut by a window edge | same passes in every case; rise/set within 0.024 s |
| grazing passes built by moving the observer until a pass peaks at 0.2, 0.05, 0.02, 0.005 and 0.001 deg (shortest 6.5 s; grid step 46 s), 7 grid phases each | found in 35 of 35 searches, times within 0.022 s; peaks of -0.001, -0.02 and -0.2 deg: no pass reported |
| horizon raised to 60, 80, 83 and 83.45 deg under an 83.49 deg pass, 4 grid phases each | found in 16 of 16; nothing at 83.6 deg |
| window start shifted by 0.5 s to 5.6 h | same passes, times within 0.039 s |
| budget of 1 to (needed - 1) evaluations | always `truncated`; the passes reported are exactly the first passes of the full answer, complete up to `windowEnd` |
| object 28872, which decays 50 to 55 minutes after its epoch | `truncated`, `PROPAGATION_ERROR`, `DECAYED`; a window starting after the decay is `Failed` with the error |
| visibility of 114 passes: every sunlit and visible interval checked every 2 s against the state API | all consistent; 31 interior interval edges confirmed as real transitions; labels seen: 85 sky too bright, 13 not sunlit, 8 low only, 8 likely visible |

Cost (**measured** on the test JVM, section 10): a 48-hour search for a low orbit uses 5106 SGP4
evaluations and about 1.4 ms; a geostationary object that never rises uses 337. The default
budget is 200 000.

## 7. Propagation bounds

`PropagationBounds` classifies |time - epoch|, past and future alike, boundaries inclusive:

| regime (SGP4's own split at a period of 225 min) | FRESH | AGING | STALE | UNSUPPORTED |
|---|---|---|---|---|
| near-Earth | up to 3 days | up to 7 days | up to 14 days | beyond |
| deep-space | up to 14 days | up to 30 days | up to 60 days | beyond |

`StateCalculator` and `PassPredictor` refuse `UNSUPPORTED` times and label everything else.

**Element age is a freshness signal, not a calibrated error.** The thresholds are a product
policy with this reasoning behind it, and nothing more:

* GP element sets for tracked low-orbit objects are normally reissued from several times a day to
  every few days; a set older than a week usually has a successor that should be used instead.
* SGP4's error grows mainly along the track and mainly through drag, which depends on the
  object and on solar activity; the same age can mean 2 km for one object and 200 km for
  another. High orbits have no drag to speak of and degrade much more slowly, hence the longer
  limits for the deep-space regime.
* After a manoeuvre, elements of any age are wrong, and nothing in them says so.

Because of this the module does **not** convert age into kilometres or degrees.

**No covariance, no uncertainty ellipses.** A GP/OMM element set carries no covariance. An error
ellipse or a "plus or minus" drawn around a predicted position would have to be invented, so the
module offers none and the app should not draw one. What can be shown honestly is the label
(`FRESH`, `AGING`, `STALE`) and the age itself.

Validation of the bounds: both regimes at every boundary, one microsecond either side, past and
future; and the regime derived from the elements alone equals SGP4's own decision for all 37
element sets in the suite.

## 8. Refusals instead of NaN

| input | result |
|---|---|
| MEAN_ELEMENT_THEORY other than SGP4 (for example "SGP4-XP") | `Rejected(UNSUPPORTED_THEORY)` |
| REF_FRAME other than TEME / TIME_SYSTEM other than UTC / CENTER_NAME other than EARTH | `UNSUPPORTED_FRAME` / `UNSUPPORTED_TIME_SYSTEM` / `UNSUPPORTED_CENTER` |
| EPHEMERIS_TYPE given and not 0 (4 is how SGP4-XP sets are marked) | `UNSUPPORTED_EPHEMERIS_TYPE` |
| any numeric field NaN or infinite | `NON_FINITE_FIELD` |
| eccentricity outside 0 <= e < 1; mean motion <= 0 | `INVALID_ECCENTRICITY`; `INVALID_MEAN_MOTION` |
| SGP4 cannot produce a state at the epoch itself | `INIT_FAILED` |
| propagation fails | `StateResult.Failed` with reference code 1, 2, 3, 4 or 6, `NON_FINITE`, or `TIME_OUT_OF_RANGE` |
| observer latitude outside -90..90 or non-finite | `InvalidObserver` / `Failed` / `null` (stars) / `IllegalArgumentException` (`SunModel.look`, `MoonModel.look`, `SkyDarkness`) |

Keyword comparison ignores case and surrounding blanks; an absent EPHEMERIS_TYPE (`null`) is
accepted as 0. Angles of an element set are not range-checked: SGP4 is periodic in them.

**Measured** (`randomElementSetsNeverLeakNaN`): 4000 random element sets that pass the static
checks but are physically wild (eccentricities up to 1 - 1e-13, mean motions from 0.001 to 100
revolutions per day, large drag terms of both signs, angles far outside 0 to 360), each
propagated to ten times from 0 to the largest double: 3012 initialise and 988 are refused
(`INIT_FAILED`); 19 129 finite states and 10 991 typed errors of six kinds; no NaN or infinity
in any result, including the sub-point and look angles.

The low-level mathematical functions (`Topocentric.enu`, `Frames.temeToEcef`,
`Frames.geodeticToEcef`, `Vec3` arithmetic) are ordinary arithmetic: non-finite input gives
non-finite output. The guarantee above is for the result types (`Sgp4Init`, `StateResult`,
`ObjectStateResult`, `PassSearchResult`, `Illumination`, `Geodetic` from `ecefToGeodetic`).

## 9. What was not validated

* **Nothing was compared with a real observation.** Every reference is another computation. The
  accuracy of GP elements themselves (commonly quoted: about 1 km at the epoch for low orbits,
  growing by 1 to 3 km per day, much more for objects under strong drag; see Vallado et al. 2006
  and Kelso 2007 for measured cases) is taken from the literature and is not checked here.
* **Skyfield is not an independent SGP4.** It runs the same official C++ through python-sgp4. The
  independent evidence for the propagator is the official `.e` files and the local C++ build
  (section 2.3). Skyfield is independent for everything after the TEME state: frames, geodesy,
  topocentric geometry, Sun, Moon, stars, shadow and passes.
* **Two of the five fixture orbits are synthetic** (`ISS_LIKE`, `POLAR_LEO`: plausible invented
  numbers, labelled as such in `elements.csv`). The other three carry the numbers of official
  verification cases. No live catalogue data was downloaded.
* The polar-motion column set covers states and look angles only; the Sun, Moon, star and pass
  comparisons use the model-matched and default column sets.
* Reference dates run from 2000 to 2040 (Sun, Moon), 2015 to 2035 (stars) and 2006 and 2025
  (satellites). Skyfield's built-in Earth-orientation table ends in January 2027; after that its
  UT1 is a prediction.
* The benchmark ran on a desktop JVM, not on an Android device.

## 10. Performance

`Sgp4Propagator.propagateInto` writes into a caller-supplied array. **Measured**
(`benchmarkOfTheBulkPath`, best of 5 runs of 1e6 calls after warm-up, OpenJDK 21.0.8, Apple
silicon, with other work running on the machine): 180 to 310 ns per near-Earth propagation and
330 to 460 ns per deep-space propagation across the runs of this session, and 0 bytes allocated
per call in both regimes (deep-space with a reused `Sgp4Scratch`). These are JVM numbers; ART on
a phone will be slower by a device-dependent factor and must be measured there.

## 11. Reproducing the reference data

```
uv venv .venv && uv pip install --python .venv -r orbit-core/tools/reference/requirements.txt
.venv/bin/python -I orbit-core/tools/reference/make_reference.py      # writes orbit-core/src/test/resources/reference/*.csv
python3 orbit-core/tools/reference/make_stars.py                      # regenerates BrightStarData.kt and stars_catalog.csv
clang++ -std=c++17 -O0 -ffp-contract=off -Ireference/sgp4-cpp/SGP4/SGP4 \
    orbit-core/tools/reference/cpp_driver/sgp4_ver_driver.cpp orbit-core/tools/reference/sgp4-cpp/SGP4/SGP4/SGP4.cpp -o build/sgp4_ver_driver
```

| item | version / identity |
|---|---|
| Skyfield | 1.55 |
| python-sgp4 | 2.27 (compiled official C++, `sgp4.api.accelerated == True`) |
| NumPy / jplephem / Python | 2.5.5 / 2.24 / 3.12.14 |
| JPL DE421 (`de421.bsp`, fetched by Skyfield's loader, 16 788 480 bytes, covers 1899 to 2053) | sha256 `a20a7139da04cbc462454634918e9a9ca69127044e2cc9d4f9c16e238d2deedc` |
| IERS `finals2000A.all` (polar motion for the "p" columns, from datacenter.iers.org, 2026-12-02) | sha256 `341b52348ea8ce02ca137744a7072c60504fc27d69a2a57b02d891daaa8ccfe4` |
| IERS Bulletin C 72 and `Leap_Second.dat` (no leap second through December 2026) | `orbit-core/tools/reference/iers/` |
| Yale BSC5 | see section 4.3 |

The three column sets of the fixtures: `m_` Skyfield with a time scale in which UT1 equals UTC and
without polar motion (this module's model); `u_` Skyfield defaults (real UT1, no polar motion);
`p_` real UT1 and IERS polar motion. `de421.bsp` and `finals2000A.all` are inputs of the
generator only; they are not needed to build or test the module and should not be added to the
app repository (17 MB and 4 MB).

## 12. References

1. D. A. Vallado, P. Crawford, R. Hujsak, T. S. Kelso, "Revisiting Spacetrack Report #3",
   AIAA 2006-6753, AIAA/AAS Astrodynamics Specialist Conference, Keystone, 2006. Code and
   verification files: https://celestrak.org/publications/AIAA/2006-6753/
2. F. R. Hoots, R. L. Roehrich, "Spacetrack Report No. 3: Models for Propagation of NORAD
   Element Sets", 1980.
3. D. A. Vallado, *Fundamentals of Astrodynamics and Applications*, 4th ed., Microcosm Press,
   2013 (GMST eq. 3-45 and example 3-5; Sun, Algorithm 29; Moon, Algorithm 31; TEME, section 3.7).
4. T. S. Kelso, "Validation of SGP4 and IS-GPS-200D Against GPS Precision Ephemerides",
   AAS 07-127, 2007.
5. T. S. Kelso, "A New Way to Obtain GP Data", CelesTrak, 2020 (OMM formats, catalogue numbers
   beyond five digits): https://celestrak.org/NORAD/documentation/gp-data-formats.php
6. CCSDS 502.0-B-3, *Orbit Data Messages* (the OMM keywords used by `GpElements`).
7. O. Montenbruck, E. Gill, *Satellite Orbits: Models, Methods and Applications*, Springer, 2000
   (shadow function, section 3.4.2).
8. *The Astronomical Almanac* (US Naval Observatory / HM Nautical Almanac Office), low-precision
   formulae for the Sun and the Moon.
9. J. H. Lieske, T. Lederle, W. Fricke, B. Morando, "Expressions for the precession quantities
   based upon the IAU (1976) system of astronomical constants", Astron. Astrophys. 58, 1, 1977.
10. D. Hoffleit, W. H. Warren Jr., *The Bright Star Catalogue*, 5th revised ed., 1991 (CDS V/50).
11. NIMA TR8350.2, *Department of Defense World Geodetic System 1984*, 3rd ed., 2000.
12. B. R. Bowring, "Transformation from spatial to geographical coordinates", Survey Review 23,
    323, 1976.
13. B. Rhodes, *Skyfield: High precision research-grade positions for planets and Earth
    satellites*, Astrophysics Source Code Library ascl:1907.024; and python-sgp4,
    https://pypi.org/project/sgp4/
14. W. M. Folkner, J. G. Williams, D. H. Boggs, "The Planetary and Lunar Ephemeris DE 421",
    JPL IPN Progress Report 42-178, 2009.
15. IERS Bulletin C 72 (July 2026) and IERS Earth orientation data, https://www.iers.org/
