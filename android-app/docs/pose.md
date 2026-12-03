# `pose`: where is the phone looking?

`pose` is a pure Kotlin/JVM module (package `ark.spacetrace.pose`, Kotlin standard library only, no
`android.*`). The Android app feeds it raw sensor values, camera characteristics and clock readings.
It answers three questions:

1. Which way are the back camera and the screen pointing, in true azimuth and elevation?
2. At which pixel should a sky direction (azimuth, elevation) be drawn, and which sky direction is
   under a tapped pixel?
3. How far can the answer be trusted (compass plausibility, declination reliability, clock sanity)?

Everything here was checked on the JVM only. **No part of it has been validated on a physical
device**; section 13 lists what has to be checked in the field.

Run the tests with `./gradlew -q :pose:test` (JDK 17 or newer).

Contents: 1 Conventions · 2 The chain · 3 Display rotation and tablets · 4 True north (WMM2025) ·
5 Manual alignment · 6 Projection · 7 Camera field of view · 8 What is not modelled · 9 Smoothing ·
10 Compass trust · 11 Clock · 12 Validation results · 13 Pending field checks · 14 Sources

---

## 1. Conventions

### 1.1 Device frame (Android sensor coordinate system)

Quoted from the Android developer guide, *Sensors overview*, "Sensor Coordinate System"
(read 2026-12-02):

> "For most sensors, the coordinate system is defined relative to the device's screen when the
> device is held in its default orientation (see figure 1). When a device is held in its default
> orientation, the X axis is horizontal and points to the right, the Y axis is vertical and points
> up, and the Z axis points toward the outside of the screen face. In this system, coordinates
> behind the screen have negative Z values."

> "The most important point to understand about this coordinate system is that the axes are not
> swapped when the device's screen orientation changes—that is, the sensor's coordinate system
> never changes as the device moves."

> "your application must not assume that a device's natural (default) orientation is portrait. The
> natural orientation for many tablet devices is landscape. And the sensor coordinate system is
> always based on the natural orientation of a device."

So, in the **device frame**: X = right edge, Y = top edge, Z = out of the screen towards the viewer,
all for the *natural* orientation, and fixed to the hardware. The back camera looks along **−Z**.

### 1.2 World frame of the rotation vector (magnetic north)

Quoted from the Android developer guide, *Motion sensors*, "Use the rotation vector sensor":

> "The three elements of the rotation vector are equal to the last three components of a unit
> quaternion (cos(θ/2), x\*sin(θ/2), y\*sin(θ/2), z\*sin(θ/2)). Elements of the rotation vector are
> unitless. The x, y, and z axes are defined in the same way as the acceleration sensor. The
> reference coordinate system is defined as a direct orthonormal basis (see figure 1). This
> coordinate system has the following characteristics:
> X is defined as the vector product Y x Z. It is tangential to the ground at the device's current
> location and points approximately East.
> Y is tangential to the ground at the device's current location and points toward the geomagnetic
> North Pole.
> Z points toward the sky and is perpendicular to the ground plane."

and from the `SensorEvent` reference (AOSP `SensorEvent.java`):

> "values[0]: x\*sin(θ/2) · values[1]: y\*sin(θ/2) · values[2]: z\*sin(θ/2) · values[3]: cos(θ/2) ·
> values[4]: estimated heading Accuracy (in radians) (-1 if unavailable)"
> "values[3], originally optional, will always be present from SDK Level 18 onwards."

`SensorManager.getRotationMatrix` fixes the direction of the rotation:

> "[0 0 g] = R \* gravity (g = magnitude of gravity)" …
> "R is the identity matrix when the device is aligned with the world's coordinate system, that is,
> when the device's X axis points toward East, the Y axis points to the North Pole and the device
> is facing the sky."

So the rotation vector is the rotation **from the device frame to a world frame** with X ≈ East,
**Y = magnetic north**, Z = Up. In this module a `Quaternion` used as an orientation always means
*device-to-world*: `q.rotate(v_device) = v_world`. `Quaternion.fromRotationVector(values)` builds it;
when `values[3]` is missing it is rebuilt as `sqrt(max(0, 1 − x² − y² − z²))`, as
`SensorManager.getQuaternionFromVector` does. Non-finite or non-unit input (more than 10 % off unit
length, which includes all zeros) returns `null`.

A caution on the three-value form: rebuilding `w` from float32 values amplifies their rounding by
`1/(2w)`. For rotations close to 180° (`w` → 0) the rebuilt orientation is good to about
`3·10⁻⁷ / w` radians, e.g. 0.002° at `w = 0.01`. Harmless, but it is why the test tolerance for that
form scales with `1/w`.

### 1.3 The game rotation vector has no north

Quoted from the Android developer guide, *Position sensors*, "Use the game rotation vector sensor":

> "The game rotation vector sensor is identical to the Rotation vector sensor, except it does not
> use the geomagnetic field. Therefore the Y axis does not point north but instead to some other
> reference. That reference is allowed to drift by the same order of magnitude as the gyroscope
> drifts around the Z axis."

**`TYPE_GAME_ROTATION_VECTOR` must never be used to obtain an azimuth.** Its elevation and roll are
valid; its heading is arbitrary and drifts. If the app ever uses it (e.g. for smoothness during
magnetic interference), the heading must come from somewhere else: a `TYPE_ROTATION_VECTOR` sample
or a manual alignment taken *in the same session*, re-taken after every sensor restart. Nothing in
this module does that automatically; `fromRotationVector` cannot tell the two sensors apart, so the
caller is responsible for what it passes in.

