"""Shared drawing helpers for the site, Play store and video pictures, in the app's own look.

Colours are the app's day theme (android-app/app/src/main/kotlin/ark/spacetrace/app/ui/theme/Theme.kt),
fonts are the app's Fredoka and Nunito (SIL Open Font License, android-app/docs/licences/), and the
artwork is the app's own (android-app/app/src/main/res/drawable-nodpi/brand_*.webp). The phone frame is
drawn here: a plain rounded phone, not any maker's device.
"""
import os
import random

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

TOOLS = os.path.dirname(os.path.abspath(__file__))                   # catalog-server/tools/site
SERVER = os.path.dirname(os.path.dirname(TOOLS))                      # catalog-server
SITE = os.path.join(SERVER, "src", "ArkSpaceTrace.CatalogServer", "wwwroot")  # the website the server hosts
YOUTUBE = os.path.join(TOOLS, "youtube")                              # what goes to YouTube, not the web
REPO = os.path.dirname(SERVER)
ANDROID = os.path.join(REPO, "android-app")
RES = os.path.join(ANDROID, "app", "src", "main", "res")
CAPTURES = os.path.join(TOOLS, "captures")

BG = (11, 22, 48)
SURFACE = (21, 38, 77)
SURFACE_HIGH = (30, 51, 99)
TEXT = (255, 244, 224)
MUTED = (213, 204, 186)
GOLD = (255, 201, 77)
TEAL = (94, 214, 201)
CORAL = (255, 154, 118)
LILAC = (195, 168, 240)
OUTLINE = (74, 94, 140)
SKY_TOP = (6, 12, 31)
NEBULA_A = (74, 47, 143)
NEBULA_B = (15, 90, 115)


def font(kind, size, weight="Bold"):
    """kind: "display" (Fredoka) or "text" (Nunito); weight: a named instance of the variable font."""
    f = ImageFont.truetype(os.path.join(RES, "font", "fredoka.ttf" if kind == "display" else "nunito.ttf"), size)
    names = [n.decode() if isinstance(n, bytes) else n for n in f.get_variation_names()]
    if weight in names:
        f.set_variation_by_name(weight)
    return f


def capture(name):
    return Image.open(os.path.join(CAPTURES, name + ".webp")).convert("RGB")


def brand(name):
    """brand("hero") is the crew over Earth, brand("lockup") the ARK'S SPACE-TRACE badge (both RGBA)."""
    return Image.open(os.path.join(RES, "drawable-nodpi", f"brand_{name}.webp")).convert("RGBA")


def space(w, h, seed=7, stars=None, nebula=True):
    """The app's night-sky backdrop: deep blue gradient, two soft nebulae and a field of stars."""
    rng = random.Random(seed)
    t = np.linspace(0.0, 1.0, h)[:, None, None]
    top, bottom = np.array(SKY_TOP, float), np.array(SURFACE, float)
    mid = np.array(BG, float)
    grad = np.where(t < 0.55, top + (mid - top) * (t / 0.55), mid + (bottom - mid) * ((t - 0.55) / 0.45))
    img = np.broadcast_to(grad, (h, w, 3)).copy()
    if nebula:
        yy, xx = np.mgrid[0:h, 0:w]
        for colour, cx, cy, r, a in ((NEBULA_A, 0.82, 0.22, 0.55, 0.55), (NEBULA_B, 0.12, 0.78, 0.6, 0.5)):
            d = np.sqrt(((xx - cx * w) / (r * max(w, h))) ** 2 + ((yy - cy * h) / (r * max(w, h))) ** 2)
            k = (np.clip(1.0 - d, 0, 1) ** 2 * a)[..., None]
            img = img * (1 - k) + np.array(colour, float) * k
    out = Image.fromarray(img.clip(0, 255).astype(np.uint8), "RGB").convert("RGBA")
    glow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    dots = ImageDraw.Draw(out)
    gd = ImageDraw.Draw(glow)
    n = stars if stars is not None else int(w * h / 4500)
    for _ in range(n):
        x, y = rng.uniform(0, w), rng.uniform(0, h)
        b = rng.random()
        r = 0.6 + 1.6 * b ** 3
        c = (255, 244, 224, int(90 + 165 * b))
        dots.ellipse((x - r, y - r, x + r, y + r), fill=c)
        if b > 0.93:
            gr = r * 5
            gd.ellipse((x - gr, y - gr, x + gr, y + gr), fill=(255, 236, 200, 70))
    out.alpha_composite(glow.filter(ImageFilter.GaussianBlur(4)))
    return out


