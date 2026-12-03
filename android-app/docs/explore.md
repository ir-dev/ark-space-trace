# Explore around Earth (3D)

The 3D view of everything in the app's catalogue around the Earth: a day/night globe, one small
shape per object, the chosen object's orbit and ground track, a time control, filters, and five
guided tours. This note records how it is built, the maths it rests on, what is simplified, what
was measured and what has not been checked. Numbers marked "measured" come from the runs named
beside them; nothing here is an estimate presented as a measurement.

## 1. Where the code is

| Part | Files | Notes |
|---|---|---|
| Science (pure JVM, `:sky`) | `sky/src/main/kotlin/ark/spacetrace/sky/scene/OrbitScene.kt` | positions of the whole catalogue at an instant, one object exactly, ground track, orbit path, Sun, supported time window, Sun-synchronous test |
| | `.../scene/SceneView.kt` | display scaling, interpolation between batches, camera geometry, Earth occlusion, projection, tap picking |
| | `.../scene/SceneCamera.kt` | the camera's state: Earth view, follow view, eased moves |
| | `sky/.../SkyEngine.kt` | one addition: `fun propagator(id: Long): Sgp4Propagator?`, so the scene shares the engine's propagators instead of building a second set |
| Tests | `sky/src/test/kotlin/ark/spacetrace/sky/scene/OrbitSceneTest.kt`, `SceneViewTest.kt`, `SceneBenchmarkTest.kt` | 37 tests |
| Screen (`:app`) | `app/src/main/kotlin/ark/spacetrace/app/feature/explore/ExploreScreen.kt` | layout, sheets, gestures, the entry point `ExploreScreen(...)` |
| | `ExploreViewModel.kt` | state, the propagation loops, selection, tours |
| | `ExploreRenderer.kt` | `GLSurfaceView` + OpenGL ES 3.0 renderer and its shaders |
| | `ExplorePanels.kt` | sheets, time controls, filters, legend, object card, tour panel, list |
| | `ExploreClock.kt`, `ExploreTours.kt`, `ExploreWords.kt` | the scene's clock, the tours, the wording |
| Earth pictures | `app/src/main/kotlin/ark/spacetrace/app/data/EarthPictures.kt` | which picture the globe wears, and the optional daily download (§2a) |
| | `app/src/main/assets/earth/*.webp`, `tools/assets/make_earth_textures.py`, `docs/licences/NASA-imagery.md` | the pictures, how they were made, their sources |
| Object pictures | `app/src/main/kotlin/ark/spacetrace/app/ui/pictures/ObjectPictures.kt` | the photo or general drawing on a card |
| Full screen | `app/src/main/kotlin/ark/spacetrace/app/ui/FullScreen.kt` | hides the system bars while the scene is open |
| Tests | `app/src/test/kotlin/ark/spacetrace/app/feature/explore/ExploreClockTest.kt`, `ExploreToursTest.kt` | 25 tests |

No dependency was added. No native code of our own.

## 2. Renderer: `GLSurfaceView` + OpenGL ES 3.0

The Phase 0 decision stands: the scene is drawn with the platform's `GLSurfaceView` and OpenGL
ES 3.0 (`android.opengl.GLES30`), with shaders kept as strings in `ExploreRenderer.kt`.

Why not Filament or another engine: the scene is one globe, a few lines and one batch of points.
That needs five draw calls, not a scene graph, and an engine would add native libraries (APK size
per ABI, another licence to carry, a second thing to keep working on old devices) for nothing the
picture uses. ES 3.0 gives instanced drawing (`glDrawArraysInstanced`) and vertex array objects in
core, which is what batching thousands of markers needs; it is available on every device from
API 18 with a capable GPU. A device that reports less than ES 3.0 gets a sentence and the list of
objects in words instead of the picture (`supportsGlEs3`).

How a frame is drawn (GL thread):

1. Stars: 420 decorative points, one draw call. They are turned by GMST so that they drift as the
   Earth turns; they are not a star chart.
