# Ark Space Trace website

The public pages for the app: a landing page, the privacy policy and a help page. They are plain
HTML and CSS with no build step, no scripts, no cookies, and nothing loaded from other sites.
Everything in this folder is served as it is.

| Path | What it is |
|---|---|
| `index.html` | Landing page: what the app does, the video, families and privacy, FAQ |
| `privacy.html` | Privacy policy (Google Play needs its URL; the app links to it from the grown-ups' area) |
| `support.html` | Help and contact (the app links to it from the grown-ups' area) |
| `assets/css/site.css` | The one stylesheet, using the app's colours |
| `assets/fonts/` | Fredoka and Nunito, the app's fonts, as a Latin subset (SIL OFL 1.1, licences beside them) |
| `assets/img/` | Phone screenshots, the hero picture, brand art, social preview image, icons |
| `video/ark-space-trace.mp4` | The one-minute introduction (1920 x 1080), also the file for YouTube |
| `video/youtube.txt` | Title, description, tags and settings to paste into YouTube |
| `tools/` | The scripts that make every picture and the video (not needed on the web server) |

The Google Play pictures are made by the same script into `../android-app/store/screenshots/`
(eight 1080 x 1920 phone screenshots). The feature graphic and the 512 px icon are in
`../android-app/store/`.

## Hosting

Any static host with HTTPS works. The app accepts only `https://` addresses. Upload the folder
(`tools/` can be left out) and check three things:

- `privacy.html` and `support.html` keep their names. The app and the Play listing link to them, and
  an installed app cannot be told about a new address.
- The host sends the right types for `.webp`, `.woff` and `.mp4`, and answers byte-range requests
  for the video (Safari needs them). GitHub Pages, Azure Static Web Apps and Azure Storage static
  websites all do.
- The host adds no analytics, cookies or banners. The privacy policy's "This website" section says
  there are none, so change that section first if you choose a host that adds them.

Simple choices:

- **GitHub Pages.** The repository is public. Pages can publish only the repo root or `/docs` from a
  branch, so publish `site/` with a GitHub Actions workflow (`actions/upload-pages-artifact` with
  `path: site`, then `actions/deploy-pages`).
- **Azure Static Web Apps** (free plan) or an Azure Storage account's static website, with `site/` as
  the app location.

The catalogue server (`../catalog-server/`) is a separate thing. It serves the orbit data the app
downloads, and it can live on another host.

### After the site is live

1. **App:** in `../android-app/gradle.properties`, set
   ```properties
   ark.privacyUrl=https://<site>/privacy.html
   ark.supportUrl=https://<site>/support.html
   ark.snapshotBaseUrl=https://<catalogue host>/catalog
   ```
   Then build again with a higher version code (`../android-app/docs/release.md`). These values are
   baked into the build.
2. **Play Console:** App content › Privacy policy → `https://<site>/privacy.html`. Store listing ›
   Website → `https://<site>/`. Store listing › Video → the YouTube link.
3. **Social preview:** link previews need absolute addresses. In `index.html`, change
   `<meta property="og:image" content="assets/img/og-image.png">` to
   `https://<site>/assets/img/og-image.png` and add `<meta property="og:url" content="https://<site>/">`.
4. **Google Play badge:** once the app is live, replace the "Coming soon to Google Play" badge in
   `index.html` (and the last card of the video) with the Play link. Use Google's official badge,
   following Google's badge guidelines.

## Making the pictures and the video again

Needs Python 3 with Pillow, numpy and fontTools, plus ffmpeg for the video. Run from the repository
root:

```sh
python3 site/tools/make_site_assets.py   # site/assets/img, site/assets/fonts, android-app/store/screenshots
python3 site/tools/make_video.py         # site/video/*.mp4, poster, YouTube thumbnail
```

`make_site_assets.py` draws everything from the screenshots in `tools/captures/` (tracked) and the
brand art in `../android-app/app/src/main/res/`. `make_video.py` also needs the screen recordings in
`tools/clips/`. Those are gitignored (16 MB), so record them again first (below). The music is made
from sine tones in the script, so nothing in the video needs a licence. The scripts share their
drawing code and colours through `tools/artkit.py`.

Captions, the order of the store screenshots and the video's scenes are lists near the top of each
script (`STORE` and `SCENES`).

### New screenshots

The captures are 1080 x 2400 screenshots of the **release** build on the Android emulator, using demo
data and London (the class demo city), with a cleaned-up status bar. `tools/emulator.py` drives the app
(run it without arguments for its commands).

```sh
emulator -avd Medium_Phone_API_36.1 -memory 3072 &        # a 1080 x 2400 phone AVD; 3 GB or it may be killed
adb install -r android-app/dist/0.1.0-1/ark-space-trace-0.1.0.apk   # the release APK (android-app/tools/release.sh)
python3 site/tools/emulator.py demo on                   # 21:30, full battery and Wi-Fi, no notifications
python3 site/tools/emulator.py start --clear             # fresh start: the welcome screen
python3 site/tools/emulator.py wait "Explore now" && python3 site/tools/emulator.py capture 01-welcome
python3 site/tools/emulator.py tap "Explore now"
python3 site/tools/emulator.py tap "Let's start"   && python3 site/tools/emulator.py capture 03-city
# ... and so on: `texts` lists what is on screen, `tap` presses it, `wait` waits for the next screen.
python3 site/tools/emulator.py demo off
python3 site/tools/make_site_assets.py
```

Keep the capture names below. The page and the scripts refer to them, and a missing one stops the
script.

| Capture | Screen |
|---|---|
| `01-welcome` | Welcome, "Hello, explorer!" |
| `02-home` | Home |
| `03-city` | Choose your town |
| `04-safety` | "Before you look up" safety screen |
| `05-sky` | The sky for London, dragging mode |
| `07-search` | Search |
| `08-iss` | The International Space Station's card |
| `09-explore` | Earth in 3D |
| `10-tours` | Tours list |
| `11-tour-iss` | The space station tour |
| `12-learn` | Lessons list |
| `13-lesson` | "What is a satellite?" |
| `14-orbit-lab` | Orbit lab |
| `15-journal` | Journal and badges |

A debug build installs as `co.immanuel.arkspacetrace.debug`, which `emulator.py` does not open, so use
the release APK.
Wait for each screen's own label before `capture`, or you get a frame of the transition. Android's
Safety Center sometimes keeps a shield icon beside the clock that demo mode cannot hide. `capture`
paints it out, and the video blurs it on the clips marked `:bar` in `SCENES`.

### New video

Record the seven clips `make_video.py` uses, each a few seconds longer than its scene. Start the
recording, drive the app, then fetch it:

```sh
python3 site/tools/emulator.py record sky 13    # starts recording and returns at once
python3 site/tools/emulator.py swipe 800 1200 300 1200 3000
python3 site/tools/emulator.py swipe 300 1100 800 1100 3000
python3 site/tools/emulator.py fetch sky        # waits for the end -> site/tools/clips/sky.mp4
```

| Clip | What it shows |
|---|---|
| `welcome` | Opening the app from fresh (`start --clear`) to the welcome screen (about 10 s) |
| `sky` | The sky in dragging mode, swiping slowly left, down and right |
| `explore` | Earth in 3D at "Very fast ×600", turned slowly with a finger |
| `lesson` | "What is a satellite?", tapping Next every 2.5 s |
| `lab-too-slow`, `lab-just-right`, `lab-very-fast` | The orbit lab, each preset launched (tap `=Launch` for an exact match) |

If a new clip's interesting part starts at a different moment, change that scene's start time in
`SCENES`. `screenrecord` writes frames only when the screen changes, and the script handles that
itself.
