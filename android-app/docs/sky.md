# `sky`: what is in the sky, and where on the screen

`sky` is a pure Kotlin/JVM module (package `ark.spacetrace.sky`, Kotlin standard library plus
`:orbit-core`, `:pose` and `:catalog`, no `android.*`). The Sky screen gives it the catalogue, the
observing city, a time and the view orientation. It answers two kinds of question:

1. **What is up there?** Where every satellite is for the observer, whether it could be seen, the
   Moon with its phase, the bright stars, how dark the sky is, the path of one object across the
   sky and its current or next pass (`SkyEngine`).
2. **Where is that on the screen?** The ground and the horizon line, circles of equal elevation,
   paths, the arrow at the screen edge that tells a child which way to turn, label placement and
   tap selection (`SkyChart`, `LabelLayout`, `HitTest`, `Compass`).

Everything here was checked on the JVM only. **No part of it has been validated on a physical
device or against the real sky.**

Run the tests with `./gradlew -q :sky:test` (JDK 17 or newer).

Contents: 1 The engine · 2 Visibility in plain words · 3 Paths and passes · 4 The Moon's phase ·
5 Screen geometry · 6 Labels, taps, compass words · 7 Limits and caps · 8 What is not modelled ·
9 Measured results · 10 Additions to the agreed API · 11 Sources

---

## 1. The engine

`SkyEngine(objects, config)` builds one SGP4 propagator per usable catalogue object, once. After
construction it is immutable and may be used from several threads.

**Which objects are usable.** For each `CatalogObject`, in this order:

| Condition | Result |
|---|---|
| catalogue eligibility is `NO_ELEMENTS` | skipped, `NO_ELEMENTS` |
| catalogue eligibility is anything else but `ELIGIBLE` | skipped, `NOT_ELIGIBLE` |
| marked eligible but carries no element set | skipped, `NO_ELEMENTS` |
| the EPOCH text is not an OMM epoch | skipped, `BAD_EPOCH` |
| `Sgp4Propagator.create` refuses the elements | skipped, `REJECTED_ELEMENTS` |
| otherwise | usable: listed in `ids` |

A catalogue number that appears twice keeps its first entry. Nothing in the constructor throws for
bad data; `skipped` says what happened to every object that is not in `ids`.

**Elements.** `GpConvert.toElements` copies the OMM numbers of a `GpRecord` into `GpElements`
unchanged (both sides use rev/day, degrees, 1/Earth radii) and parses the epoch text with
`OmmTime`. The field table is in the KDoc of `GpConvert`. It validates nothing itself: an
eccentricity of 2 is passed on and refused by `Sgp4Propagator.create`, which knows why.

**A snapshot.** `snapshot(at, observer, ids)` returns, for one instant:

* for every requested object, `StateCalculator.compute`'s numbers, untouched: azimuth (from true
  north, clockwise), elevation, range and range rate from the observer, geodetic altitude, inertial
  speed, the freshness of the elements (`EpochSpan`); plus `sunlit` and the visibility state of
  section 2;
* `failed`: objects with no state at that time, `OUT_OF_BOUNDS` (more than 14 days from the epoch
  for a near-Earth object, 60 days for a deep-space one) or `PROPAGATION_FAILED` (SGP4 gave no
  state, or a number was not finite). An object is in `objects` or in `failed`, never in both and
  never in neither;
* the Sun's elevation and the resulting `SkyLight`; the Moon (section 4); all 58 bright stars.

The Sun is computed once per snapshot: one position for every object's `sunlit` flag and one
elevation for the observer. (`StateCalculator` also evaluates the Sun for its own conical
`illumination` field, once per object; the engine does not use that field. It costs a few trig
calls and is part of the timings in section 9.)

The snapshot has **no Sun position**, only `sunElevationDeg`. That is deliberate: nothing in the
app may point a child, or a phone camera, at the Sun. A test fails if a second Sun-named field is
ever added to `SkySnapshot`.

The only exception `snapshot` throws is `IllegalArgumentException` for an observer that is not a
valid WGS-84 position. `track`, `passTrack` and `passes` do not throw for it: they return an empty
list, `null` and `PassSearchResult.Failed`.

`supportedFraction(at)` is the share of usable objects whose elements still support `at`. For the
bundled demo catalogue it is 426/429 = 0.993 at the time the snapshot was built
(2026-12-02T16:45Z) and 0 two calendar months later (section 9).

---

## 2. Visibility in plain words

