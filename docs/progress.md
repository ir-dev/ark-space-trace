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
5. **Provisional package** `com.example.arkspacetrace` (Play refuses `com.example.*`, so it cannot
   be uploaded by mistake; `-PrequireSigning` also refuses it). The owner's other app uses
   `co.immanuel.arkcleanup`; `co.immanuel.arkspacetrace` is the obvious candidate **for the owner
   to confirm**, not assumed.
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
