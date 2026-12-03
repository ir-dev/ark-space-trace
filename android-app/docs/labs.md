# Learning labs: models, numbers and sources

Six small offline labs in the pure Kotlin module `:labs`, package `ark.spacetrace.learning.labs`.
They are teaching models. They are separate from the app's real-object tracking engine and are
never used to say where a real satellite is.

Run the tests: `./gradlew -q :labs:test` (JUnit 4, no Android, a few seconds).

## Shared rules

| Thing | Value |
|---|---|
| Earth | a perfect sphere, mean radius **R = 6371.0 km** |
| Gravity | point mass, **μ = 398600.4418 km³/s²** |
| Speed of light | 299 792.458 km/s (signal lab's delay only) |
| Internal units | km, s, km/s, W, Wh. Minutes and degrees only in names that say so (`…Minutes`, `…Deg`) |
| Angles on diagrams | measured at Earth's centre, clockwise from the top; a point is `(d·sin a, d·cos a)`; `y` is up |
| Determinism | no randomness, no clock: same input, same output |

**Bad input.** Every lab has a public `sanitize(...)`, and every entry point calls it first. A finite
value is clamped into its documented range, `±Infinity` clamps to the nearest end, and `NaN` becomes
the `default` preset's value. No public function returns `NaN` or `Infinity` (each test class has a
test that feeds `NaN`, `±Infinity`, `±1e300` and `0` to everything).

**Words.** Each result carries an explanation key (an enum implementing `LabExplanation`), which
the app maps to its own translated text, and `explain()`, the default English sentence. `describe()`
(power, distance, clean-space) adds the numbers in words. All default text is in sentences of at
most 20 words, checked by test, with a list of unkind words that must not appear. Each lab has
`limits: List<String>`: true, short statements of what it leaves out.

## Promises made by the lessons

Lessons 03, 07, 08, 09, 14 and 16 open a lab on its `default` preset and say what it will do.
`LessonPromisesTest` quotes each promise and holds the lab to it.

| Lesson | Promise | Delivered by |
|---|---|---|
| 03 orbit | "tells you in words what happens"; high start with little speed still falls back; more speed orbits; more still escapes; `too-slow`, `just-right`, `escape` | `OrbitLabResult.explain()`; outcomes go HITS_EARTH → ORBIT → ESCAPE as speed rises, at every height in range |
| 07 power | "move the satellite into sunlight or into shadow"; "in words how much power the arrays make and how full the battery is"; `long-eclipse`, `small-battery` | `PowerLab.indexOfNext(samples, from, sunlit)`; `PowerSample.describe()`; the presets (below) |
| 08 signal | "move the satellite … switch the relay on or off"; "in words whether the link is clear or blocked"; "only straight-line blocking by Earth"; `blocked`, `relay` | every `SignalExplanation` says "clear" or "blocked"; the presets use a 0° mask and differ only in the relay switch |
| 09 navigation | "add or remove distance circles"; "in words how many places fit all the circles" | `default` preset holds four beacons to add one at a time; `FixResult.explain()` says many, two or one |
| 14 distance | "the altitude and the distance in kilometres after each move"; altitude stays the same | `DistanceLabResult.altitudeKm`, `.slantRangeKm`, `.describe()` |
| 16 clean-space | "how long it might stay, and where it ends up"; "describes the result in words" | `CleanSpaceOutcome.howLongItStays`, `.whereItEndsUp`, `.summary`, `.describe()` |

---

## A. Orbit lab (`OrbitLab`)

**Idea.** Start at a height with a sideways speed. Too slow: it hits Earth. Fast enough: it
orbits. Faster still: it escapes.

**Model.** Two-body, point-mass gravity. Start at `(0, R + h)` moving in `+x`.

**Inputs.** `startAltitudeKm` 0–40 000 km, `sidewaysSpeedKmS` 0–12 km/s, `maxPoints` 8–4000.

**Equations.** With r₀ = R + h and q = r₀v²/μ = (v / v_circ)²:

| Quantity | Formula |
|---|---|
| circular speed | v_c = √(μ/r₀) |
| escape speed | v_e = √(2μ/r₀) = √2 · v_c |
| specific energy | ε = v²/2 − μ/r₀ = (μ/r₀)(q/2 − 1) |
| angular momentum | h = r₀v (the velocity is at right angles to the radius, so the start is an apsis) |
| semi-latus rectum, eccentricity | p = h²/μ = r₀q, e = \|q − 1\| |
| semi-major axis | a = r₀/(2 − q) |
| other apsis | r₀q/(2 − q) (the lowest point if q < 1, the highest if 1 < q < 2) |
| period | T = 2π√(a³/μ) |