Each object gets exactly one state. They are tested in the order of this table; the first that
applies wins.

| State | In plain words | Exact rule |
|---|---|---|
| `BELOW_HORIZON` | The Earth is in the way. | elevation ≤ `horizonDeg` (default 0°) |
| `UNKNOWN` | Above the horizon, but we cannot tell whether sunlight reaches it. | `Shadow.sunCentreMarginRad` is not computable |
| `NOT_SUNLIT` | Above the horizon, but inside the Earth's shadow. It does not shine, so it cannot be seen. | the centre of the Sun is hidden by the Earth as seen from the object |
| `ABOVE_HORIZON_BRIGHT_SKY` | Above the horizon and lit by the Sun, but the observer's sky is too bright: it is day or early twilight. | Sun elevation at the observer > `darkSunElevationDeg` (default −6°) |
| `ABOVE_HORIZON_LOW` | Lit, under a dark sky, but low: houses, trees and haze are likely in the way. | elevation < `visibleMinElevationDeg` (default 10°) |
| `POTENTIALLY_VISIBLE` | Lit by the Sun, under a dark sky, and comfortably high. | everything else |

`POTENTIALLY_VISIBLE` is a statement about **geometry only**. It does not say the object is bright
enough to see: how big it is, how far away, how it is turned and what it is made of are unknown to
this module. Clouds, city lights, moonlight, hills and buildings are not known either. The app's
wording must stay at "could be visible", never "you will see".

`SkyLight` uses the same Sun elevation: `DAY` above 0°, `TWILIGHT` down to `darkSunElevationDeg`,
`DARK` at and below it. All elevations are geometric (no refraction).

**One definition for the chart and the pass list.** `SkyEngine.passes` hands the same three numbers
of `SkyConfig` to `PassPredictor`, and `sunlit` is `PassPredictor`'s own criterion: the Sun-centre
margin `Shadow.sunCentreMarginRad` is not negative, i.e. the object counts as lit until the middle
of the penumbra. The margin is evaluated with the same TEME position and the same Sun model. A
test compares 36 174 instants inside and between real passes (section 9): inside a pass's
`visibleIntervals` the snapshot says `POTENTIALLY_VISIBLE`, outside its `sunlitIntervals` it says
`NOT_SUNLIT`, and so on, with no exception.

Two boundary conventions differ by a single point and nothing more:

* an object at *exactly* the horizon elevation is `BELOW_HORIZON` here ("above" means `>`), while
  `PassPredictor` counts it as inside the pass (`>=`);
* a Sun-centre margin of *exactly* zero is sunlit here, as in `PassPredictor` (`>= 0`).

`visibleMinElevationDeg` below `horizonDeg` acts as `horizonDeg`, as in `PassPredictor`.

---

## 3. Paths and passes

**`track(id, observer, from, to, stepSeconds)`** samples the object's direction at `from`,
`from + step`, `from + 2·step`, … and at `to` (both ends are always attempted). Samples that fail or
are out of bounds are left out, so the list can be shorter than the grid, or empty.

Two things are done to the grid:

* **Cap.** At most `MAX_TRACK_SAMPLES` = 1441 grid samples. A longer request is not cut short: the
  step is widened to `(to − from) / 1440`, so the whole interval is still covered. (1441 = one
  sample a minute for a day.)
* **Refinement.** Where two neighbouring samples are more than `SkyConfig.trackMaxSeparationDeg`
  (default 5°) apart in the sky, a sample is added half-way between them, repeatedly, until
  neighbours are closer, or a new sample would be less than 0.25 s from its neighbours, or the list
  holds `MAX_TRACK_POINTS` = 2882 points. All grid samples stay; the added ones lie between them.

Why the refinement exists: a low satellite passing overhead moves about 1°/s. The Chinese space
station (about 385 km up) sampled every 10 s moves 10.6° between two samples at the zenith, more
than `SkyChart.polyline`'s default gap limit of 10°, so the drawn path would be torn exactly where
the pass is best. With the refinement the largest step in that pass is 4.9° (section 9). Setting
`trackMaxSeparationDeg = 0` returns the plain grid.

**`passes(id, observer, from, windowHours)`** is `PassPredictor.search` with the engine's config.
`PassPredictor` clamps the window to 1…72 h and stops after 30 passes.

**`passTrack(id, observer, at, searchHours, backMinutes, stepSeconds)`** returns the pass that is
above the horizon at `at`, or else the next one that begins within `searchHours`, with its path.

