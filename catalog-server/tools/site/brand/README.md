# Brand inputs for the website pictures

Copies of the app's own art and fonts, so `make_site_assets.py` and `make_video.py` run from
`catalog-server/` alone. They are inputs to the scripts only, not published and not served (the website
gets re-encoded versions in `wwwroot/assets/`).

| File | What it is |
|---|---|
| `fredoka.ttf`, `nunito.ttf` | The app's display and text fonts (variable fonts) |
| `Fredoka-OFL.txt`, `Nunito-OFL.txt` | Their licences, SIL Open Font License 1.1 (copied beside the web fonts) |
| `brand_hero.webp` | The crew over Earth |
| `brand_lockup.webp` | The ARK'S SPACE-TRACE badge |
| `feature-graphic-1024x500.png` | The Google Play feature graphic |
| `play-icon-512.png` | The app icon (favicons and touch icons are drawn from it) |

When the app's art changes, copy the new files over these (same names), then run the scripts again. In the
Android project they live in `app/src/main/res/font/`, `docs/licences/`, `app/src/main/res/drawable-nodpi/`
and `store/`.
