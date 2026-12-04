# Progress log

Newest phase last. Every command listed was actually run; results are copied, not predicted.
Nothing in this repository is committed by the agent (AGENTS.md); the owner reviews and commits.

## Phase 0 — inspection, verification, plan (2026-12-02)

### What was there
`README.md`, a Visual Studio `.gitignore`, `AGENTS.md`, `CLAUDE_BUILD_PROMPT.txt`; one commit.
The Visual Studio rules ignore any `Debug/` and `Release/` folder, which would silently drop
Android `src/debug` / `src/release`; an Android section re-includes them (`.gitignore`, end).

### Toolchain found on this Mac
- JDK: Android Studio JBR 21.0.8 (`JAVA_HOME`). Android SDK at `~/Library/Android/sdk`:
  platforms 34–36, build-tools 35.0.0/36.0.0/36.1.0, NDK 27/28, one AVD `Medium_Phone_API_36.1`.
- Added: `platforms;android-37.2` (sdkmanager), because the current AndroidX libraries declare
  minCompileSdk 37.1 (the first build failed with exactly that message).

### Versions chosen (checked 2026-12-02 against Google Maven / Maven Central metadata and docs)
| What | Version | Why |
|---|---|---|
| Gradle | 9.9.3 (wrapper, SHA-256 pinned) | current release; AGP 9.5 needs ≥ 9.6.0 |
| AGP | 9.5.3 | latest stable; built-in Kotlin; max API 37 |
| Kotlin | 2.4.21 | latest patch of the mature 2.4 line (2.5.0 just released) |
| KSP | 2.3.14 | 2.3.10 fixed AGP-9 built-in Kotlin; 2.3.13 was withdrawn |
| Compose BOM | 2026.11.01 | Compose 1.13.0, Material3 1.5.0 |
| Room 2.8.5, CameraX 1.7.0, Navigation 2.10.2, WorkManager 2.12.0, DataStore 1.3.0 | | latest stable |
| kotlinx.serialization 1.13.0 | | built against Kotlin 2.4.10 |
| compileSdk / targetSdk / minSdk | 37.2 / 36 / 26 | see below |

- **targetSdk 36**: Play requires API 36 for new apps and updates since 2026-08-31 (S13, read
  2026-12-02). **compileSdk 37.2** only because libraries require it. **minSdk 26**: java.time,
  adaptive icons, `UtteranceProgressListener.onRangeStart` (speech highlighting) are built in;
  Room/CameraX need ≥ 23; matches the owner's other app (ARK Cleanup).

### Policy and source facts verified (2026-12-02)
- Families policy (S1): apps that solely target children "may not request location permission, or
  collect, use, and transmit precise location"; must not transmit AAID/serials/MAC/SSID etc.; only
  Families-approved SDKs; AR sections need a launch safety warning (supervision, hazards).
- Closed testing (S14): 12 testers × 14 days applies to *personal* accounts created after
  2023-11-13. Whether it applies to the owner's account is an owner fact, not assumed.
- CelesTrak (S2–S4): GP updates every 2 h, **one download per update is enforced** (a repeat gets
  HTTP 403; 50 HTTP errors in 2 h put the IP in the firewall); CSV preferred (JSON ≈ 3× larger);
  stop at any non-200; 5-digit catalogue numbers ran out 2026-07-11 (new objects ≥ 100000, no TLE
  format). No "all objects" GP group exists publicly; `active` is the broadest. No explicit
  redistribution licence on CelesTrak pages. Space-Track (S5): "express blanket approval for
  transfer/redistribution of basic SSA data" (GP/OMM, SATCAT) "conditioned on appropriate
  citation"; GP API limit 1/hour; account required. → Owner action: confirm snapshot
  redistribution with CelesTrak (docs/release.md).
- SGP4 (S7): official AIAA 2006-6753 source zip (C++ 2021-09-21, verification set SGP4-VER.TLE +
  per-object `.e` outputs). "There is no license associated with the code and you may use it for
  any purpose"; citation requested. Vallado's note: the Java port in the zip is "not verified".
  → Port the C++ 2021 version, WGS-72, opsmode 'a', initialised from GP numbers (no TLE text).

### Decisions (reversible unless noted)
1. **Modules**: `:app` (Android), pure-JVM `:orbit-core`, `:catalog`, `:pose`, `:learning`, and
   `:tools:catalog-ingestion`. Science and data logic run in plain JVM tests in seconds.
2. **No Filament.** The 3D scene is a sphere, points and lines; OpenGL ES 3.0 through the platform
   `GLSurfaceView` needs no native libraries (no 16 KB page-size risk, small APK) and no offline
   material compiler. Revisit only if a scene needs PBR models.
3. **Manual dependency injection** (one `AppContainer`), no Hilt: the app is small.
4. **Storage**: catalogue snapshots as validated files with atomic install and last-good fallback
   (`catalog/SnapshotStore`); journal/progress/favourites in Room (migration tests); settings in
   DataStore.
5. **Package** `co.immanuel.arkspacetrace`, confirmed by the owner 2026-12-03 (it replaces the
   provisional `com.example.arkspacetrace`), in line with the owner's other app
   `co.immanuel.arkcleanup`. Permanent once the first bundle is on Google Play. `-PrequireSigning`
   still refuses any `com.example.*` id. The Kotlin namespace stays `ark.spacetrace.app`.