2. Globe: the WGS-84 ellipsoid as a 64 x 128 grid with three textures (§2a): a day picture, the
   city lights, and the real picture of one day. The fragment shader mixes day and night with
   the Sun's direction: the day side has a soft glint of the Sun on the sea, the edge of night is
   tinted warm, and the night side shows the city lights over a map dim enough to look like night
   and bright enough to show where the land is. There is a thin blue rim, and the edge fades into
   the background instead of being multisampled.
2b. Air: the back faces of a slightly larger ball (radius 1.06) drawn additively, a blue glow
   round the day side that fades towards night. Skipped when the camera is inside that ball.
3. Lines: the chosen object's orbit path, ground track and the short line from the object down to
   the ground, as instanced screen-space quads (constant width in pixels). In see-through mode a
   second pass draws the parts behind the Earth faintly.
4. Markers: every object in ONE instanced draw call. The shape is drawn in the fragment shader
   from a signed distance: square with panels (satellite), triangle (rocket part), diamond
   (debris), circle (unknown type). Flags per instance: hollow (behind the Earth, see-through
   mode), faded (not what a tour stop is about), ring (chosen).

There is never a mesh, a view or a label per record. The only text in the scene is the chosen
object's name, a Compose `Text` placed over the surface.

EGL: RGB888, a 24-bit depth buffer (16 if 24 is not offered), no multisampling. The near plane
follows the camera (`max(0.02, min((eye - 1.02) / 2, toTarget * 0.4))`), the far plane is
`eye + 90` scene units, which keeps depth precision when the camera is close to a low orbit.

## 2a. The pictures on the globe

All are NASA pictures, 2048 x 1024, equirectangular; sources, credits and checksums are in
`docs/licences/NASA-imagery.md`.

| Picture | File | When it is used |
|---|---|---|
| Map of the season | `earth_day_01/04/07/10.webp` (Blue Marble, one per season) | "Map" in the Show sheet, and under the real picture where that has no data. The month nearest to today's date is loaded when the scene opens: snow and green move with the seasons. |
| City lights | `earth_night.webp` (Black Marble 2016) | the night side, always |
| One real day | `earth_real_sample.webp` (2 December 2026), or a newer download | "Real picture" in the Show sheet, which is the default |

The real picture is what a weather satellite (NOAA-20) saw of the whole Earth on one day, joined
from the strips of its orbits, so it has that day's real clouds. Three rules keep it honest:

* It always carries its date: a tag over the scene ("Real picture of Earth: 2 December 2026"),
  the Show sheet and the scene's spoken description. The Show sheet says in words that the clouds
  are from that day and are not today's weather. The app makes no weather claim anywhere.
* It is a picture of one day, not of the moment shown: time controls move the day/night line and
  the objects, not the clouds.
* Where the satellite saw nothing (the polar night, small gaps between strips) the picture is
  black; the shader shows the season's map there instead.

Newer pictures: off by default. With "Fetch newer pictures from NASA" switched on in the
grown-ups' area, `EarthTodayRepository` asks NASA GIBS for the newest finished day (now minus 42
hours, UTC date) when the scene opens, at most once per 6 hours, only on an unmetered network,
and keeps the answer only if it decodes as a 2048 x 1024 picture (about 0.5 MB). The request is
the same for every user: a date and a picture size, no city and no identifier. Switching it off,
or "delete everything", removes the download and the bundled picture is used again.

## 3. Frames and maths

**Frame.** The scene is Earth-fixed. Scene axes are the ECEF axes of `:orbit-core` (+x at
0° N 0° E, +y at 0° N 90° E, +z at the north pole); the unit is one WGS-84 equatorial radius
(6378.137 km). The globe never turns; objects, the Sun's direction and so the day/night line move.
ECEF is what `:orbit-core` defines: PEF = R3(GMST) x TEME with UT1 = UTC and no polar motion
(docs/science.md §3.2). `OrbitScene` calls `Frames` for this and does not repeat the rotation.

