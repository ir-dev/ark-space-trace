#!/usr/bin/env python3
"""Cuts the app's pictures out of the owner's artwork in logos/ and writes them as Android resources.

Run from the repository root (needs Pillow, numpy and scipy):

    python3 tools/assets/make_brand_assets.py [--preview DIR]

Inputs (the owner's own artwork, 1264 x 1264 PNG):
    logos/Android App Icon.png   crew, Earth and ring on a dark sky, with the wordmark below
    logos/1.png                  the labelled badge: three satellites, four kinds of debris, the lockup

Outputs:
    app/src/main/res/mipmap-*/ic_launcher_foreground.webp   adaptive launcher icon, 108 dp, full bleed
    app/src/main/res/drawable-nodpi/brand_hero.webp         crew and Earth, edges fading to nothing
    app/src/main/res/drawable-nodpi/brand_lockup.webp       the "ARK'S SPACE-TRACE" badge
    app/src/main/res/drawable-nodpi/pic_sat_*.webp          three generic satellites
    app/src/main/res/drawable-nodpi/pic_debris_*.webp       four generic pieces of debris
    app/src/main/res/drawable-nodpi/pic_rocket_body.webp    a generic used rocket stage (drawn here)
    store/play-icon-512.png, store/feature-graphic-1024x500.png   for the Play listing

The satellites and debris are GENERIC pictures of a kind of object, not portraits of a particular
spacecraft; the app always says so beside them. Shapes are cut with hand-placed outlines (below)
because in the badge the drawings touch the ring and the callout lines.
"""
import argparse
import math
import os
import subprocess
import sys

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter
from scipy import ndimage

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
# The owner's artwork stays at the repository root (gitignored), beside android-app/ and site/.
LOGOS = os.path.join(os.path.dirname(ROOT), "logos")
RES = os.path.join(ROOT, "app", "src", "main", "res")
STORE = os.path.join(ROOT, "store")

NAVY = (6, 16, 44)


def ellipse_points(cx, cy, rx, ry, n=48):
    return [(cx + rx * math.cos(2 * math.pi * i / n), cy + ry * math.sin(2 * math.pi * i / n)) for i in range(n)]


# Outlines in the pixel grid of logos/1.png. Each drawing is the union of simple shapes.
SHAPES = {
    "sat_comms": [
        [(450, 93), (603, 157), (573, 239), (421, 177)],                                   # left panel
        [(596, 163), (640, 145), (706, 170), (715, 190), (712, 262), (600, 255), (585, 240), (584, 200)],  # body
        [(649, 162), (654, 128), (662, 120), (671, 128), (665, 166)],                      # aerial
        ellipse_points(640, 272, 57, 38),                                                  # dish
        [(634, 296), (646, 296), (648, 329), (632, 329)],                                  # dish feed
        [(703, 190), (851, 249), (829, 325), (686, 264)],                                  # right panel
    ],
    "sat_nav": [
        [(73, 399), (189, 329), (217, 378), (100, 456)],
        [(197, 300), (214, 287), (247, 285), (281, 330), (279, 363), (250, 381), (221, 381), (199, 369)],
        [(204, 338), (224, 333), (228, 374), (208, 380)],
        [(199, 278), (207, 275), (217, 296), (206, 301)],
        [(245, 372), (262, 351), (287, 345), (299, 356), (295, 377), (293, 393), (284, 399), (262, 399), (246, 391)],
        [(253, 282), (350, 225), (391, 258), (290, 329)],
        [(262, 300), (281, 291), (291, 321), (270, 331)],
    ],
    "sat_eo": [
        [(906, 226), (1006, 290), (971, 344), (873, 278)],
        [(1018, 288), (1049, 299), (1090, 330), (1092, 342), (1059, 400), (1039, 402), (984, 371), (979, 349)],
        ellipse_points(1008, 372, 24, 25),
        [(1042, 268), (1051, 268), (1057, 301), (1044, 301)],
        ellipse_points(1047, 275, 10, 11),
        ellipse_points(1090, 301, 12, 12),
        [(1058, 299), (1081, 295), (1085, 313), (1066, 319)],
        [(984, 314), (1001, 319), (997, 341), (981, 336)],
        [(1059, 358), (1081, 364), (1071, 386), (1057, 381)],
        [(1094, 342), (1198, 408), (1164, 472), (1059, 399)],
    ],
}

# Debris stand alone on the white background: a box is enough, the cleaner does the rest.
BOXES = {
    "debris_rock": (132, 498, 228, 604),
    "debris_bolt": (1036, 526, 1136, 634),
    "debris_plate": (138, 710, 248, 862),
    "debris_fragment": (1018, 718, 1106, 834),
}