6. **Release tooling** mirrors the owner's ARK Cleanup scheme: signing through a properties file
   outside the repo (`ARK_SPACE_TRACE_SIGNING` / `arkSpaceTraceSigning`), `-PrequireSigning`,
   `tools/release.sh` → `dist/<version>-<code>/` with `SHA256SUMS`.
7. **No notifications in v1**: inexact Android scheduling cannot promise a reminder inside a
   5-minute pass, and lessons never depend on going outside. No `POST_NOTIFICATIONS` permission.
8. **Catalogue coverage v1**: CelesTrak groups (active payloads, visual, stations, three debris
   event groups, last 30 days). Analyst objects (reusable IDs) are omitted. Not "all debris".
9. **Model routing**: complex logic (SGP4 port, frames, observer geometry, Sun/Moon, shadow, pass
   prediction; device pose, quaternions, WMM declination, projection) was delegated to subagents
   started with the Agent tool's `model: "fable"` override, each in an isolated Gradle workspace.
   Each agent's report starts with the model ID from its own system prompt as evidence; the
   reports are summarized under the phase in which their code landed.

### Data fixtures fetched (once each, HTTP 200, 2026-12-02 16:40 UTC)
GP CSV and SATCAT CSV for groups stations, visual, gps-ops, weather, science, iridium-33-debris
→ `tools/catalog-ingestion/sample-input/celestrak-2026-12-02T1640Z/` (see its SOURCE.md), and a
subset under `catalog/src/test/resources/celestrak/`.

### Checks run
- `./gradlew :app:assembleDebug` → BUILD SUCCESSFUL after compileSdk 37.2.
- `./gradlew :catalog:test` → 18 tests, 0 failures (one ranking bug found and fixed: docked ISS
  modules outranked the station for "iss").

## Phase 1 — the Sky experience: city, phone pointing, camera (2026-12-03)

The lessons were already written; this phase builds the part children try first: choose a town,
hold the phone up, and find the satellites in its sky, with the camera picture behind them.

### Science modules merged
- **`:orbit-core`** (SGP4 port, frames, Sun/Moon, shadow, passes, bright stars) moved from the
  isolated workspace into the repository; its generator scripts now live in
  `orbit-core/tools/reference/` with repository-relative paths. `docs/science.md` restored.
- **`:sky`** (new, pure JVM): `SkyEngine` (snapshots of everything above the city, pass tracks,
  visibility per object), `SkyChart` (ground, horizon, elevation circles, edge arrows),
  `LabelLayout`/`HitTest`, Moon phase, compass quality. Written by a subagent started with
  `model: "fable"`; its report opens with `Model: Fable 5.2 (claude-fable-5-2)`, and the earlier
  orbit/pose agents' transcripts record `claude-fable-5-2`. Design, derivations, measured results
  and what is not modelled: `docs/sky.md`. Figures reported by that agent and not re-run here:
  67 of 67 deliberate bugs caught by `sky/tools/mutation_check.py`; its visibility states agree
  with `PassPredictor` at all 36,174 sampled instants; Moon phases within 20.5 min of DE421.

### App: the Sky screen (`app/.../feature/sky/`)
- City first (no location permission), then a safety card on every entry, with "Never look at
  the Sun through this device or use it to find the Sun." The Sun is never drawn, pointed to or
  offered for lining up.
- Follows the phone (rotation vector → declination for the city → optional hand alignment), or
  moves by touch (drag, pinch, arrow and zoom buttons with spoken labels). Sensors stop on pause.
- Optional camera: explained first, then the system permission; "No" keeps the drawn sky. Back
  camera only, zoom 1.0, stabilisation off, field of view from the lens data; preview only, no
  frames analysed or saved.
- Time is always labelled: "Now", "Prediction · Today, 9:38 PM (Sydney time)", "Earlier",
  "Replay". The city name is added only when the city's clock differs from the phone's. Over
  the camera, any time other than now shows "The dots show a future sky… They do not match".
  Cards and hints say "at that time" instead of "now" for those.
- Selected object card: type and status, where it is, a visibility sentence that never promises
  a sighting, distance, next pass, more detail, journal and lesson links. "What's up?" lists the
  same objects for people who cannot use the moving view.
- Home: a "Look at the sky" card with a live count for the chosen city.

### Found and fixed by running the app on the emulator
- **City list.** Natural Earth leaves `TIMEZONE` empty for 1183 of 7342 places, and the
  generator dropped them: Sydney, Moscow, Houston, Melbourne, Denver, Washington were missing.
  It also has plainly wrong zones (Cardiff said `Australia/Sydney`, Prague `America/Chicago`,
  Lagos `Europe/Athens`, Santiago `America/Sao_Paulo`). `tools/assets/make_cities.py` now
  checks every zone against the IANA `zone.tab` and fills or replaces it (kept 6128, replaced
  31, filled 1183, none left out; nearest-place rule wrong for 1.8% in a leave-one-out check over
  2798 places in multi-zone countries). `CityListTest` pins the cases above.