**Positions.** `OrbitScene.states(at)` runs SGP4 once per usable object through
`StateCalculator` and stores ECEF position [km] and Earth-relative velocity [km/s] in flat
arrays, with a status per object:

* `OK`: has a position.
* `OUT_OF_BOUNDS`: the element set does not support this time (`PropagationBounds`: 14 days from
  the epoch for a near-Earth object, 60 days for a deep-space one). No position.
* `FAILED`: SGP4 gave no state. No position.

An object without a position is not drawn, not listed, not counted as "around Earth", and cannot
be chosen. The screen says how many were left out. Nothing is ever drawn at an invented place.
`EpochSpan` (fresh / ageing / stale) is kept per object for the card.

**Between batches.** SGP4 for the whole catalogue runs a few times a second on a background
thread. Each display frame places every object on the cubic Hermite curve through the two newest
batches, using both positions and both velocities (`SceneMotion`). Measured error against SGP4
(all 429 objects of the demo, 9 instants per span): 0.0010 km for batches 15 s apart, 0.018 km for
150 s, 4.4 km for 600 s. The app's largest spacing is 150 s of scene time (600x speed, a batch
every 0.25 s), so interpolation error is at most about 20 m, far below one pixel. A frame is only
drawn from a pair of batches that belongs to the clock in use and covers the frame's time;
otherwise the markers are left out of that frame rather than extrapolated far.

**The chosen object** is not interpolated: its position comes from SGP4 for the exact time of
every frame (`OrbitScene.positionEcefKm`, allocation-free). The card's height and speed come from
`OrbitScene.objectState` (the same `StateCalculator` numbers as the Sky screen).

**Sun.** `OrbitScene.sun(at)` turns `SunModel`'s direction into ECEF with the same GMST. Checked
against the almanac: subsolar latitude -23.436° at the December solstice, +23.436° in June,
0.002° at the March equinox.

**Ground track.** Sub-points (WGS-84 latitude and longitude from `Frames.ecefToGeodetic`) from one
period before to one period after the scene's time, 180 samples per period, with samples added
where neighbouring points are more than a few degrees apart (the fast part of an oval orbit). It
is split at the date line and where the data stop. Measured for the ISS: 365 points, 3 pieces,
2 date-line crossings, largest step 1.93°, reaching 51.78° latitude (inclination 51.63°). It is
drawn 0.004 radii (about 25 km) above the ellipsoid so that it does not flicker against the
globe; the part still to come is brighter than the part already flown.

**Orbit path.** One revolution sampled in the inertial (TEME) frame and rotated, all samples by
the same GMST of the frame being drawn, into the Earth-fixed scene. That is the ring the object is
travelling along now. It is deliberately not the same thing as the ground track: over one
revolution the Earth turns under the ring, which is why the track does not close.

**Sun-synchronous** is decided from the elements: the J2 nodal precession rate must be the Sun's
mean motion along the ecliptic, 0.9856°/day, within 0.06°/day. Measured: ISS -4.952°/day,
NOAA 20 +0.9892°/day; 92 of the demo's 429 objects qualify. No name or group decides it.

**Time window.** `OrbitScene.supportedWindow` is the longest stretch around a time in which at
least half of the objects have elements that support it. For the demo data it is
2026-11-17T18:53Z .. 2026-12-16T04:01Z. The screen's slider is that window cut to one day back and
two days ahead.

## 4. Two scales, always labelled

Distances are changed for display in exactly one function, `SceneScaling.displayRadius`. Every
number the screen prints (height, speed) comes from the kilometre values, never from the picture.

* **True scale** ("True scale: real distances"): d = rho, with rho the geocentric distance in
  Earth radii. A geostationary satellite is 6.61 radii from the centre; the screen says the child
  may need to zoom out to find the ring.
* **Overview** ("Overview: far distances are squeezed", the default): d = 1 + ln(1 + (rho - 1)).
  It is continuous with slope 1 at the surface and its slope only falls with height, so low orbits
  are drawn at almost their real height (400 km: 1.063 -> 1.061), nothing is ever drawn higher
  than it is, and the order of heights never changes. GPS 4.17 -> 2.43, geostationary
  6.61 -> 2.89. Directions from the Earth's centre are unchanged.