LOCKUP_BOX = (170, 812, 1076, 1196)
# The badge's own outline; the ring's brush strokes that touch its top corners stay outside.
LOCKUP_OUTLINE = [
    (352, 826), (900, 826), (912, 834), (913, 872), (992, 878), (1040, 905), (1070, 950), (1070, 1194),
    (176, 1194), (176, 1000), (215, 965), (290, 925), (318, 885), (340, 838),
]


def save_webp(img, path, quality=90):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    tmp = path + ".png"
    img.save(tmp)
    subprocess.run(["cwebp", "-quiet", "-q", str(quality), "-alpha_q", "100", "-m", "6", tmp, "-o", path], check=True)
    os.remove(tmp)


def trim(img, pad=6):
    box = img.getchannel("A").point(lambda v: 255 if v > 8 else 0).getbbox()
    if box is None:
        return img
    box = (max(0, box[0] - pad), max(0, box[1] - pad), min(img.width, box[2] + pad), min(img.height, box[3] + pad))
    return img.crop(box)


def fit(img, longest):
    scale = longest / max(img.size)
    return img.resize((max(1, round(img.width * scale)), max(1, round(img.height * scale))), Image.LANCZOS)


def white_background(rgb):
    """True where a pixel belongs to the white paper: near-white and joined to the image border."""
    a = np.asarray(rgb).astype(int)
    white = a.min(axis=2) > 236
    lab, _ = ndimage.label(white)
    edge = set(lab[0, :]) | set(lab[-1, :]) | set(lab[:, 0]) | set(lab[:, -1])
    edge.discard(0)
    return np.isin(lab, list(edge))


def callout_blue(rgb):
    """The bright blue of the callout lines and of the ring's brush strokes (never in grey debris)."""
    a = np.asarray(rgb).astype(int)
    r, g, b = a[..., 0], a[..., 1], a[..., 2]
    return (b > 170) & (b - r > 70) & (g > r)