- **City list loading.** Decoding the list as JSON took 14.8 s in a debug build on the emulator
  (measured with a temporary log), leaving the Sky screen blank on a cold start. It is now
  `content/data/cities.tsv`, read line by line: 2.4 s in the same setup, with search keys built
  in the background afterwards. Home no longer says "No city chosen yet" while it loads.
- Pass sentences read "It the sky is too bright…" and "It in Earth's shadow…": now whole
  sentences. Home said "Demo data · Replay" while the sky showed "Now" (the demo data are recent
  enough): the tag and "About the data" now follow the Sky screen's rule.
- Layout: a long time badge squeezed the title into one letter per line (badge now on its own
  line); names were drawn under the top bar, the bottom panel and the aiming circle (now kept
  out); tags over a bright camera picture were unreadable (solid backing).
- Lint (warnings are errors) found 7 issues, all fixed; `OldTargetApi` is disabled with a
  comment because targetSdk 36 is deliberate (Phase 0).

### Checks run (2026-12-03)
- `./gradlew -q :sky:test :orbit-core:test :pose:test :catalog:test :learning:test --rerun-tasks`
  → sky 65, orbit-core 87, pose 132, catalog 20, learning 98 tests; 0 failures, errors, skipped
  (counted from the XML reports).
- `./gradlew -q :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` → app 14 tests
  (CityListTest 5, SkyTimeTest 9), 0 failures; lint "No issues found"; debug APK built.
- Emulator `Medium_Phone_API_36.1` (Android 16, emulated back camera, phone zone Asia/Kolkata),
  walked through by hand with screenshots: welcome → home → city picker (search "Sydney") →
  safety card → sky by day and at 9:38 PM → ISS card and pass track → "What's up?" list →
  camera explainer → camera refused (friendly message) → camera allowed (preview behind the
  dots) → time moved forward (badge, camera warning) → touch mode (pad, drag, spoken summary).

### Not checked yet (needs a real phone, outdoors)
- Whether the dots sit on the real satellites and stars: compass, declination, camera field of
  view and alignment have only unit tests and the emulator's virtual sensors.
- Camera field of view on real lenses (several phones, including one with more than one back
  lens), and sensor behaviour near metal.
- Speed on a low-end phone in a release build; every timing above is a debug build on an
  overloaded emulator (load average 16).

## Design pass — a warmer, more playful look for children (2026-12-03)

Goal: the screens looked plain and "grown-up". Rework the look for young children while keeping
the brief's rules (deep-blue space, warm readable text, restrained accents, Pip; 56 dp targets,
text with every icon, never colour alone; TalkBack, reduced motion, night theme; no flashing).
Data, navigation and screen logic are unchanged.

### What changed
- **Type.** Fredoka (rounded, friendly) for headings and buttons, Nunito for reading text, both
  bundled variable fonts (below). Headings wrap in balanced lines (`LineBreak.Heading`).
- **Theme.** Rounded shapes (16–28 dp); two faint nebula colours per theme; `shade()`/`light()`
  helpers so buttons and badges are derived from palette colours, not new ones.
- **Backdrop** (`ui/components/Backdrop.kt`). Every screen sits on the same still sky: gradient,
  two soft colour clouds, fixed stars. No twinkle. Drawn once into a cached offscreen layer.
- **Buttons and cards** (`Components.kt`). Chunky buttons with a darker lip that press down
  (snap instead of spring with reduced motion; focus border; no ripple flash). Cards shrink
  slightly when pressed. New building blocks: icon badges, activity tiles, step dots, progress
  bar, word chips, segmented choice, "Pip says" speech card, callout, search field.
- **Pip** (`Mascot.kt`) redrawn: rounder helmet, scarf, badge; wave / cheer / think faces; a
  gentle float only when motion is allowed; dimmed in night colours; decorative where a heading
  already says the same thing.
- **Earth** (`EarthScene.kt`): a tilted globe with continents, clouds and a soft night side that
  turns once every 48 s; three orbits pass behind and in front of it. Still with reduced motion;
  veiled in night colours.
- **Icons** (`Icons.kt`): two-tone, plus chevrons, lock, clock, check, flask, rocket, pin, info,
  speaker, sparkle.
- **Screens**: welcome and tour; home (sky hero with a small evening scene, Explore card,
  Learn/Journal tiles that stack at large text, find bar, "Try this" from Pip, grown-ups pill);
  Learn (progress with Pip, numbered lesson cards with a status line); lesson (step dots, word
  chips, coloured feedback with Pip on the quick check); glossary; city picker; sky safety card
  (numbered steps, the Sun line marked "!" and in bold); top bar gets a surface once scrolled.
  Screen changes fade and slide slightly (none with reduced motion).
- **Launcher icon**: Earth with an orbit passing behind it and a satellite, on a deep-blue tile;
  monochrome version to match.
- **Accessibility fixes found on the way**: the quick check said "Yes! Yes! …" when the
  explanation already began with "Yes!" (guarded); the safety card's number and "!" badges are
  hidden from screen readers (the sentences carry the meaning); a parent-area setting row now
  toggles as a whole (bigger target, one switch for TalkBack).

