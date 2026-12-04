# Releasing ARK Space Trace on Google Play

What cannot be done from this repository: anything inside Play Console, and deploying the server that
hosts the website and the catalogue.

Paths here are relative to `android-app/`, and commands run from there. One server,
`../catalog-server/`, hosts both the website (landing page, privacy policy, help page, video; its
`wwwroot/`) and the catalogue the app downloads, so every address the app needs is on one host.

**Where things stand (2026-12-04).** Version 0.1.0 (code 1) is built, signed with the upload key below,
and kept in `dist/0.1.0-1/`. Nothing has been uploaded to Google Play yet.

| Kept | What it is |
|---|---|
| `dist/0.1.0-1/ark-space-trace-0.1.0.aab` | the upload (9.5 MB) |
| `dist/0.1.0-1/ark-space-trace-0.1.0.apk` | the same build as one file, for trying on a phone (5.5 MB) |
| `dist/0.1.0-1/mapping.txt` | R8's map; it is also inside the bundle, so Play gets it without a separate upload |
| `dist/0.1.0-1/SHA256SUMS` | checksums of the three |

It passed release lint (no issues, warnings are errors), all 546 unit tests, and the checks in
`tools/release.sh` (below). The release APK was started on the Android 16 emulator, where Welcome, Home,
Explore around Earth (3D, 426 objects, the real Earth picture) and a lesson worked with no crash. On a
phone (Android 13) it installed and started with no crash, but the phone was locked, so its screens
were not seen there.

## Before the first upload (once)

1. **Package name.** `co.immanuel.arkspacetrace` (`ark.applicationId` in `gradle.properties`). Google
   Play fixes it for good with the first upload.
2. **The upload key.** Made on 2026-12-03 so that a real bundle could be built:

   | | |
   |---|---|
   | Key file | `ark-space-trace-upload.jks` (alias `upload`, PKCS12, RSA 2048, valid until 2054, `CN=ARK Space Trace upload key`) |
   | Its password | random, never shown on screen; written only in `ark-space-trace-upload.properties` next to the key |
   | Where both live | the owner's OneDrive, `…/Personal/android_playstore_cert/space-trace/`, beside ARK Cleanup's key. A `README.txt` there says what they are |
   | Certificate SHA-256 | `FD:78:DE:F9:AD:98:F4:38:6C:06:88:4D:35:D7:A8:9B:16:D3:C5:D4:EA:96:BC:78:40:9C:04:84:3B:E8:62:BD` |

   This is the upload key only. Play App Signing keeps the key that signs what people install. If this
   key is lost or leaked, Play Console can register a new one (*App integrity › Request upload key
   reset*, a few days). Before the first upload nothing depends on it: to use a key of your own, replace
   the two files (keeping their names), e.g.

   ```text
   keytool -genkeypair -v -keystore ark-space-trace-upload.jks -storetype PKCS12 -alias upload -keyalg RSA -keysize 2048 -validity 10000
   ```

3. **How the build finds the key.** One line in `~/.gradle/gradle.properties` on each Mac that builds
   releases (a path, no secret):

   ```properties
   arkSpaceTraceSigning=/Users/you/…/android_playstore_cert/space-trace/ark-space-trace-upload.properties
   ```

   `ARK_SPACE_TRACE_SIGNING` does the same for one shell. A `keystore.properties` in this folder (git
   refuses it) or the four variables `ARK_SPACE_TRACE_STORE_FILE`, `_STORE_PASSWORD`, `_KEY_ALIAS`,
   `_KEY_PASSWORD` (for a build server) also work. With none of them `./gradlew bundleRelease` comes out
   unsigned, and `tools/release.sh` refuses to run. In OneDrive, set the key's folder to *Always keep on
   this device*.
4. **Publish the privacy policy and a support page** over https. They are written, in
   `../catalog-server/src/ArkSpaceTrace.CatalogServer/wwwroot/` (`privacy.html`, `support.html`, and the landing page `index.html`), and go live with the
   server (`../catalog-server/README.md`, "Azure App Service" and "The website"). The server hosts them
   even with catalogue updates off (`Catalog__Enabled=false`). Play requires a privacy policy for any app whose audience includes children, and it
   must match the app's own Privacy text in the grown-ups' area. The written policy does, for the app as
   it is: no account, ads, analytics or chat; the camera is optional and nothing it sees is saved or sent;
   the chosen city stays on the device; the network is used only for the catalogue download (Wi-Fi only
   by default) and the daily NASA picture (off until a grown-up switches it on). Read it through before
   publishing it, because it is your statement. Then set both addresses in `gradle.properties` and build
   again, so that the app links to the same page as the listing:

   ```properties
   ark.privacyUrl=https://<host>/privacy.html
   ark.supportUrl=https://<host>/support.html
   ```