* The search starts one orbital period before `at` (at most `MAX_LOOK_BACK_HOURS` = 6 h, never
  before the first instant the elements support). That way a pass already in progress comes back
  whole, with its real rise and its real highest point, not with the edge of the search window as
  "culmination". A pass that began even earlier (a geostationary satellite, a navigation satellite
  hours into its pass) has `rise == null`.
* The path runs from `max(rise, at − backMinutes)` to the set. For a pass that outlasts the search
  window (`set == null`) it runs to the window's end, `at + searchHours`. It is sampled by `track`,
  so the cap and the refinement apply: a geostationary satellite's 24 h path comes back as 1441
  points, one a minute.
* The first and last point are the horizon crossings `PassPredictor` located (to 0.05 s), so their
  elevation is the horizon's to about 0.01°; every point between them is above the horizon.
* `PassTrack.inProgress` says whether the pass had begun at `at`.
* A pass that begins after `at + searchHours` is never returned, even where `PassPredictor`'s
  minimum window of one hour reaches further than a shorter `searchHours`.
* `null` means: no such pass, an unknown id, an invalid observer or argument, `at` outside the span
  the elements support, a failed search, or a cancelled one.

---

## 4. The Moon's phase

Position: `MoonModel.look` (topocentric azimuth and elevation, parallax included).

**Illuminated fraction.** With `S` and `M` the geocentric positions of the Sun and the Moon from
`:orbit-core` (same frame: mean equator and equinox of date), the phase angle `i` is the angle *at
the Moon* between the direction to the Sun and the direction to the Earth:

```
cos i = ((S − M) · (−M)) / (|S − M| · |M|)        k = (1 + cos i) / 2
```

`k` is the lit share of the disc, 0 at new moon and 1 at full moon (Meeus, *Astronomical
Algorithms*, 2nd ed., eq. 48.1). It is geocentric: seen from a place on the surface the phase angle
differs by at most the Moon's parallax (about 1°), the fraction by less than 0.01.

**Waxing.** The Moon waxes while it is east of the Sun, that is while its ecliptic longitude is 0°
to 180° ahead of the Sun's; elongation then grows from new moon to full moon. With `P` the north
pole of the ecliptic of date this is `(S × M) · P > 0`. In the equatorial frame of date
`P = (0, −sin ε, cos ε)` with the mean obliquity `ε = 23.439291° − 0.0130042°·T` (T in Julian
centuries of TT from J2000), the expression `:orbit-core`'s Sun model uses. A test checks that the
Sun model's vector is perpendicular to this pole to 10⁻¹⁴, so the two cannot drift apart unnoticed.
The ecliptic is used, not right ascension: near new and full moon the two give different answers
for a while (the Moon is up to 5° off the ecliptic and the ecliptic is tilted 23° to the equator),
and the tests fail when right ascension is used instead.

**Validation** (numbers in section 9). The reference is computed locally with Skyfield 1.55 and
the JPL DE421 ephemeris by `sky/tools/reference/make_moon_reference.py`: the instants of all 37 new
and 37 full moons of 2025–2027 and the illuminated fraction every 53 hours. Tolerances asserted:
fraction below 0.004 at every new moon and above 0.996 at every full moon (the Moon passes up to
5.3° from the Sun–Earth line, which alone gives 0.002); below 10⁻⁴ / above 0.9999 at the eclipses;
`waxing` correct from 2 h after each phase to 2 h before the next; the model's own change of
`waxing` within 60 min of the reference instant; fraction within 0.006 of the reference
everywhere.

About the source of the instants: no published table was read in this work (it was done without
network access). The reference file contains the three eclipse dates anybody can check without a
table: the total lunar eclipse of 2025-09-07 (full moon 18:08:54 UTC), the total solar eclipses of
2026-08-12 (new moon 17:36:45 UTC) and 2027-08-02 (new moon 10:05:14 UTC). Comparing a handful of
lines of `moon_reference.txt` with the U.S. Naval Observatory's "Phases of the Moon" table is a
five-minute check that is still open.

---

## 5. Screen geometry

Conventions are those of `:pose` (`docs/pose.md`, sections 1 and 6): pixels with the origin at the
top-left, x to the right, **y down**; a view basis `forward`, `right`, `up` in world ENU (X = East,
Y = true North, Z = Up); focal length `f = (W/2) / tan(hfov/2)`; `cx = W/2`, `cy = H/2`.