### Fonts (third-party, SIL Open Font License 1.1)
- `app/src/main/res/font/fredoka.ttf` ← `ofl/fredoka/Fredoka[wdth,wght].ttf`,
  SHA-256 `2ba02e68b152868aef9ba28e24b3648c7d457fe6f25c761f2c2c53fb61a73fc8`.
  Copyright 2016 The Fredoka Project Authors.
- `app/src/main/res/font/nunito.ttf` ← `ofl/nunito/Nunito[wght].ttf`,
  SHA-256 `bb55a5ca5c2042335b3991af27c4d0705d0ef41cac6164ac737fd8f2a1e85207`.
  Copyright 2014 The Nunito Project Authors.
- Both fetched once from `raw.githubusercontent.com/google/fonts/main/` (2026-12-03). The
  copyright and licence are in each font's name table; the full licence texts are in
  `docs/licences/`, and the parent area's licences text names both fonts.

### Still temporary (must be replaced before a release)
- `ui/illustrations/Illustrations.kt` is a stub: each of the 19 illustration ids (48 id/state
  pairs in the lessons) shows a framed space scene with a general motif, not its own drawing.
  Screen readers get the full description.
- `feature/Pending.kt` stands in for Explore, Lab, Journal, Search, Object and Passes.

### Emulator note
- The AVD `Medium_Phone_API_36.1` is configured with 1 CPU core and 2 GB RAM; with the app
  running it swapped heavily (load average 31–44), giving a 32 s first frame and an
  "isn't responding" dialog. Launched instead with
  `emulator -avd Medium_Phone_API_36.1 -cores 4 -memory 4096 -no-snapshot-save -no-audio -no-boot-anim`
  (flags only, AVD config untouched).
- Staging build (R8) after that: cold start about 1.1 s, warm 275 ms. The emulator renders in
  software; caching the backdrop layer took janky frames on Home from 22% to 1% (90th
  percentile 77 ms → 22 ms; 301 frames in 5 s, `dumpsys gfxinfo`).

### Checks run (2026-12-03)
- `./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug :app:assembleStaging
  :orbit-core:test :catalog:test :pose:test :sky:test :learning:test` → BUILD SUCCESSFUL;
  lint "No issues found" (warnings are errors); app 14, orbit-core 87, catalog 20, pose 132,
  sky 65, learning 98 tests, 0 failures, errors, skipped (counted from the XML reports).
- Staging build walked through on the emulator with screenshots, before and after: welcome,
  tour, home, Learn, lesson (sort with feedback; quick check right and wrong), glossary, sky
  city-first, city picker, safety card, sky view, adult gate, parent area, a pending screen.
  Night colours: home, Learn, glossary, parent area. Font scale 1.5: home, Learn, glossary
  (tiles stack, nothing clipped). Reduced motion (device animator scale 0): two home
  screenshots 1.5 s apart are pixel-identical; with motion on they differ (Pip, sky scene).

### Not checked yet
- TalkBack walked through by ear on a device (semantics were reviewed in code only).
- A real low-end phone; every timing above is the emulator.

## Phase 2 — the children's interactive parts: objects, journal, labs, Explore, pictures (2026-12-03)

The owner asked to put the children's interactive features first. At the start of this phase,
Explore, the six labs, Journal, Search, Object details and Passes were placeholder screens, and
the 19 lesson pictures were one shared stand-in. Work was split: the object and journal screens
and all wiring in the main tree; labs, pictures and Explore by three background agents in
separate Git worktrees (no commits anywhere), merged here by copying their files.

### Object details, passes, search (`app/.../feature/objects/`)
- **Search**: by name or catalogue number, with "Everything / Satellites / Rocket parts / Debris"
  choices, quick picks (only those in the downloaded catalogue), favourites first. No match says
  "Nothing found … Public catalogues do not list everything".
- **Object details** ("About it"): name and number; type and status as two separate tags, plus
  a data tag (Demo data / Replay / Downloaded data) and a favourite tag. "What it is" comes only
  from the catalogue's provider group and object type, never the name; anything else reads "We
  do not have that detail." Height and speed refresh every second while the screen is open.
  Actions: Read it to me, See it around Earth (Explore), Show in the sky, the matching lesson,
  Save to my journal, and favourite. A preview of the next passes, or "Choose a city". "More
  detail" lists catalogue facts, orbit facts and the predicted values, labelled "Predicted,
  changes all the time". The footer says a prediction is not a sighting and gives the data
  attribution.
- **Passes**: look ahead 24/48/72 hours (remembered), all passes or "Might be seen" only. Each
  card gives rise, highest point and set with directions ("almost straight up" at 80° or more),
  sunlight in words, and UTC detail behind the switch. "Save this pass to my journal" stores a
  *predicted pass*, never a sighting. Passes cut by the window, objects always or never above
  the horizon, and the assumptions are each stated.
- The Sky screen's selected-object card gained "All about it" and "See it around Earth" (opens
  Explore with it chosen).

### Journal (`app/.../feature/journal/JournalScreen.kt`)
- A summary from Pip that never shames an empty journal; badges shown with "✓ Earned" or "Not
  yet" in words, not colour; favourites with Open and Remove; entries filtered All / Space /
  Learning, 40 at a time.