Markers are a fixed size in pixels in both modes (about 6 dp half-width, smaller when more than
600 are drawn, larger for the chosen one). At true size no object would cover a pixel, so the tag
"Object markers are enlarged" is always on the scene, and the legend explains it.

## 5. What the Earth hides

In the physical view an object behind the Earth is not drawn. This is decided on the CPU for
every object and frame, exactly for the drawn globe: `EarthOcclusion` stretches the eye and the
object along z by a/b, which turns the WGS-84 ellipsoid into a unit sphere and keeps lines
straight, then tests the segment against the sphere. Checked against a brute-force march along
4000 sight lines: 0 differences. Markers therefore need no depth test, and a hidden marker cannot
be tapped.

"See through Earth" is a switch in the Show sheet. It draws the hidden objects too, as hollow
shapes, and puts the tag "See-through Earth: empty shapes are behind Earth" on the scene for as
long as it is on. The switch's text says that the Earth is really solid.

In the overview the test is made on the displayed positions (what the picture shows). Because the
overview pulls far objects inward, a high object near the Earth's edge can be hidden in the
overview and visible at true scale, or the other way round. The card's "behind Earth" line
describes the picture in the scale in use.

## 6. Time

`ExploreClock` either follows the real clock or runs from an anchor at a speed (0 = paused, 1,
60, 600) using the monotonic clock, so changing the phone's date cannot make a simulation jump.
The time never leaves the slider's span; a running clock stops at the end and the screen says why.

* Following the real clock: a small "Now" badge beside the title.
* Anything else (a prediction, an earlier time, a pause, another speed, a replay): a full-width
  amber banner that starts with "Simulated time", then "Prediction", "Earlier", "Replay" or
  "Now", the local day and time, and the speed or "paused"; with a "Now" button beside it.
  Choosing real speed while at the real time returns to following and takes the banner down.
* The Time sheet shows the scene's time on the phone's clock and in UTC to the second.
* Demo data: the "Demo data" tag is on the scene. The Sky screen's rule decides the start: if the
  data still support the real time the scene starts at "Now"; if not it starts a labelled replay
  of the day the data were made, and a replay can never be called "Now" (`ExploreClockTest`).

## 7. Tours

Five tours, built by `ExploreTours.build` from the catalogue in use at the scene's time; nothing
is downloaded:

| Tour | Example chosen by | Lesson at the end |
|---|---|---|
| The space station | group `stations` (the ISS, catalogue number 25544, if present; else the first station payload); then everything whose orbit family is LEO | `the-space-station` |
| Navigation satellites | group `gps-ops`, lowest catalogue number | `satellite-navigation` |
| Weather watchers | group `weather` with orbit family GEO; ends at true scale | `orbit-families` |
| Over the poles | a payload in a low orbit that passes the Sun-synchronous test | `seeing-earth` |
| A cloud of debris | group `iridium-33-debris` | `what-is-space-debris` |

Each stop has a simple text and a more detailed one, "Read it to me" (the app's narrator, as in
lessons), and a camera view (follow the example, look down on it, or the whole Earth). Heights
and counts in the texts are computed from the data at that moment. ISS-specific sentences are
used only for 25544. A stop whose example is missing or has no position is left out, and the tour
says so on its first stop; a tour with nothing to show says that instead of showing something
else. With reduced motion the camera cuts instead of gliding.

## 8. Performance design (§12)

* Catalogue SGP4 runs on `Dispatchers.Default`, in pairs of batches: every 2 s of real time at
  1x, every 0.5 s at 60x, every 0.25 s at 600x, and once when paused. A new clock, filter change
  or leaving the screen cancels the work in progress (`collectLatest`; `states` checks for
  cancellation every 32 objects).