def cut_shape(src, shapes):
    mask = Image.new("L", src.size, 0)
    d = ImageDraw.Draw(mask)
    for pts in shapes:
        d.polygon(pts, fill=255)
    m = np.asarray(mask) > 0
    m &= ~white_background(src)
    # keep the one drawing: the largest piece inside the outline
    lab, n = ndimage.label(m)
    if n > 1:
        sizes = ndimage.sum(m, lab, range(1, n + 1))
        m = lab == (1 + int(np.argmax(sizes)))
    m = ndimage.binary_fill_holes(m)
    alpha = Image.fromarray((m * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(0.8))
    out = src.convert("RGBA")
    out.putalpha(alpha)
    return trim(out)


def cut_debris(src, box):
    crop = src.crop(box)
    m = ~white_background(crop) & ~callout_blue(crop)
    m = ndimage.binary_opening(m, iterations=2)
    lab, n = ndimage.label(m)
    if n > 1:
        sizes = ndimage.sum(m, lab, range(1, n + 1))
        m = lab == (1 + int(np.argmax(sizes)))
    m = ndimage.binary_dilation(m, iterations=2) & ~white_background(crop) & ~callout_blue(crop)
    m = ndimage.binary_fill_holes(m)
    alpha = Image.fromarray((m * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(0.8))
    out = crop.convert("RGBA")
    out.putalpha(alpha)
    return trim(out)


def cut_lockup(src):
    crop = src.crop(LOCKUP_BOX)
    outline = Image.new("L", crop.size, 0)
    ImageDraw.Draw(outline).polygon([(x - LOCKUP_BOX[0], y - LOCKUP_BOX[1]) for x, y in LOCKUP_OUTLINE], fill=255)
    m = ~white_background(crop) & (np.asarray(outline) > 0)
    lab, n = ndimage.label(m)
    sizes = ndimage.sum(m, lab, range(1, n + 1))
    m = lab == (1 + int(np.argmax(sizes)))
    m = ndimage.binary_fill_holes(m)
    alpha = Image.fromarray((m * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(0.8))
    out = crop.convert("RGBA")
    out.putalpha(alpha)
    return trim(out)


def rocket_body(size=420):
    """A generic used upper stage: a pale tank with an engine bell, in the badge's outlined style."""
    s = 4
    w = h = size * s
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    ink = (22, 26, 40, 255)

    def sx(v):
        return v * w / 100.0

    # the tank, lying along x, shaded top to bottom
    x0, x1, y0, y1 = sx(14), sx(70), sx(34), sx(66)
    tank = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    td = ImageDraw.Draw(tank)
    for i in range(int(y0), int(y1)):
        t = (i - y0) / (y1 - y0)
        v = 0.55 + 0.45 * math.sin(math.pi * (0.15 + 0.7 * (1 - t)))  # bright band above the middle
        c = (int(236 * v), int(238 * v), int(244 * v), 255)
        td.line([(x0, i), (x1, i)], fill=c)
    mask = Image.new("L", (w, h), 0)
    ImageDraw.Draw(mask).rounded_rectangle((x0, y0, x1, y1), radius=sx(5), fill=255)
    img.paste(tank, (0, 0), mask)
    d.rounded_rectangle((x0, y0, x1, y1), radius=sx(5), outline=ink, width=int(sx(1.6)))
    # the rounded front end
    d.pieslice((sx(5), y0, sx(25), y1), 90, 270, fill=(214, 218, 228, 255), outline=ink, width=int(sx(1.6)))
    d.line([(sx(15), y0 + sx(0.8)), (sx(15), y1 - sx(0.8))], fill=(214, 218, 228, 255), width=int(sx(1.8)))
    # bands and a row of rivets
    for bx, col in ((30, (60, 72, 104, 255)), (58, (196, 122, 44, 255))):
        d.rectangle((sx(bx), y0 + sx(0.8), sx(bx + 4), y1 - sx(0.8)), fill=col)
    for k in range(6):
        cx = sx(37 + k * 3.4)
        d.ellipse((cx - sx(0.5), sx(40) - sx(0.5), cx + sx(0.5), sx(40) + sx(0.5)), fill=(120, 128, 150, 255))
    # the engine: a short neck and a dark bell
    d.rectangle((x1, sx(44), sx(75), sx(56)), fill=(70, 76, 96, 255), outline=ink, width=int(sx(1.2)))
    d.polygon([(sx(75), sx(45)), (sx(93), sx(34)), (sx(93), sx(66)), (sx(75), sx(55))], fill=(52, 56, 72, 255), outline=ink)
    d.line([(sx(75), sx(45)), (sx(93), sx(34)), (sx(93), sx(66)), (sx(75), sx(55)), (sx(75), sx(45))], fill=ink, width=int(sx(1.6)))
    d.ellipse((sx(90), sx(34), sx(96), sx(66)), fill=(30, 32, 44, 255), outline=ink, width=int(sx(1.4)))
    d.line([(sx(80), sx(43)), (sx(88), sx(38))], fill=(120, 126, 150, 255), width=int(sx(1.0)))
    img = img.rotate(24, resample=Image.BICUBIC)
    return trim(img.resize((size, size), Image.LANCZOS))


def navy_canvas(size, seed=7):
    """A deep-blue sky with a soft glow and a few small stars, to stand behind cut-out artwork."""
    y, x = np.mgrid[0:size, 0:size].astype(float)
    r = np.hypot(x - size / 2, y - size * 0.52) / (size * 0.72)
    glow = np.clip(1 - r, 0, 1) ** 1.6
    base = np.zeros((size, size, 3))
    for i, (lo, hi) in enumerate(((4, 14), (12, 44), (34, 110))):
        base[..., i] = lo + (hi - lo) * glow
    img = Image.fromarray(base.astype(np.uint8), "RGB")
    d = ImageDraw.Draw(img)
    rng = np.random.default_rng(seed)
    for _ in range(int(size * size / 9000)):
        sx_, sy_ = rng.uniform(0, size, 2)
        rad = rng.uniform(0.5, 1.6) * size / 1024
        v = int(rng.uniform(150, 240))
        d.ellipse((sx_ - rad, sy_ - rad, sx_ + rad, sy_ + rad), fill=(v, v, 255))
    return img


def hero_art(icon):
    """Crew, Earth and ring from the icon artwork, without the wordmark: (RGBA with faded edges, box)."""
    box = (36, 30, 1228, 968)
    crop = icon.crop(box).convert("RGBA")
    w, h = crop.size
    y, x = np.mgrid[0:h, 0:w].astype(float)
    # fade: left/right/top softly, bottom a little harder (the wordmark starts just below)
    fx = np.clip(np.minimum(x, w - 1 - x) / (w * 0.10), 0, 1)
    fy = np.clip(np.minimum(y / (h * 0.10), (h - 1 - y) / (h * 0.07)), 0, 1)
    alpha = (np.minimum(fx, fy) ** 1.3 * 255).astype(np.uint8)
    crop.putalpha(Image.fromarray(alpha))
    return crop


def launcher_foreground(icon, size=1024):
    """Full-bleed adaptive-icon layer: the crew inside the launcher's safe circle (66/108 of the side)."""
    art = hero_art(icon)
    canvas = navy_canvas(size).convert("RGBA")
    # the three faces span about 1010 px of the 1192 px crop; fit that span into the 66 dp safe circle
    scale = (size * 66 / 108) / 1010.0
    art = art.resize((round(art.width * scale), round(art.height * scale)), Image.LANCZOS)
    # centre of the group in the crop is near (0.50, 0.56)
    ox = round(size / 2 - art.width * 0.50)
    oy = round(size / 2 - art.height * 0.56)
    canvas.alpha_composite(art, (ox, oy))
    return canvas.convert("RGB")


def feature_graphic(icon, lockup):
    w, h = 1024, 500
    bg = navy_canvas(1024, seed=11).crop((0, 262, 1024, 762)).convert("RGBA")
    art = hero_art(icon)
    art = fit(art, 560)
    bg.alpha_composite(art, (w - art.width - 6, h - art.height + 6 if art.height > h else (h - art.height) // 2))
    lk = fit(lockup, 450)
    bg.alpha_composite(lk, (28, (h - lk.height) // 2))
    return bg.convert("RGB")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--preview", help="also write PNG copies and a contact sheet into this folder")
    args = ap.parse_args()

    badge = Image.open(os.path.join(LOGOS, "1.png")).convert("RGB")
    icon = Image.open(os.path.join(LOGOS, "Android App Icon.png")).convert("RGB")

    pictures = {}
    for name, shapes in SHAPES.items():
        pictures["pic_" + name] = fit(cut_shape(badge, shapes), 420)
    for name, box in BOXES.items():
        pictures["pic_" + name] = fit(cut_debris(badge, box), 260)
    pictures["pic_rocket_body"] = rocket_body()
    lockup = cut_lockup(badge)
    pictures["brand_lockup"] = fit(lockup, 800)
    pictures["brand_hero"] = fit(hero_art(icon), 1000)

    nodpi = os.path.join(RES, "drawable-nodpi")
    for name, img in pictures.items():
        save_webp(img, os.path.join(nodpi, name + ".webp"), quality=88)

    fg = launcher_foreground(icon)
    for density, px in (("mdpi", 108), ("hdpi", 162), ("xhdpi", 216), ("xxhdpi", 324), ("xxxhdpi", 432)):
        save_webp(fg.resize((px, px), Image.LANCZOS), os.path.join(RES, f"mipmap-{density}", "ic_launcher_foreground.webp"), quality=92)

    os.makedirs(STORE, exist_ok=True)
    # Play icon: the full square (Play applies its own mask); what a launcher shows is the middle 72/108.
    fg.resize((512, 512), Image.LANCZOS).save(os.path.join(STORE, "play-icon-512.png"), optimize=True)
    feature_graphic(icon, lockup).save(os.path.join(STORE, "feature-graphic-1024x500.png"), optimize=True)

    if args.preview:
        os.makedirs(args.preview, exist_ok=True)
        tile = 300
        names = list(pictures)
        sheet = Image.new("RGB", (tile * 4, tile * ((len(names) + 3) // 4)), (40, 60, 110))
        for i, name in enumerate(names):
            im = pictures[name].copy()
            im.thumbnail((tile - 16, tile - 16))
            sheet.paste(im, ((i % 4) * tile + (tile - im.width) // 2, (i // 4) * tile + (tile - im.height) // 2), im)
        sheet.save(os.path.join(args.preview, "pictures.png"))
        # the launcher icon as a round and a squircle launcher would show it
        vis = Image.new("RGB", (1100, 540), (230, 230, 230))
        shown = fg.crop((171, 171, 853, 853)).resize((500, 500), Image.LANCZOS)  # 72/108 of the layer
        for i, radius in enumerate((250, 120)):
            m = Image.new("L", (500, 500), 0)
            ImageDraw.Draw(m).rounded_rectangle((0, 0, 499, 499), radius=radius, fill=255)
            vis.paste(shown, (20 + i * 540, 20), m)
        vis.save(os.path.join(args.preview, "launcher.png"))
        Image.open(os.path.join(STORE, "feature-graphic-1024x500.png")).save(os.path.join(args.preview, "feature.png"))
    print("wrote", len(pictures), "pictures, 5 launcher layers, 2 store images")


if __name__ == "__main__":
    sys.exit(main())
