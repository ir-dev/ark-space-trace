#!/usr/bin/env python3
"""Makes every picture the site and the Play listing use, from the captures in catalog-server/tools/site/captures/.

    python3 catalog-server/tools/site/make_site_assets.py                    # the website's pictures and fonts
    python3 catalog-server/tools/site/make_site_assets.py --play-screenshots DIR   # and the Play screenshots

In the server's web root, wwwroot = catalog-server/src/ArkSpaceTrace.CatalogServer/wwwroot:
  wwwroot/assets/img/screens/<capture>.webp     each capture in a drawn phone, for the page
  wwwroot/assets/img/hero-phones.webp           three phones together, the page's main picture
  wwwroot/assets/img/brand-hero.webp, brand-lockup.webp, feature-graphic.webp, og-image.png
  wwwroot/assets/img/favicon-32.png, icon-192.png, apple-touch-icon.png
  wwwroot/assets/fonts/fredoka.woff, nunito.woff  the app's fonts, Latin subset (SIL OFL 1.1)
With --play-screenshots DIR, also for Google Play (in the Android project, DIR is store/screenshots):
  DIR/phone-1..8.png                            1080 x 1920 phone screenshots for Google Play

The captures are 1080 x 2400 screenshots of the release build on the Android emulator (demo data,
London as the class demo city), with the status bar's notification icon painted out. To take new
ones, see catalog-server/tools/site/README.md, "New screenshots". Fonts and brand art come from brand/.
Needs Pillow, numpy and fontTools.
"""
import argparse
import os
import shutil

from fontTools import subset
from PIL import Image, ImageDraw

import artkit as k

IMG = os.path.join(k.SITE, "assets", "img")
SCREENS = os.path.join(IMG, "screens")
FONTS = os.path.join(k.SITE, "assets", "fonts")

# Google Play: 2 to 8 phone screenshots; each side 320-3840 px; the long side at most twice the short.
STORE = [
    ("05-sky", "Find real satellites", "in the sky above your town"),
    ("11-tour-iss", "Fly around Earth in 3D", "and follow the space station"),
    ("13-lesson", "18 short lessons", "with pictures and a voice that reads aloud"),
    ("14-orbit-lab", "Six hands-on labs", "launch a satellite and see what happens"),
    ("08-iss", "Explore real objects", "satellites, rocket parts and debris"),
    ("15-journal", "Keep a space journal", "and earn badges for exploring"),
    ("04-safety", "Safety first", "look up with a grown-up, never at the Sun"),
    ("02-home", "No ads. No account.", "works offline and never asks for location"),
]


def save_webp(img, path, quality=86):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path, "WEBP", quality=quality, method=6)


def screens():
    for f in sorted(os.listdir(k.CAPTURES)):
        if f.endswith(".webp"):
            name = f[:-5]
            save_webp(k.phone(k.capture(name), 520), os.path.join(SCREENS, name + ".webp"))