Classification: q ≥ 2 (ε ≥ 0) → ESCAPE; else q < 1 and lowest point < R → HITS_EARTH; else ORBIT.

**Path and times.** Universal-variable Kepler formulation with Stumpff functions C(z), S(z), one
formula for ellipse, parabola, hyperbola and a straight fall:
z = αχ², α = (2 − q)/r₀, r = r₀ + (q − 1)χ²C, √μ·t = (q − 1)χ³S + r₀χ, position = f·r₀ + g·v₀
with f = 1 − χ²C/r₀, g = t − χ³S/√μ.
ORBIT: one closed lap (half the points evenly spaced in direction from Earth's centre, half in
eccentric anomaly, so both a tight curve near Earth and the far end of a long oval are smooth).
HITS_EARTH: up to the surface; `minutesUntilImpact` is the time of the last point.
ESCAPE: out to 6 × the start radius. `pathMinutes` gives the time of every path point.

**Rounding guards.** q within 1e-12 of 1 is exactly circular, within 1e-12 of 2 is exactly escape
speed; a lowest point less than 1e-9 km under the surface still clears it.

**Key numbers** (R = 6371.0 km).

| | |
|---|---|
| circular speed at 400 km | √(398600.4418/6771) = **7.6726 km/s** |
| escape speed at 400 km | **10.8507 km/s** |
| period at 400 km | 2π√(6771³/μ) = 5544.86 s = **92.41 min** |
| period at r = 42 164 km | **1436.06 min** |
| straight fall from 400 km | 5.005 min |
| slowest speed that still orbits from 400 km | 7.555 km/s |

The period at 400 km is often quoted as 92.6 min. That figure uses the equatorial radius
6378.137 km (it gives 92.56 min). With the mean radius 6371.0 km that the labs use, Kepler's third
law gives 92.41 min. The test shows both.

**Left out, and the effect.** Air (real objects below about 200 km soon come down; here a skim at
0 km is an orbit). Earth's spin (a real launch starts with up to about 0.46 km/s of free sideways
speed). Earth's flattening and the Moon's and Sun's pull (real orbits slowly turn and change
shape; here they repeat exactly). Engines and the rocket itself. Terrain.

**Tests** (`OrbitLabTest`, 20). Headline numbers with the arithmetic in comments; presets;
exactly circular, exactly escape speed, zero speed, altitude 0, the grazing boundary; apsides and
period against independent energy/angular-momentum formulas; every path point against the polar
conic equation r = r₀q/(1 + (q − 1)cos φ); impact time against the classical Kepler equation
M = E − e·sin E and the closed form for a straight fall; and an **independent RK4 integration** of
the same start state, compared at every path time for 11 cases. Tolerance 1e-6 km (1 mm): RK4 at
steps ≤ 1 s is expected to be good to about 1e-8 km over these paths, and the measured worst
difference is 2.7e-8 km (printed by the test).

## B. Power lab (`PowerLab`)

**Idea.** Solar arrays make power only in sunlight; a battery carries the satellite through
Earth's shadow.

**Model.** Circular orbit, r = R + h, T = 2π√(r³/μ), steady motion from orbit angle 0° (the middle
of the sunlit side; 180° is the midnight point). **Cylindrical shadow**: parallel sunlight, shadow
a cylinder of radius R with a sharp edge. With β the angle between the Sun's direction and the
orbit plane, the satellite is in shadow when cos θ < 0 and r²(1 − cos²β·cos²θ) < R². So

- shadow half-angle Δ: cos Δ = √(1 − (R/r)²)/cos β
- **eclipse fraction = Δ/π**; for β = 0 this is asin(R/r)/π
- no eclipse when |β| ≥ asin(R/r) (`criticalBetaAngleDeg`)

Power: generation = `panelPowerW` in sunlight, 0 in shadow; constant `loadW`; ideal battery (100%
efficient); battery energy changes by (generation − load)·t and is held in [0, capacity]. When it
is empty and generation < load, `loadMet = false`. Each step is split at the instants the satellite
crosses the shadow's edge, so the sums are exact and do not depend on the step length.