- Each entry says what it was based on: city (approximate), demo data or not, and, for a saved
  pass, the predicted time *with its zone* and "(this phone's clock)". The family picks the
  status ("I think I saw it", "We saw it together", …); an entry can only be a "predicted pass"
  if it was saved as one. Notes up to 280 characters. Delete asks first ("Delete this entry?" /
  "Keep it").
- Home's journal tile shows the earned badge count.

### Found and fixed on the emulator (London, demo data)
- "Data: Orbital data: …" doubled prefix; the object name repeated in the top bar.
- An 88° pass was given a compass direction; now "almost straight up".
- A saved London pass showed in the journal as 4:46 PM with no zone (the phone's India time for
  an 11:16 London pass); now carries the zone abbreviation and says which clock.
- Iridium 33 itself was called "a piece of debris" because it is in the debris group; the
  satellite now has its own sentence, pinned by a test.
- Search's four-way choice split "Everything" across two lines; now wrapping buttons.

### Start-up robustness
- `SnapshotSync.applyPolicyAsync` now catches and logs (`ArkSync`) any failure to schedule
  background refresh. Found by the Robolectric tests, where WorkManager is not started; on a
  phone the same failure would have crashed the app at start-up for a feature it does not need.

### Labs (`app/.../feature/lab/`, built by a background agent, merged here)
- `LabScreen(labId, preset, settings, onBack, onLesson)` opens orbit, power, signal, navigation,
  distance and clean-space; an unknown id gets a friendly card and a way back.
- Every lab: a drawn model that changes with each action; a labelled button for every action
  (sliders also have Less/More); ready-made starting points; the result in a callout that screen
  readers announce politely; key numbers with units; Simple explanation / More detail; "Read it
  to me"; the tags "Simplified model, not a real satellite" and a scale note; "What this model
  leaves out"; "Open the lesson". No timers, scores or streaks.
- One "Lab scientist" journal entry on the first action of a visit (not on opening).
- Orbit: launch animation along the computed path (reduced motion shows the result at once).
  Power: Sun, hatched Earth shadow, battery. Signal: heights squeezed so the drawn line of sight
  equals the model. Finding the way: 0–4 circles, wrong-clock button. Distance: heights stretched
  about ×3 (an affine stretch, so horizon and blocking stay true). Clean space: 3 orbits × 4 plans,
  source titles and publishers without links.
- The agent's emulator fixes: Power's invisible shadow and overlapping labels; Signal's cramped
  picture; overlapping marks in Finding the way and Distance (and a blocked-line cross drawn on
  the observer); Clean space's geostationary rings running off the picture.
- Added at merge: `LabScreenTest` (Robolectric, real Room): all six labs show the model tag and
  "What this model leaves out" and open their own lesson; opening writes no journal entry, the
  first action writes exactly one, later actions none; an unknown id offers "Go back".

### Lesson pictures (`app/.../ui/illustrations/`, built by a background agent, merged here)
- The one shared stand-in is replaced by original drawings in code: 19 picture ids, 81 states
  (79 from the agent, 2 added at merge). Labels are live text that grows with the font size (to
  1.3×), colours follow the theme, nothing moves, and the lesson's description is the spoken text.
  "Not to scale", "Drawing, not a real image" and "real radio waves are invisible" where needed.
- Science choices: Newton's cannon paths are true conics (escape is a hyperbola), orbits run
  anticlockwise seen from above the North Pole, a spent stage arcs forward, the distance
  diagram uses the Distance lab's numbers, wheel and body turn opposite ways.
- `IllustrationCoverageTest` reads `content/lessons/*.json`: every id and state a lesson names
  is drawn, nothing drawn is unused, all 19 ids are used.
- The agent looked at all 79 states plus the fallback on the emulator and fixed 8 (labels over
  the Moon and over each other, a falling stage drawn straight down, unreadable caption, "it
  cannot shine" → "no sunlight to reflect", tiny debris that read as stars, a wrapped row).
- **Pictures that contradicted their spoken description, fixed at merge** (a screen-reader user
  would otherwise hear about a different picture):
  - "The spin-the-wheel trick" showed the two-step picture (speeds up / slows down) but described
    one arrow pair: the description now describes the two steps, as the lesson text does.
  - "A real example: Hubble" described a telescope but showed the box satellite: new
    `telescope` state (a generic tube with wings, labelled "Cartoon telescope").
  - "The space station" example described a steady dot labelled "the space station" but showed
    the flaring "Satellite or meteor?" picture: new `station` state.
  - "Sort the clues" described empty clue boxes that are not drawn: the words now match.
  - The new states are in `learning/Curriculum.kt` too, so `ContentValidator` accepts them. Both
    new pictures were rendered with Robolectric's native graphics and looked at.

### Test fix
- `JournalScreenTest` failed once after the merge with "connection pool has been closed": its
  `@After` closed the database before the Compose rule disposed the screen, while a journal
  query was still collecting. The database is now closed by an outer rule
  (`testing/JournalTestRules.kt`), after disposal; the app suite then passed 3 runs in a row.

### Explore around Earth, 3D (built by a background agent on Fable, merged here)
- **Model routing (brief):** orbit, frame and projection work went to an agent started with
  `model: "fable"`; its report opens `Model: claude-fable-5-2`. The labs and pictures agents ran
  on Opus 5.5 (`claude-opus-5-5`, the session model), as did the work in the main tree.
- `:sky` gained a `scene` package (pure JVM): `OrbitScene` (positions of every usable object at an
  instant, one exact position, ground track split at the date line, one-revolution orbit path,
  Sun direction and subsolar point, the supported time window, a Sun-synchronous test from the
  elements), `SceneView.kt` (true-scale and overview scaling, Hermite interpolation between
  batches, camera geometry, exact Earth occlusion on the WGS-84 ellipsoid, projection, tap
  picking) and `SceneCamera`. `SkyEngine` gained `propagator(id)` so the scene shares its
  propagators. Objects whose orbit data do not reach the time shown are not drawn, listed or
  counted, and the screen says how many were left out.
- `feature/explore/`: `ExploreScreen` replaces the placeholder. GLSurfaceView + OpenGL ES 3.0, no
  new dependency: a day/night globe, the chosen object's orbit path and ground track, every marker
  in one instanced draw with a shape per type. Buttons for every gesture (Left, Right, Up, Down,
  In, Out, Reset view, Back to Earth, Follow); filters by type and orbit region with a legend in
  shapes and words; Overview and True scale, each labelled on the scene; "Object markers are
  enlarged" always shown; a labelled see-through mode; time control (Now, pause, 1×, 60×, 600×,
  a slider from one day back to two ahead within the data) with a full-width "Simulated time"
  banner whenever the scene is not on the real clock; "Demo data" tag and the Now/Replay rule.