* The chosen object is computed for every frame; the rest are interpolated.
* The card, the counts and the banner are refreshed four times a second from a background
  thread. The screen reads those values only inside the small pieces that show them, so a tick
  recomposes a few lines of text, not the scene.
* Frames are requested from the screen (`RENDERMODE_WHEN_DIRTY`): every display frame while time
  runs faster than real, the camera is moving or a finger was down in the last 0.4 s; otherwise
  ten a second (at 1x nothing moves a pixel in a tenth of a second). No frames, no propagation and
  a paused GL thread when the screen is not resumed.
* The per-frame arrays are allocated once and reused; a frame allocates only a few small objects
  (the camera pose and its projection).

## 9. Measured

**Science core, JVM** (`SceneBenchmarkTest`, OpenJDK 21.0.8, aarch64, one thread, the development
Mac, 2026-12-03; median / 95th percentile / slowest):

| Work | Time |
|---|---|
| all positions, demo catalogue (429 usable objects) | 0.100 / 0.112 / 1.600 ms |
| all positions, 5000 objects | 1.104 / 1.178 / 1.267 ms |
| per frame, 5000 objects: interpolate + scale | 0.034 / 0.038 / 0.051 ms |
| per frame, 5000 objects: occlusion + project | 0.015 / 0.018 / 0.033 ms |
| ground track, ISS, 361 samples | 0.233 / 0.274 / 0.296 ms |
| orbit path, ISS, 181 samples | 0.099 / 0.112 / 0.126 ms |
| one object, exact position | 0.00029 / 0.00050 / 0.011 ms |
| supported window, 5000 objects | 2.35 / 3.94 / 5.52 ms |

These are desktop JVM numbers. A phone is slower; no phone was measured.

**On the emulator** (debug build, not minified; emulator-5554, 1080 x 2400, 4 cores; the GL
context reports "Android Emulator OpenGL ES Translator (Apple M5), OpenGL ES 3.0 (4.1 Metal)",
that is, the host's GPU through the emulator's translator, with a 24-bit depth buffer). The
renderer logs its own statistics per 240 frames in debug builds (tag `ArkExplore`): time spent in
`onDrawFrame` on the GL thread (not the GPU's time) and the interval between frames.

| Situation | Frames a second | `onDrawFrame` CPU median / p95 | Frame interval median / p95 |
|---|---|---|---|
| 60x speed, nothing chosen, about 295 markers in front, surface 1080 x 1065 | 60.0-60.2 | 1.1-1.2 / 1.5-2.7 ms | 16.6 / 19.5 ms |
| 600x speed, following the ISS with path and track, about 225 markers, 1080 x 849 | 60.0-60.2 | 1.35 / 1.8-2.2 ms | 16.6 / 19.5 ms |
| the same 60x view in earlier runs the same afternoon, on the shared machine (other Gradle builds, other apps under test on the same emulator) | 13-27 | 5.0-8.9 / 11-34 ms | 17-31 / 135-230 ms |

In the slow runs the screen's own frame callbacks arrived late (gaps over 40 ms in 14 to 39 of
every 120 callbacks, up to 233 ms, also when the scene was idle at 1x) while the main thread had
almost no message longer than 40 ms, and the renderer drew every frame it was asked for. That
points at the emulator being short of time on a busy machine rather than at the scene, but the
cause was not found. The slow runs (16:50-17:00) happened both before and after the change that
stops the four-times-a-second values from recomposing the whole screen, so that change is not
what made the difference; the fast runs (17:08-17:12, three of them, the app at about 8% of one
core instead of 42%) used the same scene code. Both sets of numbers are real; only the later ones
meet the 60 frames a second target, and neither says what a phone will do.