5. **Decide on catalogue updates.** `ark.snapshotBaseUrl` is empty, so the app runs on the demo orbit
   data it ships with (2026-12-02). The app says so, and that these "get less exact every day". That is
   fine for internal testing. For production either run the catalogue server (`../catalog-server/`, an
   ASP.NET Core app for Azure App Service that fetches from CelesTrak on a polite schedule and publishes
   the same snapshots as `tools/catalog-ingestion`, byte for byte) and set
   `ark.snapshotBaseUrl=https://<host>/catalog` (the same host as the pages), or accept that predictions
   age until the next app update. Confirm redistribution with CelesTrak first (`docs/progress.md`, Phase 0).
6. **Screenshots.** Done: `store/screenshots/phone-1.png` to `phone-8.png`, 1080 × 1920, each a release
   build screen on the emulator in a drawn phone with a one-line caption. Play takes 2 to 8 phone
   screenshots, PNG or JPEG, each side 320 to 3840 px, with the long side at most twice the short one.
   They show demo data and the class demo city, and no child's personal data. To change them, see
   `../catalog-server/tools/site/README.md`, "Making the pictures and the video again": the script writes
   them only when given `--play-screenshots android-app/store/screenshots`.
   The store graphics in `store/` meet the size rules: the feature graphic is 1024 × 500, 24-bit, no
   alpha; the icon is 512 × 512, 200 KB, but RGB without alpha while Google asks for a 32-bit PNG. If
   Play Console refuses it, export it again with an alpha channel.

## Build a release

```text
tools/release.sh                                                               # 0.1.0, code 1
ARK_SPACE_TRACE_VERSION_CODE=2 ARK_SPACE_TRACE_VERSION_NAME=1.0.0 tools/release.sh
```

Google Play takes each `versionCode` once, and each upload needs a higher one. Code 1 is right for the
first upload. ARK Cleanup's calendar codes (`26120199` for `v2026.12.1`) also work here, and are always
above 1. The script stops at the first problem:

1. release lint and every unit test (`:app`, `:orbit-core`, `:catalog`, `:pose`, `:sky`, `:learning`);
2. `bundleRelease`, `assembleRelease`, and `packageReleaseUniversalApk` (bundletool opens the bundle
   the way Play does);
3. both files are signed by the upload key; the package is `co.immanuel.arkspacetrace`, not
   `com.example.*`; the versionCode and name are the ones asked for; targetSdk is at least 36;
4. the permissions are exactly INTERNET, ACCESS_NETWORK_STATE, CAMERA, WAKE_LOCK and
   RECEIVE_BOOT_COMPLETED (WorkManager), and androidx's own receiver guard. One more stops the build,
   so a library can never add location, an advertising id or a foreground service unseen (Families
   policy);
5. the APK and every native library are aligned for 16 KB pages;
6. copies the bundle, the APK and `mapping.txt` to `dist/<version>-<code>/` with `SHA256SUMS`.

Then try it on a phone: `adb install -r dist/<version>-<code>/ark-space-trace-<version>.apk`. It installs
beside the debug build (`.debug`). Play signs the store copy with Google's key, so uninstall this copy
before installing from a Play testing track.

## Play Console, the first time

### 1. Create the app

*Home › Create app*: name **Ark Space Trace**, default language English (United Kingdom) (the app's
spelling), **App**, **Free**, then the two declarations.

### 2. App content (*Policy and programs › App content*)

Draft answers from the code as it is. The owner checks each one; several are legal declarations.