def hero():
    left = k.phone(k.capture("05-sky"), 430)
    right = k.phone(k.capture("13-lesson"), 430)
    mid = k.phone(k.capture("11-tour-iss"), 500)
    w = mid.width + int(left.width * 0.62) * 2
    h = mid.height
    out = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ty = (h - left.height) // 2 + 40
    out.alpha_composite(left, (0, ty))
    out.alpha_composite(right, (w - right.width, ty))
    out.alpha_composite(mid, ((w - mid.width) // 2, 0))
    out = out.resize((round(w * 0.7), round(h * 0.7)), Image.LANCZOS)
    save_webp(out, os.path.join(IMG, "hero-phones.webp"), quality=88)


def brand_and_icons():
    save_webp(k.brand("hero"), os.path.join(IMG, "brand-hero.webp"), quality=90)
    save_webp(k.brand("lockup"), os.path.join(IMG, "brand-lockup.webp"), quality=92)
    feature = Image.open(os.path.join(k.BRAND, "feature-graphic-1024x500.png")).convert("RGB")
    save_webp(feature, os.path.join(IMG, "feature-graphic.webp"), quality=88)
    icon = Image.open(os.path.join(k.BRAND, "play-icon-512.png")).convert("RGBA")
    for size, name in ((32, "favicon-32.png"), (192, "icon-192.png"), (180, "apple-touch-icon.png")):
        icon.resize((size, size), Image.LANCZOS).save(os.path.join(IMG, name), optimize=True)
    # Link preview (1200 x 630): the badge, the crew and one line.
    og = k.space(1200, 630, seed=11)
    lock = k.fit(k.brand("lockup"), 520, 220)
    og.alpha_composite(lock, (70, 120))
    crew = k.fit(k.brand("hero"), 560, 470)
    og.alpha_composite(crew, (1200 - crew.width - 40, (630 - crew.height) // 2 + 20))
    d = ImageDraw.Draw(og)
    y = k.text_block(d, (78, 360), "Find real satellites in your sky and learn how they work.", k.font("display", 40, "SemiBold"), k.TEXT, 600)
    d.text((80, y + 14), "For curious children, roughly 6 to 12", font=k.font("text", 26, "SemiBold"), fill=k.GOLD)
    og.convert("RGB").save(os.path.join(IMG, "og-image.png"), optimize=True)


def store_screenshots(out_dir):
    os.makedirs(out_dir, exist_ok=True)
    title_f, sub_f = k.font("display", 74, "SemiBold"), k.font("text", 42, "SemiBold")
    for i, (name, title, sub) in enumerate(STORE, 1):
        canvas = k.space(1080, 1920, seed=100 + i)
        d = ImageDraw.Draw(canvas)
        y = k.text_block(d, (60, 84), title, title_f, k.GOLD, 960, align="center")
        y = k.text_block(d, (60, y + 4), sub, sub_f, k.TEXT, 960, align="center")
        ph = k.phone(k.capture(name), 680)
        pad = round(680 * 0.14)  # artkit.phone's shadow margin
        canvas.alpha_composite(ph, ((1080 - ph.width) // 2, y + 44 - pad))
        canvas.convert("RGB").save(os.path.join(out_dir, f"phone-{i}.png"), optimize=True)


def fonts():
    os.makedirs(FONTS, exist_ok=True)
    unicodes = "U+0000-00FF,U+0131,U+0152-0153,U+02BB-02BC,U+02C6,U+02DA,U+02DC,U+2000-206F,U+2074,U+20AC,U+2122,U+2190-2193,U+2212,U+2215,U+2713,U+FEFF,U+FFFD"
    for name in ("fredoka", "nunito"):
        opts = subset.Options()
        opts.flavor = "woff"
        opts.layout_features = ["*"]
        f = subset.load_font(os.path.join(k.BRAND, name + ".ttf"), opts)
        s = subset.Subsetter(opts)
        s.populate(unicodes=subset.parse_unicodes(unicodes))
        s.subset(f)
        subset.save_font(f, os.path.join(FONTS, name + ".woff"), opts)
    for lic in ("Fredoka-OFL.txt", "Nunito-OFL.txt"):
        shutil.copy(os.path.join(k.BRAND, lic), os.path.join(FONTS, lic))


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description="Makes the website's pictures and fonts, and optionally the Play screenshots.")
    ap.add_argument("--play-screenshots", metavar="DIR",
                    help="also write the eight Google Play screenshots there (the Android project's store/screenshots)")
    args = ap.parse_args()
    screens()
    hero()
    brand_and_icons()
    fonts()
    roots = [IMG, FONTS]
    if args.play_screenshots:
        store_screenshots(os.path.abspath(args.play_screenshots))
        roots.append(os.path.abspath(args.play_screenshots))
    for root in roots:
        for dirpath, _, files in os.walk(root):
            for f in sorted(files):
                p = os.path.join(dirpath, f)
                print(f"{os.path.getsize(p) // 1024:6d} KB  {os.path.relpath(p)}")