- Five tours from catalogue groups and orbit families (stations, GPS, weather in geostationary
  orbit, Sun-synchronous, Iridium 33 debris); a stop with no example is skipped and named. The
  object card shows type and status separately, height, speed, and buttons to details, sky and
  lesson. "What's around Earth" lists everything in words; reduced motion cuts instead of
  gliding; wide screens put the scene beside the controls. Design and maths: `docs/explore.md`.
- Science checks reported by the agent (from its tests, not re-derived here): positions equal
  `StateCalculator` (5112 states, 0 km); subsolar latitude ±23.4358° at the solstices; ISS track
  reaches 51.78°; Hermite error 0.0177 km at the app's widest batch spacing (150 s); occlusion
  equal to a brute-force march on 4000 sight lines. JVM: all positions for 5000 objects 1.10 ms.
- Emulator frame rate as the agent measured it: 60 frames a second in its last three runs, but
  13–27 in earlier runs the same afternoon with the same code; the cause was not found (another
  build and three apps were sharing the emulator then).

### Found and fixed on the merged build (emulator)
- The object screen said "below the horizon" twice; the second sentence now appears only when it
  adds something.
- The same ISS showed 7.66 km/s and "about 27,600 km/h" in Explore but "7.7 km per second (about
  27,574 km per hour)" on its details screen; both now use two decimals and the nearest 100 km/h
  (test added).
- "Follow in space" opened Explore with the object chosen but not followed; the button now says
  "See it around Earth".
- Home's "Try this" card said "watch the demo replay" while the sky showed Now; it now follows the
  same Now/Replay rule as the data tag.