| Form | Answer |
|---|---|
| Privacy policy | the address from step 4 |
| App access | All functionality is available without special access (no account; the grown-ups' area asks the user to create a PIN on the device) |
| Ads | No ads |
| Advertising ID | Not used (the manifest removes `AD_ID`) |
| Content rating | Fill in the IARC questionnaire as an educational/reference app: no violence, sexual content, language, controlled substances or gambling; users cannot talk to each other or share content; no location sharing; no purchases. Expect the lowest rating, but the questionnaire decides |
| Target audience and content | Ages 6–8 and 9–12. This puts the app under the Families policy: no location (none asked for), no advertising id (removed), and no ads or analytics SDKs (none) |
| Data safety | Draft: **no data collected or shared**. Nothing about the user leaves the device; the only requests download public files (the daily NASA picture from `gibs.earthdata.nasa.gov`, off by default, at most once a day on Wi-Fi; the catalogue host once one is set) and carry no identifiers. The catalogue server logs no client addresses; keep App Service HTTP logging and Application Insights off on it, or the answer and the privacy policy must change |
| Government apps, Financial features, Health, News | No / None |

### 3. Store listing (*Grow users › Store presence › Main store listing*)

| Field | Value |
|---|---|
| App name (30) | Ark Space Trace |
| Short description (80) | Find real satellites in your sky and learn how they orbit. For curious kids. |
| Full description (4000) | from `README.md`, "What children can do" and "Made with children and families in mind". Make no claim of tracking every object, guaranteed sightings or an agency's endorsement |
| App icon | `store/play-icon-512.png` |
| Feature graphic | `store/feature-graphic-1024x500.png` |
| Phone screenshots | `store/screenshots/phone-1.png` … `phone-8.png` (step 6) |
| Video | the YouTube address, once uploaded (`../catalog-server/src/ArkSpaceTrace.CatalogServer/wwwroot/video/ark-space-trace.mp4`; title, description and settings in `../catalog-server/tools/site/youtube/youtube.txt`) |
| Category | App › Education |
| Contact details | an email address (required, shown publicly); website `https://<host>/` |

### 4. Internal testing

1. *Test and release › Testing › Internal testing › Testers*: make an email list with your own
   Google account (up to 100 people), save, and copy the **join link**.
2. *Create new release*. On the first release Play asks how the app is signed: keep **Google-generated
   key** (Play App Signing).
3. Upload `dist/0.1.0-1/ark-space-trace-0.1.0.aab`. Release name: `0.1.0 (1)`. Release notes, e.g.
   `<en-GB>First test: find satellites in your own sky, fly around Earth in 3D, 18 short lessons and six labs. No account, no ads, works offline.</en-GB>`
4. *Next › Save*, read the warnings, *Start rollout to Internal testing*.
5. On the phone open the join link, accept, and install from Play (uninstall the adb copy first).
6. Check *App integrity › App signing*: the upload key's SHA-256 is the one in step 2 above.
7. Read the **pre-launch report** when it appears (Google's devices run the app) and fix what it finds.

### 5. Closed testing, only if the account needs it

Personal developer accounts created after 13 November 2023 must run a closed test with at least 12
testers opted in for 14 days in a row before they can apply for production. Older and organisation
accounts skip this. The dashboard says whether it applies.

### 6. Production

1. *Test and release › Production › Countries / regions*: add the countries.
2. *Create new release › Add from library* (the bundle already tested), or upload a new one with a
   higher versionCode. For production, consider `ARK_SPACE_TRACE_VERSION_NAME=1.0.0` with code 2.
3. *Next › Save*, then *Publishing overview › Send changes for review*. A new app aimed at children can
   take several days to review. Turn on **Managed publishing** there to choose the moment it goes live
   after approval, and use a **staged rollout** (e.g. 20%) for updates.

The app is only public once Play Console shows it as published; an upload or "in review" is not.

## Each later release

1. A higher `ARK_SPACE_TRACE_VERSION_CODE` (and a new `ARK_SPACE_TRACE_VERSION_NAME`), then
   `tools/release.sh`.
2. Try the APK on a phone, upload the bundle to internal testing, then promote it to production.

## When something goes wrong

* **A bad release in production.** *Production › Releases › Halt rollout* stops new installs. Fix it
  and ship a build with a higher versionCode. An installed Android app cannot be rolled back to an older
  version.
* **The upload key is lost or leaked.** *App integrity › App signing › Request upload key reset*, with a
  new key made as in step 2. The app is not lost; the reset takes a few days.
* **The catalogue host is down.** The app keeps its last good snapshot (`catalog/SnapshotStore`), or the
  demo data it ships with.