### 5.1 The ground and the horizon are exact

`SkyProjector.unproject` says which sky direction is drawn at a pixel:

```
d(x, y) = forward + ((x − cx)/f) · right − ((y − cy)/f) · up          (not normalised)
```

A direction is below the horizon when its Up component is negative. That component,

```
g(x, y) = d · Up = forward.z + right.z · (x − cx)/f − up.z · (y − cy)/f
```

is **linear** in `(x, y)`. So:

* the horizon `g = 0` is a straight line on the screen (a great circle always is, in a pinhole
  view);
* the ground `g < 0` is a half-plane;
* the ground inside the viewport is the rectangle clipped by that half-plane: a convex polygon
  with 3 to 5 corners, or nothing, or the whole rectangle.

`groundPolygon` evaluates `g` at the four corners, with the same arithmetic as `unproject`, and
walks the border clockwise from the top-left corner. It emits each corner with `g ≤ 0` and, on each
edge whose ends have strictly opposite signs, the crossing point `P + t·(Q − P)`,
`t = g(P) / (g(P) − g(Q))`. On a viewport edge one coordinate of `P` and `Q` is equal, so the
crossing lies exactly on the border. `horizonSegment` collects the border points with `g = 0` the
same way and returns them when there are exactly two.

Special cases, each with a test:

| Case | `groundPolygon` | `horizonSegment` |
|---|---|---|
| looking straight up, or the horizon outside the view on the ground side | empty | null |
| looking straight down | the full rectangle | null |
| horizon through one corner only | empty, or the full rectangle | null (touching is not crossing) |
| horizon through two opposite corners | the triangle | the diagonal |
| horizon exactly along an edge, ground inside | the full rectangle | that edge |
| horizon exactly along an edge, sky inside | empty (no pixel area is ground) | that edge |
| horizon parallel to an edge | a rectangle | parallel segment |
| device rolled | the half-plane turns with it | likewise |

Order of the two horizon points: walking from the first to the second, the ground is on the
right-hand side as seen on the screen. Held level, that is left to right.

A `ViewBasis` whose three vectors are all horizontal is not a view (`g` is zero at every pixel);
it gives no ground and no horizon. Apart from that a basis is taken as it is: orthonormality is
`:pose`'s business and is not checked here.

No trigonometry is involved, so nothing special happens near the zenith: when the horizon is far
outside the view all four corners have one sign and the answer is "nothing" or "everything".

### 5.2 Circles of equal elevation

A circle of constant elevation is a small circle on the sky; its image is a conic section, so it
is drawn as a polyline. `elevationCircle` samples `n = ceil(360 / stepDeg)` azimuths (step clamped
to 0.25°…30°), projects each sample with `SkyProjector.project`, and joins two neighbouring samples
when both are projectable (within 89° of the view centre) **and** the straight segment between
them meets the viewport enlarged by `marginPx` (default 32 px, so that a thick stroke just outside
the view is not cut off). Consequences:

* every returned point is a projected sample, so it lies on the requested elevation exactly;
* a polyline starts and ends up to one sample outside the enlarged viewport: the line always
  reaches the border;
* parts of the circle that are off screen, or behind the camera, are not returned at all;
* a circle wholly in view is one closed polyline (first point repeated at the end);
* an arc through north is one polyline, although the sample numbering restarts there.

**No segment can jump across the screen.** A kept segment is the image of the great-circle arc
between two neighbouring samples; that arc has length

```
D = 2 · asin(cos(elevation) · sin(180°/n))        ( ≤ stepDeg )
```