**Inputs.** altitude 100–40 000 km, panel 0–10 000 W, load 0–10 000 W, capacity 1–100 000 Wh,
start charge 0–1, β −90…90°, orbits 0.1–20, step 0.1–60 min, at most 20 001 samples.

**Presets.**

| Preset | What | Result over 3 orbits |
|---|---|---|
| `default` | 500 km, 100 W, 60 W, 50 Wh, 80% | T = 94.47 min, eclipse 37.78% = 35.69 min, lowest battery 28.6%, load always met |
| `long-eclipse` | 35 786 km, β = 0, 100 Wh | T = 1435.70 min, eclipse 4.83% = **69.33 min** per orbit, load always met |
| `small-battery` | default with 20 Wh | battery EMPTY in every eclipse, load not met for 15.69 min each time |

`long-eclipse` is physically justified: a higher orbit is slower, so although the shadow covers a
smaller share of it, each crossing lasts about twice as long as at 500 km. At geostationary height
this happens only when the Sun is within 8.69° of the orbit plane, i.e. around the equinoxes.

**Key numbers.** Eclipse fraction at 500 km, β = 0: asin(6371/6871)/π = **0.37782**. Critical β at
500 km: 68.007°.

**Left out, and the effect.** The real shadow is a narrowing cone with a half-shadow edge (real
eclipses are a little shorter and fade in and out). Array output does not change with pointing,
temperature or age. The battery has no losses and does not wear. The load never changes. The Sun's
direction is fixed during a run. Not all spacecraft use solar power.