`TYPE_GEOMAGNETIC_ROTATION_VECTOR` does have a north reference and the same frame (the guide: it
"is similar to the rotation vector sensor, but it doesn't use the gyroscope. The accuracy of this
sensor is lower than the normal rotation vector sensor"). It is an acceptable fallback on a device
without a gyroscope, with more jitter; it has not been tried.

### 1.4 The app's world frame, azimuth and elevation

* **World frame**: local ENU, X = East, Y = **true** north, Z = Up (`V3.EAST`, `V3.NORTH`, `V3.UP`).
* **Azimuth**: degrees from true north, clockwise seen from above (east = 90°), in `[0, 360)`.
* **Elevation**: degrees above the local horizontal, −90…+90.
* `SkyDirections.toWorld(az, el) = (cos el · sin az, cos el · cos az, sin el)`.
* **Declination** `D`: angle from true north clockwise to magnetic north, east positive (the WMM
  definition). `true azimuth = magnetic azimuth + D`.
* **Roll**: rotation of the screen about the optical axis; 0 = horizon level on screen, positive =
  device turned clockwise as its holder sees it.
* **Screen pixels**: origin top-left, x right, **y down**.
* **Rotations** are right-handed: thumb along the axis, fingers show the positive direction. A
  positive rotation about Up is counter-clockwise from above, which is why adding to an azimuth is a
  rotation about Up by the *negative* angle.

---

## 2. The chain

```
SensorEvent.values (TYPE_ROTATION_VECTOR)
   │  Quaternion.fromRotationVector            device → world(ENU, MAGNETIC north)
   ▼
OrientationSmoother.update(q, event.timestamp)  jitter filter on the quaternion (section 9)
   ▼
DeviceOrientation.toTrueNorth(q, D)             D = Wmm2025 declination at the observing city
   │                                            device → world(ENU, TRUE north)
   ▼
Alignment.apply(q)                              optional manual heading (and elevation) correction
   ▼
DeviceOrientation.viewBasis(q, displayRotation) forward / right / up of the camera and screen
   ▼
SkyProjector.project(az, el, basis, ViewPort(w, h, hfov))      → pixel, or null if behind
SkyProjector.unproject(pixel, basis, viewPort)                 → az, el of a tap
```

`hfov` comes from `CameraFov.horizontalFovDeg(...)` for the camera overlay, or is simply chosen for
the drawn sky. Without sensors the basis comes from `VirtualCamera.basis(az, el, roll)` instead of
the first five steps; everything after that is identical, so the drawn sky and the camera overlay
cannot disagree about geometry.

The smoother sits before the declination and alignment steps on purpose: those two are exact,
constant rotations and commute with the filtering, so changing an alignment takes effect at once
instead of being filtered in.

In code:

```kotlin
val raw = Quaternion.fromRotationVector(event.values) ?: return          // magnetic ENU
val smooth = smoother.update(raw, event.timestamp)
val (field, validity) = Wmm2025.field(cityLat, cityLon, 0.0, Wmm2025.decimalYear(utc.now()))
val trueNorth = DeviceOrientation.toTrueNorth(smooth, field.declinationDeg)
val basis = DeviceOrientation.viewBasis(alignment.apply(trueNorth), displayRotation)
val pixel = SkyProjector.project(satAzDeg, satElDeg, basis, ViewPort(viewW, viewH, hfovDeg))
```

(`Wmm2025.field` allocates a few small arrays per call; compute the declination once per session
or per city change, not per sensor event.)

---

## 3. Display rotation and tablets

`Display.getRotation()` (AOSP `Display.java`):

> "Returns the rotation of the screen from its "natural" orientation. … The angle is the rotation of
> the drawn graphics on the screen, which is the opposite direction of the physical rotation of the
> device. For example, if the device is rotated 90 degrees counter-clockwise, to compensate
> rendering will be rotated by 90 degrees clockwise and thus the returned value here will be
> Surface.ROTATION_90."

The optical axis is −Z whatever the rotation. The screen's right and up directions are device axes
chosen by the rotation:

| `DisplayRotation` | `Surface` constant | screen right | screen up | same as `remapCoordinateSystem(R, X, Y)` |
|---|---|---|---|---|
| `R0`   | `ROTATION_0` (0)   | +X | +Y | `AXIS_X, AXIS_Y` |
| `R90`  | `ROTATION_90` (1)  | −Y | +X | `AXIS_Y, AXIS_MINUS_X` |
| `R180` | `ROTATION_180` (2) | −X | −Y | `AXIS_MINUS_X, AXIS_MINUS_Y` |
| `R270` | `ROTATION_270` (3) | +Y | −X | `AXIS_MINUS_Y, AXIS_X` |

The `R90` pair is the one in the `SensorManager.remapCoordinateSystem` javadoc ("Using the device as
a mechanical compass when rotation is Surface.ROTATION_90: remapCoordinateSystem(inR, AXIS_Y,
AXIS_MINUS_X, outR)"). `right` and `up` equal columns 0 and 1 of the remapped matrix and `forward`
equals minus column 2; the tests port the AOSP routine and compare all four rotations for 40
arbitrary orientations.

**Landscape-natural devices (tablets) need no special case.** Both the sensor axes and
`Display.getRotation()` are defined relative to the *natural* orientation, so the table is the same
statement for every device: on a landscape-natural tablet held in its natural orientation X is the
long right edge, Y is up and the rotation is `R0`, which is numerically the same input as an upright
phone. Only the camera's `SENSOR_ORIENTATION` differs between such devices, and only `CameraFov`
uses it. The app must pass the **current** rotation (it changes while the activity is alive; the
guide: "You need to do this even if your manifest specifies portrait-only display").

What goes wrong if the rotation is ignored: the pointing stays right but the screen axes are off by
a quarter turn, so everything away from the centre is drawn rotated by 90° about the centre (a test
pins this: `R0` used in a `ROTATION_90` pose reads a roll of −90°).

`DeviceOrientation.pointing(basis)` returns azimuth, elevation and roll. Within 1° of the zenith or
nadir (`|el| > 89°`) `azimuthReliable` is false: two views 0.014° apart either side of the zenith
have azimuths 90° apart. The app should hide the compass heading there; projection is unaffected,
because it uses the basis vectors and never the azimuth.

---

## 4. True north: WMM2025 declination

### 4.1 Source and provenance

| Item | Value |
|---|---|
| Model | World Magnetic Model 2025 (WMM2025), NOAA NCEI and British Geological Survey, valid 2025.0–2030.0 |
| Product page | <https://www.ncei.noaa.gov/products/world-magnetic-model> |
| Coefficient archive | <https://www.ncei.noaa.gov/sites/default/files/2024-12/WMM2025COF.zip> — SHA-256 `2e76569370d081f2cd7919490218bd094ca9afde347b198eff5621e0af460d03` |
| `WMM.COF` inside it | header `2025.0 WMM-2025 11/13/2024`, 4554 bytes, SHA-256 `dfa8597825af4e0b87ff4198a5b4fb661b3c49f4cd090cd0164e0259b075582f` (the archive's `WMM2025.COF` is byte-identical) |
| 100 test values inside it | `WMM2025_TestValues.txt`, SHA-256 `e6975b093dddeb6153e0b23cc418425c438167e7c5b1dd795da379cb654f5819` |
| 12 test values (report Table 6) | <https://www.ncei.noaa.gov/sites/default/files/2025-02/WMM2025_TEST_VALUES.txt> — SHA-256 `ae289c94e2200e4deeae2dfdedf543a8a0e93096512b30d6a754199731f570d0` |
| Technical report | *The US/UK World Magnetic Model for 2025-2030*, <https://library.oarcloud.noaa.gov/noaa_documents.lib/NESDIS/NCEI/WWM_Report_2025.pdf> — SHA-256 `3bed06a4381b06caa0ca04296aa428a6647974bbc06ec936cf744876e4fc0f28` |
| Retrieved | 2026-12-02 |
| Licence | Public domain. Product page: "The WMM source code is in the public domain and not licensed or under copyright. The information and software may be used freely by the public. As required by 17 U.S.C. 403, third parties producing copyrighted works consisting predominantly of the material produced by U.S. government agencies must provide notice with such work(s) identifying the U.S. Government material incorporated and stating that such material is not subject to copyright protection." The generated Kotlin file names its source in its header; whether the app's notices page should mention it is for the owner to decide. |

The three data files are kept **unmodified** in `pose/src/test/resources/wmm/`; a test fails if any
checksum changes.

### 4.2 Why the coefficients are embedded as Kotlin

`Wmm2025Coefficients.kt` is generated from `WMM.COF` by `pose/tools/gen_wmm_coefficients.py`, which
copies every number as the literal text in the file (no arithmetic, so no rounding).

* Chosen over shipping the `.COF` as a runtime resource because there is then nothing to load,
  parse or fail at run time: no I/O on the sensor path, no dependency on Java-resource packaging
  surviving the Android build and shrinker, no "file missing" state to design for.
* The risk of embedding (a transcription error) is closed by a test that re-parses the official
  file and requires all 90 × 4 numbers to be exactly equal to the embedded arrays.
* The official file stays in the repository as the source of truth, with its checksum.

`android.hardware.GeomagneticField` was not used: this module may not depend on `android.*`, and the
AOSP class documents itself as "currently uses WMM-2020 which is valid until 2025" (AOSP `main`,
read 2026-12-02), with float coefficients.

### 4.3 What is implemented

Section 1.2 of the report, equation numbers as printed there:

| Step | Equations | Notes |
|---|---|---|
| Geodetic → geocentric on WGS 84 | (7), (8) | `A = 6378137 m`, `1/f = 298.257223563`, `e² = f(2 − f)` |
| Coefficients at date `t` | (9) | `t₀ = 2025.0`, linear |
| Schmidt semi-normalised Legendre functions | (5), (6) | degree and order 12 |
| Field in geocentric axes | (10), (11), (12) | reference radius `a = 6371200 m` |
| Rotation to geodetic axes | (17) | by `φ′ − φ` |
| H, F, I, D | (19) | `D = atan2(Y, X)` |
| Secular variation (extra, used for validation) | (13)–(15), (18), (20) | `Wmm2025.secularVariation` |
| Declination uncertainty (extra) | (43) | `sqrt(0.26² + (5417/H)²)` degrees |
| Blackout / Caution Zones (extra) | section 1.8 | `H < 2000 nT` / `H < 6000 nT` |

Height is height above the WGS 84 ellipsoid in km. Height above sea level may be passed instead; the
report: this "has a very small effect on the resulting magnetic field values (of the order of 1 nT
or less)". For a ground observer `0.0` is fine.

Two places where the code is written differently from the printed equations, with the same result:

1. **Poles.** Equations (11) and (16) divide by `cos φ′` and cannot be evaluated at the geographic
   poles. `SchmidtLegendre` builds `P`, `P / cos φ′` and `dP/dφ′` by three recursions, none of which
   divides by `cos φ′`. Tests check them against the report's definitions: equation (5) evaluated
   from explicit polynomial derivatives up to degree 13 (largest difference 6.9·10⁻¹³), the sample
   functions (6), equation (16) for the derivative, and the Schmidt normalisation integral.
2. **Equation (15)** is printed as `ġ cos mλ − ḣ sin mλ`. It must be `+`, as in equation (12) of
   which it is the time derivative. The official Zdot test values agree with `+` to 5·10⁻⁷ nT/yr.

### 4.4 Validity flags

* `Validity.OUTSIDE_MODEL_EPOCH` when the date is not in `2025.0 ≤ t < 2030.0`. The field is still
  computed (linear continuation). The app should say that the compass correction is out of date
  rather than stop working; the error grows roughly with the drift rates in the table below.
* `Wmm2025.declinationReliability(latitude, field)`:
  * `UNDEFINED_AT_GEOGRAPHIC_POLE` within 0.1° (11 km) of ±90°. "North" is not a direction at the
    pole. `field()` returns finite numbers there (no NaN): the vector is correct, and X/Y are taken
    along the meridian of the longitude passed in, so the declination turns degree for degree with
    that longitude (`D − λ` constant at the north pole, `D + λ` at the south pole). It must not be used.
  * `BLACKOUT_ZONE` (`H < 2000 nT`) and `CAUTION_ZONE` (`H < 6000 nT`), the report's zones around the
    magnetic poles: "Within a Blackout Zone, WMM declination values are inaccurate, and compasses
    cannot be trusted."
* Latitude outside ±90° or non-finite input throws `IllegalArgumentException`.

### 4.5 How good is "the declination of the city"?

The app knows the observing *city*, not the observer's position, and computes the declination now
and then, not continuously. Three error sources, with numbers from the model itself (test
`declinationChangesSlowlyWithPositionAndTimeWherePeopleLive`, date 2026.92):

| Place | D (°) | largest change within 50 km (°) | drift (°/year) |
|---|---|---|---|
| London | 1.23 | 0.24 | 0.17 |
| New York | −12.46 | 0.27 | 0.04 |
| Los Angeles | 11.33 | 0.14 | 0.08 |
| São Paulo | −21.91 | 0.18 | 0.06 |
| Cape Town | −26.83 | 0.49 | 0.23 |
| Chennai | −1.07 | 0.06 | 0.03 |
| Tokyo | −7.94 | 0.17 | 0.04 |
| Sydney | 12.83 | 0.27 | 0.02 |
| Reykjavik | −11.01 | 0.53 | 0.30 |
| Anchorage | 13.94 | 0.34 | 0.28 |
| Tromsø | 11.31 | 0.73 | 0.27 |
| Ushuaia | 11.62 | 0.58 | 0.09 |

* **Position**: being 50 km from the point used changes D by 0.06°–0.3° at low and middle latitudes
  and up to 0.7° at 70° N. A city-level location is ample.
* **Time**: at most 0.3°/year in this list. Recomputing once per app start is ample.
* **The model itself**: equation (43) gives a one-sigma uncertainty of about 0.3° where the
  horizontal field is strong (0.29° at H = 41 875 nT), 0.4° on global average, more than 2.7° inside
  the Blackout Zones. This is the part of the real field the model leaves out (crust, disturbances).

All three are small next to what a phone compass does (section 10). **Skipping the declination
altogether would be a 10°–27° error in half of these cities**; getting it right to a few tenths of a
degree is what matters, and the position/time approximations do not threaten that.

---

## 5. Manual alignment

The person centres a known object in the view (the Moon, a bright planet or star; the caller
supplies its true azimuth and elevation) and taps "Align".

* `Alignment.fromReference(currentBasis, refAz, refEl)` returns
  `headingOffsetDeg = wrap(refAz − azimuth of the view centre)` into (−180, 180].
  Example pinned by a test: reference at 120°, sensors say 112° → **+8°**; applying it makes the view
  centre read 120° and the reference project onto the centre pixel.
* `apply(q)` adds the heading offset to every azimuth (a rotation about world Up; elevation and roll
  untouched). It therefore corrects every later pose, not only the one it was taken at.
* With `includeElevation = true` it also stores `refEl − elevation of the view centre` and applies it
  by tipping the view about its level horizontal axis. Roll is not corrected. Default is heading
  only: the accelerometer-based elevation is normally much better than the compass heading, and a
  wobbly tap should not be allowed to degrade it.
* `Alignment()` is the reset. Two plain doubles persist it. Non-finite stored values are treated as
  0 so a damaged store cannot poison the pose.
* `currentBasis` must be the basis **without** the stored alignment for the result to replace it. If
  the person re-aligns while an alignment is active, add the results: `stored + refinement`.
* `Alignment.canAlignOn(basis, refEl)` refuses references or views above 75° elevation: a centring
  error of `e` on the sky becomes `e / cos(el)` of heading (3.9× at 75°).

What alignment does and does not fix: it absorbs any **constant** heading error, i.e. compass bias,
declination error, a camera that is not square to the body. It does not fix an error that changes
as the phone turns (soft-iron distortion) or as the person walks past steel. It should be shown as
"aligned at <time>" and be easy to reset; whether to expire it automatically is an app decision.

---

## 6. Projection

Pinhole (rectilinear) projection. For a unit sky direction `d` and a basis (forward, right, up):

```
xc = d·right   yc = d·up   zc = d·forward
x = W/2 + f·xc/zc          y = H/2 − f·yc/zc          f = (W/2) / tan(hfov/2)
```

* Square pixels are assumed; the vertical field of view follows as `2·atan((H/2)/f)`.
* `project` returns **null** when the direction is more than `MAX_OFF_AXIS_DEG = 89°` from the
  optical axis (behind the camera, or so far to the side that the pinhole image runs to infinity).
  A test scans the whole sky to make sure nothing behind the camera ever gets a pixel. Points in
  front of the camera but outside the viewport are returned, for edge arrows.
* For objects behind the camera use `SkyProjector.offAxis(az, el, basis)`: angle from the view
  centre and the on-screen bearing to turn towards.
* `unproject` is the exact inverse for every pixel, inside or outside the view.
* The projection uses vectors only, so nothing special happens at azimuth 0/360 or at the zenith.
* A viewport of size 0 (before first layout) or a field of view outside (0°, 180°) is "not valid":
  `project` returns null and `unproject` returns `(NaN, NaN)`; nothing throws.

**Drawn sky.** `VirtualCamera.basis(az, el, roll)` is built from the azimuth itself rather than from
a cross product with Up, so it is continuous through the zenith: at elevation 90° the azimuth
setting simply spins the picture about its centre. A pinhole view stretches towards the edges
(scale ∝ 1/cos² of the off-axis angle): fine up to roughly 90°–100° across, ugly beyond. A wider
drawn sky (whole-sky chart) needs a different projection (stereographic or equidistant), which is
not in this module.

---

## 7. Camera field of view and the preview crop

`CameraFov.horizontalFovDeg(focalLengthMm, sensorWidthMm, sensorHeightMm, sensorOrientationDeg,
displayRotation, previewWidthPx, previewHeightPx, bufferWidthPx, bufferHeightPx, fillCenterCrop)`
returns the field of view across the **full width of the preview view**, which is exactly the
`hfov` that `ViewPort(previewWidthPx, previewHeightPx, hfov)` needs for an overlay drawn over that
view. `CameraFov.previewFov(...)` returns the vertical angle, the focal length in pixels and the
visible fractions as well.

Inputs (Camera2):

* `LENS_INFO_AVAILABLE_FOCAL_LENGTHS` (mm; "If optical zoom is not supported, this list will only
  contain a single value corresponding to the fixed focal length of the device"), or
  `CaptureResult.LENS_FOCAL_LENGTH`;
* `SENSOR_INFO_PHYSICAL_SIZE` (mm; "The physical dimensions of the full pixel array");
* `SENSOR_ORIENTATION` ("Clockwise angle through which the output image needs to be rotated to be
  upright on the device screen in its native orientation"; 0, 90, 180, 270);
* the preview stream resolution in sensor axes (e.g. 1920 × 1080 on an upright phone too);
* the laid-out size of the preview view, and its scale type: `FILL_CENTER` ("Scale the preview,
  maintaining the source aspect ratio, so it fills the entire PreviewView, and center it in the
  view. This may cause the preview to be cropped…") or `FIT_CENTER`.

Derivation:

1. **Sensor → buffer.** The stream is taken to be the largest centred rectangle with the buffer's
   aspect ratio on the sensor: `usedWidth = min(sensorW, sensorH · bufW/bufH)`. Focal length in
   buffer pixels: `f_buf = focal · bufW / usedWidth`.
2. **Buffer → screen axes.** Width and height swap when
   `(sensorOrientation + displayRotation) mod 180 = 90`. Only this parity matters for a field of
   view. (The camera guide's `rotation = (sensorOrientationDegrees − deviceOrientationDegrees × sign
   + 360) % 360` has the same parity for either sign.)
3. **Scale.** `FILL_CENTER`: `s = max(viewW/imgW, viewH/imgH)`; `FIT_CENTER`: `min`.
4. **Pinhole.** `f = f_buf · s`; `hfov = 2·atan(viewW / 2f)`, `vfov = 2·atan(viewH / 2f)`.

Worked example (pinned by tests): focal length 4.38 mm, sensor 5.6 × 4.2 mm, `SENSOR_ORIENTATION` 90.

| Situation | horizontal | vertical |
|---|---|---|
| Full sensor, long side: `2·atan(5.6 / 8.76)` | **65.179°** | |
| Full sensor, short side: `2·atan(4.2 / 8.76)` | 51.231° | |
| Landscape display (`R90`), 4:3 stream, 4:3 view | 65.179° | 51.231° |
| Portrait display (`R0`), 4:3 stream, 3:4 view (nothing cropped) | 51.231° | 65.179° |
| Portrait, 4:3 stream, **9:16 view, `FILL_CENTER`** (75 % of the image width visible) | **39.556°** | 65.179° |
| Portrait, 4:3 stream, 9:16 view, `FIT_CENTER` (bars above and below) | 51.231° | 80.9° (view, including the bars) |
| Landscape, 16:9 stream, 16:9 view | 65.179° | 39.556° |

The crop is not a small effect: `FILL_CENTER` in a tall view costs 11.7° of horizontal field in this
example. Note that 75 % of the width is 75 % of the *tangent*, not of the angle.

With `FIT_CENTER` the returned angle spans the bars too. That is deliberate: the overlay canvas is
the view, and with this number overlay pixels line up with image pixels (a test checks that the
top of the image lands 240 px down, where the bar ends).

Invalid characteristics (non-positive or non-finite sizes, an orientation that is not a multiple of
90) throw `IllegalArgumentException`; the app should catch it and fall back to the drawn sky rather
than guess a field of view.

Assumptions in this derivation that the app must make true, or accept the error:

* zoom ratio 1.0, no digital zoom (`CONTROL_ZOOM_RATIO` / `SCALER_CROP_REGION` at default);
* video stabilisation off (electronic stabilisation crops and shifts the image);
* the stream really is a maximal centred crop of the *full pixel array*. In reality streams are cut
  from the active array, which is a little smaller than the pixel array, and some devices bin or
  crop differently per resolution;
* the focal length and sensor size reported by the device are true. They are manufacturer-entered
  numbers of unknown tolerance;
* the camera in use is the physical camera whose characteristics were read (logical multi-camera
  devices can switch lenses underneath).

---

## 8. What is NOT modelled, and what to expect

Effects are given as geometry, so they can be scaled to any device. Device-specific magnitudes are
**not measured**; where a size is quoted it is an assumption for illustration and is marked so.

| Not modelled | Effect on the overlay | Size |
|---|---|---|
| **Field-of-view error** (see the assumptions above) | Marks are right at the centre and drift radially towards the edges, proportionally to distance from the centre. | A relative error `ε` in focal length displaces a mark at the edge of the view by `ε · W/2` pixels: 3 % → 16 px on a 1080-px-wide view. |
| **Lens distortion** (no distortion model in v1; `LENS_DISTORTION` is not read) | Same signature as a field-of-view error but growing faster than linearly towards the corners; zero at the centre. Most phones correct distortion before the preview, in which case the residual is small. | Each 1 % of radial distortion at half-field-angle `θ` is `0.01·sinθ·cosθ` radians: 0.26° at the edge of a 65° view, about 5 px on a 1080-px-wide view. |
| **Rolling shutter** | While the phone turns, the top and bottom of the frame are exposed at different times; marks are sheared relative to the picture. Nothing when the phone is still. | `ω · t_readout`. With an assumed 20 ms readout and a 30°/s pan: 0.6° between top and bottom. |
| **Latency mismatch** between the camera picture on screen and the sensor pose used for the overlay | While the phone turns, marks lead or trail the picture by a constant angle, snapping back when it stops. | `ω · Δt`. With an assumed 100 ms mismatch at 30°/s: 3°. The smoother adds its own 2.1° at that rate (section 9). |
| **Camera not square to the body**, optical image stabilisation moving the lens | A constant offset of the whole overlay (plus slow wander with OIS). | Unknown per device; manual alignment with elevation removes the constant part. |
| **Sensor-to-frame time alignment** | The pose is taken "now", not at the frame's exposure time. Part of the latency row above. | — |
| **Atmospheric refraction, parallax** | Not this module's business (it draws the azimuth/elevation it is given). Refraction lifts objects by roughly half a degree at the horizon and about a tenth of a degree at 10° elevation (textbook figures, not computed here). | Belongs to the ephemeris side. |
| **Front camera** | Not supported: the basis is for the back camera (−Z). A front camera would need +Z and a mirrored x. | — |

Rule of thumb for the app's wording: with a phone held still, pointing error is dominated by the
compass (several degrees, section 10), not by anything in this table. The overlay should therefore
be presented as "look about here", with marks large enough to be honest about that.

---

## 9. Smoothing

`OrientationSmoother(timeConstantMs = 80, snapDeg = 25, maxGapMs = 500)`.

Design:

* State is one unit quaternion. Each sample: `state = slerp(state, sample, α)`, with
  `α = 1 − exp(−dt/τ)` and `dt` from the sensor timestamps. Using the true `dt` makes the response
  the same at 50 Hz, 100 Hz or with dropped samples (a test feeds the same 80 ms as 1, 4 and 16
  samples and gets the same result).
* The interpolation is on the rotation itself, along the shortest arc. Euler angles are never
  averaged, so there is no 359°→0° wrap problem and no trouble near the zenith.
* `q` and `−q` are the same orientation; sensors may flip the sign at any time. `slerp` negates the
  target when the dot product is negative. A test alternates `q`/`−q` and requires no motion at all.
* **Snap** (take the sample as is) on the first sample, after `reset()`, when the sample is more than
  `snapDeg` from the state, when more than `maxGapMs` passed since the last sample, or when time ran
  backwards. Chasing a large jump slowly would smear the sky across the screen for a quarter of a
  second.
* Non-finite samples are ignored; if there is no state yet the bad sample is returned unchanged so
  the failure stays visible (no made-up orientation).
* Methods are synchronised (sensor thread vs. UI thread).

Behaviour, all pinned by tests:

| Quantity | Formula | At τ = 80 ms, 50 Hz |
|---|---|---|
| Step response (step < snap) | error = step · `exp(−t/τ)` | 37 % left after 80 ms, 5 % after 240 ms |
| Lag while turning at rate ω | `ω · dt · (1 − α)/α` ≈ `ω · (τ − dt/2)` | **2.11° at 30°/s**; 0.70° at 10°/s |
| Jitter reduction (independent noise) | `sqrt(α / (2 − α))` | to 35 % (25 % at 100 Hz) |
| Fastest steady turn before the lag itself reaches `snapDeg` | `snapDeg · α / (dt · (1 − α))` | about 355°/s |

Lag is the price of smoothness. 80 ms is a starting value chosen from these formulas, not from a
device; it has to be tuned by eye on real hardware (section 13). Android delivers
`SENSOR_DELAY_GAME` at 20 000 µs (50 Hz); rates above 200 Hz need a manifest permission and are not
needed here.

---

## 10. How far to trust the compass

### 10.1 Sensor accuracy status is not angular accuracy

Android reports `SENSOR_STATUS_UNRELIABLE / ACCURACY_LOW / ACCURACY_MEDIUM / ACCURACY_HIGH`. Their
definitions (AOSP `SensorManager.java`) are about calibration, not degrees:

> "This sensor is reporting data with maximum accuracy" (HIGH) · "…an average level of accuracy,
> calibration with the environment may improve the readings" (MEDIUM) · "…low accuracy, calibration
> with the environment is needed" (LOW) · "The values returned by this sensor cannot be trusted,
> calibration is needed or the environment doesn't allow readings" (UNRELIABLE)

`HIGH` means the driver's calibration routine is content with the data it has seen. It does not say
the heading is within any number of degrees: a phone lying next to a steel table leg can report
`HIGH` and be 30° out, because a *steady* disturbing field looks like a perfectly good magnetic
field to the calibration. `values[4]` of the rotation vector ("estimated heading Accuracy (in
radians)") is likewise the fusion filter's self-assessment (`Quaternion.headingAccuracyDeg`).

So: the status is **passed through and can only lower** the verdict (`UNRELIABLE` → `POOR`, `LOW` →
at best `QUESTIONABLE`, `NO_CONTACT` → `UNAVAILABLE`); `MEDIUM`/`HIGH` change nothing and are never
shown to the user as accuracy.

### 10.2 Magnetic interference detection

`CompassCheck.assess(measuredMicroTesla, expectedTotalNt, androidAccuracy)` compares the measured
field **strength** (magnitude of the calibrated `TYPE_MAGNETIC_FIELD` vector, µT) with the model's
total intensity `F` (nT) for the place and date:

| `abs(measured·1000 / expected − 1)` | verdict |
|---|---|
| ≤ 0.15 | `GOOD` |
| ≤ 0.30 | `QUESTIONABLE` |
| larger | `POOR` |
| no reading, non-finite, expected ≤ 0, or `NO_CONTACT` | `UNAVAILABLE` |

Why these numbers: the model is good to about 0.3 % of the field (138 nT global RMS in F, report
equation 38), local geology adds a few hundred nT, so a calibrated magnetometer in a clean place
should be within a few percent. 15 % leaves room for an imperfect sensor and still catches steel
furniture, cars, loudspeakers and magnetic cases. **The thresholds are heuristics and have not been
tuned on devices.**

What the check cannot do, in numbers. A disturbing field `b` at right angles to the Earth's field
barely changes the strength (second order) but turns the heading by up to `asin(b / H)`, where `H`
is the *horizontal* intensity, which is smaller than the total. In London (H ≈ 19.6 µT of
F ≈ 49.1 µT, from the model): a 2 µT east-west disturbance turns the compass by 5.9° while changing
the measured strength by 0.08 %, far inside `GOOD`. So:

* `POOR`/`QUESTIONABLE` are reliable warnings.
* `GOOD` means "no evidence of interference", **not** "the heading is right".

A stronger test exists and is recommended for a later version: compare the measured *dip angle*
(angle between the magnetic vector and gravity) with `Field.inclinationDeg`. It catches
disturbances the strength test misses. It needs the gravity vector and is not implemented.

For scale: a calibrated phone compass in a clean outdoor place is commonly a few degrees out, and
tens of degrees near steel. That figure is general experience, not a measurement made for this
project; section 13 asks for it to be measured.

---

## 11. Clock

Satellites cross the sky quickly: the International Space Station overhead moves about 1° per
second (7.66 km/s at ~420 km range). The prediction time has to be right to a fraction of a second,
and it must be the time of the *measurement*, not of the drawing.

`MonotonicUtc(wallClockMillis, elapsedRealtimeNanos)`:

* `SensorEvent.timestamp` is on the `SystemClock.elapsedRealtimeNanos()` time base (monotonic,
  counts through sleep). `toInstant(elapsedNanos)` maps such a timestamp to UTC with one stored
  offset; `now()` maps the current monotonic time.
* The wall clock is read **only in `resync()`** (constructor, and when asked). Between resyncs a
  wall clock that is set or slewed cannot make the sky jump between two frames.
* `resync()` brackets the wall-clock read with two monotonic reads and uses their midpoint.
* The app calls `resync()` on `ACTION_TIME_CHANGED` and `ACTION_TIMEZONE_CHANGED`. A time-zone change
  does not move UTC (`currentTimeMillis()` is UTC), so that resync is a no-op in effect; it is done
  because the two broadcasts tend to come together when a phone corrects itself after travel.
* `resyncIfDrifted(maxDriftMillis = 500)` re-anchors when the wall clock has moved against the
  mapping by more than the tolerance; call it when the sky screen comes to the foreground.
  `driftMillis()` exposes the number.
* `plausibility()` is `IMPLAUSIBLE` when the wall clock as it reads now, or the mapped time, is
  before 2025-01-01 or from 2100-01-01 on (both bounds are constructor parameters). A phone that
  lost its clock typically reads 1970 or its build date. `OK` only says the date is not absurd.

Limit: there is no independent time source in this module. If the phone's clock is 5 s wrong, fast
satellites are drawn up to 5° from where they are, and nothing here can know. If that matters, the
app needs network time or GNSS time; that is outside `pose`.

---

## 12. Validation results

All on the JVM (JDK 21, target 17), 2026-12-02. `./gradlew -q :pose:test`: **132 tests, 0 failures,
0 skipped**, in 11 classes.

### 12.1 WMM2025 against official values

| Check | Points | Result (largest difference) |
|---|---|---|
| Embedded coefficients vs `WMM.COF` | 90 × 4 numbers | exactly equal |
| Dipole axis from g₁⁰, g₁¹, h₁¹ vs report section 1.5 (9.21°, 72.76° W) | 1 | within 0.005° |
| **Report Table 6** (`WMM2025_TEST_VALUES.txt`): X, Y, Z, H, F to 0.1 nT; I, D to 0.01° | 12 | X 0.048, Y 0.044, Z 0.049, H 0.050, F 0.045 nT; I 0.0050°, D 0.0046°. **All within the published rounding** (half a unit of the last printed digit). |
| Same table, rates (0.1 nT/yr, 0.01°/yr) | 12 | Xdot 0.045, Ydot 0.049, Zdot 0.047, Hdot 0.042, Fdot 0.050 nT/yr; Idot 0.0049, Ddot 0.0047 °/yr. All within rounding. |
| **100 test values** shipped with the coefficients: D, I to 0.01° | 100 | D 0.0050°, I 0.0050°. All within rounding. |
| Same file: Y, Z printed to 10⁻⁶ nT | 100 | Y 5.0·10⁻⁷, Z 2.2·10⁻⁶ nT |
| Same file: **X, H, F** printed to 10⁻⁶ nT | 100 | **X 7.2·10⁻⁴, H 7.0·10⁻⁴, F 4.3·10⁻⁴ nT. Not within the printed precision; see below.** |
| Same file: rates printed to 10⁻⁶ | 100 | Xdot 9.5·10⁻⁷, Ydot 4.8·10⁻⁷, Zdot 4.9·10⁻⁷, Hdot 1.5·10⁻⁶, Fdot 8.4·10⁻⁷ nT/yr; Idot, Ddot 5.0·10⁻⁷ °/yr |
| Report equations evaluated in 40-digit arithmetic (derived, not official) | 100 × (X, Y, Z) | **8.7·10⁻¹¹ nT** |
| Field at the published dip poles (85.76° N 139.30° E; 63.85° S 135.08° E) is vertical | 2 | H = 1.1 nT and 1.5 nT (of F = 57 700 and 66 700 nT) |
| Geographic poles: finite, flagged, continuous along the meridian | 2 × 17 longitudes | no NaN; H, Z, F, I independent of longitude to 10⁻⁶ nT |

**The X column of the 100-point file.** The 100-point file prints intensities to six decimals. Its
Y and Z agree with this implementation to that precision, but its north component X differs by up
to 7.2·10⁻⁴ nT (two parts in 10⁸ of the field), and H and F follow. The difference is zero at the
equator and largest at middle latitudes. To find out which side is off, the report's equations
were evaluated independently: closed-form Legendre functions from exact rational polynomials, all
sums in 40-digit arithmetic (`pose/tools/wmm_exact_reference.py`, output kept as
`derived_exact_reference_100.txt`). This implementation agrees with that evaluation to
8.7·10⁻¹¹ nT; the official file differs from it by the same 7.2·10⁻⁴ nT. A double-precision port of
the algorithm in NOAA's own C library (`GeomagnetismLibrary.c` from `wmm2025_Linux.zip`, read, not
executed) gives the same 7.2·10⁻⁴ nT difference from the file. So the implementation follows the
published equations to the limit of double precision, and the file's X column was evidently
produced by a slightly different computation. **The cause was not identified.** It has no practical
weight: 10⁻³ nT in X moves the declination by less than 3·10⁻⁶ degrees. It is recorded because the
task asked for agreement "within the stated rounding", and for X, H and F of this file that is not
achieved (tolerance used: 10⁻³ nT). One test pins the size of the discrepancy so that a corrected
official file would be noticed.

### 12.2 Geometry

| Check | Result |
|---|---|
| `fromRotationVector` vs AOSP `getRotationMatrixFromVector` (ported), 40 orientations × (3, 4, 5 values) | all 9 matrix entries within 10⁻⁶ (4/5 values); within `10⁻⁶ + 3·10⁻⁷/w` (3 values, float32 limit) |
| `viewBasis` vs AOSP `remapCoordinateSystem` (ported), 40 orientations × 4 rotations | right, up, forward within 2·10⁻⁶ |
| Flat-phone heading vs AOSP `getOrientation` azimuth | 30.0000° both |
| Physical poses (flat face-up; upright facing N/E/S/W; tilted back 45°; tilted forward 30°; landscape `R90`, `R270`; upside-down `R180`; landscape tilted 60°; overhead) | azimuth, elevation, roll within 10⁻⁴° (10⁻³° for the two vertical poses); float32 input |
| Declination +10° on a magnetic heading of 0° | true azimuth 10.0000°; elevation and roll unchanged for 40 orientations |
| `project`: centre → centre; half-FOV right → right edge; half vertical FOV up → y = 0 | within 10⁻⁹ px |
| `unproject ∘ project` over 5 cameras × 2 viewports × grid (inside and outside the view) | within 10⁻⁷ px |
| Behind-camera guard, whole-sky scan at 6° steps | a pixel is returned exactly for directions ≤ 89° off axis |
| Azimuth seam 355°…5° in 0.25° steps | x increases by 3.5–5.0 px per step, no jump |
| Zenith: camera steered 80°→90° in 0.5° steps | star moves 7.5–9.5 px per step, no jump, no NaN |
| `CameraFov` reference camera | 65.17907°, 51.23097°, 39.55606° (table in section 7) |
| Alignment 120° vs 112° | offset +8.000000000°; reference then at the centre pixel within 10⁻⁶ px |
| Smoother | step response, lag (2.11249° at 30°/s) and jitter ratio (0.3527) equal the formulas |

### 12.3 Do the tests notice mistakes?

`pose/tools/mutation_check.py` applies 44 deliberate single-line bugs to the main sources, one at a
time, and runs the suite: flipped declination sign, swapped `R90`/`R270` axes, camera axis +Z,
mirrored azimuth, screen y up, missing behind-camera guard, slerp the long way round, wrong
quaternion product order, conjugated rotation vector, wrong crop parity, fixed smoother gain, no
snap, alignment signs, Android `HIGH` rescuing a bad compass, µT/nT mix-up, resync doing nothing,
one changed digit in a main-field and in a secular-variation coefficient, sphere instead of
ellipsoid, wrong reference radius, wrong validity bound, and so on. **All 44 were caught (0
survivors)**, each by between 1 and 25 failing tests. This shows the tests are sensitive to the
conventions they claim to check; it does not show the conventions match real hardware.

---

## 13. Pending field checks (nothing here has been validated on a device)

1. **End-to-end sign and axis check on a real phone**, portrait and both landscapes, and on a
   landscape-natural tablet: turn right → sky moves left; tilt up → horizon moves down; `ROTATION_90`
   and `ROTATION_270` not swapped. The conventions are taken from the documentation and checked
   against ported AOSP code, but not against hardware.
2. **Heading against a known direction** (sun, Moon or a landmark of known bearing) outdoors, away
   from steel, on several devices: the real compass error after `toTrueNorth`, and whether it is
   constant enough for manual alignment to hold.
3. **Declination sign in practice**: at a place with a large declination, the true-north result is
   closer to truth than the magnetic one.
4. **Camera overlay registration**: with the phone on a tripod, do marks sit on their targets at the
   centre *and* at the edges? Edge error measures the field-of-view error and lens distortion
   (section 8). Repeat per supported aspect ratio, in `FILL_CENTER`, portrait and landscape.
5. **What `SENSOR_INFO_PHYSICAL_SIZE`, focal length and the stream crop really are** on the target
   devices, including devices with several back cameras and any that crop the preview differently.
6. **Stabilisation and zoom**: confirm the preview is configured without EIS/zoom, or measure the crop.
7. **Latency**: pan at a steady rate and measure by how much the overlay leads or trails the picture;
   decide whether the smoother's 80 ms should change or the overlay should be predicted forward.
8. **Smoother tuning by eye**: jitter when held still vs. lag when panning, at the delivered sensor
   rate; confirm `snapDeg = 25` does not cause visible popping in normal use.
9. **`CompassCheck` thresholds**: measured field strength in clean places vs. `Field.totalNt` across
   devices (is ±15 % right?), and next to typical indoor interference.
10. **Sensor quirks**: devices that send a three-value rotation vector, a non-unit quaternion, or no
    `TYPE_ROTATION_VECTOR` at all; behaviour of the accuracy status over time.
11. **Clock**: `MonotonicUtc` wired to the real broadcasts; behaviour after the user changes the
    time, after a time-zone change, and after deep sleep; how wrong real phone clocks are.
12. **Zenith behaviour**: holding the phone overhead, the overlay stays stable while the heading
    readout is hidden.
13. **Android packaging**: the module compiles for the JVM here; confirm it builds into the app
    (`java.time` needs API 26+ or core-library desugaring) and that nothing is stripped.

---

## 14. Sources

Android (all read 2026-12-02):

* Sensors overview, "Sensor Coordinate System" and "Sensor Rate-Limiting":
  <https://developer.android.com/develop/sensors-and-location/sensors/sensors_overview>
* Position sensors (game rotation vector, orientation angles):
  <https://developer.android.com/develop/sensors-and-location/sensors/sensors_position>
* Motion sensors (rotation vector):
  <https://developer.android.com/develop/sensors-and-location/sensors/sensors_motion>
* Camera preview (relative rotation formula):
  <https://developer.android.com/media/camera/camera2/camera-preview>
* AOSP `frameworks/base`, branch `main`: `core/java/android/hardware/SensorManager.java`
  (`getRotationMatrix`, `getRotationMatrixFromVector`, `getQuaternionFromVector`,
  `remapCoordinateSystem`, `getOrientation`, `SENSOR_STATUS_*`, sensor delays),
  `core/java/android/hardware/SensorEvent.java`, `core/java/android/view/Display.java`,
  `core/java/android/view/Surface.java`, `core/java/android/hardware/camera2/CameraCharacteristics.java`,
  `core/java/android/hardware/GeomagneticField.java`; AndroidX `camera/camera-view/.../PreviewView.java`
  (branch `androidx-main`). Browsed at <https://android.googlesource.com/>. Apache License 2.0. The
  test helper `AndroidReference.kt` is a transcription of three of these routines, used only as a
  reference to compare against.

World Magnetic Model:

* NOAA NCEI and British Geological Survey, *The US/UK World Magnetic Model for 2025-2030*, technical
  report, 2024/2025. Sections 1.2 (equations 3–20), 1.5 (poles), 1.8 (Blackout Zones), 1.12 (test
  values, Table 6), 3.4 (error model, equations 27–43). URLs and checksums in section 4.1.
* NOAA NCEI, WMM2025 coefficient file and test values (`WMM2025COF.zip`), and the WMM2025 Linux
  software (`https://www.ngdc.noaa.gov/geomag/WMM/data/WMM2025/wmm2025_Linux.zip`, SHA-256
  `e3a0fb9c9275f72574200456da20c3e7408dd7fa54e48abf3c4a0681b1ed3c2b`; its `GeomagnetismLibrary.c` was
  read for the comparison in section 12.1 and is not used or copied in this module).
* The Legendre-function definition the report cites: Heiskanen and Moritz, *Physical Geodesy*, 1967,
  equation 1-60.

## Appendix: files

```
pose/src/main/kotlin/ark/spacetrace/pose/
  V3.kt  Angles.kt  Quaternion.kt        vectors, angle helpers, quaternions, fromRotationVector
  DeviceOrientation.kt                   DisplayRotation, ViewBasis, Pointing, DeviceOrientation
  SkyDirections.kt                       azimuth/elevation <-> ENU
  SkyProjector.kt                        ViewPort, ScreenPoint, OffAxis, SkyProjector, VirtualCamera
  CameraFov.kt                           field of view from Camera2 characteristics and the crop
  OrientationSmoother.kt                 quaternion low-pass
  Alignment.kt                           manual alignment
  Wmm2025.kt  Wmm2025Coefficients.kt     magnetic model (the second file is generated)
  CompassCheck.kt                        field-strength plausibility
  MonotonicUtc.kt                        elapsedRealtime -> UTC
pose/src/test/kotlin/ark/spacetrace/pose/   11 test classes + AndroidReference.kt, TestSupport.kt
pose/src/test/resources/wmm/                official files (unmodified) + derived_exact_reference_100.txt
pose/tools/gen_wmm_coefficients.py          WMM.COF -> Wmm2025Coefficients.kt
pose/tools/wmm_exact_reference.py           40-digit reference (needs mpmath)
pose/tools/mutation_check.py                deliberate-bug check of the test suite
```
