# Website pictures and video

The Ark Space Trace website is part of the server: its pages are static files in
[`../../src/ArkSpaceTrace.CatalogServer/wwwroot/`](../../src/ArkSpaceTrace.CatalogServer/wwwroot/), served at
the same host as the catalogue. Hosting, caching and the security policy are in the server's
[README](../../README.md#the-website). This folder holds what *makes* the pictures and the video. It is not
published and not served.

| Path | What it is |
|---|---|
| `make_site_assets.py` | Every picture the website uses, from the captures; with `--play-screenshots`, the Play listing's too |
| `make_video.py` | The one-minute introduction video, its poster and the YouTube thumbnail |
| `artkit.py` | Drawing helpers and colours both scripts share (the app's theme, a drawn phone, starry space) |
| `emulator.py` | Drives the app on the Android emulator, to take new captures and recordings |
| `captures/` | 14 screenshots of the release build (tracked): the source of every picture |
| `brand/` | Copies of the app's fonts (with their licences), brand art, Play feature graphic and icon ([README](brand/README.md)) |
| `clips/`, `work/` | Screen recordings for the video and render scratch (gitignored) |
| `youtube/` | `youtube.txt` (title, description, tags and settings to paste into YouTube) and the 1280 x 720 thumbnail |

## Making the pictures and the video again

Needs Python 3 with Pillow, numpy and fontTools, plus ffmpeg for the video. Everything they read is inside
`catalog-server/`. Run from the repository root:

```sh
python3 catalog-server/tools/site/make_site_assets.py   # wwwroot/assets/img, wwwroot/assets/fonts
python3 catalog-server/tools/site/make_site_assets.py --play-screenshots android-app/store/screenshots
python3 catalog-server/tools/site/make_video.py         # wwwroot/video/*.mp4 and poster, youtube/youtube-thumbnail.jpg
```

`make_site_assets.py` draws everything from `captures/` and the fonts and art in `brand/`. With
`--play-screenshots DIR` it also writes the eight Google Play screenshots (1080 x 1920) to `DIR`. They belong
to the Android project (`store/screenshots/`), so they are written only when you ask. When the app's art
changes, copy the new files into `brand/` first. `make_video.py` also needs the screen recordings in `clips/`, which are
gitignored (16 MB), so record them again first (below). The music is made from sine tones in the script, so
nothing in the video needs a licence.

Captions, the order of the store screenshots and the video's scenes are lists near the top of each script
(`STORE` and `SCENES`). After changing pictures, run `dotnet test` in `catalog-server/`: it fails if a page
links to a file that is not there.

### New screenshots

The captures are 1080 x 2400 screenshots of the **release** build on the Android emulator, using demo
data and London (the class demo city), with a cleaned-up status bar. `emulator.py` drives the app
(run it without arguments for its commands).

```sh
emu() { python3 catalog-server/tools/site/emulator.py "$@"; }   # from the repository root (bash or zsh)
emulator -avd Medium_Phone_API_36.1 -memory 3072 &        # a 1080 x 2400 phone AVD; 3 GB or it may be killed
adb install -r android-app/dist/0.1.0-1/ark-space-trace-0.1.0.apk   # the release APK (android-app/tools/release.sh)
emu demo on                                 # 21:30, full battery and Wi-Fi, no notifications
emu start --clear                           # fresh start: the welcome screen
emu wait "Explore now" && emu capture 01-welcome
emu tap "Explore now"
emu tap "Let's start" && emu capture 03-city
# ... and so on: `texts` lists what is on screen, `tap` presses it, `wait` waits for the next screen.
emu demo off
python3 catalog-server/tools/site/make_site_assets.py --play-screenshots android-app/store/screenshots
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
emu record sky 13                           # starts recording and returns at once
emu swipe 800 1200 300 1200 3000
emu swipe 300 1100 800 1100 3000
emu fetch sky                               # waits for the end -> catalog-server/tools/site/clips/sky.mp4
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