At 1x the scene draws 10 frames a second by design. `dumpsys gfxinfo` counts only the Compose
frames (about one a second while the banner's minute changes): 50 frames in 50 s, 50th percentile
17 ms, 90th 18 ms in the fast run (it lists all 50 as "janky" by its own deadline rule); in the
slow runs 150 ms and 250 ms.

## 10. What is simplified

* UT1 = UTC and no polar motion (as everywhere in the app): up to about 0.4 km on the ground.
* SGP4 with public element sets: kilometres of error near the epoch, growing with age. The
  picture is a prediction, and the card says so.
* Day and night come from the Sun's direction only. The clouds are those of the dated picture,
  not of the time shown, and they do not move (§2a). The city lights are a 2016 composite. The
  map follows the season in four steps, not day by day. The glow of the air and the glint on the
  sea are drawn for looks: they are not a model of the atmosphere.
* The Earth view starts closer than before (3.8 Earth radii from the centre instead of 6), so the
  globe is about three quarters of the screen's width; the farthest objects start off-screen and
  come into view by zooming out.
* The Earth's shadow is not drawn in space; whether an object is in sunlight is given in words on
  the card (from `Shadow`).
* The Moon and the real stars are not shown; the star points are decoration.
* In the overview, distances from the surface are squeezed (§4), so shapes of high oval orbits
  look rounder than they are, and occlusion is that of the squeezed picture (§5).
* Markers are symbols of a fixed size, not models, and do not show attitude or true size.
* The ground track is drawn about 25 km above the surface.
* The follow camera looks at the object from behind and above; with the default framing it looks
  more steeply down the higher the object is, so that the Earth stays in the picture.
* "Left out" objects: those whose element sets do not support the time shown (3 of 429 at the
  demo's own time; 364 of 429 twenty days later).

## 10a. Full view

The scene has the whole screen in portrait: the system bars are hidden while it is open
(`FullScreenView`; a swipe from the edge brings them back for a moment), the title and tags lie
over the top of the picture, and the panel is folded into one strip that names what is chosen.
"▲ More" opens the panel (at most 46% of the height) and "▼ Show more of Earth" folds it again;
starting a tour opens it. The six move buttons are behind "Move buttons", and are out from the
start when a screen reader's explore-by-touch is on, since dragging is then not available.

## 11. Accessibility

Every gesture has a button: Left, Right, Up, Down, In, Out (56 dp each, icon and word), "Reset
view", "Back to Earth", and "Follow" on the card. A tap chooses the nearest marker within 48 dp;
when several are under the finger a list asks which one. "List" opens "What's around Earth":
every drawn object in words, grouped by height, lowest first, each row a button that chooses it.
The scene has a content description built from the same numbers as the picture (how many of each
kind, where the camera is above, the scale, the time, the chosen object). Types are told apart by
shape and word, never by colour alone; type and status are separate lines. Wide screens (a phone
on its side, a tablet) put the scene beside the controls, and sheets open over the controls so
the scene stays visible. Night theme dims the globe and stars. Reduced motion: no camera glides,
and nothing in the scene spins by itself in any mode.

## 12. Not verified

* Any real device. Every on-device number above is one emulator with the host's GPU; frame rate,
  heat and battery on a phone, and behaviour on a low-end GPU or one without a 24-bit depth
  buffer, are unknown.
* A catalogue larger than the demo on a device (the JVM benchmark covers 5000 objects for the
  science only; the renderer was run with 429).
* TalkBack by ear, and Switch Access: semantics were written and read in the UI dump, not
  listened to.
* Pinch on the emulator (no two-finger input from adb): the pinch path shares `zoom` with the In
  and Out buttons, which were exercised. One-finger drag was exercised.
* Large font scale and a tablet-sized screen: not run (the device's settings are shared and were
  not changed). The layout uses flow rows and scrolling panels, but that is not a check.
* Reduced motion on the device: the night theme was looked at with reduced motion on, but an
  instant cut cannot be told from a 0.7 s glide in screenshots taken through adb; the cut is
  covered by `SceneViewTest` only.
* "Read it to me" was not listened to (the button and its state were seen; the narrator is the
  lessons' own).
* The replay start (data too old for "Now") on the device: covered by `ExploreClockTest`, not
  seen on screen, because the demo data still support the real time.
* A device without OpenGL ES 3.0: the fallback text exists and was not seen.
* Long sessions (memory over time), and rotation while a tour is running.
