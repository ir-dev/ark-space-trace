# NASA imagery used in the app

Every picture below was made by NASA. NASA material of this kind is not protected by copyright
in the United States and may be used without asking, with a credit and without suggesting that
NASA endorses the product ([NASA media usage guidelines](https://www.nasa.gov/nasa-brand-center/images-and-media/)).
The app shows the sentence "NASA does not endorse this app." in the grown-ups' area, uses no NASA
logo, and does not use these pictures as branding.

The files were fetched on 2026-12-03 and turned into the app's files by
`tools/assets/make_earth_textures.py`, which checks the SHA-256 of each download before using it.

| App file | What it is | Source | Credit | SHA-256 of the download |
|---|---|---|---|---|
| `app/src/main/assets/earth/earth_day_01.webp` | The cloud-free map, January | Blue Marble Next Generation, topography and bathymetry, `world.topo.bathy.200401.3x5400x2700.jpg` | Reto Stöckli, NASA Earth Observatory | `1684c4f8f51970dcb4a7451302bf3be17bed657aed9fece6f80d7b191e8afa3d` |
| `…/earth_day_04.webp` | the same, April | `world.topo.bathy.200404.3x5400x2700.jpg` | as above | `859a6aa3055f97bd28b4190a0cf3f0e9377111cc971985fb087d6a4211d94ce3` |
| `…/earth_day_07.webp` | the same, July | `world.topo.bathy.200407.3x5400x2700.jpg` | as above | `4f4240673a3a1b173d61b92ca4b07bac5fd17059ea5f725ba6da5a9c5386b7ba` |
| `…/earth_day_10.webp` | the same, October | `world.topo.bathy.200410.3x5400x2700.jpg` | as above | `f9ad745c780281dbfdda9769f10b161aacb0a03c83888ab24d4be16575aa4a7c` |
| `…/earth_night.webp` | City lights at night (brightness only) | Black Marble 2016, `BlackMarble_2016_3km.jpg` | NASA Earth Observatory, Joshua Stevens, using Suomi NPP VIIRS data from Miguel Román, NASA Goddard Space Flight Center | `230aac448ae68c358be433dd518888cccb3a85ccf66f7b44326441c324ad6725` |
| `…/earth_real_sample.webp` | The whole Earth on 2 December 2026, with that day's clouds | NASA GIBS, layer `VIIRS_NOAA20_CorrectedReflectance_TrueColor`, `TIME=2026-12-02` | NASA Global Imagery Browse Services (GIBS), part of NASA's Earth Science Data and Information System (ESDIS) | `76f0726b05d9ce7365894757adb66f61d91b277f8276bb2cfbc7afb4d725b00d` |
| `app/src/main/res/drawable-nodpi/photo_iss.webp` | The International Space Station seen from Space Shuttle Atlantis, STS-132, 23 May 2010 | NASA Image and Video Library, `s132e012208` | NASA | `932b5f95f1936f1b0ecbb314d840e13bc278c7f36b45f6c5881e6dda513a7709` |
| `…/photo_hubble.webp` | The Hubble Space Telescope seen from Space Shuttle Atlantis, STS-125, 19 May 2009 | NASA Image and Video Library, `s125e012033` | NASA | `a8dd777b1ede403a37cfe7d48912c433a1c17e12b74d2b8e71bef5e62bdec2c3` |

The full download addresses are in the heading of `tools/assets/make_earth_textures.py`.

## What was changed

* The Earth pictures were made smaller (2048 x 1024) and stored as WebP. Nothing was drawn on
  them. The night picture was turned to grey and its faint lights lifted a little
  (`v ^ 0.8`), so that small towns survive the size reduction.
* The two photographs were made smaller (1200 px wide) and stored as WebP. They are not cropped
  or retouched.

## Pictures fetched while the app runs

Off by default. When a grown-up switches on "Fetch newer pictures from NASA" in the grown-ups'
area, the app asks NASA GIBS for the newest finished whole-day picture (the same layer as the
sample above), at most once a day and only on an unmetered network such as Wi-Fi. The request
carries a date and a picture size and nothing about the user; see `EarthTodayRepository` in
`app/src/main/kotlin/ark/spacetrace/app/data/EarthPictures.kt`. The picture is kept in the app's
private files and is always shown with its date.

## What is not from NASA

The crew, the name badge, the launcher icon and the small drawings of satellites, rocket parts and
debris are the app's own artwork, cut from the owner's pictures in `logos/` by
`tools/assets/make_brand_assets.py`. The drawings are general pictures of a kind of object, never
a portrait of one spacecraft, and the app says so under each one.