def _geometry(screen_w, screen_h):
    bez = max(5, round(screen_w * 0.034))
    r_screen = round(screen_w * 0.085)
    return bez, r_screen, r_screen + bez


def phone(screen, screen_w, shadow=True):
    """screen (a 1080 x 2400 capture) in a drawn phone, RGBA, with a soft shadow below."""
    s = screen.convert("RGB").resize((screen_w, round(screen_w * screen.height / screen.width)), Image.LANCZOS)
    bez, r_s, r_b = _geometry(s.width, s.height)
    bw, bh = s.width + 2 * bez, s.height + 2 * bez
    pad = round(screen_w * 0.14) if shadow else round(bez * 0.6)
    out = Image.new("RGBA", (bw + 2 * pad, bh + 2 * pad), (0, 0, 0, 0))
    if shadow:
        sh = Image.new("L", out.size, 0)
        ImageDraw.Draw(sh).rounded_rectangle((pad, pad + pad // 3, pad + bw, pad + bh + pad // 3), r_b, fill=170)
        sh = sh.filter(ImageFilter.GaussianBlur(pad / 2.6))
        out.paste(Image.new("RGBA", out.size, (2, 4, 12, 255)), (0, 0), sh)
    d = ImageDraw.Draw(out)
    # Side buttons first, so the body covers their inner half.
    bx = pad + bw - bez // 2
    for top, length in ((0.20, 0.07), (0.30, 0.12)):
        y0 = pad + round(bh * top)
        d.rounded_rectangle((bx, y0, bx + bez, y0 + round(bh * length)), bez // 2, fill=(40, 52, 84, 255))
    body = Image.new("RGBA", (bw, bh), (0, 0, 0, 0))
    bd = ImageDraw.Draw(body)
    bd.rounded_rectangle((0, 0, bw - 1, bh - 1), r_b, fill=(16, 22, 40, 255), outline=(70, 86, 128, 255), width=max(2, bez // 4))
    mask = Image.new("L", s.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, s.width - 1, s.height - 1), r_s, fill=255)
    body.paste(s, (bez, bez), mask)
    cr = max(3, round(screen_w * 0.017))
    cx, cy = bez + s.width // 2, bez + round(screen_w * 0.036)
    bd.ellipse((cx - cr, cy - cr, cx + cr, cy + cr), fill=(4, 6, 12, 255))
    out.alpha_composite(body, (pad, pad))
    return out


def phone_frame(screen_w, screen_h):
    """The same phone with a transparent screen, for video: (frame RGBA, screen offset inside it)."""
    bez, r_s, r_b = _geometry(screen_w, screen_h)
    bw, bh = screen_w + 2 * bez, screen_h + 2 * bez
    frame = Image.new("RGBA", (bw, bh), (0, 0, 0, 0))
    d = ImageDraw.Draw(frame)
    d.rounded_rectangle((0, 0, bw - 1, bh - 1), r_b, fill=(16, 22, 40, 255), outline=(70, 86, 128, 255), width=max(2, bez // 4))
    hole = Image.new("L", (bw, bh), 255)
    ImageDraw.Draw(hole).rounded_rectangle((bez, bez, bez + screen_w - 1, bez + screen_h - 1), r_s, fill=0)
    alpha = Image.fromarray(np.minimum(np.asarray(frame.getchannel("A")), np.asarray(hole)))
    frame.putalpha(alpha)
    cr = max(3, round(screen_w * 0.017))
    cx, cy = bez + screen_w // 2, bez + round(screen_w * 0.036)
    d.ellipse((cx - cr, cy - cr, cx + cr, cy + cr), fill=(4, 6, 12, 255))
    return frame, (bez, bez)


def wrap(draw, text, fnt, max_w):
    lines = []
    for para in text.split("\n"):
        words, line = para.split(), ""
        for word in words:
            trial = (line + " " + word).strip()
            if draw.textlength(trial, font=fnt) <= max_w or not line:
                line = trial
            else:
                lines.append(line)
                line = word
        lines.append(line)
    return lines


def text_block(draw, xy, text, fnt, fill, max_w, spacing=1.18, align="left"):
    """Draws wrapped text; returns the y below the last line."""
    x, y = xy
    asc, desc = fnt.getmetrics()
    lh = round((asc + desc) * spacing)
    for line in wrap(draw, text, fnt, max_w):
        lw = draw.textlength(line, font=fnt)
        lx = x + (max_w - lw) / 2 if align == "center" else x
        draw.text((lx, y), line, font=fnt, fill=fill)
        y += lh
    return y


def fit(img, max_w, max_h):
    k = min(max_w / img.width, max_h / img.height)
    return img.resize((round(img.width * k), round(img.height * k)), Image.LANCZOS)