In the pinhole projection a point at angle θ from the view centre lies at radius `f·tan θ`. The
image of an arc element `dσ` at θ is at most `f·dσ / cos²θ` long (the radial magnification; the
sideways one, `f / cos θ`, is smaller). Along a straight segment on the screen the distance from the
centre is largest at an end. The segment meets the enlarged viewport, so some point of it is no
farther from the view centre than that rectangle's corner, at angle `c = atan(√((W/2+m)² +
(H/2+m)²) / f)`; both ends are within `D` of that point on the sky, hence within `c + D` of the
centre. So, for `c + D < 90°`:

```
segment length  ≤  f · D / cos²(c + D)            (D in radians)
```

For a 1080 × 1920 view with a 60° field, the default 2° step and the default margin this is 89 px. The test asserts
the bound for every segment of 1500 random circles; the longest one found is 0.961 of its bound.

### 5.3 Paths

`polyline(directions, …)` projects each direction and starts a new polyline at every unprojectable
point and wherever two consecutive directions are more than `maxGapDeg` apart *on the sky*
(great-circle angle, so a path through the zenith, where the azimuth flips by 180°, is not torn).
A stretch with a single point is not a line and is dropped. Points outside the viewport are kept:
the canvas clips them. Each segment is the exact image of the great-circle arc between two
samples; how well that follows the true path depends on the sampling, which section 3 bounds at 5°.

### 5.4 The arrow at the edge

`edgeHint(az, el, basis, viewPort, insetPx)` returns null while the direction projects inside the
viewport shrunk by `insetPx`. Otherwise:

* `screenBearingDeg` and `offAxisDeg` are `SkyProjector.offAxis`'s values (0° = towards the top of
  the screen, 90° = towards the right edge);
* the arrow sits where the ray from the view centre along that bearing leaves the inset rectangle:
  with `u = (sin β, −cos β)`, at `centre + t·u`, `t = min((W/2 − inset)/|u.x|, (H/2 − inset)/|u.y|)`;
* for a direction in front of the camera, that ray passes through the direction's own pixel
  (`bearing = atan2(d·right, d·up)` and the pixel offset is `f·(d·right, −d·up)/(d·forward)`), so
  the arrow points exactly at where the object will appear;
* the hint is `TURN_AROUND` beyond 120° from the view centre, else the bearing's quadrant:
  [315°, 45°) `UP`, [45°, 135°) `RIGHT`, [135°, 225°) `DOWN`, [225°, 315°) `LEFT`.

The hint is relative to the **screen**, like the arrow: with the device on its side, "left" is the
screen's left. Exactly behind the camera the bearing is meaningless (0); the hint is `TURN_AROUND`.

---

## 6. Labels, taps, compass words

**`LabelLayout.place`** is a greedy declutter. Requests are taken by descending priority, equal
priorities in request order. Each tries four places, in this order: right of its marker, left,
above, below, at a distance of `anchorRadiusPx + gapPx` from the marker's centre, centred on it in
the other direction. A place is taken only if the label lies wholly inside the viewport and
overlaps no label already placed and no obstacle (rectangles that merely touch do not overlap).
A request with no free place gets no label; the marker is still the caller's to draw. At most
`maxLabels` (default 12) are placed. The same input always gives the same output.

A label does not avoid other objects' markers on its own. Pass their rectangles as `obstacles` if
that is wanted.

**`HitTest.near`** returns the keys whose marker centre is within `radiusPx` of the tap (inclusive),
nearest first; equal distances keep the given order.

**`Compass.point`** names eight 45° sectors centred on N, NE, E, …; each includes its lower
boundary (22.5° is NE, 337.5° is N). Any finite azimuth is wrapped into [0°, 360°) first.

---

## 7. Limits and caps

| What | Value | Where |
|---|---|---|
| Grid samples of one `track` | 1441; beyond that the step widens | `SkyEngine.MAX_TRACK_SAMPLES` |
| Points one `track` returns, added ones included | 2882 | `SkyEngine.MAX_TRACK_POINTS` |
| Closest an added sample comes to its neighbours | 0.25 s | `SkyEngine.MIN_REFINE_SECONDS` |
| Angle between neighbouring path points before samples are added | 5° | `SkyConfig.trackMaxSeparationDeg` |
| `passTrack` look-back for the rise | one orbital period, at most 6 h | `SkyEngine.MAX_LOOK_BACK_HOURS` |
| `passTrack` `backMinutes` | at most 6 h | same |
| Pass search window (look-back + `searchHours`, or `windowHours`) | 1…72 h | `PassPredictor` |
| Passes per search | 30 (`passes`), 64 (`passTrack`) | `PassPredictor`, `SkyEngine` |
| Supported time from the element epoch | 14 d near-Earth, 60 d deep-space | `PropagationBounds` |
| Projectable region | within 89° of the view centre | `SkyProjector.MAX_OFF_AXIS_DEG` |
| Azimuth step of an elevation circle | 0.25°…30° (1440…12 samples) | `SkyChart` |
| Margin around the viewport for circle segments | 32 px by default | `SkyChart.DEFAULT_CIRCLE_MARGIN_PX` |
| Labels placed | 12 by default | `LabelLayout.place` |

Non-finite numbers do not come out of this module. Inputs that cannot be used (a 0 × 0 viewport
before the first layout, a NaN azimuth, a label of width 0) give the empty answer of each function,
described in its KDoc, not an exception.

---

## 8. What is not modelled

* **Brightness.** No magnitude estimate: size, attitude, material and phase angle of a satellite
  are not known. `POTENTIALLY_VISIBLE` is geometry.
* **Refraction.** All elevations are geometric. Near the horizon the air lifts everything by about
  0.5°, so a real object clears a flat horizon some seconds earlier than computed.
* **Terrain and buildings.** The horizon is a flat plane at `horizonDeg`.
* **Weather, haze, city lights, moonlight.**
* **Light-time.** Positions are where the object *is*, not where its light left. For a low
  satellite that is at most about 0.07 km along the track (8 ms at 2500 km), far below the accuracy
  of GP elements.
* **The observer's exact place.** The observer is the observing city's centre on the WGS-84
  ellipsoid. For somebody 20 km from that centre a satellite passing overhead at 400 km is about
  3° away from where the chart draws it.
* **Earth-shadow detail.** "Sunlit" switches in the middle of the penumbra; the Earth is a sphere
  without atmosphere there (`Shadow`). A satellite fades over some seconds in reality.
* **The Moon's exact place and look.** `MoonModel` is good to about 0.3°; the phase is geocentric;
  the tilt of the lit limb as seen by the observer is not computed.
* **Stars.** The 58 brightest, without refraction or aberration; no planets.
* **Decay.** SGP4 reports "decayed" only *while* its computed radius is below one Earth radius. For
  an object that is re-entering, states come back on the next revolution, at geodetic heights of
  only tens of km; `StateCalculator` passes them on as valid and so does this module. For the test
  object 28872 (SGP4-VER.TLE) there is no state from minute 52 to minute 69 after the epoch, then
  again a state from minute 70, at 24 km height. The catalogue normally removes decayed objects
  (`Eligibility.DECAYED`), but an element set that predicts its own decay inside the 14 supported
  days is drawn as described. The app should not present such an object as flying; a sticky
  "decayed after" time belongs in `:orbit-core`.
* **Wide views.** A pinhole projection stretches towards the edges; beyond about 100° across it
  looks wrong, and nothing more than 89° from the centre is drawn. A whole-sky chart needs another
  projection, which neither `:pose` nor this module has.
* **Label quality.** Greedy placement is not optimal: a different order could sometimes fit one
  more label. Labels avoid markers only when the caller passes them as obstacles.
* **`UNKNOWN`.** Reachable only if the Sun-centre margin cannot be computed (an object inside the
  WGS-84 radius, or non-finite vectors). No test produces it from element data.

### How the chart is painted (app, `feature/sky/SkyChartCanvas.kt`, `SkyColours.kt`)

The drawn sky is meant to look like a sky without claiming more than the module knows:

* **Colours from the Sun's height only.** `SkyColours` blends between six key heights of the Sun
  (-18°, -12°, -6°, -1°, 4°, 12°): each gives a colour straight up, one at the horizon, and two for
  the ground. Across the screen the colour follows each part's height above the horizon
  (`(1 - sin el)^3` towards the horizon colour), along the direction in which the sky gets higher,
  so it stays right when the phone is tilted or rolled. The daytime sky is kept deeper than a
  real one so that names and shapes stay readable (tested: luminance below 0.34 everywhere).
* **No Sun direction.** `SkyFrame.sunElevationDeg` is the only Sun value the screen has. The warm
  band at dusk and dawn is drawn the same all the way round and does not show where the Sun is;
  "About this sky" says so.
* **Always a clear sky.** No clouds, haze or weather are drawn; "About this sky" says the app does
  not know them.
* **Flat, empty ground.** A plain shaded area below the horizon line, with no hills, trees or
  buildings, since the app does not know them and must not suggest that it does.
* **Stars** are the catalogue's 58 only (none are invented). They fade to 30% in daylight, as a
  reminder that real ones cannot be seen then, but stay on the chart because they are used for
  lining up; the brightest get a soft glow.
* **The Moon** shows the day's real phase (`illuminatedFraction`, `waxing`): a dim whole disc with
  the lit part on top. It is drawn upright as seen from the northern half of Earth and mirrored
  for a city south of the equator; its tilt is not computed (see above), and "About this sky"
  says so. The disc is enlarged (14 dp), not to scale.
* **Sunlit objects under a dark sky** get a soft glow as well as the ring; shapes and filled or
  hollow still carry the meaning, never colour or glow alone.

**Full view.** The system bars are hidden while the Sky screen is open, the card is folded into a
strip that names the chosen object and where it is ("▲ More" opens it, "▼ Show more of the sky"
folds it), and the six move buttons are behind "Move buttons" (out from the start with a screen
reader's explore-by-touch). The strip keeps the daytime sentence "Never look at the Sun", so the
warning is never folded away (tested in `SkyStripTest`).

---

## 9. Measured results

Machine: Apple silicon (aarch64, 10 logical processors), macOS, OpenJDK 64-Bit Server VM 21.0.8
(Android Studio's JBR), Gradle wrapper of the repository. Date: 2026-12-03. All numbers are from
this one desktop JVM. **Nothing was run on a phone.**

### 9.1 Tests

```
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew -q :sky:test --rerun-tasks
```

Counted from `sky/build/test-results/test/*.xml` (the `tests`, `failures`, `errors` and `skipped`
attributes of each `testsuite`):

| Suite | Tests | Failures | Errors | Skipped |
|---|---|---|---|---|
| `ContractTest` | 1 | 0 | 0 | 0 |
| `GpConvertTest` | 5 | 0 | 0 | 0 |
| `HitTestAndCompassTest` | 5 | 0 | 0 | 0 |
| `LabelLayoutTest` | 5 | 0 | 0 | 0 |
| `MoonPhaseTest` | 7 | 0 | 0 | 0 |
| `SkyBenchmarkTest` | 2 | 0 | 0 | 0 |
| `SkyChartTest` | 15 | 0 | 0 | 0 |
| `SkyEngineTest` | 15 | 0 | 0 | 0 |
| `SkyTrackTest` | 10 | 0 | 0 | 0 |
| **Total** | **65** | **0** | **0** | **0** |

### 9.2 Timing

Printed by `SkyBenchmarkTest` in the same run (single thread, after warm-up; the Moon and the 58
stars are part of every snapshot):

```
snapshot timing on OpenJDK 64-Bit Server VM 21.0.8, aarch64, 10 processors (400 runs after 400 warm-up runs, one thread; Moon and 58 stars included)
  demo catalogue, 429 usable of 980 objects: median 0.381 ms, 95th percentile 0.818 ms, slowest 4.531 ms
  980 usable objects:                        median 0.882 ms, 95th percentile 1.894 ms, slowest 6.101 ms
other timings (median / slowest):
  SkyEngine(980 catalogue objects, 429 propagators built): 1.47 / 2.51 ms
  passTrack, ISS (24 h search + path):                    1.34 / 2.52 ms
  passTrack, geostationary (24 h path at the cap):        3.40 / 14.61 ms
  passes, ISS, 48 h:                                      1.61 / 2.95 ms
```

The demo catalogue has 980 objects of which 429 carry elements; the second line is an engine with
980 usable objects (the same element sets under new numbers). The figures move from run to run with
whatever else the machine is doing: other runs of the same test on the same day gave a median of
0.28 ms for the demo catalogue and 0.62 ms for 980 objects. These are desktop figures. A phone is
slower by a factor that has not been measured.

### 9.3 Agreement with `PassPredictor`

12 objects (ISS, CSS, Hubble and nine more of CelesTrak's "visual" group) over six cities (London,
Chennai, Sydney, New York, Reykjavik, Quito), 48 h from the demo time; 41 instants in every pass
plus the middle of every visible interval, 3 instants between passes; instants within 1 s of a
boundary `PassPredictor` located are left out (its root tolerance is 0.05 s):

```
visibility agreement: 184 LIKELY_VISIBLE passes, 142 NOT_SUNLIT passes; samples: 3486 potentially visible, 8968 not sunlit, 17327 bright sky, 3831 low, 2562 below horizon
```

Every one of them has the state the pass list implies. A second run with
`SkyConfig(visibleMinElevationDeg = 25, darkSunElevationDeg = −12, horizonDeg = 5)` agrees too
(the stations and Hubble only). A third test takes every visible interval of the first run whose
middle has the Sun between −7° and −11° and checks that an engine with a dark limit of −12° calls
it `ABOVE_HORIZON_BRIGHT_SKY` in the snapshot and not visible in the pass list.

### 9.4 The Moon

```
moon phase instants: largest difference between the model's new/full moon and DE421's is 20.5 min over 74 phases
illuminated fraction: largest difference from Skyfield/DE421 0.0020, mean 0.0004 over 496 instants
```

### 9.5 Geometry

```
label layout: 2921 labels placed, 1189 left out for lack of room, in 200 random scenes
ground polygon: 333108 pixels in 4800 views (1339 all sky, 1350 all ground, 2111 with a horizon); 600 within 1e-6 px of the horizon line
elevation circles: 672 polylines, 117771 points; longest segment is 0.961 of its bound
```

The 600 pixels "within 10⁻⁶ px" are the view centre in the 600 views that look exactly at the
horizon: the centre then lies on the horizon line itself and either answer is right.

### 9.6 Paths

```
zenith pass of CSS: largest step 10.579218078089482 deg in 51 plain 10 s samples, 4.871927712072323 deg in 69 refined points
```

### 9.7 Mutation check

```
python3 -I sky/tools/mutation_check.py "$PWD"
```

applies one deliberate bug at a time to the main sources (a threshold shifted by 0.1°, a flipped
sign, a dropped guard, a swapped field, …) and reruns the tests. A bug no test notices is printed
as `SURVIVED`. Result of the last full run:

```
67 mutations, 67 killed, 0 survived, 0 not applied; unmutated sources: 0 of 65 tests failed
```

The first full run left four survivors. Three were holes in the tests and each got a test: the
dark limit not reaching the pass search, the `searchHours` guard of `passTrack` (reachable only
where there is no look-back), and the all-horizontal basis of section 5.1. The fourth was a
statement in `polyline` that could be removed without changing any result; it was removed and the
mutation replaced by one that matters. The check says that the listed bugs are caught. It does not
say that no other bug exists.

---

## 10. Additions to the agreed API

Nothing agreed was renamed, reordered or removed; `ContractTest` calls every agreed member in every
allowed form (positional, defaults, trailing lambda) and breaks the build otherwise. Added:

| Addition | Why |
|---|---|
| `SkyConfig.trackMaxSeparationDeg = 5.0` (fourth property, with default) | the path refinement of section 3; it is a config value and not a parameter of `passTrack`, because a parameter after `isCancelled` would have broken the trailing-lambda call |
| `SkyConfig` validates its values in `init` (`IllegalArgumentException`) | a NaN threshold would silently turn every comparison false |
| `PassTrack.inProgress = false` (third property, with default) | once the look-back finds the real rise, `Pass.inProgressAtStart` no longer tells "now" from "next" |
| `SkyEngine.MAX_TRACK_SAMPLES`, `MAX_TRACK_POINTS`, `MIN_REFINE_SECONDS`, `MAX_LOOK_BACK_HOURS` | the documented caps |
| `SkyChart.elevationCircle(…, marginPx = 32.0)` (fifth parameter, with default) | how far outside the view a circle segment is still kept |
| `SkyChart.circleSampleCount(stepDeg)` | the number of samples a step gives, for callers and tests |
| `SkyChart.MIN_CIRCLE_STEP_DEG`, `MAX_CIRCLE_STEP_DEG`, `DEFAULT_CIRCLE_MARGIN_PX`, `TURN_AROUND_DEG` | documented constants |
| `Rect.width`, `Rect.height`, `Rect.intersects(other)`, `Rect.contains(point)` | used by the layout; handy for obstacles |

Internal, not API: `MoonPhase` (illuminated fraction, waxing, ecliptic pole).

---

## 11. Sources

* Positions, shadow, Sun, Moon, stars, pass search: `:orbit-core` and its `docs/science.md`.
* Projection and conventions: `:pose` and `docs/pose.md`.
* Illuminated fraction `k = (1 + cos i)/2`: J. Meeus, *Astronomical Algorithms*, 2nd ed.
  (Willmann-Bell, 1998), chapter 48.
* Mean obliquity of the ecliptic: D. Vallado, *Fundamentals of Astrodynamics and Applications*,
  4th ed. (2013), Algorithm 29, as used in `:orbit-core`.
* Moon reference values: Skyfield 1.55 (B. Rhodes) with JPL DE421, generated by
  `sky/tools/reference/make_moon_reference.py`.
* Segment clipping test: Liang and Barsky, "A New Concept and Method for Line Clipping", *ACM
  Transactions on Graphics* 3(1), 1984.
* Catalogue data in the tests: the bundled demo snapshot `content/demo` (CelesTrak GP and SATCAT
  rows of 2026-12-02) and object 28872 of the SGP4 verification set (`SGP4-VER.TLE`).