- `feature/Pending.kt` is deleted: no screen is a placeholder any more (it was listed under "Still
  temporary" in the design pass, with the stand-in pictures).

### Checks run (2026-12-03, main tree, after the last change)
- `./gradlew -q :orbit-core:test :catalog:test :pose:test :sky:test :learning:test
  :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --rerun-tasks` → exit 0; lint "No
  issues found" (warnings are errors); orbit-core 87, catalog 20, pose 132, sky 102, learning 98,
  app 83 tests (522 in all), 0 failures, errors, skipped (counted from the XML reports).
- The app suite also passed three runs in a row after the test fix (57 tests at that point).
- Emulator `Medium_Phone_API_36.1`, debug build, London, demo data, walked through with
  screenshots: Home (tags, journal tile "· 3 badges", the Try this card) → Explore (globe, ISS
  chosen by `explore?object=25544`, card) → "Open details" → the ISS details screen; Sky card →
  "All about it" / "See it around Earth" → Explore → Back to the Sky card; Power lab (picture,
  "Move into shadow") → Journal shows "Lab scientist" earned and "tried 1 lab"; a lesson picture
  ("Two jobs for a rocket") and the debug picture gallery. Earlier in the phase: Search, ISS
  details and More detail, the city picker, Passes (13 passes in 48 h), Journal after saving a
  pass (Explorer and Sky planner earned).
- No commits by the agent; `git grep` finds no child's name in the tree.

### Not checked yet
- A real phone: Explore's frame rate, heat and battery on a low-end GPU; Explore with more than
  the demo's 429 objects; the no-OpenGL-ES-3.0 fallback text.
- TalkBack by ear on any of the new screens; "Read it to me" listened to; pinch in Explore (adb has
  no two-finger input).
- Font scale 1.5, night colours and landscape on the new screens on the device (the agents checked
  Explore in landscape and night colours, and the labs not at all).
- Lesson recap pictures: Pip is drawn with general props (Moon and satellite when cheering, a "?"
  when thinking), while most recap descriptions name props from their own lesson (a phone with
  four signals, a lamp and a ball, a magnifying glass); lessons 1 and 17 match. Drawing those
  props, or rewording the descriptions, is a choice for the owner.
- Explore in portrait with a card open: its buttons cover the lower part of the globe, and the
  chosen object's label can sit behind them.

## Phase 3 — full view, real pictures of Earth, a painted sky, the owner's artwork (2026-12-03)

The owner asked for a much larger view when looking through the sky or at the satellites, a more
realistic map with weather and the right terrain, more realistic satellite pictures, and icons and
images made from the new `logos/` folder.

### Full view
- **Sky** and **Explore around Earth** hide the system bars while open (`ui/FullScreen.kt`; a
  swipe from the edge brings them back for a moment). The picture has the whole screen; the card
  is folded into one strip that names what is chosen ("▲ More" opens it, "▼ Show more of the
  sky / of Earth" folds it); the six move buttons are behind "Move buttons", out from the start
  when a screen reader's explore-by-touch is on.
- The globe starts closer (3.8 Earth radii from the centre, was 6): about three quarters of the
  screen's width.
- The Sky strip keeps "Never look at the Sun" in daytime, so the warning cannot be folded away.

### Real pictures of Earth (`data/EarthPictures.kt`, `ExploreRenderer.kt`, `docs/explore.md` §2a)
- The flat two-colour globe picture is gone. The globe now wears NASA pictures: a real picture
  of the whole Earth on one day with that day's clouds (bundled: 2 December 2026), or the
  cloud-free Blue Marble map of the season (four of them, chosen by month), with the Black Marble
  city lights on the night side, a glow of air round the day side and a glint of the Sun on the
  sea. "Real picture / Map" is a choice in the Show sheet.
- The real picture always carries its date, and the Show sheet says its clouds are not today's
  weather. The brief's rule "no weather certainty without a real data source" is kept: this is a
  real, dated source, and nothing is called a forecast or "now".
- **Newer pictures are off by default.** A grown-up can switch on "Fetch newer pictures from
  NASA" in the grown-ups' area: at most one request a day, only on an unmetered network, naming
  a date and a picture size and nothing about the user. The grown-ups' privacy text now names
  this second use of the network.

### A painted sky (`feature/sky/SkyColours.kt`, `SkyChartCanvas.kt`, `docs/sky.md` §8)
- Sky colours follow the Sun's real height for the city and each part's height above the
  horizon (deep blue by day, a warm band at dusk and dawn, near black at night); the ground is
  shaded; stars fade in daylight and the brightest glow; the Moon shows the day's real phase;
  sunlit objects under a dark sky glow.
- Kept honest: the Sun's direction is still never used, the sky is always clear (no weather is
  drawn), and the ground is flat and empty (no hills or buildings are suggested). "About this
  sky" says each of these, and that the Moon's tilt is not worked out.

### Pictures of the objects (`ui/pictures/ObjectPictures.kt`)
- The space station and Hubble show a real NASA photograph ("Photo: NASA."). Everything else
  shows a general drawing of its kind (three satellites by job, a rocket stage, four kinds of
  debris), each captioned as a general picture and not this object. An object of unknown type has
  no picture. Shown on the Sky card and strip, the Explore card and strip, and the details screen.

### The owner's artwork (`tools/assets/make_brand_assets.py`, from `logos/`)
- Launcher icon (adaptive foreground, five densities) with the crew; the crew and the name badge
  on the Welcome screen; the small satellite and debris drawings; and for the store listing
  `store/play-icon-512.png` and `store/feature-graphic-1024x500.png`.
- Sources, credits and checksums of the NASA files: `docs/licences/NASA-imagery.md`. The
  grown-ups' area lists them and says "NASA does not endorse this app."

### Checks run (2026-12-03, main tree, after the last code change)
- `./gradlew -q :orbit-core:test :catalog:test :pose:test :sky:test :learning:test
  :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --rerun-tasks` → exit 0; lint "No
  issues found" (warnings are errors); orbit-core 87, catalog 20, pose 132, sky 102, learning 98,
  app 107 tests (546 in all), 0 failures, errors, skipped (counted from the XML reports). New
  tests: `EarthPicturesTest`, `ObjectPicturesTest`, `SkyColoursTest`, `SkyStripTest`. The debug
  APK is 24.2 MB.
- Emulator `Medium_Phone_API_36.1` (1080 x 2400), debug build, London, demo data, looked at in
  screenshots: Explore full screen with the real picture (day side with clouds, night side with
  city lights, the glow of air), the Show sheet's Earth choice, the Map style; Sky full screen in
  daytime, at dusk (Prediction, 4:12 PM) and at night (8:08 PM), panned all the way round, and at
  5:59 AM with the crescent Moon; the Sky card open with the station's photo; the station's
  details screen; the Welcome screen; the launcher icon. Logcat: "GL ready … OpenGL ES 3.0", no
  shader error and no crash.
- `AndroidManifest.xml` now states `ACCESS_NETWORK_STATE` (used to tell Wi-Fi from a metered
  network). It was already in the merged manifest through WorkManager, so the installed app's
  permissions are unchanged; tests, lint and the build were run again after this edit (exit 0,
  "No issues found").
- No commits by the agent and nothing staged.

### Not checked yet
- The download of a newer Earth picture inside the app (the switch was left off; the same request
  was made once from the build machine to make the bundled picture, and the URL builder and the
  date rule are unit-tested). The grown-ups' "Pictures of Earth" switch was not tapped on the
  device: the grown-ups' area asked to create a PIN first, and the agent did not set one on the
  owner's emulator.
- A real phone: frame rate, memory and heat with three 2048 x 1024 textures; Sky with the camera
  on in full screen; the first-time system hint "Viewing full screen" on other Android versions.
- TalkBack by ear on the folded strips; font scale 1.5, landscape and the night-vision colours on
  the new layouts (the brand pictures are dimmed in night-vision colours, by code, unseen).
- The Moon's phase picture was seen for one date (a waning crescent); the tilt is not modelled.
- The season maps other than January (the month decides; only December was run).
- The store graphics are made but not checked against the Play Console's upload rules.

## First signed release build (2026-12-04)

- Upload key made (`co.immanuel.arkspacetrace`, PKCS12, alias `upload`, certificate SHA-256
  `FD:78:DE:F9:…:E8:62:BD`), kept with its properties file beside ARK Cleanup's key, outside the
  repository; `~/.gradle/gradle.properties` points to it (`arkSpaceTraceSigning`). `docs/release.md`.
- `tools/release.sh` added (it was referenced but missing): release lint, every unit test, bundle, APK,
  universal APK from the bundle, then signature, package, version, targetSdk ≥ 36, the exact
  permission list, and 16 KB alignment of the APK and of every native library's LOAD segments.
- `dist/0.1.0-1/`: `ark-space-trace-0.1.0.aab` (9.5 MB), `.apk` (5.5 MB), `mapping.txt`, `SHA256SUMS`.
  Lint "No issues found"; 546 unit tests, 0 failures. Permissions: INTERNET, ACCESS_NETWORK_STATE,
  CAMERA, WAKE_LOCK, RECEIVE_BOOT_COMPLETED, the androidx receiver guard. Native libraries (CameraX,
  DataStore, graphics path) all 16 KB-aligned on the four ABIs.
- The release APK on the emulator (Android 16): Welcome, Home, Explore (3D, 426 objects, the real Earth
  picture) and lesson 1 shown, no crash in the app. Google's text-to-speech engine crashed natively on
  the emulator (SIGILL in `com.google.android.tts`, not in this app). On the Motorola (Android 13) it
  installed and started without a crash; the phone was locked, so nothing was looked at there.
- Store graphics checked: the feature graphic meets Play's rules; the icon is 512 × 512 but has no alpha
  channel (Play asks for 32-bit PNG).
- Not uploaded. Still the owner's: privacy and support pages, catalogue hosting, screenshots, the Play
  Console forms (`docs/release.md`).

## Website, store screenshots, video and catalogue server (2026-12-04)

- The repository now has three folders: `android-app/` (everything that was at the root),
  `site/` and `catalog-server/`. `.gitignore` paths were re-anchored; the release build was run again
  from `android-app/` and verified.
- `site/`: landing page, privacy policy and help page, plain HTML/CSS with no scripts, cookies or
  third-party loads, self-hosted fonts (`site/README.md`). The privacy policy was written against the
  code (Wi-Fi only updates by default, NASA picture off by default, the exact permission list).
- 14 release-build screens captured on the emulator (demo status bar, London) into
  `site/tools/captures/`; `site/tools/make_site_assets.py` makes the page pictures, brand art, social
  image, icons and the eight Play screenshots `store/screenshots/phone-1..8.png` (1080 × 1920).
- `site/video/ark-space-trace.mp4`: 61 s, 1920 × 1080, from seven emulator screen recordings, with
  sine-tone music made in the script (nothing to license); YouTube text in `site/video/youtube.txt`.
- `catalog-server/`: ASP.NET Core MVC (.NET 10) that fetches CelesTrak GP and SATCAT on a polite
  schedule and publishes `manifest.json` plus gzip payloads byte-identical to
  `tools/catalog-ingestion` (checked by `catalog-server/tools/compare-with-kotlin.sh`); 92 tests.
- Seen in the app while capturing, not fixed: a geostationary satellite's card shows "Highest 5:05 AM";
  in portrait, a tour's card covers much of the globe; the sky's button is "Line up" while the
  grown-ups' area calls it "Line it up".
- Still the owner's: hosting the site and the catalogue server, setting `ark.privacyUrl`,
  `ark.supportUrl` and `ark.snapshotBaseUrl` and rebuilding, the YouTube upload, and the Play Console
  forms.
- Later the same day, the website moved into the server so that one host serves everything: the pages,
  `assets/` and `video/` are in `catalog-server/src/ArkSpaceTrace.CatalogServer/wwwroot/` (landing page at
  `/`, `/privacy.html`, `/support.html`), the status page moved from `/` to `/catalog`, and the scripts,
  captures and YouTube kit are in `catalog-server/tools/site/`. The CSP gained `font-src` and
  `media-src 'self'`; 19 website tests were added (111 in all). `site/` no longer exists. The app's three
  addresses (`ark.privacyUrl`, `ark.supportUrl`, `ark.snapshotBaseUrl`) are now on the same host.