**Tests** (`PowerLabTest`, 16). Eclipse fraction against the formula and against an independent
3D-vector shadow test (bisection for the shadow's edge, 72 height/β pairs); `isSunlit` against the
same vector test over ±720°; no eclipse beyond the critical β; energy bookkeeping three ways
(closed form with an unclamped battery; a brute-force 0.02 s integration with the vector shadow
test and clamping; independence of step length); the small battery runs EMPTY with `loadMet`
false; each run outcome names the right cause.

## C. Signal lab (`SignalLab`)

**Idea.** Radio needs a clear straight line. Earth blocks it. A relay that sees both ends can pass
the message on.

**Model.** A flat slice through Earth's centre. Ground station on the circle of radius R at
`stationAngleDeg`; satellite and relay at R + altitude. Nothing moves.

- Elevation of a point P from station S: with ẑ = S/|S| and d = P − S, E = atan2(d·ẑ, |d × ẑ|).
- DIRECT when E ≥ `minElevationDeg`.
- VIA_RELAY when not direct, the relay is on, the relay's elevation ≥ the mask, and the segment
  relay–satellite stays outside Earth (closest point of the segment to the centre ≥ R).
- A direct link is always preferred. `signalDelayMs` = path length ÷ 299 792.458 km/s.

**Grazing.** A line that just touches the surface counts as clear in both tests. Tolerances of
1e-9° and 1e-6 km (1 mm) only guard against rounding; they are not a physical clearance.

**Inputs.** Angles: any finite value, folded into 0–360°. Altitudes 100–40 000 km. Mask 0–90°.

**Presets.** All three use a **0° mask** and keep the relay parked at 60°, geostationary height.
`default`: satellite at 550 km, 10° round, elevation 20.3°, DIRECT. `blocked`: satellite 120° round,
relay off, BLOCKED. `relay`: the same with the relay on, VIA_RELAY (relay elevation 21.9°, one-way
delay about a quarter of a second).

The data class default for `minElevationDeg` stays 5°, as specified. The presets use 0° because
lesson 08 says the lab "shows only straight-line blocking by Earth".

35 786 km is the usual quoted height of geostationary orbit above the equator (radius 42 164 km).
On the lab's mean-radius sphere it is a radius of 42 157 km. The 7 km difference is invisible here.

**Left out, and the effect.** The third dimension; motion; antenna patterns and pointing;
atmosphere and weather; signal strength (a link is on or off); terrain around the station.

**Tests** (`SignalLabTest`, 11). Overhead; mirror and rotation symmetry; elevation against
tan E = (cos γ − R/r)/sin γ and range against the law of cosines; horizon exactly 0° (within 1e-9°)
and the tangent length √(r² − R²); mask behaviour including "exactly at the mask"; presets; relay
cases; relay visibility against brute-force sampling of the segment (180 arrangements); grazing.

## D. Navigation lab (`NavigationLab`)

**Idea.** Position from **distances** to known places (trilateration), not from angles.

**Model.** A flat map in km. A distance rᵢ to a beacon at (xᵢ, yᵢ) puts the receiver on the circle
(x − xᵢ)² + (y − yᵢ)² = rᵢ².

| Measurements | Result |
|---|---|
| 0 | `NoIntersection(NO_MEASUREMENTS)` |
| 1 | `Ring` |
| 2 | `TwoPoints` (closed form); `OnePoint` if the circles just touch; `NoIntersection` if they do not meet or share a centre |
| 3+ | `OnePoint(p, residualKm)`: least squares on fᵢ = \|p − bᵢ\| − rᵢ by Gauss–Newton with Levenberg–Marquardt damping, started from the linear solution; `residualKm` is the RMS misfit |
| 3+ on one straight line | `TwoPoints(…, beaconsInALine = true)`: the mirror images cannot be told apart |

**Clock error.** `fixWithClockBias` solves (x, y, b) from pseudoranges ρᵢ = |p − bᵢ| + b by
Gauss–Newton (damped), rows of the Jacobian [(p − bᵢ)/dᵢ, 1], started at the centre of the beacons.
Three unknowns need three measurements; fewer return `null`. In 3D the unknowns are x, y, z and b,
which is why a real receiver needs at least four satellites. It also returns `null` for beacons on
one line.

*Known limit of the method.* With exactly three beacons the equations can have a second exact
answer. For a receiver among the beacons the lab returns the true one (144 cases tested). For
receivers well outside the beacons it may return the other answer, which still fits every
pseudorange exactly (tested: whatever comes back always fits). Measured over 20 000 receivers
spread up to 250 km from the beacons with clock errors of ±30 km: 73% true answer, 25% the other
exact answer, 2% `null`. The lab's presets keep the receiver inside the beacons.

**Inputs.** Coordinates, ranges and bias clamped to ±1e6 km; `NaN` or a negative plain range gives
a `NoIntersection` with a reason key, never a computed answer.

**Presets.** One hidden receiver at (30, 40) km; beacons A (0, 0), B (90, 40), C (30, 100),
D (−33, 56), at exactly 50, 60, 60 and 65 km. `default` holds all four, to add one circle at a
time: `fix(beacons, ranges(beacons.take(k), receiver))`. `two-circles` is A, B; `three-circles` is
A, B, C.

**Left out, and the effect.** The third dimension and satellite motion; how range is really
measured (travel time × speed of light); atmospheric delay; measurement noise.

**Tests** (`NavigationLabTest`, 14). Exact crossings for 2 and 3 circles (and 4); touching,
separate, nested and concentric circles; exact bias recovery from 3 pseudoranges; ignoring a
7.5 km bias makes the three circles miss (RMS misfit > 0.5 km, and the returned point is a true
least-squares minimum); two pseudoranges have endless answers; collinear and coincident beacons;
a fixed-seed sweep of 4000 odd inputs with no `NaN`.

## E. Distance lab (`DistanceLab`)

**Idea.** A satellite's altitude is not its distance from you, except when it is straight overhead.

**Model.** Slice through a spherical Earth. Satellite at radius r = R + h at the top. Observer a
ground distance s from the point below it, centre angle γ = s/R.

- slant range d = √(R² + r² − 2Rr·cos γ), computed as √(h² + 4Rr·sin²(γ/2))
- elevation E = atan2(r·cos γ − R, r·sin γ)
- horizon: γ_h = acos(R/r), `horizonOffsetKm` = R·γ_h (E = 0 there)

**Inputs.** altitude 100–40 000 km; offset ±πR (±20 015 km), sign = side.

**Presets** (400 km satellite). `default` 1000 km away: 1105 km, 16.7°. `overhead`: 400 km, 90°.
`low` 2000 km away: 2092 km, 1.9°.

**Key numbers.** Horizon for 400 km: 2200.8 km along the ground. Seen 10° up, a 400 km satellite
is **1439.4 km** away (ground offset 1343.7 km).

**Scale.** The numbers and the returned points are in true km. The lessons draw the picture not to
scale, and the lab's limits say so.

**Left out, and the effect.** Earth's flattening; hills, buildings and eye height; refraction
(things near the horizon look slightly higher); the observer is a point, so "from a city" is
approximate; the satellite's motion.

**Tests** (`DistanceLabTest`, 8). Overhead; law of cosines and the drawn points; elevation 0 at the
horizon offset (within 1e-9°); range ≥ altitude and growing with offset; the 10° case from an
independent formula, d = √(r² − R²cos²E) − R·sin E; symmetry; presets; bad input.

## F. Clean-space lab (`CleanSpaceLab`)

An educational scenario only. It never moves, clears or commands a real object, gives no operating
instructions, and has no scores. There is no simulation: every statement comes from the sources
below. Times use only the sources' rough words; a test fails if a child-facing text contains a
number that is not in a quote it cites, or a time word the sources do not use.

**Outcome table.**

| Orbit (example height) | Leave it | Lower it for drag | Controlled re-entry | Graveyard orbit |
|---|---|---|---|---|
| `LEO_LOW` (400 km), left alone: "several years" | POSSIBLE | GOOD_CHOICE | GOOD_CHOICE | NOT_SUITABLE |
| `LEO_HIGH` (1200 km), "1,000 years or more" | NOT_SUITABLE | GOOD_CHOICE | GOOD_CHOICE | NOT_SUITABLE |
| `GEO` (35 786 km), "1,000 years or more" | NOT_SUITABLE | NOT_POSSIBLE_HERE | NOT_SUITABLE | GOOD_CHOICE |

Each outcome has `summary`, `howLongItStays`, `whereItEndsUp`, `notes`, `sourceIds` and
`describe()`. Wherever something comes back to Earth, a note says that most of it burns up but some
strong parts can reach the ground or sea. No text says everything burns up (tested).

The lab gives no height for the graveyard orbit, because the pages read here give none.

### Sources (all read on 2026-12-02)

1. **NASA Orbital Debris Program Office, Frequently Asked Questions** —
   <https://orbitaldebris.jsc.nasa.gov/faq/>
   - No. 12 (`nasa-odpo-faq-lifetime`): "The higher the altitude, the longer orbital debris
     typically remains in Earth orbit. Debris in orbits below 373 miles (600 kilometers) normally
     falls back to Earth within several years. At altitudes of 497 miles (800 kilometers), orbital
     decay often takes centuries. Above 621 miles (1,000 kilometers), orbital debris normally
     continues orbiting Earth for 1,000 years or more."
   - No. 13 (`nasa-odpo-faq-reentry-risk`): "Most orbital debris does not survive the severe
     heating that occurs during reentry. Surviving debris will most likely fall into an ocean or
     sparsely populated area. Although reentering debris can pose a risk to people and property,
     the likelihood of debris striking an individual is unlikely."
   - No. 14 (`nasa-odpo-faq-geo`): "To help preserve the geosynchronous region, spacecraft
     operators typically move spacecraft nearing the end of their missions into disposal graveyard
     orbits above the geosynchronous region."
2. **NASA Orbital Debris Program Office, Debris Reentry** (`nasa-odpo-reentry`) —
   <https://orbitaldebris.jsc.nasa.gov/reentry/>
   "One way to accelerate orbital decay is to lower the perigee altitude so that atmospheric drag
   will cause the spacecraft to enter the Earth's atmosphere more rapidly. However, in such cases
   the surviving debris impact footprint cannot be guaranteed to avoid inhabited landmasses.
   Controlled entry normally is achieved by using more propellant with a larger propulsion system
   to cause the spacecraft to enter the atmosphere at a steeper flight path angle. The vehicle will
   then enter the atmosphere at a more precise latitude and longitude, and the debris footprint can
   be positioned over an uninhabited region, generally located in the ocean." And: "After spacecraft
   (or parent body) breakup, individual components, or fragments, will continue to lose altitude
   and receive aeroheating until they either demise or survive to impact the Earth."
3. **ESA, Reentry and collision avoidance** (`esa-reentry`) —
   <https://www.esa.int/Space_Safety/Space_Debris/Reentry_and_collision_avoidance>
   "In the case of a large or a very compact and dense spacecraft, and especially when a large
   amount of high-melting-point material such as stainless steel or titanium is involved, fragments
   of the object may reach the ground." And: "ESA's five Automated Transport Vehicle (ATV) missions
   all performed controlled and safe reentries into an uninhabited area in the South Pacific Ocean."
4. **ESA, Mitigating space debris generation** (`esa-mitigation`) —
   <https://www.esa.int/Space_Safety/Space_Debris/Mitigating_space_debris_generation>
   "The less time an object is in orbit, the smaller the chance that it will collide with another
   object and create further debris." And: "In 2011, ESA carried out end-of mission operations for
   its European Remote Sensing (ERS-2) satellite, which had been operational for over 16 years.
   During these operations, the remaining orbital lifetime was significantly reduced from more than
   200 years to well below 15 years, and all residual fuel was consumed."
5. **United Nations Office for Outer Space Affairs, Space Debris Mitigation Guidelines of the
   Committee on the Peaceful Uses of Outer Space** —
   <https://www.unoosa.org/pdf/publications/st_space_49E.pdf>
   - Guideline 6 (`un-copuos-guideline-6`): "Spacecraft and launch vehicle orbital stages that have
     terminated their operational phases in orbits that pass through the LEO region should be
     removed from orbit in a controlled fashion. If this is not possible, they should be disposed
     of in orbits that avoid their long-term presence in the LEO region."
   - Guideline 7 (`un-copuos-guideline-7`): "For space objects in or near the GEO region, the
     potential for future collisions can be reduced by leaving objects at the end of their mission
     in an orbit above the GEO region such that they will not interfere with, or return to, the GEO
     region."

**How each statement is backed.**

| Statement in the lab | Source |
|---|---|
| Low orbit comes down "within several years"; higher up "1,000 years or more" | 1, no. 12 |
| Geostationary orbit is above 1,000 km, so the last band applies there too | 1, no. 12 (the lab's reading: 35 786 km is above 1,000 km) |
| Lowering an orbit brings it down sooner, but nobody can choose where pieces land | 2 |
| Controlled re-entry needs more fuel and a bigger engine and aims at an empty ocean area | 2; example of ESA's ATV: 3 |
| Most burns up, some strong parts can reach the ground or sea; survivors most likely fall in the ocean or where few people live | 1, no. 13; 2; 3 |
| Less time in orbit, less chance of a collision; the ERS-2 example | 4 |
| Low-orbit satellites should be removed from orbit | 5, guideline 6 |
| Old geostationary satellites are moved up to a graveyard orbit and should not come back | 1, no. 14; 5, guideline 7 |

The ESA page (4) says ERS-2's remaining time in orbit was reduced and its fuel consumed; it does
not use the word "lowered". The lab's note is worded to match: "In 2011 its last fuel was used to
cut its time in orbit from over 200 years to under 15."

**Tests** (`CleanSpaceLabTest`, 9). All 12 outcomes; suitability table; every source complete and
every citation resolves; decay bands are the source's own words; sentence length; never "everything
burns up"; no invented numbers or time words; no scores, no procedure-like text.

---

## Where the API differs from the brief

All differences are additions; nothing specified was removed or renamed.

| Addition | Why |
|---|---|
| `OrbitLabResult.pathMinutes`, `.eccentricity`, `.explanation` | times let the app move a dot at the true pace and let the tests compare with RK4; explanation key |
| `BatteryState.HOLDING` | generation exactly equal to load with a part-full battery is neither charging nor discharging |
| `PowerSample.explanation`, `.describe()`; `PowerLab.summary()`, `.indexOfNext()`, `.orbitPeriodMinutes()`, `.criticalBetaAngleDeg()` | words for lesson 07; "move into sunlight/shadow" buttons; whole-run outcome key |
| `SignalLabResult.pathLengthKm`, `.signalDelayMs`, `.explanation` | radio delay; explanation key |
| `FixResult.explanation`/`explain()`; `NoIntersection.key`; `TwoPoints.beaconsInALine`; `OnePoint.beaconCount` | explanation keys; honest answer for collinear beacons |
| `DistanceLabResult.explanation`, `.describe()` | words for lesson 14 |
| `CleanSpaceOutcome.howLongItStays`, `.whereItEndsUp`, `.describe()`; `Suitability.english`; `LabSource.quote`, `.readOn`; `CleanSpaceLab.decayBands`, `.naturalDecayBand()`, `.exampleAltitudeKm()` | lesson 16's two questions; sources carry their quotes |
| `sanitize(...)` on every lab, and public range constants | the app can show the value actually used |
